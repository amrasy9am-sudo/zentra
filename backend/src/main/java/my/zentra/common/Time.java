package my.zentra.common;

import java.time.*;

public final class Time {
    public static final ZoneId MYT = ZoneId.of("Asia/Kuala_Lumpur");

    private Time() {
    }

    public static LocalDate today() {
        return LocalDate.now(MYT);
    }

    public static YearMonth thisMonth() {
        return YearMonth.now(MYT);
    }

    public static int workingDays(YearMonth m) {
        int n = 0;
        for (int d = 1; d <= m.lengthOfMonth(); d++) {
            DayOfWeek w = m.atDay(d).getDayOfWeek();
            if (w != DayOfWeek.SATURDAY && w != DayOfWeek.SUNDAY) n++;
        }
        return n;
    }

    public static boolean isWorkday(LocalDate d) {
        return d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    /** Adds working hours (Mon–Fri, 09:00–18:00 MYT) to a start instant. Used for helpdesk SLAs. */
    public static Instant addWorkingHours(Instant start, int hours) {
        ZonedDateTime t = start.atZone(MYT);
        int minutesLeft = hours * 60;
        while (minutesLeft > 0) {
            if (!isWorkday(t.toLocalDate()) || t.getHour() >= 18) {
                t = t.plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0);
                continue;
            }
            if (t.getHour() < 9) {
                t = t.withHour(9).withMinute(0).withSecond(0).withNano(0);
                continue;
            }
            ZonedDateTime endOfDay = t.withHour(18).withMinute(0).withSecond(0).withNano(0);
            long available = Duration.between(t, endOfDay).toMinutes();
            if (available >= minutesLeft) {
                t = t.plusMinutes(minutesLeft);
                minutesLeft = 0;
            } else {
                minutesLeft -= (int) available;
                t = endOfDay;
            }
        }
        return t.toInstant();
    }
}
