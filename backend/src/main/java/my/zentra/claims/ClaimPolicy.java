package my.zentra.claims;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The company's claim policy, which used to live in the staff handbook. Limits are checked when the claim is sent,
 * not when finance finds the receipt at month end.
 */
public final class ClaimPolicy {
    private ClaimPolicy() {
    }

    public enum Period { MONTH, YEAR, CLAIM }

    public record Rule(String code, String label, boolean receipt, BigDecimal limit, Period per, String note) {
    }

    /** Mileage for driving your own car on company business. */
    public static final BigDecimal MILEAGE_RATE = new BigDecimal("0.60");
    public static final int SUBMIT_WITHIN_DAYS = 60;
    public static final int MAX_RECEIPT_BYTES = 1_500_000;

    public static final Map<String, Rule> RULES = new LinkedHashMap<>();

    static {
        add(new Rule("MILEAGE", "Mileage", false, new BigDecimal("1200"), Period.MONTH, "RM0.60 per km in your own car. No receipt needed; say where you went."));
        add(new Rule("TOLL_PARKING", "Toll and parking", true, new BigDecimal("300"), Period.MONTH, "Touch 'n Go statement or parking receipt."));
        add(new Rule("MEALS", "Client or outstation meals", true, new BigDecimal("200"), Period.MONTH, "Name the client or the trip."));
        add(new Rule("MEDICAL", "Outpatient medical", true, new BigDecimal("500"), Period.YEAR, "Clinic receipt. Panel clinics bill the company directly."));
        add(new Rule("PHONE", "Work phone bill", true, new BigDecimal("100"), Period.MONTH, "For staff without a phone allowance."));
        add(new Rule("OTHER", "Other work expense", true, new BigDecimal("500"), Period.CLAIM, "Anything else bought for work, such as supplies."));
    }

    private static void add(Rule r) {
        RULES.put(r.code(), r);
    }
}
