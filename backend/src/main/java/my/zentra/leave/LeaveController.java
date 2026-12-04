package my.zentra.leave;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Holidays;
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

@RestController
@RequestMapping("/api/v1/leave")
@Validated
public class LeaveController {
    private final LeaveRequestRepository requests;
    private final LeaveTypeRepository types;
    private final EmployeeRepository employees;
    private final AuditService audit;

    public LeaveController(LeaveRequestRepository requests, LeaveTypeRepository types, EmployeeRepository employees, AuditService audit) {
        this.requests = requests;
        this.types = types;
        this.employees = employees;
        this.audit = audit;
    }

    public record LeaveDto(Long id, Long employeeId, String employeeName, Long departmentId, Long leaveTypeId, String leaveType, String leaveCode,
                           LocalDate startDate, LocalDate endDate, BigDecimal days, String reason, String status, String approverName,
                           String comment, Instant decidedAt, Instant createdAt) {
    }

    public record Balance(Long leaveTypeId, String code, String name, int entitled, BigDecimal taken, BigDecimal pending, BigDecimal remaining, boolean paid) {
    }

    @GetMapping("/types")
    public List<LeaveType> types() {
        return types.findByCompanyIdOrderByIdAsc(Current.user().companyId());
    }

    /** HR sees all requests, managers see their department, employees see their own. */
    @GetMapping("/requests")
    public List<LeaveDto> list(@RequestParam(required = false) String status, @RequestParam(required = false) Boolean mine) {
        AuthUser u = Current.user();
        Map<Long, Employee> emp = employeeMap(u.companyId());
        if (Boolean.TRUE.equals(mine)) {
            if (u.employeeId() == null) return List.of();
            return requests.findByEmployeeIdOrderByStartDateDesc(u.employeeId()).stream().map(l -> dto(l, emp, typeMap(u.companyId()))).toList();
        }
        Long myDept = u.employeeId() == null ? null : Optional.ofNullable(emp.get(u.employeeId())).map(e -> e.departmentId).orElse(null);
        List<LeaveRequest> all = u.isHr() || u.isManager() ? requests.findByCompanyIdOrderByCreatedAtDesc(u.companyId())
                : u.employeeId() == null ? List.of() : requests.findByEmployeeIdOrderByStartDateDesc(u.employeeId());
        return all.stream()
                .filter(l -> !u.isManager() || Objects.equals(emp.get(l.employeeId) == null ? null : emp.get(l.employeeId).departmentId, myDept))
                .filter(l -> status == null || status.isBlank() || status.equalsIgnoreCase(l.status))
                .map(l -> dto(l, emp, typeMap(u.companyId()))).toList();
    }

