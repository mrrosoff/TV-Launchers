package dev.mrrosoff.tv.dot

import dev.mrrosoff.tv.dot.data.Occasions
import dev.mrrosoff.tv.dot.home.Countdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class OccasionsTest {

    private fun on(month: Int, day: Int, birthdays: String = "") =
        Occasions.on(GregorianCalendar(2026, month - 1, day), birthdays)?.id

    @Test fun datesHaveTheirThemes() {
        assertNull(on(10, 23))
        assertEquals("halloween", on(10, 24))
        assertEquals("halloween", on(10, 31))
        assertNull(on(12, 17))
        assertEquals("holidays", on(12, 24))
        assertEquals("christmas", on(12, 25))
        assertEquals("holidays", on(12, 30))
        assertEquals("newyearseve", on(12, 31))
        assertEquals("newyear", on(1, 1))
        assertNull(on(1, 2))
        assertEquals("july4", on(7, 4))
        assertNull(on(2, 13))
        assertEquals("valentines", on(2, 14))
        assertNull(on(2, 15))
    }

    @Test fun thanksgivingIsTheFourthThursday() {
        fun days(year: Int) = (1..30).filter { Occasions.on(GregorianCalendar(year, 10, it), "")?.id == "thanksgiving" }
        assertEquals(listOf(26), days(2026))
        assertEquals(listOf(25), days(2027))
        assertEquals(listOf(23), days(2028))
        assertEquals(listOf(22), days(2029)) // the earliest it falls
        assertEquals(listOf(28), days(2030)) // the latest
    }

    @Test fun birthdaysComeFirstAndBadOnesAreSkipped() {
        val birthdays = "Alex:01-31, Sam:12-25,broken,:03-03,Pat:xx-01"
        assertEquals("Happy birthday Sam", Occasions.on(GregorianCalendar(2026, 11, 25), birthdays)?.greeting)
        assertEquals("birthday", on(1, 31, birthdays))
        assertNull(on(3, 3, birthdays))
    }

    @Test fun everyPreviewExists() =
        Occasions.previewIds.filter { it.isNotEmpty() }.forEach { assertEquals(it, Occasions.preview(it, "")?.id) }

    @Test fun countdownEndsAtMidnight() {
        val now = GregorianCalendar(2026, Calendar.DECEMBER, 31, 23, 58, 30)
        val midnight = Countdown.nextYear(now)
        assertEquals(GregorianCalendar(2027, Calendar.JANUARY, 1).timeInMillis, midnight.timeInMillis)
        assertEquals(90, Countdown.secondsLeft(now.timeInMillis, midnight.timeInMillis))
    }

    @Test fun countdownWakesOnEachChange() {
        assertEquals(30_000, Countdown.untilNextChange(0, 90_000))
        assertEquals(60_000, Countdown.untilNextChange(0, 120_000))
        assertEquals(1000, Countdown.untilNextChange(0, 60_000))
        assertEquals(500, Countdown.untilNextChange(0, 9_500))
        assertEquals(1, Countdown.secondsLeft(999, 1000))
        assertEquals(0, Countdown.secondsLeft(1000, 1000))
    }

    @Test fun homeStaysAwakeOnlyAroundMidnight() {
        fun near(y: Int, m: Int, d: Int, h: Int, min: Int) = Countdown.isNear(GregorianCalendar(y, m - 1, d, h, min))
        assertFalse(near(2026, 12, 31, 23, 49))
        assertTrue(near(2026, 12, 31, 23, 50))
        assertTrue(near(2028, 12, 31, 23, 59)) // a leap year
        assertTrue(near(2027, 1, 1, 0, 9))
        assertFalse(near(2027, 1, 1, 0, 10))
        assertFalse(near(2026, 12, 30, 23, 55))
    }
}
