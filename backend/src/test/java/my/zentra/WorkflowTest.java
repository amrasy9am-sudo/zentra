package my.zentra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import my.zentra.common.Time;
import my.zentra.demo.DemoDataService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The workflows that replaced paper and chat: overtime, expense claims, announcements, Form EA and letters, and the
 * inbox that ties them together. Checked through the HTTP API against a real PostgreSQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"zentra.seed-demo=false", "zentra.jwt-secret=test-secret-test-secret-test-secret-0123456789"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WorkflowTest {
    @Autowired
    TestRestTemplate http;
    @Autowired
    DemoDataService demo;
    @Autowired
    ObjectMapper json;

    String hr, mgr, emp;
    static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";

    @BeforeAll
    void seed() throws Exception {
        demo.reset();
        hr = token("HR_ADMIN");
        mgr = token("MANAGER");
        emp = token("EMPLOYEE");
    }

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
        return new Res(r.getStatusCode().value(), b == null || b.isBlank() || !b.trim().startsWith("{") && !b.trim().startsWith("[") ? null : json.readTree(b));
    }

    JsonNode ok(String token, HttpMethod m, String path, Object body) throws Exception {
        Res r = call(token, m, path, body);
        assertEquals(200, r.status(), m + " " + path + " -> " + r.body());
        return r.body();
    }

    JsonNode get(String token, String path) throws Exception {
        return ok(token, HttpMethod.GET, path, null);
    }

    JsonNode post(String token, String path, Object body) throws Exception {
        return ok(token, HttpMethod.POST, path, body);
    }

    String bad(int status, String token, String path, Object body) throws Exception {
        Res r = call(token, HttpMethod.POST, path, body);
        assertEquals(status, r.status(), path + " -> " + r.body());
        return r.body() == null ? "" : r.body().path("detail").asText();
    }

    static BigDecimal bd(JsonNode n) {
        return new BigDecimal(n.asText());
    }

    static LocalDate lastWorkday(int daysBack) {
        LocalDate d = Time.today().minusDays(daysBack);
        while (!Time.isWorkday(d) || my.zentra.common.Holidays.isHoliday(d)) d = d.minusDays(1);
        return d;
    }

    JsonNode currentRun() throws Exception {
        for (JsonNode r : get(hr, "/api/v1/payroll/runs")) if (r.get("period").asText().equals(Time.thisMonth().toString())) return r;
        throw new AssertionError("no run for this month");
    }

    JsonNode payslipOf(long runId, String name) throws Exception {
        for (JsonNode p : get(hr, "/api/v1/payroll/runs/" + runId).get("payslips"))
            if (p.get("name").asText().startsWith(name)) return get(hr, "/api/v1/payslips/" + p.get("id").asLong());
        throw new AssertionError("no payslip for " + name);
    }

    // ------------------------------------------------------------------ overtime

    @Test
    @Order(1)
    void overtimeIsValidatedPricedAndApprovedByTheRightPeople() throws Exception {
        LocalDate d = lastWorkday(1);
        assertTrue(bad(400, emp, "/api/v1/overtime", Map.of("workDate", Time.today().plusDays(1), "hours", 2, "reason", "x")).contains("after you have worked"));
        assertTrue(bad(400, emp, "/api/v1/overtime", Map.of("workDate", d, "hours", 13, "reason", "x")).contains("12 hours"));
        assertTrue(bad(400, emp, "/api/v1/overtime", Map.of("workDate", d, "hours", 1.25, "reason", "x")).contains("half hours"));
        assertTrue(bad(400, emp, "/api/v1/overtime", Map.of("workDate", d, "hours", 2, "reason", " ")).contains("what the overtime was for"));

        JsonNode q = get(emp, "/api/v1/overtime/quote?date=" + d + "&hours=2");
        JsonNode o = post(emp, "/api/v1/overtime", Map.of("workDate", d, "hours", 2, "reason", "Test loading"));
        assertEquals("PENDING", o.get("status").asText());
        assertEquals(0, bd(q.get("amount")).compareTo(bd(o.get("amount"))), "the quote is what gets saved");
        // Daniel: 4,500 / 26 / 8 x 1.5 x 2 = 64.90
        assertEquals(0, new BigDecimal("64.90").compareTo(bd(o.get("amount"))));
        assertTrue(bad(400, emp, "/api/v1/overtime", Map.of("workDate", d, "hours", 1, "reason", "again")).contains("already logged"));

        long id = o.get("id").asLong();
        assertEquals(403, call(emp, HttpMethod.POST, "/api/v1/overtime/" + id + "/decision", Map.of("decision", "APPROVED")).status());
        assertTrue(bad(400, mgr, "/api/v1/overtime/" + id + "/decision", Map.of("decision", "REJECTED")).contains("reason"));
        JsonNode done = post(mgr, "/api/v1/overtime/" + id + "/decision", Map.of("decision", "APPROVED"));
        assertEquals("APPROVED", done.get("status").asText());
        assertTrue(bad(400, mgr, "/api/v1/overtime/" + id + "/decision", Map.of("decision", "APPROVED")).contains("already approved"));
        assertTrue(bad(400, emp, "/api/v1/overtime/" + id + "/cancel", null).contains("Only pending"));
    }

    @Test
    @Order(2)
    void managersOnlyDecideOvertimeInTheirOwnDepartment() throws Exception {
        for (JsonNode o : get(mgr, "/api/v1/overtime")) {
            assertEquals(get(mgr, "/api/v1/overtime").get(0).get("departmentId").asLong(), o.get("departmentId").asLong(), "manager sees only their department");
        }
        JsonNode other = null;
        for (JsonNode o : get(hr, "/api/v1/overtime?status=PENDING")) {
            boolean inMgrList = false;
            for (JsonNode m : get(mgr, "/api/v1/overtime")) if (m.get("id").asLong() == o.get("id").asLong()) inMgrList = true;
            if (!inMgrList) other = o;
        }
        if (other != null) assertEquals(403, call(mgr, HttpMethod.POST, "/api/v1/overtime/" + other.get("id").asLong() + "/decision", Map.of("decision", "APPROVED")).status());
    }

    @Test
    @Order(3)
    void theMonthlyLimitOf104HoursIsEnforced() throws Exception {
        // fill this month up to the cap with 12-hour days, then one more hour is refused
        BigDecimal used = bd(get(emp, "/api/v1/overtime/quote?date=" + Time.today() + "&hours=1").get("monthHours"));
        LocalDate d = Time.thisMonth().atDay(1);
        int added = 0;
        String last = "";
        while (used.add(BigDecimal.valueOf(12)).compareTo(BigDecimal.valueOf(104)) <= 0 && !d.isAfter(Time.today()) && added < 20) {
            Res r = call(emp, HttpMethod.POST, "/api/v1/overtime", Map.of("workDate", d, "hours", 12, "reason", "cap test"));
            if (r.status() == 200) {
                used = used.add(BigDecimal.valueOf(12));
                added++;
            }
            last = r.body() == null ? "" : r.body().path("detail").asText();
            d = d.plusDays(1);
        }
        if (used.add(BigDecimal.valueOf(12)).compareTo(BigDecimal.valueOf(104)) > 0 && !d.isAfter(Time.today())) {
            String msg = bad(400, emp, "/api/v1/overtime", Map.of("workDate", d, "hours", 12, "reason", "over"));
            assertTrue(msg.contains("legal limit is 104"), msg);
        } else {
            assertFalse(last.contains("legal limit"), "early in the month there is not enough room to reach the cap: " + last);
        }
        // tidy up so later tests are not affected
        for (JsonNode o : get(emp, "/api/v1/overtime?mine=true"))
            if ("cap test".equals(o.get("reason").asText()) && "PENDING".equals(o.get("status").asText())) post(emp, "/api/v1/overtime/" + o.get("id").asLong() + "/cancel", null);
    }

    // ------------------------------------------------------------------ claims

    Map<String, Object> claim(String category, LocalDate date, String desc, Object amount, Object km, boolean receipt) {
        Map<String, Object> m = new HashMap<>();
        m.put("category", category);
        m.put("expenseDate", date);
        m.put("description", desc);
        if (amount != null) m.put("amount", amount);
        if (km != null) m.put("km", km);
        if (receipt) {
            m.put("receiptType", "image/png");
            m.put("receiptName", "r.png");
            m.put("receiptBase64", PNG);
        }
        return m;
    }

    @Test
    @Order(10)
    void claimsCheckReceiptsLimitsDatesAndDuplicates() throws Exception {
        LocalDate d = lastWorkday(1);
        assertTrue(bad(400, emp, "/api/v1/claims", claim("MEALS", d, "Lunch", 30, null, false)).contains("receipt"));
        assertTrue(bad(400, emp, "/api/v1/claims", claim("MEALS", d, "Big dinner", 250, null, true)).contains("limited to RM200"));
        assertTrue(bad(400, emp, "/api/v1/claims", claim("TOLL_PARKING", Time.today().minusDays(61), "Old", 10, null, true)).contains("within 60 days"));
        assertTrue(bad(400, emp, "/api/v1/claims", claim("TOLL_PARKING", Time.today().plusDays(1), "Future", 10, null, true)).contains("future"));
        assertTrue(bad(400, emp, "/api/v1/claims", claim("OTHER", d, "Chair", 600, null, true)).contains("RM500 each"));
        Map<String, Object> pdfAsText = claim("OTHER", d, "Bad file", 10, null, true);
        pdfAsText.put("receiptType", "text/html");
        assertTrue(bad(400, emp, "/api/v1/claims", pdfAsText).contains("photo"));

        JsonNode mileage = post(emp, "/api/v1/claims", claim("MILEAGE", d, "Depot visit", null, 42.5, false));
        assertEquals(0, new BigDecimal("25.50").compareTo(bd(mileage.get("amount"))), "42.5 km x RM0.60");
        JsonNode parking = post(emp, "/api/v1/claims", claim("TOLL_PARKING", d, "Parking at Westports", 17.40, null, true));
        assertEquals("PENDING_MANAGER", parking.get("status").asText());
        assertTrue(parking.get("hasReceipt").asBoolean());
        assertTrue(bad(400, emp, "/api/v1/claims", claim("TOLL_PARKING", d, "Same again", 17.40, null, true)).contains("already claimed"));

        // the policy shows what is left
        for (JsonNode r : get(emp, "/api/v1/claims/policy").get("rules")) {
            if (r.get("code").asText().equals("TOLL_PARKING")) assertTrue(bd(r.get("used")).compareTo(new BigDecimal("17.40")) >= 0);
        }
    }

    @Test
    @Order(11)
    void aClaimGoesHeadThenHrThenIntoTheNextPayroll() throws Exception {
        JsonNode c = null;
        for (JsonNode x : get(emp, "/api/v1/claims?mine=true")) if (x.get("description").asText().equals("Parking at Westports")) c = x;
        assertNotNull(c);
        long id = c.get("id").asLong();

        // receipts: the employee, their department head and HR can open it; nobody else
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(mgr);
        ResponseEntity<byte[]> img = http.exchange("/api/v1/claims/" + id + "/receipt", HttpMethod.GET, new HttpEntity<>(h), byte[].class);
        assertEquals(200, img.getStatusCode().value());
        assertEquals("image/png", img.getHeaders().getContentType().toString());

        assertEquals(403, call(emp, HttpMethod.POST, "/api/v1/claims/" + id + "/decision", Map.of("decision", "APPROVED")).status());
        JsonNode afterHead = post(mgr, "/api/v1/claims/" + id + "/decision", Map.of("decision", "APPROVED"));
        assertEquals("PENDING_HR", afterHead.get("status").asText());
        assertTrue(bad(400, mgr, "/api/v1/claims/" + id + "/decision", Map.of("decision", "APPROVED")).contains("now with HR"));

        // HR sees it as late for the current draft until the run is recalculated
        JsonNode approved = post(hr, "/api/v1/claims/" + id + "/decision", Map.of("decision", "APPROVED"));
        assertEquals("APPROVED", approved.get("status").asText());
        JsonNode run = currentRun();
        if (!"LOCKED".equals(run.get("status").asText())) {
            assertTrue(get(hr, "/api/v1/inbox").get("items").toString().contains("not in the"), "HR is told to recalculate");
            post(hr, "/api/v1/payroll/runs/" + run.get("id").asLong() + "/calculate", null);
            assertFalse(get(hr, "/api/v1/inbox").get("items").toString().contains("not in the"));
            JsonNode slip = payslipOf(run.get("id").asLong(), "Daniel Lim");
            JsonNode claimItem = null, otItem = null;
            for (JsonNode i : slip.get("items")) {
                if (i.get("code").asText().equals("CLAIM")) claimItem = i;
                if (i.get("code").asText().equals("OT")) otItem = i;
            }
            assertNotNull(claimItem, "the approved claim is reimbursed");
            assertTrue(bd(claimItem.get("amount")).compareTo(new BigDecimal("17.40")) >= 0);
            assertFalse(claimItem.get("epf").asBoolean() || claimItem.get("socso").asBoolean() || claimItem.get("pcb").asBoolean(), "a reimbursement is not pay");
            assertNotNull(otItem, "approved overtime is paid");
            assertFalse(otItem.get("epf").asBoolean(), "overtime is not EPF wages");
            assertTrue(otItem.get("socso").asBoolean() && otItem.get("pcb").asBoolean(), "overtime is SOCSO wages and taxable");
            for (JsonNode x : get(emp, "/api/v1/claims?mine=true"))
                if (x.get("id").asLong() == id) assertEquals(run.get("period").asText(), x.get("paidPeriod").asText());
            // recalculating again does not pay it twice
            post(hr, "/api/v1/payroll/runs/" + run.get("id").asLong() + "/calculate", null);
            int claims = 0;
            for (JsonNode i : payslipOf(run.get("id").asLong(), "Daniel Lim").get("items")) if (i.get("code").asText().equals("CLAIM")) claims++;
            assertEquals(1, claims);
        }
    }

    @Test
    @Order(12)
    void rejectingNeedsAReasonAndTheEmployeeSeesIt() throws Exception {
        JsonNode mileage = null;
        for (JsonNode x : get(emp, "/api/v1/claims?mine=true")) if (x.get("description").asText().equals("Depot visit")) mileage = x;
        long id = mileage.get("id").asLong();
        assertTrue(bad(400, mgr, "/api/v1/claims/" + id + "/decision", Map.of("decision", "REJECTED")).contains("reason"));
        post(mgr, "/api/v1/claims/" + id + "/decision", Map.of("decision", "REJECTED", "comment", "Use the company van next time"));
        assertTrue(get(emp, "/api/v1/inbox").get("items").toString().contains("Use the company van next time"));
    }

    // ------------------------------------------------------------------ announcements

    @Test
    @Order(20)
    void announcementsAreAcknowledgedAndHrSeesWhoHasNot() throws Exception {
        assertEquals(403, call(emp, HttpMethod.POST, "/api/v1/announcements", Map.of("title", "x", "body", "y")).status());
        JsonNode a = post(hr, "/api/v1/announcements", Map.of("title", "Fire drill", "body", "Car park at 10am", "requiresAck", true));
        long id = a.get("id").asLong();
        assertTrue(get(emp, "/api/v1/inbox").get("items").toString().contains("Read and acknowledge: Fire drill"));
        post(emp, "/api/v1/announcements/" + id + "/read", null);
        post(emp, "/api/v1/announcements/" + id + "/read", null); // twice is harmless
        assertFalse(get(emp, "/api/v1/inbox").get("items").toString().contains("Fire drill"));
        JsonNode readers = get(hr, "/api/v1/announcements/" + id + "/readers");
        assertEquals(1, readers.get("read").size());
        assertEquals(readers.get("read").get(0).get("name").asText(), "Daniel Lim Wei Jie");
        for (JsonNode x : get(hr, "/api/v1/announcements"))
            if (x.get("id").asLong() == id) assertEquals(readers.get("read").size() + readers.get("notRead").size(), x.get("audience").asInt());
        assertEquals(403, call(emp, HttpMethod.GET, "/api/v1/announcements/" + id + "/readers", null).status());
    }

    // ------------------------------------------------------------------ Form EA and letters

    @Test
    @Order(30)
    void borangEaAddsUpToTheYearsPayslips() throws Exception {
        int year = Time.today().getYear();
        JsonNode ea = get(emp, "/api/v1/documents/ea/" + year);
        BigDecimal pcb = BigDecimal.ZERO, epf = BigDecimal.ZERO, gross = BigDecimal.ZERO, claims = BigDecimal.ZERO;
        int months = 0;
        long me = ea.get("employeeId").asLong();
        for (JsonNode p : get(hr, "/api/v1/employees/" + me + "/payslips")) {
            if (!p.get("period").asText().startsWith(String.valueOf(year))) continue;
            months++;
            pcb = pcb.add(bd(p.get("pcb")));
            epf = epf.add(bd(p.get("epfEe")));
            gross = gross.add(bd(p.get("gross")));
            JsonNode slip = get(hr, "/api/v1/payslips/" + p.get("id").asLong());
            for (JsonNode i : slip.get("items")) if (i.get("code").asText().equals("CLAIM")) claims = claims.add(bd(i.get("amount")));
        }
        assertEquals(months, ea.get("months").size());
        assertEquals(0, pcb.compareTo(bd(ea.get("pcb"))));
        assertEquals(0, epf.compareTo(bd(ea.get("epf"))));
        assertEquals(0, claims.compareTo(bd(ea.get("reimbursed"))));
        // income on the form = gross pay less reimbursements and tax-exempt allowances
        assertEquals(0, gross.subtract(claims).subtract(bd(ea.get("exemptAllowances"))).compareTo(bd(ea.get("grossIncome"))));
        assertEquals(403, call(emp, HttpMethod.GET, "/api/v1/documents/ea/" + year + "?employeeId=1", null).status());

        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(emp);
        ResponseEntity<byte[]> pdf = http.exchange("/api/v1/documents/ea/" + year + "/pdf", HttpMethod.GET, new HttpEntity<>(h), byte[].class);
        assertEquals(200, pdf.getStatusCode().value());
        assertEquals("%PDF", new String(pdf.getBody(), 0, 4));
        JsonNode summary = get(hr, "/api/v1/documents/ea/" + year + "/summary");
        assertTrue(summary.get("employees").asInt() > 40);
        assertEquals(403, call(emp, HttpMethod.GET, "/api/v1/documents/ea/" + year + "/summary", null).status());
    }

    @Test
    @Order(31)
    void staffCreateTheirOwnLettersAndBanksCanVerifyThem() throws Exception {
        assertTrue(bad(400, emp, "/api/v1/documents/letters", Map.of("kind", "REFERENCE")).contains("kind of letter"));
        JsonNode l = post(emp, "/api/v1/documents/letters", Map.of("kind", "SALARY_CONFIRMATION", "addressee", "The Manager, CIMB", "purpose", "Housing loan"));
        String code = l.get("code").asText();
        assertTrue(code.matches("ZL-[A-Z0-9]{4}-[A-Z0-9]{4}"));
        JsonNode v = ok(null, HttpMethod.GET, "/api/v1/public/letters/" + code.toLowerCase(), null);
        assertEquals("Daniel Lim Wei Jie", v.get("employee").asText());
        assertEquals(0, new BigDecimal("4500").compareTo(bd(v.get("basicSalary"))));
        assertTrue(v.get("ic").asText().startsWith("••"), "the IC is masked on the public page");
        assertTrue(v.get("stillEmployed").asBoolean());
        assertEquals(404, call(null, HttpMethod.GET, "/api/v1/public/letters/ZL-AAAA-BBBB", null).status());

        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(mgr);
        ResponseEntity<String> other = http.exchange("/api/v1/documents/letters/" + l.get("id").asLong() + "/pdf", HttpMethod.GET, new HttpEntity<>(h), String.class);
        assertEquals(403, other.getStatusCode().value(), "someone else's letter");
        // at most five a month
        for (int i = 0; i < 4; i++) call(emp, HttpMethod.POST, "/api/v1/documents/letters", Map.of("kind", "EMPLOYMENT_CONFIRMATION"));
        assertTrue(bad(400, emp, "/api/v1/documents/letters", Map.of("kind", "EMPLOYMENT_CONFIRMATION")).contains("Ask HR"));
    }

    // ------------------------------------------------------------------ inbox

    @Test
    @Order(40)
    void theInboxCountsMatchWhatIsActuallyWaiting() throws Exception {
        JsonNode m = get(mgr, "/api/v1/inbox");
        int pendingOt = get(mgr, "/api/v1/overtime?status=PENDING").size();
        int pendingLeave = 0;
        for (JsonNode l : get(mgr, "/api/v1/leave/requests?status=PENDING")) if (!l.get("employeeName").asText().startsWith("Hafiz")) pendingLeave++;
        int headClaims = get(mgr, "/api/v1/claims?queue=true").size();
        assertEquals(pendingOt, m.at("/counts/~1overtime").asInt());
        assertEquals(pendingLeave, m.at("/counts/~1leave").asInt());
        assertEquals(headClaims, m.at("/counts/~1claims").asInt());

        JsonNode h = get(hr, "/api/v1/inbox");
        JsonNode run = currentRun();
        if (!"LOCKED".equals(run.get("status").asText()) && run.get("openFlags").asInt() > 0)
            assertTrue(h.get("items").toString().contains("payroll flag"));
        // employees never see approval work
        JsonNode e = get(emp, "/api/v1/inbox");
        assertFalse(e.get("counts").has("/leave"));
        assertFalse(e.get("counts").has("/claims"));
        for (JsonNode i : e.get("items")) assertFalse(i.get("href").asText().equals("/payroll"));
    }

    // ------------------------------------------------------------------ fixes from the QA pass

    @Test
    @Order(50)
    void otherRolesGetA403BeforeTheirRequestBodyIsRead() throws Exception {
        for (String t : new String[]{mgr, emp}) {
            assertEquals(403, call(t, HttpMethod.POST, "/api/v1/employees", Map.of()).status());
            assertEquals(403, call(t, HttpMethod.POST, "/api/v1/announcements", Map.of()).status());
            assertEquals(403, call(t, HttpMethod.PATCH, "/api/v1/employees/1/salary", Map.of()).status());
            assertEquals(403, call(t, HttpMethod.POST, "/api/v1/payroll/runs", Map.of()).status());
        }
        // everyone may still mark announcements as read
        for (JsonNode a : get(emp, "/api/v1/announcements")) assertEquals(200, call(emp, HttpMethod.POST, "/api/v1/announcements/" + a.get("id").asLong() + "/read", null).status());
    }

    @Test
    @Order(51)
    void managersOnlyOpenProfilesInTheirOwnDepartment() throws Exception {
        Set<Long> mine = new HashSet<>();
        long colleague = -1;
        for (JsonNode e : get(mgr, "/api/v1/employees")) {
            mine.add(e.get("id").asLong());
            if (!e.get("fullName").asText().startsWith("Hafiz") && !e.get("fullName").asText().startsWith("Daniel")) colleague = e.get("id").asLong();
        }
        int checked = 0;
        for (JsonNode e : get(hr, "/api/v1/employees")) {
            long id = e.get("id").asLong();
            int status = call(mgr, HttpMethod.GET, "/api/v1/employees/" + id, null).status();
            assertEquals(mine.contains(id) ? 200 : 403, status, e.get("fullName").asText());
            checked++;
        }
        assertTrue(checked > 40);
        assertEquals(403, call(emp, HttpMethod.GET, "/api/v1/employees/" + colleague, null).status(), "employees see only themselves");
    }

    @Test
    @Order(52)
    void theSamePersonCannotBeAddedTwice() throws Exception {
        JsonNode existing = get(hr, "/api/v1/employees").get(0);
        long dept = existing.get("departmentId").asLong();
        Map<String, Object> base = new HashMap<>(Map.of("fullName", "QA Person", "email", "qa.person@example.com", "icNo", "990101-14-5531",
                "position", "Clerk", "departmentId", dept, "joinDate", Time.today().toString(), "basicSalary", 2500, "citizen", true));
        ok(hr, HttpMethod.POST, "/api/v1/employees", base);
        Map<String, Object> sameIc = new HashMap<>(base);
        sameIc.put("email", "other@example.com");
        assertTrue(bad(400, hr, "/api/v1/employees", sameIc).contains("already exists"));
        Map<String, Object> sameEmail = new HashMap<>(base);
        sameEmail.put("icNo", "990101-14-5533");
        assertTrue(bad(400, hr, "/api/v1/employees", sameEmail).contains("already used"));
        Map<String, Object> noDept = new HashMap<>(base);
        noDept.put("icNo", "990101-14-5535");
        noDept.put("email", "x@example.com");
        noDept.put("departmentId", 999999);
        assertTrue(bad(400, hr, "/api/v1/employees", noDept).contains("department"));
    }
}
