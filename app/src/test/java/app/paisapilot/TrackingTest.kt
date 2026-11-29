package app.paisapilot

import org.junit.Assert.*
import org.junit.Test

class TrackingTest {
    private val sample = "INR 125.50 debited from a/c XX4321 to Demo Store on 03-12-2025. UPI ref 981234567891. Avl bal INR 3,500.10"
    @Test fun syntheticSendersRecognized() {
        listOf("HDFCBK", "SBIINB", "ICICIB", "AXISBK", "KOTAKB", "IDFCFB", "YESBNK", "BOBMSG").forEach { sender ->
            val value = requireNotNull(AlertParser.sms("XX-$sender", sample, 100))
            assertEquals(12550L, value.amount)
            assertEquals(350010L, value.balance)
            assertEquals("4321", value.masked)
            assertEquals("981234567891", value.reference)
            assertEquals("UPI", value.method)
        }
    }
    @Test fun variedBankTemplatesExtractSignedDirectionAndProtectTransfers() {
        val cases = listOf(
            Triple("AB-SBIINB-T", "A/c **7321 credited by Rs. 2,400.00 from Demo Payroll via NEFT. UTR DEMO000987", true),
            Triple("VK-ICICIB", "INR 90.00 spent on card XX4567 at Demo Café. Ref DEMO000321", false),
            Triple("AD-AXISBK", "Rs. 300 debited from account 7402 to Demo Groceries via UPI. UPI Ref 987000123456", false),
            Triple("VM-KOTAKB", "Account ending 7003 credited with INR 1,500 from Demo Vendor. UTR DEMO008876", true),
            Triple("JK-IDFCFB", "₹75.50 paid to Demo Books on 21/09/25 via UPI, a/c X7392. RRN 123000110987", false)
        )
        cases.forEach { (sender, body, direction) ->
            val candidate = requireNotNull(AlertParser.sms(sender, body, 123))
            assertEquals(direction, candidate.incoming)
            assertTrue(candidate.masked.isNotBlank())
            assertEquals("Success", candidate.state)
        }
        assertEquals("Needs classification", AlertParser.sms("XX-HDFCBK", "₹1000 withdrawn from a/c XX4321 via ATM", 123)?.state)
    }

    @Test fun notificationAllowlistAndStatus() {
        listOf("com.phonepe.app", "com.google.android.apps.nbu.paisa.user", "net.one97.paytm", "in.org.npci.upiapp").forEach {
            assertEquals("Success", AlertParser.notification(it, "₹500 sent to Demo Store", 100)?.state)
        }
        assertNull(AlertParser.notification("com.example", "₹500 sent to Demo Store", 100))
        assertEquals("Pending", AlertParser.sms("XX-HDFCBK", "₹500 payment pending", 100)?.state)
        assertEquals("Failed", AlertParser.sms("XX-HDFCBK", "₹500 payment failed", 100)?.state)
        assertNull(AlertParser.sms("XX-HDFCBK", "₹500 payment OTP 111111", 100))
    }

    @Test fun amountAloneCannotMatchDistinctPayments() {
        val candidate = requireNotNull(AlertParser.sms("XX-HDFCBK", sample, 100))
        val entry = Entry(amount = candidate.amount, account = 7, kind = Kind.EXPENSE.name, destination = null,
            day = 1, merchant = candidate.merchant, category = "Food", note = "", reference = candidate.reference, source = "Notification", received = 100)
        assertTrue(possibleDuplicate(entry, candidate, 7, 300_000))
        assertFalse(possibleDuplicate(entry.copy(reference = "981234567899"), candidate, 7, 300_000))
        assertFalse(possibleDuplicate(entry.copy(reference = "", merchant = "Another merchant"), candidate, 7, 300_000))
        assertFalse(possibleDuplicate(entry, candidate, 8, 300_000))
    }

    @Test fun correctedCategoryOverridesKeyword() {
        assertEquals("Food", categorize("Swiggy", emptyList()))
        assertEquals("Work meal", categorize(" Swiggy ", listOf(MerchantRule("swiggy", "Work meal"))))
    }

    @Test fun csvStatementHandlesQuotedFieldsAndRejectsUnknownLayouts() {
        val rows = parseStatement(sequenceOf("date,direction,amount,merchant,reference,masked",
            """2025-12-03,debit,"1,234.50","Demo, Store",ABC12345,4321"""))
        assertEquals(123_450L, rows.single().amount)
        assertEquals("Demo, Store", rows.single().merchant)
        assertEquals("Needs classification", rows.single().state)
        assertThrows(IllegalArgumentException::class.java) { parseStatement(sequenceOf("amount,transaction")) }
    }

    @Test fun backupAuthenticatesPasswordAndTampering() {
        val plain = "synthetic backup".encodeToByteArray()
        val pass = "test passphrase"
        val encrypted = crypt(plain, pass, true)
        assertArrayEquals(plain, crypt(encrypted, pass, false))
        assertThrows(Exception::class.java) { crypt(encrypted, "incorrect password", false) }
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { crypt(encrypted, pass, false) }
    }
}
