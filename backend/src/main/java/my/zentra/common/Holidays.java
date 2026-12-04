package my.zentra.common;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Public holidays for Selangor, where the demo company is registered. Fixed-date holidays apply every year; movable and
 * specially declared ones are listed by date for 2026 and 2027.
 *
 * <p>Replacement days are worked out, not typed in: when a holiday falls on Sunday (the weekly rest day in Selangor),
 * the next day that is not a Sunday and not already a holiday becomes a holiday (Holidays Act 1951; Employment Act
 * s60D). Wesak on Sunday 31 May 2026 therefore moves to Tuesday 2 June, because Monday 1 June is already the Agong's
 * birthday. A holiday on Saturday has no replacement, because Saturday is not the rest day.
 *
 * <p>Used to count leave days (a public holiday inside annual leave is not taken from the balance), to price overtime
 * (s60D: 3x on a public holiday) and by the calendar and break planner.
 */
public final class Holidays {
    private Holidays() {
    }

    public record Holiday(LocalDate date, String name, boolean replacement, boolean provisional) {
    }

    /** The last date the movable holidays are known for. Later dates only carry the fixed-date holidays. */
    public static final LocalDate KNOWN_UNTIL = LocalDate.of(2027, 12, 31);

    private static final Map<MonthDay, String> FIXED = Map.of(
            MonthDay.of(1, 1), "New Year's Day",
            MonthDay.of(5, 1), "Labour Day",
            MonthDay.of(8, 31), "National Day",
            MonthDay.of(9, 16), "Malaysia Day",
            MonthDay.of(12, 11), "Sultan of Selangor's Birthday",
            MonthDay.of(12, 25), "Christmas Day");

    private static final Map<LocalDate, String> DATED = new HashMap<>();
    /** Islamic holidays follow the sighting of the moon, so dates more than a few months ahead can still move by a day. */
    private static final Set<LocalDate> PROVISIONAL = new HashSet<>();

    static {
        dated(2026, 2, 1, "Thaipusam");
        dated(2026, 2, 17, "Chinese New Year");
        dated(2026, 2, 18, "Chinese New Year (second day)");
        dated(2026, 3, 7, "Nuzul Al-Quran");
        dated(2026, 3, 20, "Hari Raya Aidilfitri (additional day)");
        dated(2026, 3, 21, "Hari Raya Aidilfitri");
        dated(2026, 3, 22, "Hari Raya Aidilfitri (second day)");
        dated(2026, 5, 27, "Hari Raya Haji");
        dated(2026, 5, 31, "Wesak Day");
        dated(2026, 6, 1, "Agong's Birthday");
        dated(2026, 6, 17, "Awal Muharram");
        dated(2026, 8, 25, "Maulidur Rasul");
        dated(2026, 9, 1, "Selangor special holiday (SUKMA 2026)");
        dated(2026, 10, 25, "Sultan of Selangor's Silver Jubilee");
        dated(2026, 11, 8, "Deepavali");

        dated(2027, 1, 22, "Thaipusam");
        dated(2027, 2, 6, "Chinese New Year");
        dated(2027, 2, 7, "Chinese New Year (second day)");
        provisional(2027, 2, 24, "Nuzul Al-Quran");
        provisional(2027, 3, 10, "Hari Raya Aidilfitri");
        provisional(2027, 3, 11, "Hari Raya Aidilfitri (second day)");
        provisional(2027, 5, 17, "Hari Raya Haji");
        dated(2027, 5, 20, "Wesak Day");
        provisional(2027, 6, 6, "Awal Muharram");
        dated(2027, 6, 7, "Agong's Birthday");
        provisional(2027, 8, 15, "Maulidur Rasul");
        dated(2027, 10, 29, "Deepavali");
    }

    private static void dated(int y, int m, int d, String name) {
        DATED.put(LocalDate.of(y, m, d), name);
    }

    private static void provisional(int y, int m, int d, String name) {
        dated(y, m, d, name);
        PROVISIONAL.add(LocalDate.of(y, m, d));
    }

    private static final Map<Integer, Map<LocalDate, Holiday>> BY_YEAR = new ConcurrentHashMap<>();

    private static Map<LocalDate, Holiday> year(int y) {
        return BY_YEAR.computeIfAbsent(y, Holidays::build);
    }

    private static Map<LocalDate, Holiday> build(int y) {
        TreeMap<LocalDate, Holiday> base = new TreeMap<>();
        FIXED.forEach((md, n) -> base.put(md.atYear(y), new Holiday(md.atYear(y), n, false, false)));
        DATED.forEach((d, n) -> {
            if (d.getYear() == y) base.put(d, new Holiday(d, n, false, PROVISIONAL.contains(d)));
        });
        TreeMap<LocalDate, Holiday> all = new TreeMap<>(base);
        List<Holiday> sundays = base.values().stream().filter(h -> h.date().getDayOfWeek() == DayOfWeek.SUNDAY).toList();
        for (Holiday h : sundays) {
            LocalDate d = h.date().plusDays(1);
            while (d.getDayOfWeek() == DayOfWeek.SUNDAY || all.containsKey(d)) d = d.plusDays(1);
            if (d.getYear() == y) all.put(d, new Holiday(d, "Replacement holiday for " + h.name(), true, h.provisional()));
        }
        return all;
    }

    public static Optional<Holiday> get(LocalDate d) {
        return Optional.ofNullable(year(d.getYear()).get(d));
    }

    public static Optional<String> name(LocalDate d) {
        return get(d).map(Holiday::name);
    }

    public static boolean isHoliday(LocalDate d) {
        return get(d).isPresent();
    }

    /** Monday to Friday and not a public holiday: a day that leave is counted for and that the team is expected in. */
    public static boolean isWorkingDay(LocalDate d) {
        return Time.isWorkday(d) && !isHoliday(d);
    }

    /** Holidays from {@code from} to {@code to}, both included, in date order. */
    public static List<Holiday> between(LocalDate from, LocalDate to) {
        List<Holiday> out = new ArrayList<>();
        for (int y = from.getYear(); y <= to.getYear(); y++) {
            for (Holiday h : year(y).values()) if (!h.date().isBefore(from) && !h.date().isAfter(to)) out.add(h);
        }
        out.sort(Comparator.comparing(Holiday::date));
        return out;
    }

    /** The working day on or before {@code d}. */
    public static LocalDate workingDayOnOrBefore(LocalDate d) {
        while (!isWorkingDay(d)) d = d.minusDays(1);
        return d;
    }
}
