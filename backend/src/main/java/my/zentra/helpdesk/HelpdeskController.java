package my.zentra.helpdesk;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import my.zentra.audit.AuditService;
import my.zentra.auth.AppUser;
import my.zentra.auth.AppUserRepository;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/tickets")
@Validated
public class HelpdeskController {
    private final TicketRepository tickets;
    private final TicketMessageRepository messages;
    private final TicketCategoryRepository categories;
    private final EmployeeRepository employees;
    private final AppUserRepository users;
    private final AuditService audit;

    public HelpdeskController(TicketRepository tickets, TicketMessageRepository messages, TicketCategoryRepository categories,
                              EmployeeRepository employees, AppUserRepository users, AuditService audit) {
        this.tickets = tickets;
        this.messages = messages;
        this.categories = categories;
        this.employees = employees;
        this.users = users;
        this.audit = audit;
    }

    public record TicketDto(Long id, String number, String subject, String priority, String status, Long categoryId, String category,
                            Long requesterEmployeeId, String requesterName, Long assigneeUserId, String assigneeName,
                            Instant slaDueAt, String slaState, Instant firstResponseAt, Instant resolvedAt,
                            String linkedType, Long linkedId, Instant createdAt, Instant updatedAt, int messageCount) {
    }

    public record MessageDto(Long id, String authorName, String authorRole, String body, boolean internal, Instant createdAt) {
    }

    @GetMapping("/categories")
    public List<TicketCategory> categories() {
        return categories.findByCompanyIdOrderByIdAsc(Current.user().companyId());
    }

