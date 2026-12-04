package my.zentra.employee;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Mask;
import my.zentra.company.Department;
import my.zentra.company.DepartmentRepository;
import my.zentra.statutory.StatutoryRules;
import my.zentra.common.Time;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1")
public class EmployeeController {
    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final SalaryItemRepository items;
    private final AuditService audit;

    public EmployeeController(EmployeeRepository employees, DepartmentRepository departments, SalaryItemRepository items, AuditService audit) {
        this.employees = employees;
        this.departments = departments;
        this.items = items;
        this.audit = audit;
    }

    public record EmployeeDto(Long id, String employeeNo, String fullName, String email, String position, Long departmentId,
                              String department, Long managerId, LocalDate joinDate, String status, BigDecimal basicSalary,
                              int age, boolean citizen, String marital, int children, String icMasked, String bankName,
                              String bankAccountMasked, List<SalaryItem> items, boolean skbbkOptOut) {
    }

    public record DepartmentDto(Long id, String name, Long headEmployeeId, String headName, long headcount, BigDecimal monthlyBasic, int minCoverPct) {
    }

    static int age(LocalDate birth) {
        return Period.between(birth, Time.today()).getYears();
    }

    EmployeeDto dto(Employee e, Map<Long, Department> depts, AuthUser u, boolean withItems) {
        boolean seeSalary = u.isHr() || Objects.equals(u.employeeId(), e.id);
        Department d = e.departmentId == null ? null : depts.get(e.departmentId);
        return new EmployeeDto(e.id, e.employeeNo, e.fullName, e.email, e.position, e.departmentId, d == null ? null : d.name,
                e.managerId, e.joinDate, e.status, seeSalary ? e.basicSalary : null, age(e.birthDate), e.citizen, e.marital,
                e.children, seeSalary ? Mask.ic(e.icNo) : null, seeSalary ? e.bankName : null,
                seeSalary ? Mask.last4(e.bankAccount) : null, withItems && seeSalary ? items.findByEmployeeId(e.id) : null, e.skbbkOptOut);
    }

    Map<Long, Department> deptMap(Long companyId) {
        return departments.findByCompanyIdOrderByNameAsc(companyId).stream().collect(Collectors.toMap(d -> d.id, Function.identity()));
    }

    @GetMapping("/employees")
    public List<EmployeeDto> list(@RequestParam(required = false) String q, @RequestParam(required = false) Long departmentId,
                                  @RequestParam(required = false) String status) {
        AuthUser u = Current.user();
        if (!u.isHr() && !u.isManager()) throw ApiException.forbidden();
        Map<Long, Department> depts = deptMap(u.companyId());
        Long managerDept = null;
        if (u.isManager()) {
            managerDept = employees.findById(u.employeeId()).map(e -> e.departmentId).orElse(-1L);
        }
        final Long md = managerDept;
        String query = q == null ? "" : q.toLowerCase(Locale.ROOT).trim();
        return employees.findByCompanyIdOrderByFullNameAsc(u.companyId()).stream()
                .filter(e -> md == null || Objects.equals(e.departmentId, md))
                .filter(e -> departmentId == null || Objects.equals(e.departmentId, departmentId))
                .filter(e -> status == null || status.isBlank() ? !"RESIGNED".equals(e.status) : status.equalsIgnoreCase(e.status))
                .filter(e -> query.isEmpty() || e.fullName.toLowerCase(Locale.ROOT).contains(query) || e.employeeNo.toLowerCase(Locale.ROOT).contains(query)
                        || (e.email != null && e.email.toLowerCase(Locale.ROOT).contains(query)))
                .map(e -> dto(e, depts, u, false)).toList();
    }

