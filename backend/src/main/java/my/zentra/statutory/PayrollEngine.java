package my.zentra.statutory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * The 11-step payroll calculation. Pure function: same input, same output, no database, no clock.
 * Every step is written to a trace so any payslip figure can be explained later.
 */
public final class PayrollEngine {

    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal TWENTY = new BigDecimal("20");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal FIFTY = new BigDecimal("50");
    private static final BigDecimal EPF_EMPLOYER_RATE_60_PLUS = new BigDecimal("0.04");

    private PayrollEngine() {
    }

    /** A pay item for one month. Positive amount = earning. Flags say which statutory wages it counts towards. */
    public record PayItem(String code, String label, BigDecimal amount, boolean epf, boolean socso, boolean pcb, boolean additional) {
    }

    /** Item codes that are never fixed allowances: overtime and expense reimbursements. */
    public static final java.util.Set<String> VARIABLE_PAY = java.util.Set.of("OT", "CLAIM");

    public enum Marital { SINGLE, MARRIED_SPOUSE_NOT_WORKING, MARRIED_SPOUSE_WORKING }

    public record PayInput(
            YearMonth month,
            BigDecimal basic,
            List<PayItem> items,
            List<PayItem> deductions,
            boolean citizen,
            int age,
            Marital marital,
            int children,
            int workingDays,
            BigDecimal unpaidDays,
            BigDecimal zakatThisMonth,
            BigDecimal tp1ReliefThisMonth,
            boolean hrdRegistered,
            // year to date, before this month
            BigDecimal ytdNormalRemuneration,
            BigDecimal ytdEpfEmployee,
            BigDecimal ytdPcb,
            BigDecimal ytdZakat,
            BigDecimal ytdReliefs,
            BigDecimal previousGross,
            boolean skbbkOptOut,
            BigDecimal daysBeforeJoining) {

        /** Same inputs with SKBBK contributions on (the default for every employee). */
        public PayInput(YearMonth month, BigDecimal basic, List<PayItem> items, List<PayItem> deductions, boolean citizen, int age,
                        Marital marital, int children, int workingDays, BigDecimal unpaidDays, BigDecimal zakatThisMonth,
                        BigDecimal tp1ReliefThisMonth, boolean hrdRegistered, BigDecimal ytdNormalRemuneration, BigDecimal ytdEpfEmployee,
                        BigDecimal ytdPcb, BigDecimal ytdZakat, BigDecimal ytdReliefs, BigDecimal previousGross) {
            this(month, basic, items, deductions, citizen, age, marital, children, workingDays, unpaidDays, zakatThisMonth,
                    tp1ReliefThisMonth, hrdRegistered, ytdNormalRemuneration, ytdEpfEmployee, ytdPcb, ytdZakat, ytdReliefs, previousGross, false,
                    BigDecimal.ZERO);
        }

        /** With an SKBBK choice, for someone employed the whole month. */
        public PayInput(YearMonth month, BigDecimal basic, List<PayItem> items, List<PayItem> deductions, boolean citizen, int age,
                        Marital marital, int children, int workingDays, BigDecimal unpaidDays, BigDecimal zakatThisMonth,
                        BigDecimal tp1ReliefThisMonth, boolean hrdRegistered, BigDecimal ytdNormalRemuneration, BigDecimal ytdEpfEmployee,
                        BigDecimal ytdPcb, BigDecimal ytdZakat, BigDecimal ytdReliefs, BigDecimal previousGross, boolean skbbkOptOut) {
            this(month, basic, items, deductions, citizen, age, marital, children, workingDays, unpaidDays, zakatThisMonth,
                    tp1ReliefThisMonth, hrdRegistered, ytdNormalRemuneration, ytdEpfEmployee, ytdPcb, ytdZakat, ytdReliefs, previousGross, skbbkOptOut,
                    BigDecimal.ZERO);
        }
    }

    public record TraceStep(int step, String label, String detail, BigDecimal amount) {
    }

