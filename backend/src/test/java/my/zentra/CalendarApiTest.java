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
import java.time.YearMonth;
import java.util.*;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;

/** The calendar, break planner, leave preview and cover checks, through the HTTP API for each role. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"zentra.seed-demo=false", "zentra.jwt-secret=test-secret-test-secret-test-secret-0123456789"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CalendarApiTest {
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

    String token(String role) throws Exception {
        ResponseEntity<String> r = http.postForEntity("/api/v1/auth/demo/" + role, null, String.class);
        return json.readTree(r.getBody()).get("token").asText();
    }

    ResponseEntity<String> raw(String token, HttpMethod m, String path, Object body) throws Exception {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(path, m, new HttpEntity<>(body == null ? null : json.writeValueAsString(body), h), String.class);
    }

    JsonNode get(String token, String path) throws Exception {
        ResponseEntity<String> r = raw(token, HttpMethod.GET, path, null);
        assertEquals(200, r.getStatusCode().value(), path + " -> " + r.getBody());
        return json.readTree(r.getBody());
    }

    static List<JsonNode> list(JsonNode n) {
        return StreamSupport.stream(n.spliterator(), false).toList();
    }

    static Set<String> kinds(JsonNode view) {
        Set<String> k = new HashSet<>();
        view.get("events").forEach(e -> k.add(e.get("kind").asText()));
        return k;
    }

    String twoMonths() {
        YearMonth m = Time.thisMonth();
        return "?from=" + m.atDay(1) + "&to=" + m.plusMonths(1).atEndOfMonth();
    }

    @Test
    @Order(1)
    void hrSeesTheWholeCompanyWithMoneyDates() throws Exception {
        JsonNode v = get(hr, "/api/v1/calendar" + twoMonths());
        assertEquals("company", v.get("scope").asText());
        Set<String> k = kinds(v);
        assertTrue(k.containsAll(Set.of("PAYDAY", "STATUTORY", "LEAVE")), k.toString());
        Set<String> depts = new HashSet<>();
        v.get("cover").forEach(c -> depts.add(c.get("department").asText()));
        assertEquals(5, depts.size(), "cover for every department");
        for (JsonNode c : v.get("cover")) {
            assertEquals((int) Math.ceil(c.get("headcount").asInt() * c.get("minCoverPct").asInt() / 100.0), c.get("minOnDuty").asInt());
        }
        JsonNode stat = list(v.get("events")).stream().filter(e -> e.get("kind").asText().equals("STATUTORY")).findFirst().orElseThrow();
        assertEquals(15, Integer.parseInt(stat.get("date").asText().substring(8)), "statutory payments are due on the 15th");
        assertTrue(stat.get("detail").asText().contains("EPF RM"));
        assertTrue(stat.get("href").asText().startsWith("/reports/statutory?period="));
    }

    @Test
    @Order(2)
    void anEmployeeSeesTheirTeamWithoutLeaveTypesOrPayrollAmounts() throws Exception {
        JsonNode v = get(emp, "/api/v1/calendar" + twoMonths());
        assertEquals("personal", v.get("scope").asText());
        Set<String> k = kinds(v);
        assertFalse(k.contains("STATUTORY"));
        assertFalse(k.contains("MILESTONE"));
        assertFalse(k.contains("HELPDESK"));
        for (JsonNode e : v.get("events")) {
            if (!e.get("kind").asText().equals("LEAVE") || e.get("mine").asBoolean()) continue;
            assertTrue(e.get("title").asText().matches(".* away( \\(pending\\))?"), "colleague leave shows no type: " + e.get("title"));
            assertTrue(e.get("href").isNull(), "and no link into someone else's leave");
        }
        Set<String> depts = new HashSet<>();
        v.get("cover").forEach(c -> depts.add(c.get("department").asText()));
        assertEquals(Set.of("Operations"), depts);
    }

    @Test
    @Order(3)
    void aManagerSeesOnlyTheirDepartment() throws Exception {
        JsonNode v = get(mgr, "/api/v1/calendar" + twoMonths());
        assertEquals("department", v.get("scope").asText());
        assertFalse(kinds(v).contains("STATUTORY"));
        JsonNode people = get(mgr, "/api/v1/employees");
        Set<String> mine = new HashSet<>();
        people.forEach(p -> mine.add(p.get("fullName").asText().replaceAll("(?i)\\s+(binti|bin|a/p|a/l)\\s+.*", "")));
        for (JsonNode e : v.get("events")) {
            if (!e.get("kind").asText().equals("LEAVE")) continue;
            String who = e.get("title").asText().replaceAll(":.*", "");
            assertTrue(who.equals("You") || mine.contains(who), who + " is not in the manager's department");
        }
    }

    @Test
    @Order(4)
    void thePreviewDoesNotCountAPublicHoliday() throws Exception {
        long al = list(get(emp, "/api/v1/leave/types")).stream().filter(t -> t.get("code").asText().equals("AL")).findFirst().orElseThrow().get("id").asLong();
        // Thursday 21 to Monday 25 January 2027: Friday is Thaipusam, then the weekend
        JsonNode p = get(emp, "/api/v1/calendar/preview?start=2027-01-21&end=2027-01-25&leaveTypeId=" + al);
        assertEquals(0, new BigDecimal("2").compareTo(new BigDecimal(p.get("workingDays").asText())));
        assertEquals("Thaipusam", p.get("holidays").get(0).get("name").asText());
        assertEquals(5, p.get("daysInARow").asInt());
        assertNotNull(p.get("cover"));
        // and the request itself is charged the same 2 days
        JsonNode l = json.readTree(raw(emp, HttpMethod.POST, "/api/v1/leave/requests",
                Map.of("leaveTypeId", al, "startDate", "2027-01-21", "endDate", "2027-01-25", "reason", "Thaipusam break")).getBody());
        assertEquals(0, new BigDecimal("2").compareTo(new BigDecimal(l.get("days").asText())), l.toString());
        raw(emp, HttpMethod.POST, "/api/v1/leave/requests/" + l.get("id").asLong() + "/cancel", null);
    }

    @Test
    @Order(5)
    void thePlannerSuggestsBreaksWithCoverAndAnApplyLink() throws Exception {
        JsonNode p = get(emp, "/api/v1/calendar/plan?days=4&months=6");
        assertEquals("Operations", p.get("department").asText());
        assertTrue(p.get("groups").size() > 0);
        for (JsonNode g : p.get("groups")) {
            for (JsonNode o : g.get("options")) {
                assertTrue(o.get("daysOff").asInt() >= o.get("leaveDays").asInt() + 2);
                assertTrue(Set.of("OK", "AT_MIN", "SHORT").contains(o.get("cover").asText()));
                assertTrue(o.get("applyHref").asText().startsWith("/me/leave?type="));
            }
        }
        assertEquals(400, raw(emp, HttpMethod.GET, "/api/v1/calendar/plan?days=9", null).getStatusCode().value());
    }

    @Test
    @Order(6)
    void approversSeeTheCoverImpactOfPendingLeaveAndOthersDoNot() throws Exception {
        List<JsonNode> pending = list(get(mgr, "/api/v1/leave/requests?status=PENDING"));
        assertFalse(pending.isEmpty());
        String ids = String.join(",", pending.stream().map(l -> l.get("id").asText()).toList());
        JsonNode impact = get(mgr, "/api/v1/calendar/impact?ids=" + ids);
        assertTrue(impact.size() > 0);
        impact.fields().forEachRemaining(e -> assertTrue(Set.of("OK", "AT_MIN", "SHORT").contains(e.getValue().get("status").asText())));
        // the demo's crowded bridge day: four already approved, so a fifth takes Operations below its minimum
        pending.stream().filter(l -> l.get("reason").asText().startsWith("Long weekend")).findFirst()
                .ifPresent(l -> assertEquals("SHORT", impact.get(l.get("id").asText()).get("status").asText()));
        assertEquals(403, raw(emp, HttpMethod.GET, "/api/v1/calendar/impact?ids=" + ids, null).getStatusCode().value());
    }

    @Test
    @Order(7)
    void onlyHrChangesMinimumCover() throws Exception {
        long id = get(hr, "/api/v1/departments").get(0).get("id").asLong();
        assertEquals(403, raw(mgr, HttpMethod.PATCH, "/api/v1/departments/" + id + "/cover", Map.of("minCoverPct", 10)).getStatusCode().value());
        assertEquals(400, raw(hr, HttpMethod.PATCH, "/api/v1/departments/" + id + "/cover", Map.of("minCoverPct", 120)).getStatusCode().value());
        ResponseEntity<String> ok = raw(hr, HttpMethod.PATCH, "/api/v1/departments/" + id + "/cover", Map.of("minCoverPct", 70));
        assertEquals(200, ok.getStatusCode().value(), ok.getBody());
        assertEquals(70, json.readTree(ok.getBody()).get("minCoverPct").asInt());
    }

    @Test
    @Order(8)
    void exportsAnICalendarFileAndRejectsHugeRanges() throws Exception {
        ResponseEntity<String> r = raw(emp, HttpMethod.GET, "/api/v1/calendar/ics" + twoMonths(), null);
        assertEquals(200, r.getStatusCode().value());
        assertTrue(r.getHeaders().getContentType().toString().startsWith("text/calendar"));
        assertTrue(r.getBody().startsWith("BEGIN:VCALENDAR"));
        assertTrue(r.getBody().contains("BEGIN:VEVENT"));
        for (String line : r.getBody().split("\r\n")) assertTrue(line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 75, "line too long: " + line);
        assertEquals(400, raw(hr, HttpMethod.GET, "/api/v1/calendar?from=2027-01-01&to=2027-12-31", null).getStatusCode().value());
    }
}
