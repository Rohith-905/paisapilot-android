package app.paisapilot

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import javax.inject.Singleton

@HiltAndroidApp class PilotApp : Application()
val Context.preferences by preferencesDataStore("settings")

@Entity
data class Account(@PrimaryKey(autoGenerate = true) val id: Long = 0, val label: String, val kind: String, val masked: String, val opening: Long)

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

@Dao interface PilotDao {
    @Query("SELECT * FROM Account ORDER BY id") fun accounts(): Flow<List<Account>>
    @Query("SELECT * FROM Entry ORDER BY day DESC, id DESC") fun entries(): Flow<List<Entry>>
    @Query("SELECT * FROM Item ORDER BY type, due, id") fun items(): Flow<List<Item>>
    @Query("SELECT * FROM Candidate ORDER BY timestamp DESC") fun review(): Flow<List<Candidate>>
    @Query("SELECT * FROM MerchantRule") fun rules(): Flow<List<MerchantRule>>
    @Upsert suspend fun put(value: Account): Long
    @Upsert suspend fun put(value: Entry): Long
    @Upsert suspend fun put(value: Item): Long
    @Upsert suspend fun put(value: Candidate): Long
    @Upsert suspend fun put(value: MerchantRule)
    @Delete suspend fun delete(value: Entry)
    @Delete suspend fun delete(value: Item)
    @Delete suspend fun delete(value: Candidate)
    @Query("DELETE FROM Entry") suspend fun clearEntries()
    @Query("DELETE FROM Account") suspend fun clearAccounts()
    @Query("DELETE FROM Item") suspend fun clearItems()
    @Query("DELETE FROM Candidate") suspend fun clearCandidates()
    @Query("DELETE FROM MerchantRule") suspend fun clearRules()
}

@Database(entities = [Account::class, Entry::class, Item::class, Candidate::class, MerchantRule::class], version = 1)
abstract class PilotDb : RoomDatabase() { abstract fun dao(): PilotDao }

@Module @InstallIn(SingletonComponent::class)
object LocalModule {
    @Provides @Singleton fun db(@ApplicationContext context: Context): PilotDb =
        Room.databaseBuilder(context, PilotDb::class.java, "paisapilot.db").build()
}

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
