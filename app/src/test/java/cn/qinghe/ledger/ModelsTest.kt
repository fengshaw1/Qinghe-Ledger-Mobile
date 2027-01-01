package cn.qinghe.ledger

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ModelsTest {
    @Test fun amountEntryAndRounding() {
        fun keys(vararg keys: String) = keys.fold("", ::keypad)
        assertEquals("0.01", keys(".", "0", ".", "1", "9"))
        assertEquals("0", keys("00", "0"))
        assertEquals("1234567890.98", keys("1234567890", "00", ".", "9", "8"))
        assertEquals("", keys("9", "00", "清空"))
        assertEquals("9", keys("9", ".", "⌫"))
        assertEquals("−2千", calendarAmount(199999L, false, false))
        assertEquals("+2万", calendarAmount(1999999L, true, false))
        assertEquals("−1.2千", calendarAmount(123456L, false, false))
        assertEquals("+0.01", calendarAmount(1L, true, false))
        assertEquals("•", calendarAmount(1L, true, true))
        assertEquals("", calendarAmount(0L, true, true))
        assertEquals("9,999,999,999.99", money(999999999999L))
    }
    @Test fun amountExpressions() {
        fun keys(vararg keys: String) = keys.fold("", ::keypad)
        assertEquals("12.5+3.2−1", keys("1","2",".","5","+","3",".","2","−","1"))
        assertEquals("12−3", keys("1","2","+","−","3"))
        assertEquals("12+3", keys("1","2","+","+","3"))
        assertEquals("12+", keys("1","2",".","+"))
        assertEquals("12+0.", keys("1","2","+","."))
        assertEquals("", keypad("", "+"))
        assertEquals("3", keys("-","3"))
        assertEquals(1470L, evaluateAmountCents("12.5+3.2−1"))
        assertEquals(950L, evaluateAmountCents("10+2-2.5"))
        assertEquals(1200L, evaluateAmountCents("12."))
        assertEquals(-500L, evaluateAmountCents("5−10"))
        assertEquals(0L, evaluateAmountCents("0"))
        assertNull(evaluateAmountCents("12+"))
        assertNull(evaluateAmountCents("+5"))
        assertNull(evaluateAmountCents("12++3"))
        assertNull(evaluateAmountCents(""))
        assertNull(evaluateAmountCents("1+99999999999"))
    }
    @Test fun filtersAndPeriods() {
        val a = Label("1", "同名", "⭐", IN, false)
        assertNotEquals(a.filterText(""), a.copy(kind = OUT).filterText(""))
        val leap = LocalDate.of(2024, 2, 29)
        assertEquals(29L, month(leap).days)
        assertEquals(31L, month(leap).shift(1)!!.days)
        assertEquals(365L, year(leap).shift(1)!!.days)
        for (r in listOf(Period(leap), month(leap), year(leap), Period(leap.minusYears(88),leap.plusYears(8)))) {
            val rows = buckets(r, mapOf(leap to Totals(expense = 11)))
            assertTrue(rows.size <= 45)
            assertEquals(r.days, rows.sumOf { it.period.days })
            assertEquals(11L, rows.sumOf { it.total.expense })
            assertEquals(r.start, rows.first().period.start)
            assertEquals(r.end, rows.last().period.end)
        }
    }
}