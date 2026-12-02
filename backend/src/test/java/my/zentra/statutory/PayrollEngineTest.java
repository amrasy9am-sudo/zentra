package my.zentra.statutory;

import my.zentra.statutory.PayrollEngine.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Reference cases checked by hand against the KWSP Third Schedule, PERKESO tables and the LHDN MTD formula. */
class PayrollEngineTest {

    static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    static PayResult single(String basic, String allowance, YearMonth m, String ytdY, String ytdK, String ytdX) {
        List<PayItem> items = allowance == null ? List.of()
                : List.of(new PayItem("TRANSPORT", "Transport allowance", bd(allowance), true, true, true, false));
        return PayrollEngine.calculate(new PayInput(m, bd(basic), items, List.of(), true, 28, Marital.SINGLE, 0, 22,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true, bd(ytdY), bd(ytdK), bd(ytdX), BigDecimal.ZERO, BigDecimal.ZERO, null));
    }

    @Test
    void januaryExecutiveMatchesPublishedTables() {
        PayResult r = single("4500", "300", YearMonth.of(2026, 1), "0", "0", "0");
        assertEquals("2025.10", r.ruleVersion());
        assertEquals(bd("4800.00"), r.gross());
        assertEquals(bd("528.00"), r.epfEmployee());   // 11% of RM4,800 band upper bound
        assertEquals(bd("624.00"), r.epfEmployer());   // 13% because wages are up to RM5,000
        assertEquals(bd("23.75"), r.socsoEmployee());
        assertEquals(bd("83.15"), r.socsoEmployer());
        assertEquals(bd("9.50"), r.eisEmployee());
        assertEquals(bd("0.00"), r.skbbkEmployee());   // SKBBK starts June 2026
        assertEquals(bd("98.00"), r.pcb());
        assertEquals(bd("4140.75"), r.net());
        assertEquals(bd("5564.65"), r.employerCost());
        assertTrue(r.flags().isEmpty());
        assertEquals(11, r.trace().size());
    }

    @Test
    void decemberUsesYearToDateAndSkbbk() {
        PayResult r = single("4500", "300", YearMonth.of(2026, 12), "52800", "5808", "1078");
        assertEquals("2026.06", r.ruleVersion());
        assertEquals(bd("98.00"), r.pcb());
        assertEquals(bd("35.65"), r.skbbkEmployee());
        assertEquals(bd("4105.10"), r.net());
    }

    @Test
    void highEarnerHitsPerkesoCeilingAndTwelvePercentEmployerEpf() {
        PayResult r = single("8900", null, YearMonth.of(2026, 12), "97900", "10769", "7537");
        assertEquals(bd("979.00"), r.epfEmployee());
        assertEquals(bd("1068.00"), r.epfEmployer());
        assertEquals(bd("29.75"), r.socsoEmployee());
        assertEquals(bd("104.15"), r.socsoEmployer());
        assertEquals(bd("11.90"), r.eisEmployee());
        assertEquals(bd("44.65"), r.skbbkEmployee());
        assertEquals(bd("685.00"), r.pcb());
    }

    @Test
    void bonusIsTaxedAsAdditionalRemunerationAndFlagged() {
        PayResult r = PayrollEngine.calculate(new PayInput(YearMonth.of(2026, 12), bd("6100"),
                List.of(new PayItem("BONUS", "Bonus", bd("3000"), true, false, true, true)), List.of(), true, 35,
                Marital.MARRIED_SPOUSE_NOT_WORKING, 2, 22, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true,
                bd("67100"), bd("7381"), bd("1000"), BigDecimal.ZERO, BigDecimal.ZERO, bd("6100")));
        assertEquals(bd("9100.00"), r.gross());
        assertEquals(bd("1072.00"), r.pcb());
        assertTrue(r.flags().contains("VARIANCE_OVER_20_PERCENT"));
    }

    @Test
    void foreignWorkerPaysTwoPercentEpfNoEisAndUnpaidLeaveProrates() {
        PayResult r = PayrollEngine.calculate(new PayInput(YearMonth.of(2026, 12), bd("2350"), List.of(), List.of(), false, 30,
                Marital.SINGLE, 0, 22, bd("2"), BigDecimal.ZERO, BigDecimal.ZERO, true,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null));
        assertEquals(bd("2136.36"), r.basicPaid());
        assertEquals(bd("43.00"), r.epfEmployee());
        assertEquals(bd("43.00"), r.epfEmployer());
        assertEquals(bd("0.00"), r.eisEmployee());
        assertTrue(r.flags().contains("UNPAID_LEAVE_APPLIED"));
    }

