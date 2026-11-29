package app.paisapilot

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class LedgerTest {
    @Test fun transferAndAtmConserveCashWithoutExpense() {
        val moves = listOf(Posting(50_000, Kind.TRANSFER, 1, 2, 0, ""), Posting(20_000, Kind.ATM, 2, 3, 0, ""))
        assertEquals(Totals(0, 0), moves.totals())
        assertEquals(0L, moves.sumOf { item -> (1L..3L).sumOf(item::delta) })
    }

    @Test fun cardRepaymentPostsBothLegsWithoutCountingExpenseTwice() {
        val rows = listOf(Posting(8_200, Kind.CARD_PURCHASE, 2, null, 0, ""), Posting(8_200, Kind.CARD_REPAYMENT, 1, 2, 0, ""))
        assertEquals(8_200L, rows.totals().expenses)
        assertEquals(0L, rows.sumOf { it.delta(2) })
        assertEquals(-8_200L, rows.sumOf { it.delta(1) })
    }

    @Test fun refundReducesExpenseAndIncreasesAccountBalance() {
        val row = Posting(1000, Kind.REFUND, 1, null, 0, "")
        assertEquals(-1000L, listOf(row).totals().expenses)
        assertEquals(1000L, row.delta(1))
    }

    @Test fun resetHandlesYearBoundaryAndLeapFebruary() {
        assertEquals(LocalDate.of(2023, 12, 28) to LocalDate.of(2024, 1, 28), cycle(LocalDate.of(2024, 1, 1), 28))
        assertEquals(LocalDate.of(2024, 2, 29) to LocalDate.of(2024, 3, 31), cycle(LocalDate.of(2024, 3, 1), 31))
        assertEquals(LocalDate.of(2024, 2, 28) to LocalDate.of(2024, 3, 28), cycle(LocalDate.of(2024, 2, 29), 28))
    }

    @Test fun allowanceReservesUpcomingBillsAndSavings() {
        assertEquals(100L, allowance(3_000, 2_000, 500, 500, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 11)))
    }

    @Test fun financialHealthMakesMissingIncomeExplicit() {
        assertNull(health(1000, Totals(0, 500), 0))
        assertEquals(100, health(850, Totals(1000, 800), 0))
    }

    @Test fun onlyAcceptExactPaise() {
        assertEquals(1_234_599L, paise("12,345.99"))
        assertNull(paise("1.009"))
    }
}