    @GetMapping
    public List<TicketDto> list(@RequestParam(required = false) String queue) {
        AuthUser u = Current.user();
        String q = queue == null ? "all" : queue;
        List<Ticket> all = u.isHr() && !"requested".equals(q) ? tickets.findByCompanyIdOrderByCreatedAtDesc(u.companyId())
                : u.employeeId() == null ? List.of() : tickets.findByRequesterEmployeeIdOrderByCreatedAtDesc(u.employeeId());
        return all.stream().filter(t -> switch (q) {
            case "mine" -> Objects.equals(t.assigneeUserId, u.userId());
            case "unassigned" -> t.assigneeUserId == null && isOpen(t);
            case "breaching" -> isOpen(t) && t.slaDueAt.isBefore(Instant.now().plusSeconds(4 * 3600));
            case "open" -> isOpen(t);
            case "closed" -> !isOpen(t);
            default -> true;
        }).map(t -> dto(t, ctx(u.companyId()))).toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable Long id) {
        AuthUser u = Current.user();
        Ticket t = visible(u, id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ticket", dto(t, ctx(u.companyId())));
        out.put("messages", messages.findByTicketIdOrderByCreatedAtAsc(t.id).stream()
                .filter(m -> u.isHr() || !m.internal)
                .map(m -> new MessageDto(m.id, m.authorName, m.authorRole, m.body, m.internal, m.createdAt)).toList());
        if (u.isHr()) {
            out.put("agents", users.findByCompanyIdAndRole(u.companyId(), "HR_ADMIN").stream()
                    .map(a -> Map.of("id", a.id, "name", a.displayName)).toList());
        }
        return out;
    }

    public record CreateTicket(@NotNull Long categoryId, @NotBlank @Size(max = 160) String subject, @NotBlank @Size(max = 4000) String body,
                               String priority, String linkedType, Long linkedId) {
    }

    @PostMapping
    @Transactional
    public TicketDto create(@RequestBody @Validated CreateTicket body) {
        AuthUser u = Current.user();
        if (u.employeeId() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        TicketCategory c = categories.findById(body.categoryId()).filter(x -> x.companyId.equals(u.companyId()))
                .orElseThrow(() -> ApiException.notFound("Category"));
        Ticket t = new Ticket();
        t.companyId = u.companyId();
        t.number = "HD-" + (1001 + tickets.countByCompanyId(u.companyId()));
        t.requesterEmployeeId = u.employeeId();
        t.categoryId = c.id;
        t.subject = body.subject().trim();
        t.priority = "HIGH".equalsIgnoreCase(body.priority()) ? "HIGH" : "LOW".equalsIgnoreCase(body.priority()) ? "LOW" : "NORMAL";
        t.status = "OPEN";
        int hours = "HIGH".equals(t.priority) ? Math.max(1, c.slaHours / 2) : c.slaHours;
        t.slaDueAt = Time.addWorkingHours(Instant.now(), hours);
        t.linkedType = body.linkedType();
        t.linkedId = body.linkedId();
        tickets.save(t);
        TicketMessage m = new TicketMessage();
        m.companyId = u.companyId();
        m.ticketId = t.id;
        m.authorName = u.name();
        m.authorRole = u.role();
        m.body = body.body().trim();
        messages.save(m);
        audit.log(u.companyId(), "CREATE", "Ticket " + t.number, t.subject);
        return dto(t, ctx(u.companyId()));
    }

    public record Reply(@NotBlank @Size(max = 4000) String body, Boolean internal) {
    }

    @PostMapping("/{id}/messages")
    @Transactional
    public MessageDto reply(@PathVariable Long id, @RequestBody @Validated Reply body) {
        AuthUser u = Current.user();
        Ticket t = visible(u, id);
        boolean internal = u.isHr() && Boolean.TRUE.equals(body.internal());
        TicketMessage m = new TicketMessage();
        m.companyId = u.companyId();
        m.ticketId = t.id;
        m.authorName = u.name();
        m.authorRole = u.role();
        m.body = body.body().trim();
        m.internal = internal;
        messages.save(m);
        if (u.isHr() && !internal && t.firstResponseAt == null) t.firstResponseAt = Instant.now();
        if (u.isHr() && !internal && "OPEN".equals(t.status)) t.status = "WAITING";
        if (!u.isHr() && ("WAITING".equals(t.status) || "RESOLVED".equals(t.status))) {
            t.status = "OPEN";
            t.resolvedAt = null;
        }
        t.updatedAt = Instant.now();
        tickets.save(t);
        return new MessageDto(m.id, m.authorName, m.authorRole, m.body, m.internal, m.createdAt);
    }

    public record Patch(String status, Long assigneeUserId, String priority) {
    }

    @PatchMapping("/{id}")
    @Transactional
    public TicketDto patch(@PathVariable Long id, @RequestBody Patch body) {
        AuthUser u = Current.user();
        Ticket t = visible(u, id);
        if (!u.isHr()) {
            if ("CLOSED".equals(body.status())) {
                t.status = "CLOSED";
                t.resolvedAt = t.resolvedAt == null ? Instant.now() : t.resolvedAt;
            } else throw ApiException.forbidden();
        } else {
            if (body.status() != null) {
                Set<String> ok = Set.of("OPEN", "IN_PROGRESS", "WAITING", "RESOLVED", "CLOSED");
                if (!ok.contains(body.status())) throw ApiException.bad("Unknown status " + body.status() + ".");
                t.status = body.status();
                if ("RESOLVED".equals(t.status) || "CLOSED".equals(t.status)) t.resolvedAt = Instant.now();
                else t.resolvedAt = null;
                if (t.firstResponseAt == null && !"OPEN".equals(t.status)) t.firstResponseAt = Instant.now();
            }
            if (body.assigneeUserId() != null) {
                AppUser a = users.findById(body.assigneeUserId()).filter(x -> x.companyId.equals(u.companyId()))
                        .orElseThrow(() -> ApiException.notFound("Agent"));
                t.assigneeUserId = a.id;
                if ("OPEN".equals(t.status)) t.status = "IN_PROGRESS";
            }
            if (body.priority() != null) t.priority = body.priority();
        }
        t.updatedAt = Instant.now();
        tickets.save(t);
        audit.log(u.companyId(), "UPDATE", "Ticket " + t.number, "Status " + t.status + (t.assigneeUserId == null ? "" : ", assigned"));
        return dto(t, ctx(u.companyId()));
    }

    private Ticket visible(AuthUser u, Long id) {
        Ticket t = tickets.findByIdAndCompanyId(id, u.companyId()).orElseThrow(() -> ApiException.notFound("Ticket"));
        if (!u.isHr() && !Objects.equals(t.requesterEmployeeId, u.employeeId())) throw ApiException.forbidden();
        return t;
    }

    static boolean isOpen(Ticket t) {
        return !"RESOLVED".equals(t.status) && !"CLOSED".equals(t.status);
    }

    record Ctx(Map<Long, String> employees, Map<Long, String> users, Map<Long, String> categories, Map<Long, Long> counts) {
    }

    Ctx ctx(Long cid) {
        Map<Long, String> e = employees.findByCompanyIdOrderByFullNameAsc(cid).stream().collect(Collectors.toMap(x -> x.id, x -> x.fullName));
        Map<Long, String> us = new HashMap<>();
        users.findByCompanyIdAndRole(cid, "HR_ADMIN").forEach(a -> us.put(a.id, a.displayName));
        Map<Long, String> c = categories.findByCompanyIdOrderByIdAsc(cid).stream().collect(Collectors.toMap(x -> x.id, x -> x.name));
        return new Ctx(e, us, c, Map.of());
    }

    TicketDto dto(Ticket t, Ctx c) {
        String sla;
        if (!isOpen(t)) sla = t.resolvedAt != null && t.resolvedAt.isAfter(t.slaDueAt) ? "MISSED" : "MET";
        else if (t.slaDueAt.isBefore(Instant.now())) sla = "BREACHED";
        else if (t.slaDueAt.isBefore(Instant.now().plusSeconds(4 * 3600))) sla = "AT_RISK";
        else sla = "ON_TRACK";
        int count = messages.findByTicketIdOrderByCreatedAtAsc(t.id).size();
        return new TicketDto(t.id, t.number, t.subject, t.priority, t.status, t.categoryId, c.categories().getOrDefault(t.categoryId, ""),
                t.requesterEmployeeId, c.employees().getOrDefault(t.requesterEmployeeId, ""), t.assigneeUserId,
                t.assigneeUserId == null ? null : c.users().get(t.assigneeUserId), t.slaDueAt, sla, t.firstResponseAt, t.resolvedAt,
                t.linkedType, t.linkedId, t.createdAt, t.updatedAt, count);
    }
}
