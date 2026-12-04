package my.zentra.calendar;

import my.zentra.common.Holidays;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Selangor public holidays and the replacement-day rule (Holidays Act 1951, Employment Act s60D). */
class HolidaysTest {
    static LocalDate d(int y, int m, int day) {
        return LocalDate.of(y, m, day);
    }

    @Test
    void aSundayHolidayMovesToTheNextFreeDay() {
        // Deepavali 2026 on Sunday: Monday is the replacement
        assertTrue(Holidays.get(d(2026, 11, 9)).orElseThrow().replacement());
        // Wesak 2026 on Sunday, but Monday 1 June is the Agong's birthday, so the replacement is Tuesday 2 June
        assertEquals("Agong's Birthday", Holidays.name(d(2026, 6, 1)).orElseThrow());
        assertEquals("Replacement holiday for Wesak Day", Holidays.name(d(2026, 6, 2)).orElseThrow());
        // the same squeeze in 2027: Awal Muharram on Sunday 6 June, Agong's birthday on 7 June, replacement on 8 June
        assertTrue(Holidays.get(d(2027, 6, 8)).orElseThrow().replacement());
        // Chinese New Year 2027: Saturday and Sunday, so Monday 8 February is off
        assertTrue(Holidays.isHoliday(d(2027, 2, 8)));
    }

    @Test
    void aSaturdayHolidayHasNoReplacement() {
        assertTrue(Holidays.isHoliday(d(2027, 5, 1)), "Labour Day 2027 is a Saturday");
        assertFalse(Holidays.isHoliday(d(2027, 5, 3)));
        assertTrue(Holidays.isWorkingDay(d(2027, 5, 3)));
    }

    @Test
    void workingDaysSkipWeekendsAndHolidays() {
        assertFalse(Holidays.isWorkingDay(d(2027, 1, 22)), "Thaipusam");
        assertFalse(Holidays.isWorkingDay(d(2027, 1, 23)), "Saturday");
        assertTrue(Holidays.isWorkingDay(d(2027, 1, 21)));
        assertEquals(d(2027, 2, 5), Holidays.workingDayOnOrBefore(d(2027, 2, 8)), "back over CNY and the weekend");
    }

    @Test
    void islamicHolidaysAheadAreMarkedProvisional() {
        assertTrue(Holidays.get(d(2027, 3, 10)).orElseThrow().provisional(), "Hari Raya Aidilfitri depends on the moon");
        assertFalse(Holidays.get(d(2027, 1, 22)).orElseThrow().provisional());
        assertEquals(2, Holidays.between(d(2027, 3, 1), d(2027, 3, 31)).size());
    }
}
