package my.zentra.calendar;

import my.zentra.announce.Announcement;
import my.zentra.announce.AnnouncementRepository;
import my.zentra.common.ApiException;
import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import my.zentra.common.Holidays;
import my.zentra.common.Time;
import my.zentra.company.Company;
import my.zentra.company.CompanyRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.helpdesk.Ticket;
import my.zentra.helpdesk.TicketRepository;
import my.zentra.leave.LeaveController;
import my.zentra.leave.LeaveRequest;
import my.zentra.leave.LeaveRequestRepository;
import my.zentra.leave.LeaveType;
import my.zentra.leave.LeaveTypeRepository;
import my.zentra.overtime.OvertimeRepository;
import my.zentra.overtime.OvertimeRequest;
import my.zentra.payroll.PayrollRun;
import my.zentra.payroll.PayrollRunRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * One calendar for everything with a date in ZENTRA: public holidays, leave, overtime, pay day, statutory payment
 * deadlines, service milestones, helpdesk deadlines and announcements, each linking back to the page where it is
 * handled. What a user sees follows the same rules as the rest of the system: HR sees the company, a manager sees their
 * department, an employee sees their own items and who in their team is away (without the leave type).
 *
 * <p>Also here: the break planner, the leave preview behind the apply form, the cover check behind leave approvals and an
 * iCalendar export.
 */
