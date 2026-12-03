package my.zentra.claims;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.company.Department;
import my.zentra.company.DepartmentRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Expense claims replace the paper claim form with stapled receipts. Flow: the employee sends a claim with a photo of
 * the receipt, the department head approves, HR checks it, and approved claims are reimbursed with the next payroll.
 */
@RestController
@RequestMapping("/api/v1/claims")
@Validated
public class ClaimController {
    private final ExpenseClaimRepository repo;
    private final ClaimReceiptRepository receipts;
    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final AuditService audit;

    public ClaimController(ExpenseClaimRepository repo, ClaimReceiptRepository receipts, EmployeeRepository employees, DepartmentRepository departments, AuditService audit) {
        this.repo = repo;
        this.receipts = receipts;
        this.employees = employees;
        this.departments = departments;
        this.audit = audit;
    }

    public record ClaimDto(Long id, Long employeeId, String employeeName, Long departmentId, String category, String categoryLabel,
                           LocalDate expenseDate, String description, BigDecimal km, BigDecimal amount, boolean hasReceipt, String receiptName,
                           String status, String managerName, Instant managerAt, String hrName, Instant hrAt, String comment, String paidPeriod,
                           Instant createdAt) {
    }

    public record PolicyDto(String code, String label, boolean receipt, BigDecimal limit, String per, String note, BigDecimal used, BigDecimal left) {
    }

    /** The policy, with how much of each limit the signed-in employee has used. */
    @GetMapping("/policy")
    public Map<String, Object> policy(@RequestParam(required = false) LocalDate date) {
        AuthUser u = Current.user();
        LocalDate d = date == null ? Time.today() : date;
        List<PolicyDto> rules = new ArrayList<>();
        for (ClaimPolicy.Rule r : ClaimPolicy.RULES.values()) {
            BigDecimal used = u.employeeId() == null || r.per() == ClaimPolicy.Period.CLAIM ? BigDecimal.ZERO : used(u.employeeId(), r, d, null);
            rules.add(new PolicyDto(r.code(), r.label(), r.receipt(), r.limit(), r.per().name(), r.note(), used,
                    r.per() == ClaimPolicy.Period.CLAIM ? r.limit() : r.limit().subtract(used).max(BigDecimal.ZERO)));
        }
        return Map.of("mileageRate", ClaimPolicy.MILEAGE_RATE, "submitWithinDays", ClaimPolicy.SUBMIT_WITHIN_DAYS, "rules", rules);
    }

    /**
     * HR sees every claim, a manager sees their department, employees their own. ?mine=true limits anyone to their own;
     * ?queue=true returns only the claims waiting for the signed-in approver.
     */
    @GetMapping
    public List<ClaimDto> list(@RequestParam(required = false) String status, @RequestParam(required = false) Boolean mine,
                               @RequestParam(required = false) Boolean queue) {
        AuthUser u = Current.user();
        Map<Long, Employee> emp = employeeMap(u.companyId());
        List<ExpenseClaim> all;
        if (Boolean.TRUE.equals(mine) || (!u.isHr() && !u.isManager())) {
            all = u.employeeId() == null ? List.of() : repo.findByEmployeeIdOrderByExpenseDateDescIdDesc(u.employeeId());
        } else {
            Long myDept = deptOf(emp, u.employeeId());
            all = repo.findByCompanyIdOrderByCreatedAtDesc(u.companyId()).stream()
                    .filter(c -> u.isHr() || Objects.equals(deptOf(emp, c.employeeId), myDept)).toList();
            if (Boolean.TRUE.equals(queue)) all = all.stream().filter(c -> waitingFor(u, c, emp)).toList();
        }
        return all.stream().filter(c -> status == null || status.isBlank() || status.equalsIgnoreCase(c.status)).map(c -> dto(c, emp)).toList();
    }

