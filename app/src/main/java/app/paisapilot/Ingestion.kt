package app.paisapilot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.datastore.preferences.core.*
import androidx.room.withTransaction
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton
import java.time.*

val started = longPreferencesKey("onboarded_at")
val smsEnabled = booleanPreferencesKey("sms")
val notificationsEnabled = booleanPreferencesKey("financial_notifications")
val matchMinutes = intPreferencesKey("match_minutes")

@Singleton class Ingest @Inject constructor(private val db: PilotDb) {
    private val dao get() = db.dao()
    suspend fun accept(value: Candidate, minutes: Int, selected: Account? = null) = db.withTransaction {
        val account = selected ?: dao.accounts().first().singleOrNull {
            value.masked.isNotBlank() && it.masked == value.masked
        }
        if (account != null && account.kind == "BANK" && value.balance != null && value.state == "Success") {
            dao.reportBalance(account.id, value.balance, value.timestamp)
        }
        val existing = if (account == null) emptyList() else dao.entries().first().filter {
            possibleDuplicate(it, value, account.id, minutes.toLong() * 60_000)
        }
        val exact = existing.any { value.reference.isNotBlank() && it.reference.equals(value.reference, true) }
        if (exact && selected == null) return@withTransaction
        if (value.state != "Success" || account == null || (selected == null && (existing.isNotEmpty() || value.reference.isBlank()))) {
            val flagged = if (existing.isNotEmpty()) value.copy(state = "Possible duplicate") else value
            if (dao.review().first().none { it.copy(id = 0) == flagged.copy(id = 0) }) dao.put(flagged)
            return@withTransaction
        }
        val kind = when {
            value.incoming && account.kind == "CARD" -> Kind.REFUND
            value.incoming -> Kind.INCOME
            account.kind == "CARD" -> Kind.CARD_PURCHASE
            else -> Kind.EXPENSE
        }
        val day = value.day ?: Instant.ofEpochMilli(value.timestamp).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        dao.put(Entry(amount = value.amount, kind = kind.name, account = account.id, destination = null, day = day,
            merchant = value.merchant, category = categorize(value.merchant, dao.rules().first()), note = value.bank,
            reference = value.reference, source = value.source, received = value.timestamp))
        if (value.id != 0L) dao.delete(value)
    }
}

private val ingestionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ ->
    // Financial alert contents and exception metadata are intentionally omitted.
})

@AndroidEntryPoint class SmsReceiver : BroadcastReceiver() {
    @Inject lateinit var ingest: Ingest
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val first = messages.firstOrNull() ?: return
        val pending = goAsync()
        ingestionScope.launch {
            try {
                val settings = context.preferences.data.first()
                val onboarded = settings[started] ?: return@launch
                if (settings[smsEnabled] != true || first.timestampMillis < onboarded) return@launch
                AlertParser.sms(first.originatingAddress.orEmpty(), messages.joinToString("") { it.messageBody.orEmpty() }, first.timestampMillis)
                    ?.let { ingest.accept(it, settings[matchMinutes] ?: 5) }
            } finally { pending.finish() }
        }
    }
}

@AndroidEntryPoint class PaymentListener : NotificationListenerService() {
    @Inject lateinit var ingest: Ingest
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!AlertParser.supportsNotification(sbn.packageName)) return
        val extras = sbn.notification.extras
        val body = listOf(android.app.Notification.EXTRA_TITLE, android.app.Notification.EXTRA_BIG_TEXT, android.app.Notification.EXTRA_TEXT)
            .mapNotNull { extras.getCharSequence(it)?.toString() }.distinct().joinToString(" ")
        val parsed = AlertParser.notification(sbn.packageName, body, sbn.postTime) ?: return
        ingestionScope.launch {
            val settings = preferences.data.first()
            val onboarded = settings[started] ?: return@launch
            if (settings[notificationsEnabled] == true && sbn.postTime >= onboarded) ingest.accept(parsed, settings[matchMinutes] ?: 5)
        }
    }
}

suspend fun importSms(context: Context, start: Long, end: Long, ingest: Ingest, minutes: Int): Int = withContext(Dispatchers.IO) {
    var matched = 0
    context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf("address", "body", "date"),
        "date >= ? AND date < ?", arrayOf(start.toString(), end.toString()), "date ASC")?.use { cursor: Cursor ->
        while (cursor.moveToNext()) {
            AlertParser.sms(cursor.getString(0).orEmpty(), cursor.getString(1).orEmpty(), cursor.getLong(2))?.let {
                ingest.accept(it, minutes)
                matched++
            }
        }
    }
    matched
}
