@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.paisapilot

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate

@AndroidEntryPoint class MainActivity : ComponentActivity() {
    private val model by viewModels<PilotModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        scheduleReminders(this)
        setContent { Pilot(model) }
    }
}

private val tabs = listOf("Home", "Transactions", "Budgets", "Analytics", "More")
private val icons = listOf(Icons.Default.Home, Icons.Default.List, Icons.Default.CheckCircle, Icons.Default.Info, Icons.Default.MoreVert)

@Composable private fun Pilot(model: PilotModel) {
    val settings by model.preferences.collectAsStateWithLifecycle()
    val data by model.data.collectAsStateWithLifecycle()
    val status by model.status.collectAsStateWithLifecycle()
    val preferences = settings ?: return
    val dark = when (preferences[themeKey]) { "Dark" -> true; "Light" -> false; else -> isSystemInDarkTheme() }
    val colors = if (dark) darkColorScheme(primary = Color(0xFF66E4B3), background = Color(0xFF0C1524), surface = Color(0xFF152238))
    else lightColorScheme(primary = Color(0xFF00684C), background = Color(0xFFF4F7F9), surface = Color.White)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var more by rememberSaveable { mutableStateOf("") }
    var accountEditor by remember { mutableStateOf<Account?>(null) }
    var transactionEditor by remember { mutableStateOf<Entry?>(null) }
    var review by remember { mutableStateOf<Candidate?>(null) }
    val onboarding = preferences[started] == null
    val today = LocalDate.now()
    val (start, end) = cycle(today, preferences[resetKey] ?: 1)
    val current = data.entries.filter { it.day in start.toEpochDay() until end.toEpochDay() }
    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = colors.background,
            topBar = { TopAppBar(title = { Text(if (onboarding || tab == 0) "PaisaPilot" else more.takeIf { tab == 4 && it.isNotEmpty() } ?: tabs[tab]) },
                navigationIcon = { if (tab == 4 && more.isNotEmpty() && !onboarding) IconButton(onClick = { more = "" }) { Icon(Icons.Default.ArrowBack, "Back") } }) },
            bottomBar = { if (!onboarding) NavigationBar {
                tabs.forEachIndexed { index, label ->
                    NavigationBarItem(selected = tab == index, onClick = { tab = index; more = "" },
                        icon = { Icon(icons[index], null) }, label = { Text(label) })
                }
            } }
        ) { padding ->
            Column(Modifier.padding(padding).widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onboarding) {
                    Text("Set up your money tracker", style = MaterialTheme.typography.headlineMedium)
                    Text("Your financial data stays on this device. Add a bank account, cash balance or card to begin.")
                    Profile(preferences, model, onboarding = true, canStart = data.accounts.isNotEmpty())
                    Accounts(data) { accountEditor = it }
                    Permissions(preferences, model)
                } else when (tab) {
                    0 -> Home(data, current, preferences, today, start, end) {
                        if (data.accounts.isEmpty()) accountEditor = newAccount()
                        else transactionEditor = blankEntry(data.accounts.first().id)
                    }
                    1 -> Transactions(data, { accountEditor = newAccount() }, { transactionEditor = it })
                    2 -> Budgets(data, current, preferences, model)
                    3 -> Analytics(data, current, start, end, preferences)
                    4 -> when (more) {
                        "" -> listOf("Accounts", "Savings goals", "Loan balances", "Loans and EMIs", "Lending and borrowing",
                            "Investments", "Subscriptions", "Bills", "Card payments", "Categories", "Review inbox", "Reports and backup", "Settings")
                            .forEach { label -> OutlinedButton(onClick = { more = label }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (label == "Review inbox") "$label (${data.review.size})" else label)
                            } }
                        "Accounts" -> Accounts(data) { accountEditor = it }
                        "Categories" -> CategoryEditor(data, model)
                        "Review inbox" -> {
                            if (data.review.isEmpty()) Text("No alerts to review.")
                            data.review.forEach { candidate ->
                                Panel("${candidate.bank} · ${candidate.state}") {
                                    Text("${money(candidate.amount)} · ${candidate.merchant}")
                                    candidate.balance?.let { Text("Bank-reported balance at alert time · ${money(it)}") }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (data.accounts.isNotEmpty() && candidate.state !in setOf("Failed", "Pending"))
                                            Button(onClick = {
                                                review = candidate
                                                transactionEditor = blankEntry(data.accounts.firstOrNull { it.masked == candidate.masked }?.id ?: data.accounts.first().id).copy(
                                                    amount = candidate.amount, kind = if (candidate.incoming) Kind.INCOME.name else Kind.EXPENSE.name,
                                                    merchant = candidate.merchant, reference = candidate.reference,
                                                    day = candidate.day ?: java.time.Instant.ofEpochMilli(candidate.timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay(),
                                                    source = candidate.source, received = candidate.timestamp,
                                                    category = categorize(candidate.merchant, data.rules)
                                                )
                                            }) { Text("Review and add") }
                                        TextButton(onClick = { model.discard(candidate) }) { Text("Dismiss") }
                                    }
                                }
                            }
                        }
                        "Settings" -> {
                            Profile(preferences, model, onboarding = false, canStart = true)
                            Permissions(preferences, model)
                            DeleteData(model)
                        }
                        "Reports and backup" -> FileActions(model, data, preferences)
                        else -> Items(more, data, model)
                    }
                }
            }
        }
        accountEditor?.let { value ->
            AccountEditor(value, { accountEditor = null },
                save = { model.account(it); accountEditor = null },
                delete = { model.remove(value); accountEditor = null })
        }
        transactionEditor?.let { value ->
            EntryEditor(value, data, { transactionEditor = null; review = null },
                onSave = { result, remember ->
                    model.post(result, remember, review)
                    transactionEditor = null
                    review = null
                },
                onDelete = { model.remove(value); transactionEditor = null })
        }
        status?.let { message ->
            AlertDialog(onDismissRequest = { model.status.value = null }, text = { Text(message) },
                confirmButton = { TextButton(onClick = { model.status.value = null }) { Text("OK") } })
        }
    }
}

