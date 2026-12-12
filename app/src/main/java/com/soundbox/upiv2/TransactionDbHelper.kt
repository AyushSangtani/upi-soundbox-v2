package com.soundbox.upiv2

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PaymentRecord(
    val id: Long,
    val appName: String,
    val amount: Double,
    val rawText: String,
    val timestamp: Long,
    val dateStr: String,
    val monthStr: String,
    val yearStr: String
)

data class PeriodSummary(
    val periodLabel: String,
    val totalAmount: Double,
    val count: Int
)

class TransactionDbHelper(context: Context) :
    SQLiteOpenHelper(context, "upi_soundbox_v2.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                app_name TEXT NOT NULL,
                amount REAL NOT NULL,
                raw_text TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                date_str TEXT NOT NULL,
                month_str TEXT NOT NULL,
                year_str TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS transactions")
        onCreate(db)
    }

    fun insertTransaction(appName: String, amount: Double, rawText: String): Long {
        val now = System.currentTimeMillis()
        val dateObj = Date(now)
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(dateObj)
        val monthStr = SimpleDateFormat("yyyy-MM", Locale.US).format(dateObj)
        val yearStr = SimpleDateFormat("yyyy", Locale.US).format(dateObj)

        val values = ContentValues().apply {
            put("app_name", appName)
            put("amount", amount)
            put("raw_text", rawText)
            put("timestamp", now)
            put("date_str", dateStr)
            put("month_str", monthStr)
            put("year_str", yearStr)
        }
        return writableDatabase.insert("transactions", null, values)
    }

    fun getTodayTotal(): Double {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val cursor = readableDatabase.rawQuery(
            "SELECT SUM(amount) FROM transactions WHERE date_str = ?",
            arrayOf(today)
        )
        var total = 0.0
        if (cursor.moveToFirst()) {
            total = cursor.getDouble(0)
        }
        cursor.close()
        return total
    }

    fun getAllTransactions(appFilter: String = "ALL", periodFilter: String? = null, periodType: String? = null): List<PaymentRecord> {
        val list = mutableListOf<PaymentRecord>()
        val conditions = mutableListOf<String>()
        val args = mutableListOf<String>()

        if (appFilter != "ALL") {
            conditions.add("app_name = ?")
            args.add(appFilter)
        }
        if (periodFilter != null && periodType != null) {
            val col = when (periodType) {
                "DATE" -> "date_str"
                "MONTH" -> "month_str"
                "YEAR" -> "year_str"
                else -> "date_str"
            }
            conditions.add("$col = ?")
            args.add(periodFilter)
        }

        val whereClause = if (conditions.isNotEmpty()) "WHERE " + conditions.joinToString(" AND ") else ""
        val cursor = readableDatabase.rawQuery(
            "SELECT id, app_name, amount, raw_text, timestamp, date_str, month_str, year_str FROM transactions $whereClause ORDER BY timestamp DESC",
            args.toTypedArray()
        )

        while (cursor.moveToNext()) {
            list.add(
                PaymentRecord(
                    id = cursor.getLong(0),
                    appName = cursor.getString(1),
                    amount = cursor.getDouble(2),
                    rawText = cursor.getString(3),
                    timestamp = cursor.getLong(4),
                    dateStr = cursor.getString(5),
                    monthStr = cursor.getString(6),
                    yearStr = cursor.getString(7)
                )
            )
        }
        cursor.close()
        return list
    }

    fun getGroupedSummary(groupType: String): List<PeriodSummary> {
        val col = when (groupType) {
            "DATE" -> "date_str"
            "MONTH" -> "month_str"
            "YEAR" -> "year_str"
            else -> "date_str"
        }
        val list = mutableListOf<PeriodSummary>()
        val cursor = readableDatabase.rawQuery(
            "SELECT $col, SUM(amount), COUNT(*) FROM transactions GROUP BY $col ORDER BY $col DESC",
            null
        )
        while (cursor.moveToNext()) {
            list.add(
                PeriodSummary(
                    periodLabel = cursor.getString(0),
                    totalAmount = cursor.getDouble(1),
                    count = cursor.getInt(2)
                )
            )
        }
        cursor.close()
        return list
    }
}
