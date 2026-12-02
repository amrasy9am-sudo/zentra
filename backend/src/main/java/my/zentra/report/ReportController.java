package my.zentra.report;

import my.zentra.attendance.AttendanceController;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.company.Department;
import my.zentra.company.DepartmentRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.helpdesk.Ticket;
import my.zentra.helpdesk.TicketRepository;
import my.zentra.leave.LeaveController;
import my.zentra.leave.LeaveRequest;
import my.zentra.leave.LeaveRequestRepository;
import my.zentra.leave.LeaveTypeRepository;
import my.zentra.payroll.PayrollRun;
import my.zentra.payroll.PayrollRunRepository;
import my.zentra.payroll.Payslip;
import my.zentra.payroll.PayslipRepository;
import my.zentra.statutory.StatutoryRules;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1")
public class ReportController {
    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final PayrollRunRepository runs;
    private final PayslipRepository payslips;
    private final LeaveRequestRepository leaves;
    private final LeaveTypeRepository leaveTypes;
    private final TicketRepository tickets;
    private final AttendanceController attendance;
    private final LeaveController leaveController;

    public ReportController(EmployeeRepository employees, DepartmentRepository departments, PayrollRunRepository runs, PayslipRepository payslips,
                            LeaveRequestRepository leaves, LeaveTypeRepository leaveTypes, TicketRepository tickets,
                            AttendanceController attendance, LeaveController leaveController) {
        this.employees = employees;
        this.departments = departments;
        this.runs = runs;
        this.payslips = payslips;
        this.leaves = leaves;
        this.leaveTypes = leaveTypes;
        this.tickets = tickets;
        this.attendance = attendance;
        this.leaveController = leaveController;
    }