@Composable private fun Profile(p: Preferences, model: PilotModel, onboarding: Boolean, canStart: Boolean) {
    var name by remember(p[nameKey]) { mutableStateOf(p[nameKey].orEmpty()) }
    var income by remember(p[incomeKey]) { mutableStateOf(rupees(p[incomeKey])) }
    var budget by remember(p[budgetKey]) { mutableStateOf(rupees(p[budgetKey])) }
    var savings by remember(p[savingsKey]) { mutableStateOf(rupees(p[savingsKey])) }
    var salary by remember(p[salaryKey]) { mutableStateOf(p[salaryKey]?.toString().orEmpty()) }
    var reset by remember(p[resetKey]) { mutableStateOf((p[resetKey] ?: 1).toString()) }
    var window by remember(p[matchMinutes]) { mutableStateOf((p[matchMinutes] ?: 5).toString()) }
    var thresholds by remember(p[alertsKey]) { mutableStateOf(p[alertsKey] ?: "75,90,100") }
    var theme by remember(p[themeKey]) { mutableStateOf(p[themeKey] ?: "System") }
    Panel("Preferences") {
        Field("Name (optional)", name) { name = it }
        Field("Expected monthly income (₹)", income) { income = it }
        Field("Monthly budget (₹)", budget) { budget = it }
        Field("Monthly savings target (₹)", savings) { savings = it }
        Field("Salary day (1–31)", salary) { salary = it }
        Field("Budget reset day (1–31)", reset) { reset = it }
        if (!onboarding) {
            Field("Duplicate review window in minutes", window) { window = it }
            Field("Budget alert percentages, comma separated", thresholds) { thresholds = it }
        }
        Choice("Theme", theme, listOf("System", "Light", "Dark")) { theme = it; model.settings { it[themeKey] = theme } }
        val valid = listOf(income, budget, savings).all { it.isBlank() || (paise(it) ?: -1) >= 0 } &&
            (salary.isBlank() || (salary.toIntOrNull() ?: 0) in 1..31) && (reset.toIntOrNull() ?: 0) in 1..31 &&
            (window.toIntOrNull() ?: 0) in 1..120 && thresholds.split(',').all { (it.trim().toIntOrNull() ?: 0) in 1..200 }
        Button(enabled = valid && canStart, onClick = {
            model.settings {
                it[nameKey] = name.trim(); it[incomeKey] = paise(income) ?: 0
                it[budgetKey] = paise(budget) ?: 0; it[savingsKey] = paise(savings) ?: 0
                it[salaryKey] = salary.toIntOrNull() ?: 0; it[resetKey] = reset.toInt()
                it[themeKey] = theme; it[matchMinutes] = window.toInt(); it[alertsKey] = thresholds
                if (onboarding) it[started] = System.currentTimeMillis()
            }
        }) { Text(if (onboarding) "Start tracking" else "Save preferences") }
    }
}

@Composable private fun Permissions(p: Preferences, model: PilotModel) {
    val context = LocalContext.current
    val sms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        model.settings { it[smsEnabled] = allowed }
        if (!allowed) model.status.value = "SMS permission denied. You can continue with manual transactions."
    }
    val reminder = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        model.status.value = if (allowed) "Reminder notifications enabled." else "You can still see upcoming bills in PaisaPilot."
    }
    Panel("Optional permissions") {
        Text("SMS tracking reads supported incoming bank alerts. Historical SMS requires separate consent.")
        Button(onClick = {
            if (p[smsEnabled] == true) model.settings { it[smsEnabled] = false }
            else sms.launch(Manifest.permission.RECEIVE_SMS)
        }) { Text(if (p[smsEnabled] == true) "Pause SMS tracking" else "Enable incoming SMS") }
        Text("Notification access is granted in Android settings. PaisaPilot uses supported payment and bank alerts.")
        Button(onClick = {
            if (p[notificationsEnabled] == true) model.settings { it[notificationsEnabled] = false }
            else {
                model.settings { it[notificationsEnabled] = true }
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }) { Text(if (p[notificationsEnabled] == true) "Pause notification tracking" else "Open notification access") }
        if (android.os.Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Text("Allow PaisaPilot to show budget and upcoming bill reminders.")
            TextButton(onClick = { reminder.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow reminders") }
        }
    }
}

@Composable private fun DeleteData(model: PilotModel) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) { Text("Delete all financial data") }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("Delete local data?") },
        text = { Text("Accounts, transactions, review items and preferences will be erased. Exported files remain wherever you saved them.") },
        confirmButton = { TextButton(onClick = { open = false; model.wipe() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } })
}
