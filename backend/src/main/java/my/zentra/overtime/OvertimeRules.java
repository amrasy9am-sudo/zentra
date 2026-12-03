package my.zentra.overtime;

import my.zentra.common.Holidays;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * Overtime pay under the Employment Act 1955.
 * <ul>
 *   <li>Ordinary rate of pay for a monthly-rated employee is the monthly wage divided by 26 (s60I(1A)); the hourly rate
 *       divides that by the normal hours of work, 8 a day here (s60I(1)).</li>
 *   <li>Hours beyond the normal hours: 1.5x on a normal working day (s60A(3)(a)), 2x on a rest day (s60(3)(c)),
 *       3x on a public holiday (s60D(3)(b)). The company's rest day is Sunday; Saturday is an off day paid at 1.5x.</li>
 *   <li>The Act's overtime rules cover employees earning up to RM4,000 a month (First Schedule); above that the company
 *       pays the same rates as a policy, and the request says so.</li>
 *   <li>At most 104 hours of overtime in a month (Employment (Limitation of Overtime Work) Regulations 1980).</li>
 * </ul>
 */
public final class OvertimeRules {
    private OvertimeRules() {
    }

    public static final BigDecimal NORMAL_HOURS = BigDecimal.valueOf(8);
    public static final BigDecimal MONTHLY_CAP = BigDecimal.valueOf(104);
    public static final BigDecimal EA_WAGE_LIMIT = BigDecimal.valueOf(4000);

    public record Price(String dayType, String dayLabel, BigDecimal multiplier, BigDecimal hourlyRate, BigDecimal amount, boolean actCovered) {
    }

    public static String dayType(LocalDate d) {
        if (Holidays.isHoliday(d)) return "PUBLIC_HOLIDAY";
        if (d.getDayOfWeek() == DayOfWeek.SUNDAY) return "REST_DAY";
        return "NORMAL";
    }

    public static BigDecimal multiplier(String dayType) {
        return switch (dayType) {
            case "PUBLIC_HOLIDAY" -> new BigDecimal("3.0");
            case "REST_DAY" -> new BigDecimal("2.0");
            default -> new BigDecimal("1.5");
        };
    }

    public static BigDecimal hourlyRate(BigDecimal monthlyBasic) {
        return monthlyBasic.divide(BigDecimal.valueOf(26), 10, RoundingMode.HALF_UP).divide(NORMAL_HOURS, 4, RoundingMode.HALF_UP);
    }

    public static Price price(BigDecimal monthlyBasic, LocalDate date, BigDecimal hours) {
        String type = dayType(date);
        BigDecimal m = multiplier(type);
        BigDecimal rate = hourlyRate(monthlyBasic);
        BigDecimal amount = rate.multiply(m).multiply(hours).setScale(2, RoundingMode.HALF_UP);
        String label = switch (type) {
            case "PUBLIC_HOLIDAY" -> "Public holiday: " + Holidays.name(date).orElse("");
            case "REST_DAY" -> "Rest day (Sunday)";
            default -> date.getDayOfWeek() == DayOfWeek.SATURDAY ? "Off day (Saturday)" : "Normal working day";
        };
        return new Price(type, label, m, rate, amount, monthlyBasic.compareTo(EA_WAGE_LIMIT) <= 0);
    }
}
