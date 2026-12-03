package my.zentra.announce;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

/**
 * Announcements replace the company WhatsApp group: posts do not get buried, and for policies that staff must read
 * HR can see exactly who has not acknowledged them yet.
 */
@RestController
@RequestMapping("/api/v1/announcements")
@Validated
public class AnnouncementController {
    private final AnnouncementRepository repo;
    private final EmployeeRepository employees;
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public AnnouncementController(AnnouncementRepository repo, EmployeeRepository employees, JdbcTemplate jdbc, AuditService audit) {
        this.repo = repo;
        this.employees = employees;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public record AnnouncementDto(Long id, String title, String body, String authorName, boolean requiresAck, boolean pinned, Instant createdAt,
                                  boolean read, Instant readAt, Integer readCount, Integer audience) {
    }

    public record Reader(Long employeeId, String name, String department, Instant readAt) {
    }

    @GetMapping
    public List<AnnouncementDto> list() {
        AuthUser u = Current.user();
        Map<Long, Instant> mine = readsBy(u.employeeId());
        Map<Long, Integer> counts = new HashMap<>();
        int audience = 0;
        if (u.isHr()) {
            jdbc.query("select r.announcement_id, count(*) from announcement_reads r join announcements a on a.id = r.announcement_id where a.company_id = ? group by 1",
                    rs -> {
                        counts.put(rs.getLong(1), rs.getInt(2));
                    }, u.companyId());
            audience = activeStaff(u.companyId()).size();
        }
        List<AnnouncementDto> out = new ArrayList<>();
        for (Announcement a : repo.findByCompanyIdOrderByPinnedDescCreatedAtDesc(u.companyId())) {
            out.add(new AnnouncementDto(a.id, a.title, a.body, a.authorName, a.requiresAck, a.pinned, a.createdAt, mine.containsKey(a.id), mine.get(a.id),
                    u.isHr() ? counts.getOrDefault(a.id, 0) : null, u.isHr() ? audience : null));
        }
        return out;
    }

    /** Who has and has not read a post (HR only). */
    @GetMapping("/{id}/readers")
    public Map<String, Object> readers(@PathVariable Long id) {
        AuthUser u = Current.user();
        if (!u.isHr()) throw ApiException.forbidden();
        Announcement a = find(u, id);
        Map<Long, Instant> reads = new HashMap<>();
        jdbc.query("select employee_id, read_at from announcement_reads where announcement_id = ?",
                rs -> {
                    reads.put(rs.getLong(1), rs.getTimestamp(2).toInstant());
                }, a.id);
        Map<Long, String> depts = new HashMap<>();
        jdbc.query("select id, name from departments where company_id = ?", rs -> {
            depts.put(rs.getLong(1), rs.getString(2));
        }, u.companyId());
        List<Reader> read = new ArrayList<>(), notRead = new ArrayList<>();
        for (Employee e : activeStaff(u.companyId())) {
            Reader r = new Reader(e.id, e.fullName, depts.get(e.departmentId), reads.get(e.id));
            (r.readAt() == null ? notRead : read).add(r);
        }
        read.sort(Comparator.comparing(Reader::readAt));
        return Map.of("read", read, "notRead", notRead);
    }

    public record PostRequest(@NotBlank @Size(max = 160) String title, @NotBlank @Size(max = 4000) String body, Boolean requiresAck, Boolean pinned) {
    }

    @PostMapping
    @Transactional
    public AnnouncementDto post(@RequestBody @Validated PostRequest body) {
        AuthUser u = Current.user();
        if (!u.isHr()) throw ApiException.forbidden();
        Announcement a = new Announcement();
        a.companyId = u.companyId();
        a.title = body.title().trim();
        a.body = body.body().trim();
        a.authorName = u.name();
        a.requiresAck = Boolean.TRUE.equals(body.requiresAck());
        a.pinned = Boolean.TRUE.equals(body.pinned());
        repo.save(a);
        audit.log(u.companyId(), "CREATE", "Announcement", a.title + (a.requiresAck ? " (must acknowledge)" : ""));
        return new AnnouncementDto(a.id, a.title, a.body, a.authorName, a.requiresAck, a.pinned, a.createdAt, false, null, 0, activeStaff(u.companyId()).size());
    }

    /** Marks a post as read; for posts that need it, this is the employee's acknowledgement. */
    @PostMapping("/{id}/read")
    @Transactional
    public Map<String, Object> read(@PathVariable Long id) {
        AuthUser u = Current.user();
        Announcement a = find(u, id);
        if (u.employeeId() == null) return Map.of("ok", true);
        int n = jdbc.update("insert into announcement_reads (announcement_id, employee_id) values (?, ?) on conflict do nothing", a.id, u.employeeId());
        if (n > 0 && a.requiresAck) audit.log(u.companyId(), "ACKNOWLEDGE", "Announcement", a.title + " by " + u.name());
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    @Transactional
    public Map<String, Object> delete(@PathVariable Long id) {
        AuthUser u = Current.user();
        if (!u.isHr()) throw ApiException.forbidden();
        Announcement a = find(u, id);
        repo.delete(a);
        audit.log(u.companyId(), "DELETE", "Announcement", a.title);
        return Map.of("ok", true);
    }

    Announcement find(AuthUser u, Long id) {
        return repo.findById(id).filter(a -> a.companyId.equals(u.companyId())).orElseThrow(() -> ApiException.notFound("Announcement"));
    }

    Map<Long, Instant> readsBy(Long employeeId) {
        Map<Long, Instant> m = new HashMap<>();
        if (employeeId == null) return m;
        jdbc.query("select announcement_id, read_at from announcement_reads where employee_id = ?", rs -> {
            m.put(rs.getLong(1), rs.getTimestamp(2).toInstant());
        }, employeeId);
        return m;
    }

    List<Employee> activeStaff(Long companyId) {
        return employees.findByCompanyIdAndStatusNot(companyId, "RESIGNED");
    }
}
