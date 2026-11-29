package app.paisapilot

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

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
        sender.uppercase().split('-').firstNotNullOfOrNull(banks::get)?.let { parse(body, whenMs, "SMS", it) }

    fun supportsNotification(pkg: String) = pkg in apps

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