    public record PayResult(
            String ruleVersion,
            BigDecimal basicPaid,
            BigDecimal gross,
            BigDecimal epfEmployee, BigDecimal epfEmployer,
            BigDecimal socsoEmployee, BigDecimal socsoEmployer,
            BigDecimal eisEmployee, BigDecimal eisEmployer,
            BigDecimal skbbkEmployee,
            BigDecimal pcb,
            BigDecimal zakat,
            BigDecimal otherDeductions,
            BigDecimal totalDeductions,
            BigDecimal net,
            BigDecimal hrdLevy,
            BigDecimal employerCost,
            BigDecimal pcbNormalRemuneration,
            List<String> flags,
            List<TraceStep> trace) {
    }

    public static PayResult calculate(PayInput in) {
        RuleSet r = StatutoryRules.forMonth(in.month());
        List<TraceStep> t = new ArrayList<>();
        List<String> flags = new ArrayList<>();
        List<PayItem> items = in.items() == null ? List.of() : in.items();
        List<PayItem> deds = in.deductions() == null ? List.of() : in.deductions();

        // 1. inputs
        t.add(new TraceStep(1, "Load inputs", "Rule set " + r.version() + ", " + items.size() + " pay items, " + deds.size() + " deductions", money(in.basic())));

        // 2. pro-rate
        BigDecimal basicPaid = money(in.basic());
        BigDecimal unpaid = nz(in.unpaidDays());
        BigDecimal notYet = nz(in.daysBeforeJoining());
        BigDecimal off = unpaid.add(notYet);
        if (off.signum() > 0 && in.workingDays() > 0) {
            BigDecimal daysPaid = BigDecimal.valueOf(in.workingDays()).subtract(off).max(BigDecimal.ZERO);
            basicPaid = in.basic().multiply(daysPaid).divide(BigDecimal.valueOf(in.workingDays()), 2, RoundingMode.HALF_UP);
        }
        List<String> why = new ArrayList<>();
        if (notYet.signum() > 0) why.add("joined after " + notYet.stripTrailingZeros().toPlainString() + " working day(s)");
        if (unpaid.signum() > 0) why.add(unpaid.stripTrailingZeros().toPlainString() + " unpaid day(s)");
        t.add(new TraceStep(2, "Pro-rate", why.isEmpty() ? "Full month" : String.join(", ", why) + " of " + in.workingDays(), basicPaid));

        // 3. gross
        BigDecimal itemsTotal = items.stream().map(PayItem::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal gross = money(basicPaid.add(itemsTotal));
        t.add(new TraceStep(3, "Gross pay", "Basic paid + " + items.size() + " item(s)", gross));

        // 4. classify
        BigDecimal epfWage = basicPaid, socsoWage = basicPaid, pcbNormal = basicPaid, pcbAdditional = BigDecimal.ZERO;
        for (PayItem i : items) {
            if (i.epf()) epfWage = epfWage.add(i.amount());
            if (i.socso()) socsoWage = socsoWage.add(i.amount());
            if (i.pcb()) {
                if (i.additional()) pcbAdditional = pcbAdditional.add(i.amount());
                else pcbNormal = pcbNormal.add(i.amount());
            }
        }
        t.add(new TraceStep(4, "Classify items", "EPF wage " + plain(epfWage) + ", SOCSO wage " + plain(socsoWage)
                + ", PCB normal " + plain(pcbNormal) + ", PCB additional " + plain(pcbAdditional), epfWage));

        // 5. EPF
        BigDecimal epfEe, epfEr;
        if (!in.citizen()) {
            BigDecimal band = epfBandWage(epfWage);
            epfEe = ceilRinggit(band.multiply(r.epfForeignRate()));
            epfEr = ceilRinggit(band.multiply(r.epfForeignRate()));
        } else if (in.age() >= 60) {
            epfEe = ZERO;
            epfEr = ceilRinggit(epfBandWage(epfWage).multiply(EPF_EMPLOYER_RATE_60_PLUS));
        } else {
            BigDecimal band = epfBandWage(epfWage);
            epfEe = ceilRinggit(band.multiply(r.epfEmployeeRate()));
            BigDecimal erRate = epfWage.compareTo(r.epfEmployerThreshold()) <= 0 ? r.epfEmployerRateLow() : r.epfEmployerRateHigh();
            epfEr = ceilRinggit(band.multiply(erRate));
        }
        t.add(new TraceStep(5, "EPF", (in.citizen() ? (in.age() >= 60 ? "Malaysian 60+" : "Malaysian under 60") : "Non-Malaysian")
                + ", band wage " + plain(epfBandWage(epfWage)) + ", employer " + plain(epfEr), epfEe));

        // 6. SOCSO, EIS, SKBBK from the official PERKESO schedule (RM6,000 ceiling is the last row)
        PerkesoTable.Row row = PerkesoTable.forWage(socsoWage.max(BigDecimal.ZERO));
        BigDecimal assumed = row.assumedWage();
        // SKBBK: mandatory for non-Malaysians; Malaysians may opt out (voluntary since 10 July 2026)
        boolean skbbkApplies = r.skbbkRate().signum() > 0 && !(in.citizen() && in.skbbkOptOut());
        BigDecimal skbbkAmount = r.skbbkRate().compareTo(PHASE1_SKBBK) == 0 ? row.skbbk() : near05(assumed.multiply(r.skbbkRate()));
        BigDecimal socsoEe, socsoEr, eisEe, eisEr, skbbk;
        String category;
        if (socsoWage.signum() <= 0) {
            socsoEe = socsoEr = eisEe = eisEr = skbbk = ZERO;
            category = "no SOCSO wage";
        } else if (in.age() >= 60) {
            socsoEe = ZERO;
            socsoEr = row.employerSecond();
            eisEe = eisEr = ZERO;
            skbbk = skbbkApplies ? skbbkAmount : ZERO;
            category = "second category (60+)";
        } else {
            socsoEe = row.employee();
            socsoEr = row.employer();
            boolean eisCovered = in.citizen() && in.age() >= 18;
            eisEe = eisCovered ? up05(assumed.min(r.socsoCeiling()).multiply(r.eisRate())) : ZERO;
            eisEr = eisEe;
            skbbk = skbbkApplies ? skbbkAmount : ZERO;
            category = "first category";
        }
        t.add(new TraceStep(6, "SOCSO, EIS, SKBBK", "Band up to " + (row.upTo() == null ? "ceiling" : plain(row.upTo())) + ", " + category
                + ", SOCSO employer " + plain(socsoEr) + ", EIS " + plain(eisEe) + ", SKBBK " + plain(skbbk)
                + (in.citizen() && in.skbbkOptOut() ? " (opted out)" : ""), socsoEe));

        // 7. PCB
        BigDecimal epfOnNormal = epfWage.signum() == 0 ? ZERO
                : epfEe.multiply(pcbNormal.min(epfWage)).divide(epfWage, 2, RoundingMode.HALF_UP);
        BigDecimal epfOnAdditional = epfEe.subtract(epfOnNormal).max(BigDecimal.ZERO);
        BigDecimal zakat = money(nz(in.zakatThisMonth()));
        Pcb pcb = pcb(r, in, pcbNormal, epfOnNormal, pcbAdditional, epfOnAdditional, zakat);
        t.add(new TraceStep(7, "PCB", "Normal " + plain(pcb.normal()) + ", additional " + plain(pcb.additional())
                + ", P = " + plain(pcb.p()) + ", n = " + pcb.n(), pcb.total()));

        // 8. other deductions
        BigDecimal other = money(deds.stream().map(PayItem::amount).reduce(BigDecimal.ZERO, BigDecimal::add).abs());
        t.add(new TraceStep(8, "Other deductions", deds.size() + " item(s)" + (zakat.signum() > 0 ? ", zakat " + plain(zakat) : ""), other));

        // 9. net
        BigDecimal totalDed = money(epfEe.add(socsoEe).add(eisEe).add(skbbk).add(pcb.total()).add(zakat).add(other));
        BigDecimal net = money(gross.subtract(totalDed));
        t.add(new TraceStep(9, "Net pay", "Gross " + plain(gross) + " minus deductions " + plain(totalDed), net));

        // 10. employer cost
        BigDecimal hrd = (in.hrdRegistered() && in.citizen()) ? money(basicPaid.add(fixedAllowances(items)).multiply(r.hrdLevyRate())) : ZERO;
        BigDecimal cost = money(gross.add(epfEr).add(socsoEr).add(eisEr).add(hrd));
        t.add(new TraceStep(10, "Employer cost", "Gross + EPF " + plain(epfEr) + " + SOCSO " + plain(socsoEr) + " + EIS " + plain(eisEr) + " + HRD " + plain(hrd), cost));

        // 11. validate
        if (net.signum() < 0) flags.add("NEGATIVE_NET");
        if (in.basic().compareTo(r.minimumWage()) < 0) flags.add("BELOW_MINIMUM_WAGE");
        RuleSet next = StatutoryRules.forMonth(in.month().plusMonths(7));
        if (in.basic().compareTo(r.minimumWage()) >= 0 && in.basic().compareTo(next.minimumWage()) < 0) flags.add("BELOW_UPCOMING_MINIMUM_WAGE");
        if (in.previousGross() != null && in.previousGross().signum() > 0) {
            BigDecimal change = gross.subtract(in.previousGross()).abs().divide(in.previousGross(), 4, RoundingMode.HALF_UP);
            if (change.compareTo(new BigDecimal("0.20")) > 0) flags.add("VARIANCE_OVER_20_PERCENT");
        }
        if (unpaid.signum() > 0) flags.add("UNPAID_LEAVE_APPLIED");
        if (notYet.signum() > 0) flags.add("JOINED_MID_MONTH");
        t.add(new TraceStep(11, "Validate", flags.isEmpty() ? "No flags" : String.join(", ", flags), BigDecimal.valueOf(flags.size())));

        return new PayResult(r.version(), basicPaid, gross, epfEe, epfEr, socsoEe, socsoEr, eisEe, eisEr, skbbk,
                pcb.total(), zakat, other, totalDed, net, hrd, cost, money(pcbNormal), List.copyOf(flags), List.copyOf(t));
    }

    // ------------------------------------------------------------------ PCB
    record Pcb(BigDecimal normal, BigDecimal additional, BigDecimal total, BigDecimal p, int n) {
    }

    static Pcb pcb(RuleSet r, PayInput in, BigDecimal y1, BigDecimal k1, BigDecimal yt, BigDecimal kt, BigDecimal zakatNow) {
        int n = 12 - in.month().getMonthValue();
        BigDecimal nB = BigDecimal.valueOf(n);
        BigDecimal y = nz(in.ytdNormalRemuneration());
        BigDecimal k = nz(in.ytdEpfEmployee());
        BigDecimal x = nz(in.ytdPcb());
        BigDecimal z = nz(in.ytdZakat()).add(zakatNow);
        BigDecimal reliefs = r.individualRelief()
                .add(in.marital() == Marital.MARRIED_SPOUSE_NOT_WORKING ? r.spouseRelief() : BigDecimal.ZERO)
                .add(r.childRelief().multiply(BigDecimal.valueOf(Math.max(0, in.children()))))
                .add(nz(in.ytdReliefs())).add(nz(in.tp1ReliefThisMonth()));
        int category = in.marital() == Marital.MARRIED_SPOUSE_NOT_WORKING ? 2 : 1;

        BigDecimal kNormal = k.add(k1).add(k1.multiply(nB)).min(r.epfReliefCap());
        BigDecimal pNormal = y.add(y1).add(y1.multiply(nB)).subtract(kNormal).subtract(reliefs);
        BigDecimal taxNormal = annualTax(r, pNormal, category);
        BigDecimal mtdNormal = taxNormal.subtract(z).subtract(x).divide(BigDecimal.valueOf(n + 1L), 2, RoundingMode.DOWN).max(BigDecimal.ZERO);
        mtdNormal = up05(mtdNormal);

        BigDecimal mtdAdd = ZERO;
        BigDecimal pAll = pNormal;
        if (yt.signum() > 0) {
            BigDecimal kAll = k.add(k1).add(k1.multiply(nB)).add(kt).min(r.epfReliefCap());
            pAll = y.add(y1).add(y1.multiply(nB)).add(yt).subtract(kAll).subtract(reliefs);
            BigDecimal taxAll = annualTax(r, pAll, category);
            BigDecimal alreadyCovered = x.add(z).add(mtdNormal.multiply(BigDecimal.valueOf(n + 1L)));
            mtdAdd = up05(taxAll.subtract(alreadyCovered).max(BigDecimal.ZERO).setScale(2, RoundingMode.DOWN));
        }
        // LHDN: a total MTD below RM10 (before zakat) is not deducted
        BigDecimal total = money(mtdNormal.add(mtdAdd));
        if (total.compareTo(BigDecimal.TEN) < 0) {
            return new Pcb(ZERO, ZERO, ZERO, money(pAll), n);
        }
        return new Pcb(mtdNormal, mtdAdd, total, money(pAll), n);
    }

    static BigDecimal annualTax(RuleSet r, BigDecimal p, int category) {
        if (p.signum() <= 0) return ZERO;
        for (RuleSet.TaxBand b : r.taxBands()) {
            if (p.compareTo(b.from()) > 0 && p.compareTo(b.to()) <= 0) {
                BigDecimal bValue = category == 2 ? b.bCategory2() : b.bCategory1And3();
                BigDecimal tax = p.subtract(b.from()).multiply(b.rate()).add(bValue);
                return money(tax.max(BigDecimal.ZERO));
            }
        }
        return ZERO;
    }

    // ------------------------------------------------------------------ helpers
    /** EPF Third Schedule: RM20 bands up to RM5,000, RM100 bands up to RM20,000, exact wage above. */
    static BigDecimal epfBandWage(BigDecimal w) {
        if (w.signum() <= 0) return BigDecimal.ZERO;
        if (w.compareTo(new BigDecimal("5000")) <= 0) return ceilTo(w, TWENTY);
        if (w.compareTo(new BigDecimal("20000")) <= 0) return ceilTo(w, HUNDRED);
        return w;
    }

    /** PERKESO schedules use the midpoint of each RM100 wage band as the assumed wage. */
    static BigDecimal assumedWage(BigDecimal w) {
        if (w.signum() <= 0) return BigDecimal.ZERO;
        return ceilTo(w, HUNDRED).subtract(FIFTY);
    }

    static BigDecimal ceilTo(BigDecimal w, BigDecimal step) {
        return w.divide(step, 0, RoundingMode.CEILING).multiply(step);
    }

    static BigDecimal ceilRinggit(BigDecimal v) {
        return v.setScale(0, RoundingMode.CEILING).setScale(2);
    }

    static final BigDecimal PHASE1_SKBBK = new BigDecimal("0.0075");

    /** Nearest 5 sen, used for SKBBK phases whose official table is not yet published. */
    static BigDecimal near05(BigDecimal v) {
        return v.multiply(TWENTY).setScale(0, RoundingMode.HALF_UP).divide(TWENTY, 2, RoundingMode.UNNECESSARY);
    }

    /** Round up to the next 5 sen. */
    static BigDecimal up05(BigDecimal v) {
        BigDecimal twenty = v.multiply(TWENTY).setScale(0, RoundingMode.CEILING);
        return twenty.divide(TWENTY, 2, RoundingMode.UNNECESSARY);
    }

    static BigDecimal fixedAllowances(List<PayItem> items) {
        // HRD levy is on basic wages and fixed allowances; overtime and reimbursements are not fixed allowances
        return items.stream().filter(i -> !i.additional() && i.amount().signum() > 0 && !VARIABLE_PAY.contains(i.code()))
                .map(PayItem::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    static String plain(BigDecimal v) {
        return money(v).toPlainString();
    }
}