    public record Alert(String level, String title, String detail, String href) {
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public Map<String, Object> dashboard() {
        Long cid = Current.user().companyId();
        YearMonth now = Time.thisMonth();
        List<Employee> staff = employees.findByCompanyIdAndStatusNot(cid, "RESIGNED");
        List<PayrollRun> all = runs.findByCompanyIdOrderByPeriodDesc(cid);
        PayrollRun current = all.stream().filter(r -> r.period.equals(now.toString())).findFirst().orElse(null);
        PayrollRun lastLocked = all.stream().filter(r -> "LOCKED".equals(r.status)).findFirst().orElse(null);

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("headcount", staff.size());
        kpi.put("newThisMonth", staff.stream().filter(e -> YearMonth.from(e.joinDate).equals(now)).count());
        kpi.put("payrollPeriod", current == null ? now.toString() : current.period);
        kpi.put("payrollStatus", current == null ? "NOT_STARTED" : current.status);
        kpi.put("employerCost", current != null ? current.employerCost : lastLocked == null ? BigDecimal.ZERO : lastLocked.employerCost);
        kpi.put("previousEmployerCost", lastLocked == null ? null : lastLocked.employerCost);
        kpi.put("openFlags", current == null ? 0 : current.openFlags);
        kpi.put("pendingLeave", leaves.findByCompanyIdOrderByCreatedAtDesc(cid).stream().filter(l -> "PENDING".equals(l.status)).count());
        List<Ticket> ts = tickets.findByCompanyIdOrderByCreatedAtDesc(cid);
        long openTickets = ts.stream().filter(t -> !"RESOLVED".equals(t.status) && !"CLOSED".equals(t.status)).count();
        long breaching = ts.stream().filter(t -> !"RESOLVED".equals(t.status) && !"CLOSED".equals(t.status) && t.slaDueAt.isBefore(Instant.now())).count();
        kpi.put("openTickets", openTickets);
        kpi.put("breachingTickets", breaching);

        List<Map<String, Object>> trend = new ArrayList<>();
        List<PayrollRun> asc = new ArrayList<>(all);
        Collections.reverse(asc);
        for (PayrollRun r : asc.subList(Math.max(0, asc.size() - 6), asc.size())) {
            trend.add(Map.of("period", r.period, "gross", r.gross, "employerCost", r.employerCost, "net", r.net, "status", r.status));
        }

        PayrollRun basis = current != null && !"DRAFT".equals(current.status) ? current : lastLocked;
        List<Map<String, Object>> byDept = new ArrayList<>();
        if (basis != null) {
            Map<Long, Employee> emp = staff.stream().collect(Collectors.toMap(e -> e.id, e -> e));
            Map<Long, BigDecimal> cost = new HashMap<>();
            for (Payslip p : payslips.findByRunIdOrderByIdAsc(basis.id)) {
                Employee e = emp.get(p.employeeId);
                if (e != null) cost.merge(e.departmentId, p.employerCost, BigDecimal::add);
            }
            for (Department d : departments.findByCompanyIdOrderByNameAsc(cid)) {
                byDept.add(Map.of("department", d.name, "employerCost", cost.getOrDefault(d.id, BigDecimal.ZERO),
                        "headcount", staff.stream().filter(e -> d.id.equals(e.departmentId)).count()));
            }
            byDept.sort((a, b) -> ((BigDecimal) b.get("employerCost")).compareTo((BigDecimal) a.get("employerCost")));
        }

        var today = attendance.day(Time.today());
        List<Map<String, Object>> out = today.rows().stream().filter(r -> "ON_LEAVE".equals(r.status()))
                .map(r -> Map.<String, Object>of("employeeId", r.employeeId(), "name", r.name(), "position", r.position())).toList();

        java.time.format.DateTimeFormatter mf = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.ENGLISH);
        java.text.DecimalFormat rmf = new java.text.DecimalFormat("#,##0");
        List<Alert> alerts = new ArrayList<>();
        if (current == null) alerts.add(new Alert("info", "Payroll for " + now.format(mf) + " has not started", "Create the run to calculate this month.", "/payroll"));
        else if (current.openFlags > 0) alerts.add(new Alert("attention", current.openFlags + " payroll flag(s) need review", "Review them before locking " + YearMonth.parse(current.period).format(mf) + ".", "/payroll/" + current.id));
        if (breaching > 0) alerts.add(new Alert("attention", breaching + " ticket(s) past SLA", "Reply or reassign to bring them back on track.", "/helpdesk"));
        var rule = StatutoryRules.forMonth(now);
        var nextRule = StatutoryRules.all().stream().filter(r -> r.effectiveFrom().isAfter(now)).findFirst().orElse(null);
        if (nextRule != null) {
            alerts.add(new Alert("info", "New statutory rates from " + nextRule.effectiveFrom().format(mf),
                    "Rule set " + nextRule.version() + ": minimum wage RM" + rmf.format(nextRule.minimumWage()) + ", SKBBK " + nextRule.skbbkRate().movePointRight(2).stripTrailingZeros().toPlainString() + "%. Payroll switches over automatically.", "/settings"));
            long below = staff.stream().filter(e -> e.citizen && e.basicSalary.compareTo(nextRule.minimumWage()) < 0).count();
            if (below > 0 && nextRule.minimumWage().compareTo(rule.minimumWage()) > 0) {
                alerts.add(new Alert("attention", below + " employee(s) below the upcoming minimum wage",
                        "Their basic pay is under RM" + rmf.format(nextRule.minimumWage()) + ", the minimum from " + nextRule.effectiveFrom().format(mf) + ".", "/employees"));
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("kpi", kpi);
        res.put("trend", trend);
        res.put("costByDepartment", byDept);
        res.put("outToday", out);
        res.put("attendanceToday", Map.of("present", today.present(), "late", today.late(), "onLeave", today.onLeave(), "absent", today.absent(), "headcount", today.headcount()));
        res.put("alerts", alerts);
        res.put("ruleVersion", rule.version());
        return res;
    }

    /** Headcount, turnover-free snapshot, leave usage and payroll cost per month for the reports page. */
    @GetMapping("/reports/overview")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public Map<String, Object> overview(@RequestParam(required = false) Integer year) {
        Long cid = Current.user().companyId();
        int y = year == null ? Time.today().getYear() : year;
        List<Employee> staff = employees.findByCompanyIdAndStatusNot(cid, "RESIGNED");
        Map<Long, String> deptName = departments.findByCompanyIdOrderByNameAsc(cid).stream().collect(Collectors.toMap(d -> d.id, d -> d.name));

        List<Map<String, Object>> payroll = runs.findByCompanyIdOrderByPeriodDesc(cid).stream()
                .filter(r -> r.period.startsWith(String.valueOf(y))).sorted(Comparator.comparing(r -> r.period))
                .map(r -> Map.<String, Object>of("period", r.period, "status", r.status, "headcount", r.employeeCount, "gross", r.gross,
                        "net", r.net, "epf", r.epfTotal, "perkeso", r.perkesoTotal, "pcb", r.pcbTotal, "hrd", r.hrdTotal, "employerCost", r.employerCost))
                .toList();

        Map<String, Long> byDept = staff.stream().collect(Collectors.groupingBy(e -> deptName.getOrDefault(e.departmentId, "Unassigned"), TreeMap::new, Collectors.counting()));
        long citizens = staff.stream().filter(e -> e.citizen).count();
        Map<String, Long> tenure = new LinkedHashMap<>();
        tenure.put("Under 1 year", 0L);
        tenure.put("1 to 3 years", 0L);
        tenure.put("3 to 5 years", 0L);
        tenure.put("Over 5 years", 0L);
        for (Employee e : staff) {
            int yrs = java.time.Period.between(e.joinDate, Time.today()).getYears();
            String k = yrs < 1 ? "Under 1 year" : yrs < 3 ? "1 to 3 years" : yrs < 5 ? "3 to 5 years" : "Over 5 years";
            tenure.merge(k, 1L, Long::sum);
        }

        var typeName = leaveTypes.findByCompanyIdOrderByIdAsc(cid).stream().collect(Collectors.toMap(t -> t.id, t -> t.name));
        Map<String, BigDecimal> leaveUse = new TreeMap<>();
        for (LeaveRequest l : leaves.findByCompanyIdOrderByCreatedAtDesc(cid)) {
            if ("APPROVED".equals(l.status) && l.startDate.getYear() == y) leaveUse.merge(typeName.getOrDefault(l.leaveTypeId, "Other"), l.days, BigDecimal::add);
        }

        List<Ticket> ts = tickets.findByCompanyIdOrderByCreatedAtDesc(cid);
        long closed = ts.stream().filter(t -> t.resolvedAt != null).count();
        long met = ts.stream().filter(t -> t.resolvedAt != null && !t.resolvedAt.isAfter(t.slaDueAt)).count();
        Map<String, Long> ticketsByCategory = new TreeMap<>();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("year", y);
        out.put("payroll", payroll);
        out.put("headcountByDepartment", byDept);
        out.put("citizens", citizens);
        out.put("nonCitizens", staff.size() - citizens);
        out.put("tenure", tenure);
        out.put("leaveDaysByType", leaveUse);
        out.put("tickets", Map.of("total", ts.size(), "resolved", closed, "slaMetPercent", closed == 0 ? 100 : Math.round(met * 100.0 / closed)));
        return out;
    }

    /** The employee home: next payslip, leave balances, today's clock state and open tickets. */
    @GetMapping("/me/summary")
    public Map<String, Object> me() {
        AuthUser u = Current.user();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", u.name());
        out.put("role", u.role());
        if (u.employeeId() == null) return out;
        Employee e = employees.findById(u.employeeId()).orElse(null);
        if (e == null) return out;
        out.put("employeeNo", e.employeeNo);
        out.put("position", e.position);
        out.put("department", departments.findById(e.departmentId == null ? -1L : e.departmentId).map(d -> d.name).orElse(""));
        out.put("joinDate", e.joinDate);
        Set<Long> locked = runs.findByCompanyIdOrderByPeriodDesc(u.companyId()).stream().filter(r -> "LOCKED".equals(r.status)).map(r -> r.id).collect(Collectors.toSet());
        payslips.findByEmployeeIdOrderByPeriodDesc(e.id).stream().filter(p -> locked.contains(p.runId)).findFirst()
                .ifPresent(p -> out.put("latestPayslip", Map.of("id", p.id, "period", p.period, "net", p.net, "gross", p.gross)));
        PayrollRun cur = runs.findByCompanyIdAndPeriod(u.companyId(), Time.thisMonth().toString()).orElse(null);
        out.put("nextPayDate", cur != null ? cur.payDate : null);
        out.put("leaveBalances", leaveController.balances(e.id));
        out.put("upcomingLeave", leaves.findByEmployeeIdOrderByStartDateDesc(e.id).stream()
                .filter(l -> !l.endDate.isBefore(Time.today()) && ("APPROVED".equals(l.status) || "PENDING".equals(l.status)))
                .map(l -> Map.of("id", l.id, "start", l.startDate, "end", l.endDate, "status", l.status, "days", l.days)).toList());
        out.put("openTickets", tickets.findByRequesterEmployeeIdOrderByCreatedAtDesc(e.id).stream()
                .filter(t -> !"RESOLVED".equals(t.status) && !"CLOSED".equals(t.status))
                .map(t -> Map.of("id", t.id, "number", t.number, "subject", t.subject, "status", t.status)).toList());
        out.put("attendanceThisMonth", attendance.mine(null).size());
        out.put("today", Time.today());
        return out;
    }
}