@RestController
@RequestMapping("/api/v1/calendar")
public class CalendarController {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);

    private final EmployeeRepository employees;
    private final LeaveRequestRepository leaves;
    private final LeaveTypeRepository leaveTypes;
    private final LeaveController leaveController;
    private final OvertimeRepository overtime;
    private final PayrollRunRepository runs;
    private final CompanyRepository companies;
    private final TicketRepository tickets;
    private final AnnouncementRepository announcements;
    private final CoverService cover;

    public CalendarController(EmployeeRepository employees, LeaveRequestRepository leaves, LeaveTypeRepository leaveTypes,
                              LeaveController leaveController, OvertimeRepository overtime, PayrollRunRepository runs,
                              CompanyRepository companies, TicketRepository tickets, AnnouncementRepository announcements, CoverService cover) {
        this.employees = employees;
        this.leaves = leaves;
        this.leaveTypes = leaveTypes;
        this.leaveController = leaveController;
        this.overtime = overtime;
        this.runs = runs;
        this.companies = companies;
        this.tickets = tickets;
        this.announcements = announcements;
        this.cover = cover;
    }

    public record Event(String id, LocalDate date, LocalDate endDate, String kind, String title, String detail, String href,
                        String tone, boolean mine) {
    }

    public record View(LocalDate from, LocalDate to, String scope, List<Event> events, List<CoverService.DayCover> cover,
                       List<String> notes) {
    }

    private record Who(AuthUser u, Employee me, Long dept, Map<Long, Employee> staff) {
        boolean sees(Long employeeId) {
            if (u.isHr()) return true;
            if (Objects.equals(employeeId, u.employeeId())) return true;
            Employee e = staff.get(employeeId);
            return e != null && dept != null && Objects.equals(e.departmentId, dept);
        }
    }

    private Who who() {
        AuthUser u = Current.user();
        Map<Long, Employee> staff = employees.findByCompanyIdOrderByFullNameAsc(u.companyId()).stream().collect(Collectors.toMap(e -> e.id, e -> e));
        Employee me = u.employeeId() == null ? null : staff.get(u.employeeId());
        return new Who(u, me, me == null ? null : me.departmentId, staff);
    }

    private static LocalDate[] range(String from, String to) {
        LocalDate f, t;
        try {
            f = from == null || from.isBlank() ? Time.thisMonth().atDay(1) : LocalDate.parse(from);
            t = to == null || to.isBlank() ? YearMonth.from(f).atEndOfMonth() : LocalDate.parse(to);
        } catch (DateTimeException e) {
            throw ApiException.bad("Dates must look like 2027-01-31.");
        }
        if (t.isBefore(f)) throw ApiException.bad("The end date is before the start date.");
        if (ChronoUnit.DAYS.between(f, t) > 100) throw ApiException.bad("Ask for 100 days or less at a time.");
        return new LocalDate[]{f, t};
    }

    @GetMapping
    public View view(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        LocalDate[] r = range(from, to);
        Who w = who();
        List<Event> ev = events(w, r[0], r[1]);
        List<CoverService.DayCover> cov = new ArrayList<>();
        if (w.u().isHr() || w.dept() != null) {
            CoverService.Snapshot s = cover.load(w.u().companyId(), r[0], r[1]);
            Collection<Long> depts = w.u().isHr() ? s.departments().keySet() : List.of(w.dept());
            for (LocalDate d = r[0]; !d.isAfter(r[1]); d = d.plusDays(1)) {
                if (!Holidays.isWorkingDay(d)) continue;
                for (Long id : depts) cov.add(cover.day(s, id, d));
            }
        }
        List<String> notes = new ArrayList<>();
        if (r[1].isAfter(Holidays.KNOWN_UNTIL)) notes.add("Holidays after " + Holidays.KNOWN_UNTIL.getYear() + " show fixed dates only until the state gazettes the rest.");
        if (Holidays.between(r[0], r[1]).stream().anyMatch(Holidays.Holiday::provisional)) notes.add("Islamic holidays depend on the sighting of the moon and can move by a day.");
        String scope = w.u().isHr() ? "company" : w.u().isManager() ? "department" : "personal";
        return new View(r[0], r[1], scope, ev, cov, notes);
    }

    List<Event> events(Who w, LocalDate from, LocalDate to) {
        AuthUser u = w.u();
        Long cid = u.companyId();
        List<Event> out = new ArrayList<>();

        // public holidays
        for (Holidays.Holiday h : Holidays.between(from, to)) {
            String detail = h.replacement() ? "Day off in place of a holiday that fell on Sunday."
                    : "Public holiday in Selangor. Work on this day is paid at 3 times the hourly rate (Employment Act s60D).";
            if (h.provisional()) detail += " The date depends on the sighting of the moon.";
            out.add(new Event("hol-" + h.date(), h.date(), null, "HOLIDAY", h.name(), detail, null, "holiday", false));
        }

        // leave
        Map<Long, LeaveType> types = leaveTypes.findByCompanyIdOrderByIdAsc(cid).stream().collect(Collectors.toMap(t -> t.id, t -> t));
        for (LeaveRequest l : leaves.findByCompanyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(cid, to, from)) {
            if (!"APPROVED".equals(l.status) && !"PENDING".equals(l.status)) continue;
            if (!w.sees(l.employeeId)) continue;
            boolean mine = Objects.equals(l.employeeId, u.employeeId());
            Employee e = w.staff().get(l.employeeId);
            String type = types.containsKey(l.leaveTypeId) ? types.get(l.leaveTypeId).name : "Leave";
            boolean pending = "PENDING".equals(l.status);
            String title, href;
            if (mine) {
                title = "You: " + type.toLowerCase();
                href = "/me/leave";
            } else if (u.isHr() || u.isManager()) {
                title = CoverService.shortName(e.fullName) + ": " + type.toLowerCase();
                href = "/leave";
            } else {
                title = CoverService.shortName(e.fullName) + " away"; // colleagues do not see why
                href = null;
            }
            String detail = (pending ? "Waiting for a decision. " : "Approved. ") + l.days.stripTrailingZeros().toPlainString() + " working day(s), "
                    + l.startDate.format(DAY) + (l.endDate.equals(l.startDate) ? "" : " to " + l.endDate.format(DAY)) + ".";
            out.add(new Event("leave-" + l.id, l.startDate, l.endDate, "LEAVE", title + (pending ? " (pending)" : ""), detail, href,
                    pending ? "pending" : "leave", mine));
        }

        // overtime
        List<OvertimeRequest> ot = u.isHr() || u.isManager() ? overtime.findByCompanyIdOrderByWorkDateDescIdDesc(cid)
                : u.employeeId() == null ? List.of() : overtime.findByEmployeeIdOrderByWorkDateDescIdDesc(u.employeeId());
        for (OvertimeRequest o : ot) {
            if (o.workDate.isBefore(from) || o.workDate.isAfter(to)) continue;
            if (!"APPROVED".equals(o.status) && !"PENDING".equals(o.status)) continue;
            boolean mine = Objects.equals(o.employeeId, u.employeeId());
            if (!mine && !u.isHr() && !(u.isManager() && w.sees(o.employeeId))) continue;
            Employee e = w.staff().get(o.employeeId);
            String who = mine ? "You" : CoverService.shortName(e.fullName);
            String detail = ("PENDING".equals(o.status) ? "Waiting for approval. " : "Approved. ")
                    + o.hours.stripTrailingZeros().toPlainString() + " h at " + o.multiplier.stripTrailingZeros().toPlainString() + "x"
                    + (o.amount == null ? "" : ", RM " + o.amount.setScale(2, RoundingMode.HALF_UP).toPlainString())
                    + (o.paidPeriod == null ? "" : ", paid in " + YearMonth.parse(o.paidPeriod).format(MONTH) + " payroll") + ".";
            out.add(new Event("ot-" + o.id, o.workDate, null, "OVERTIME", who + ": overtime " + o.hours.stripTrailingZeros().toPlainString() + " h",
                    detail, mine && !u.isHr() ? "/me/overtime" : "/overtime", "PENDING".equals(o.status) ? "pending" : "work", mine));
        }

        // pay day, and for HR the statutory payments that follow each payroll
        Company c = companies.findById(cid).orElseThrow();
        Map<String, PayrollRun> byPeriod = runs.findByCompanyIdOrderByPeriodDesc(cid).stream().collect(Collectors.toMap(x -> x.period, x -> x, (a, b) -> a));
        for (YearMonth m = YearMonth.from(from); !m.atDay(1).isAfter(to); m = m.plusMonths(1)) {
            PayrollRun run = byPeriod.get(m.toString());
            LocalDate pay = run != null ? run.payDate : m.atDay(Math.min(c.payDay, m.lengthOfMonth()));
            if (!pay.isBefore(from) && !pay.isAfter(to)) {
                String why = offDayReason(pay);
                String detail = why == null ? "Salaries for " + m.format(MONTH) + " reach bank accounts today."
                        : "Pay day falls on " + why + ". Send the bank transfer on " + Holidays.workingDayOnOrBefore(pay).format(DAY) + " so pay arrives on time.";
                if (!u.isHr() && why != null) detail = "Pay day falls on " + why + ", so salaries are paid on the working day before.";
                String href = u.isHr() ? (run == null ? "/payroll" : "/payroll/" + run.id) : "/me/payslips";
                out.add(new Event("pay-" + m, pay, null, "PAYDAY", "Pay day" + (u.isHr() ? ", " + m.format(MONTH) : ""), detail, href,
                        why == null ? "money" : "warn", false));
            }
            if (!u.isHr()) continue;
            PayrollRun prev = byPeriod.get(m.minusMonths(1).toString());
            LocalDate due = m.atDay(15);
            if (prev != null && !due.isBefore(from) && !due.isAfter(to)) {
                boolean locked = "LOCKED".equals(prev.status);
                StringBuilder d = new StringBuilder();
                d.append("EPF RM ").append(rm(prev.epfTotal)).append("; SOCSO and EIS RM ").append(rm(prev.perkesoTotal))
                        .append("; PCB RM ").append(rm(prev.pcbTotal));
                if (c.hrdRegistered && prev.hrdTotal != null && prev.hrdTotal.signum() > 0) d.append("; HRD levy RM ").append(rm(prev.hrdTotal));
                d.append(locked ? ". From the locked payroll." : ". Estimate from the draft; lock the payroll first.");
                String why = offDayReason(due);
                if (why != null) d.append(" The 15th is ").append(why).append(", so pay by ").append(Holidays.workingDayOnOrBefore(due).format(DAY)).append(" to be safe.");
                out.add(new Event("stat-" + prev.period, due, null, "STATUTORY", "Statutory payments due for " + YearMonth.parse(prev.period).format(MONTH),
                        d.toString(), "/reports/statutory?period=" + prev.period, locked ? "money" : "warn", false));
            }
        }
        if (u.isHr()) {
            for (PayrollRun run : byPeriod.values()) {
                if (run.lockedAt == null) continue;
                LocalDate d = run.lockedAt.atZone(Time.MYT).toLocalDate();
                if (d.isBefore(from) || d.isAfter(to)) continue;
                out.add(new Event("lock-" + run.period, d, null, "PAYROLL", YearMonth.parse(run.period).format(MONTH) + " payroll locked",
                        "Locked by " + run.lockedBy + ". Payslips are final and verifiable.", "/payroll/" + run.id, "money", false));
            }
        }

        // Employment Act milestones: annual and sick leave rise after 2 and 5 years of service
        if (u.isHr() || u.isManager()) {
            for (Employee e : w.staff().values()) {
                if ("RESIGNED".equals(e.status) || !w.sees(e.id) || e.joinDate == null) continue;
                for (int years : new int[]{2, 5}) {
                    LocalDate d = e.joinDate.plusYears(years);
                    if (d.isBefore(from) || d.isAfter(to)) continue;
                    String detail = years == 2 ? "Annual leave rises from 8 to 12 days and sick leave from 14 to 18 days a year (Employment Act s60E, s60F)."
                            : "Annual leave rises from 12 to 16 days and sick leave from 18 to 22 days a year (Employment Act s60E, s60F).";
                    out.add(new Event("svc-" + e.id + "-" + years, d, null, "MILESTONE", CoverService.shortName(e.fullName) + ": " + years + " years' service",
                            detail, "/employees/" + e.id, "people", false));
                }
            }
        }

        // helpdesk reply deadlines, for HR
        if (u.isHr()) {
            Instant now = Instant.now();
            for (Ticket t : tickets.findByCompanyIdOrderByCreatedAtDesc(cid)) {
                if (t.slaDueAt == null || "RESOLVED".equals(t.status) || "CLOSED".equals(t.status) || t.firstResponseAt != null) continue;
                LocalDate d = t.slaDueAt.atZone(Time.MYT).toLocalDate();
                if (d.isBefore(from) || d.isAfter(to)) continue;
                boolean late = t.slaDueAt.isBefore(now);
                out.add(new Event("sla-" + t.id, d, null, "HELPDESK", t.number + (late ? " reply overdue" : " reply due"),
                        t.subject + (late ? ". The response time has passed." : "."), "/helpdesk/" + t.id, late ? "bad" : "work", false));
            }
        }

        // announcements
        for (Announcement a : announcements.findByCompanyIdOrderByPinnedDescCreatedAtDesc(cid)) {
            LocalDate d = a.createdAt.atZone(Time.MYT).toLocalDate();
            if (d.isBefore(from) || d.isAfter(to)) continue;
            out.add(new Event("ann-" + a.id, d, null, "ANNOUNCEMENT", a.title, (a.requiresAck ? "Read and acknowledge. " : "") + "Posted by " + a.authorName + ".",
                    "/announcements", "info", false));
        }

        out.sort(Comparator.comparing(Event::date).thenComparing(e -> order(e.kind())).thenComparing(Event::title));
        return out;
    }

    private static int order(String kind) {
        return List.of("HOLIDAY", "PAYDAY", "STATUTORY", "PAYROLL", "LEAVE", "OVERTIME", "MILESTONE", "HELPDESK", "ANNOUNCEMENT").indexOf(kind);
    }

    private static String rm(BigDecimal v) {
        return String.format(Locale.ENGLISH, "%,.2f", v == null ? BigDecimal.ZERO : v);
    }

    /** "a Sunday" or "Christmas Day", or null for a working day. */
    static String offDayReason(LocalDate d) {
        Optional<String> h = Holidays.name(d);
        if (h.isPresent()) return h.get() + " (public holiday)";
        if (!Time.isWorkday(d)) return "a " + d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        return null;
    }

    // ---------------------------------------------------------------- break planner

    public record PlanOption(LocalDate start, LocalDate end, List<LocalDate> leaveDates, int leaveDays, int daysOff, double value,
                             String cover, LocalDate tightestDay, int onDuty, int minOnDuty, int headcount, List<String> colleaguesAway,
                             boolean balanceOk, BigDecimal balanceLeft, String applyHref) {
    }

    public record PlanGroup(String title, List<LocalDate> holidayDates, List<String> holidayNames, boolean provisional, List<PlanOption> options) {
    }

    public record Plan(int maxLeave, LocalDate from, LocalDate to, String department, int minCoverPct, int headcount,
                       BigDecimal annualLeft, List<PlanGroup> groups) {
    }

    @GetMapping("/plan")
    public Plan plan(@RequestParam(defaultValue = "3") int days, @RequestParam(defaultValue = "6") int months) {
        if (days < 1 || days > 5) throw ApiException.bad("Plan with 1 to 5 days of leave.");
        if (months < 1 || months > 12) throw ApiException.bad("Look 1 to 12 months ahead.");
        Who w = who();
        if (w.me() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        LocalDate from = Time.today().plusDays(1);
        LocalDate to = from.plusMonths(months);
        if (to.isAfter(Holidays.KNOWN_UNTIL)) to = Holidays.KNOWN_UNTIL;
        if (to.isBefore(from)) return new Plan(days, from, to, "", 0, 0, BigDecimal.ZERO, List.of());

        Set<LocalDate> taken = new HashSet<>();
        for (LeaveRequest l : leaves.findByEmployeeIdOrderByStartDateDesc(w.me().id)) {
            if (!"APPROVED".equals(l.status) && !"PENDING".equals(l.status)) continue;
            for (LocalDate d = l.startDate; !d.isAfter(l.endDate); d = d.plusDays(1)) taken.add(d);
        }
        List<BreakPlanner.Group> groups = BreakPlanner.plan(from, to, days, d -> !Holidays.isWorkingDay(d), Holidays::name, taken::contains);

        CoverService.Snapshot s = cover.load(w.u().companyId(), from.minusDays(1), to.plusDays(1));
        Map<Integer, BigDecimal> alLeft = new HashMap<>();
        Function<Integer, BigDecimal> left = y -> alLeft.computeIfAbsent(y, yy -> leaveController.balancesFor(w.u().companyId(), w.me(), yy).stream()
                .filter(b -> "AL".equals(b.code())).map(LeaveController.Balance::remaining).findFirst().orElse(BigDecimal.ZERO));
        Long alType = leaveTypes.findByCompanyIdOrderByIdAsc(w.u().companyId()).stream().filter(t -> "AL".equals(t.code)).map(t -> t.id).findFirst().orElse(null);

        List<PlanGroup> out = new ArrayList<>();
        for (BreakPlanner.Group g : groups) {
            List<PlanOption> opts = new ArrayList<>();
            for (BreakPlanner.Option o : g.options()) {
                CoverService.Check ch = cover.ifAway(s, w.dept(), w.me().id, o.leaveDates());
                BigDecimal bal = left.apply(o.leaveDates().get(0).getYear());
                String href = "/me/leave?" + (alType == null ? "" : "type=" + alType + "&") + "from=" + o.leaveDates().get(0) + "&to=" + o.leaveDates().get(o.leaveDays() - 1);
                opts.add(new PlanOption(o.start(), o.end(), o.leaveDates(), o.leaveDays(), o.daysOff(),
                        Math.round(BreakPlanner.value(o) * 10) / 10.0, ch == null ? "OK" : ch.status(), ch == null ? null : ch.date(),
                        ch == null ? 0 : ch.onDuty(), ch == null ? 0 : ch.minOnDuty(), ch == null ? 0 : ch.headcount(),
                        ch == null ? List.of() : ch.alsoAway(), bal.compareTo(BigDecimal.valueOf(o.leaveDays())) >= 0, bal, href));
            }
            boolean prov = g.holidayDates().stream().anyMatch(d -> Holidays.get(d).map(Holidays.Holiday::provisional).orElse(false));
            String title = String.join(" and ", g.holidayNames().stream().map(n -> n.replace("Replacement holiday for ", "").replace(" (second day)", "").replace(" (additional day)", "")).distinct().toList());
            out.add(new PlanGroup(title, g.holidayDates(), g.holidayNames(), prov, opts));
        }
        var dept = s.departments().get(w.dept());
        int head = (int) s.staff().stream().filter(e -> Objects.equals(e.departmentId, w.dept())).count();
        return new Plan(days, from, to, dept == null ? "" : dept.name, dept == null ? 0 : dept.minCoverPct, head, left.apply(from.getYear()), out);
    }

    // ---------------------------------------------------------------- leave preview, for the apply form

    public record HolidayDto(LocalDate date, String name) {
    }

    public record Tip(LocalDate addDate, LocalDate awayFrom, LocalDate awayTo, int daysInARow, String text) {
    }

    public record Preview(BigDecimal workingDays, int weekendDays, List<HolidayDto> holidays, String leaveType, boolean paid,
                          BigDecimal balanceLeft, BigDecimal balanceAfter, BigDecimal unpaidCost, CoverService.Check cover,
                          LocalDate awayFrom, LocalDate awayTo, int daysInARow, Tip tip, String overlap) {
    }

    @GetMapping("/preview")
    public Preview preview(@RequestParam String start, @RequestParam(required = false) String end,
                           @RequestParam(required = false) Long leaveTypeId, @RequestParam(defaultValue = "false") boolean halfDay) {
        LocalDate[] r = range(start, end == null || end.isBlank() ? start : end);
        LocalDate a = r[0], b = r[1];
        Who w = who();
        if (w.me() == null) throw ApiException.bad("Your account is not linked to an employee record.");
        LeaveType type = leaveTypeId == null ? null : leaveTypes.findById(leaveTypeId).filter(t -> t.companyId.equals(w.u().companyId()))
                .orElseThrow(() -> ApiException.notFound("Leave type"));

        List<LocalDate> working = new ArrayList<>();
        int weekend = 0;
        for (LocalDate d = a; !d.isAfter(b); d = d.plusDays(1)) {
            if (Holidays.isWorkingDay(d)) working.add(d);
            else if (!Time.isWorkday(d)) weekend++;
        }
        BigDecimal days = BigDecimal.valueOf(working.size());
        if (halfDay && working.size() == 1) days = new BigDecimal("0.5");
        List<HolidayDto> hols = Holidays.between(a, b).stream().filter(h -> Time.isWorkday(h.date())).map(h -> new HolidayDto(h.date(), h.name())).toList();

        BigDecimal left = null, after = null, cost = null;
        if (type != null && type.paid) {
            left = leaveController.balancesFor(w.u().companyId(), w.me(), a.getYear()).stream().filter(x -> x.leaveTypeId().equals(type.id))
                    .map(LeaveController.Balance::remaining).findFirst().orElse(BigDecimal.ZERO);
            after = left.subtract(days);
        } else if (type != null) {
            cost = BigDecimal.ZERO;
            Map<YearMonth, Long> perMonth = working.stream().collect(Collectors.groupingBy(YearMonth::from, Collectors.counting()));
            for (var e : perMonth.entrySet()) {
                BigDecimal n = halfDay && working.size() == 1 ? new BigDecimal("0.5") : BigDecimal.valueOf(e.getValue());
                cost = cost.add(w.me().basicSalary.multiply(n).divide(BigDecimal.valueOf(Time.workingDays(e.getKey())), 2, RoundingMode.HALF_UP));
            }
        }

        String overlap = null;
        for (LeaveRequest l : leaves.findByEmployeeIdOrderByStartDateDesc(w.me().id)) {
            if ((!"APPROVED".equals(l.status) && !"PENDING".equals(l.status)) || l.endDate.isBefore(a) || l.startDate.isAfter(b)) continue;
            overlap = "You already have " + l.status.toLowerCase() + " leave from " + l.startDate.format(DAY) + " to " + l.endDate.format(DAY) + ".";
        }

        CoverService.Snapshot s = cover.load(w.u().companyId(), a.minusDays(20), b.plusDays(20));
        CoverService.Check ch = working.isEmpty() || w.dept() == null ? null : cover.ifAway(s, w.dept(), w.me().id, working);

        // the whole stretch away, counting the weekends and holidays around it
        LocalDate from = a, to = b;
        while (!Holidays.isWorkingDay(from.minusDays(1))) from = from.minusDays(1);
        while (!Holidays.isWorkingDay(to.plusDays(1))) to = to.plusDays(1);
        int inARow = (int) ChronoUnit.DAYS.between(from, to) + 1;

        // a single working day that would join this stretch to a holiday weekend
        Tip tip = null;
        if (!working.isEmpty() && (after == null || after.compareTo(BigDecimal.ONE) >= 0)) {
            Set<LocalDate> mine = new HashSet<>();
            for (LeaveRequest l : leaves.findByEmployeeIdOrderByStartDateDesc(w.me().id))
                if ("APPROVED".equals(l.status) || "PENDING".equals(l.status)) for (LocalDate d = l.startDate; !d.isAfter(l.endDate); d = d.plusDays(1)) mine.add(d);
            for (LocalDate add : List.of(from.minusDays(1), to.plusDays(1))) {
                if (mine.contains(add) || !add.isAfter(Time.today())) continue;
                LocalDate f = add.isBefore(from) ? add : from, t = add.isAfter(to) ? add : to;
                while (!Holidays.isWorkingDay(f.minusDays(1))) f = f.minusDays(1);
                while (!Holidays.isWorkingDay(t.plusDays(1))) t = t.plusDays(1);
                int n = (int) ChronoUnit.DAYS.between(f, t) + 1;
                boolean holiday = !Holidays.between(f, t).isEmpty();
                if (holiday && n - inARow >= 3 && (tip == null || n > tip.daysInARow())) {
                    CoverService.Check tc = w.dept() == null ? null : cover.ifAway(s, w.dept(), w.me().id, List.of(add));
                    if (tc != null && "SHORT".equals(tc.status())) continue;
                    tip = new Tip(add, f, t, n, "Add " + add.format(DAY) + " as well and you are off " + n + " days in a row, "
                            + f.format(DAY) + " to " + t.format(DAY) + ", for one more day of leave.");
                }
            }
        }
        return new Preview(days, weekend, hols, type == null ? null : type.name, type == null || type.paid, left, after, cost, ch,
                from, to, inARow, tip, overlap);
    }

    // ---------------------------------------------------------------- cover check for approvals

    @GetMapping("/impact")
    public Map<Long, CoverService.Check> impact(@RequestParam List<Long> ids) {
        Who w = who();
        if (!w.u().isHr() && !w.u().isManager()) throw ApiException.forbidden();
        if (ids.size() > 100) throw ApiException.bad("Ask for 100 requests or less at a time.");
        List<LeaveRequest> ls = leaves.findAllById(ids).stream()
                .filter(l -> l.companyId.equals(w.u().companyId()) && "PENDING".equals(l.status) && w.sees(l.employeeId)).toList();
        Map<Long, CoverService.Check> out = new LinkedHashMap<>();
        if (ls.isEmpty()) return out;
        LocalDate min = ls.stream().map(l -> l.startDate).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate max = ls.stream().map(l -> l.endDate).max(Comparator.naturalOrder()).orElseThrow();
        CoverService.Snapshot s = cover.load(w.u().companyId(), min, max);
        for (LeaveRequest l : ls) {
            Employee e = w.staff().get(l.employeeId);
            if (e == null) continue;
            List<LocalDate> days = new ArrayList<>();
            for (LocalDate d = l.startDate; !d.isAfter(l.endDate); d = d.plusDays(1)) if (Holidays.isWorkingDay(d)) days.add(d);
            if (days.isEmpty()) continue;
            out.put(l.id, cover.ifAway(s, e.departmentId, e.id, days));
        }
        return out;
    }

    // ---------------------------------------------------------------- iCalendar export

    @GetMapping(value = "/ics")
    public ResponseEntity<byte[]> ics(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        LocalDate[] r = range(from, to);
        Who w = who();
        StringBuilder b = new StringBuilder();
        b.append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//ZENTRA//Calendar//EN\r\nCALSCALE:GREGORIAN\r\nX-WR-CALNAME:ZENTRA\r\nX-WR-TIMEZONE:Asia/Kuala_Lumpur\r\n");
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").format(Instant.now().atZone(ZoneOffset.UTC));
        DateTimeFormatter d8 = DateTimeFormatter.BASIC_ISO_DATE;
        for (Event e : events(w, r[0], r[1])) {
            LocalDate end = (e.endDate() == null ? e.date() : e.endDate()).plusDays(1);
            b.append("BEGIN:VEVENT\r\n")
                    .append("UID:").append(e.id()).append("-c").append(w.u().companyId()).append("@zentra\r\n")
                    .append("DTSTAMP:").append(stamp).append("\r\n")
                    .append("DTSTART;VALUE=DATE:").append(d8.format(e.date())).append("\r\n")
                    .append("DTEND;VALUE=DATE:").append(d8.format(end)).append("\r\n")
                    .append(fold("SUMMARY:" + esc(e.title()))).append("\r\n");
            if (e.detail() != null) b.append(fold("DESCRIPTION:" + esc(e.detail()))).append("\r\n");
            b.append("TRANSP:TRANSPARENT\r\nEND:VEVENT\r\n");
        }
        b.append("END:VCALENDAR\r\n");
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"zentra-" + r[0] + "-to-" + r[1] + ".ics\"")
                .body(b.toString().getBytes(StandardCharsets.UTF_8));
    }

    static String esc(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n");
    }

    /** RFC 5545 lines are at most 75 octets; longer ones continue on the next line after a space. */
    static String fold(String line) {
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            int bytes = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (count + bytes > 75) {
                out.append("\r\n ");
                count = 1;
            }
            out.appendCodePoint(cp);
            count += bytes;
            i += Character.charCount(cp);
        }
        return out.toString();
    }
}
