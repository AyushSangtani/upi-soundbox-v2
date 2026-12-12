package com.soundbox.upiv2

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.regex.Pattern

class PaymentNotificationService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private lateinit var dbHelper: TransactionDbHelper
    private var lastHash = ""
    private var lastTime = 0L

    private val supportedApps = mapOf(
        "com.phonepe.app" to "PhonePe",
        "com.google.android.apps.nbu.paisa.user" to "GPay",
        "com.one97.paytm" to "Paytm",
        "com.mobikwik_new" to "MobiKwik"
    )

    override fun onCreate() {
        super.onCreate()
        dbHelper = TransactionDbHelper(this)
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("en", "IN"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.US
            }
            tts?.setSpeechRate(0.95f)
            isTtsReady = true
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        val baseAppName = supportedApps[pkg] ?: return

        val prefs = getSharedPreferences("soundbox_prefs", MODE_PRIVATE)
        if (!prefs.getBoolean("enable_$baseAppName", true)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        val fullMessage = listOf(title, bigText.ifEmpty { text })
            .filter { it.isNotBlank() }
            .joinToString(" - ")

        if (fullMessage.isBlank()) return

        // Prevent duplicate announcements within 4 seconds
        val now = System.currentTimeMillis()
        val msgHash = "$pkg:$fullMessage"
        if (msgHash == lastHash && (now - lastTime) < 4000) return

        val parsedAmount = extractReceivedAmount(fullMessage) ?: return

        lastHash = msgHash
        lastTime = now

        val finalAppName = if (baseAppName == "MobiKwik" &&
            fullMessage.contains("wallet", ignoreCase = true)
        ) {
            "MobiKwik Wallet"
        } else {
            baseAppName
        }

        dbHelper.insertTransaction(finalAppName, parsedAmount, fullMessage)
        sendBroadcast(Intent("com.soundbox.upiv2.NEW_PAYMENT"))

        val cleanAmountStr = if (parsedAmount % 1.0 == 0.0) {
            parsedAmount.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", parsedAmount)
        }

        val includeApp = prefs.getBoolean("announce_app_name", true)
        val speechText = if (includeApp) {
            "Received $cleanAmountStr rupees on $finalAppName"
        } else {
            "Received $cleanAmountStr rupees"
        }

        speakOut(speechText)
    }

    private fun extractReceivedAmount(message: String): Double? {
        val lower = message.lowercase(Locale.ROOT)

        // Ignore outgoing payments, requests, or promotional spam
        val ignoreWords = listOf(
            "paid to", "sent to", "debited", "requested", "request from",
            "cashback up to", "win up to", "offer", "reward", "failed", "declined"
        )
        if (ignoreWords.any { lower.contains(it) }) return null

        // Require clear incoming payment indicator
        val creditWords = listOf(
            "received", "credited", "paid you", "sent you", "added to", "money added"
        )
        if (creditWords.none { lower.contains(it) }) return null

        val pattern = Pattern.compile("(?:₹|rs\\.?|inr)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE)
        val matcher = pattern.matcher(message)
        if (matcher.find()) {
            val rawNum = matcher.group(1)?.replace(",", "") ?: return null
            val value = rawNum.toDoubleOrNull() ?: return null
            if (value > 0) return value
        }
        return null
    }

    private fun speakOut(text: String) {
        if (isTtsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "UPI_PAY_${System.currentTimeMillis()}")
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
