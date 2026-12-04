package my.zentra.inbox;

import my.zentra.calendar.CoverService;
import my.zentra.common.Holidays;
import java.time.LocalDate;

import my.zentra.announce.AnnouncementRepository;
import my.zentra.claims.ClaimController;
import my.zentra.claims.ExpenseClaim;
import my.zentra.claims.ExpenseClaimRepository;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.helpdesk.Ticket;
import my.zentra.helpdesk.TicketRepository;
import my.zentra.leave.LeaveRequest;
import my.zentra.leave.LeaveRequestRepository;
import my.zentra.overtime.OvertimeRepository;
import my.zentra.overtime.OvertimeRequest;
import my.zentra.payroll.PayrollRun;
import my.zentra.payroll.PayrollRunRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * One list of everything waiting for the signed-in person, so nobody has to open each page to find out.
 * Counts are keyed by the page they belong to, for the badges in the navigation.
 */
@RestController
@RequestMapping("/api/v1/inbox")
public class InboxController {
    private final EmployeeRepository employees;
    private final LeaveRequestRepository leave;
    private final OvertimeRepository overtime;
    private final ExpenseClaimRepository claims;
    private final TicketRepository tickets;
    private final PayrollRunRepository runs;
    private final AnnouncementRepository announcements;
    private final JdbcTemplate jdbc;
    private final CoverService cover;

    public InboxController(EmployeeRepository employees, LeaveRequestRepository leave, OvertimeRepository overtime, ExpenseClaimRepository claims,
                           TicketRepository tickets, PayrollRunRepository runs, AnnouncementRepository announcements, JdbcTemplate jdbc,
                           CoverService cover) {
        this.cover = cover;
        this.employees = employees;
        this.leave = leave;
        this.overtime = overtime;
        this.claims = claims;
        this.tickets = tickets;
        this.runs = runs;
        this.announcements = announcements;
        this.jdbc = jdbc;
    }

    /** tone: act (needs a decision), warn (overdue or blocking), info (for your information). */
    public record Item(String key, String tone, String title, String detail, String href, int count, Instant at) {
    }

    @GetMapping
    public Map<String, Object> inbox() {
        AuthUser u = Current.user();
        Long cid = u.companyId();
        Map<Long, Employee> emp = employees.findByCompanyIdOrderByFullNameAsc(cid).stream().collect(Collectors.toMap(e -> e.id, e -> e));
        Long myDept = u.employeeId() == null || emp.get(u.employeeId()) == null ? null : emp.get(u.employeeId()).departmentId;
        Instant now = Instant.now();
        List<Item> items = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();

        boolean approver = u.isHr() || u.isManager();
        java.util.function.Predicate<Long> inScope = id -> u.isHr() || (emp.get(id) != null && Objects.equals(emp.get(id).departmentId, myDept));

        if (approver) {
            // leave
            List<LeaveRequest> pendingLeave = leave.findByCompanyIdOrderByCreatedAtDesc(cid).stream()
                    .filter(l -> "PENDING".equals(l.status) && inScope.test(l.employeeId) && !Objects.equals(l.employeeId, u.employeeId())).toList();
            counts.put("/leave", pendingLeave.size());
            if (!pendingLeave.isEmpty()) {
                LeaveRequest soonest = pendingLeave.stream().min(Comparator.comparing(l -> l.startDate)).orElseThrow();
                // how many of them would take a team below its minimum cover if approved
                LocalDate lo = pendingLeave.stream().map(l -> l.startDate).min(Comparator.naturalOrder()).orElseThrow();
                LocalDate hi = pendingLeave.stream().map(l -> l.endDate).max(Comparator.naturalOrder()).orElseThrow();
                CoverService.Snapshot snap = cover.load(cid, lo, hi);
                long short_ = pendingLeave.stream().filter(l -> {
                    Employee e = emp.get(l.employeeId);
                    if (e == null) return false;
                    List<LocalDate> days = new ArrayList<>();
                    for (LocalDate d = l.startDate; !d.isAfter(l.endDate); d = d.plusDays(1)) if (Holidays.isWorkingDay(d)) days.add(d);
                    CoverService.Check c = days.isEmpty() ? null : cover.ifAway(snap, e.departmentId, e.id, days);
                    return c != null && "SHORT".equals(c.status());
                }).count();
                items.add(new Item("leave", short_ > 0 ? "warn" : "act", pendingLeave.size() + " leave request" + s(pendingLeave.size()) + " to decide",
                        "Earliest starts " + soonest.startDate.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)) + " (" + first(emp, soonest.employeeId) + ")"
                                + (short_ > 0 ? ". " + short_ + " would take a team below its minimum cover" : ""),
                        "/leave", pendingLeave.size(), soonest.createdAt));
            }

