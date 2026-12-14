package com.jarvis.ai

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.provider.ContactsContract
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.webkit.*
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : Activity() {
    companion object {
        const val ACTION_REQUEST_UNLOCK = "com.jarvis.ai.REQUEST_UNLOCK"
        const val ACTION_DIAL_FROM_VOICE = "com.jarvis.ai.DIAL_FROM_VOICE"
        const val ACTION_SAVE_FROM_VOICE = "com.jarvis.ai.SAVE_FROM_VOICE"
        const val ACTION_ENABLE_ADMIN_FROM_VOICE = "com.jarvis.ai.ENABLE_ADMIN_FROM_VOICE"
        const val EXTRA_VOICE_NUMBER = "voice_number"
        const val EXTRA_VOICE_NAME = "voice_name"
    }
    private lateinit var webView: WebView
    private var receiverRegistered = false
    private var pendingUnlock = false
    private val host = "ais-dev-d7uuuexy5ziyyoyrqhexrr-792815373543.asia-northeast1.run.app"

    private val nativeEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent ?: return
            val type: String
            val payload = JSONObject()
            when (intent.action) {
                JarvisListeningService.ACTION_RECOGNIZED -> {
                    type = "speech"
                    payload.put("text", intent.getStringExtra(JarvisListeningService.EXTRA_TEXT).orEmpty())
                }
                JarvisListeningService.ACTION_PARTIAL -> {
                    type = "speech-partial"
                    payload.put("text", intent.getStringExtra(JarvisListeningService.EXTRA_TEXT).orEmpty())
                }
                JarvisListeningService.ACTION_STATUS -> {
                    type = "speech-status"
                    payload.put("text", intent.getStringExtra(JarvisListeningService.EXTRA_TEXT).orEmpty())
                }
                JarvisNotificationListener.ACTION_NOTIFICATION -> {
                    type = "notification"
                    payload.put("packageName", intent.getStringExtra(JarvisNotificationListener.EXTRA_PACKAGE).orEmpty())
                    payload.put("title", intent.getStringExtra(JarvisNotificationListener.EXTRA_TITLE).orEmpty())
                    payload.put("text", intent.getStringExtra(JarvisNotificationListener.EXTRA_TEXT).orEmpty())
                    payload.put("postedAt", intent.getLongExtra(JarvisNotificationListener.EXTRA_POST_TIME, 0L))
                }
                else -> return
            }
            val detail = JSONObject().put("type", type).put("data", payload)
            val js = "window.dispatchEvent(new CustomEvent('jarvis:native-event',{detail:$detail}));" +
                "if(window.jarvisOnNativeEvent){window.jarvisOnNativeEvent($detail);}"
            runOnUiThread {
                if (::webView.isInitialized && webView.url?.startsWith("https://$host") == true) {
                    webView.evaluateJavascript(js, null)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this)
        setContentView(webView)
        handleUnlockRequest(intent)
        handleVoiceAction(intent)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.addJavascriptInterface(JarvisNativeBridge(this), "JarvisNative")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.scheme == "https" && u.host == host) return false
                if (u.scheme == "https" || u.scheme == "http") startActivity(Intent(Intent.ACTION_VIEW, u))
                return true
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val trusted = request.origin.scheme == "https" && request.origin.host == host
                    val allowed = request.resources.filter {
                        when (it) {
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> has(Manifest.permission.RECORD_AUDIO)
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> has(Manifest.permission.CAMERA)
                            else -> false
                        }
                    }
                    if (trusted && allowed.size == request.resources.size && allowed.isNotEmpty()) request.grant(allowed.toTypedArray())
                    else { request.deny(); askPermissions() }
                }
            }
        }
        registerNativeReceiver()
        askPermissions()
        startListeningIfAllowed()
        if (savedInstanceState == null) webView.loadUrl("https://$host/") else webView.restoreState(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        // If the user granted microphone access in Android Settings while JARVIS
        // was paused, resume the foreground listener without requiring an app restart.
        startListeningIfAllowed()
    }

    override fun onPostResume() {
        super.onPostResume()
        if (pendingUnlock) {
            pendingUnlock = false
            performSystemUnlockRequest()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUnlockRequest(intent)
        handleVoiceAction(intent)
    }

    private fun handleVoiceAction(intent: Intent?) {
        when (intent?.action) {
            ACTION_DIAL_FROM_VOICE -> {
                val number = intent.getStringExtra(EXTRA_VOICE_NUMBER).orEmpty()
                if (number.isNotBlank()) dialNumber(number)
            }
            ACTION_SAVE_FROM_VOICE -> {
                val number = intent.getStringExtra(EXTRA_VOICE_NUMBER).orEmpty()
                val name = intent.getStringExtra(EXTRA_VOICE_NAME).orEmpty()
                if (number.isNotBlank()) saveContact(name, number)
            }
            ACTION_ENABLE_ADMIN_FROM_VOICE -> requestDeviceAdmin()
        }
        if (intent?.action == ACTION_DIAL_FROM_VOICE || intent?.action == ACTION_SAVE_FROM_VOICE || intent?.action == ACTION_ENABLE_ADMIN_FROM_VOICE) intent.action = null
    }

    private fun handleUnlockRequest(intent: Intent?) {
        if (intent?.action != ACTION_REQUEST_UNLOCK) return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            pendingUnlock = true
        } else {
            showBridgeMessage("Android लॉक स्क्रीनवरून PIN वापरून अनलॉक करा.")
        }
        intent.action = null
    }

    private fun performSystemUnlockRequest() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isKeyguardLocked) {
            showBridgeMessage("फोन आधीच अनलॉक आहे.")
            return
        }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { showBridgeMessage("फोन अनलॉक झाला.") }
            override fun onDismissCancelled() { showBridgeMessage("अनलॉक रद्द झाले. PIN किंवा बायोमेट्रिक वापरा.") }
            override fun onDismissError() { showBridgeMessage("Android लॉक स्क्रीनवरून PIN किंवा बायोमेट्रिकने अनलॉक करा.") }
        })
    }

    private fun registerNativeReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(JarvisListeningService.ACTION_RECOGNIZED)
            addAction(JarvisListeningService.ACTION_PARTIAL)
            addAction(JarvisListeningService.ACTION_STATUS)
            addAction(JarvisNotificationListener.ACTION_NOTIFICATION)
        }
        ContextCompat.registerReceiver(this, nativeEventReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    private fun startListeningIfAllowed() {
        if (has(Manifest.permission.RECORD_AUDIO)) {
            try { ContextCompat.startForegroundService(this, Intent(this, JarvisListeningService::class.java)) }
            catch (_: Exception) { Toast.makeText(this, "बॅकग्राउंड ऐकणे सुरू झाले नाही. JARVIS पुन्हा उघडा.", Toast.LENGTH_LONG).show() }
        }
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun askPermissions() {
        val requested = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CONTACTS)
        if (android.os.Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = requested.filterNot { has(it) }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 410)
    }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, p, g)
        if (r == 410 && g.any { it != PackageManager.PERMISSION_GRANTED }) Toast.makeText(this, "काही परवानग्या दिलेल्या नाहीत. संबंधित सुविधा उपलब्ध नसू शकते.", Toast.LENGTH_LONG).show()
        if (r == 410) startListeningIfAllowed()
    }

    fun openApp(packageName: String): Boolean {
        if (!packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) return false
        return try {
            val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
            true
        } catch (_: Exception) { false }
    }

    fun dialNumber(number: String): Boolean {
        val cleaned = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (cleaned.isBlank() || cleaned.length > 20) return false
        return try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleaned, null)))
            true
        } catch (_: Exception) { false }
    }


    fun saveContact(name: String, number: String): Boolean {
        val cleanName = name.trim().take(100)
        val cleanNumber = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (cleanNumber.isBlank() || cleanNumber.length > 20) return false
        return try {
            val intent = Intent(Intent.ACTION_INSERT).apply {
                type = ContactsContract.Contacts.CONTENT_TYPE
                if (cleanName.isNotBlank()) putExtra(ContactsContract.Intents.Insert.NAME, cleanName)
                putExtra(ContactsContract.Intents.Insert.PHONE, cleanNumber)
                putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
            }
            startActivity(intent)
            true
        } catch (_: Exception) { false }
    }

    fun dialContact(name: String): Boolean {
        if (!has(Manifest.permission.READ_CONTACTS) || name.isBlank()) return false
        return try {
            contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                arrayOf("%${name.take(80)}%"),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")?.use { cursor ->
                if (!cursor.moveToFirst()) return false
                dialNumber(cursor.getString(0) ?: return false)
            } ?: false
        } catch (_: Exception) { false }
    }

    fun requestDeviceAdmin() {
        val component = ComponentName(this, JarvisDeviceAdminReceiver::class.java)
        val manager = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!manager.isAdminActive(component)) {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "JARVIS ला तुमच्या सांगण्यावरून फोन लॉक करण्याची परवानगी द्या."))
        }
    }

    fun lockPhone(): Boolean {
        val component = ComponentName(this, JarvisDeviceAdminReceiver::class.java)
        val manager = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!manager.isAdminActive(component)) { requestDeviceAdmin(); return false }
        return try { manager.lockNow(); true } catch (_: Exception) { false }
    }

    fun showUnlockScreen(): Boolean = try {
        startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) { false }

    fun composeSms(number: String, message: String): Boolean {
        val cleaned = number.filter { it.isDigit() || it == '+' }
        if (cleaned.isBlank() || cleaned.length > 20) return false
        return try {
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", cleaned, null)).putExtra("sms_body", message.take(2000)))
            true
        } catch (_: Exception) { false }
    }

    fun composeWhatsApp(number: String, message: String): Boolean {
        val digits = number.filter { it.isDigit() }
        if (digits.length !in 10..15 || message.isBlank()) return false
        return try {
            val uri = Uri.parse("https://wa.me/$digits?text=" + Uri.encode(message.take(2000)))
            startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.whatsapp"))
            true
        } catch (_: Exception) { false }
    }

    fun openCamera(): Boolean = try {
        startActivity(Intent("android.media.action.IMAGE_CAPTURE"))
        true
    } catch (_: Exception) { false }

    fun goBackFromBridge() { runOnUiThread { if (webView.canGoBack()) webView.goBack() else finish() } }
    fun openAccessibilitySettings() { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    fun openNotificationAccessSettings() { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    fun showBridgeMessage(m: String) { runOnUiThread { Toast.makeText(this, m.take(180), Toast.LENGTH_SHORT).show() } }

    override fun onDestroy() {
        if (receiverRegistered) {
            try { unregisterReceiver(nativeEventReceiver) } catch (_: Exception) {}
            receiverRegistered = false
        }
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(out: Bundle) { webView.saveState(out); super.onSaveInstanceState(out) }
    @Deprecated("Deprecated") override fun onBackPressed() { if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed() }
}

class JarvisNativeBridge(private val a: MainActivity) {
    @JavascriptInterface fun answerCall(): Boolean = JarvisAccessibilityService.instance?.answerIncomingCall() ?: false
    @JavascriptInterface fun endCall(): Boolean = JarvisAccessibilityService.instance?.endActiveCall() ?: false
    @JavascriptInterface fun goBack(): Boolean { a.goBackFromBridge(); return true }
    @JavascriptInterface fun goHome(): Boolean = JarvisAccessibilityService.instance?.performGlobalNav(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) ?: false
    @JavascriptInterface fun recents(): Boolean = JarvisAccessibilityService.instance?.performGlobalNav(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS) ?: false
    @JavascriptInterface fun openNotifications(): Boolean = JarvisAccessibilityService.instance?.performGlobalNav(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) ?: false
    @JavascriptInterface fun clickTextOnScreen(label: String): Boolean = JarvisAccessibilityService.instance?.clickTextOnScreen(label.take(100)) ?: false
    @JavascriptInterface fun tapPoint(x: Int, y: Int): Boolean = JarvisAccessibilityService.instance?.tapPoint(x, y) ?: false
    @JavascriptInterface fun typeText(text: String): Boolean = JarvisAccessibilityService.instance?.typeText(text.take(2000)) ?: false
    @JavascriptInterface fun openApp(packageName: String): Boolean = a.openApp(packageName)
    @JavascriptInterface fun dialNumber(number: String): Boolean = a.dialNumber(number)
    @JavascriptInterface fun saveContact(name: String, number: String): Boolean = a.saveContact(name, number)
    @JavascriptInterface fun dialContact(name: String): Boolean = a.dialContact(name)
    @JavascriptInterface fun lockPhone(): Boolean = a.lockPhone()
    @JavascriptInterface fun requestDeviceAdmin() { a.runOnUiThread { a.requestDeviceAdmin() } }
    @JavascriptInterface fun showUnlockScreen(): Boolean = a.showUnlockScreen()
    @JavascriptInterface fun composeSms(number: String, message: String): Boolean = a.composeSms(number, message)
    @JavascriptInterface fun composeWhatsApp(number: String, message: String): Boolean = a.composeWhatsApp(number, message)
    @JavascriptInterface fun openCamera(): Boolean = a.openCamera()
    @JavascriptInterface fun openAccessibilitySettings() { a.runOnUiThread { a.openAccessibilitySettings() } }
    @JavascriptInterface fun openNotificationAccessSettings() { a.runOnUiThread { a.openNotificationAccessSettings() } }
    @JavascriptInterface fun showMessage(message: String) { a.showBridgeMessage(message) }
}
