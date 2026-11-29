package app.paisapilot

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

val nameKey = stringPreferencesKey("name")
val themeKey = stringPreferencesKey("theme")
val incomeKey = longPreferencesKey("monthly_income")
val budgetKey = longPreferencesKey("monthly_budget")
val savingsKey = longPreferencesKey("monthly_savings")
val salaryKey = intPreferencesKey("salary_day")
val resetKey = intPreferencesKey("reset_day")
val alertsKey = stringPreferencesKey("alert_thresholds")

data class Data(
    val accounts: List<Account> = emptyList(), val entries: List<Entry> = emptyList(),
    val items: List<Item> = emptyList(), val review: List<Candidate> = emptyList(),
    val rules: List<MerchantRule> = emptyList()
) {
    fun balance(account: Account) = account.opening + entries.sumOf { it.posting().delta(account.id) }
}

@HiltViewModel class PilotModel @Inject constructor(
    private val application: Application, val db: PilotDb, val ingest: Ingest
) : AndroidViewModel(application) {
    private val dao = db.dao()
    val preferences = application.preferences.data.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val data = combine(dao.accounts(), dao.entries(), dao.items(), dao.review(), dao.rules(), ::Data)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Data())
    val status = MutableStateFlow<String?>(null)

    fun task(action: suspend () -> Unit) {
        viewModelScope.launch {
            try { action() }
            catch (failure: kotlinx.coroutines.CancellationException) { throw failure }
            catch (_: Exception) { status.value = "Could not complete the operation. Check your inputs and permissions." }
        }
    }
    fun settings(action: (MutablePreferences) -> Unit) = task { application.preferences.edit(action) }
    fun account(value: Account) = task { dao.put(value) }
    fun remove(value: Account) = task {
        db.withTransaction {
            if (dao.accountPostings(value.id) == 0) dao.delete(value)
            else status.value = "This account has transactions. Move or remove those transactions before deleting it."
        }
    }
    fun item(value: Item) = task { dao.put(value) }
    fun remove(value: Item) = task { dao.delete(value) }
    fun remove(value: Entry) = task { dao.delete(value) }
    fun discard(value: Candidate) = task { dao.delete(value) }
    fun post(value: Entry, remember: Boolean, candidate: Candidate? = null) = task {
        db.withTransaction {
            val accounts = dao.accounts().first()
            require(accounts.any { it.id == value.account } && value.amount > 0)
            if (value.destination != null) require(accounts.any { it.id == value.destination } && value.destination != value.account)
            dao.put(value)
            if (remember && value.merchant.isNotBlank()) dao.put(MerchantRule(value.merchant.trim().lowercase(), value.category))
            if (candidate != null) dao.delete(candidate)
        }
    }
    fun wipe() = task {
        application.preferences.edit { it.clear() }
        db.withTransaction {
            dao.clearEntries(); dao.clearAccounts(); dao.clearItems(); dao.clearCandidates(); dao.clearRules()
        }
        withContext(Dispatchers.IO) { java.io.File(application.cacheDir, "reports").deleteRecursively() }
    }
    fun io(action: suspend (Context) -> Unit) = task { withContext(Dispatchers.IO) { action(application) } }
}
