package my.zentra.common;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Map;
import java.util.Optional;

/**
 * Public holidays for Selangor, where the demo company is registered. Fixed-date holidays apply every year; movable
 * and specially declared ones are listed by date. Used to price overtime (s60D: 3x on a public holiday).
 */
public final class Holidays {
    private Holidays() {
    }

    private static final Map<MonthDay, String> FIXED = Map.of(
            MonthDay.of(1, 1), "New Year's Day",
            MonthDay.of(5, 1), "Labour Day",
            MonthDay.of(8, 31), "National Day",
            MonthDay.of(9, 16), "Malaysia Day",
            MonthDay.of(12, 11), "Sultan of Selangor's Birthday",
            MonthDay.of(12, 25), "Christmas Day");

    private static final Map<LocalDate, String> DATED = Map.of(
            LocalDate.of(2026, 9, 1), "Selangor special holiday (SUKMA 2026)",
            LocalDate.of(2026, 10, 26), "Sultan of Selangor's Silver Jubilee (replacement)",
            LocalDate.of(2026, 11, 8), "Deepavali",
            LocalDate.of(2026, 11, 9), "Deepavali (replacement)");

    public static Optional<String> name(LocalDate d) {
        String n = DATED.get(d);
        if (n == null) n = FIXED.get(MonthDay.from(d));
        return Optional.ofNullable(n);
    }

    public static boolean isHoliday(LocalDate d) {
        return name(d).isPresent();
    }
}
