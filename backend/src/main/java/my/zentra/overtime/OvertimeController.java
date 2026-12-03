package my.zentra.overtime;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/** Overtime replaces the paper OT form: the employee logs it, the manager approves, payroll pays it at Employment Act rates. */
@RestController
@RequestMapping("/api/v1/overtime")
@Validated
public class OvertimeController {
    private final OvertimeRepository repo;
    private final EmployeeRepository employees;
    private final AuditService audit;

    public OvertimeController(OvertimeRepository repo, EmployeeRepository employees, AuditService audit) {
        this.repo = repo;
        this.employees = employees;
        this.audit = audit;
    }

    public record OvertimeDto(Long id, Long employeeId, String employeeName, Long departmentId, LocalDate workDate, BigDecimal hours,
                              String dayType, String dayLabel, BigDecimal multiplier, BigDecimal hourlyRate, BigDecimal amount, boolean actCovered,
                              String reason, String status, String approverName, String comment, Instant decidedAt, String paidPeriod, Instant createdAt) {
    }

    public record Quote(LocalDate workDate, BigDecimal hours, String dayType, String dayLabel, BigDecimal multiplier, BigDecimal hourlyRate,
                        BigDecimal amount, boolean actCovered, BigDecimal monthHours, BigDecimal monthCap) {
    }

    /** HR sees everyone, managers their department, employees their own. ?mine=true limits anyone to their own. */
    @GetMapping
    public List<OvertimeDto> list(@RequestParam(required = false) String status, @RequestParam(required = false) Boolean mine) {
        AuthUser u = Current.user();
        Map<Long, Employee> emp = employeeMap(u.companyId());
        List<OvertimeRequest> all;
        if (Boolean.TRUE.equals(mine) || (!u.isHr() && !u.isManager())) {
            all = u.employeeId() == null ? List.of() : repo.findByEmployeeIdOrderByWorkDateDescIdDesc(u.employeeId());
        } else {
            Long myDept = deptOf(emp, u.employeeId());
            all = repo.findByCompanyIdOrderByWorkDateDescIdDesc(u.companyId()).stream()
                    .filter(o -> u.isHr() || (emp.get(o.employeeId) != null && Objects.equals(emp.get(o.employeeId).departmentId, myDept)))
                    .toList();
        }
        return all.stream().filter(o -> status == null || status.isBlank() || status.equalsIgnoreCase(o.status)).map(o -> dto(o, emp)).toList();
    }

