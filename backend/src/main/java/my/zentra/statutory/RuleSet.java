package my.zentra.statutory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * One version of the Malaysian statutory rules, valid for a range of wage months.
 * A rule change is a new RuleSet with a new effective date, never an edit to an old one,
 * so payslips that were locked under an earlier version can always be explained.
 */
public record RuleSet(
        String version,
        YearMonth effectiveFrom,
        YearMonth effectiveTo,               // inclusive, null = open-ended
        BigDecimal epfEmployeeRate,          // Malaysian under 60
        BigDecimal epfEmployerRateLow,       // wages up to the threshold
        BigDecimal epfEmployerRateHigh,      // wages above the threshold
        BigDecimal epfEmployerThreshold,
        BigDecimal epfForeignRate,           // employee and employer, non-Malaysian
        BigDecimal socsoEmployeeRate,        // first category
        BigDecimal socsoEmployerRate,        // first category
        BigDecimal socsoSecondCategoryEmployerRate,
        BigDecimal eisRate,                  // employee and employer each
        BigDecimal skbbkRate,                // employee only
        BigDecimal socsoCeiling,
        BigDecimal hrdLevyRate,
        BigDecimal minimumWage,
        BigDecimal individualRelief,
        BigDecimal spouseRelief,
        BigDecimal childRelief,
        BigDecimal epfReliefCap,
        List<TaxBand> taxBands) {

    public boolean covers(YearMonth month) {
        return !month.isBefore(effectiveFrom) && (effectiveTo == null || !month.isAfter(effectiveTo));
    }

    /** A PCB band: chargeable income above {@code from} is taxed at {@code rate}; B values include rebates. */
    public record TaxBand(BigDecimal from, BigDecimal to, BigDecimal rate, BigDecimal bCategory1And3, BigDecimal bCategory2) {
    }

    public static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    public static LocalDate firstDay(YearMonth m) {
        return m.atDay(1);
    }
}