    @GetMapping("/employees/{id}")
    public EmployeeDto get(@PathVariable Long id) {
        AuthUser u = Current.user();
        Employee e = employees.findByIdAndCompanyId(id, u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        boolean self = Objects.equals(u.employeeId(), id);
        if (!u.isHr() && !self) {
            // a manager sees the people in their own department; nobody else sees other employees
            Long myDept = u.employeeId() == null ? null : employees.findById(u.employeeId()).map(x -> x.departmentId).orElse(null);
            if (!u.isManager() || !Objects.equals(myDept, e.departmentId)) throw ApiException.forbidden();
        }
        return dto(e, deptMap(u.companyId()), u, true);
    }

    public record EmployeeRequest(@NotBlank @Size(max = 120) String fullName, @Email String email,
                                  @NotBlank @Pattern(regexp = "\\d{6}-?\\d{2}-?\\d{4}", message = "IC must be 12 digits, for example 980412-10-5521") String icNo,
                                  @NotBlank String position, @NotNull Long departmentId, @NotNull LocalDate joinDate,
                                  @NotNull @DecimalMin("1.00") BigDecimal basicSalary, boolean citizen,
                                  String marital, @Min(0) @Max(20) int children, String bankName, String bankAccount, Boolean skbbkOptOut) {
    }

    @PostMapping("/employees")
    @PreAuthorize("hasRole('HR_ADMIN')")
    @Transactional
    public EmployeeDto create(@Valid @RequestBody EmployeeRequest r) {
        AuthUser u = Current.user();
        BigDecimal min = StatutoryRules.forMonth(Time.thisMonth()).minimumWage();
        if (r.basicSalary().compareTo(min) < 0) {
            throw ApiException.bad("Basic salary must be at least the minimum wage of RM" + min.toPlainString() + ".");
        }
        if (!deptMap(u.companyId()).containsKey(r.departmentId())) throw ApiException.bad("Choose a department.");
        String ic = r.icNo().replace("-", "");
        for (Employee x : employees.findByCompanyIdOrderByFullNameAsc(u.companyId())) {
            if (ic.equals(x.icNo)) throw ApiException.bad("An employee with this IC number already exists: " + x.fullName + " (" + x.employeeNo + ").");
            if (r.email() != null && !r.email().isBlank() && r.email().equalsIgnoreCase(x.email)) {
                throw ApiException.bad("This email is already used by " + x.fullName + " (" + x.employeeNo + ").");
            }
        }
        Employee e = new Employee();
        e.companyId = u.companyId();
        e.fullName = r.fullName().trim();
        e.email = r.email();
        e.icNo = r.icNo().replace("-", "");
        e.birthDate = birthDateFromIc(e.icNo);
        e.position = r.position();
        e.departmentId = r.departmentId();
        e.joinDate = r.joinDate();
        e.basicSalary = r.basicSalary();
        e.citizen = r.citizen();
        e.marital = r.marital() == null ? "SINGLE" : r.marital();
        e.children = r.children();
        e.bankName = r.bankName();
        e.bankAccount = r.bankAccount();
        e.skbbkOptOut = r.citizen() && Boolean.TRUE.equals(r.skbbkOptOut());
        e.status = "PROBATION";
        e.employeeNo = "TL-" + String.format("%04d", employees.findByCompanyIdOrderByFullNameAsc(u.companyId()).size() + 1);
        employees.save(e);
        audit.log(u.companyId(), "CREATE", "Employee " + e.employeeNo, e.fullName + " joined as " + e.position);
        return dto(e, deptMap(u.companyId()), u, true);
    }

    public record SalaryChange(@NotNull @DecimalMin("1.00") BigDecimal basicSalary) {
    }

    @PatchMapping("/employees/{id}/salary")
    @PreAuthorize("hasRole('HR_ADMIN')")
    @Transactional
    public EmployeeDto changeSalary(@PathVariable Long id, @Valid @RequestBody SalaryChange r) {
        AuthUser u = Current.user();
        Employee e = employees.findByIdAndCompanyId(id, u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        BigDecimal min = StatutoryRules.forMonth(Time.thisMonth()).minimumWage();
        if (r.basicSalary().compareTo(min) < 0) throw ApiException.bad("Basic salary must be at least RM" + min.toPlainString() + ".");
        BigDecimal old = e.basicSalary;
        e.basicSalary = r.basicSalary();
        employees.save(e);
        audit.log(u.companyId(), "UPDATE", "Employee " + e.employeeNo, "Basic salary " + old.toPlainString() + " → " + e.basicSalary.toPlainString());
        return dto(e, deptMap(u.companyId()), u, true);
    }

    public record SkbbkChoice(boolean optOut) {
    }

    /** Record a Malaysian employee's LINDUNG 24 Jam choice. Non-Malaysians cannot opt out. */
    @PatchMapping("/employees/{id}/skbbk")
    @PreAuthorize("hasRole('HR_ADMIN')")
    @Transactional
    public EmployeeDto skbbk(@PathVariable Long id, @RequestBody SkbbkChoice r) {
        AuthUser u = Current.user();
        Employee e = employees.findByIdAndCompanyId(id, u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        if (!e.citizen && r.optOut()) throw ApiException.bad("LINDUNG 24 Jam is mandatory for non-Malaysian employees.");
        e.skbbkOptOut = r.optOut();
        employees.save(e);
        audit.log(u.companyId(), "UPDATE", "Employee " + e.employeeNo, r.optOut() ? "Opted out of LINDUNG 24 Jam" : "Contributing to LINDUNG 24 Jam");
        return dto(e, deptMap(u.companyId()), u, true);
    }

    @GetMapping("/departments")
    public List<DepartmentDto> departments() {
        AuthUser u = Current.user();
        List<Employee> all = employees.findByCompanyIdAndStatusNot(u.companyId(), "RESIGNED");
        Map<Long, Employee> byId = all.stream().collect(Collectors.toMap(e -> e.id, Function.identity()));
        return departments.findByCompanyIdOrderByNameAsc(u.companyId()).stream().map(d -> {
            List<Employee> in = all.stream().filter(e -> Objects.equals(e.departmentId, d.id)).toList();
            BigDecimal basic = in.stream().map(e -> e.basicSalary).reduce(BigDecimal.ZERO, BigDecimal::add);
            Employee head = d.headEmployeeId == null ? null : byId.get(d.headEmployeeId);
            return new DepartmentDto(d.id, d.name, d.headEmployeeId, head == null ? null : head.fullName, in.size(), u.isHr() ? basic : null, d.minCoverPct);
        }).toList();
    }

    public record CoverRequest(@Min(0) @Max(100) int minCoverPct) {
    }

    /** HR sets how much of a department must be at work on a working day. The calendar and leave approvals warn below it. */
    @PatchMapping("/departments/{id}/cover")
    @Transactional
    public DepartmentDto setCover(@PathVariable Long id, @RequestBody @Valid CoverRequest r) {
        AuthUser u = Current.user();
        if (!u.isHr()) throw ApiException.forbidden();
        Department d = departments.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Department"));
        int before = d.minCoverPct;
        d.minCoverPct = r.minCoverPct();
        departments.save(d);
        audit.log(u.companyId(), "UPDATE", "Department " + d.name, "Minimum cover " + before + "% to " + d.minCoverPct + "%");
        return departments().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    static LocalDate birthDateFromIc(String ic) {
        int yy = Integer.parseInt(ic.substring(0, 2));
        int mm = Integer.parseInt(ic.substring(2, 4));
        int dd = Integer.parseInt(ic.substring(4, 6));
        int century = yy > Time.today().getYear() % 100 ? 1900 : 2000;
        try {
            return LocalDate.of(century + yy, mm, dd);
        } catch (Exception ex) {
            throw ApiException.bad("The IC number does not contain a valid date of birth.");
        }
    }
}
