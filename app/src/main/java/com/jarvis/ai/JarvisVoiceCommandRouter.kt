package com.jarvis.ai

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract

object JarvisVoiceCommandRouter {
    private val digits = mapOf('०' to '0','१' to '1','२' to '2','३' to '3','४' to '4','५' to '5','६' to '6','७' to '7','८' to '8','९' to '9')

    fun handle(context: Context, spoken: String) {
        val text = spoken.lowercase().map { digits[it] ?: it }.joinToString("")
        when {
            listOf("फोन लॉक", "मोबाईल लॉक", "lock phone", "phone lock").any { text.contains(it) } -> lock(context)
            listOf("फोन अनलॉक", "मोबाईल अनलॉक", "unlock phone", "phone unlock").any { text.contains(it) } -> {
                context.startActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_REQUEST_UNLOCK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            listOf("नंबर सेव्ह", "नंबर save", "save number", "contact save", "कॉन्टॅक्ट सेव्ह").any { text.contains(it) } -> saveNumber(context, text)
            listOf("डायल", "कॉल कर", "फोन कर", "dial", "call").any { text.contains(it) } -> dialNumber(context, text)
        }
    }

    private fun lock(context: Context) {
        val admin = ComponentName(context, JarvisDeviceAdminReceiver::class.java)
        val manager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (manager.isAdminActive(admin)) {
            try { manager.lockNow() } catch (_: Exception) {}
        } else {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            sendStatus(context, "फोन लॉक करण्यासाठी JARVIS ला Device Admin परवानगी सक्रिय करा.")
        }
    }

    private fun saveNumber(context: Context, text: String) {
        val number = extractNumber(text) ?: run { sendStatus(context, "सेव्ह करण्यासाठी नंबर स्पष्ट सांगा."); return }
        try {
            val intent = Intent(Intent.ACTION_INSERT).apply {
                type = ContactsContract.Contacts.CONTENT_TYPE
                putExtra(ContactsContract.Intents.Insert.PHONE, number)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) { sendStatus(context, "Contacts उघडता आले नाहीत.") }
    }

    private fun dialNumber(context: Context, text: String) {
        val number = extractNumber(text) ?: return
        try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { sendStatus(context, "डायलर उघडता आला नाही.") }
    }

    private fun extractNumber(text: String): String? {
        val candidate = Regex("[+]?[0-9][0-9 ()-]{7,18}[0-9]").find(text)?.value ?: return null
        return candidate.filter { it.isDigit() || it == '+' }.takeIf { it.count { ch -> ch.isDigit() } in 10..15 }
    }

    private fun sendStatus(context: Context, message: String) {
        context.sendBroadcast(Intent(JarvisListeningService.ACTION_STATUS).setPackage(context.packageName).putExtra(JarvisListeningService.EXTRA_TEXT, message))
    }
}