    /** True when the claim is waiting for this approver. */
    public static boolean waitingFor(AuthUser u, ExpenseClaim c, Map<Long, Employee> emp) {
        if (Objects.equals(c.employeeId, u.employeeId())) return false;
        if (u.isHr()) return "PENDING_HR".equals(c.status) || "PENDING_MANAGER".equals(c.status);
        if (u.isManager()) return "PENDING_MANAGER".equals(c.status) && Objects.equals(deptOf(emp, c.employeeId), deptOf(emp, u.employeeId()));
        return false;
    }

    public record SubmitRequest(@NotNull String category, @NotNull LocalDate expenseDate, @NotBlank @Size(max = 400) String description,
                                BigDecimal amount, BigDecimal km, String receiptName, String receiptType, String receiptBase64) {
    }

    @PostMapping
    @Transactional
    public ClaimDto submit(@RequestBody @Validated SubmitRequest body) {
        AuthUser u = Current.user();
        if (u.employeeId() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        Employee e = employees.findByIdAndCompanyId(u.employeeId(), u.companyId()).orElseThrow(() -> ApiException.notFound("Employee"));
        ClaimPolicy.Rule rule = ClaimPolicy.RULES.get(body.category().toUpperCase(Locale.ROOT));
        if (rule == null) throw ApiException.bad("Choose a claim category.");
        LocalDate today = Time.today();
        if (body.expenseDate().isAfter(today)) throw ApiException.bad("The expense date is in the future.");
        if (body.expenseDate().isBefore(today.minusDays(ClaimPolicy.SUBMIT_WITHIN_DAYS))) {
            throw ApiException.bad("Claims must be sent within " + ClaimPolicy.SUBMIT_WITHIN_DAYS + " days of the expense.");
        }

        BigDecimal amount;
        BigDecimal km = null;
        if (rule.code().equals("MILEAGE")) {
            if (body.km() == null || body.km().signum() <= 0) throw ApiException.bad("Enter the distance in km.");
            if (body.km().compareTo(BigDecimal.valueOf(1500)) > 0) throw ApiException.bad("That is more than 1,500 km in one claim. Split it by trip.");
            km = body.km().setScale(1, RoundingMode.HALF_UP);
            amount = km.multiply(ClaimPolicy.MILEAGE_RATE).setScale(2, RoundingMode.HALF_UP);
        } else {
            if (body.amount() == null || body.amount().signum() <= 0) throw ApiException.bad("Enter the amount on the receipt.");
            amount = body.amount().setScale(2, RoundingMode.HALF_UP);
        }

        byte[] receipt = null;
        if (body.receiptBase64() != null && !body.receiptBase64().isBlank()) {
            String type = body.receiptType() == null ? "" : body.receiptType().toLowerCase(Locale.ROOT);
            if (!type.equals("image/jpeg") && !type.equals("image/png") && !type.equals("image/webp") && !type.equals("application/pdf")) {
                throw ApiException.bad("Attach the receipt as a photo (JPG, PNG) or a PDF.");
            }
            try {
                String b64 = body.receiptBase64().contains(",") ? body.receiptBase64().substring(body.receiptBase64().indexOf(',') + 1) : body.receiptBase64();
                receipt = Base64.getDecoder().decode(b64);
            } catch (IllegalArgumentException ex) {
                throw ApiException.bad("The receipt file could not be read. Attach it again.");
            }
            if (receipt.length > ClaimPolicy.MAX_RECEIPT_BYTES) throw ApiException.bad("The receipt is larger than 1.5 MB. Take a smaller photo.");
        }
        if (rule.receipt() && receipt == null) throw ApiException.bad(rule.label() + " claims need a photo of the receipt.");

        if (rule.per() == ClaimPolicy.Period.CLAIM) {
            if (amount.compareTo(rule.limit()) > 0) throw ApiException.bad(rule.label() + " claims are limited to RM" + rule.limit().toPlainString() + " each. Ask HR before spending more.");
        } else {
            BigDecimal left = rule.limit().subtract(used(e.id, rule, body.expenseDate(), null));
            if (amount.compareTo(left) > 0) {
                throw ApiException.bad(rule.label() + " is limited to RM" + rule.limit().toPlainString() + " a " + rule.per().name().toLowerCase(Locale.ROOT)
                        + ". You have RM" + left.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).toPlainString() + " left.");
            }
        }
        final BigDecimal amt = amount;
        boolean duplicate = repo.findByEmployeeIdOrderByExpenseDateDescIdDesc(e.id).stream()
                .anyMatch(c -> live(c) && c.category.equals(rule.code()) && c.expenseDate.equals(body.expenseDate()) && c.amount.compareTo(amt) == 0);
        if (duplicate) throw ApiException.bad("You already claimed RM" + amount.toPlainString() + " for " + rule.label().toLowerCase(Locale.ROOT) + " on " + body.expenseDate() + ".");

        ExpenseClaim c = new ExpenseClaim();
        c.companyId = u.companyId();
        c.employeeId = e.id;
        c.category = rule.code();
        c.expenseDate = body.expenseDate();
        c.description = body.description().trim();
        c.km = km;
        c.amount = amount;
        if (receipt != null) {
            c.receiptType = body.receiptType().toLowerCase(Locale.ROOT);
            c.receiptName = body.receiptName() == null || body.receiptName().isBlank() ? "receipt" : body.receiptName().replaceAll("[^A-Za-z0-9._ -]", "_");
        }
        // a department head's own claim skips straight to HR
        c.status = isHead(e) ? "PENDING_HR" : "PENDING_MANAGER";
        repo.save(c);
        if (receipt != null) receipts.save(new ClaimReceipt(c.id, receipt));
        audit.log(u.companyId(), "CREATE", "Claim " + e.fullName, rule.label() + " RM" + amount.toPlainString() + " on " + c.expenseDate);
        return dto(c, employeeMap(u.companyId()));
    }

