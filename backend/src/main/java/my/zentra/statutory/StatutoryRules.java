package my.zentra.statutory;

import java.time.YearMonth;
import java.util.List;

import static my.zentra.statutory.RuleSet.bd;

/**
 * Registry of rule sets. Values follow the published 2026 schedules:
 * EPF Third Schedule (11% / 13% up to RM5,000 / 12% above; 2% + 2% for non-Malaysians from Oct 2025 wages),
 * PERKESO Act 4 and Act 800 (RM6,000 ceiling since Oct 2024), SKBBK / LINDUNG 24 JAM (employee only: 0.75% from June 2026,
 * 1.00% from June 2028, 1.25% from June 2031; voluntary for Malaysians since 10 July 2026, mandatory for non-Malaysians),
 * LHDN computerised MTD bands (unchanged since YA2023), and the RM1,700 minimum wage (RM2,000 from June 2027).
 */
public final class StatutoryRules {

    private static final List<RuleSet.TaxBand> BANDS_YA2023 = List.of(
            band("0", "5000", "0", "0", "0"),
            band("5000", "20000", "0.01", "-400", "-800"),
            band("20000", "35000", "0.03", "-250", "-650"),
            band("35000", "50000", "0.06", "600", "600"),
            band("50000", "70000", "0.11", "1500", "1500"),
            band("70000", "100000", "0.19", "3700", "3700"),
            band("100000", "400000", "0.25", "9400", "9400"),
            band("400000", "600000", "0.26", "84400", "84400"),
            band("600000", "2000000", "0.28", "136400", "136400"),
            band("2000000", "999999999", "0.30", "528400", "528400"));

    private static final List<RuleSet> SETS = List.of(
            set("2025.10", YearMonth.of(2025, 10), YearMonth.of(2026, 5), "0", "1700"),
            set("2026.06", YearMonth.of(2026, 6), YearMonth.of(2027, 5), "0.0075", "1700"),
            set("2027.06", YearMonth.of(2027, 6), YearMonth.of(2028, 5), "0.0075", "2000"),
            set("2028.06", YearMonth.of(2028, 6), YearMonth.of(2031, 5), "0.0100", "2000"),
            set("2031.06", YearMonth.of(2031, 6), null, "0.0125", "2000"));

    private StatutoryRules() {
    }

    public static RuleSet forMonth(YearMonth month) {
        return SETS.stream().filter(s -> s.covers(month)).findFirst()
                .orElse(SETS.get(0));
    }

    public static List<RuleSet> all() {
        return SETS;
    }

    private static RuleSet set(String version, YearMonth from, YearMonth to, String skbbk, String minWage) {
        return new RuleSet(version, from, to,
                bd("0.11"), bd("0.13"), bd("0.12"), bd("5000"), bd("0.02"),
                bd("0.005"), bd("0.0175"), bd("0.0125"), bd("0.002"), bd(skbbk),
                bd("6000"), bd("0.01"), bd(minWage),
                bd("9000"), bd("4000"), bd("2000"), bd("4000"),
                BANDS_YA2023);
    }

    private static RuleSet.TaxBand band(String from, String to, String rate, String b13, String b2) {
        return new RuleSet.TaxBand(bd(from), bd(to), bd(rate), bd(b13), bd(b2));
    }
}