    @GetMapping("/balances")
    public List<Balance> balances(@RequestParam(required = false) Long employeeId) {
        AuthUser u = Current.user();
        Long id = employeeId == null ? u.employeeId() : employeeId;
        if (id == null) return List.of();
        Employee e = employees.findByIdAndCompanyId(id, u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        if (!u.isHr() && !u.isManager() && !Objects.equals(id, u.employeeId())) throw ApiException.forbidden();
        return balancesFor(u.companyId(), e, Time.today().getYear());
    }

    public List<Balance> balancesFor(Long companyId, Employee e, int year) {
        List<LeaveRequest> mine = requests.findByEmployeeIdOrderByStartDateDesc(e.id).stream()
                .filter(l -> l.startDate.getYear() == year).toList();
        List<Balance> out = new ArrayList<>();
        for (LeaveType t : types.findByCompanyIdOrderByIdAsc(companyId)) {
            BigDecimal taken = mine.stream().filter(l -> l.leaveTypeId.equals(t.id) && "APPROVED".equals(l.status)).map(l -> l.days).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal pending = mine.stream().filter(l -> l.leaveTypeId.equals(t.id) && "PENDING".equals(l.status)).map(l -> l.days).reduce(BigDecimal.ZERO, BigDecimal::add);
            int entitled = entitlement(t, e);
            out.add(new Balance(t.id, t.code, t.name, entitled, taken, pending, BigDecimal.valueOf(entitled).subtract(taken).subtract(pending), t.paid));
        }
        return out;
    }

    /** Employment Act s60E: annual leave rises with service (8 / 12 / 16 days); sick leave s60F (14 / 18 / 22). */
    static int entitlement(LeaveType t, Employee e) {
        int years = Math.max(0, java.time.Period.between(e.joinDate, Time.today()).getYears());
        return switch (t.code) {
            case "AL" -> years < 2 ? Math.max(t.daysPerYear, 8) : years < 5 ? Math.max(t.daysPerYear, 12) : Math.max(t.daysPerYear, 16);
            case "MC" -> years < 2 ? Math.max(t.daysPerYear, 14) : years < 5 ? Math.max(t.daysPerYear, 18) : Math.max(t.daysPerYear, 22);
            default -> t.daysPerYear;
        };
    }

    public record ApplyRequest(@NotNull Long leaveTypeId, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
                               @Size(max = 400) String reason, Long employeeId, Boolean halfDay) {
    }

    @PostMapping("/requests")
    @Transactional
    public LeaveDto apply(@RequestBody @Validated ApplyRequest body) {
        AuthUser u = Current.user();
        Long empId = body.employeeId() != null && u.isHr() ? body.employeeId() : u.employeeId();
        if (empId == null) throw ApiException.bad("Your account is not linked to an employee record.");
        Employee e = employees.findByIdAndCompanyId(empId, u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        LeaveType t = types.findById(body.leaveTypeId()).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Leave type"));
        if (body.endDate().isBefore(body.startDate())) throw ApiException.bad("The end date is before the start date.");
        if (body.startDate().isBefore(Time.today().minusDays(30))) throw ApiException.bad("Leave more than 30 days in the past must be keyed in by HR.");
        BigDecimal days = BigDecimal.ZERO;
        for (LocalDate d = body.startDate(); !d.isAfter(body.endDate()); d = d.plusDays(1)) if (Holidays.isWorkingDay(d)) days = days.add(BigDecimal.ONE);
        if (Boolean.TRUE.equals(body.halfDay()) && days.compareTo(BigDecimal.ONE) == 0) days = new BigDecimal("0.5");
        if (days.signum() == 0) throw ApiException.bad("Those dates fall on weekends or public holidays. Pick at least one working day.");
        boolean overlaps = requests.findByEmployeeIdOrderByStartDateDesc(e.id).stream()
                .anyMatch(l -> !"REJECTED".equals(l.status) && !"CANCELLED".equals(l.status)
                        && !l.endDate.isBefore(body.startDate()) && !l.startDate.isAfter(body.endDate()));
        if (overlaps) throw ApiException.bad("You already have leave on some of these dates.");
        if (t.paid) {
            Balance b = balancesFor(u.companyId(), e, body.startDate().getYear()).stream().filter(x -> x.leaveTypeId().equals(t.id)).findFirst().orElseThrow();
            if (b.remaining().compareTo(days) < 0) {
                throw ApiException.bad("Only " + b.remaining().stripTrailingZeros().toPlainString() + " day(s) of " + t.name + " left, and this request needs " + days.stripTrailingZeros().toPlainString() + ".");
            }
        }
        LeaveRequest l = new LeaveRequest();
        l.companyId = u.companyId();
        l.employeeId = e.id;
        l.leaveTypeId = t.id;
        l.startDate = body.startDate();
        l.endDate = body.endDate();
        l.days = days;
        l.reason = body.reason();
        l.status = "PENDING";
        requests.save(l);
        audit.log(u.companyId(), "CREATE", "Leave " + e.fullName, t.name + " " + l.startDate + " to " + l.endDate + " (" + days.stripTrailingZeros().toPlainString() + " days)");
        return dto(l, employeeMap(u.companyId()), typeMap(u.companyId()));
    }

    public record Decision(@NotNull String decision, @Size(max = 400) String comment) {
    }

    @PostMapping("/requests/{id}/decision")
    @Transactional
    public LeaveDto decide(@PathVariable Long id, @RequestBody @Validated Decision body) {
        AuthUser u = Current.user();
        if (!u.isHr() && !u.isManager()) throw ApiException.forbidden();
        LeaveRequest l = requests.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Leave request"));
        if (!"PENDING".equals(l.status)) throw ApiException.bad("This request was already " + l.status.toLowerCase() + ".");
        Map<Long, Employee> emp = employeeMap(u.companyId());
        if (Objects.equals(l.employeeId, u.employeeId())) throw ApiException.bad("You cannot approve your own leave.");
        if (u.isManager()) {
            Long myDept = emp.get(u.employeeId()) == null ? null : emp.get(u.employeeId()).departmentId;
            if (!Objects.equals(emp.get(l.employeeId).departmentId, myDept)) throw ApiException.forbidden();
        }
        String d = body.decision().toUpperCase();
        if (!d.equals("APPROVED") && !d.equals("REJECTED")) throw ApiException.bad("Decision must be APPROVED or REJECTED.");
        if (d.equals("REJECTED") && (body.comment() == null || body.comment().isBlank())) throw ApiException.bad("Add a short reason when rejecting.");
        l.status = d;
        l.comment = body.comment();
        l.approverName = u.name();
        l.decidedAt = Instant.now();
        requests.save(l);
        audit.log(u.companyId(), d.equals("APPROVED") ? "APPROVE" : "REJECT", "Leave " + emp.get(l.employeeId).fullName,
                l.startDate + " to " + l.endDate + (l.comment == null ? "" : ": " + l.comment));
        return dto(l, emp, typeMap(u.companyId()));
    }

    @PostMapping("/requests/{id}/cancel")
    @Transactional
    public LeaveDto cancel(@PathVariable Long id) {
        AuthUser u = Current.user();
        LeaveRequest l = requests.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Leave request"));
        if (!Objects.equals(l.employeeId, u.employeeId()) && !u.isHr()) throw ApiException.forbidden();
        if (!"PENDING".equals(l.status) && !("APPROVED".equals(l.status) && l.startDate.isAfter(Time.today()))) {
            throw ApiException.bad("Only pending or future approved leave can be cancelled.");
        }
        l.status = "CANCELLED";
        requests.save(l);
        audit.log(u.companyId(), "CANCEL", "Leave request #" + l.id, l.startDate + " to " + l.endDate);
        return dto(l, employeeMap(u.companyId()), typeMap(u.companyId()));
    }

    /** Approved and pending leave overlapping a month, for the team calendar. */
    @GetMapping("/calendar")
    public List<LeaveDto> calendar(@RequestParam(required = false) String month) {
        AuthUser u = Current.user();
        YearMonth m = month == null || month.isBlank() ? Time.thisMonth() : YearMonth.parse(month);
        Map<Long, Employee> emp = employeeMap(u.companyId());
        Long myDept = u.employeeId() == null || emp.get(u.employeeId()) == null ? null : emp.get(u.employeeId()).departmentId;
        return requests.findByCompanyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(u.companyId(), m.atEndOfMonth(), m.atDay(1)).stream()
                .filter(l -> "APPROVED".equals(l.status) || "PENDING".equals(l.status))
                .filter(l -> u.isHr() || (emp.get(l.employeeId) != null && Objects.equals(emp.get(l.employeeId).departmentId, myDept)))
                .map(l -> dto(l, emp, typeMap(u.companyId())))
                .sorted(Comparator.comparing(LeaveDto::startDate)).toList();
    }

    Map<Long, Employee> employeeMap(Long cid) {
        return employees.findByCompanyIdOrderByFullNameAsc(cid).stream().collect(Collectors.toMap(e -> e.id, e -> e));
    }

    Map<Long, LeaveType> typeMap(Long cid) {
        return types.findByCompanyIdOrderByIdAsc(cid).stream().collect(Collectors.toMap(t -> t.id, t -> t));
    }

    static LeaveDto dto(LeaveRequest l, Map<Long, Employee> emp, Map<Long, LeaveType> types) {
        Employee e = emp.get(l.employeeId);
        LeaveType t = types.get(l.leaveTypeId);
        return new LeaveDto(l.id, l.employeeId, e == null ? "" : e.fullName, e == null ? null : e.departmentId, l.leaveTypeId,
                t == null ? "" : t.name, t == null ? "" : t.code, l.startDate, l.endDate, l.days, l.reason, l.status, l.approverName,
                l.comment, l.decidedAt, l.createdAt);
    }
}