    @GetMapping("/{id}/receipt")
    public ResponseEntity<byte[]> receipt(@PathVariable Long id) {
        AuthUser u = Current.user();
        ExpenseClaim c = repo.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Claim"));
        Map<Long, Employee> emp = employeeMap(u.companyId());
        boolean allowed = u.isHr() || Objects.equals(c.employeeId, u.employeeId())
                || (u.isManager() && Objects.equals(deptOf(emp, c.employeeId), deptOf(emp, u.employeeId())));
        if (!allowed) throw ApiException.forbidden();
        ClaimReceipt r = receipts.findById(c.id).orElseThrow(() -> ApiException.notFound("A receipt"));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(c.receiptType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + c.receiptName + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300").body(r.data);
    }

    public record Decision(@NotNull String decision, @Size(max = 400) String comment) {
    }

    @PostMapping("/{id}/decision")
    @Transactional
    public ClaimDto decide(@PathVariable Long id, @RequestBody @Validated Decision body) {
        AuthUser u = Current.user();
        if (!u.isHr() && !u.isManager()) throw ApiException.forbidden();
        ExpenseClaim c = repo.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Claim"));
        Map<Long, Employee> emp = employeeMap(u.companyId());
        if (Objects.equals(c.employeeId, u.employeeId())) throw ApiException.bad("You cannot approve your own claim.");
        if (u.isManager() && !Objects.equals(deptOf(emp, c.employeeId), deptOf(emp, u.employeeId()))) throw ApiException.forbidden();
        if (!waitingFor(u, c, emp)) {
            throw ApiException.bad(switch (c.status) {
                case "PENDING_HR" -> "Your part is done. This claim is now with HR.";
                case "APPROVED", "REJECTED", "CANCELLED" -> "This claim was already " + c.status.toLowerCase(Locale.ROOT) + ".";
                default -> "This claim is not waiting for you.";
            });
        }
        String d = body.decision().toUpperCase(Locale.ROOT);
        if (!d.equals("APPROVED") && !d.equals("REJECTED")) throw ApiException.bad("Decision must be APPROVED or REJECTED.");
        if (d.equals("REJECTED") && (body.comment() == null || body.comment().isBlank())) throw ApiException.bad("Add a short reason when rejecting.");
        Instant now = Instant.now();
        String step;
        if (d.equals("REJECTED")) {
            c.status = "REJECTED";
            if (u.isHr()) {
                c.hrName = u.name();
                c.hrAt = now;
            } else {
                c.managerName = u.name();
                c.managerAt = now;
            }
            step = "rejected";
        } else if (u.isManager()) {
            c.managerName = u.name();
            c.managerAt = now;
            c.status = "PENDING_HR";
            step = "approved by manager, now with HR";
        } else {
            // HR's check is the final step; when the head has not acted yet, HR approves both steps
            if (c.managerAt == null && "PENDING_MANAGER".equals(c.status)) {
                c.managerName = u.name() + " (for the department head)";
                c.managerAt = now;
            }
            c.hrName = u.name();
            c.hrAt = now;
            c.status = "APPROVED";
            step = "approved, will be paid with the next payroll";
        }
        c.comment = body.comment();
        repo.save(c);
        audit.log(u.companyId(), d.equals("APPROVED") ? "APPROVE" : "REJECT", "Claim " + emp.get(c.employeeId).fullName,
                ClaimPolicy.RULES.get(c.category).label() + " RM" + c.amount.toPlainString() + ", " + step + (c.comment == null ? "" : ": " + c.comment));
        return dto(c, emp);
    }

    @PostMapping("/{id}/cancel")
    @Transactional
    public ClaimDto cancel(@PathVariable Long id) {
        AuthUser u = Current.user();
        ExpenseClaim c = repo.findById(id).filter(x -> x.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Claim"));
        if (!Objects.equals(c.employeeId, u.employeeId())) throw ApiException.forbidden();
        if (!c.status.startsWith("PENDING")) throw ApiException.bad("Only claims that are still waiting for approval can be cancelled.");
        c.status = "CANCELLED";
        repo.save(c);
        audit.log(u.companyId(), "CANCEL", "Claim #" + c.id, ClaimPolicy.RULES.get(c.category).label() + " RM" + c.amount.toPlainString());
        return dto(c, employeeMap(u.companyId()));
    }

    /** Pending and approved claims in the rule's period (month or calendar year), optionally ignoring one claim. */
    BigDecimal used(Long employeeId, ClaimPolicy.Rule r, LocalDate d, Long ignore) {
        return repo.findByEmployeeIdOrderByExpenseDateDescIdDesc(employeeId).stream()
                .filter(c -> live(c) && c.category.equals(r.code()) && !Objects.equals(c.id, ignore))
                .filter(c -> r.per() == ClaimPolicy.Period.YEAR ? c.expenseDate.getYear() == d.getYear() : YearMonth.from(c.expenseDate).equals(YearMonth.from(d)))
                .map(c -> c.amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static boolean live(ExpenseClaim c) {
        return !"REJECTED".equals(c.status) && !"CANCELLED".equals(c.status);
    }

    boolean isHead(Employee e) {
        return departments.findById(e.departmentId).map((Department d) -> Objects.equals(d.headEmployeeId, e.id)).orElse(false);
    }

    Map<Long, Employee> employeeMap(Long cid) {
        return employees.findByCompanyIdOrderByFullNameAsc(cid).stream().collect(Collectors.toMap(e -> e.id, e -> e));
    }

    static Long deptOf(Map<Long, Employee> emp, Long employeeId) {
        Employee e = employeeId == null ? null : emp.get(employeeId);
        return e == null ? null : e.departmentId;
    }

    static ClaimDto dto(ExpenseClaim c, Map<Long, Employee> emp) {
        Employee e = emp.get(c.employeeId);
        ClaimPolicy.Rule r = ClaimPolicy.RULES.get(c.category);
        return new ClaimDto(c.id, c.employeeId, e == null ? "" : e.fullName, e == null ? null : e.departmentId, c.category, r == null ? c.category : r.label(),
                c.expenseDate, c.description, c.km, c.amount, c.receiptName != null, c.receiptName, c.status, c.managerName, c.managerAt,
                c.hrName, c.hrAt, c.comment, c.paidPeriod, c.createdAt);
    }
}
