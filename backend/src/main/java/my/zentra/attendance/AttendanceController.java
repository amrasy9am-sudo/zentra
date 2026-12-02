package my.zentra.attendance;

import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.leave.LeaveRequestRepository;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/attendance")
public class AttendanceController {
    static final LocalTime LATE_AFTER = LocalTime.of(9, 15);

    private final AttendanceLogRepository logs;
    private final EmployeeRepository employees;
    private final LeaveRequestRepository leaves;
    private final AuditService audit;

    public AttendanceController(AttendanceLogRepository logs, EmployeeRepository employees, LeaveRequestRepository leaves, AuditService audit) {
        this.logs = logs;
        this.employees = employees;
        this.leaves = leaves;
        this.audit = audit;
    }

    public record Row(Long employeeId, String name, Long departmentId, String position, Instant clockIn, Instant clockOut,
                      String status, Double hours, String location) {
    }

    public record Day(LocalDate date, int present, int late, int onLeave, int absent, int headcount, boolean noRecords, List<Row> rows) {
    }

    /** One row per active employee for a day: present, late, on leave, absent or not yet in. */
    @GetMapping("/day")
    public Day day(@RequestParam(required = false) LocalDate date) {
        AuthUser u = Current.user();
        if (!u.isHr() && !u.isManager()) throw ApiException.forbidden();
        LocalDate d = date == null ? Time.today() : date;
        List<Employee> staff = employees.findByCompanyIdAndStatusNot(u.companyId(), "RESIGNED").stream()
                .filter(e -> !e.joinDate.isAfter(d)).sorted(Comparator.comparing(e -> e.fullName)).toList();
        if (u.isManager()) {
            Long dept = staff.stream().filter(e -> e.id.equals(u.employeeId())).map(e -> e.departmentId).findFirst().orElse(null);
            staff = staff.stream().filter(e -> Objects.equals(e.departmentId, dept)).toList();
        }
        Map<Long, AttendanceLog> byEmp = logs.findByCompanyIdAndWorkDate(u.companyId(), d).stream().collect(Collectors.toMap(l -> l.employeeId, l -> l, (a, b) -> a));
        Set<Long> onLeave = leaves.findByCompanyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(u.companyId(), d, d).stream()
                .filter(l -> "APPROVED".equals(l.status)).map(l -> l.employeeId).collect(Collectors.toSet());
        boolean past = d.isBefore(Time.today()) || (d.equals(Time.today()) && LocalTime.now(Time.MYT).isAfter(LocalTime.of(12, 0)));
        // A past workday with no clock-ins from anyone means attendance was not being recorded
        // (before go-live, a system outage or a public holiday), not that the whole company stayed home.
        boolean noRecords = past && Time.isWorkday(d) && byEmp.isEmpty();
        List<Row> rows = new ArrayList<>();
        int present = 0, late = 0, leave = 0, absent = 0;
        for (Employee e : staff) {
            AttendanceLog l = byEmp.get(e.id);
            String status;
            if (onLeave.contains(e.id)) {
                status = "ON_LEAVE";
                leave++;
            } else if (l != null && l.clockIn != null) {
                boolean isLate = l.clockIn.atZone(Time.MYT).toLocalTime().isAfter(LATE_AFTER);
                status = isLate ? "LATE" : "PRESENT";
                present++;
                if (isLate) late++;
            } else if (!Time.isWorkday(d)) {
                status = "REST_DAY";
            } else if (noRecords) {
                status = "NO_RECORD";
            } else {
                status = past ? "ABSENT" : "NOT_IN";
                if (past) absent++;
            }
            Double hours = l != null && l.clockIn != null && l.clockOut != null ? Math.round(Duration.between(l.clockIn, l.clockOut).toMinutes() / 6.0) / 10.0 : null;
            rows.add(new Row(e.id, e.fullName, e.departmentId, e.position, l == null ? null : l.clockIn, l == null ? null : l.clockOut, status, hours, l == null ? null : l.location));
        }
        return new Day(d, present, late, leave, absent, staff.size(), noRecords, rows);
    }

    public record ClockBody(String location) {
    }

    @PostMapping("/clock")
    public Map<String, Object> clock(@RequestBody(required = false) ClockBody body) {
        AuthUser u = Current.user();
        if (u.employeeId() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        LocalDate today = Time.today();
        AttendanceLog l = logs.findFirstByEmployeeIdAndWorkDate(u.employeeId(), today).orElse(null);
        String action;
        if (l == null) {
            l = new AttendanceLog();
            l.companyId = u.companyId();
            l.employeeId = u.employeeId();
            l.workDate = today;
            l.clockIn = Instant.now();
            l.source = "WEB";
            l.location = body == null || body.location() == null ? "Web" : body.location();
            action = "IN";
        } else if (l.clockOut == null) {
            l.clockOut = Instant.now();
            action = "OUT";
        } else {
            throw ApiException.bad("You have already clocked in and out today.");
        }
        logs.save(l);
        audit.log(u.companyId(), "CLOCK_" + action, "Attendance " + u.name(), today.toString());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("action", action);
        out.put("clockIn", l.clockIn);
        out.put("clockOut", l.clockOut);
        return out;
    }

    @GetMapping("/me")
    public List<AttendanceLog> mine(@RequestParam(required = false) String month) {
        AuthUser u = Current.user();
        if (u.employeeId() == null) return List.of();
        YearMonth m = month == null || month.isBlank() ? Time.thisMonth() : YearMonth.parse(month);
        return logs.findByEmployeeIdAndWorkDateBetweenOrderByWorkDateDesc(u.employeeId(), m.atDay(1), m.atEndOfMonth());
    }
}
