package app.paisapilot

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class AccountKind { BANK, CASH, CARD }
enum class Kind(val income: Int = 0, val expense: Int = 0, val moves: Boolean = false) {
    INCOME(income = 1), EXPENSE(expense = 1), TRANSFER(moves = true),
    REFUND(expense = -1), ATM(moves = true), CARD_PURCHASE(expense = 1),
    CARD_REPAYMENT(moves = true), LOAN_PAYMENT(expense = 1), INVESTMENT,
    LENT, BORROWED, LOAN_COLLECTED, BORROWING_REPAYMENT;
    val inflow get() = this in setOf(INCOME, REFUND, BORROWED, LOAN_COLLECTED)
}

data class Posting(val amount: Long, val kind: Kind, val account: Long, val destination: Long?, val day: Long, val category: String) {
    fun delta(id: Long): Long = when (id) {
        account -> if (kind.inflow) amount else -amount
        destination -> amount
        else -> 0
    }
}

fun paise(input: String): Long? = runCatching {
    BigDecimal(input.trim().replace(",", "")).movePointRight(2).longValueExact()
}.getOrNull()?.takeIf { it in -100_000_000_000_000L..100_000_000_000_000L }

data class Totals(val income: Long, val expenses: Long) {
    val savings get() = income - expenses
    val savingsRate get() = if (income > 0) savings.toDouble() / income else null
}

fun Iterable<Posting>.totals() = Totals(sumOf { it.amount * it.kind.income }, sumOf { it.amount * it.kind.expense })
fun cycle(today: LocalDate, reset: Int): Pair<LocalDate, LocalDate> {
    val month = YearMonth.from(today)
    fun anchor(period: YearMonth) = period.atDay(reset.coerceIn(1, period.lengthOfMonth()))
    val start = if (today < anchor(month)) month.minusMonths(1) else month
    return anchor(start) to anchor(start.plusMonths(1))
}
fun allowance(remaining: Long, liquid: Long, bills: Long, savingsGap: Long, today: LocalDate, end: LocalDate) =
    minOf(remaining, liquid - bills - savingsGap).coerceAtLeast(0) / ChronoUnit.DAYS.between(today, end).coerceAtLeast(1)

fun health(budget: Long, totals: Totals, debt: Long): Int? {
    if (budget <= 0 || totals.income <= 0) return null
    val budgetPoints = (1.0 - (totals.expenses.toDouble() / budget - 1.0).coerceIn(0.0, 1.0)) * 40
    val savingsPoints = ((totals.savingsRate ?: 0.0) / .20).coerceIn(0.0, 1.0) * 40
    val debtPoints = (1.0 - debt.toDouble().div(totals.income).coerceIn(0.0, 1.0)) * 20
    return (budgetPoints + savingsPoints + debtPoints).toInt()
}
