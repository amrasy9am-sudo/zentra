package my.zentra.payroll;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.company.CompanyRepository;
import my.zentra.company.Department;
import my.zentra.company.DepartmentRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.statutory.PayrollEngine.PayItem;
import my.zentra.statutory.PayrollEngine.TraceStep;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1")
@Validated
public class PayrollController {
    private final PayrollService service;
    private final PayrollRunRepository runs;
    private final PayslipRepository payslips;
    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final CompanyRepository companies;
    private final PayslipPdf pdf;
    private final ObjectMapper json;

    public PayrollController(PayrollService service, PayrollRunRepository runs, PayslipRepository payslips, EmployeeRepository employees,
                             DepartmentRepository departments, CompanyRepository companies, PayslipPdf pdf, ObjectMapper json) {
        this.service = service;
        this.runs = runs;
        this.payslips = payslips;
        this.employees = employees;
        this.departments = departments;
        this.companies = companies;
        this.pdf = pdf;
        this.json = json;
    }

    public record RunDto(Long id, String period, String payDate, String status, int employeeCount, BigDecimal gross, BigDecimal net,
                         BigDecimal employerCost, BigDecimal epfTotal, BigDecimal perkesoTotal, BigDecimal pcbTotal, BigDecimal hrdTotal,
                         int openFlags, String lockedBy, Instant lockedAt) {
        static RunDto of(PayrollRun r) {
            return new RunDto(r.id, r.period, String.valueOf(r.payDate), r.status, r.employeeCount, r.gross, r.net, r.employerCost,
                    r.epfTotal, r.perkesoTotal, r.pcbTotal, r.hrdTotal, r.openFlags, r.lockedBy, r.lockedAt);
        }
    }

    public record PayslipRow(Long id, Long employeeId, String employeeNo, String name, String department, String period,
                             BigDecimal basicPaid, BigDecimal gross, BigDecimal epfEe, BigDecimal epfEr, BigDecimal socsoEe, BigDecimal socsoEr,
                             BigDecimal eisEe, BigDecimal eisEr, BigDecimal skbbkEe, BigDecimal pcb, BigDecimal zakat, BigDecimal otherDeductions,
                             BigDecimal totalDeductions, BigDecimal net, BigDecimal hrdLevy, BigDecimal employerCost, String ruleVersion,
                             List<String> flags, boolean acknowledged, String acknowledgeNote, String verificationCode) {
    }

    public record PayslipDetail(PayslipRow payslip, String companyName, String position, String runStatus, String payDate,
                                List<PayItem> items, List<TraceStep> trace) {
    }

    @GetMapping("/payroll/runs")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public List<RunDto> list() {
        return runs.findByCompanyIdOrderByPeriodDesc(Current.user().companyId()).stream().map(RunDto::of).toList();
    }

    public record CreateRun(@NotBlank @Pattern(regexp = "\\d{4}-\\d{2}") String period) {
    }

    @PostMapping("/payroll/runs")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public RunDto create(@RequestBody @Validated CreateRun body) {
        Long cid = Current.user().companyId();
        PayrollRun r = service.create(cid, YearMonth.parse(body.period()));
        return RunDto.of(service.calculate(cid, r.id));
    }

    @GetMapping("/payroll/runs/{id}")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public Map<String, Object> get(@PathVariable Long id) {
        Long cid = Current.user().companyId();
        PayrollRun r = runs.findByIdAndCompanyId(id, cid).orElseThrow(() -> ApiException.notFound("Payroll run"));
        List<Payslip> list = payslips.findByRunIdOrderByIdAsc(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("run", RunDto.of(r));
        out.put("payslips", rows(cid, list));
        PayrollRun prev = runs.findByCompanyIdAndPeriod(cid, YearMonth.parse(r.period).minusMonths(1).toString()).orElse(null);
        out.put("previous", prev == null ? null : RunDto.of(prev));
        return out;
    }

    @PostMapping("/payroll/runs/{id}/calculate")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public RunDto calculate(@PathVariable Long id) {
        return RunDto.of(service.calculate(Current.user().companyId(), id));
    }

    public record Ack(Long payslipId, String note) {
    }

    @PostMapping("/payroll/runs/{id}/acknowledge")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public RunDto acknowledge(@PathVariable Long id, @RequestBody Ack body) {
        if (body.payslipId() == null) throw ApiException.bad("Choose a payslip to acknowledge.");
        return RunDto.of(service.acknowledge(Current.user().companyId(), id, body.payslipId(), body.note()));
    }

    public record LockBody(String confirmation) {
    }

    @PostMapping("/payroll/runs/{id}/lock")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public RunDto lock(@PathVariable Long id, @RequestBody(required = false) LockBody body) {
        return RunDto.of(service.lock(Current.user().companyId(), id, body == null ? null : body.confirmation()));
    }

    /** Payslips the signed-in employee can see: only locked (published) ones. */
    @GetMapping("/me/payslips")
    public List<PayslipRow> mine() {
        AuthUser u = Current.user();
        if (u.employeeId() == null) return List.of();
        Set<Long> locked = runs.findByCompanyIdOrderByPeriodDesc(u.companyId()).stream()
                .filter(r -> "LOCKED".equals(r.status)).map(r -> r.id).collect(Collectors.toSet());
        return rows(u.companyId(), payslips.findByEmployeeIdOrderByPeriodDesc(u.employeeId()).stream().filter(p -> locked.contains(p.runId)).toList());
    }

    /** Every payslip of one employee, newest first, for the HR profile page. */
    @GetMapping("/employees/{id}/payslips")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public List<PayslipRow> forEmployee(@PathVariable Long id) {
        Long cid = Current.user().companyId();
        employees.findByIdAndCompanyId(id, cid).orElseThrow(() -> ApiException.notFound("Employee"));
        return rows(cid, payslips.findByEmployeeIdOrderByPeriodDesc(id)).stream()
                .sorted(Comparator.comparing(PayslipRow::period).reversed()).toList();
    }

    @GetMapping("/payslips/{id}")
    public PayslipDetail payslip(@PathVariable Long id) {
        AuthUser u = Current.user();
        Payslip p = visible(u, id);
        PayrollRun r = runs.findById(p.runId).orElseThrow();
        Employee e = employees.findById(p.employeeId).orElseThrow();
        return new PayslipDetail(rows(u.companyId(), List.of(p)).get(0), companies.findById(u.companyId()).map(c -> c.name).orElse(""),
                e.position, r.status, String.valueOf(r.payDate), items(p), trace(p));
    }

    @GetMapping("/payslips/{id}/pdf")
    public ResponseEntity<byte[]> payslipPdf(@PathVariable Long id) {
        AuthUser u = Current.user();
        Payslip p = visible(u, id);
        byte[] bytes = pdf.render(p, companies.findById(u.companyId()).orElseThrow(), employees.findById(p.employeeId).orElseThrow(),
                runs.findById(p.runId).orElseThrow(), items(p));
        Employee e = employees.findById(p.employeeId).orElseThrow();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"payslip-" + e.employeeNo + "-" + p.period + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF).body(bytes);
    }

