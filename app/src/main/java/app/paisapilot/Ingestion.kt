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
import java.time.format.DateTimeFormatter
import kotlin.math.abs

val started = longPreferencesKey("onboarded_at")
val smsEnabled = booleanPreferencesKey("sms")
val notificationsEnabled = booleanPreferencesKey("financial_notifications")
val matchMinutes = intPreferencesKey("match_minutes")

object AlertParser {
    private val banks = linkedMapOf("HDFCBK" to "HDFC", "SBIINB" to "SBI", "SBIPSG" to "SBI", "ICICIB" to "ICICI",
        "AXISBK" to "Axis", "KOTAKB" to "Kotak", "IDFCFB" to "IDFC FIRST", "YESBNK" to "YES BANK", "BOBMSG" to "Bank of Baroda")
    private val apps = mapOf("com.phonepe.app" to "PhonePe", "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "net.one97.paytm" to "Paytm", "in.org.npci.upiapp" to "BHIM", "com.snapwork.hdfc" to "HDFC",
        "com.csam.icici.bank.imobile" to "ICICI", "com.axis.mobile" to "Axis")
    private val amount = Regex("""(?:₹|INR\s*|Rs\.?\s*)\s*([\d,]+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
    private val debit = Regex("""\b(debited|paid|spent|withdrawn|sent)\b""", RegexOption.IGNORE_CASE)
    private val credit = Regex("""\b(credited|received|refunded)\b""", RegexOption.IGNORE_CASE)
    private val excluded = Regex("""\b(otp|one.time password|verification code|login alert|cashback offer|pre.approved)\b""", RegexOption.IGNORE_CASE)
    private val mask = Regex("""(?:a/c|acct|account|card)(?:\s+(?:no\.?|ending))?[\s:*xX-]*(\d{3,6})\b""", RegexOption.IGNORE_CASE)
    private val ref = Regex("""(?:UPI\s*ref(?:erence)?|UTR|RRN|ref(?:erence)?|txn id)[:. #]*(?:no\.?\s*)?([a-z0-9]{6,24})\b""", RegexOption.IGNORE_CASE)
    private val party = Regex("""\b(?:to|from|at)\s+([a-z][a-z0-9 @._&-]{1,46}?)(?=\s+(?:on|via|upi|ref|avl|utr)\b|[.;\n]|$)""", RegexOption.IGNORE_CASE)
    private val available = Regex("""(?:avl|available)\s*(?:bal(?:ance)?)?[.: ]*""", RegexOption.IGNORE_CASE)
    private val method = Regex("""\b(UPI|IMPS|NEFT|RTGS|ATM|POS)\b""", RegexOption.IGNORE_CASE)
    private val date = Regex("""\bon\s+(\d{2}[-/]\d{2}[-/]\d{2,4})\b""", RegexOption.IGNORE_CASE)

    fun sms(sender: String, body: String, whenMs: Long): Candidate? =
        banks[sender.substringAfterLast('-').uppercase()]?.let { parse(body, whenMs, "SMS", it) }

    fun notification(pkg: String, body: String, whenMs: Long): Candidate? =
        apps[pkg]?.let { parse(body, whenMs, "Notification", it) }

    private fun parse(body: String, timestamp: Long, source: String, bank: String): Candidate? {
        if (excluded.containsMatchIn(body)) return null
        val value = amount.find(body)?.groupValues?.get(1)?.let(::paise)?.takeIf { it > 0 } ?: return null
        val incoming = credit.containsMatchIn(body)
        val outgoing = debit.containsMatchIn(body)
        val state = when {
            Regex("""\b(failed|declined|unsuccessful)\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "Failed"
            Regex("""\b(pending|processing)\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "Pending"
            incoming == outgoing -> return null
            Regex("""\b(atm|withdrawn|repayment|own account|transferred|credit card payment|refund|refunded)\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "Needs classification"
            else -> "Success"
        }
        val reported = available.find(body)?.let { amount.find(body, it.range.last + 1)?.groupValues?.get(1)?.let(::paise) }
        val day = date.find(body)?.groupValues?.get(1)?.replace('/', '-')?.let {
            runCatching { LocalDate.parse(it, DateTimeFormatter.ofPattern(if (it.length == 8) "dd-MM-uu" else "dd-MM-uuuu")).toEpochDay() }.getOrNull()
        }
        return Candidate(amount = value, incoming = incoming, masked = mask.find(body)?.groupValues?.get(1).orEmpty(),
            merchant = party.find(body)?.groupValues?.get(1)?.trim().orEmpty(),
            reference = ref.find(body)?.groupValues?.get(1)?.uppercase().orEmpty(), timestamp = timestamp,
            source = source, bank = bank, state = state, balance = reported, method = method.find(body)?.value.orEmpty(), day = day)
    }
}

fun possibleDuplicate(entry: Entry, candidate: Candidate, account: Long, window: Long): Boolean {
    if (entry.account != account || entry.amount != candidate.amount || entry.posting().kind.inflow != candidate.incoming) return false
    if (entry.reference.isNotBlank() && candidate.reference.isNotBlank()) return entry.reference.equals(candidate.reference, true)
    return entry.source != candidate.source && entry.received > 0 && abs(entry.received - candidate.timestamp) <= window &&
        entry.merchant.isNotBlank() && entry.merchant.equals(candidate.merchant, true)
}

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

private val ingestionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
