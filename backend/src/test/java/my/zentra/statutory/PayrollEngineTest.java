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
}
