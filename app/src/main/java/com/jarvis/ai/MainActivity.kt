package com.jarvis.ai

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {
    companion object {
        const val ACTION_REQUEST_UNLOCK = "com.jarvis.ai.REQUEST_UNLOCK"
        const val ACTION_DIAL_FROM_VOICE = "com.jarvis.ai.DIAL_FROM_VOICE"
        const val ACTION_SAVE_FROM_VOICE = "com.jarvis.ai.SAVE_FROM_VOICE"
        const val ACTION_ENABLE_ADMIN_FROM_VOICE = "com.jarvis.ai.ENABLE_ADMIN_FROM_VOICE"
        const val EXTRA_VOICE_NUMBER = "voice_number"
        const val EXTRA_VOICE_NAME = "voice_name"
    }

    private lateinit var root: LinearLayout
    private lateinit var conversation: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var input: EditText
    private var receiverRegistered = false
    private var pendingUnlock = false

    private val eventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent ?: return
            val message = intent.getStringExtra(JarvisListeningService.EXTRA_TEXT).orEmpty()
            when (intent.action) {
                JarvisListeningService.ACTION_RECOGNIZED -> {
                    if (message.isNotBlank()) addMessage("तुम्ही", message, false)
                    statusText.text = "ऐकत आहे · मराठी"
                }
                JarvisListeningService.ACTION_PARTIAL -> statusText.text = "ऐकत आहे: $message"
                JarvisListeningService.ACTION_STATUS -> {
                    statusText.text = message
                    if (message.isNotBlank() && message != "ऐकण्यासाठी तयार") addMessage("JARVIS", message, true)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 12, 18)
        window.navigationBarColor = Color.rgb(8, 12, 18)
        buildNativeScreen()
        registerEvents()
        handleVoiceAction(intent)
        handleUnlockRequest(intent)
        askPermissions()
    }

    private fun buildNativeScreen() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            setBackgroundColor(Color.rgb(8, 12, 18))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val avatar = TextView(this).apply {
            text = "J"
            textSize = 27f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundColor(Color.rgb(20, 130, 91))
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
        }
        header.addView(avatar)
        val titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(13), 0, 0, 0) }
        titleBox.addView(label("JARVIS", 23f, Color.WHITE, true))
        titleBox.addView(label("तुमचा वैयक्तिक AI सहाय्यक", 13f, Color.rgb(155, 170, 184), false))
        header.addView(titleBox)
        root.addView(header)

        statusText = label("SYSTEM READY · मराठी", 13f, Color.rgb(89, 220, 164), true)
        statusText.setPadding(0, dp(18), 0, dp(14))
        root.addView(statusText)

        val info = label("मी तुमचा आवाज ऐकण्यासाठी आणि फोनवरील परवानगी असलेल्या कृती करण्यासाठी तयार आहे.", 15f, Color.rgb(215, 224, 232), false)
        info.setPadding(dp(14), dp(14), dp(14), dp(14))
        info.setBackgroundColor(Color.rgb(19, 29, 39))
        root.addView(info)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        conversation = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, dp(14)) }
        scroll.addView(conversation)
        root.addView(scroll)

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply {
            hint = "इथे संदेश लिहा…"
            setHintTextColor(Color.rgb(130, 145, 160))
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(Color.rgb(25, 36, 48))
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
        }
        controls.addView(input)
        val send = Button(this).apply {
            text = "पाठवा"
            setOnClickListener { sendTypedCommand() }
        }
        controls.addView(send)
        root.addView(controls)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
        actions.addView(actionButton("🎙 ऐकणे सुरू", 1f) { startListening() })
        actions.addView(actionButton("फोन लॉक", 1f) { if (!lockPhone()) Toast.makeText(this, "Device Admin परवानगी आवश्यक आहे.", Toast.LENGTH_LONG).show() })
        root.addView(actions)
        val settings = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        settings.addView(actionButton("Accessibility", 1f) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        settings.addView(actionButton("Notification Access", 1f) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
        root.addView(settings)

        setContentView(root)
        addMessage("JARVIS", "नमस्कार! मी तयार आहे. मला मराठीत सांगा.", true)
    }

    private fun sendTypedCommand() {
        val phrase = input.text.toString().trim()
        if (phrase.isBlank()) return
        input.setText("")
        addMessage("तुम्ही", phrase, false)
        JarvisVoiceCommandRouter.handle(this, phrase)
        if (!isPhoneCommand(phrase)) {
            addMessage("JARVIS", "फोनवरील स्थानिक आदेशांसाठी मी तयार आहे. सामान्य AI संभाषणासाठी स्वतंत्र AI सेवा जोडण्याचे काम अजून बाकी आहे.", true)
        } else {
            addMessage("JARVIS", "तुमचा आदेश तपासत आहे.", true)
        }
    }

    private fun isPhoneCommand(s: String): Boolean {
        val t = s.lowercase()
        return listOf("कॉल", "फोन", "डायल", "नंबर सेव्ह", "सेव्ह नंबर", "lock", "लॉक", "अनलॉक", "save number", "dial", "call").any { t.contains(it) }
    }

    private fun addMessage(who: String, message: String, assistant: Boolean) {
        if (!::conversation.isInitialized || message.isBlank()) return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(10))
            setBackgroundColor(if (assistant) Color.rgb(20, 42, 39) else Color.rgb(27, 38, 51))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(9)
            layoutParams = lp
        }
        card.addView(label(who, 12f, if (assistant) Color.rgb(100, 225, 170) else Color.rgb(130, 185, 245), true))
        val body = label(message, 15f, Color.WHITE, false)
        body.setPadding(0, dp(4), 0, 0)
        card.addView(body)
        conversation.addView(card)
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD }

    private fun actionButton(caption: String, weight: Float, action: () -> Unit): Button =
        Button(this).apply { text = caption; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, dp(48), weight).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) }; setOnClickListener { action() } }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun registerEvents() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(JarvisListeningService.ACTION_RECOGNIZED)
            addAction(JarvisListeningService.ACTION_PARTIAL)
            addAction(JarvisListeningService.ACTION_STATUS)
        }
        ContextCompat.registerReceiver(this, eventReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    private fun startListening() {
        if (!has(Manifest.permission.RECORD_AUDIO)) { askPermissions(); return }
        try {
            ContextCompat.startForegroundService(this, Intent(this, JarvisListeningService::class.java))
            statusText.text = "MICROPHONE ACTIVE · मराठी"
        } catch (_: Exception) {
            statusText.text = "मायक्रोफोन सेवा सुरू झाली नाही."
        }
    }

    override fun onResume() {
        super.onResume()
        if (::statusText.isInitialized && has(Manifest.permission.RECORD_AUDIO)) startListening()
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
        handleVoiceAction(intent)
        handleUnlockRequest(intent)
    }

    private fun handleVoiceAction(intent: Intent?) {
        when (intent?.action) {
            ACTION_DIAL_FROM_VOICE -> intent.getStringExtra(EXTRA_VOICE_NUMBER)?.let { dialNumber(it) }
            ACTION_SAVE_FROM_VOICE -> saveContact(intent.getStringExtra(EXTRA_VOICE_NAME).orEmpty(), intent.getStringExtra(EXTRA_VOICE_NUMBER).orEmpty())
            ACTION_ENABLE_ADMIN_FROM_VOICE -> requestDeviceAdmin()
        }
        if (intent != null && intent.action in listOf(ACTION_DIAL_FROM_VOICE, ACTION_SAVE_FROM_VOICE, ACTION_ENABLE_ADMIN_FROM_VOICE)) intent.action = null
    }

    private fun handleUnlockRequest(intent: Intent?) {
        if (intent?.action != ACTION_REQUEST_UNLOCK) return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            pendingUnlock = true
        }
        intent.action = null
    }

    private fun performSystemUnlockRequest() {
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isKeyguardLocked) { addMessage("JARVIS", "फोन आधीच अनलॉक आहे.", true); return }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { addMessage("JARVIS", "फोन अनलॉक झाला.", true) }
            override fun onDismissCancelled() { addMessage("JARVIS", "अनलॉक रद्द झाले. PIN किंवा बायोमेट्रिक वापरा.", true) }
            override fun onDismissError() { addMessage("JARVIS", "Android लॉक स्क्रीनवरून PIN किंवा बायोमेट्रिकने अनलॉक करा.", true) }
        })
    }

    private fun askPermissions() {
        val requested = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        if (android.os.Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = requested.filterNot { has(it) }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 410)
    }

    private fun has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 410) {
            if (grantResults.any { it != PackageManager.PERMISSION_GRANTED }) Toast.makeText(this, "काही परवानग्या दिलेल्या नाहीत. संबंधित सुविधा चालणार नाही.", Toast.LENGTH_LONG).show()
            if (has(Manifest.permission.RECORD_AUDIO)) startListening()
        }
    }

    fun dialNumber(number: String): Boolean {
        val cleaned = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (cleaned.isBlank() || cleaned.length > 20) return false
        return try { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleaned, null))); true } catch (_: Exception) { false }
    }

    fun saveContact(name: String, number: String): Boolean = JarvisVoiceCommandRouter.saveContact(this, name, number)

    fun requestDeviceAdmin() {
        val component = ComponentName(this, JarvisDeviceAdminReceiver::class.java)
        val manager = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!manager.isAdminActive(component)) startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component))
    }

    fun lockPhone(): Boolean {
        val component = ComponentName(this, JarvisDeviceAdminReceiver::class.java)
        val manager = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!manager.isAdminActive(component)) { requestDeviceAdmin(); return false }
        return try { manager.lockNow(); true } catch (_: Exception) { false }
    }

    override fun onDestroy() {
        if (receiverRegistered) { try { unregisterReceiver(eventReceiver) } catch (_: Exception) {}; receiverRegistered = false }
        super.onDestroy()
    }

    @Deprecated("Deprecated")
    override fun onBackPressed() { super.onBackPressed() }
}