    /** What a request would pay, before it is sent. */
    @GetMapping("/quote")
    public Quote quote(@RequestParam LocalDate date, @RequestParam BigDecimal hours) {
        AuthUser u = Current.user();
        if (u.employeeId() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        Employee e = employees.findByIdAndCompanyId(u.employeeId(), u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        validateHours(hours);
        OvertimeRules.Price p = OvertimeRules.price(e.basicSalary, date, hours);
        return new Quote(date, hours, p.dayType(), p.dayLabel(), p.multiplier(), p.hourlyRate(), p.amount(), p.actCovered(),
                hoursInMonth(e.id, YearMonth.from(date)), OvertimeRules.MONTHLY_CAP);
    }

    public record LogRequest(@NotNull LocalDate workDate, @NotNull BigDecimal hours, @Size(max = 400) String reason) {
    }

    @PostMapping
    @Transactional
    public OvertimeDto log(@RequestBody @Validated LogRequest body) {
        AuthUser u = Current.user();
        if (u.employeeId() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        Employee e = employees.findByIdAndCompanyId(u.employeeId(), u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        validateHours(body.hours());
        LocalDate today = Time.today();
        if (body.workDate().isAfter(today)) throw ApiException.bad("Log overtime after you have worked it.");
        if (body.workDate().isBefore(today.minusDays(45))) throw ApiException.bad("Overtime older than 45 days must be keyed in by HR.");
        if (body.workDate().isBefore(e.joinDate)) throw ApiException.bad("That date is before you joined.");
        if (body.reason() == null || body.reason().isBlank()) throw ApiException.bad("Say what the overtime was for, so your manager can approve it.");
        boolean sameDay = repo.findByEmployeeIdOrderByWorkDateDescIdDesc(e.id).stream()
                .anyMatch(o -> o.workDate.equals(body.workDate()) && !"REJECTED".equals(o.status) && !"CANCELLED".equals(o.status));
        if (sameDay) throw ApiException.bad("You already logged overtime for " + body.workDate() + ". Cancel it first to change the hours.");
        BigDecimal month = hoursInMonth(e.id, YearMonth.from(body.workDate())).add(body.hours());
        if (month.compareTo(OvertimeRules.MONTHLY_CAP) > 0) {
            throw ApiException.bad("This would take you to " + month.stripTrailingZeros().toPlainString()
                    + " overtime hours this month. The legal limit is 104.");
        }
        OvertimeRules.Price p = OvertimeRules.price(e.basicSalary, body.workDate(), body.hours());
        OvertimeRequest o = new OvertimeRequest();
        o.companyId = u.companyId();
        o.employeeId = e.id;
        o.workDate = body.workDate();
        o.hours = body.hours();
        o.dayType = p.dayType();
        o.multiplier = p.multiplier();
        o.hourlyRate = p.hourlyRate();
        o.amount = p.amount();
        o.reason = body.reason().trim();
        o.status = "PENDING";
        repo.save(o);
        audit.log(u.companyId(), "CREATE", "Overtime " + e.fullName, o.workDate + ", " + o.hours.stripTrailingZeros().toPlainString() + " h at " + o.multiplier + "x");
        return dto(o, employeeMap(u.companyId()));
    }

    public record Decision(@NotNull String decision, @Size(max = 400) String comment) {
    }

    @PostMapping("/{id}/decision")
    @Transactional
    public OvertimeDto decide(@PathVariable Long id, @RequestBody @Validated Decision body) {
        AuthUser u = Current.user();
        if (!u.isHr() && !u.isManager()) throw ApiException.forbidden();
        OvertimeRequest o = repo.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Overtime request"));
        Map<Long, Employee> emp = employeeMap(u.companyId());
        if (Objects.equals(o.employeeId, u.employeeId())) throw ApiException.bad("You cannot approve your own overtime.");
        if (u.isManager() && !Objects.equals(deptOf(emp, o.employeeId), deptOf(emp, u.employeeId()))) throw ApiException.forbidden();
        if (!"PENDING".equals(o.status)) throw ApiException.bad("This request was already " + o.status.toLowerCase() + ".");
        String d = body.decision().toUpperCase(Locale.ROOT);
        if (!d.equals("APPROVED") && !d.equals("REJECTED")) throw ApiException.bad("Decision must be APPROVED or REJECTED.");
        if (d.equals("REJECTED") && (body.comment() == null || body.comment().isBlank())) throw ApiException.bad("Add a short reason when rejecting.");
        o.status = d;
        o.comment = body.comment();
        o.approverName = u.name();
        o.decidedAt = Instant.now();
        repo.save(o);
        audit.log(u.companyId(), d.equals("APPROVED") ? "APPROVE" : "REJECT", "Overtime " + emp.get(o.employeeId).fullName,
                o.workDate + ", RM" + o.amount + (o.comment == null ? "" : ": " + o.comment));
        return dto(o, emp);
    }

    @PostMapping("/{id}/cancel")
    @Transactional
    public OvertimeDto cancel(@PathVariable Long id) {
        AuthUser u = Current.user();
        OvertimeRequest o = repo.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Overtime request"));
        if (!Objects.equals(o.employeeId, u.employeeId()) && !u.isHr()) throw ApiException.forbidden();
        if (!"PENDING".equals(o.status)) throw ApiException.bad("Only pending overtime can be cancelled.");
        o.status = "CANCELLED";
        repo.save(o);
        audit.log(u.companyId(), "CANCEL", "Overtime #" + o.id, o.workDate.toString());
        return dto(o, employeeMap(u.companyId()));
    }

    BigDecimal hoursInMonth(Long employeeId, YearMonth m) {
        return repo.findByEmployeeIdOrderByWorkDateDescIdDesc(employeeId).stream()
                .filter(o -> YearMonth.from(o.workDate).equals(m) && ("PENDING".equals(o.status) || "APPROVED".equals(o.status)))
                .map(o -> o.hours).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static void validateHours(BigDecimal h) {
        if (h == null || h.signum() <= 0) throw ApiException.bad("Enter the overtime hours.");
        if (h.compareTo(BigDecimal.valueOf(12)) > 0) throw ApiException.bad("Overtime is logged per day, up to 12 hours.");
        if (h.multiply(BigDecimal.valueOf(2)).stripTrailingZeros().scale() > 0) throw ApiException.bad("Log overtime in half hours, for example 2.5.");
    }

    Map<Long, Employee> employeeMap(Long cid) {
        return employees.findByCompanyIdOrderByFullNameAsc(cid).stream().collect(Collectors.toMap(e -> e.id, e -> e));
    }

    static Long deptOf(Map<Long, Employee> emp, Long employeeId) {
        Employee e = employeeId == null ? null : emp.get(employeeId);
        return e == null ? null : e.departmentId;
    }

    static OvertimeDto dto(OvertimeRequest o, Map<Long, Employee> emp) {
        Employee e = emp.get(o.employeeId);
        OvertimeRules.Price p = OvertimeRules.price(e == null ? o.hourlyRate : e.basicSalary, o.workDate, o.hours);
        return new OvertimeDto(o.id, o.employeeId, e == null ? "" : e.fullName, e == null ? null : e.departmentId, o.workDate, o.hours,
                o.dayType, p.dayLabel(), o.multiplier, o.hourlyRate, o.amount, p.actCovered(), o.reason, o.status, o.approverName, o.comment,
                o.decidedAt, o.paidPeriod, o.createdAt);
    }
}
