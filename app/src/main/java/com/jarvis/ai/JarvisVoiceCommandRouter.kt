package com.jarvis.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.core.app.NotificationCompat

object JarvisVoiceCommandRouter {
    private const val CHANNEL_ID = "jarvis_voice_actions"
    private const val NOTIFICATION_DIAL = 7101
    private const val NOTIFICATION_SAVE = 7102
    private val digits = mapOf('०' to '0','१' to '1','२' to '2','३' to '3','४' to '4','५' to '5','६' to '6','७' to '7','८' to '8','९' to '9')

    fun handle(context: Context, spoken: String) {
        val text = spoken.lowercase().map { digits[it] ?: it }.joinToString("")
        when {
            listOf("फोन लॉक", "मोबाईल लॉक", "lock phone", "phone lock").any { text.contains(it) } -> lock(context)
            listOf("फोन अनलॉक", "मोबाईल अनलॉक", "unlock phone", "phone unlock").any { text.contains(it) } -> {
                postVoiceAction(context, 7103, "Android अनलॉक", "लॉक स्क्रीनवर PIN किंवा बायोमेट्रिक वापरण्यासाठी येथे टॅप करा.", MainActivity.ACTION_REQUEST_UNLOCK, "", "")
            }
            listOf("नंबर सेव्ह", "नंबर save", "save number", "contact save", "कॉन्टॅक्ट सेव्ह", "नंबर जतन", "सेव्ह नंबर").any { text.contains(it) } -> saveNumber(context, text)
            listOf("डायल", "कॉल कर", "कॉल करा", "फोन कर", "फोन करा", "फोन लाव", "फोन लावा", "कॉल लाव", "कॉल लावा", "डायल करा", "dial", "call", "call karo", "phone lagao").any { text.contains(it) } -> dialNumber(context, text)
        }
    }

    private fun lock(context: Context) {
        val admin = android.content.ComponentName(context, JarvisDeviceAdminReceiver::class.java)
        val manager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        if (manager.isAdminActive(admin)) {
            try { manager.lockNow() } catch (_: Exception) { sendStatus(context, "फोन लॉक करता आला नाही. Device Admin तपासा.") }
        } else {
            postVoiceAction(context, 7104, "फोन लॉक परवानगी", "फोन लॉक करण्यासाठी Device Admin परवानगी उघडण्यासाठी येथे टॅप करा.", MainActivity.ACTION_ENABLE_ADMIN_FROM_VOICE, "", "")
        }
    }

    private fun saveNumber(context: Context, text: String) {
        val number = extractNumber(text) ?: run { sendStatus(context, "सेव्ह करण्यासाठी नंबर स्पष्ट सांगा."); return }
        // Remove the spoken phone number before extracting the optional contact name.
        // This prevents phrases such as "नंबर सेव्ह कर नाव शेखर 9876543210"
        // from accidentally saving the digits as part of the contact name.
        val textWithoutNumber = Regex("[+]?[0-9][0-9 ()-]{7,18}[0-9]")
            .replace(text, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val name = Regex("(?:नाव|name)\\s+(.+?)(?:\\s+(?:नंबर|number)|$)")
            .find(textWithoutNumber)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() }
        postVoiceAction(context, NOTIFICATION_SAVE, "संपर्क सेव्ह करा", "नंबर $number संपर्कांमध्ये सेव्ह करण्यासाठी येथे टॅप करा.", MainActivity.ACTION_SAVE_FROM_VOICE, number, name.orEmpty())
    }

    private fun dialNumber(context: Context, text: String) {
        val number = extractNumber(text)
        if (number != null) {
            postVoiceAction(context, NOTIFICATION_DIAL, "डायलर उघडा", "$number या नंबरवर कॉल करण्यासाठी येथे टॅप करा.", MainActivity.ACTION_DIAL_FROM_VOICE, number, "")
            return
        }
        val name = text.replace(Regex("डायल करा|डायल|कॉल करा|कॉल कर|कॉल लावा|कॉल लाव|फोन करा|फोन कर|फोन लावा|फोन लाव|ला कॉल|ला फोन|dial|call karo|phone lagao|call"), "").trim()
        if (name.isBlank()) { sendStatus(context, "नंबर किंवा संपर्काचे नाव स्पष्ट सांगा."); return }
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                arrayOf("%$name%"),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val found = cursor.getString(0)
                    postVoiceAction(context, NOTIFICATION_DIAL, "डायलर उघडा", "$name यांना कॉल करण्यासाठी येथे टॅप करा.", MainActivity.ACTION_DIAL_FROM_VOICE, found, "")
                } else sendStatus(context, "$name नावाचा संपर्क सापडला नाही.")
            } ?: sendStatus(context, "Contacts मधून संपर्क शोधता आला नाही.")
        } catch (_: SecurityException) {
            sendStatus(context, "संपर्क शोधण्यासाठी Contacts परवानगी द्या.")
        } catch (_: Exception) { sendStatus(context, "संपर्क शोधताना अडचण आली.") }
    }

    private fun postVoiceAction(context: Context, id: Int, title: String, message: String, action: String, number: String, name: String) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "JARVIS voice actions", NotificationManager.IMPORTANCE_HIGH))
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                this.action = action
                putExtra(MainActivity.EXTRA_VOICE_NUMBER, number)
                putExtra(MainActivity.EXTRA_VOICE_NAME, name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val pending = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            sendStatus(context, "ही कृती सुरू करण्यासाठी JARVIS च्या Notifications परवानगी द्या.")
        } catch (_: Exception) {
            sendStatus(context, "कृतीची सूचना दाखवता आली नाही. JARVIS उघडून पुन्हा प्रयत्न करा.")
        }
    }

    private fun extractNumber(text: String): String? {
        val candidate = Regex("[+]?[0-9][0-9 ()-]{7,18}[0-9]").find(text)?.value ?: return null
        return candidate.filter { it.isDigit() || it == '+' }.takeIf { it.count { ch -> ch.isDigit() } in 10..15 }
    }

    private fun sendStatus(context: Context, message: String) {
        context.sendBroadcast(Intent(JarvisListeningService.ACTION_STATUS).setPackage(context.packageName).putExtra(JarvisListeningService.EXTRA_TEXT, message))
    }
}
