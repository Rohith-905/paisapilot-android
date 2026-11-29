package app.paisapilot

import java.time.LocalDate
import java.time.ZoneId

private fun csvCells(line: String): List<String> {
    val columns = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var index = 0
    while (index < line.length) {
        val char = line[index++]
        when {
            char == '"' && quoted && line.getOrNull(index) == '"' -> { cell.append('"'); index++ }
            char == '"' -> quoted = !quoted
            char == ',' && !quoted -> { columns.add(cell.toString().trim()); cell.clear() }
            else -> cell.append(char)
        }
    }
    require(!quoted)
    columns.add(cell.toString().trim())
    return columns
}

fun parseStatement(lines: Sequence<String>): List<Candidate> {
    val input = lines.filter(String::isNotBlank).iterator()
    require(input.hasNext())
    val required = listOf("date", "direction", "amount", "merchant", "reference", "masked")
    val header = csvCells(input.next().removePrefix("\uFEFF")).map(String::lowercase)
    require(header == required)
    val result = mutableListOf<Candidate>()
    while (input.hasNext()) {
        require(result.size < 10_000)
        val fields = csvCells(input.next())
        require(fields.size == required.size)
        val date = LocalDate.parse(fields[0])
        val direction = fields[1].lowercase()
        val amount = requireNotNull(paise(fields[2]))
        require(direction in setOf("debit", "credit") && amount > 0)
        require(fields[5].isEmpty() || fields[5].matches(Regex("\\d{3,6}")))
        result.add(Candidate(amount = amount, incoming = direction == "credit", masked = fields[5],
            merchant = fields[3].take(120), reference = fields[4].take(48),
            timestamp = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            source = "Statement", bank = "CSV statement", state = "Needs classification", balance = null, day = date.toEpochDay()))
    }
    return result
}