    /** Statutory summary for one period: the figures behind the KWSP, PERKESO, LHDN and HRD Corp submissions. */
    @GetMapping("/reports/statutory")
    @PreAuthorize("hasRole('HR_ADMIN')")
    public Map<String, Object> statutory(@RequestParam String period) {
        Long cid = Current.user().companyId();
        PayrollRun r = runs.findByCompanyIdAndPeriod(cid, period).orElseThrow(() -> ApiException.notFound("Payroll run for " + period));
        List<PayslipRow> list = rows(cid, payslips.findByRunIdOrderByIdAsc(r.id));
        var c = companies.findById(cid).orElseThrow();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("run", RunDto.of(r));
        out.put("employer", Map.of("name", c.name, "epfNo", nz(c.epfNo), "socsoCode", nz(c.socsoCode), "lhdnNo", nz(c.lhdnNo), "ssmNo", nz(c.ssmNo)));
        out.put("epf", Map.of("employee", sum(list, PayslipRow::epfEe), "employer", sum(list, PayslipRow::epfEr), "due", YearMonth.parse(r.period).plusMonths(1).atDay(15).toString()));
        out.put("perkeso", Map.of("socsoEmployee", sum(list, PayslipRow::socsoEe), "socsoEmployer", sum(list, PayslipRow::socsoEr),
                "eisEmployee", sum(list, PayslipRow::eisEe), "eisEmployer", sum(list, PayslipRow::eisEr), "skbbk", sum(list, PayslipRow::skbbkEe)));
        out.put("pcb", Map.of("total", sum(list, PayslipRow::pcb), "zakat", sum(list, PayslipRow::zakat)));
        out.put("hrd", Map.of("levy", sum(list, PayslipRow::hrdLevy)));
        out.put("lines", list);
        return out;
    }

    private Payslip visible(AuthUser u, Long id) {
        Payslip p = payslips.findByIdAndCompanyId(id, u.companyId()).orElseThrow(() -> ApiException.notFound("Payslip"));
        if (u.isHr()) return p;
        PayrollRun r = runs.findById(p.runId).orElseThrow();
        if (Objects.equals(p.employeeId, u.employeeId()) && "LOCKED".equals(r.status)) return p;
        throw ApiException.forbidden();
    }

    List<PayslipRow> rows(Long cid, List<Payslip> list) {
        Map<Long, Employee> emp = employees.findByCompanyIdOrderByFullNameAsc(cid).stream().collect(Collectors.toMap(e -> e.id, e -> e));
        Map<Long, String> dept = departments.findByCompanyIdOrderByNameAsc(cid).stream().collect(Collectors.toMap(d -> d.id, d -> d.name));
        return list.stream().map(p -> {
            Employee e = emp.get(p.employeeId);
            return new PayslipRow(p.id, p.employeeId, e == null ? "" : e.employeeNo, e == null ? "" : e.fullName,
                    e == null ? "" : dept.getOrDefault(e.departmentId, ""), p.period, p.basicPaid, p.gross, p.epfEe, p.epfEr, p.socsoEe, p.socsoEr,
                    p.eisEe, p.eisEr, p.skbbkEe, p.pcb, p.zakat, p.otherDeductions, p.totalDeductions, p.net, p.hrdLevy, p.employerCost,
                    p.ruleVersion, p.flags == null || p.flags.isBlank() ? List.of() : List.of(p.flags.split(",")), p.acknowledged,
                    p.acknowledgeNote, p.verificationCode);
        }).sorted(Comparator.comparing(PayslipRow::name)).toList();
    }

    List<PayItem> items(Payslip p) {
        try {
            return json.readValue(p.itemsJson, new TypeReference<List<PayItem>>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    List<TraceStep> trace(Payslip p) {
        try {
            return json.readValue(p.traceJson, new TypeReference<List<TraceStep>>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    static BigDecimal sum(List<PayslipRow> l, Function<PayslipRow, BigDecimal> f) {
        return l.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static String nz(String s) {
        return s == null ? "" : s;
    }
}
