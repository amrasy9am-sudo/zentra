package my.zentra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import my.zentra.common.Time;
import my.zentra.demo.DemoDataService;
import my.zentra.statutory.PerkesoTable;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Business rules, permissions and arithmetic, checked through the HTTP API against a real PostgreSQL.
 * Each nested group starts from a freshly seeded demo tenant.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"zentra.seed-demo=false", "zentra.demo-reset-key=test-reset-key-123", "zentra.jwt-secret=test-secret-test-secret-test-secret-0123456789"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ApiRulesTest {

    @Autowired
    TestRestTemplate http;
    @Autowired
    DemoDataService demo;
    @Autowired
    ObjectMapper json;

    String hr, mgr, emp;

    @BeforeAll
    void seed() throws Exception {
        demo.reset();
        hr = token("HR_ADMIN");
        mgr = token("MANAGER");
        emp = token("EMPLOYEE");
    }

    // ------------------------------------------------------------------ helpers

    record Res(int status, JsonNode body) {
    }

    String token(String role) throws Exception {
        ResponseEntity<String> r = http.postForEntity("/api/v1/auth/demo/" + role, null, String.class);
        assertEquals(200, r.getStatusCode().value(), r.getBody());
        return json.readTree(r.getBody()).get("token").asText();
    }

    Res call(String token, HttpMethod m, String path, Object body) throws Exception {
        HttpHeaders h = new HttpHeaders();
        if (token != null) h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> r = http.exchange(path, m, new HttpEntity<>(body == null ? null : json.writeValueAsString(body), h), String.class);
        String b = r.getBody();
        return new Res(r.getStatusCode().value(), b == null || b.isBlank() ? null : json.readTree(b));
    }

    JsonNode ok(String token, HttpMethod m, String path, Object body) throws Exception {
        Res r = call(token, m, path, body);
        assertEquals(200, r.status(), m + " " + path + " -> " + r.body());
        return r.body();
    }

    JsonNode get(String token, String path) throws Exception {
        return ok(token, HttpMethod.GET, path, null);
    }

    void expect(int status, String token, HttpMethod m, String path, Object body) throws Exception {
        Res r = call(token, m, path, body);
        assertEquals(status, r.status(), m + " " + path + " -> " + r.body());
    }

    static BigDecimal bd(JsonNode n) {
        return new BigDecimal(n.asText());
    }

    JsonNode employeeNamed(String prefix) throws Exception {
        for (JsonNode e : get(hr, "/api/v1/employees")) if (e.get("fullName").asText().startsWith(prefix)) return e;
        throw new AssertionError("No employee " + prefix);
    }

    /** Next day that leave can be charged for: Monday to Friday and not a public holiday. */
    static LocalDate nextWorkday(LocalDate d) {
        while (!my.zentra.common.Holidays.isWorkingDay(d)) d = d.plusDays(1);
        return d;
    }

    // ------------------------------------------------------------------ access control

    @Test
    @Order(1)
    void employeesCannotReachHrScreens() throws Exception {
        for (String p : List.of("/api/v1/dashboard", "/api/v1/employees", "/api/v1/payroll/runs", "/api/v1/audit",
                "/api/v1/reports/overview", "/api/v1/attendance/day")) {
            expect(403, emp, HttpMethod.GET, p, null);
        }
        expect(403, mgr, HttpMethod.GET, "/api/v1/payroll/runs", null);
        expect(403, mgr, HttpMethod.GET, "/api/v1/dashboard", null);
    }

    @Test
    @Order(2)
    void badOrMissingTokensAreRejected() throws Exception {
        expect(401, "not-a-token", HttpMethod.GET, "/api/v1/me/summary", null);
        Res none = call(null, HttpMethod.GET, "/api/v1/me/summary", null);
        assertTrue(none.status() == 401 || none.status() == 403, "no token -> " + none.status());
        // a stale or broken token never blocks public endpoints
        assertEquals(200, call("not-a-token", HttpMethod.GET, "/api/v1/public/demo/status", null).status());
        assertEquals(200, call("not-a-token", HttpMethod.POST, "/api/v1/auth/demo/EMPLOYEE", null).status());
        // demo accounts cannot be used with a password
        expect(401, null, HttpMethod.POST, "/api/v1/auth/login", Map.of("email", "aina.sofea@teraju.demo", "password", "anything"));
    }

    @Test
    @Order(3)
    void repeatedFailedLoginsAreThrottled() throws Exception {
        Map<String, String> bad = Map.of("email", "nobody@example.com", "password", "wrong-password");
        for (int i = 0; i < 5; i++) expect(401, null, HttpMethod.POST, "/api/v1/auth/login", bad);
        expect(429, null, HttpMethod.POST, "/api/v1/auth/login", bad);
    }

    @Test
    @Order(4)
    void managersOnlySeeTheirOwnDepartment() throws Exception {
        JsonNode team = get(mgr, "/api/v1/employees");
        assertTrue(team.size() > 1 && team.size() < 48);
        Set<Long> depts = new HashSet<>();
        team.forEach(e -> depts.add(e.get("departmentId").asLong()));
        assertEquals(1, depts.size(), "manager saw more than one department");
        // salaries are hidden from managers
        team.forEach(e -> {
            if (!e.get("fullName").asText().startsWith("Hafiz")) assertTrue(e.get("basicSalary").isNull(), "manager can see salary of " + e.get("fullName"));
        });
        JsonNode day = get(mgr, "/api/v1/attendance/day");
        assertEquals(team.size(), day.get("headcount").asInt());
    }

    @Test
    @Order(5)
    void employeesOnlySeeTheirOwnPublishedPayslips() throws Exception {
        JsonNode mine = get(emp, "/api/v1/me/payslips");
        assertTrue(mine.size() >= 6);
        long me = employeeNamed("Daniel Lim").get("id").asLong();
        mine.forEach(p -> {
            assertEquals(me, p.get("employeeId").asLong());
            assertFalse(p.get("verificationCode").isNull(), "an unpublished payslip leaked to the employee");
        });
        // someone else's payslip
        JsonNode run = get(hr, "/api/v1/payroll/runs").get(1);
        JsonNode other = null;
        for (JsonNode p : get(hr, "/api/v1/payroll/runs/" + run.get("id").asLong()).get("payslips")) {
            if (p.get("employeeId").asLong() != me) {
                other = p;
                break;
            }
        }
        assertNotNull(other);
        expect(403, emp, HttpMethod.GET, "/api/v1/payslips/" + other.get("id").asLong(), null);
        expect(403, emp, HttpMethod.GET, "/api/v1/payslips/" + other.get("id").asLong() + "/pdf", null);
        // own payslip in the current, unlocked run is not visible yet
        JsonNode draft = get(hr, "/api/v1/payroll/runs").get(0);
        for (JsonNode p : get(hr, "/api/v1/payroll/runs/" + draft.get("id").asLong()).get("payslips")) {
            if (p.get("employeeId").asLong() == me) expect(403, emp, HttpMethod.GET, "/api/v1/payslips/" + p.get("id").asLong(), null);
        }
    }

    // ------------------------------------------------------------------ payroll arithmetic

    @Test
    @Order(10)
    void everyPayslipAddsUp() throws Exception {
        for (JsonNode run : get(hr, "/api/v1/payroll/runs")) {
            JsonNode d = get(hr, "/api/v1/payroll/runs/" + run.get("id").asLong());
            BigDecimal gross = BigDecimal.ZERO, net = BigDecimal.ZERO, cost = BigDecimal.ZERO, epf = BigDecimal.ZERO, pcb = BigDecimal.ZERO, perkeso = BigDecimal.ZERO;
            for (JsonNode p : d.get("payslips")) {
                String who = run.get("period").asText() + " " + p.get("name").asText();
                BigDecimal ded = bd(p.get("epfEe")).add(bd(p.get("socsoEe"))).add(bd(p.get("eisEe"))).add(bd(p.get("skbbkEe")))
                        .add(bd(p.get("pcb"))).add(bd(p.get("zakat"))).add(bd(p.get("otherDeductions")));
                assertEquals(0, ded.compareTo(bd(p.get("totalDeductions"))), "deductions " + who);
                assertEquals(0, bd(p.get("gross")).subtract(ded).compareTo(bd(p.get("net"))), "net " + who);
                BigDecimal er = bd(p.get("gross")).add(bd(p.get("epfEr"))).add(bd(p.get("socsoEr"))).add(bd(p.get("eisEr"))).add(bd(p.get("hrdLevy")));
                assertEquals(0, er.compareTo(bd(p.get("employerCost"))), "employer cost " + who);
                // EIS is shared equally; PCB is a whole 5 sen and either zero or at least RM10
                assertEquals(0, bd(p.get("eisEe")).compareTo(bd(p.get("eisEr"))), "EIS " + who);
                BigDecimal tax = bd(p.get("pcb"));
                assertEquals(0, tax.multiply(BigDecimal.valueOf(20)).stripTrailingZeros().scale() <= 0 ? 0 : 1, "PCB not in 5 sen " + who);
                assertTrue(tax.signum() == 0 || tax.compareTo(BigDecimal.TEN) >= 0, "PCB under RM10 was deducted " + who);
                gross = gross.add(bd(p.get("gross")));
                net = net.add(bd(p.get("net")));
                cost = cost.add(bd(p.get("employerCost")));
                epf = epf.add(bd(p.get("epfEe"))).add(bd(p.get("epfEr")));
                pcb = pcb.add(tax);
                perkeso = perkeso.add(bd(p.get("socsoEe"))).add(bd(p.get("socsoEr"))).add(bd(p.get("eisEe"))).add(bd(p.get("eisEr"))).add(bd(p.get("skbbkEe")));
            }
            JsonNode r = d.get("run");
            assertEquals(0, gross.compareTo(bd(r.get("gross"))), "run gross " + r.get("period"));
            assertEquals(0, net.compareTo(bd(r.get("net"))), "run net " + r.get("period"));
            assertEquals(0, cost.compareTo(bd(r.get("employerCost"))), "run cost " + r.get("period"));
            assertEquals(0, epf.compareTo(bd(r.get("epfTotal"))), "run EPF " + r.get("period"));
            assertEquals(0, pcb.compareTo(bd(r.get("pcbTotal"))), "run PCB " + r.get("period"));
            assertEquals(0, perkeso.compareTo(bd(r.get("perkesoTotal"))), "run PERKESO " + r.get("period"));
            assertEquals(d.get("payslips").size(), r.get("employeeCount").asInt());
        }
    }

    @Test
    @Order(11)
    void socsoMatchesTheOfficialTableForEveryPayslip() throws Exception {
        JsonNode run = get(hr, "/api/v1/payroll/runs").get(1); // last locked month
        for (JsonNode p : get(hr, "/api/v1/payroll/runs/" + run.get("id").asLong()).get("payslips")) {
            JsonNode slip = get(hr, "/api/v1/payslips/" + p.get("id").asLong());
            // SOCSO wage = basic paid + items flagged for SOCSO
            BigDecimal wage = bd(slip.at("/payslip/basicPaid"));
            for (JsonNode i : slip.get("items")) if (i.get("socso").asBoolean() && bd(i.get("amount")).signum() > 0) wage = wage.add(bd(i.get("amount")));
            PerkesoTable.Row row = PerkesoTable.forWage(wage);
            assertEquals(0, row.employer().compareTo(bd(p.get("socsoEr"))), "SOCSO employer for " + p.get("name") + " on " + wage);
            assertEquals(0, row.employee().compareTo(bd(p.get("socsoEe"))), "SOCSO employee for " + p.get("name") + " on " + wage);
        }
    }

    @Test
    @Order(12)
    void statutorySummaryMatchesTheRun() throws Exception {
        JsonNode run = get(hr, "/api/v1/payroll/runs").get(1);
        JsonNode s = get(hr, "/api/v1/reports/statutory?period=" + run.get("period").asText());
        BigDecimal epf = bd(s.at("/epf/employee")).add(bd(s.at("/epf/employer")));
        assertEquals(0, epf.compareTo(bd(run.get("epfTotal"))));
        assertEquals(0, bd(s.at("/pcb/total")).compareTo(bd(run.get("pcbTotal"))));
        BigDecimal perkeso = bd(s.at("/perkeso/socsoEmployee")).add(bd(s.at("/perkeso/socsoEmployer"))).add(bd(s.at("/perkeso/eisEmployee")))
                .add(bd(s.at("/perkeso/eisEmployer"))).add(bd(s.at("/perkeso/skbbk")));
        assertEquals(0, perkeso.compareTo(bd(run.get("perkesoTotal"))));
        assertEquals(run.get("employeeCount").asInt(), s.get("lines").size());
        YearMonth period = YearMonth.parse(run.get("period").asText());
        assertEquals(period.plusMonths(1).atDay(15).toString(), s.at("/epf/due").asText());
    }

    @Test
    @Order(12)
    void aNewJoinersFirstMonthIsProRated() throws Exception {
        Map<String, JsonNode> staff = new java.util.HashMap<>();
        for (JsonNode e : get(hr, "/api/v1/employees")) staff.put(e.get("fullName").asText(), e);
        int checked = 0;
        for (JsonNode run : get(hr, "/api/v1/payroll/runs")) {
            YearMonth period = YearMonth.parse(run.get("period").asText());
            for (JsonNode p : get(hr, "/api/v1/payroll/runs/" + run.get("id").asLong()).get("payslips")) {
                JsonNode e = staff.get(p.get("name").asText());
                LocalDate joined = LocalDate.parse(e.get("joinDate").asText());
                if (!YearMonth.from(joined).equals(period) || joined.getDayOfMonth() == 1) continue;
                long workdaysBefore = period.atDay(1).datesUntil(joined).filter(Time::isWorkday).count();
                if (workdaysBefore == 0) continue;
                JsonNode slip = get(hr, "/api/v1/payslips/" + p.get("id").asLong());
                assertTrue(bd(slip.at("/payslip/basicPaid")).compareTo(bd(e.get("basicSalary"))) < 0,
                        p.get("name") + " joined " + joined + " but was paid a full month in " + period);
                assertTrue(slip.at("/payslip/flags").toString().contains("JOINED_MID_MONTH"), "flag for " + p.get("name"));
                checked++;
            }
        }
        assertTrue(checked > 0, "the demo should include someone who joined part-way through a month");
    }

    @Test
    @Order(13)
    void optedOutAndForeignStaffAreTreatedCorrectly() throws Exception {
        JsonNode run = get(hr, "/api/v1/payroll/runs").get(1);
        if (!run.get("period").asText().startsWith("2026") || YearMonth.parse(run.get("period").asText()).isBefore(YearMonth.of(2026, 6))) return;
        for (JsonNode p : get(hr, "/api/v1/payroll/runs/" + run.get("id").asLong()).get("payslips")) {
            String n = p.get("name").asText();
            if (n.startsWith("Darren Chew")) assertEquals(0, bd(p.get("skbbkEe")).signum(), "opted out but charged SKBBK");
            if (n.startsWith("Rahim Uddin")) {
                assertTrue(bd(p.get("skbbkEe")).signum() > 0, "SKBBK is mandatory for non-Malaysians");
                assertEquals(0, bd(p.get("eisEe")).signum(), "no EIS for non-Malaysians");
                assertEquals(0, bd(p.get("hrdLevy")).signum(), "no HRD levy for non-Malaysians");
            }
        }
        JsonNode rahim = employeeNamed("Rahim Uddin");
        expect(400, hr, HttpMethod.PATCH, "/api/v1/employees/" + rahim.get("id").asLong() + "/skbbk", Map.of("optOut", true));
    }

    @Test
    @Order(14)
    void payrollGuardsAgainstMistakes() throws Exception {
        JsonNode runs = get(hr, "/api/v1/payroll/runs");
        JsonNode draft = runs.get(0), locked = runs.get(1);
        expect(400, hr, HttpMethod.POST, "/api/v1/payroll/runs", Map.of("period", draft.get("period").asText()));
        expect(400, hr, HttpMethod.POST, "/api/v1/payroll/runs/" + locked.get("id").asLong() + "/calculate", null);
        expect(400, hr, HttpMethod.POST, "/api/v1/payroll/runs/" + draft.get("id").asLong() + "/lock", Map.of("confirmation", "LOCK IT"));
        expect(400, hr, HttpMethod.POST, "/api/v1/payroll/runs", Map.of("period", "2026-13"));
        expect(404, null, HttpMethod.GET, "/api/v1/public/verify/ZT-NOPE-NOPE", null);
    }

    @Test
    @Order(15)
    void unpaidLeaveReducesPayInTheNextCalculation() throws Exception {
        JsonNode amir = employeeNamed("Amir Hamzah");
        YearMonth now = Time.thisMonth();
        LocalDate day = nextWorkday(now.atEndOfMonth().minusDays(6));
        if (!YearMonth.from(day).equals(now)) day = nextWorkday(now.atDay(1));
        JsonNode types = get(hr, "/api/v1/leave/types");
        long ul = 0;
        for (JsonNode t : types) if ("UL".equals(t.get("code").asText())) ul = t.get("id").asLong();
        JsonNode l = ok(hr, HttpMethod.POST, "/api/v1/leave/requests",
                Map.of("leaveTypeId", ul, "startDate", day.toString(), "endDate", day.toString(), "reason", "Test", "employeeId", amir.get("id").asLong()));
        ok(hr, HttpMethod.POST, "/api/v1/leave/requests/" + l.get("id").asLong() + "/decision", Map.of("decision", "APPROVED", "comment", "ok"));
        JsonNode draft = get(hr, "/api/v1/payroll/runs").get(0);
        ok(hr, HttpMethod.POST, "/api/v1/payroll/runs/" + draft.get("id").asLong() + "/calculate", null);
        for (JsonNode p : get(hr, "/api/v1/payroll/runs/" + draft.get("id").asLong()).get("payslips")) {
            if (p.get("employeeId").asLong() != amir.get("id").asLong()) continue;
            BigDecimal basic = bd(amir.get("basicSalary"));
            BigDecimal expected = basic.multiply(BigDecimal.valueOf(Time.workingDays(now) - 1))
                    .divide(BigDecimal.valueOf(Time.workingDays(now)), 2, java.math.RoundingMode.HALF_UP);
            assertEquals(0, expected.compareTo(bd(p.get("basicPaid"))), "one unpaid day of " + Time.workingDays(now));
            assertTrue(p.get("flags").toString().contains("UNPAID_LEAVE_APPLIED"));
            return;
        }
        fail("Amir is not in the current run");
    }

    // ------------------------------------------------------------------ leave

    @Test
    @Order(20)
    void leaveRequestsAreValidated() throws Exception {
        long al = 0;
        for (JsonNode t : get(emp, "/api/v1/leave/types")) if ("AL".equals(t.get("code").asText())) al = t.get("id").asLong();
        LocalDate sat = Time.today().plusDays(20);
        while (sat.getDayOfWeek() != DayOfWeek.SATURDAY) sat = sat.plusDays(1);
        expect(400, emp, HttpMethod.POST, "/api/v1/leave/requests", Map.of("leaveTypeId", al, "startDate", sat.toString(), "endDate", sat.plusDays(1).toString()));
        LocalDate start = nextWorkday(Time.today().plusDays(40));
        expect(400, emp, HttpMethod.POST, "/api/v1/leave/requests", Map.of("leaveTypeId", al, "startDate", start.toString(), "endDate", start.minusDays(1).toString()));
        expect(400, emp, HttpMethod.POST, "/api/v1/leave/requests", Map.of("leaveTypeId", al, "startDate", start.toString(), "endDate", start.plusDays(40).toString()));

        JsonNode before = balance(emp, "AL");
        JsonNode ok = ok(emp, HttpMethod.POST, "/api/v1/leave/requests", Map.of("leaveTypeId", al, "startDate", start.toString(), "endDate", start.toString(), "reason", "Test"));
        assertEquals("PENDING", ok.get("status").asText());
        assertEquals(0, BigDecimal.ONE.compareTo(bd(ok.get("days"))));
        JsonNode after = balance(emp, "AL");
        // balances shown are for the current year; a request dated next year does not count against it
        BigDecimal added = start.getYear() == Time.today().getYear() ? BigDecimal.ONE : BigDecimal.ZERO;
        assertEquals(0, bd(before.get("pending")).add(added).compareTo(bd(after.get("pending"))));
        // the same day again overlaps
        expect(400, emp, HttpMethod.POST, "/api/v1/leave/requests", Map.of("leaveTypeId", al, "startDate", start.toString(), "endDate", start.toString()));
        // employees cannot decide; rejection needs a reason; cancel works
        expect(403, emp, HttpMethod.POST, "/api/v1/leave/requests/" + ok.get("id").asLong() + "/decision", Map.of("decision", "APPROVED"));
        expect(400, mgr, HttpMethod.POST, "/api/v1/leave/requests/" + ok.get("id").asLong() + "/decision", Map.of("decision", "REJECTED"));
        JsonNode cancelled = ok(emp, HttpMethod.POST, "/api/v1/leave/requests/" + ok.get("id").asLong() + "/cancel", null);
        assertEquals("CANCELLED", cancelled.get("status").asText());
    }

    JsonNode balance(String token, String code) throws Exception {
        for (JsonNode b : get(token, "/api/v1/leave/balances")) if (code.equals(b.get("code").asText())) return b;
        throw new AssertionError(code);
    }

    @Test
    @Order(21)
    void managersCannotDecideForOtherDepartmentsOrThemselves() throws Exception {
        // a pending request from outside Operations, raised by HR for a Finance employee
        JsonNode wong = employeeNamed("Wong Jia Hui");
        long al = 0;
        for (JsonNode t : get(hr, "/api/v1/leave/types")) if ("AL".equals(t.get("code").asText())) al = t.get("id").asLong();
        LocalDate d = nextWorkday(Time.today().plusDays(30));
        JsonNode l = ok(hr, HttpMethod.POST, "/api/v1/leave/requests",
                Map.of("leaveTypeId", al, "startDate", d.toString(), "endDate", d.toString(), "employeeId", wong.get("id").asLong()));
        expect(403, mgr, HttpMethod.POST, "/api/v1/leave/requests/" + l.get("id").asLong() + "/decision", Map.of("decision", "APPROVED"));
        // HR applies for her own leave and cannot approve it herself
        JsonNode own = ok(hr, HttpMethod.POST, "/api/v1/leave/requests", Map.of("leaveTypeId", al, "startDate", d.toString(), "endDate", d.toString()));
        expect(400, hr, HttpMethod.POST, "/api/v1/leave/requests/" + own.get("id").asLong() + "/decision", Map.of("decision", "APPROVED"));
    }

    // ------------------------------------------------------------------ people

    @Test
    @Order(30)
    void newEmployeesAreValidated() throws Exception {
        long dept = get(hr, "/api/v1/departments").get(0).get("id").asLong();
        Map<String, Object> base = new HashMap<>(Map.of("fullName", "Test Person", "icNo", "990412-10-5521", "position", "Clerk", "departmentId", dept,
                "joinDate", Time.today().toString(), "basicSalary", 2500, "citizen", true, "children", 0));
        Map<String, Object> badIc = new HashMap<>(base);
        badIc.put("icNo", "12345");
        expect(400, hr, HttpMethod.POST, "/api/v1/employees", badIc);
        Map<String, Object> badDate = new HashMap<>(base);
        badDate.put("icNo", "991340-10-5521");
        expect(400, hr, HttpMethod.POST, "/api/v1/employees", badDate);
        Map<String, Object> lowPay = new HashMap<>(base);
        lowPay.put("basicSalary", 1500);
        expect(400, hr, HttpMethod.POST, "/api/v1/employees", lowPay);
        expect(403, mgr, HttpMethod.POST, "/api/v1/employees", base);

        JsonNode created = ok(hr, HttpMethod.POST, "/api/v1/employees", base);
        assertEquals("PROBATION", created.get("status").asText());
        assertTrue(created.get("employeeNo").asText().startsWith("TL-"));
        assertEquals("••••••-••-5521", created.get("icMasked").asText());
        expect(400, hr, HttpMethod.PATCH, "/api/v1/employees/" + created.get("id").asLong() + "/salary", Map.of("basicSalary", 1000));
        JsonNode raised = ok(hr, HttpMethod.PATCH, "/api/v1/employees/" + created.get("id").asLong() + "/salary", Map.of("basicSalary", 2800));
        assertEquals(0, new BigDecimal("2800").compareTo(bd(raised.get("basicSalary"))));
        assertTrue(get(hr, "/api/v1/audit").toString().contains("Basic salary 2500"));
        // employee numbers stay unique
        Set<String> numbers = new HashSet<>();
        for (JsonNode e : get(hr, "/api/v1/employees")) assertTrue(numbers.add(e.get("employeeNo").asText()), "duplicate " + e.get("employeeNo"));
    }

    // ------------------------------------------------------------------ helpdesk

    @Test
    @Order(40)
    void helpdeskKeepsInternalNotesInternal() throws Exception {
        long cat = get(emp, "/api/v1/tickets/categories").get(0).get("id").asLong();
        JsonNode t = ok(emp, HttpMethod.POST, "/api/v1/tickets", Map.of("categoryId", cat, "subject", "Rule test", "body", "Question"));
        long id = t.get("id").asLong();
        assertEquals("OPEN", t.get("status").asText());
        assertTrue(t.get("number").asText().matches("HD-\\d+"));

        ok(hr, HttpMethod.POST, "/api/v1/tickets/" + id + "/messages", Map.of("body", "Secret note", "internal", true));
        JsonNode seenByEmp = get(emp, "/api/v1/tickets/" + id);
        assertFalse(seenByEmp.get("messages").toString().contains("Secret note"), "internal note leaked to the employee");
        assertTrue(get(hr, "/api/v1/tickets/" + id).get("messages").toString().contains("Secret note"));
        // an employee trying to post an internal note just posts a normal reply
        ok(emp, HttpMethod.POST, "/api/v1/tickets/" + id + "/messages", Map.of("body", "Not hidden", "internal", true));
        assertTrue(get(emp, "/api/v1/tickets/" + id).get("messages").toString().contains("Not hidden"));

        JsonNode afterReply = ok(hr, HttpMethod.POST, "/api/v1/tickets/" + id + "/messages", Map.of("body", "Here is the answer"));
        assertNotNull(afterReply);
        JsonNode tk = get(hr, "/api/v1/tickets/" + id).get("ticket");
        assertEquals("WAITING", tk.get("status").asText());
        assertFalse(tk.get("firstResponseAt").isNull());

        // the employee cannot change status except to close; HR can resolve
        expect(403, emp, HttpMethod.PATCH, "/api/v1/tickets/" + id, Map.of("status", "RESOLVED"));
        JsonNode resolved = ok(hr, HttpMethod.PATCH, "/api/v1/tickets/" + id, Map.of("status", "RESOLVED"));
        assertEquals("RESOLVED", resolved.get("status").asText());
        assertFalse(resolved.get("resolvedAt").isNull());
        // a reply from the employee reopens it
        ok(emp, HttpMethod.POST, "/api/v1/tickets/" + id + "/messages", Map.of("body", "Still a problem"));
        assertEquals("OPEN", get(hr, "/api/v1/tickets/" + id).at("/ticket/status").asText());

        // another employee's ticket is out of reach
        long someoneElses = -1;
        for (JsonNode x : get(hr, "/api/v1/tickets")) if (!x.get("requesterName").asText().startsWith("Daniel")) someoneElses = x.get("id").asLong();
        expect(403, emp, HttpMethod.GET, "/api/v1/tickets/" + someoneElses, null);
        expect(400, emp, HttpMethod.POST, "/api/v1/tickets", Map.of("categoryId", cat, "subject", "", "body", "x"));
    }

    // ------------------------------------------------------------------ attendance and dashboard

    @Test
    @Order(50)
    void attendanceCountsAreConsistent() throws Exception {
        JsonNode day = get(hr, "/api/v1/attendance/day?date=" + nextWorkday(Time.today().minusDays(20)));
        int present = 0, late = 0, leave = 0, absent = 0;
        for (JsonNode r : day.get("rows")) {
            switch (r.get("status").asText()) {
                case "PRESENT" -> present++;
                case "LATE" -> {
                    present++;
                    late++;
                }
                case "ON_LEAVE" -> leave++;
                case "ABSENT" -> absent++;
                default -> {
                }
            }
        }
        assertEquals(present, day.get("present").asInt());
        assertEquals(late, day.get("late").asInt());
        assertEquals(leave, day.get("onLeave").asInt());
        assertEquals(absent, day.get("absent").asInt());
        assertTrue(present > day.get("headcount").asInt() / 2, "most people should be in on a normal day");
        // a weekday before the demo's attendance history shows no record, not 48 absences
        JsonNode old = get(hr, "/api/v1/attendance/day?date=" + nextWorkday(Time.today().minusDays(200)));
        assertTrue(old.get("noRecords").asBoolean());
        assertEquals(0, old.get("absent").asInt());
    }

    @Test
    @Order(51)
    void clockingInAndOutOnlyWorksOnceEach() throws Exception {
        String m = token("MANAGER");
        Res first = call(m, HttpMethod.POST, "/api/v1/attendance/clock", Map.of("location", "Test"));
        Res second = call(m, HttpMethod.POST, "/api/v1/attendance/clock", Map.of("location", "Test"));
        Res third = call(m, HttpMethod.POST, "/api/v1/attendance/clock", Map.of("location", "Test"));
        // the seed may already have clocked Hafiz in (or in and out) today
        assertEquals(400, third.status(), "a third clock action must be refused");
        assertTrue(first.status() == 200 || first.status() == 400);
        assertTrue(second.status() == 200 || second.status() == 400);
    }

    @Test
    @Order(60)
    void dashboardFiguresMatchTheUnderlyingData() throws Exception {
        JsonNode d = get(hr, "/api/v1/dashboard");
        assertEquals(get(hr, "/api/v1/employees").size(), d.at("/kpi/headcount").asInt());
        int pending = 0;
        for (JsonNode l : get(hr, "/api/v1/leave/requests")) if ("PENDING".equals(l.get("status").asText())) pending++;
        assertEquals(pending, d.at("/kpi/pendingLeave").asInt());
        JsonNode draft = get(hr, "/api/v1/payroll/runs").get(0);
        assertEquals(draft.get("openFlags").asInt(), d.at("/kpi/openFlags").asInt());
        int open = 0;
        for (JsonNode t : get(hr, "/api/v1/tickets")) if (!Set.of("RESOLVED", "CLOSED").contains(t.get("status").asText())) open++;
        assertEquals(open, d.at("/kpi/openTickets").asInt());
    }

    @Test
    @Order(70)
    void publicCalculatorValidatesInput() throws Exception {
        expect(400, null, HttpMethod.POST, "/api/v1/public/calculator", Map.of("basic", 0));
        expect(400, null, HttpMethod.POST, "/api/v1/public/calculator", Map.of("basic", 500000));
        JsonNode r = ok(null, HttpMethod.POST, "/api/v1/public/calculator", Map.of("basic", 3000, "month", "2026-12", "skbbkOptOut", true));
        assertEquals(0, r.at("/result/skbbkEmployee").decimalValue().signum());
        JsonNode r2 = ok(null, HttpMethod.POST, "/api/v1/public/calculator", Map.of("basic", 3000, "month", "2026-12"));
        assertEquals(0, new BigDecimal("22.15").compareTo(r2.at("/result/skbbkEmployee").decimalValue()));
    }
}