    @Test
    void ruleSetsCoverEveryMonthWithoutGaps() {
        for (YearMonth m = YearMonth.of(2025, 10); m.isBefore(YearMonth.of(2030, 1)); m = m.plusMonths(1)) {
            YearMonth month = m;
            long n = StatutoryRules.all().stream().filter(r -> r.covers(month)).count();
            assertEquals(1, n, "exactly one rule set for " + m);
        }
        assertEquals(0, bd("2000").compareTo(StatutoryRules.forMonth(YearMonth.of(2027, 6)).minimumWage()));
    }

    // ------------------------------------------------------------------ official schedule checks

    static PayResult month(String basic, YearMonth m, boolean citizen, int age, boolean optOut) {
        return PayrollEngine.calculate(new PayInput(m, bd(basic), List.of(), List.of(), citizen, age, Marital.SINGLE, 0, 22,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, null, optOut));
    }

    static final YearMonth DEC_2026 = YearMonth.of(2026, 12);

    @org.junit.jupiter.params.ParameterizedTest(name = "PERKESO row for RM{0}: employer {1}, employee {2}, SKBBK {3}")
    @org.junit.jupiter.params.provider.CsvSource({
            // wage, employer, employee, SKBBK  (PERKESO Act 4 table incl. SKBBK, in force 1 June 2026)
            "1700.00, 28.85, 8.25, 12.35",
            "1700.01, 30.65, 8.75, 13.15",
            "1550.00, 27.15, 7.75, 11.65",
            "2000.00, 34.15, 9.75, 14.65",
            "3000.00, 51.65, 14.75, 22.15",
            "4800.00, 83.15, 23.75, 35.65",
            "5950.00, 104.15, 29.75, 44.65",
            "12000.00, 104.15, 29.75, 44.65"})
    void perkesoAmountsComeFromTheOfficialTable(String wage, String er, String ee, String skbbk) {
        PayResult r = month(wage, DEC_2026, true, 30, false);
        assertEquals(bd(er), r.socsoEmployer());
        assertEquals(bd(ee), r.socsoEmployee());
        assertEquals(bd(skbbk), r.skbbkEmployee());
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "EIS for RM{0} is {1}")
    @org.junit.jupiter.params.provider.CsvSource({"1700.00, 3.30", "2000.00, 3.90", "4800.00, 9.50", "6000.00, 11.90", "15000.00, 11.90"})
    void eisFollowsTheAct800Schedule(String wage, String eis) {
        PayResult r = month(wage, DEC_2026, true, 30, false);
        assertEquals(bd(eis), r.eisEmployee());
        assertEquals(bd(eis), r.eisEmployer());
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "EPF for RM{0}: employee {1}, employer {2}")
    @org.junit.jupiter.params.provider.CsvSource({
            // KWSP Third Schedule: RM20 bands to RM5,000, RM100 bands to RM20,000, amount rounded up to the ringgit
            "1700.00, 187.00, 221.00",
            "2501.00, 278.00, 328.00",
            "5000.00, 550.00, 650.00",
            "5000.01, 561.00, 612.00",
            "8900.00, 979.00, 1068.00"})
    void epfFollowsTheThirdSchedule(String wage, String ee, String er) {
        PayResult r = month(wage, DEC_2026, true, 30, false);
        assertEquals(bd(ee), r.epfEmployee());
        assertEquals(bd(er), r.epfEmployer());
    }

    @Test
    void foreignWorkersPayTwoPercentEpfOnTheBandAndMandatorySkbbk() {
        PayResult r = month("2130", DEC_2026, false, 30, true);
        assertEquals(bd("43.00"), r.epfEmployee()); // 2% of the RM2,140 band, rounded up
        assertEquals(bd("43.00"), r.epfEmployer());
        assertEquals(bd("0.00"), r.eisEmployee());   // EIS does not cover non-Malaysians
        assertEquals(bd("16.15"), r.skbbkEmployee()); // opting out is not available to non-Malaysians
        assertEquals(bd("37.65"), r.socsoEmployer());
    }

    @Test
    void malaysiansCanOptOutOfSkbbk() {
        assertEquals(bd("0.00"), month("3000", DEC_2026, true, 30, true).skbbkEmployee());
        assertEquals(bd("22.15"), month("3000", DEC_2026, true, 30, false).skbbkEmployee());
    }

