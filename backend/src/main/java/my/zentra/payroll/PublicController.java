package my.zentra.payroll;

import my.zentra.common.ApiException;
import my.zentra.common.Mask;
import my.zentra.common.Time;
import my.zentra.company.CompanyRepository;
import my.zentra.employee.EmployeeRepository;
import my.zentra.statutory.PayrollEngine;
import my.zentra.statutory.PayrollEngine.*;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Endpoints that need no sign-in: payslip verification and the public PCB/EPF calculator. */
@RestController
@RequestMapping("/api/v1/public")
public class PublicController {
    private final PayslipRepository payslips;
    private final PayrollRunRepository runs;
    private final EmployeeRepository employees;
    private final CompanyRepository companies;

    public PublicController(PayslipRepository payslips, PayrollRunRepository runs, EmployeeRepository employees, CompanyRepository companies) {
        this.payslips = payslips;
        this.runs = runs;
        this.employees = employees;
        this.companies = companies;
    }

    @GetMapping("/verify/{code}")
    public Map<String, Object> verify(@PathVariable String code) {
        Payslip p = payslips.findFirstByVerificationCode(code.trim().toUpperCase()).orElseThrow(() -> ApiException.notFound("A payslip with that code"));
        var r = runs.findById(p.runId).orElseThrow();
        if (!"LOCKED".equals(r.status)) throw ApiException.notFound("A payslip with that code");
        var e = employees.findById(p.employeeId).orElseThrow();
        var c = companies.findById(p.companyId).orElseThrow();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("valid", true);
        out.put("code", p.verificationCode);
        out.put("company", c.name);
        out.put("employee", maskName(e.fullName));
        out.put("ic", Mask.ic(e.icNo));
        out.put("period", p.period);
        out.put("net", p.net);
        out.put("gross", p.gross);
        out.put("lockedAt", r.lockedAt);
        out.put("ruleVersion", p.ruleVersion);
        return out;
    }

    static String maskName(String n) {
        String[] parts = n.split(" ");
        StringBuilder sb = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) sb.append(' ').append(parts[i].charAt(0)).append('.');
        return sb.toString();
    }

    public record CalcRequest(BigDecimal basic, BigDecimal allowance, BigDecimal bonus, Boolean citizen, Integer age,
                              String marital, Integer children, String month, Boolean skbbkOptOut) {
    }

    /**
     * Runs the engine month by month from January to the chosen month, carrying year-to-date figures forward,
     * so the PCB shown is what a payroll that started in January would compute.
     */
    @PostMapping("/calculator")
    public Map<String, Object> calculator(@RequestBody CalcRequest q) {
        BigDecimal basic = q.basic() == null ? BigDecimal.ZERO : q.basic();
        if (basic.signum() <= 0 || basic.compareTo(new BigDecimal("100000")) > 0) throw ApiException.bad("Enter a basic salary between RM1 and RM100,000.");
        BigDecimal allowance = q.allowance() == null ? BigDecimal.ZERO : q.allowance().max(BigDecimal.ZERO);
        BigDecimal bonus = q.bonus() == null ? BigDecimal.ZERO : q.bonus().max(BigDecimal.ZERO);
        YearMonth target = q.month() == null || q.month().isBlank() ? Time.thisMonth() : YearMonth.parse(q.month());
        Marital marital = switch (q.marital() == null ? "" : q.marital()) {
            case "MARRIED_SPOUSE_NOT_WORKING" -> Marital.MARRIED_SPOUSE_NOT_WORKING;
            case "MARRIED_SPOUSE_WORKING" -> Marital.MARRIED_SPOUSE_WORKING;
            default -> Marital.SINGLE;
        };
        boolean citizen = q.citizen() == null || q.citizen();
        int age = q.age() == null ? 30 : q.age();
        int children = q.children() == null ? 0 : Math.max(0, Math.min(12, q.children()));

        BigDecimal ytdY = BigDecimal.ZERO, ytdK = BigDecimal.ZERO, ytdX = BigDecimal.ZERO, prev = null;
        PayResult last = null;
        for (YearMonth m = YearMonth.of(target.getYear(), 1); !m.isAfter(target); m = m.plusMonths(1)) {
            List<PayItem> items = new ArrayList<>();
            if (allowance.signum() > 0) items.add(new PayItem("ALW", "Fixed allowance", allowance, true, true, true, false));
            if (m.equals(target) && bonus.signum() > 0) items.add(new PayItem("BONUS", "Bonus", bonus, true, false, true, true));
            last = PayrollEngine.calculate(new PayInput(m, basic, items, List.of(), citizen, age, marital, children, Time.workingDays(m),
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true, ytdY, ytdK, ytdX, BigDecimal.ZERO, BigDecimal.ZERO, prev,
                    Boolean.TRUE.equals(q.skbbkOptOut())));
            if (!m.equals(target)) {
                ytdY = ytdY.add(last.pcbNormalRemuneration());
                ytdK = ytdK.add(last.epfEmployee());
                ytdX = ytdX.add(last.pcb());
                prev = last.gross();
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("month", target.toString());
        out.put("result", last);
        return out;
    }
}
