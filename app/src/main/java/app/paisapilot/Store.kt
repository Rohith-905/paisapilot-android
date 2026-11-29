package app.paisapilot

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

@Dao interface PilotDao {
    @Query("SELECT * FROM Account ORDER BY id") fun accounts(): Flow<List<Account>>
    @Query("SELECT * FROM Entry ORDER BY day DESC, id DESC") fun entries(): Flow<List<Entry>>
    @Query("SELECT * FROM Item ORDER BY type, due, id") fun items(): Flow<List<Item>>
    @Query("SELECT * FROM Candidate ORDER BY timestamp DESC") fun review(): Flow<List<Candidate>>
    @Query("SELECT * FROM MerchantRule") fun rules(): Flow<List<MerchantRule>>
    @Upsert suspend fun put(value: Account): Long
    @Query("UPDATE Account SET reported = :balance, reportedAt = :timestamp WHERE id = :id AND (reportedAt IS NULL OR reportedAt <= :timestamp)")
    suspend fun reportBalance(id: Long, balance: Long, timestamp: Long)
    @Upsert suspend fun put(value: Entry): Long
    @Upsert suspend fun put(value: Item): Long
    @Upsert suspend fun put(value: Candidate): Long
    @Upsert suspend fun put(value: MerchantRule)
    @Query("SELECT COUNT(*) FROM Entry WHERE account = :id OR destination = :id") suspend fun accountPostings(id: Long): Int
    @Delete suspend fun delete(value: Account)
    @Delete suspend fun delete(value: Entry)
    @Delete suspend fun delete(value: Item)
    @Delete suspend fun delete(value: Candidate)
    @Query("DELETE FROM Entry") suspend fun clearEntries()
    @Query("DELETE FROM Account") suspend fun clearAccounts()
    @Query("DELETE FROM Item") suspend fun clearItems()
    @Query("DELETE FROM Candidate") suspend fun clearCandidates()
    @Query("DELETE FROM MerchantRule") suspend fun clearRules()
}

@Database(entities = [Account::class, Entry::class, Item::class, Candidate::class, MerchantRule::class], version = 2)
abstract class PilotDb : RoomDatabase() { abstract fun dao(): PilotDao }

val migration1To2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Account ADD COLUMN reported INTEGER")
        db.execSQL("ALTER TABLE Account ADD COLUMN reportedAt INTEGER")
    }
}

@Module @InstallIn(SingletonComponent::class)
object LocalModule {
    @Provides @Singleton fun db(@ApplicationContext context: Context): PilotDb =
        Room.databaseBuilder(context, PilotDb::class.java, "paisapilot.db").addMigrations(migration1To2).build()
}
