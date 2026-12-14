package com.jarvis.ai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.webkit.*
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private val host = "ais-dev-d7uuuexy5ziyyoyrqhexrr-792815373543.asia-northeast1.run.app"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this)
        setContentView(webView)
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
        askPermissions()
        startListeningIfAllowed()
        if (savedInstanceState == null) webView.loadUrl("https://$host/") else webView.restoreState(savedInstanceState)
    }

    private fun startListeningIfAllowed() {
        if (has(Manifest.permission.RECORD_AUDIO)) {
            try { ContextCompat.startForegroundService(this, Intent(this, JarvisListeningService::class.java)) }
            catch (_: Exception) { Toast.makeText(this, "बॅकग्राउंड ऐकणे सुरू झाले नाही. JARVIS पुन्हा उघडा.", Toast.LENGTH_LONG).show() }
        }
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun askPermissions() {
        val missing = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE).filterNot { has(it) }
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

    fun composeSms(number: String, message: String): Boolean {
        val cleaned = number.filter { it.isDigit() || it == '+' }
        if (cleaned.isBlank() || cleaned.length > 20) return false
        return try {
            val uri = Uri.fromParts("smsto", cleaned, null)
            startActivity(Intent(Intent.ACTION_SENDTO, uri).putExtra("sms_body", message.take(2000)))
            true
        } catch (_: Exception) { false }
    }

    fun openCamera(): Boolean = try {
        startActivity(Intent("android.media.action.IMAGE_CAPTURE"))
        true
    } catch (_: Exception) { false }

    fun goBackFromBridge() { runOnUiThread { if (webView.canGoBack()) webView.goBack() else finish() } }
    fun openAccessibilitySettings() { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    fun showBridgeMessage(m: String) { runOnUiThread { Toast.makeText(this, m.take(180), Toast.LENGTH_SHORT).show() } }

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
    @JavascriptInterface fun composeSms(number: String, message: String): Boolean = a.composeSms(number, message)
    @JavascriptInterface fun openCamera(): Boolean = a.openCamera()
    @JavascriptInterface fun openAccessibilitySettings() { a.runOnUiThread { a.openAccessibilitySettings() } }
    @JavascriptInterface fun showMessage(message: String) { a.showBridgeMessage(message) }
}
