package my.zentra.statutory;

import my.zentra.common.Holidays;
import my.zentra.overtime.OvertimeRules;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Employment Act 1955 overtime: s60I rate of pay, s60A(3) 1.5x, s60(3) 2x on a rest day, s60D(3) 3x on a public holiday. */
class OvertimeRulesTest {
    static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    @Test
    void hourlyRateIsMonthlyBasicOver26DaysOver8Hours() {
        // 2,600 / 26 = 100 a day, / 8 = 12.50 an hour
        assertEquals(0, bd("12.50").compareTo(OvertimeRules.hourlyRate(bd("2600"))));
        assertEquals(0, bd("21.6346").compareTo(OvertimeRules.hourlyRate(bd("4500"))));
    }

    @Test
    void normalDayRestDayAndPublicHolidayMultipliers() {
        BigDecimal basic = bd("2600");
        var wed = OvertimeRules.price(basic, LocalDate.of(2026, 12, 2), bd("2"));
        assertEquals("NORMAL", wed.dayType());
        assertEquals(0, bd("37.50").compareTo(wed.amount()), "2 h x 12.50 x 1.5");
        var sat = OvertimeRules.price(basic, LocalDate.of(2026, 12, 5), bd("2"));
        assertEquals("NORMAL", sat.dayType(), "Saturday is an off day, paid at 1.5x");
        var sun = OvertimeRules.price(basic, LocalDate.of(2026, 12, 6), bd("4"));
        assertEquals("REST_DAY", sun.dayType());
        assertEquals(0, bd("100.00").compareTo(sun.amount()), "4 h x 12.50 x 2");
        var xmas = OvertimeRules.price(basic, LocalDate.of(2026, 12, 25), bd("3"));
        assertEquals("PUBLIC_HOLIDAY", xmas.dayType());
        assertEquals(0, bd("112.50").compareTo(xmas.amount()), "3 h x 12.50 x 3");
        assertTrue(xmas.dayLabel().contains("Christmas"));
    }

    @Test
    void aPublicHolidayOnSundayIsStillPaidAsAPublicHoliday() {
        assertTrue(Holidays.isHoliday(LocalDate.of(2026, 11, 8)), "Deepavali 2026 falls on a Sunday");
        assertEquals("PUBLIC_HOLIDAY", OvertimeRules.dayType(LocalDate.of(2026, 11, 8)));
        assertEquals("PUBLIC_HOLIDAY", OvertimeRules.dayType(LocalDate.of(2026, 11, 9)), "and Monday is the replacement holiday");
    }

    @Test
    void theActCoversEmployeesEarningUpToRm4000() {
        assertTrue(OvertimeRules.price(bd("4000"), LocalDate.of(2026, 12, 2), bd("1")).actCovered());
        assertFalse(OvertimeRules.price(bd("4000.01"), LocalDate.of(2026, 12, 2), bd("1")).actCovered());
    }

    @Test
    void overtimeAndReimbursementsAreNotPartOfTheHrdLevyBase() {
        var items = java.util.List.of(
                new PayrollEngine.PayItem("RESP", "Responsibility allowance", bd("300"), true, true, true, false),
                new PayrollEngine.PayItem("OT", "Overtime", bd("250"), false, true, true, false),
                new PayrollEngine.PayItem("CLAIM", "Expense claims", bd("80"), false, false, false, true));
        assertEquals(0, bd("300").compareTo(PayrollEngine.fixedAllowances(items)));
    }
}
