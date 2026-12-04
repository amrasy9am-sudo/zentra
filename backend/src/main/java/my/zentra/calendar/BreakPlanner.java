package my.zentra.calendar;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Finds the leave days that buy the longest break around public holidays.
 *
 * <p>A break is a run of days off with a working day on each side. Inside it, weekends and public holidays are free and
 * every other day is a leave day. For each holiday, and for each number of leave days up to the limit, the planner keeps
 * the longest break, then drops any option that costs more leave without being longer. The result reads like
 * "1 day of leave: 4 days off; 4 days of leave: 9 days off".
 *
 * <p>Pure logic, no database: the caller passes in what counts as a day off and which days are already taken.
 */
public final class BreakPlanner {
    private BreakPlanner() {
    }

    /** Longest break considered, so a search stays small. */
    static final int MAX_SPAN = 16;

    public record Option(LocalDate start, LocalDate end, List<LocalDate> leaveDates, int daysOff) {
        public int leaveDays() {
            return leaveDates.size();
        }
    }

    /** All options anchored on the same holidays, best value first within the group. */
    public record Group(List<LocalDate> holidayDates, List<String> holidayNames, List<Option> options) {
    }

    /**
     * @param from         first day a leave day may fall on
     * @param to           last day a break may reach
     * @param maxLeave     most leave days to spend on one break
     * @param offDay       weekend or public holiday
     * @param holidayName  name of a public holiday, empty for other days
     * @param blocked      days that cannot be used, such as days already on leave
     */
    public static List<Group> plan(LocalDate from, LocalDate to, int maxLeave, Predicate<LocalDate> offDay,
                                   Function<LocalDate, Optional<String>> holidayName, Predicate<LocalDate> blocked) {
        // holidays -> leave days -> best option
        Map<List<LocalDate>, TreeMap<Integer, Option>> best = new LinkedHashMap<>();
        // a break may start on the weekend or holiday just before the window, as long as its leave days are inside it
        for (LocalDate a = from.minusDays(10); !a.isAfter(to); a = a.plusDays(1)) {
            if (offDay.test(a.minusDays(1))) continue; // a break starts the day after a working day
            List<LocalDate> leave = new ArrayList<>();
            List<LocalDate> hols = new ArrayList<>();
            for (LocalDate b = a; !b.isAfter(to) && ChronoUnit.DAYS.between(a, b) < MAX_SPAN; b = b.plusDays(1)) {
                if (offDay.test(b)) {
                    if (holidayName.apply(b).isPresent()) hols.add(b);
                } else {
                    leave.add(b);
                }
                if (leave.size() > maxLeave) break;
                if (offDay.test(b.plusDays(1))) continue; // a break ends the day before a working day
                if (leave.isEmpty() || hols.isEmpty()) continue;
                if (leave.stream().anyMatch(d -> d.isBefore(from) || blocked.test(d))) continue;
                Option o = new Option(a, b, List.copyOf(leave), (int) ChronoUnit.DAYS.between(a, b) + 1);
                if (o.daysOff() - o.leaveDays() < 2) continue; // not worth planning: fewer than two free days in it
                TreeMap<Integer, Option> byLeave = best.computeIfAbsent(List.copyOf(hols), k -> new TreeMap<>());
                Option cur = byLeave.get(o.leaveDays());
                if (cur == null || o.daysOff() > cur.daysOff()) byLeave.put(o.leaveDays(), o);
            }
        }
        // a break that spans two holiday groups is filed under both; keep each group's options and drop dominated ones
        List<Group> out = new ArrayList<>();
        for (var e : best.entrySet()) {
            List<Option> kept = new ArrayList<>();
            int longest = 0;
            for (Option o : e.getValue().values()) { // ascending leave days
                if (o.daysOff() > longest) {
                    kept.add(o);
                    longest = o.daysOff();
                }
            }
            List<String> names = e.getKey().stream().map(d -> holidayName.apply(d).orElse("")).distinct().toList();
            out.add(new Group(e.getKey(), names, kept));
        }
        // a group whose holidays are all inside a bigger group's holidays adds nothing on its own
        out.removeIf(g -> out.stream().anyMatch(o -> o != g && o.holidayDates().size() > g.holidayDates().size()
                && o.holidayDates().containsAll(g.holidayDates()) && covers(o, g)));
        out.sort(Comparator.comparing(g -> g.holidayDates().get(0)));
        return out;
    }

    /** True when every option of {@code small} is matched or beaten by an option of {@code big} for the same leave. */
    private static boolean covers(Group big, Group small) {
        for (Option s : small.options()) {
            boolean beaten = big.options().stream().anyMatch(b -> b.leaveDays() <= s.leaveDays() && b.daysOff() >= s.daysOff());
            if (!beaten) return false;
        }
        return true;
    }

    /** Days off per day of leave, for ranking. */
    public static double value(Option o) {
        return (double) o.daysOff() / o.leaveDays();
    }
}