    @Test
    void noSkbbkBeforeJune2026() {
        assertEquals(bd("0.00"), month("3000", YearMonth.of(2026, 5), true, 30, false).skbbkEmployee());
        assertEquals(bd("22.15"), month("3000", YearMonth.of(2026, 6), true, 30, false).skbbkEmployee());
    }

    @Test
    void employeesAged60AndAboveMoveToTheSecondCategory() {
        PayResult r = month("3000", DEC_2026, true, 61, false);
        assertEquals(bd("0.00"), r.socsoEmployee());
        assertEquals(bd("36.90"), r.socsoEmployer()); // second category, employer only
        assertEquals(bd("0.00"), r.eisEmployee());
        assertEquals(bd("0.00"), r.epfEmployee());
        assertEquals(bd("120.00"), r.epfEmployer()); // 4% for Malaysians aged 60 and above
    }

    @Test
    void pcbBelowTenRinggitIsNotDeducted() {
        // single, RM3,500 a month: annual tax works out to about RM1.67 a month, so nothing is withheld
        assertEquals(bd("0.00"), month("3500", YearMonth.of(2026, 1), true, 30, false).pcb());
        // RM4,000: RM200 a year, RM16.70 a month after rounding up to 5 sen
        assertEquals(bd("16.70"), month("4000", YearMonth.of(2026, 1), true, 30, false).pcb());
    }

    @Test
    void pcbForAMarriedEmployeeWithChildren() {
        // P = 6,100 x 12 - 4,000 EPF relief - (9,000 + 4,000 + 2 x 2,000) = 52,200
        // tax = (52,200 - 50,000) x 11% + 1,500 = 1,742; / 12 = 145.17, rounded up to 145.20
        PayResult r = PayrollEngine.calculate(new PayInput(YearMonth.of(2026, 1), bd("6100"), List.of(), List.of(), true, 35,
                Marital.MARRIED_SPOUSE_NOT_WORKING, 2, 22, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null));
        assertEquals(bd("145.20"), r.pcb());
    }

    @Test
    void skbbkRisesInPhases() {
        assertEquals(0, bd("0.0075").compareTo(StatutoryRules.forMonth(YearMonth.of(2028, 5)).skbbkRate()));
        assertEquals(0, bd("0.0100").compareTo(StatutoryRules.forMonth(YearMonth.of(2028, 6)).skbbkRate()));
        assertEquals(0, bd("0.0125").compareTo(StatutoryRules.forMonth(YearMonth.of(2031, 6)).skbbkRate()));
    }

    @Test
    void officialTableIsInternallyConsistent() {
        java.math.BigDecimal prevUpTo = BigDecimal.ZERO;
        for (PerkesoTable.Row row : PerkesoTable.ROWS) {
            assertEquals(0, prevUpTo.compareTo(row.from()), "bands must be contiguous at " + row.from());
            if (row.upTo() != null) prevUpTo = row.upTo();
            // every amount is a whole multiple of 5 sen
            for (BigDecimal v : List.of(row.employer(), row.employee(), row.skbbk(), row.employerSecond())) {
                assertEquals(0, v.multiply(bd("20")).stripTrailingZeros().scale() <= 0 ? 0 : 1, "not a 5-sen amount: " + v);
            }
            // from RM400 up, amounts sit within 5 sen of the statutory rate on the band midpoint
            if (row.from().compareTo(bd("400")) >= 0) {
                BigDecimal mid = row.assumedWage();
                assertTrue(row.employer().subtract(mid.multiply(bd("0.0175"))).abs().compareTo(bd("0.05")) < 0, "employer " + row.from());
                assertTrue(row.employee().subtract(mid.multiply(bd("0.005"))).abs().compareTo(bd("0.05")) < 0, "employee " + row.from());
                assertTrue(row.skbbk().subtract(mid.multiply(bd("0.0075"))).abs().compareTo(bd("0.05")) < 0, "skbbk " + row.from());
            }
        }
    }

    @Test
    void aNewJoinersFirstMonthIsProRated() {
        // 22 working days, joined after 7 of them: paid for 15
        PayResult r = PayrollEngine.calculate(new PayInput(YearMonth.of(2026, 12), bd("4400"), List.of(), List.of(), true, 30,
                Marital.SINGLE, 0, 22, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, false, bd("7")));
        assertEquals(bd("3000.00"), r.basicPaid());
        assertTrue(r.flags().contains("JOINED_MID_MONTH"));
        assertFalse(r.flags().contains("BELOW_MINIMUM_WAGE"), "the minimum wage check uses the full-month rate");
    }
}
