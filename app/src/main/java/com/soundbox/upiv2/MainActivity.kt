package com.soundbox.upiv2

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var dbHelper: TransactionDbHelper
    private lateinit var tvTodayTotal: TextView
    private lateinit var tvSectionInfo: TextView
    private lateinit var btnEnablePermission: Button
    private lateinit var lvHistory: ListView
    private var tts: TextToSpeech? = null

    private var selectedApp = "ALL"
    private var selectedTab = "ALL" // ALL, DATE, MONTH, YEAR
    private var drillDownPeriod: String? = null
    private var drillDownType: String? = null

    private val paymentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshDashboard()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        dbHelper = TransactionDbHelper(this)
        tts = TextToSpeech(this, this)

        tvTodayTotal = findViewById(R.id.tvTodayTotal)
        tvSectionInfo = findViewById(R.id.tvSectionInfo)
        btnEnablePermission = findViewById(R.id.btnEnablePermission)
        lvHistory = findViewById(R.id.lvHistory)

        val prefs = getSharedPreferences("soundbox_prefs", MODE_PRIVATE)
        val cbAnnounceApp = findViewById<CheckBox>(R.id.cbAnnounceApp)
        cbAnnounceApp.isChecked = prefs.getBoolean("announce_app_name", true)
        cbAnnounceApp.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("announce_app_name", isChecked).apply()
        }

        btnEnablePermission.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnTestVoice).setOnClickListener {
            val testMsg = if (cbAnnounceApp.isChecked) {
                "Received 500 rupees on PhonePe"
            } else {
                "Received 500 rupees"
            }
            tts?.speak(testMsg, TextToSpeech.QUEUE_FLUSH, null, "TEST_VOICE")
        }

        // App filter buttons
        findViewById<Button>(R.id.btnAppAll).setOnClickListener { setAppFilter("ALL") }
        findViewById<Button>(R.id.btnAppPhonePe).setOnClickListener { setAppFilter("PhonePe") }
        findViewById<Button>(R.id.btnAppGPay).setOnClickListener { setAppFilter("GPay") }
        findViewById<Button>(R.id.btnAppPaytm).setOnClickListener { setAppFilter("Paytm") }
        findViewById<Button>(R.id.btnAppMobiKwik).setOnClickListener { setAppFilter("MobiKwik") }
        findViewById<Button>(R.id.btnAppWallet).setOnClickListener { setAppFilter("MobiKwik Wallet") }

        // Date / Month / Year tabs
        findViewById<Button>(R.id.btnTabAll).setOnClickListener { setTabMode("ALL") }
        findViewById<Button>(R.id.btnTabDate).setOnClickListener { setTabMode("DATE") }
        findViewById<Button>(R.id.btnTabMonth).setOnClickListener { setTabMode("MONTH") }
        findViewById<Button>(R.id.btnTabYear).setOnClickListener { setTabMode("YEAR") }
    }

    private fun setAppFilter(app: String) {
        selectedApp = app
        selectedTab = "ALL"
        drillDownPeriod = null
        drillDownType = null
        refreshDashboard()
    }

    private fun setTabMode(tab: String) {
        selectedTab = tab
        drillDownPeriod = null
        drillDownType = null
        refreshDashboard()
    }

    override fun onResume() {
        super.onResume()
        btnEnablePermission.visibility = if (isNotificationServiceEnabled()) View.GONE else View.VISIBLE
        val filter = IntentFilter("com.soundbox.upiv2.NEW_PAYMENT")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(paymentReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(paymentReceiver, filter)
        }
        refreshDashboard()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(paymentReceiver)
    }

    private fun refreshDashboard() {
        val todaySum = dbHelper.getTodayTotal()
        tvTodayTotal.text = String.format(Locale.US, "₹%.2f", todaySum)

        if (selectedTab == "ALL" || drillDownPeriod != null) {
            val records = dbHelper.getAllTransactions(selectedApp, drillDownPeriod, drillDownType)
            val label = when {
                drillDownPeriod != null -> "Transactions for $drillDownPeriod (${records.size})"
                selectedApp != "ALL" -> "$selectedApp Transactions (${records.size})"
                else -> "All Received Transactions (${records.size})"
            }
            tvSectionInfo.text = label

            val timeFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
            val displayItems = if (records.isEmpty()) {
                listOf("No payments recorded yet.\nIncoming PhonePe, GPay, Paytm & MobiKwik payments will appear here automatically.")
            } else {
                records.map { rec ->
                    val amt = String.format(Locale.US, "₹%.2f", rec.amount)
                    val time = timeFmt.format(Date(rec.timestamp))
                    "$amt  •  ${rec.appName}\n$time\n${rec.rawText}"
                }
            }

            lvHistory.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, displayItems)
            lvHistory.setOnItemClickListener { _, _, position, _ ->
                if (records.isNotEmpty() && position < records.size) {
                    val rec = records[position]
                    val cleanAmt = if (rec.amount % 1.0 == 0.0) rec.amount.toInt().toString() else String.format(Locale.US, "%.2f", rec.amount)
                    tts?.speak("Received $cleanAmt rupees on ${rec.appName}", TextToSpeech.QUEUE_FLUSH, null, "REPLAY")
                }
            }
        } else {
            // Grouped Date-wise, Month-wise, or Year-wise summary
            val summaries = dbHelper.getGroupedSummary(selectedTab)
            tvSectionInfo.text = when (selectedTab) {
                "DATE" -> "Date-Wise Totals (Tap any date to view transactions)"
                "MONTH" -> "Month-Wise Totals (Tap any month to view transactions)"
                "YEAR" -> "Year-Wise Totals (Tap any year to view transactions)"
                else -> "Summary"
            }

            val displayItems = if (summaries.isEmpty()) {
                listOf("No data available yet.")
            } else {
                summaries.map { sum ->
                    val amt = String.format(Locale.US, "₹%.2f", sum.totalAmount)
                    "${sum.periodLabel}   —   $amt  (${sum.count} txns)"
                }
            }

            lvHistory.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, displayItems)
            lvHistory.setOnItemClickListener { _, _, position, _ ->
                if (summaries.isNotEmpty() && position < summaries.size) {
                    drillDownType = selectedTab
                    drillDownPeriod = summaries[position].periodLabel
                    refreshDashboard()
                }
            }
        }
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val pkgName = packageName
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        if (!TextUtils.isEmpty(flat)) {
            val names = flat.split(":")
            for (name in names) {
                val cn = ComponentName.unflattenFromString(name)
                if (cn != null && TextUtils.equals(pkgName, cn.packageName)) {
                    return true
                }
            }
        }
        return false
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("en", "IN")
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
