package app.paisapilot

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun onboardingAndManualPostingWorkWithoutSmsOrInternet() {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Set up your money tracker").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Set up your money tracker").assertIsDisplayed()
        val context = compose.activity
        assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED, context.checkSelfPermission(android.Manifest.permission.INTERNET))
        assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED, context.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS))

        compose.onNodeWithText("Add account").performScrollTo().performClick()
        compose.onNodeWithText("Account name").performTextInput("Synthetic bank")
        compose.onNodeWithText("Save", ignoreCase = true).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Start tracking") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Start tracking").performScrollTo().performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Add transaction").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Add transaction").performScrollTo().performClick()
        compose.onNodeWithText("Amount (₹)").performTextInput("12.50")
        compose.onNodeWithText("Merchant", substring = false).performScrollTo().performTextInput("Synthetic shop")
        compose.onNodeWithText("Save", ignoreCase = true).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Synthetic shop · ₹12.50").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Synthetic shop · ₹12.50").performScrollTo().assertIsDisplayed()
    }

    @Test fun ledgerSurvivesDatabaseReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "ledger-test.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, PilotDb::class.java, name).addMigrations(migration1To2).build()
        try {
            open().using { db ->
                val source = db.dao().put(Account(label = "Demo bank", kind = "BANK", masked = "1234", opening = 50_000))
                val destination = db.dao().put(Account(label = "Cash", kind = "CASH", masked = "", opening = 0))
                db.dao().put(Entry(amount = 10_000, kind = Kind.ATM.name, account = source, destination = destination, day = 0,
                    merchant = "", category = "Miscellaneous", note = "", reference = ""))
            }
            open().using { db ->
                val data = Data(accounts = db.dao().accounts().first(), entries = db.dao().entries().first())
                assertEquals(listOf(40_000L, 10_000L), data.accounts.map(data::balance))
                assertEquals(0L, data.entries.map(Entry::posting).totals().expenses)
            }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun accountMigrationPreservesOpeningBalance() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        val location = context.getDatabasePath(name)
        context.deleteDatabase(name)
        try {
            Room.databaseBuilder(context, PilotDb::class.java, name).build().using {
                it.dao().put(Account(label = "Demo", kind = "BANK", masked = "1234", opening = 11_000))
            }
            SQLiteDatabase.openDatabase(location.path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
                old.execSQL("CREATE TABLE Account_v1 (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, label TEXT NOT NULL, kind TEXT NOT NULL, masked TEXT NOT NULL, opening INTEGER NOT NULL)")
                old.execSQL("INSERT INTO Account_v1 SELECT id, label, kind, masked, opening FROM Account")
                old.execSQL("DROP TABLE Account")
                old.execSQL("ALTER TABLE Account_v1 RENAME TO Account")
                old.version = 1
            }
            Room.databaseBuilder(context, PilotDb::class.java, name).addMigrations(migration1To2).build().using {
                val account = it.dao().accounts().first().single()
                assertEquals(11_000L, account.opening)
                assertNull(account.reported)
            }
        } finally { context.deleteDatabase(name) }
    }
}

private inline fun <T> PilotDb.using(action: (PilotDb) -> T): T =
    try { action(this) } finally { close() }
