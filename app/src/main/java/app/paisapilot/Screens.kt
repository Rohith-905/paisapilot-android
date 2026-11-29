package app.paisapilot

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.abs

fun rupees(value: Long?) = value?.let { BigDecimal.valueOf(it, 2).toPlainString() }.orEmpty()
fun money(value: Long): String {
    val parts = rupees(value).removePrefix("-").split('.')
    val head = parts.first().dropLast(3).reversed().chunked(2).joinToString(",").reversed()
    val whole = if (head.isEmpty()) parts.first() else head + "," + parts.first().takeLast(3)
    return "${if (value < 0) "−" else ""}₹$whole.${parts.last()}"
}

@Composable fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable fun Field(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)
}

@Composable fun Choice(label: String, current: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("$label · $current") }
        DropdownMenu(open, { open = false }) {
            options.distinct().forEach { option -> DropdownMenuItem(text = { Text(option) }, onClick = { open = false; onPick(option) }) }
        }
    }
}

fun newAccount() = Account(label = "", kind = "BANK", masked = "", opening = 0)
fun blankEntry(id: Long) = Entry(amount = 0, kind = Kind.EXPENSE.name, account = id, destination = null,
    day = LocalDate.now().toEpochDay(), merchant = "", category = "Miscellaneous", note = "", reference = "")

@Composable fun Accounts(data: Data, edit: (Account) -> Unit) {
    Panel("Accounts") {
        if (data.accounts.isEmpty()) Text("Add a bank account, cash or a credit card.")
        data.accounts.forEach {
            OutlinedButton(onClick = { edit(it) }, modifier = Modifier.fillMaxWidth()) {
                Text("${it.label} ${it.masked.takeIf(String::isNotEmpty)?.let { number -> "••$number" }.orEmpty()}  ${money(data.balance(it))}")
            }
        }
        Button(onClick = { edit(newAccount()) }) { Text("Add account") }
    }
}

@Composable fun AccountEditor(value: Account, close: () -> Unit, save: (Account) -> Unit, delete: () -> Unit) {
    var label by remember { mutableStateOf(value.label) }
    var type by remember { mutableStateOf(value.kind) }
    var masked by remember { mutableStateOf(value.masked) }
    var opening by remember { mutableStateOf(rupees(if (value.kind == "CARD") -value.opening else value.opening)) }
    val amount = paise(opening)
    var deleting by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close, title = { Text(if (value.id == 0L) "New account" else "Edit account") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Field("Account name", label) { label = it }
            if (value.id == 0L) Choice("Type", type, AccountKind.entries.map { it.name }) { type = it }
            Field("Last 3–6 digits (optional)", masked) { masked = it.filter(Char::isDigit).take(6) }
            Field(if (type == "CARD") "Opening outstanding (₹)" else "Opening balance (₹)", opening) { opening = it }
            if (value.id != 0L) TextButton(onClick = { deleting = true }) { Text("Delete account") }
        } }, confirmButton = {
            Button(enabled = label.isNotBlank() && (masked.isEmpty() || masked.length >= 3) && amount != null && (type != "CARD" || amount >= 0), onClick = {
                save(value.copy(label = label.trim(), kind = type, masked = masked, opening = if (type == "CARD") -amount!! else amount!!))
            }) { Text("Save") }
        }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete this account?") },
        text = { Text("This removes its opening balance. Accounts used by transactions cannot be deleted.") },
        confirmButton = { TextButton(onClick = delete) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
}

@Composable fun Transactions(data: Data, addAccount: () -> Unit, edit: (Entry) -> Unit) {
    var query by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("All") }
    var category by remember { mutableStateOf("All") }
    var account by remember { mutableStateOf("All") }
    var period by remember { mutableStateOf("All time") }
    val today = LocalDate.now()
    val start = when (period) {
        "Today" -> today
        "This week" -> today.minusDays(today.dayOfWeek.value.toLong() - 1)
        "This month" -> today.withDayOfMonth(1)
        else -> null
    }
    Button(onClick = { data.accounts.firstOrNull()?.let { edit(blankEntry(it.id)) } ?: addAccount() }) { Text("Add transaction") }
    Field("Search merchant, note or reference", query) { query = it }
    Choice("Type", type, listOf("All") + Kind.entries.map { it.name }) { type = it }
    Choice("Category", category, listOf("All") + categories + data.entries.map { it.category }) { category = it }
    Choice("Account", account, listOf("All") + data.accounts.map(::accountChoice)) { account = it }
    Choice("Date", period, listOf("All time", "Today", "This week", "This month")) { period = it }
    val entries = data.entries.filter {
        (start == null || it.day in start.toEpochDay()..today.toEpochDay()) &&
            (type == "All" || type == it.kind) && (category == "All" || category == it.category) &&
            (account == "All" || account.substringBefore(' ').toLongOrNull() in listOf(it.account, it.destination)) &&
            listOf(it.merchant, it.note, it.reference, it.category).any { value -> value.contains(query, true) }
    }
    if (entries.isEmpty()) Text("No transactions match.")
    entries.forEach { entry ->
        OutlinedButton(onClick = { edit(entry) }, modifier = Modifier.fillMaxWidth()) {
            Text("${entry.merchant.ifBlank { entry.category }} · ${money(entry.amount)} · ${LocalDate.ofEpochDay(entry.day)}")
        }
    }
}

