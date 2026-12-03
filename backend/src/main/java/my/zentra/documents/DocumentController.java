package my.zentra.documents;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Mask;
import my.zentra.common.Time;
import my.zentra.company.Company;
import my.zentra.company.CompanyRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.payroll.PayrollRun;
import my.zentra.payroll.PayrollRunRepository;
import my.zentra.payroll.Payslip;
import my.zentra.payroll.PayslipRepository;
import my.zentra.statutory.PayrollEngine.PayItem;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Self-service documents. Borang EA is built from the year's payslips instead of being typed into Excel each February;
 * confirmation letters are generated on request instead of waiting for HR to edit a Word template.
 */
@RestController
@Validated
public class DocumentController {
    private static final Set<String> BONUS_CODES = Set.of("BONUS", "COMM", "INCENTIVE");
    private static final int LETTERS_PER_MONTH = 5;

    private final PayslipRepository payslips;
    private final PayrollRunRepository runs;
    private final EmployeeRepository employees;
    private final CompanyRepository companies;
    private final LetterRepository letters;
    private final DocumentPdf pdf;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public DocumentController(PayslipRepository payslips, PayrollRunRepository runs, EmployeeRepository employees, CompanyRepository companies,
                              LetterRepository letters, DocumentPdf pdf, ObjectMapper json, JdbcTemplate jdbc, AuditService audit) {
        this.payslips = payslips;
        this.runs = runs;
        this.employees = employees;
        this.companies = companies;
        this.letters = letters;
        this.pdf = pdf;
        this.json = json;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ Borang EA

    /** EA figures for a year. Employees get their own; HR may pass employeeId. */
    @GetMapping("/api/v1/documents/ea/{year}")
    public EaForm ea(@PathVariable int year, @RequestParam(required = false) Long employeeId) {
        AuthUser u = Current.user();
        Employee e = target(u, employeeId);
        return build(e, year);
    }

    @GetMapping("/api/v1/documents/ea/{year}/pdf")
    public ResponseEntity<byte[]> eaPdf(@PathVariable int year, @RequestParam(required = false) Long employeeId) {
        AuthUser u = Current.user();
        Employee e = target(u, employeeId);
        EaForm f = build(e, year);
        if (f.months().isEmpty()) throw ApiException.bad("There is no payroll for " + year + " yet.");
        Company c = companies.findById(u.companyId()).orElseThrow();
        String name = "EA-" + year + "-" + e.employeeNo + (f.complete() ? "" : "-draft") + ".pdf";
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"").body(pdf.ea(f, c));
    }

    /** One line per employee for HR: is everyone's EA ready, and what goes to LHDN in Borang E. */
    @GetMapping("/api/v1/documents/ea/{year}/summary")
    public Map<String, Object> eaSummary(@PathVariable int year) {
        AuthUser u = Current.user();
        if (!u.isHr()) throw ApiException.forbidden();
        List<EaForm> forms = new ArrayList<>();
        for (Employee e : employees.findByCompanyIdOrderByFullNameAsc(u.companyId())) {
            EaForm f = build(e, year);
            if (!f.months().isEmpty()) forms.add(f);
        }
        List<String> draft = forms.stream().flatMap(f -> f.draftMonths().stream()).distinct().sorted().toList();
        BigDecimal gross = forms.stream().map(EaForm::grossIncome).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pcb = forms.stream().map(EaForm::pcb).reduce(BigDecimal.ZERO, BigDecimal::add);
        return Map.of("year", year, "employees", forms.size(), "gross", gross, "pcb", pcb, "draftMonths", draft,
                "complete", draft.isEmpty(), "dueDate", year + 1 + "-02-28", "forms", forms);
    }

