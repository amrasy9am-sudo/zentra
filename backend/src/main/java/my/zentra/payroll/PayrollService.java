package my.zentra.payroll;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import my.zentra.audit.AuditService;
import my.zentra.claims.ExpenseClaim;
import my.zentra.claims.ExpenseClaimRepository;
import my.zentra.overtime.OvertimeRepository;
import my.zentra.overtime.OvertimeRequest;
import my.zentra.common.ApiException;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.company.Company;
import my.zentra.company.CompanyRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.employee.SalaryItem;
import my.zentra.employee.SalaryItemRepository;
import my.zentra.leave.LeaveRequest;
import my.zentra.leave.LeaveRequestRepository;
import my.zentra.leave.LeaveType;
import my.zentra.leave.LeaveTypeRepository;
import my.zentra.statutory.PayrollEngine;
import my.zentra.statutory.PayrollEngine.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class PayrollService {
    private final PayrollRunRepository runs;
    private final PayslipRepository payslips;
    private final EmployeeRepository employees;
    private final SalaryItemRepository salaryItems;
    private final LeaveRequestRepository leaves;
    private final LeaveTypeRepository leaveTypes;
    private final CompanyRepository companies;
    private final AuditService audit;
    private final ObjectMapper json;
    private final OvertimeRepository overtime;
    private final ExpenseClaimRepository claims;

    public PayrollService(PayrollRunRepository runs, PayslipRepository payslips, EmployeeRepository employees, SalaryItemRepository salaryItems,
                          LeaveRequestRepository leaves, LeaveTypeRepository leaveTypes, CompanyRepository companies, AuditService audit, ObjectMapper json, OvertimeRepository overtime, ExpenseClaimRepository claims) {
        this.runs = runs;
        this.payslips = payslips;
        this.employees = employees;
        this.salaryItems = salaryItems;
        this.leaves = leaves;
        this.leaveTypes = leaveTypes;
        this.companies = companies;
        this.audit = audit;
        this.json = json;
        this.overtime = overtime;
        this.claims = claims;
    }

    @Transactional
    public PayrollRun create(Long companyId, YearMonth period) {
        if (runs.findByCompanyIdAndPeriod(companyId, period.toString()).isPresent()) {
            throw ApiException.bad("A payroll run for " + period + " already exists.");
        }
        Company c = companies.findById(companyId).orElseThrow(() -> ApiException.notFound("Company"));
        PayrollRun r = new PayrollRun();
        r.companyId = companyId;
        r.period = period.toString();
        r.payDate = period.atDay(Math.min(c.payDay, period.lengthOfMonth()));
        r.status = "DRAFT";
        zeroTotals(r);
        runs.save(r);
        audit.log(companyId, "CREATE", "Payroll run " + r.period, "Draft created, pay day " + r.payDate);
        return r;
    }

    @Transactional
    public PayrollRun calculate(Long companyId, Long runId) {
        PayrollRun run = runs.findByIdAndCompanyId(runId, companyId).orElseThrow(() -> ApiException.notFound("Payroll run"));
        if ("LOCKED".equals(run.status)) throw ApiException.bad("This run is locked and cannot be recalculated.");
        Company company = companies.findById(companyId).orElseThrow();
        YearMonth period = YearMonth.parse(run.period);
        LocalDate first = period.atDay(1), last = period.atEndOfMonth();

        Set<String> previouslyAcknowledged = payslips.findByRunIdOrderByIdAsc(runId).stream()
                .filter(p -> p.acknowledged).map(p -> p.employeeId + ":" + p.flags).collect(Collectors.toSet());
        payslips.deleteByRunId(runId);
        payslips.flush();

        Map<Long, LeaveType> types = leaveTypes.findByCompanyIdOrderByIdAsc(companyId).stream().collect(Collectors.toMap(t -> t.id, t -> t));
        List<LeaveRequest> monthLeave = leaves.findByCompanyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(companyId, last, first);
        Map<Long, List<SalaryItem>> itemsByEmployee = salaryItems.findByCompanyId(companyId).stream().collect(Collectors.groupingBy(i -> i.employeeId));

        // approved overtime and expense claims not paid in an earlier run are paid in this one; a recalculation releases
        // this run's earlier picks first, so something approved after the last calculation is included now
        List<OvertimeRequest> ot = overtime.findByCompanyIdAndStatus(companyId, "APPROVED");
        List<ExpenseClaim> cl = claims.findByCompanyIdAndStatus(companyId, "APPROVED");
        ot.stream().filter(o -> run.period.equals(o.paidPeriod)).forEach(o -> o.paidPeriod = null);
        cl.stream().filter(c -> run.period.equals(c.paidPeriod)).forEach(c -> c.paidPeriod = null);
        Map<Long, List<OvertimeRequest>> otBy = ot.stream().filter(o -> o.paidPeriod == null && !o.workDate.isAfter(last))
                .collect(Collectors.groupingBy(o -> o.employeeId));
        Map<Long, List<ExpenseClaim>> claimBy = cl.stream().filter(c -> c.paidPeriod == null && !c.expenseDate.isAfter(last))
                .collect(Collectors.groupingBy(c -> c.employeeId));

        List<Employee> staff = employees.findByCompanyIdAndStatusNot(companyId, "RESIGNED").stream()
                .filter(e -> !e.joinDate.isAfter(last)).sorted(Comparator.comparing(e -> e.fullName)).toList();
        List<Payslip> out = new ArrayList<>();
        for (Employee e : staff) {
            BigDecimal unpaid = monthLeave.stream()
                    .filter(l -> l.employeeId.equals(e.id) && "APPROVED".equals(l.status) && types.containsKey(l.leaveTypeId) && !types.get(l.leaveTypeId).paid)
                    .map(l -> workdaysInside(l.startDate, l.endDate, first, last)).reduce(BigDecimal.ZERO, BigDecimal::add);
            List<SalaryItem> its = itemsByEmployee.getOrDefault(e.id, List.of()).stream()
                    .filter(i -> i.recurring || run.period.equals(i.period)).toList();
            List<PayItem> extra = new ArrayList<>();
            List<OvertimeRequest> myOt = otBy.getOrDefault(e.id, List.of());
            if (!myOt.isEmpty()) {
                BigDecimal hours = myOt.stream().map(o -> o.hours).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal amount = myOt.stream().map(o -> o.amount).reduce(BigDecimal.ZERO, BigDecimal::add);
                // overtime is wages for SOCSO and EIS and taxable, but not EPF wages (EPF Act, Third Schedule exclusions)
                extra.add(new PayItem("OT", "Overtime, " + hours.stripTrailingZeros().toPlainString() + " h approved", amount, false, true, true, false));
                myOt.forEach(o -> o.paidPeriod = run.period);
            }
            List<ExpenseClaim> myClaims = claimBy.getOrDefault(e.id, List.of());
            if (!myClaims.isEmpty()) {
                BigDecimal amount = myClaims.stream().map(c -> c.amount).reduce(BigDecimal.ZERO, BigDecimal::add);
                // a reimbursement of work expenses is not pay: no EPF, SOCSO, EIS, PCB or HRD levy
                extra.add(new PayItem("CLAIM", "Expense claims reimbursed (" + myClaims.size() + ")", amount, false, false, false, true));
                myClaims.forEach(c -> c.paidPeriod = run.period);
            }
            Payslip p = compute(company, e, period, its, unpaid, extra);
            p.runId = runId;
            if (previouslyAcknowledged.contains(e.id + ":" + p.flags)) p.acknowledged = true;
            out.add(p);
        }
        payslips.saveAll(out);
        overtime.saveAll(ot);
        claims.saveAll(cl);
        applyTotals(run, out);
        run.status = "CALCULATED";
        runs.save(run);
        audit.log(companyId, "CALCULATE", "Payroll run " + run.period, out.size() + " employees, " + run.openFlags + " flags");
        return run;
    }

    Payslip compute(Company company, Employee e, YearMonth period, List<SalaryItem> its, BigDecimal unpaidDays, List<PayItem> extra) {
        String year = String.valueOf(period.getYear());
        List<Payslip> history = payslips.findByEmployeeIdAndPeriodStartingWith(e.id, year).stream()
                .filter(p -> p.period.compareTo(period.toString()) < 0).toList();
        BigDecimal ytdY = sum(history, p -> p.pcbNormal);
        BigDecimal ytdK = sum(history, p -> p.epfEe);
        BigDecimal ytdX = sum(history, p -> p.pcb);
        BigDecimal ytdZ = sum(history, p -> p.zakat);
        BigDecimal prevGross = payslips.findByEmployeeIdOrderByPeriodDesc(e.id).stream()
                .filter(p -> p.period.equals(period.minusMonths(1).toString())).map(p -> p.gross).findFirst().orElse(null);

        List<PayItem> earnings = new ArrayList<>(its.stream().filter(i -> i.amount.signum() > 0)
                .map(i -> new PayItem(i.code, i.label, i.amount, i.epf, i.socso, i.pcb, i.additional)).toList());
        earnings.addAll(extra);
        List<PayItem> deds = its.stream().filter(i -> i.amount.signum() < 0)
                .map(i -> new PayItem(i.code, i.label, i.amount, false, false, false, false)).toList();
        int age = Period.between(e.birthDate, period.atEndOfMonth()).getYears();
        Marital marital = switch (e.marital == null ? "SINGLE" : e.marital) {
            case "MARRIED_SPOUSE_NOT_WORKING" -> Marital.MARRIED_SPOUSE_NOT_WORKING;
            case "MARRIED_SPOUSE_WORKING" -> Marital.MARRIED_SPOUSE_WORKING;
            default -> Marital.SINGLE;
        };
        PayResult r = PayrollEngine.calculate(new PayInput(period, e.basicSalary, earnings, deds, e.citizen, age, marital, e.children,
                Time.workingDays(period), unpaidDays, BigDecimal.ZERO, BigDecimal.ZERO, company.hrdRegistered,
                ytdY, ytdK, ytdX, ytdZ, BigDecimal.ZERO, prevGross, e.skbbkOptOut, daysBeforeJoining(e, period)));

        Payslip p = new Payslip();
        p.companyId = e.companyId;
        p.employeeId = e.id;
        p.period = period.toString();
        p.basicPaid = r.basicPaid();
        p.gross = r.gross();
        p.epfEe = r.epfEmployee();
        p.epfEr = r.epfEmployer();
        p.socsoEe = r.socsoEmployee();
        p.socsoEr = r.socsoEmployer();
        p.eisEe = r.eisEmployee();
        p.eisEr = r.eisEmployer();
        p.skbbkEe = r.skbbkEmployee();
        p.pcb = r.pcb();
        p.zakat = r.zakat();
        p.otherDeductions = r.otherDeductions();
        p.totalDeductions = r.totalDeductions();
        p.net = r.net();
        p.hrdLevy = r.hrdLevy();
        p.employerCost = r.employerCost();
        p.pcbNormal = r.pcbNormalRemuneration();
        p.ruleVersion = r.ruleVersion();
        p.flags = String.join(",", r.flags());
        p.acknowledged = r.flags().isEmpty();
        p.itemsJson = write(earnings.isEmpty() && deds.isEmpty() ? List.of() : concat(earnings, deds));
        p.traceJson = write(r.trace());
        return p;
    }

    @Transactional
    public PayrollRun acknowledge(Long companyId, Long runId, Long payslipId, String note) {
        PayrollRun run = runs.findByIdAndCompanyId(runId, companyId).orElseThrow(() -> ApiException.notFound("Payroll run"));
        if ("LOCKED".equals(run.status)) throw ApiException.bad("This run is already locked.");
        Payslip p = payslips.findByIdAndCompanyId(payslipId, companyId).orElseThrow(() -> ApiException.notFound("Payslip"));
        if (!p.runId.equals(runId)) throw ApiException.bad("That payslip belongs to another run.");
        p.acknowledged = true;
        p.acknowledgeNote = note;
        payslips.save(p);
        applyTotals(run, payslips.findByRunIdOrderByIdAsc(runId));
        runs.save(run);
        audit.log(companyId, "RESOLVE", "Payroll run " + run.period, "Flag " + p.flags + " acknowledged" + (note == null ? "" : ": " + note));
        return run;
    }

    @Transactional
    public PayrollRun lock(Long companyId, Long runId, String confirmation) {
        PayrollRun run = runs.findByIdAndCompanyId(runId, companyId).orElseThrow(() -> ApiException.notFound("Payroll run"));
        if (!"CALCULATED".equals(run.status)) throw ApiException.bad("Calculate the run before locking it.");
        String expected = "LOCK " + YearMonth.parse(run.period).getMonth().toString().substring(0, 3) + " " + run.period.substring(0, 4);
        if (confirmation != null && !expected.equalsIgnoreCase(confirmation.trim())) {
            throw ApiException.bad("Type " + expected + " to confirm.");
        }
        List<Payslip> list = payslips.findByRunIdOrderByIdAsc(runId);
        long open = list.stream().filter(p -> !p.acknowledged).count();
        if (open > 0) throw ApiException.bad(open + " flag(s) still need review before this run can be locked.");
        for (Payslip p : list) {
            p.verificationCode = "ZT-" + randomCode(4) + "-" + randomCode(4);
        }
        payslips.saveAll(list);
        run.status = "LOCKED";
        run.lockedAt = Instant.now();
        var u = Current.userOrNull();
        run.lockedBy = u == null ? "System" : u.name();
        runs.save(run);
        audit.log(companyId, "LOCK", "Payroll run " + run.period, "Locked, " + list.size() + " payslips published");
        return run;
    }

    void applyTotals(PayrollRun run, List<Payslip> list) {
        run.employeeCount = list.size();
        run.gross = sum(list, p -> p.gross);
        run.net = sum(list, p -> p.net);
        run.employerCost = sum(list, p -> p.employerCost);
        run.epfTotal = sum(list, p -> p.epfEe.add(p.epfEr));
        run.perkesoTotal = sum(list, p -> p.socsoEe.add(p.socsoEr).add(p.eisEe).add(p.eisEr).add(p.skbbkEe));
        run.pcbTotal = sum(list, p -> p.pcb);
        run.hrdTotal = sum(list, p -> p.hrdLevy);
        run.openFlags = (int) list.stream().filter(p -> !p.acknowledged).count();
    }

    static void zeroTotals(PayrollRun r) {
        r.gross = r.net = r.employerCost = r.epfTotal = r.perkesoTotal = r.pcbTotal = r.hrdTotal = BigDecimal.ZERO;
    }

    /** Working days in the month before the employee's first day, for pro-rating a new joiner's first month. */
    static BigDecimal daysBeforeJoining(Employee e, YearMonth period) {
        if (e.joinDate == null || !YearMonth.from(e.joinDate).equals(period) || e.joinDate.getDayOfMonth() == 1) return BigDecimal.ZERO;
        return workdaysInside(period.atDay(1), e.joinDate.minusDays(1), period.atDay(1), period.atEndOfMonth());
    }

    static BigDecimal workdaysInside(LocalDate s, LocalDate e, LocalDate first, LocalDate last) {
        LocalDate a = s.isBefore(first) ? first : s;
        LocalDate b = e.isAfter(last) ? last : e;
        int n = 0;
        for (LocalDate d = a; !d.isAfter(b); d = d.plusDays(1)) if (Time.isWorkday(d)) n++;
        return BigDecimal.valueOf(n);
    }

    static <T> BigDecimal sum(List<T> list, java.util.function.Function<T, BigDecimal> f) {
        return list.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static List<PayItem> concat(List<PayItem> a, List<PayItem> b) {
        List<PayItem> l = new ArrayList<>(a);
        l.addAll(b);
        return l;
    }

    String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException ex) {
            return "[]";
        }
    }

    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final java.security.SecureRandom RNG = new java.security.SecureRandom();

    static String randomCode(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(ALPHABET.charAt(RNG.nextInt(ALPHABET.length())));
        return sb.toString();
    }
}