            // overtime: the manager decides; HR only sees what has waited more than three days
            List<OvertimeRequest> pendingOt = overtime.findByCompanyIdAndStatus(cid, "PENDING").stream()
                    .filter(o -> inScope.test(o.employeeId) && !Objects.equals(o.employeeId, u.employeeId())).toList();
            List<OvertimeRequest> otForMe = u.isHr() ? pendingOt.stream().filter(o -> o.createdAt.isBefore(now.minus(Duration.ofDays(3)))).toList() : pendingOt;
            counts.put("/overtime", otForMe.size());
            if (!otForMe.isEmpty()) {
                double hours = otForMe.stream().mapToDouble(o -> o.hours.doubleValue()).sum();
                items.add(new Item("overtime", u.isHr() ? "warn" : "act",
                        otForMe.size() + " overtime request" + s(otForMe.size()) + (u.isHr() ? " waiting more than 3 days" : " to approve"),
                        trim(hours) + " hours from " + names(emp, otForMe.stream().map(o -> o.employeeId).toList()), "/overtime", otForMe.size(),
                        otForMe.stream().map(o -> o.createdAt).min(Comparator.naturalOrder()).orElse(now)));
            }

            // claims waiting for this approver
            List<ExpenseClaim> claimsForMe = claims.findByCompanyIdOrderByCreatedAtDesc(cid).stream()
                    .filter(c -> ClaimController.waitingFor(u, c, emp))
                    .filter(c -> !u.isHr() || "PENDING_HR".equals(c.status) || c.createdAt.isBefore(now.minus(Duration.ofDays(5))))
                    .toList();
            counts.put("/claims", claimsForMe.size());
            if (!claimsForMe.isEmpty()) {
                double total = claimsForMe.stream().mapToDouble(c -> c.amount.doubleValue()).sum();
                items.add(new Item("claims", "act", claimsForMe.size() + " expense claim" + s(claimsForMe.size()) + " to check",
                        String.format(Locale.ENGLISH, "RM%,.2f in total, from %s", total, names(emp, claimsForMe.stream().map(c -> c.employeeId).toList())),
                        "/claims", claimsForMe.size(), claimsForMe.stream().map(c -> c.createdAt).min(Comparator.naturalOrder()).orElse(now)));
            }
        }

        if (u.isHr()) {
            // payroll for this month
            YearMonth m = Time.thisMonth();
            Optional<PayrollRun> run = runs.findByCompanyIdAndPeriod(cid, m.toString());
            String month = m.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH));
            if (run.isEmpty()) {
                items.add(new Item("payroll-create", "act", "Start " + month + " payroll", "No run exists for " + m + " yet.", "/payroll", 1, now));
                counts.put("/payroll", 1);
            } else if (!"LOCKED".equals(run.get().status)) {
                PayrollRun r = run.get();
                int n = 0;
                if (r.openFlags > 0) {
                    items.add(new Item("payroll-flags", "act", "Review " + r.openFlags + " payroll flag" + s(r.openFlags) + " for " + month,
                            "Pay day is " + r.payDate.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) + ". Every flag must be reviewed before the run can be locked.",
                            "/payroll/" + r.id, r.openFlags, now));
                    n += r.openFlags;
                }
                long late = overtime.findByCompanyIdAndStatus(cid, "APPROVED").stream().filter(o -> o.paidPeriod == null && !o.workDate.isAfter(m.atEndOfMonth())).count()
                        + claims.findByCompanyIdAndStatus(cid, "APPROVED").stream().filter(c -> c.paidPeriod == null && !c.expenseDate.isAfter(m.atEndOfMonth())).count();
                if (late > 0) {
                    items.add(new Item("payroll-stale", "warn", late + " approved overtime or claim item" + s((int) late) + " not in the " + month + " draft",
                            "They were approved after the last calculation. Recalculate the run to include them.", "/payroll/" + r.id, (int) late, now));
                    n += (int) late;
                }
                counts.put("/payroll", n);
            }

            // helpdesk: same definition of "past SLA" as the helpdesk page and the overview
            List<Ticket> open = tickets.findByCompanyIdOrderByCreatedAtDesc(cid).stream()
                    .filter(t -> !"RESOLVED".equals(t.status) && !"CLOSED".equals(t.status)).toList();
            List<Ticket> breached = open.stream().filter(t -> t.slaDueAt != null && t.slaDueAt.isBefore(now)).toList();
            List<Ticket> unassigned = open.stream().filter(t -> t.assigneeUserId == null && !"WAITING".equals(t.status)).toList();
            Set<Long> needHr = new HashSet<>();
            breached.forEach(t -> needHr.add(t.id));
            unassigned.forEach(t -> needHr.add(t.id));
            counts.put("/helpdesk", needHr.size());
            if (!breached.isEmpty()) items.add(new Item("helpdesk-sla", "warn", breached.size() + " ticket" + s(breached.size()) + " past the response time",
                    "Reply or reassign them to bring them back on track.", "/helpdesk", breached.size(), now));
            if (!unassigned.isEmpty()) items.add(new Item("helpdesk-new", "act", unassigned.size() + " ticket" + s(unassigned.size()) + " with nobody assigned",
                    "Pick them up or assign them.", "/helpdesk", unassigned.size(), now));

            // probation reviews due in the next two weeks (three months after joining)
            for (Employee e : emp.values()) {
                if (!"PROBATION".equals(e.status)) continue;
                var due = e.joinDate.plusMonths(3);
                if (due.isAfter(Time.today().plusDays(14))) continue;
                items.add(new Item("probation-" + e.id, due.isBefore(Time.today()) ? "warn" : "act", "Probation review for " + e.fullName,
                        (due.isBefore(Time.today()) ? "Was due " : "Due ") + due.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) + ". Confirm or extend it on their profile.",
                        "/employees/" + e.id, 1, now));
                counts.merge("/employees", 1, Integer::sum);
            }

            // Form EA season
            int mo = Time.today().getMonthValue();
            if (mo == 12 || mo <= 2) {
                int year = mo == 12 ? Time.today().getYear() : Time.today().getYear() - 1;
                items.add(new Item("ea", "info", "Form EA " + year + " is due to staff by 28 February " + (year + 1),
                        mo == 12 ? "Drafts are ready now; they become final when December payroll is locked." : "Check that everyone's form is final.",
                        "/documents", 0, now));
            }
        }

        // for everyone: what is waiting for me personally
        if (u.employeeId() != null) {
            Long me = u.employeeId();
            Set<Long> read = new HashSet<>(jdbc.queryForList("select announcement_id from announcement_reads where employee_id = ?", Long.class, me));
            var unreadAck = announcements.findByCompanyIdOrderByPinnedDescCreatedAtDesc(cid).stream().filter(a -> a.requiresAck && !read.contains(a.id)).toList();
            long unread = announcements.findByCompanyIdOrderByPinnedDescCreatedAtDesc(cid).stream().filter(a -> !read.contains(a.id)).count();
            counts.put("/announcements", (int) unread);
            for (var a : unreadAck) items.add(new Item("ann-" + a.id, "act", "Read and acknowledge: " + a.title, "HR asked everyone to confirm they have read this.",
                    "/announcements", 1, a.createdAt));

            List<Ticket> waiting = tickets.findByRequesterEmployeeIdOrderByCreatedAtDesc(me).stream().filter(t -> "WAITING".equals(t.status)).toList();
            counts.put("/me/tickets", waiting.size());
            for (Ticket t : waiting) items.add(new Item("ticket-" + t.id, "act", "HR replied: " + t.subject, "They are waiting for your answer.", "/me/tickets", 1, t.updatedAt));

            Instant week = now.minus(Duration.ofDays(7));
            for (ExpenseClaim c : claims.findByEmployeeIdOrderByExpenseDateDescIdDesc(me)) {
                if ("REJECTED".equals(c.status) && (c.hrAt != null ? c.hrAt : c.managerAt != null ? c.managerAt : c.createdAt).isAfter(week)) {
                    items.add(new Item("claim-" + c.id, "warn", String.format(Locale.ENGLISH, "Claim of RM%,.2f was not approved", c.amount.doubleValue()),
                            c.comment == null ? "" : c.comment, "/me/claims", 0, c.hrAt != null ? c.hrAt : c.managerAt));
                }
            }
            for (OvertimeRequest o : overtime.findByEmployeeIdOrderByWorkDateDescIdDesc(me)) {
                if ("REJECTED".equals(o.status) && o.decidedAt != null && o.decidedAt.isAfter(week)) {
                    items.add(new Item("ot-" + o.id, "warn", "Overtime on " + o.workDate + " was not approved", o.comment == null ? "" : o.comment, "/me/overtime", 0, o.decidedAt));
                }
            }
            for (LeaveRequest l : leave.findByEmployeeIdOrderByStartDateDesc(me)) {
                if (l.decidedAt != null && l.decidedAt.isAfter(week) && !"CANCELLED".equals(l.status)) {
                    boolean ok = "APPROVED".equals(l.status);
                    items.add(new Item("leave-" + l.id, ok ? "info" : "warn", "Leave " + l.startDate + (l.endDate.equals(l.startDate) ? "" : " to " + l.endDate) + (ok ? " approved" : " not approved"),
                            ok ? "By " + l.approverName : (l.comment == null ? "" : l.comment), "/me/leave", 0, l.decidedAt));
                }
            }
        }

        int total = (int) items.stream().filter(i -> !"info".equals(i.tone())).count();
        items.sort(Comparator.comparing((Item i) -> switch (i.tone()) {
            case "warn" -> 0;
            case "act" -> 1;
            default -> 2;
        }).thenComparing(Item::at, Comparator.nullsLast(Comparator.reverseOrder())));
        return Map.of("total", total, "counts", counts, "items", items);
    }

    static String s(int n) {
        return n == 1 ? "" : "s";
    }

    static String trim(double h) {
        return h == Math.floor(h) ? String.valueOf((long) h) : String.valueOf(h);
    }

    static String first(Map<Long, Employee> emp, Long id) {
        Employee e = emp.get(id);
        return e == null ? "" : e.fullName.replaceAll("\\s+(binti|bin|a/p|a/l)\\s+.*", "");
    }

    static String names(Map<Long, Employee> emp, List<Long> ids) {
        List<String> distinct = ids.stream().distinct().map(id -> first(emp, id)).toList();
        if (distinct.size() <= 2) return String.join(" and ", distinct);
        return distinct.get(0) + ", " + distinct.get(1) + " and " + (distinct.size() - 2) + " more";
    }
}