    EaForm build(Employee e, int year) {
        Map<Long, PayrollRun> runById = new HashMap<>();
        for (PayrollRun r : runs.findByCompanyIdOrderByPeriodDesc(e.companyId)) runById.put(r.id, r);
        BigDecimal salary = BigDecimal.ZERO, bonus = BigDecimal.ZERO, allowances = BigDecimal.ZERO, exempt = BigDecimal.ZERO, reimbursed = BigDecimal.ZERO;
        BigDecimal pcb = BigDecimal.ZERO, zakat = BigDecimal.ZERO, epf = BigDecimal.ZERO, perkeso = BigDecimal.ZERO, skbbk = BigDecimal.ZERO;
        List<String> months = new ArrayList<>(), draft = new ArrayList<>();
        List<Payslip> list = new ArrayList<>(payslips.findByEmployeeIdAndPeriodStartingWith(e.id, String.valueOf(year)));
        list.sort(Comparator.comparing(p -> p.period));
        DateTimeFormatter mon = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH);
        for (Payslip p : list) {
            PayrollRun r = runById.get(p.runId);
            String label = YearMonth.parse(p.period).format(mon);
            months.add(label);
            if (r == null || !"LOCKED".equals(r.status)) draft.add(label);
            salary = salary.add(p.basicPaid);
            for (PayItem i : items(p)) {
                if (i.amount().signum() <= 0) continue;
                if ("CLAIM".equals(i.code())) reimbursed = reimbursed.add(i.amount());
                else if ("OT".equals(i.code())) salary = salary.add(i.amount());
                else if (!i.pcb()) exempt = exempt.add(i.amount());
                else if (BONUS_CODES.contains(i.code()) || i.additional()) bonus = bonus.add(i.amount());
                else allowances = allowances.add(i.amount());
            }
            pcb = pcb.add(p.pcb);
            zakat = zakat.add(p.zakat);
            epf = epf.add(p.epfEe);
            perkeso = perkeso.add(p.socsoEe).add(p.eisEe);
            skbbk = skbbk.add(p.skbbkEe);
        }
        boolean complete = draft.isEmpty() && months.contains("Dec");
        if (!months.contains("Dec") && year >= Time.today().getYear() && !months.isEmpty()) draft.add("Dec");
        return new EaForm(year, e.id, e.fullName, e.employeeNo, e.position, Mask.ic(e.icNo), e.joinDate.toString(), salary, bonus, allowances,
                salary.add(bonus).add(allowances), exempt, pcb, zakat, epf, perkeso, skbbk, reimbursed, months, draft, complete);
    }

    List<PayItem> items(Payslip p) {
        if (p.itemsJson == null || p.itemsJson.isBlank()) return List.of();
        try {
            return json.readValue(p.itemsJson, new TypeReference<List<PayItem>>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    Employee target(AuthUser u, Long employeeId) {
        Long id = employeeId != null && u.isHr() ? employeeId : u.employeeId();
        if (employeeId != null && !u.isHr() && !Objects.equals(employeeId, u.employeeId())) throw ApiException.forbidden();
        if (id == null) throw ApiException.bad("Your account is not linked to an employee record.");
        return employees.findByIdAndCompanyId(id, u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
    }

    // ------------------------------------------------------------------ letters

    public record LetterDto(Long id, Long employeeId, String employeeName, String kind, String addressee, String purpose, String code, Instant createdAt) {
    }

    @GetMapping("/api/v1/documents/letters")
    public List<LetterDto> myLetters(@RequestParam(required = false) Boolean all) {
        AuthUser u = Current.user();
        Map<Long, String> names = new HashMap<>();
        for (Employee e : employees.findByCompanyIdOrderByFullNameAsc(u.companyId())) names.put(e.id, e.fullName);
        List<Letter> list = Boolean.TRUE.equals(all) && u.isHr() ? letters.findByCompanyIdOrderByCreatedAtDesc(u.companyId())
                : u.employeeId() == null ? List.of() : letters.findByEmployeeIdOrderByCreatedAtDesc(u.employeeId());
        return list.stream().map(l -> new LetterDto(l.id, l.employeeId, names.getOrDefault(l.employeeId, ""), l.kind, l.addressee, l.purpose, l.code, l.createdAt)).toList();
    }

    public record LetterRequest(@NotNull String kind, @Size(max = 160) String addressee, @Size(max = 200) String purpose) {
    }

    @PostMapping("/api/v1/documents/letters")
    @Transactional
    public LetterDto issue(@RequestBody @Validated LetterRequest body) {
        AuthUser u = Current.user();
        if (u.employeeId() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        Employee e = employees.findByIdAndCompanyId(u.employeeId(), u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        String kind = body.kind().toUpperCase(Locale.ROOT);
        if (!kind.equals("EMPLOYMENT_CONFIRMATION") && !kind.equals("SALARY_CONFIRMATION")) throw ApiException.bad("Choose the kind of letter.");
        if ("RESIGNED".equals(e.status)) throw ApiException.bad("Letters can only be issued to current staff. Ask HR for a service letter.");
        Instant monthStart = Time.thisMonth().atDay(1).atStartOfDay(Time.MYT).toInstant();
        long thisMonth = letters.findByEmployeeIdOrderByCreatedAtDesc(e.id).stream().filter(l -> l.createdAt.isAfter(monthStart)).count();
        if (thisMonth >= LETTERS_PER_MONTH) throw ApiException.bad("You have issued " + LETTERS_PER_MONTH + " letters this month. Ask HR if you need another.");
        Letter l = new Letter();
        l.companyId = u.companyId();
        l.employeeId = e.id;
        l.kind = kind;
        l.addressee = blank(body.addressee());
        l.purpose = blank(body.purpose());
        l.code = "ZL-" + code(4) + "-" + code(4);
        l.basicSalary = e.basicSalary;
        l.position = e.position;
        letters.save(l);
        audit.log(u.companyId(), "CREATE", "Letter " + e.fullName, (kind.equals("SALARY_CONFIRMATION") ? "Employment and salary" : "Employment") + " confirmation"
                + (l.addressee == null ? "" : " for " + l.addressee));
        return new LetterDto(l.id, l.employeeId, e.fullName, l.kind, l.addressee, l.purpose, l.code, l.createdAt);
    }

    @GetMapping("/api/v1/documents/letters/{id}/pdf")
    public ResponseEntity<byte[]> letterPdf(@PathVariable Long id) {
        AuthUser u = Current.user();
        Letter l = letters.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Letter"));
        if (!u.isHr() && !Objects.equals(l.employeeId, u.employeeId())) throw ApiException.forbidden();
        Employee e = employees.findByIdAndCompanyId(l.employeeId, u.companyId()).orElseThrow();
        Company c = companies.findById(u.companyId()).orElseThrow();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"Letter-" + l.code + ".pdf\"").body(pdf.letter(l, c, e, signatory(u.companyId())));
    }

    /** Lets a bank or landlord check a letter by its code, without signing in. */
    @GetMapping("/api/v1/public/letters/{code}")
    public Map<String, Object> verify(@PathVariable String code) {
        Letter l = letters.findFirstByCode(code.trim().toUpperCase(Locale.ROOT)).orElseThrow(() -> ApiException.notFound("A letter with that code"));
        Employee e = employees.findById(l.employeeId).orElseThrow(() -> ApiException.notFound("A letter with that code"));
        Company c = companies.findById(l.companyId).orElseThrow();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", l.code);
        out.put("kind", l.kind);
        out.put("company", c.name);
        out.put("employee", e.fullName);
        out.put("ic", Mask.ic(e.icNo));
        out.put("position", l.position);
        out.put("joinDate", e.joinDate);
        if ("SALARY_CONFIRMATION".equals(l.kind)) out.put("basicSalary", l.basicSalary);
        out.put("issuedOn", l.createdAt.atZone(Time.MYT).toLocalDate());
        out.put("stillEmployed", !"RESIGNED".equals(e.status));
        return out;
    }

    String signatory(Long companyId) {
        List<String> n = jdbc.queryForList("select display_name from users where company_id = ? and role = 'HR_ADMIN' order by id limit 1", String.class, companyId);
        return n.isEmpty() ? "Human Resources" : n.get(0);
    }

    private static final SecureRandom RND = new SecureRandom();

    static String code(int n) {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(alphabet.charAt(RND.nextInt(alphabet.length())));
        return sb.toString();
    }

    static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
