package my.zentra.calendar;

import my.zentra.company.Department;
import my.zentra.company.DepartmentRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.leave.LeaveRequest;
import my.zentra.leave.LeaveRequestRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Team cover: how many people in a department are at work on a day, against the department's minimum. Approved leave
 * (any type, sick leave included) takes someone off the floor; pending leave is counted separately, because it is the
 * decision still to be made.
 */
@Service
public class CoverService {
    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final LeaveRequestRepository leaves;

    public CoverService(EmployeeRepository employees, DepartmentRepository departments, LeaveRequestRepository leaves) {
        this.employees = employees;
        this.departments = departments;
        this.leaves = leaves;
    }

    /** Everything needed to answer cover questions for a date range, loaded once. */
    public record Snapshot(List<Employee> staff, Map<Long, Department> departments, List<LeaveRequest> leave) {
        public Optional<Employee> employee(Long id) {
            return staff.stream().filter(e -> e.id.equals(id)).findFirst();
        }
    }

    /**
     * One department on one day.
     *
     * @param status OK when the team stays above its minimum even if every pending request is approved; AT_RISK when it
     *               is fine now but pending requests would take it below; SHORT when approved leave already does
     */
    public record DayCover(LocalDate date, Long departmentId, String department, int headcount, int onDuty, int minOnDuty,
                           int minCoverPct, String status, List<String> away, List<String> pending) {
    }

    /** The result of asking "what if these people were away too". */
    public record Check(String status, LocalDate date, Long departmentId, String department, int headcount, int onDuty,
                        int minOnDuty, int minCoverPct, List<String> alsoAway, int otherPending) {
    }

    public Snapshot load(Long companyId, LocalDate from, LocalDate to) {
        List<Employee> staff = employees.findByCompanyIdAndStatusNot(companyId, "RESIGNED");
        Map<Long, Department> depts = departments.findByCompanyIdOrderByNameAsc(companyId).stream().collect(Collectors.toMap(d -> d.id, d -> d));
        List<LeaveRequest> leave = leaves.findByCompanyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(companyId, to, from).stream()
                .filter(l -> "APPROVED".equals(l.status) || "PENDING".equals(l.status)).toList();
        return new Snapshot(staff, depts, leave);
    }

    public static int minOnDuty(int headcount, int pct) {
        return (int) Math.ceil(headcount * pct / 100.0);
    }

    private static List<Employee> team(Snapshot s, Long deptId, LocalDate d) {
        return s.staff().stream().filter(e -> Objects.equals(e.departmentId, deptId) && !e.joinDate.isAfter(d)).toList();
    }

    private static boolean on(LeaveRequest l, LocalDate d) {
        return !l.startDate.isAfter(d) && !l.endDate.isBefore(d);
    }

    private record Raw(Department dept, List<Employee> team, Set<Long> away, Set<Long> pending, Map<Long, String> names) {
        int min() {
            return minOnDuty(team.size(), dept == null ? 60 : dept.minCoverPct);
        }
    }

    private static Raw raw(Snapshot s, Long deptId, LocalDate d) {
        List<Employee> team = team(s, deptId, d);
        Set<Long> ids = team.stream().map(e -> e.id).collect(Collectors.toSet());
        Map<Long, String> names = team.stream().collect(Collectors.toMap(e -> e.id, e -> shortName(e.fullName)));
        Set<Long> away = new LinkedHashSet<>();
        Set<Long> pending = new LinkedHashSet<>();
        for (LeaveRequest l : s.leave()) {
            if (!ids.contains(l.employeeId) || !on(l, d)) continue;
            if ("APPROVED".equals(l.status)) away.add(l.employeeId);
            else pending.add(l.employeeId);
        }
        pending.removeAll(away);
        return new Raw(s.departments().get(deptId), team, away, pending, names);
    }

    public DayCover day(Snapshot s, Long deptId, LocalDate d) {
        Raw r = raw(s, deptId, d);
        int min = r.min();
        int onDuty = r.team().size() - r.away().size();
        String status = onDuty < min ? "SHORT" : onDuty - r.pending().size() < min ? "AT_RISK" : "OK";
        return new DayCover(d, deptId, r.dept() == null ? "" : r.dept().name, r.team().size(), onDuty, min,
                r.dept() == null ? 60 : r.dept().minCoverPct, status,
                r.away().stream().map(r.names()::get).toList(), r.pending().stream().map(r.names()::get).toList());
    }

    /**
     * The worst day in {@code days} for {@code deptId} if {@code person} were also away. SHORT means below the minimum,
     * AT_MIN means exactly at it, OK means above it.
     */
    public Check ifAway(Snapshot s, Long deptId, Long person, Collection<LocalDate> days) {
        Check worst = null;
        for (LocalDate d : days) {
            Raw r = raw(s, deptId, d);
            boolean inTeam = r.team().stream().anyMatch(e -> e.id.equals(person));
            Set<Long> away = new LinkedHashSet<>(r.away());
            if (inTeam) away.add(person);
            int onDuty = r.team().size() - away.size();
            int min = r.min();
            List<String> others = r.away().stream().filter(id -> !id.equals(person)).map(r.names()::get).toList();
            int otherPending = (int) r.pending().stream().filter(id -> !id.equals(person)).count();
            String status = onDuty < min ? "SHORT" : onDuty == min ? "AT_MIN" : "OK";
            Check now = new Check(status, d, deptId, r.dept() == null ? "" : r.dept().name, r.team().size(), onDuty, min,
                    r.dept() == null ? 60 : r.dept().minCoverPct, others, otherPending);
            if (worst == null || now.onDuty() - now.minOnDuty() < worst.onDuty() - worst.minOnDuty()) worst = now;
        }
        return worst;
    }

    public static String shortName(String name) {
        return name.replaceAll("(?i)\\s+(binti|bin|a/p|a/l)\\s+.*", "");
    }
}