private fun accountChoice(account: Account) = "${account.id} · ${account.label}"

private fun validAccounts(kind: Kind, source: Account?, destination: Account?) = source != null && when (kind) {
    Kind.ATM -> source.kind == "BANK" && destination?.kind == "CASH"
    Kind.CARD_REPAYMENT -> source.kind != "CARD" && destination?.kind == "CARD"
    Kind.TRANSFER -> source.kind != "CARD" && destination != null && destination.kind != "CARD"
    Kind.CARD_PURCHASE -> source.kind == "CARD"
    Kind.REFUND -> true
    else -> source.kind != "CARD"
}

@Composable fun EntryEditor(value: Entry, data: Data, close: () -> Unit, onSave: (Entry, Boolean) -> Unit, onDelete: () -> Unit) {
    var amount by remember { mutableStateOf(rupees(value.amount).takeUnless { value.amount == 0L }.orEmpty()) }
    var merchant by remember { mutableStateOf(value.merchant) }
    var category by remember { mutableStateOf(value.category) }
    var date by remember { mutableStateOf(LocalDate.ofEpochDay(value.day).toString()) }
    var note by remember { mutableStateOf(value.note) }
    var reference by remember { mutableStateOf(value.reference) }
    var kind by remember { mutableStateOf(Kind.valueOf(value.kind)) }
    var account by remember { mutableLongStateOf(value.account) }
    var to by remember { mutableStateOf(value.destination) }
    var rememberRule by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val cents = paise(amount)
    val day = runCatching { LocalDate.parse(date).toEpochDay() }.getOrNull()
    val source = data.accounts.firstOrNull { it.id == account }
    val destination = data.accounts.firstOrNull { it.id == to }
    val valid = cents != null && cents > 0 && day != null && category.isNotBlank() &&
        validAccounts(kind, source, destination) && (!kind.moves || to != account)
    AlertDialog(onDismissRequest = close, title = { Text(if (value.id == 0L) "New transaction" else "Edit transaction") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("Type", kind.name.replace('_', ' '), Kind.entries.map { it.name.replace('_', ' ') }) { kind = Kind.valueOf(it.replace(' ', '_')) }
            Choice("Account", source?.let(::accountChoice) ?: "Choose", data.accounts.map(::accountChoice)) { account = it.substringBefore(' ').toLong() }
            if (kind.moves) Choice("Destination", destination?.let(::accountChoice) ?: "Choose", data.accounts.filter { it.id != account }.map(::accountChoice)) {
                to = it.substringBefore(' ').toLong()
            }
            if (!validAccounts(kind, source, destination)) Text("Choose accounts valid for this transaction type.")
            Field("Amount (₹)", amount) { amount = it }
            Field("Date (YYYY-MM-DD)", date) { date = it }
            Field("Merchant", merchant) {
                merchant = it
                if (value.id == 0L) category = categorize(it, data.rules)
            }
            Choice("Category", category, categories + data.rules.map { it.category } + data.items.filter { it.type == "Category" }.map { it.label }) { category = it }
            Field("Category name", category) { category = it }
            Field("Notes", note) { note = it }
            Field("Reference", reference) { reference = it }
            Row { Checkbox(rememberRule, { rememberRule = it }); Text("Remember category for this merchant", Modifier.padding(top = 12.dp)) }
            if (value.id != 0L) TextButton(onClick = { deleting = true }) { Text("Delete transaction") }
        } }, confirmButton = {
            Button(enabled = valid, onClick = {
                onSave(value.copy(amount = cents!!, kind = kind.name, account = account, destination = to.takeIf { kind.moves },
                    day = day!!, merchant = merchant.trim(), category = category.trim(), note = note.trim(), reference = reference.trim()), rememberRule)
            }) { Text("Save") }
        }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete this transaction?") },
        confirmButton = { TextButton(onClick = onDelete) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
}

private fun List<Entry>.summary() = map(Entry::posting).totals()
private fun liquid(data: Data) = data.accounts.filter { it.kind != "CARD" }.sumOf(data::balance)
private fun dueItems(data: Data) = data.items.filter { it.type in setOf("Loans and EMIs", "Subscriptions", "Bills", "Card payments") && it.due != null }
private fun currentDebt(data: Data, start: LocalDate, end: LocalDate) = dueItems(data).filter {
    it.type in setOf("Loans and EMIs", "Card payments") && it.due!! in start.toEpochDay() until end.toEpochDay()
}
private fun Item.owed() = (amount - progress).coerceAtLeast(0)

@Composable fun Home(data: Data, entries: List<Entry>, p: Preferences, today: LocalDate, start: LocalDate, end: LocalDate, add: () -> Unit) {
    val totals = entries.summary()
    val budget = p[budgetKey] ?: 0
    val cash = liquid(data)
    val upcoming = dueItems(data).filter { it.due!! < end.toEpochDay() && it.owed() > 0 }
    val safe = allowance(budget - totals.expenses, cash, upcoming.sumOf(Item::owed),
        ((p[savingsKey] ?: 0) - totals.savings).coerceAtLeast(0), today, end)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p[nameKey]?.takeIf(String::isNotBlank)?.let { "Welcome, $it" } ?: "Money overview")
            Text(money(cash), style = MaterialTheme.typography.headlineLarge)
            Text("Calculated liquid balance")
            Text(if (budget > 0) "Safe to spend today · ${money(safe)}" else "Set a monthly budget to see safe-to-spend.")
            Button(onClick = add) { Text("Add transaction") }
        }
    }
    Panel("This budget cycle") {
        Text("Income ${money(totals.income)} · Spending ${money(totals.expenses)}")
        Text("Net savings ${money(totals.savings)}")
        Text(if (budget > 0) "Budget remaining ${money(budget - totals.expenses)}" else "Monthly budget unavailable")
        if (budget > 0) Meter(totals.expenses, budget)
        val score = health(budget, totals, currentDebt(data, start, end).sumOf(Item::owed))
        Text(score?.let { "Financial health $it / 100" } ?: "Add budget and income to calculate financial health.")
    }
    Panel("Calculated account balances") {
        if (data.accounts.isEmpty()) Text("No accounts yet.")
        data.accounts.forEach { account ->
            Text("${account.label} · ${money(data.balance(account))}")
            account.reported?.let { amount ->
                val date = java.time.Instant.ofEpochMilli(account.reportedAt ?: 0)
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                Text("Bank-reported ${money(amount)} · $date", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Panel("Upcoming and overdue bills") {
        if (upcoming.isEmpty()) Text("No unpaid bills due this cycle.")
        upcoming.sortedBy { it.due }.take(5).forEach { Text("${it.label} · ${money(it.owed())} · ${LocalDate.ofEpochDay(it.due!!)}") }
    }
    Panel("Recent transactions") {
        if (data.entries.isEmpty()) Text("No transactions yet.")
        data.entries.take(5).forEach { Text("${it.merchant.ifBlank { it.category }} · ${money(it.amount)}") }
    }
}

@Composable private fun Meter(amount: Long, target: Long) {
    val ratio = if (target > 0) (amount.toDouble() / target).toFloat().coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
}

@Composable fun Budgets(data: Data, entries: List<Entry>, p: Preferences, model: PilotModel) {
    val limit = p[budgetKey] ?: 0
    var input by remember(limit) { mutableStateOf(rupees(limit)) }
    Panel("Monthly budget") {
        val expenses = entries.summary().expenses
        Text("${money(expenses)} spent of ${money(limit)}")
        Meter(expenses, limit)
        Field("Spending limit (₹)", input) { input = it }
        Button(enabled = (paise(input) ?: -1) >= 0, onClick = { model.settings { it[budgetKey] = paise(input)!! } }) { Text("Update budget") }
    }
    Items("Category budgets", data, model, entries)
}

private fun amountLabel(type: String) = when (type) {
    "Category budgets" -> "Category limit (₹)"
    "Savings goals" -> "Target amount (₹)"
    "Loan balances" -> "Original principal (₹)"
    "Loans and EMIs" -> "Scheduled instalment (₹)"
    "Lending and borrowing" -> "Principal (₹)"
    "Investments" -> "Amount invested (₹)"
    "Subscriptions" -> "Monthly charge (₹)"
    "Card payments" -> "Statement amount due (₹)"
    else -> "Bill amount (₹)"
}
private fun progressLabel(type: String) = when (type) {
    "Savings goals" -> "Amount saved (₹)"
    "Lending and borrowing" -> "Amount repaid (₹)"
    "Investments" -> "Current value (₹)"
    else -> "Amount paid (₹)"
}

@Composable fun Items(type: String, data: Data, model: PilotModel, entries: List<Entry> = emptyList()) {
    var editing by remember { mutableStateOf<Item?>(null) }
    val items = data.items.filter { it.type == type }
    if (type == "Card payments") Panel("Calculated card balances") {
        if (data.accounts.none { it.kind == "CARD" }) Text("Add your cards in Accounts.")
        data.accounts.filter { it.kind == "CARD" }.forEach {
            val balance = data.balance(it)
            Text(if (balance <= 0) "${it.label} · Outstanding ${money(-balance)}" else "${it.label} · Credit ${money(balance)}")
        }
    }
    if (items.isEmpty()) Text("No records yet.")
    items.forEach { item ->
        Panel(item.label) {
            val progress = if (type == "Category budgets") entries.filter { it.category.equals(item.label, true) }.summary().expenses else item.progress
            Text("${money(progress)} / ${money(item.amount)}")
            Meter(progress, item.amount)
            item.due?.let { Text("Due ${LocalDate.ofEpochDay(it)}") }
            if (type == "Loan balances") Text("Remaining principal \${money(item.owed())}")
            if (type == "Investments") Text("Unrealized change ${money(item.progress - item.amount)}")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { editing = item }) { Text("Edit") }
                if (type == "Subscriptions" && item.due != null) TextButton(onClick = {
                    val next = LocalDate.ofEpochDay(item.due).plusMonths(1)
                    model.item(item.copy(due = next.toEpochDay(), progress = 0))
                }) { Text("Advance one month") }
                if (type in setOf("Bills", "Card payments") && item.progress < item.amount) TextButton(onClick = {
                    model.item(item.copy(progress = item.amount))
                }) { Text("Mark reminder paid") }
            }
        }
    }
    Button(onClick = { editing = Item(type = type, label = "", amount = 0, progress = 0, due = null) }) { Text("Add record") }
    editing?.let { item ->
        var label by remember { mutableStateOf(if (item.type == "Lending and borrowing") item.label.substringAfter(" · ") else item.label) }
        var direction by remember { mutableStateOf(if (item.label.startsWith("Borrowed · ")) "Borrowed" else "Lent") }
        var amount by remember { mutableStateOf(rupees(item.amount)) }
        var progress by remember { mutableStateOf(rupees(item.progress)) }
        var due by remember { mutableStateOf(item.due?.let { LocalDate.ofEpochDay(it).toString() }.orEmpty()) }
        var deleting by remember { mutableStateOf(false) }
        val date = runCatching { LocalDate.parse(due).toEpochDay() }.getOrNull()
        val valid = label.isNotBlank() && (paise(amount) ?: -1) > 0 && (paise(progress) ?: -1) >= 0 && (due.isBlank() || date != null)
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(type) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field(if (type == "Category budgets") "Category" else "Name", label) { label = it }
                if (type == "Lending and borrowing") Choice("Direction", direction, listOf("Lent", "Borrowed")) { direction = it }
                Field(amountLabel(type), amount) { amount = it }
                if (type != "Category budgets") {
                    Field(progressLabel(type), progress) { progress = it }
                    Field("Due date (optional, YYYY-MM-DD)", due) { due = it }
                }
                if (item.id != 0L) TextButton(onClick = { deleting = true }) { Text("Delete record") }
            }
        }, confirmButton = { Button(enabled = valid, onClick = {
            val title = if (type == "Lending and borrowing") "$direction · ${label.trim()}" else label.trim()
            model.item(item.copy(label = title, amount = paise(amount)!!, progress = paise(progress)!!, due = date))
            editing = null
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } })
        if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete this record?") },
            confirmButton = { TextButton(onClick = { model.remove(item); editing = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
    }
}

@Composable fun Analytics(data: Data, current: List<Entry>, start: LocalDate, end: LocalDate, p: Preferences) {
    val totals = current.summary()
    val prior = data.entries.filter { it.day in start.minusMonths(1).toEpochDay() until start.toEpochDay() }.summary()
    val debtItems = currentDebt(data, start, end)
    val debt = debtItems.sumOf(Item::owed)
    val score = health(p[budgetKey] ?: 0, totals, debt)
    Panel("Spending trends") {
        Text("Current cycle ${money(totals.expenses)} · Previous cycle ${money(prior.expenses)}")
        Text("Change ${money(totals.expenses - prior.expenses)}")
        current.groupBy { it.category }.mapValues { it.value.summary().expenses }.filterValues { it > 0 }
            .entries.sortedByDescending { it.value }.forEach { (category, amount) ->
                Text("$category · ${money(amount)}")
                Meter(amount, totals.expenses)
            }
    }
    Panel("Weekly expense totals") {
        val buckets = current.groupBy { it.day - (LocalDate.ofEpochDay(it.day).dayOfWeek.value - 1) }
            .mapValues { it.value.summary().expenses }.toSortedMap()
        val most = buckets.values.maxOrNull() ?: 0
        if (buckets.isEmpty()) Text("Record transactions to see weekly totals.")
        buckets.forEach { (day, value) ->
            Text("Week of ${LocalDate.ofEpochDay(day)} · ${money(value)}")
            Meter(value, most)
        }
    }
    Panel("Financial indicators") {
        Text(totals.savingsRate?.let { "Savings rate ${(it * 100).toInt()}%" } ?: "Savings rate unavailable until income is recorded.")
        Text("Savings rate = (income − expenses) ÷ income.")
        val income = (p[incomeKey] ?: 0).takeIf { it > 0 } ?: totals.income
        Text(if (income > 0 && debtItems.isNotEmpty()) "Debt-to-income ${(100.0 * debt / income).toInt()}%" else "Debt-to-income requires income and tracked debt payments due this cycle.")
        Text("Debt-to-income = tracked debt payments due this cycle ÷ expected or recorded income.")
        val emergency = data.items.firstOrNull { it.type == "Savings goals" && it.label.equals("Emergency fund", true) }
        Text(if (emergency != null && prior.expenses > 0) "Emergency fund covers ${"%.1f".format(emergency.progress.toDouble() / prior.expenses)} months." else "Emergency coverage needs an Emergency fund goal and prior-cycle spending.")
        Text("Coverage = saved emergency funds ÷ prior-cycle expenses.")
        Text(score?.let { "Financial health $it / 100" } ?: "Financial health requires income and a monthly budget.")
        Text("Personal planning score, separate from credit reporting. Up to 40 points each for staying within budget and saving 20%, plus up to 20 as debt payments approach zero.")
        Text("Safe to spend divides the lower of remaining budget and cash after bills and the remaining savings target by days left in the cycle.")
    }
    Panel("Spending patterns") {
        val recurring = data.entries.filter { it.posting().kind.expense > 0 && it.merchant.isNotBlank() }
            .groupBy { it.merchant.lowercase() }.values.filter { group ->
                group.map { LocalDate.ofEpochDay(it.day).withDayOfMonth(1) }.distinct().size >= 3
            }
        Text(if (recurring.isEmpty()) "No recurring merchants identified." else recurring.joinToString { it.first().merchant })
        Text("Recurring candidates appear in three or more calendar months.")
        if (prior.expenses > 0 && totals.expenses.toDouble() > prior.expenses * 1.25) Text("Spending is over 25% higher than the prior cycle.")
    }
}


@Composable fun CategoryEditor(data: Data, model: PilotModel) {
    var name by remember { mutableStateOf("") }
    val custom = data.items.filter { it.type == "Category" }
    Panel("Custom categories") {
        if (custom.isEmpty()) Text("No custom categories.")
        custom.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.label, Modifier.weight(1f).padding(top = 12.dp))
                TextButton(onClick = { model.remove(item) }) { Text("Remove") }
            }
        }
        Field("New category name", name) { name = it.take(60) }
        Button(enabled = name.isNotBlank() && (categories + custom.map { it.label }).none { it.equals(name.trim(), true) }, onClick = {
            model.item(Item(type = "Category", label = name.trim(), amount = 0, progress = 0, due = null))
            name = ""
        }) { Text("Add category") }
    }
}
