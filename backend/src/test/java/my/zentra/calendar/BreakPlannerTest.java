package my.zentra.calendar;

import my.zentra.common.Holidays;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BreakPlannerTest {
    static LocalDate d(int y, int m, int day) {
        return LocalDate.of(y, m, day);
    }

    static List<BreakPlanner.Group> plan(LocalDate from, LocalDate to, int max, Set<LocalDate> blocked) {
        return BreakPlanner.plan(from, to, max, x -> !Holidays.isWorkingDay(x), Holidays::name, blocked::contains);
    }

    static BreakPlanner.Group group(List<BreakPlanner.Group> gs, String name) {
        return gs.stream().filter(g -> g.holidayNames().contains(name)).findFirst().orElseThrow(() -> new AssertionError("no group for " + name));
    }

    @Test
    void oneDayBeforeAFridayHolidayGivesFourDaysOff() {
        var g = group(plan(d(2027, 1, 11), d(2027, 1, 31), 4, Set.of()), "Thaipusam");
        var one = g.options().get(0);
        assertEquals(1, one.leaveDays());
        assertEquals(4, one.daysOff());
        assertEquals(List.of(d(2027, 1, 21)), one.leaveDates(), "Thursday before Thaipusam (Friday 22 January)");
        var four = g.options().stream().filter(o -> o.leaveDays() == 4).findFirst().orElseThrow();
        assertEquals(9, four.daysOff(), "Monday to Thursday joins two weekends and the holiday");
        assertEquals(d(2027, 1, 16), four.start());
        assertEquals(d(2027, 1, 24), four.end());
    }

    @Test
    void hariRaya2027NeedsOnlyTheFriday() {
        var g = group(plan(d(2027, 3, 1), d(2027, 3, 31), 3, Set.of()), "Hari Raya Aidilfitri");
        var one = g.options().get(0);
        assertEquals(List.of(d(2027, 3, 12)), one.leaveDates());
        assertEquals(5, one.daysOff(), "Wednesday to Sunday");
    }

    @Test
    void optionsThatCostMoreButAreNotLongerAreDropped() {
        for (var g : plan(d(2027, 1, 4), d(2027, 6, 30), 5, Set.of())) {
            int longest = 0;
            for (var o : g.options()) {
                assertTrue(o.daysOff() > longest, g.holidayNames() + " has a dominated option " + o);
                assertTrue(o.daysOff() - o.leaveDays() >= 2, "every option includes at least two free days");
                longest = o.daysOff();
            }
        }
    }

    @Test
    void daysAlreadyOnLeaveAndDaysBeforeTheWindowAreNeverSuggested() {
        Set<LocalDate> taken = Set.of(d(2027, 1, 21));
        var g = group(plan(d(2027, 1, 11), d(2027, 1, 31), 4, taken), "Thaipusam");
        for (var o : g.options()) assertFalse(o.leaveDates().contains(d(2027, 1, 21)));
        for (var gr : plan(d(2027, 1, 20), d(2027, 2, 28), 4, Set.of()))
            for (var o : gr.options()) assertFalse(o.leaveDates().get(0).isBefore(d(2027, 1, 20)));
    }
}
