package my.zentra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import my.zentra.demo.DemoDataService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Boots the whole API against a real PostgreSQL, seeds the demo tenant and walks the main screens
 * as each role. Runs in CI (GitHub Actions has Docker).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"zentra.seed-demo=false", "zentra.demo-reset-key=test-reset-key-123", "zentra.jwt-secret=test-secret-test-secret-test-secret-0123456789"})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiFlowTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    TestRestTemplate http;
    @Autowired
    DemoDataService demo;
    @Autowired
    ObjectMapper json;

    @BeforeAll
    void seed() {
        demo.seedSafely();
    }

    String token(String role) throws Exception {
        ResponseEntity<String> r = http.postForEntity("/api/v1/auth/demo/" + role, null, String.class);
        assertEquals(200, r.getStatusCode().value(), r.getBody());
        return json.readTree(r.getBody()).get("token").asText();
    }

    JsonNode get(String token, String path) throws Exception {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        ResponseEntity<String> r = http.exchange(path, HttpMethod.GET, new HttpEntity<>(h), String.class);
        assertEquals(200, r.getStatusCode().value(), path + " -> " + r.getBody());
        return json.readTree(r.getBody());
    }

    JsonNode send(String token, HttpMethod m, String path, Object body, int expect) throws Exception {
        HttpHeaders h = new HttpHeaders();
        if (token != null) h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> r = http.exchange(path, m, new HttpEntity<>(body == null ? null : json.writeValueAsString(body), h), String.class);
        assertEquals(expect, r.getStatusCode().value(), path + " -> " + r.getBody());
        return r.getBody() == null ? null : json.readTree(r.getBody());
    }

    @Test
    void hrAdminWalksTheProduct() throws Exception {
        String hr = token("HR_ADMIN");
        JsonNode dash = get(hr, "/api/v1/dashboard");
        assertEquals(48, dash.at("/kpi/headcount").asInt());
        assertTrue(dash.get("trend").size() >= 6);

        JsonNode emps = get(hr, "/api/v1/employees");
        assertEquals(48, emps.size());
        get(hr, "/api/v1/employees/" + emps.get(0).get("id").asLong());
        get(hr, "/api/v1/departments");
        get(hr, "/api/v1/settings");

        JsonNode runs = get(hr, "/api/v1/payroll/runs");
        assertEquals(7, runs.size());
        JsonNode draft = runs.get(0);
        assertEquals("CALCULATED", draft.get("status").asText());
        assertTrue(draft.get("openFlags").asInt() > 0, "the current month should have flags to review");
        JsonNode detail = get(hr, "/api/v1/payroll/runs/" + draft.get("id").asLong());
        assertTrue(detail.get("payslips").size() >= 47);

        // locking with open flags is refused
        send(hr, HttpMethod.POST, "/api/v1/payroll/runs/" + draft.get("id").asLong() + "/lock", Map.of(), 400);
        for (JsonNode p : detail.get("payslips")) {
            if (!p.get("acknowledged").asBoolean()) {
                send(hr, HttpMethod.POST, "/api/v1/payroll/runs/" + draft.get("id").asLong() + "/acknowledge",
                        Map.of("payslipId", p.get("id").asLong(), "note", "Checked"), 200);
            }
        }
        JsonNode locked = send(hr, HttpMethod.POST, "/api/v1/payroll/runs/" + draft.get("id").asLong() + "/lock", Map.of(), 200);
        assertEquals("LOCKED", locked.get("status").asText());

        JsonNode slip = get(hr, "/api/v1/payslips/" + detail.get("payslips").get(0).get("id").asLong());
        assertTrue(slip.get("trace").size() >= 11);
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(hr);
        ResponseEntity<byte[]> pdf = http.exchange("/api/v1/payslips/" + slip.at("/payslip/id").asLong() + "/pdf", HttpMethod.GET, new HttpEntity<>(h), byte[].class);
        assertEquals(200, pdf.getStatusCode().value());
        assertTrue(new String(pdf.getBody(), 0, 5).startsWith("%PDF"));

        String code = slip.at("/payslip/verificationCode").asText();
        JsonNode verify = send(null, HttpMethod.GET, "/api/v1/public/verify/" + code, null, 200);
        assertTrue(verify.get("valid").asBoolean());

        get(hr, "/api/v1/reports/statutory?period=" + draft.get("period").asText());
        get(hr, "/api/v1/reports/overview");
        get(hr, "/api/v1/attendance/day");
        get(hr, "/api/v1/leave/requests");
        get(hr, "/api/v1/leave/calendar");
        JsonNode tickets = get(hr, "/api/v1/tickets");
        assertTrue(tickets.size() >= 10);
        get(hr, "/api/v1/tickets/" + tickets.get(0).get("id").asLong());
        get(hr, "/api/v1/audit");
    }

    @Test
    void managerApprovesTeamLeave() throws Exception {
        String mgr = token("MANAGER");
        JsonNode pending = get(mgr, "/api/v1/leave/requests?status=PENDING");
        assertTrue(pending.size() >= 1);
        JsonNode done = send(mgr, HttpMethod.POST, "/api/v1/leave/requests/" + pending.get(0).get("id").asLong() + "/decision",
                Map.of("decision", "APPROVED", "comment", "Enjoy"), 200);
        assertEquals("APPROVED", done.get("status").asText());
        get(mgr, "/api/v1/attendance/day");
        send(mgr, HttpMethod.GET, "/api/v1/dashboard", null, 403);
    }

    @Test
    void employeeSeesOnlyOwnData() throws Exception {
        String me = token("EMPLOYEE");
        JsonNode summary = get(me, "/api/v1/me/summary");
        assertEquals("Daniel Lim Wei Jie", summary.get("name").asText());
        JsonNode slips = get(me, "/api/v1/me/payslips");
        assertTrue(slips.size() >= 6);
        get(me, "/api/v1/leave/balances");
        JsonNode t = send(me, HttpMethod.POST, "/api/v1/tickets", Map.of("categoryId", get(me, "/api/v1/tickets/categories").get(0).get("id").asLong(),
                "subject", "Test ticket", "body", "Please help"), 200);
        assertTrue(t.get("number").asText().startsWith("HD-"));
        send(me, HttpMethod.GET, "/api/v1/payroll/runs", null, 403);
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(me);
        h.setContentType(MediaType.APPLICATION_JSON);
        int clock = http.exchange("/api/v1/attendance/clock", HttpMethod.POST, new HttpEntity<>("{\"location\":\"Test\"}", h), String.class).getStatusCode().value();
        assertTrue(clock == 200 || clock == 400, "clock returned " + clock);
    }

    @Test
    void publicCalculatorAndReset() throws Exception {
        JsonNode calc = send(null, HttpMethod.POST, "/api/v1/public/calculator", Map.of("basic", 4500, "allowance", 300, "month", "2026-01"), 200);
        assertEquals(98.0, calc.at("/result/pcb").asDouble(), 0.001);
        send(null, HttpMethod.POST, "/api/v1/auth/login", Map.of("email", "aina.sofea@teraju.demo", "password", "x"), 401);
        HttpHeaders h = new HttpHeaders();
        h.set("X-Demo-Reset-Key", "wrong");
        assertEquals(403, http.exchange("/api/v1/public/demo/reset", HttpMethod.POST, new HttpEntity<>(h), String.class).getStatusCode().value());
    }
}
