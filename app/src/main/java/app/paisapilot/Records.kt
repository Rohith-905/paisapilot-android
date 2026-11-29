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
fun categorize(merchant: String, rules: List<MerchantRule>): String {
    val key = merchant.trim().lowercase()
    return rules.firstOrNull { it.merchant == key }?.category ?: when {
        listOf("swiggy", "zomato", "restaurant").any(key::contains) -> "Food"
        listOf("blinkit", "bigbasket", "grocery").any(key::contains) -> "Groceries"
        listOf("uber", "rapido", "metro").any(key::contains) -> "Transport"
        listOf("netflix", "spotify").any(key::contains) -> "Subscriptions"
        "salary" in key -> "Salary"
        else -> "Miscellaneous"
    }
}
