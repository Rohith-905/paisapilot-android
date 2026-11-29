package app.paisapilot

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity
data class Account(@PrimaryKey(autoGenerate = true) val id: Long = 0, val label: String, val kind: String, val masked: String, val opening: Long,
    val reported: Long? = null, val reportedAt: Long? = null)

@Entity(indices = [Index("account"), Index("reference"), Index("day")])
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Long, val kind: String, val account: Long, val destination: Long?,
    val day: Long, val merchant: String, val category: String, val note: String,
    val reference: String, val source: String = "Manual", val received: Long = 0
) {
    fun posting() = Posting(amount, Kind.valueOf(kind), account, destination, day, category)
}

@Entity
data class Item(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val type: String,
    val label: String, val amount: Long, val progress: Long, val due: Long?
)

@Entity
data class Candidate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val amount: Long,
    val incoming: Boolean, val masked: String, val merchant: String,
    val reference: String, val timestamp: Long, val source: String,
    val bank: String, val state: String, val balance: Long?,
    val method: String = "", val day: Long? = null
)

@Entity data class MerchantRule(@PrimaryKey val merchant: String, val category: String)

val categories = listOf("Food", "Groceries", "Shopping", "Transport", "Fuel", "Rent", "Utilities", "Entertainment", "Healthcare", "Education", "Fitness", "Travel", "Salary", "Investments", "Subscriptions", "Miscellaneous")
private val merchantKeywords = linkedMapOf(
    "Food" to listOf("swiggy", "zomato", "restaurant", "cafe"),
    "Groceries" to listOf("blinkit", "bigbasket", "grocery", "dmart", "zepto"),
    "Transport" to listOf("uber", "rapido", "metro", "ola cab"),
    "Fuel" to listOf("hpcl", "indian oil", "bpcl", "fuel"),
    "Subscriptions" to listOf("netflix", "spotify", "subscription"),
    "Entertainment" to listOf("bookmyshow", "cinema", "pvr"),
    "Healthcare" to listOf("pharmacy", "apollo", "hospital", "tata 1mg"),
    "Utilities" to listOf("electricity", "broadband", "airtel", "water bill"),
    "Shopping" to listOf("amazon", "flipkart", "myntra", "ajio"),
    "Education" to listOf("school fee", "udemy", "coursera"),
    "Fitness" to listOf("cult.fit", "gym", "fitness"),
    "Travel" to listOf("irctc", "indigo", "makemytrip", "hotel"),
    "Rent" to listOf("rent payment"),
    "Salary" to listOf("salary", "payroll"),
    "Investments" to listOf("zerodha", "mutual fund", "groww")
)

fun categorize(merchant: String, rules: List<MerchantRule>): String {
    val key = merchant.trim().lowercase()
    return rules.firstOrNull { it.merchant == key }?.category
        ?: merchantKeywords.entries.firstOrNull { (_, words) -> words.any(key::contains) }?.key
        ?: "Miscellaneous"
}
