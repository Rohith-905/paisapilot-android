package app.paisapilot

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

private val reportTypes = mapOf("CSV" to "text/csv", "PDF" to "application/pdf",
    "XLSX" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
private const val maxBackup = 8 * 1024 * 1024
private fun row(vararg fields: Any?) = JSONArray(fields.map { it ?: JSONObject.NULL })
private fun JSONObject.rows(key: String) = getJSONArray(key).let { a -> (0 until a.length()).map(a::getJSONArray) }
private fun JSONArray.nullableLong(i: Int) = if (isNull(i)) null else getLong(i)

private fun backup(data: Data, p: Preferences): ByteArray = JSONObject()
    .put("accounts", JSONArray(data.accounts.map { row(it.id, it.label, it.kind, it.masked, it.opening, it.reported, it.reportedAt) }))
    .put("entries", JSONArray(data.entries.map { row(it.id, it.amount, it.kind, it.account, it.destination, it.day, it.merchant,
        it.category, it.note, it.reference, it.source, it.received) }))
    .put("items", JSONArray(data.items.map { row(it.id, it.type, it.label, it.amount, it.progress, it.due) }))
    .put("review", JSONArray(data.review.map { row(it.id, it.amount, it.incoming, it.masked, it.merchant, it.reference,
        it.timestamp, it.source, it.bank, it.state, it.balance, it.method, it.day) }))
    .put("rules", JSONArray(data.rules.map { row(it.merchant, it.category) }))
    .put("profile", row(p[nameKey].orEmpty(), p[incomeKey] ?: 0L, p[budgetKey] ?: 0L, p[savingsKey] ?: 0L, p[salaryKey] ?: 0,
        p[resetKey] ?: 1, p[themeKey] ?: "System", p[matchMinutes] ?: 5, p[alertsKey] ?: "75,90,100"))
    .toString().encodeToByteArray()

private suspend fun restore(db: PilotDb, context: Context, json: JSONObject) {
    val accounts = json.rows("accounts").map { Account(it.getLong(0), it.getString(1), it.getString(2), it.getString(3), it.getLong(4), it.nullableLong(5), it.nullableLong(6)) }
    require(accounts.all { it.id > 0 && it.kind in AccountKind.entries.map(AccountKind::name) } && accounts.distinctBy { it.id }.size == accounts.size)
    val ids = accounts.map { it.id }.toSet()
    val entries = json.rows("entries").map { Entry(it.getLong(0), it.getLong(1), it.getString(2), it.getLong(3), it.nullableLong(4), it.getLong(5),
        it.getString(6), it.getString(7), it.getString(8), it.getString(9), it.getString(10), it.getLong(11)) }
    require(entries.all { it.id > 0 && it.amount > 0 && it.account in ids && (it.destination == null || it.destination in ids && it.destination != it.account) &&
        it.posting().kind.moves == (it.destination != null) && runCatching { LocalDate.ofEpochDay(it.day) }.isSuccess })
    val items = json.rows("items").map { Item(it.getLong(0), it.getString(1), it.getString(2), it.getLong(3), it.getLong(4), it.nullableLong(5)) }
    val rules = json.rows("rules").map { MerchantRule(it.getString(0), it.getString(1)) }
    val candidates = json.rows("review").map { Candidate(it.getLong(0), it.getLong(1), it.getBoolean(2), it.getString(3), it.getString(4),
        it.getString(5), it.getLong(6), it.getString(7), it.getString(8), it.getString(9), it.nullableLong(10), it.getString(11), it.nullableLong(12)) }
    val p = json.getJSONArray("profile")
    val name = p.getString(0)
    val income = p.getLong(1)
    val budget = p.getLong(2)
    val savings = p.getLong(3)
    val salary = p.getInt(4)
    val reset = p.getInt(5)
    val theme = p.getString(6)
    val window = p.getInt(7)
    val alerts = p.getString(8)
    context.preferences.edit { it[smsEnabled] = false; it[notificationsEnabled] = false }
    db.withTransaction {
        val dao = db.dao()
        dao.clearEntries(); dao.clearAccounts(); dao.clearItems(); dao.clearRules(); dao.clearCandidates()
        accounts.forEach { dao.put(it) }; entries.forEach { dao.put(it) }; items.forEach { dao.put(it) }
        rules.forEach { dao.put(it) }; candidates.forEach { dao.put(it) }
    }
    context.preferences.edit {
        it.clear()
        it[nameKey] = name; it[incomeKey] = income; it[budgetKey] = budget; it[savingsKey] = savings
        it[salaryKey] = salary; it[resetKey] = reset; it[themeKey] = theme; it[matchMinutes] = window; it[alertsKey] = alerts
        it[started] = System.currentTimeMillis()
    }
}

private fun report(data: Data, p: Preferences, from: LocalDate, to: LocalDate): List<List<String>> {
    val rows = data.entries.filter { it.day in from.toEpochDay()..to.toEpochDay() }
    val totals = rows.map(Entry::posting).totals()
    return buildList {
        add(listOf("PaisaPilot report", from.toString(), to.toString()))
        add(listOf("Income INR", rupees(totals.income), "Expenses INR", rupees(totals.expenses), "Savings INR", rupees(totals.savings)))
        add(listOf("Current monthly budget INR", rupees(p[budgetKey])))
        val budget = p[budgetKey] ?: 0
        if (budget > 0) {
            val (cycleStart, cycleEnd) = cycle(LocalDate.now(), p[resetKey] ?: 1)
            val cycleEntries = data.entries.filter { it.day in cycleStart.toEpochDay() until cycleEnd.toEpochDay() }
            val cycleExpenses = cycleEntries.map(Entry::posting).totals().expenses
            add(listOf("Current cycle expenses INR", rupees(cycleExpenses), "Current cycle budget remaining INR", rupees(budget - cycleExpenses)))
        }
        add(listOf("Savings trend by calendar month", "Income INR", "Expenses INR", "Savings INR"))
        rows.groupBy { java.time.YearMonth.from(LocalDate.ofEpochDay(it.day)) }.toSortedMap().forEach { (month, entries) ->
            val summary = entries.map(Entry::posting).totals()
            add(listOf(month.toString(), rupees(summary.income), rupees(summary.expenses), rupees(summary.savings)))
        }
        add(listOf("Current calculated account balances INR"))
        data.accounts.forEach { add(listOf(it.label, rupees(data.balance(it)))) }
        add(listOf("Expense breakdown INR"))
        rows.groupBy { it.category }.forEach { (category, entries) ->
            add(listOf(category, rupees(entries.map(Entry::posting).totals().expenses)))
        }
        add(listOf("Date", "Type", "Amount INR", "Category", "Merchant", "Account", "Destination", "Reference", "Note"))
        rows.forEach { entry -> add(listOf(LocalDate.ofEpochDay(entry.day).toString(), entry.kind, rupees(entry.amount), entry.category,
            entry.merchant, data.accounts.find { it.id == entry.account }?.label.orEmpty(),
            data.accounts.find { it.id == entry.destination }?.label.orEmpty(), entry.reference, entry.note)) }
    }
}

private fun xml(value: String) = value.filter { it >= ' ' || it in "\r\n\t" }
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

internal fun export(format: String, rows: List<List<String>>, output: OutputStream) {
    when (format) {
        "CSV" -> output.bufferedWriter().use { writer ->
            rows.forEach { row ->
                writer.write(row.joinToString(",") { cell ->
                    val safe = if (cell.trimStart().firstOrNull() in listOf('=', '+', '-', '@') && cell.toBigDecimalOrNull() == null) "'$cell" else cell
                    "\"" + safe.replace("\"", "\"\"") + "\""
                })
                writer.newLine()
            }
        }
        "PDF" -> {
            val pdf = PdfDocument()
            try {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }
                val lines = rows.flatMap { cells -> cells.joinToString("  |  ").chunked(90).ifEmpty { listOf("") } }
                lines.chunked(47).forEachIndexed { index, linesOnPage ->
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                    linesOnPage.forEachIndexed { i, line -> page.canvas.drawText(line, 28f, 32f + i * 16f, paint) }
                    pdf.finishPage(page)
                }
                pdf.writeTo(output)
            } finally {
                pdf.close()
            }
        }
        "XLSX" -> ZipOutputStream(output).use { zip ->
            fun part(name: String, contents: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(contents.encodeToByteArray()); zip.closeEntry()
            }
            part("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
            part("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            part("xl/workbook.xml", """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="PaisaPilot" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            part("xl/_rels/workbook.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
            part("xl/worksheets/sheet1.xml", buildString {
                append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                rows.forEachIndexed { i, cells ->
                    append("<row r=\"${i + 1}\">")
                    cells.forEachIndexed { column, cell ->
                        append("<c r=\"${'A' + column}${i + 1}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        append(xml(cell))
                        append("</t></is></c>")
                    }
                    append("</row>")
                }
                append("</sheetData></worksheet>")
            })
        }
        else -> error("Unsupported format")
    }
}

@Composable fun FileActions(model: PilotModel, data: Data, p: Preferences) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val today = LocalDate.now()
    var range by remember { mutableStateOf("Monthly") }
    var from by remember { mutableStateOf(today.withDayOfMonth(1).toString()) }
    var to by remember { mutableStateOf(today.toString()) }
    var selected by remember { mutableStateOf("CSV") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf("") }
    val start = runCatching { LocalDate.parse(from) }.getOrNull()
    val end = runCatching { LocalDate.parse(to) }.getOrNull()
    val valid = start != null && end != null && start <= end
    fun save(uri: Uri?, write: (OutputStream) -> Unit) {
        if (uri == null) return
        model.io { context ->
            context.contentResolver.openOutputStream(uri)?.use(write) ?: error("File unavailable")
            model.status.value = "File saved."
        }
    }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(reportTypes.getValue("CSV"))) { uri ->
        if (valid) save(uri) { export("CSV", report(data, p, start!!, end!!), it) }
    }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(reportTypes.getValue("PDF"))) { uri ->
        if (valid) save(uri) { export("PDF", report(data, p, start!!, end!!), it) }
    }
    val xlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(reportTypes.getValue("XLSX"))) { uri ->
        if (valid) save(uri) { export("XLSX", report(data, p, start!!, end!!), it) }
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        save(uri) { it.write(crypt(backup(data, p).also { bytes -> require(bytes.size < maxBackup - 128) }, password, true)) }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.io { context ->
            val input = context.contentResolver.openInputStream(uri)?.use { java.io.DataInputStream(it).let { stream -> val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192); while (true) { val count = stream.read(buffer); if (count < 0) break; require(out.size() + count <= maxBackup); out.write(buffer, 0, count) }; out.toByteArray() } } ?: error("File unavailable")
            require(input.size <= maxBackup)
            restore(model.db, context, JSONObject(crypt(input, password, false).decodeToString()))
            model.status.value = "Encrypted backup restored. Automatic tracking permissions remain paused."
        }
    }
    val statementPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.io { context ->
            val candidates = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                parseStatement(it.lineSequence())
            } ?: error("Statement unavailable")
            model.db.withTransaction {
                val dao = model.db.dao()
                val existing = dao.review().first().map { it.copy(id = 0) }.toMutableSet()
                candidates.forEach { if (it.reference.isEmpty() || existing.add(it)) dao.put(it) }
            }
            model.status.value = "Processed ${candidates.size} statement rows. Confirm transactions in the review inbox."
        }
    }
    fun history() = model.io { context ->
        val zone = ZoneId.systemDefault()
        val count = importSms(context, start!!.atStartOfDay(zone).toInstant().toEpochMilli(),
            end!!.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), model.ingest, p[matchMinutes] ?: 5)
        model.status.value = "Processed $count supported messages. Check the review inbox."
    }
    val sms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed && valid) history() else model.status.value = "Historical SMS import needs read permission."
    }
    Panel("Reports") {
        Choice("Period", range, listOf("Daily", "Weekly", "Monthly", "Yearly", "Custom")) {
            range = it
            from = when (it) {
                "Daily" -> today
                "Weekly" -> today.minusDays(today.dayOfWeek.value.toLong() - 1)
                "Monthly" -> today.withDayOfMonth(1)
                "Yearly" -> today.withDayOfYear(1)
                else -> start ?: today
            }.toString()
            to = today.toString()
        }
        Field("From (YYYY-MM-DD)", from) { from = it; range = "Custom" }
        Field("To (YYYY-MM-DD)", to) { to = it; range = "Custom" }
        if (valid) {
            val totals = data.entries.filter { it.day in start!!.toEpochDay()..end!!.toEpochDay() }.map(Entry::posting).totals()
            Text("Income ${money(totals.income)} · Expenses ${money(totals.expenses)} · Savings ${money(totals.savings)}")
        }
        Choice("File format", selected, reportTypes.keys.toList()) { selected = it }
        Button(enabled = valid, onClick = {
            when (selected) {
                "CSV" -> csv.launch("PaisaPilot.csv")
                "PDF" -> pdf.launch("PaisaPilot.pdf")
                "XLSX" -> xlsx.launch("PaisaPilot.xlsx")
            }
        }) { Text("Save report") }
        OutlinedButton(enabled = valid, onClick = {
            model.io { context ->
                val dir = java.io.File(context.cacheDir, "reports").apply { mkdirs() }
                val file = java.io.File(dir, "PaisaPilot.${selected.lowercase()}")
                file.outputStream().use { export(selected, report(data, p, start!!, end!!), it) }
                val uri = FileProvider.getUriForFile(context, "app.paisapilot.files", file)
                val send = Intent(Intent.ACTION_SEND).setType(reportTypes.getValue(selected))
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ctx.startActivity(Intent.createChooser(send, "Share report")) }
            }
        }) { Text("Share report") }
    }
    Panel("Encrypted backup") {
        Text("Use a unique passphrase of at least 10 characters. You need it to restore this file.")
        OutlinedTextField(password, { password = it }, label = { Text("Backup passphrase") }, singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        Button(enabled = password.length >= 10, onClick = { backupPicker.launch("PaisaPilot.pilot") }) { Text("Save backup") }
        OutlinedButton(enabled = password.length >= 10, onClick = { confirm = "restore" }) { Text("Restore from backup") }
    }
    Panel("Local import") {
        Text("Historical SMS import uses the date range above. Android must grant separate permission to read the inbox.")
        OutlinedButton(enabled = valid, onClick = { confirm = "sms" }) { Text("Import historical SMS") }
        Text("CSV format: date,direction,amount,merchant,reference,masked. Use YYYY-MM-DD and debit or credit.")
        OutlinedButton(onClick = { statementPicker.launch(arrayOf("text/csv", "text/plain", "application/vnd.ms-excel")) }) { Text("Import statement CSV") }
        Field("Bank sender code", sender) { sender = it }
        var text by remember { mutableStateOf("") }
        OutlinedTextField(text, { text = it }, label = { Text("Paste bank alert or email text") })
        Button(enabled = sender.isNotBlank() && text.isNotBlank(), onClick = {
            val candidate = AlertParser.sms(sender, text, System.currentTimeMillis())
            text = ""
            if (candidate == null) model.status.value = "This message format was unrecognized."
            else model.task { model.db.dao().put(candidate.copy(source = "Pasted")); model.status.value = "Added to review inbox." }
        }) { Text("Parse into review inbox") }
    }
    if (confirm.isNotEmpty()) AlertDialog(onDismissRequest = { confirm = "" },
        title = { Text(if (confirm == "restore") "Replace local financial data?" else "Read historical bank SMS?") },
        text = { Text(if (confirm == "restore") "Restoring replaces existing accounts, transactions and preferences."
            else "PaisaPilot will process messages dated $from through $to from supported bank senders.") },
        confirmButton = { TextButton(onClick = {
            if (confirm == "restore") restorePicker.launch(arrayOf("*/*"))
            else sms.launch(Manifest.permission.READ_SMS)
            confirm = ""
        }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { confirm = "" }) { Text("Cancel") } })
}
