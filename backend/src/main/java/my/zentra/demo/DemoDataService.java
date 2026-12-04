package my.zentra.demo;

import my.zentra.attendance.AttendanceLog;
import my.zentra.attendance.AttendanceLogRepository;
import my.zentra.auth.AppUser;
import my.zentra.auth.AppUserRepository;
import my.zentra.common.Holidays;
import my.zentra.common.Time;
import my.zentra.company.Company;
import my.zentra.company.CompanyRepository;
import my.zentra.company.Department;
import my.zentra.company.DepartmentRepository;
import my.zentra.employee.Employee;
import my.zentra.employee.EmployeeRepository;
import my.zentra.employee.SalaryItem;
import my.zentra.employee.SalaryItemRepository;
import my.zentra.helpdesk.*;
import my.zentra.leave.LeaveRequest;
import my.zentra.leave.LeaveRequestRepository;
import my.zentra.leave.LeaveType;
import my.zentra.leave.LeaveTypeRepository;
import my.zentra.announce.Announcement;
import my.zentra.announce.AnnouncementRepository;
import my.zentra.claims.ClaimPolicy;
import my.zentra.claims.ClaimReceipt;
import my.zentra.claims.ClaimReceiptRepository;
import my.zentra.claims.ExpenseClaim;
import my.zentra.claims.ExpenseClaimRepository;
import my.zentra.documents.Letter;
import my.zentra.documents.LetterRepository;
import my.zentra.overtime.OvertimeRepository;
import my.zentra.overtime.OvertimeRequest;
import my.zentra.overtime.OvertimeRules;
import my.zentra.payroll.PayrollRun;
import my.zentra.payroll.PayrollRunRepository;
import my.zentra.payroll.PayrollService;
import my.zentra.payroll.Payslip;
import my.zentra.payroll.PayslipRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

/**
 * Builds the Teraju Logistik demo tenant: 48 staff in five departments, locked payroll months from January,
 * a calculated draft for the current month with open flags, leave, attendance and helpdesk history.
 * Deterministic (fixed random seed) so the demo looks the same after every reset.
 */
@Service
public class DemoDataService {
    public static final String DEMO_COMPANY = "Teraju Logistik Sdn Bhd";
    /** How far back the demo has clock-in history; the attendance date picker stops here. */
    public static final int ATTENDANCE_DAYS = 90;
    private static final Logger log = LoggerFactory.getLogger(DemoDataService.class);

    private final CompanyRepository companies;
    private final DepartmentRepository departments;
    private final EmployeeRepository employees;
    private final SalaryItemRepository salaryItems;
    private final AppUserRepository users;
    private final LeaveTypeRepository leaveTypes;
    private final LeaveRequestRepository leaves;
    private final AttendanceLogRepository attendance;
    private final PayrollRunRepository runs;
    private final PayslipRepository payslips;
    private final PayrollService payroll;
    private final TicketCategoryRepository categories;
    private final TicketRepository tickets;
    private final TicketMessageRepository messages;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final OvertimeRepository overtime;
    private final ExpenseClaimRepository claims;
    private final ClaimReceiptRepository receipts;
    private final AnnouncementRepository announcements;
    private final LetterRepository letters;

    public DemoDataService(CompanyRepository companies, DepartmentRepository departments, EmployeeRepository employees, SalaryItemRepository salaryItems,
                           AppUserRepository users, LeaveTypeRepository leaveTypes, LeaveRequestRepository leaves, AttendanceLogRepository attendance,
                           PayrollRunRepository runs, PayslipRepository payslips, PayrollService payroll, TicketCategoryRepository categories,
                           TicketRepository tickets, TicketMessageRepository messages, PasswordEncoder encoder, JdbcTemplate jdbc, TransactionTemplate tx,
                           OvertimeRepository overtime, ExpenseClaimRepository claims, ClaimReceiptRepository receipts, AnnouncementRepository announcements,
                           LetterRepository letters) {
        this.companies = companies;
        this.departments = departments;
        this.employees = employees;
        this.salaryItems = salaryItems;
        this.users = users;
        this.leaveTypes = leaveTypes;
        this.leaves = leaves;
        this.attendance = attendance;
        this.runs = runs;
        this.payslips = payslips;
        this.payroll = payroll;
        this.categories = categories;
        this.tickets = tickets;
        this.messages = messages;
        this.encoder = encoder;
        this.jdbc = jdbc;
        this.tx = tx;
        this.overtime = overtime;
        this.claims = claims;
        this.receipts = receipts;
        this.announcements = announcements;
        this.letters = letters;
    }

    private volatile boolean busy;

    /** True while the tenant is being built or rebuilt; the landing page waits for this to clear. */
    public boolean busy() {
        return busy;
    }

    public boolean exists() {
        Integer n = jdbc.queryForObject("select count(*) from companies where name = ?", Integer.class, DEMO_COMPANY);
        return n != null && n > 0;
    }

    /** Hours since the demo company was created, or a large number when there is none. */
    public long ageHours() {
        java.sql.Timestamp t = jdbc.query("select created_at from companies where name = ?", rs -> rs.next() ? rs.getTimestamp(1) : null, DEMO_COMPANY);
        return t == null ? Long.MAX_VALUE : java.time.Duration.between(t.toInstant(), Instant.now()).toHours();
    }

    /** Days of attendance history the current demo tenant holds; lets a deploy with a larger seed rebuild old data. */
    public long attendanceHistoryDays() {
        java.sql.Date first = jdbc.query("select min(a.work_date) from attendance_logs a join companies c on c.id = a.company_id where c.name = ?",
                rs -> rs.next() ? rs.getDate(1) : null, DEMO_COMPANY);
        return first == null ? 0 : java.time.temporal.ChronoUnit.DAYS.between(first.toLocalDate(), Time.today());
    }

    public synchronized void reset() {
        long t0 = System.currentTimeMillis();
        busy = true;
        try {
            jdbc.update("delete from companies where name = ?", DEMO_COMPANY);
            seedSafely();
        } finally {
            busy = false;
        }
        log.info("Demo tenant rebuilt in {} ms", System.currentTimeMillis() - t0);
    }

    /** Seeds, and removes the half-built tenant if anything fails so the next attempt starts clean. */
    public void seedSafely() {
        boolean outer = busy;
        busy = true;
        try {
            seed();
        } catch (RuntimeException e) {
            jdbc.update("delete from companies where name = ?", DEMO_COMPANY);
            throw e;
        } finally {
            if (!outer) busy = false;
        }
    }

    // name, department, position, basic, citizen, gender (M/F), marital, children
    private record Person(String name, String dept, String position, int basic, boolean citizen, char gender, String marital, int children) {
    }

    private static final List<Person> PEOPLE = List.of(
            // HR & Admin (4)
            new Person("Aina Sofea binti Rahman", "HR & Admin", "HR Manager", 7800, true, 'F', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Siti Zulaikha binti Omar", "HR & Admin", "HR Executive", 4200, true, 'F', "SINGLE", 0),
            new Person("Nurul Huda binti Kamal", "HR & Admin", "Payroll Executive", 4600, true, 'F', "MARRIED_SPOUSE_WORKING", 2),
            new Person("Amir Hamzah bin Yusof", "HR & Admin", "Admin Assistant", 2400, true, 'M', "SINGLE", 0),
            // Finance (6)
            new Person("Tan Mei Ling", "Finance", "Finance Manager", 9500, true, 'F', "MARRIED_SPOUSE_WORKING", 2),
            new Person("Kavitha a/p Ramasamy", "Finance", "Senior Accountant", 6800, true, 'F', "MARRIED_SPOUSE_NOT_WORKING", 3),
            new Person("Wong Jia Hui", "Finance", "Accounts Executive", 3900, true, 'F', "SINGLE", 0),
            new Person("Muhammad Haziq bin Salleh", "Finance", "Accounts Executive", 3700, true, 'M', "SINGLE", 0),
            new Person("Lee Chong Wei", "Finance", "Credit Control Officer", 4100, true, 'M', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Nor Azlina binti Ismail", "Finance", "Accounts Clerk", 2600, true, 'F', "MARRIED_SPOUSE_WORKING", 2),
            // Sales (8)
            new Person("Arjun a/l Nair", "Sales", "Head of Sales", 11200, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 2),
            new Person("Farid bin Azman", "Sales", "Key Account Manager", 7200, true, 'M', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Chloe Tan Xin Yi", "Sales", "Business Development Executive", 4800, true, 'F', "SINGLE", 0),
            new Person("Syafiq bin Ramli", "Sales", "Sales Executive", 3800, true, 'M', "SINGLE", 0),
            new Person("Priya a/p Subramaniam", "Sales", "Sales Executive", 3800, true, 'F', "SINGLE", 0),
            new Person("Ong Kah Seng", "Sales", "Sales Executive", 4000, true, 'M', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Izzati binti Hassan", "Sales", "Sales Coordinator", 3200, true, 'F', "SINGLE", 0),
            new Person("Darren Chew", "Sales", "Customer Service Executive", 2900, true, 'M', "SINGLE", 0),
            // Operations (18)
            new Person("Hafiz Iskandar bin Zakaria", "Operations", "Operations Manager", 9200, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 3),
            new Person("Daniel Lim Wei Jie", "Operations", "Operations Executive", 4500, true, 'M', "SINGLE", 0),
            new Person("Ravi a/l Chandran", "Operations", "Fleet Supervisor", 5200, true, 'M', "MARRIED_SPOUSE_WORKING", 2),
            new Person("Khairul Anuar bin Mat", "Operations", "Dispatch Supervisor", 4300, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 4),
            new Person("Nadia binti Abdullah", "Operations", "Route Planner", 3900, true, 'F', "SINGLE", 0),
            new Person("Goh Boon Kiat", "Operations", "Transport Coordinator", 3500, true, 'M', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Mohd Rizal bin Hamid", "Operations", "Lorry Driver", 2700, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 3),
            new Person("Azman bin Sulaiman", "Operations", "Lorry Driver", 2700, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 2),
            new Person("Suresh a/l Muniandy", "Operations", "Lorry Driver", 2650, true, 'M', "MARRIED_SPOUSE_WORKING", 2),
            new Person("Faizal bin Kassim", "Operations", "Lorry Driver", 2600, true, 'M', "SINGLE", 0),
            new Person("Zulkifli bin Ahmad", "Operations", "Lorry Driver", 2600, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 1),
            new Person("Low Kok Leong", "Operations", "Van Driver", 2300, true, 'M', "SINGLE", 0),
            new Person("Shahrul Nizam bin Idris", "Operations", "Van Driver", 2300, true, 'M', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Ahmad Fauzi bin Rashid", "Operations", "Van Driver", 2250, true, 'M', "SINGLE", 0),
            new Person("Vinod a/l Krishnan", "Operations", "Dispatch Clerk", 2200, true, 'M', "SINGLE", 0),
            new Person("Hidayah binti Musa", "Operations", "Dispatch Clerk", 2150, true, 'F', "SINGLE", 0),
            new Person("Fatin Najwa binti Aziz", "Operations", "Customer Liaison", 2800, true, 'F', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Yap Siew Ling", "Operations", "Operations Assistant", 2500, true, 'F', "SINGLE", 0),
            // Warehouse (12)
            new Person("Rosli bin Daud", "Warehouse", "Warehouse Supervisor", 4400, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 3),
            new Person("Chan Wai Kit", "Warehouse", "Inventory Controller", 3600, true, 'M', "MARRIED_SPOUSE_WORKING", 1),
            new Person("Mazlan bin Hussin", "Warehouse", "Forklift Operator", 2500, true, 'M', "MARRIED_SPOUSE_NOT_WORKING", 2),
            new Person("Saravanan a/l Raju", "Warehouse", "Forklift Operator", 2450, true, 'M', "SINGLE", 0),
            new Person("Hairul bin Nordin", "Warehouse", "Storekeeper", 2200, true, 'M', "SINGLE", 0),
            new Person("Nurul Ain binti Jaafar", "Warehouse", "Storekeeper", 2100, true, 'F', "SINGLE", 0),
            new Person("Mohd Syukri bin Ali", "Warehouse", "General Worker", 1900, true, 'M', "SINGLE", 0),
            new Person("Aiman bin Zainal", "Warehouse", "General Worker", 1850, true, 'M', "SINGLE", 0),
            new Person("Rahim Uddin", "Warehouse", "General Worker", 1800, false, 'M', "SINGLE", 0),
            new Person("Bishnu Thapa", "Warehouse", "General Worker", 1800, false, 'M', "SINGLE", 0),
            new Person("Agus Santoso", "Warehouse", "Picker Packer", 1850, false, 'M', "SINGLE", 0),
            new Person("Kyaw Min Htet", "Warehouse", "Picker Packer", 1800, false, 'M', "SINGLE", 0));

    private static final String[] BANKS = {"Maybank", "CIMB Bank", "Public Bank", "RHB Bank", "Bank Islam", "Hong Leong Bank"};
    private static final String[] STATE_CODES = {"08", "10", "14", "07", "02", "01", "06", "12"};

    public void seed() {
        Random rnd = new Random(2026);
        YearMonth now = Time.thisMonth();
        LocalDate today = Time.today();

        Long companyId = tx.execute(s -> {
            Company c = new Company();
            c.name = DEMO_COMPANY;
            c.ssmNo = "201901023456 (1334567-K)";
            c.epfNo = "021456789";
            c.socsoCode = "B320001234567";
            c.lhdnNo = "E9123456708";
            c.hrdRegistered = true;
            c.payDay = 28;
            c.state = "Selangor";
            companies.save(c);

            Map<String, Department> dept = new LinkedHashMap<>();
            for (String n : List.of("Operations", "Warehouse", "Sales", "Finance", "HR & Admin")) {
                Department d = new Department();
                d.companyId = c.id;
                d.name = n;
                // front-line teams need more people on the floor than back-office ones
                d.minCoverPct = switch (n) {
                    case "Operations", "Warehouse" -> 75;
                    case "HR & Admin" -> 50;
                    default -> 60;
                };
                departments.save(d);
                dept.put(n, d);
            }

            List<Employee> staff = new ArrayList<>();
            int no = 1;
            for (Person p : PEOPLE) {
                Employee e = new Employee();
                e.companyId = c.id;
                e.departmentId = dept.get(p.dept()).id;
                e.employeeNo = String.format("TL-%04d", no++);
                e.fullName = p.name();
                e.email = emailFor(p.name());
                e.position = p.position();
                e.citizen = p.citizen();
                e.basicSalary = BigDecimal.valueOf(p.basic()).setScale(2);
                e.marital = p.marital();
                e.children = p.children();
                int age = p.position().contains("Manager") || p.position().contains("Head") ? 38 + rnd.nextInt(10)
                        : p.position().contains("Supervisor") || p.position().contains("Senior") ? 32 + rnd.nextInt(10) : 23 + rnd.nextInt(14);
                e.birthDate = today.minusYears(age).minusDays(rnd.nextInt(360));
                if (p.citizen()) {
                    int serial = 1000 + rnd.nextInt(8999);
                    if ((serial % 2 == 1) != (p.gender() == 'M')) serial++;
                    e.icNo = e.birthDate.format(java.time.format.DateTimeFormatter.ofPattern("yyMMdd"))
                            + STATE_CODES[rnd.nextInt(STATE_CODES.length)] + String.format("%04d", serial % 10000);
                } else {
                    e.icNo = (char) ('A' + rnd.nextInt(8)) + String.format("%08d", rnd.nextInt(99_999_999));
                }
                int years = p.position().contains("Manager") || p.position().contains("Head") ? 4 + rnd.nextInt(6) : rnd.nextInt(7);
                e.joinDate = today.minusYears(years).minusDays(30 + rnd.nextInt(300));
                e.status = "ACTIVE";
                e.bankName = BANKS[rnd.nextInt(BANKS.length)];
                e.bankAccount = String.valueOf(1_000_000_000L + Math.abs(rnd.nextLong() % 8_999_999_999L));
                staff.add(e);
            }
            // one newcomer this month and one on probation, for the dashboard
            staff.get(3).joinDate = now.atDay(1);
            staff.get(31).joinDate = today.minusMonths(2);
            staff.get(31).status = "PROBATION";
            // a few Malaysians opted out of LINDUNG 24 Jam after it became voluntary
            for (Employee e : staff) {
                if (e.fullName.startsWith("Darren Chew") || e.fullName.startsWith("Wong Jia Hui") || e.fullName.startsWith("Low Kok Leong")) e.skbbkOptOut = true;
            }
            employees.saveAll(staff);

            Map<String, Employee> heads = new HashMap<>();
            for (Employee e : staff) {
                String dn = dept.entrySet().stream().filter(x -> x.getValue().id.equals(e.departmentId)).findFirst().orElseThrow().getKey();
                heads.putIfAbsent(dn, e);
            }
            for (var h : heads.entrySet()) {
                dept.get(h.getKey()).headEmployeeId = h.getValue().id;
                departments.save(dept.get(h.getKey()));
            }
            for (Employee e : staff) {
                Employee head = heads.values().stream().filter(h -> h.departmentId.equals(e.departmentId)).findFirst().orElseThrow();
                if (!head.id.equals(e.id)) e.managerId = head.id;
            }
            employees.saveAll(staff);

            // demo sign-ins: one per role
            user(c.id, byName(staff, "Aina Sofea"), "HR_ADMIN", true);
            user(c.id, byName(staff, "Siti Zulaikha"), "HR_ADMIN", false);
            user(c.id, byName(staff, "Hafiz Iskandar"), "MANAGER", true);
            user(c.id, byName(staff, "Daniel Lim"), "EMPLOYEE", true);

            // recurring allowances
            for (Employee e : staff) {
                String pos = e.position;
                if (pos.contains("Driver")) item(e, "MEAL", "Meal allowance", 150, true, null, true, true, true, false);
                if (pos.contains("Sales") || pos.contains("Account Manager") || pos.contains("Business Development")) {
                    item(e, "TRAVEL", "Travel allowance", 400, true, null, true, true, true, false);
                    item(e, "PHONE", "Phone allowance", 100, true, null, false, false, true, false);
                }
                if (pos.contains("Manager") || pos.contains("Head")) item(e, "CAR", "Car allowance", 800, true, null, true, true, true, false);
                if (pos.contains("Supervisor")) item(e, "RESP", "Responsibility allowance", 300, true, null, true, true, true, false);
                if (!e.citizen) item(e, "HOSTEL", "Hostel deduction", -150, true, null, false, false, false, false);
            }
            item(byName(staff, "Lee Chong Wei"), "LOAN", "Staff loan repayment", -200, true, null, false, false, false, false);

            List<LeaveType> lt = List.of(
                    leaveType(c.id, "AL", "Annual leave", 8, true, false),
                    leaveType(c.id, "MC", "Sick leave", 14, true, true),
                    leaveType(c.id, "HOSP", "Hospitalisation leave", 60, true, true),
                    leaveType(c.id, "MAT", "Maternity leave", 98, true, true),
                    leaveType(c.id, "PAT", "Paternity leave", 7, true, true),
                    leaveType(c.id, "UL", "Unpaid leave", 30, false, false));
            leaveTypes.saveAll(lt);

            categories.saveAll(List.of(
                    category(c.id, "Payroll and payslips", 16),
                    category(c.id, "Leave and attendance", 16),
                    category(c.id, "Claims and benefits", 24),
                    category(c.id, "Letters and documents", 24),
                    category(c.id, "Personal details", 24)));
            return c.id;
        });

        List<Employee> staff = employees.findByCompanyIdOrderByFullNameAsc(companyId);
        List<LeaveType> lt = leaveTypes.findByCompanyIdOrderByIdAsc(companyId);
        Map<String, Long> typeId = new HashMap<>();
        lt.forEach(t -> typeId.put(t.code, t.id));

        // leave history this year, plus a few pending and two people out today
        tx.executeWithoutResult(s -> {
            List<LeaveRequest> list = new ArrayList<>();
            for (Employee e : staff) {
                int n = 1 + rnd.nextInt(3);
                int alUsed = 0;
                for (int i = 0; i < n; i++) {
                    YearMonth m = now.minusMonths(1 + rnd.nextInt(6));
                    LocalDate start = nextWorkday(m.atDay(1 + rnd.nextInt(Math.max(1, m.lengthOfMonth() - 5))));
                    if (start.isBefore(e.joinDate)) continue;
                    boolean sick = rnd.nextInt(3) == 0;
                    int days = sick ? 1 + rnd.nextInt(2) : 1 + rnd.nextInt(3);
                    if (!sick && alUsed + days > 4) continue; // leave room so demo users can still apply
                    if (!sick) alUsed += days;
                    list.add(leave(e, typeId.get(sick ? "MC" : "AL"), start, days, "APPROVED", sick ? "Fever, MC attached" : pick(rnd, "Family matters", "Trip back to hometown", "Personal errand", "Short holiday", "Child's school event"), staff));
                }
            }
            LocalDate t = nextWorkday(today);
            list.add(leave(byName(staff, "Ravi a/l Chandran"), typeId.get("AL"), t, 2, "APPROVED", "Deepavali open house travel", staff));
            list.add(leave(byName(staff, "Nadia binti Abdullah"), typeId.get("MC"), t, 1, "APPROVED", "Clinic visit, MC attached", staff));
            list.add(leave(byName(staff, "Daniel Lim Wei Jie"), typeId.get("AL"), nextWorkday(today.plusDays(10)), 3, "PENDING", "Year-end trip to Penang", staff));
            list.add(leave(byName(staff, "Goh Boon Kiat"), typeId.get("AL"), nextWorkday(today.plusDays(6)), 1, "PENDING", "Moving house", staff));
            list.add(leave(byName(staff, "Mohd Rizal bin Hamid"), typeId.get("AL"), nextWorkday(today.plusDays(14)), 2, "PENDING", "Wedding of a relative", staff));
            list.add(leave(byName(staff, "Chloe Tan Xin Yi"), typeId.get("AL"), nextWorkday(today.plusDays(4)), 1, "PENDING", "Personal matters", staff));
            list.add(leave(byName(staff, "Hairul bin Nordin"), typeId.get("UL"), nextWorkday(now.atDay(15)), 2, "APPROVED", "Annual leave used up, family emergency", staff));
            crowdedBridgeDay(list, staff, typeId.get("AL"), today);
            leaves.saveAll(list);
        });

        // last month's overtime and claims went through the new workflows and were paid with last month's payroll
        tx.executeWithoutResult(s -> workflowHistory(companyId, staff, now.minusMonths(1), today, rnd));

        // payroll: locked months from January (at least six, so year-to-date PCB is right), then this month's draft
        int history = Math.max(6, now.getMonthValue() - 1);
        for (int back = history; back >= 0; back--) {
            YearMonth m = now.minusMonths(back);
            final YearMonth month = m;
            tx.executeWithoutResult(s -> {
                for (Employee e : staff) {
                    if (month.isBefore(now.minusMonths(1)) && (e.position.contains("Driver") || e.departmentId.equals(byName(staff, "Rosli bin Daud").departmentId) && !e.position.contains("Supervisor"))) {
                        if (rnd.nextInt(3) > 0) item(e, "OT", "Overtime", 120 + rnd.nextInt(30) * 10, false, month.toString(), false, true, true, false);
                    }
                }
                if (month.getMonthValue() == 12 || month.equals(now)) {
                    item(byName(staff, "Kavitha a/p Ramasamy"), "BONUS", "Performance bonus", 6800, false, month.toString(), true, false, true, true);
                    item(byName(staff, "Farid bin Azman"), "COMM", "Sales commission", 2400, false, month.toString(), true, true, true, false);
                }
                if (month.getMonthValue() % 3 == 0) item(byName(staff, "Arjun a/l Nair"), "COMM", "Quarterly sales incentive", 3500, false, month.toString(), true, true, true, true);
            });
            PayrollRun run = tx.execute(s -> payroll.create(companyId, month));
            tx.executeWithoutResult(s -> payroll.calculate(companyId, run.id));
            if (back > 0) {
                tx.executeWithoutResult(s -> {
                    for (Payslip p : payslips.findByRunIdOrderByIdAsc(run.id)) {
                        if (!p.acknowledged) payroll.acknowledge(companyId, run.id, p.id, "Reviewed and expected");
                    }
                    payroll.lock(companyId, run.id, null);
                    PayrollRun r = runs.findById(run.id).orElseThrow();
                    r.lockedBy = "Aina Sofea binti Rahman";
                    r.lockedAt = month.atDay(Math.min(26, month.lengthOfMonth())).atTime(16, 40).atZone(Time.MYT).toInstant();
                    runs.save(r);
                });
            }
        }

        // this month's overtime, claims, announcements and letters, then recalculate the draft so approved items are in it
        tx.executeWithoutResult(s -> workflowsNow(companyId, staff, today, rnd));
        runs.findByCompanyIdAndPeriod(companyId, now.toString()).ifPresent(r -> tx.executeWithoutResult(s -> payroll.calculate(companyId, r.id)));

        // attendance: the last 90 days and this morning
        tx.executeWithoutResult(s -> {
            List<AttendanceLog> list = new ArrayList<>();
            Set<String> onLeave = new HashSet<>();
            for (LeaveRequest l : leaves.findByCompanyIdOrderByCreatedAtDesc(companyId)) {
                if (!"APPROVED".equals(l.status)) continue;
                for (LocalDate d = l.startDate; !d.isAfter(l.endDate); d = d.plusDays(1)) onLeave.add(l.employeeId + ":" + d);
            }
            LocalDate d = today.minusDays(ATTENDANCE_DAYS);
            LocalTime nowTime = LocalTime.now(Time.MYT);
            while (!d.isAfter(today)) {
                if (Time.isWorkday(d)) {
                    for (Employee e : staff) {
                        if (onLeave.contains(e.id + ":" + d) || e.joinDate.isAfter(d)) continue;
                        if (rnd.nextInt(40) == 0) continue; // the odd absence
                        LocalTime in = LocalTime.of(8, 20).plusMinutes(rnd.nextInt(rnd.nextInt(8) == 0 ? 75 : 45));
                        if (d.equals(today) && in.isAfter(nowTime)) continue;
                        AttendanceLog a = new AttendanceLog();
                        a.companyId = companyId;
                        a.employeeId = e.id;
                        a.workDate = d;
                        a.clockIn = d.atTime(in).atZone(Time.MYT).toInstant();
                        LocalTime out = LocalTime.of(17, 55).plusMinutes(rnd.nextInt(70));
                        if (!d.equals(today) || out.isBefore(nowTime)) a.clockOut = d.atTime(out).atZone(Time.MYT).toInstant();
                        a.source = e.position.contains("Driver") ? "MOBILE" : "WEB";
                        a.location = e.position.contains("Driver") ? "Shah Alam depot" : e.departmentId.equals(byName(staff, "Rosli bin Daud").departmentId) ? "Shah Alam warehouse" : "HQ, Shah Alam";
                        list.add(a);
                    }
                }
                d = d.plusDays(1);
            }
            // plain JDBC batch: identity keys stop Hibernate from batching ~3,000 inserts
            jdbc.batchUpdate("insert into attendance_logs (company_id, employee_id, work_date, clock_in, clock_out, source, location) values (?,?,?,?,?,?,?)",
                    list, 500, (ps, a) -> {
                        ps.setLong(1, a.companyId);
                        ps.setLong(2, a.employeeId);
                        ps.setObject(3, a.workDate);
                        ps.setTimestamp(4, java.sql.Timestamp.from(a.clockIn));
                        ps.setTimestamp(5, a.clockOut == null ? null : java.sql.Timestamp.from(a.clockOut));
                        ps.setString(6, a.source);
                        ps.setString(7, a.location);
                    });
        });

        // helpdesk history
        tx.executeWithoutResult(s -> {
            Map<String, Long> cat = new HashMap<>();
            categories.findByCompanyIdOrderByIdAsc(companyId).forEach(x -> cat.put(x.name, x.id));
            AppUser aina = users.findFirstByCompanyIdAndRoleAndDemoTrue(companyId, "HR_ADMIN").orElseThrow();
            Long siti = users.findByCompanyIdAndRole(companyId, "HR_ADMIN").stream().filter(u -> u.displayName.startsWith("Siti")).map(u -> u.id).findFirst().orElse(aina.id);
            Instant n = Instant.now();
            int seq = 1001;
            Object[][] rows = {
                    // requester, category, subject, priority, status, hours ago, assignee(0 none,1 aina,2 siti), first message, reply
                    {"Daniel Lim Wei Jie", "Payroll and payslips", "Overtime from last month not in my payslip", "NORMAL", "WAITING", 30, 1,
                            "Hi, I did 6 hours OT on the 14th and 15th but my payslip only shows the basic. Can you check?",
                            "Thanks Daniel. Your supervisor submitted the OT after the cut-off, so it will be paid with this month's run. I've added it to the draft."},
                    {"Mohd Rizal bin Hamid", "Letters and documents", "Confirmation of employment letter for bank loan", "NORMAL", "IN_PROGRESS", 6, 2,
                            "I need an employer confirmation letter for my housing loan. The bank wants it this week.", null},
                    {"Nurul Ain binti Jaafar", "Leave and attendance", "Clock-in not recorded on Monday", "NORMAL", "OPEN", 3, 0,
                            "The scanner at the warehouse was down on Monday morning so my clock-in did not go through. I came in at 8.40.", null},
                    {"Priya a/p Subramaniam", "Claims and benefits", "Mileage claim for client visits", "LOW", "RESOLVED", 120, 1,
                            "Where do I submit mileage for client visits in Klang? Is it RM0.60 per km?",
                            "Hi Priya, no more paper forms: send it in ZENTRA under Claims, choose Mileage and enter the km. It is RM0.60/km, your manager approves it, and it is paid with the next payroll."},
                    {"Agus Santoso", "Payroll and payslips", "Hostel deduction amount", "NORMAL", "OPEN", 20, 0,
                            "Why is RM150 hostel deducted every month? I thought it was RM100.", null},
                    {"Chan Wai Kit", "Personal details", "Update bank account", "HIGH", "RESOLVED", 200, 2,
                            "I closed my old Public Bank account. Please pay my salary to my new Maybank account from this month.",
                            "Done, Wai Kit. The new account is on your profile and will be used from this month's run."},
                    {"Fatin Najwa binti Aziz", "Leave and attendance", "Maternity leave start date", "NORMAL", "WAITING", 48, 1,
                            "My EDD is in March. Can I start maternity leave two weeks before?",
                            "Yes. You are entitled to 98 days, and you can start up to 30 days before the expected date of delivery. Let me know the date you prefer."},
                    {"Saravanan a/l Raju", "Payroll and payslips", "EPF statement does not match payslip", "HIGH", "IN_PROGRESS", 26, 1,
                            "My EPF i-Akaun shows less than my payslip for September.", null},
                    {"Wong Jia Hui", "Letters and documents", "EA form for last year", "LOW", "CLOSED", 400, 2,
                            "Can I get a copy of my EA form for last year? I lost the email.",
                            "You can now download it yourself any time: Your space, Documents, Form EA. Closing this one."},
                    {"Syafiq bin Ramli", "Claims and benefits", "Dental claim limit", "LOW", "OPEN", 1, 0,
                            "What is the yearly limit for dental claims?", null}};
            for (Object[] r : rows) {
                Employee e = byName(staff, (String) r[0]);
                Ticket t = new Ticket();
                t.companyId = companyId;
                t.number = "HD-" + (seq++);
                t.requesterEmployeeId = e.id;
                t.categoryId = cat.get((String) r[1]);
                t.subject = (String) r[2];
                t.priority = (String) r[3];
                t.status = (String) r[4];
                Instant created = n.minusSeconds(3600L * (Integer) r[5]);
                t.createdAt = created;
                int sla = categories.findById(t.categoryId).map(x -> x.slaHours).orElse(16);
                t.slaDueAt = Time.addWorkingHours(created, "HIGH".equals(t.priority) ? sla / 2 : sla);
                int a = (Integer) r[6];
                t.assigneeUserId = a == 1 ? aina.id : a == 2 ? siti : null;
                if (r[8] != null) t.firstResponseAt = created.plusSeconds(3600L * 3);
                if ("RESOLVED".equals(t.status) || "CLOSED".equals(t.status)) t.resolvedAt = created.plusSeconds(3600L * 5);
                t.updatedAt = t.resolvedAt != null ? t.resolvedAt : t.firstResponseAt != null ? t.firstResponseAt : created;
                tickets.save(t);
                msg(t, e.fullName, "EMPLOYEE", (String) r[7], false, created);
                if (r[8] != null) {
                    String agent = a == 2 ? "Siti Zulaikha binti Omar" : "Aina Sofea binti Rahman";
                    msg(t, agent, "HR_ADMIN", (String) r[8], false, t.firstResponseAt);
                }
                if ("IN_PROGRESS".equals(t.status)) {
                    msg(t, "Aina Sofea binti Rahman", "HR_ADMIN", "Internal: checking against the EPF Form A submitted for that month.", true, created.plusSeconds(3600));
                }
            }
        });
        log.info("Demo tenant seeded: {} employees", staff.size());
    }

    // ------------------------------------------------------------------ workflows that replaced paper forms

    private static final String[] OT_REASONS = {"Late delivery run to Port Klang", "Year-end stock count", "Covering a driver on MC",
            "Urgent customer shipment", "Truck breakdown, waited for tow", "Peak season loading"};

    private boolean otEligible(Employee e) {
        return e.position.contains("Driver") || e.position.contains("Storekeeper") || e.position.contains("Forklift") || e.position.contains("Warehouse Assistant")
                || e.position.contains("Picker") || e.position.contains("Packer") || e.position.contains("Dispatch") || e.position.contains("Executive") && e.basicSalary.intValue() <= 4500;
    }

    private void workflowHistory(Long companyId, List<Employee> staff, YearMonth m, LocalDate today, Random rnd) {
        Employee hafiz = byName(staff, "Hafiz Iskandar");
        for (Employee e : staff) {
            if (!otEligible(e) || e.joinDate.isAfter(m.atDay(1)) || e.fullName.startsWith("Daniel Lim")) continue;
            int days = 2 + rnd.nextInt(4);
            Set<LocalDate> used = new HashSet<>();
            for (int i = 0; i < days; i++) {
                LocalDate d = m.atDay(1 + rnd.nextInt(m.lengthOfMonth()));
                if (!used.add(d) || d.isAfter(today)) continue;
                ot(e, d, BigDecimal.valueOf(2 + rnd.nextInt(5)).add(rnd.nextBoolean() ? new BigDecimal("0.5") : BigDecimal.ZERO),
                        OT_REASONS[rnd.nextInt(OT_REASONS.length)], "APPROVED", hafiz.fullName, d.plusDays(2));
            }
        }
        for (Employee e : staff) {
            if (rnd.nextInt(4) != 0) continue;
            LocalDate d = nextWorkday(m.atDay(3 + rnd.nextInt(20)));
            if (e.position.contains("Sales") || e.position.contains("Account") || e.position.contains("Executive")) {
                claim(e, "MILEAGE", d, "Client visits, Shah Alam and Klang", null, BigDecimal.valueOf(60 + rnd.nextInt(180)), "APPROVED", today);
            } else {
                claim(e, rnd.nextBoolean() ? "TOLL_PARKING" : "MEDICAL", d, rnd.nextBoolean() ? "Parking at KLIA cargo" : "GP clinic visit, fever",
                        BigDecimal.valueOf(15 + rnd.nextInt(60)), null, "APPROVED", today);
            }
        }
    }

    private void workflowsNow(Long companyId, List<Employee> staff, LocalDate today, Random rnd) {
        Employee hafiz = byName(staff, "Hafiz Iskandar");
        YearMonth now = YearMonth.from(today);
        // Daniel's overtime from last month was approved late, after November was locked: it is paid this month (see his ticket)
        YearMonth last = now.minusMonths(1);
        Employee daniel = byName(staff, "Daniel Lim Wei Jie");
        ot(daniel, nextWorkday(last.atDay(14)), new BigDecimal("3"), "Month-end dispatch backlog", "APPROVED", hafiz.fullName, today);
        ot(daniel, nextWorkday(last.atDay(17)), new BigDecimal("3"), "Month-end dispatch backlog", "APPROVED", hafiz.fullName, today);

        // this month so far: drivers and warehouse staff, approved and waiting
        List<LocalDate> sofar = new ArrayList<>();
        for (LocalDate d = now.atDay(1); !d.isAfter(today); d = d.plusDays(1)) sofar.add(d);
        int i = 0;
        for (Employee e : staff) {
            if (!otEligible(e) || e.id.equals(daniel.id) || e.joinDate.isAfter(today)) continue;
            if (sofar.isEmpty() || rnd.nextInt(3) == 0) continue;
            LocalDate d = sofar.get(rnd.nextInt(sofar.size()));
            boolean ops = e.departmentId.equals(hafiz.departmentId);
            String status = ops && i++ % 2 == 0 ? "PENDING" : "APPROVED";
            ot(e, d, BigDecimal.valueOf(2 + rnd.nextInt(3)), OT_REASONS[rnd.nextInt(OT_REASONS.length)], status, status.equals("APPROVED") ? hafiz.fullName : null, today);
        }

        // claims: waiting for the department head, waiting for HR, approved (paid this month), rejected with a reason
        Object[][] cl = {
                {"Mohd Rizal bin Hamid", "TOLL_PARKING", 3, "Toll, Shah Alam to Port Klang and back", 38.40, null, "PENDING_MANAGER"},
                {"Goh Boon Kiat", "MILEAGE", 5, "Site visit to the new Bukit Raja depot", null, 84.0, "PENDING_MANAGER"},
                {"Nadia binti Abdullah", "MEALS", 6, "Lunch with Sinar Logistics, route review", 126.80, null, "PENDING_MANAGER"},
                {"Daniel Lim Wei Jie", "MEDICAL", 8, "Section 7 health clinic, flu", 45.00, null, "PENDING_MANAGER"},
                {"Priya a/p Subramaniam", "MILEAGE", 4, "Client visits in Klang", null, 132.0, "PENDING_HR"},
                {"Farid bin Azman", "MEALS", 9, "Dinner with Hup Seng purchasing team", 168.50, null, "PENDING_HR"},
                {"Lee Chong Wei", "PHONE", 12, "Mobile bill, November (work line)", 68.00, null, "PENDING_HR"},
                {"Ravi a/l Chandran", "TOLL_PARKING", 10, "Parking at Westports for an inspection", 24.00, null, "APPROVED"},
                {"Khairul Anuar bin Mat", "OTHER", 11, "Replacement walkie-talkie battery", 89.90, null, "APPROVED"},
                {"Azman bin Sulaiman", "MEALS", 7, "Meals during Johor outstation run", 240.00, null, "REJECTED"}};
        for (Object[] r : cl) {
            Employee e = byName(staff, (String) r[0]);
            LocalDate d = today.minusDays((Integer) r[2]);
            while (!Time.isWorkday(d)) d = d.minusDays(1);
            ExpenseClaim c = claim(e, (String) r[1], d, (String) r[3], r[4] == null ? null : BigDecimal.valueOf((Double) r[4]),
                    r[5] == null ? null : BigDecimal.valueOf((Double) r[5]), (String) r[6], today);
            if ("REJECTED".equals(c.status)) {
                c.comment = "Over the RM200 monthly meal limit. Send RM200 with the receipt, or ask HR to approve the extra.";
                claims.save(c);
            }
        }

        // announcements, with who has read them
        Long[] ids = {
                announce(companyId, "Claims and overtime are now in ZENTRA", """
                        From 1 December, paper claim forms and OT slips are no longer accepted.

                        • Claims: open Claims, take a photo of the receipt and send it. Your department head approves, HR checks, and it is paid with the next payroll.
                        • Overtime: log it under Overtime the day after. Your manager approves it and the pay is worked out at Employment Act rates.

                        Please read this and tap "I have read this" so we know everyone has seen it.""", true, true, today.minusDays(2)),
                announce(companyId, "Office closed on 11 and 25 December", """
                        The office and warehouse are closed on Friday 11 December (Sultan of Selangor's Birthday) and Friday 25 December (Christmas Day).
                        Anyone rostered on those days is paid overtime at three times the hourly rate.""", false, false, today.minusDays(5)),
                announce(companyId, "Your 2026 Form EA will be in ZENTRA", """
                        Once December's payroll is locked, your Form EA for 2026 will be ready under Documents. You can already open a draft to check the figures.""", false, false, today.minusDays(9)),
                announce(companyId, "LINDUNG 24 Jam is now voluntary", """
                        Since 10 July 2026, Malaysian employees may choose whether to contribute to SOCSO's LINDUNG 24 Jam accident cover (SKBBK). It stays compulsory for non-Malaysian staff.
                        If you want to opt out, open a ticket under Ask HR. Please acknowledge that you have read this.""", true, false, today.minusDays(60))};
        List<Object[]> reads = new ArrayList<>();
        for (Employee e : staff) {
            boolean demoEmployee = e.fullName.startsWith("Daniel Lim");
            if (!demoEmployee && rnd.nextInt(10) < 6) reads.add(new Object[]{ids[0], e.id});
            if (rnd.nextInt(10) < 5) reads.add(new Object[]{ids[1], e.id});
            if (rnd.nextInt(10) < 4) reads.add(new Object[]{ids[2], e.id});
            if (demoEmployee || rnd.nextInt(10) < 9) reads.add(new Object[]{ids[3], e.id});
        }
        jdbc.batchUpdate("insert into announcement_reads (announcement_id, employee_id) values (?, ?) on conflict do nothing", reads);

        // letters people generated for themselves
        letter(companyId, byName(staff, "Chan Wai Kit"), "SALARY_CONFIRMATION", "The Manager, Maybank Bandar Baru Klang", "Car loan application", today.minusDays(12));
        letter(companyId, byName(staff, "Nurul Ain binti Jaafar"), "EMPLOYMENT_CONFIRMATION", null, "Rental of a house in Shah Alam", today.minusDays(20));
    }

    private void ot(Employee e, LocalDate d, BigDecimal hours, String reason, String status, String approver, LocalDate decided) {
        OvertimeRules.Price p = OvertimeRules.price(e.basicSalary, d, hours);
        OvertimeRequest o = new OvertimeRequest();
        o.companyId = e.companyId;
        o.employeeId = e.id;
        o.workDate = d;
        o.hours = hours;
        o.dayType = p.dayType();
        o.multiplier = p.multiplier();
        o.hourlyRate = p.hourlyRate();
        o.amount = p.amount();
        o.reason = reason;
        o.status = status;
        o.createdAt = d.plusDays(1).atTime(9, 10).atZone(Time.MYT).toInstant();
        if (!"PENDING".equals(status)) {
            o.approverName = approver;
            LocalDate on = decided.isBefore(d) ? d : decided.isAfter(Time.today()) ? Time.today() : decided;
            o.decidedAt = on.atTime(11, 30).atZone(Time.MYT).toInstant();
        }
        overtime.save(o);
    }

    private ExpenseClaim claim(Employee e, String category, LocalDate d, String description, BigDecimal amount, BigDecimal km, String status, LocalDate today) {
        ExpenseClaim c = new ExpenseClaim();
        c.companyId = e.companyId;
        c.employeeId = e.id;
        c.category = category;
        c.expenseDate = d;
        c.description = description;
        if (category.equals("MILEAGE")) {
            c.km = km.setScale(1, RoundingMode.HALF_UP);
            c.amount = c.km.multiply(ClaimPolicy.MILEAGE_RATE).setScale(2, RoundingMode.HALF_UP);
        } else {
            c.amount = amount.setScale(2, RoundingMode.HALF_UP);
            c.receiptName = "receipt-" + d + ".pdf";
            c.receiptType = "application/pdf";
        }
        c.status = status;
        Instant sent = d.plusDays(1).atTime(10, 0).atZone(Time.MYT).toInstant();
        c.createdAt = sent;
        String head = departments.findById(e.departmentId).map(x -> x.headEmployeeId).flatMap(employees::findById).map(x -> x.fullName).orElse("Department head");
        if (!status.equals("PENDING_MANAGER")) {
            c.managerName = head;
            c.managerAt = sent.plus(java.time.Duration.ofHours(20));
        }
        if (status.equals("APPROVED") || status.equals("REJECTED")) {
            c.hrName = "Aina Sofea binti Rahman";
            c.hrAt = sent.plus(java.time.Duration.ofHours(30));
        }
        claims.save(c);
        if (c.receiptName != null) receipts.save(new ClaimReceipt(c.id, receiptPdf(e, c)));
        return c;
    }

    /** A small, clearly fictional receipt so the receipt viewer has something to show. */
    private static byte[] receiptPdf(Employee e, ExpenseClaim c) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        com.lowagie.text.Document doc = new com.lowagie.text.Document(new com.lowagie.text.Rectangle(226, 340), 18, 18, 18, 18);
        com.lowagie.text.pdf.PdfWriter.getInstance(doc, out);
        doc.open();
        com.lowagie.text.Font b = com.lowagie.text.FontFactory.getFont(com.lowagie.text.FontFactory.COURIER_BOLD, 10);
        com.lowagie.text.Font f = com.lowagie.text.FontFactory.getFont(com.lowagie.text.FontFactory.COURIER, 8.5f);
        String merchant = switch (c.category) {
            case "TOLL_PARKING" -> "TOLL AND PARKING (DEMO)";
            case "MEDICAL" -> "DEMO CLINIC";
            case "MEALS" -> "DEMO RESTAURANT";
            case "PHONE" -> "DEMO MOBILE";
            default -> "DEMO HARDWARE STORE";
        };
        doc.add(new com.lowagie.text.Paragraph(merchant, b));
        doc.add(new com.lowagie.text.Paragraph("Sample receipt for the ZENTRA demo\n--------------------------------", f));
        doc.add(new com.lowagie.text.Paragraph("Date   " + c.expenseDate + "\nItem   " + c.description + "\n--------------------------------", f));
        doc.add(new com.lowagie.text.Paragraph("TOTAL  RM " + c.amount.toPlainString(), b));
        doc.add(new com.lowagie.text.Paragraph("\nPaid by card\nThank you", f));
        doc.close();
        return out.toByteArray();
    }

    private Long announce(Long companyId, String title, String body, boolean ack, boolean pinned, LocalDate on) {
        Announcement a = new Announcement();
        a.companyId = companyId;
        a.title = title;
        a.body = body.strip();
        a.authorName = "Aina Sofea binti Rahman";
        a.requiresAck = ack;
        a.pinned = pinned;
        a.createdAt = on.atTime(9, 0).atZone(Time.MYT).toInstant();
        announcements.save(a);
        return a.id;
    }

    private void letter(Long companyId, Employee e, String kind, String addressee, String purpose, LocalDate on) {
        Letter l = new Letter();
        l.companyId = companyId;
        l.employeeId = e.id;
        l.kind = kind;
        l.addressee = addressee;
        l.purpose = purpose;
        l.code = "ZL-DEMO-" + String.format("%04d", e.id % 10000);
        l.basicSalary = e.basicSalary;
        l.position = e.position;
        l.createdAt = on.atTime(15, 20).atZone(Time.MYT).toInstant();
        letters.save(l);
    }

    private void msg(Ticket t, String author, String role, String body, boolean internal, Instant at) {
        TicketMessage m = new TicketMessage();
        m.companyId = t.companyId;
        m.ticketId = t.id;
        m.authorName = author;
        m.authorRole = role;
        m.body = body;
        m.internal = internal;
        m.createdAt = at;
        messages.save(m);
    }

    private LeaveRequest leave(Employee e, Long typeId, LocalDate start, int workdays, String status, String reason, List<Employee> staff) {
        start = nextWorkday(start);
        LocalDate end = start;
        int counted = 1;
        while (counted < workdays) {
            end = end.plusDays(1);
            if (Holidays.isWorkingDay(end)) counted++;
        }
        LeaveRequest l = new LeaveRequest();
        l.companyId = e.companyId;
        l.employeeId = e.id;
        l.leaveTypeId = typeId;
        l.startDate = start;
        l.endDate = end;
        l.days = BigDecimal.valueOf(workdays);
        l.reason = reason;
        l.status = status;
        l.createdAt = start.minusDays(7).atTime(10, 0).atZone(Time.MYT).toInstant();
        if (!"PENDING".equals(status)) {
            Employee approver = e.managerId == null ? byName(staff, "Aina Sofea") : staff.stream().filter(x -> x.id.equals(e.managerId)).findFirst().orElse(e);
            l.approverName = approver.fullName;
            l.decidedAt = l.createdAt.plusSeconds(3600 * 5);
        }
        return l;
    }

    /**
     * The classic leave problem: half of Operations wants the same "bridge" day between a holiday and the weekend.
     * Four are already approved and a fifth is waiting, so the team sits exactly at its minimum cover and approving the
     * fifth would take it below. The calendar, the break planner and the leave approvals all show it.
     */
    private void crowdedBridgeDay(List<LeaveRequest> list, List<Employee> staff, Long alType, LocalDate today) {
        LocalDate bridge = null;
        for (LocalDate d = today.plusDays(7); d.isBefore(today.plusDays(90)) && bridge == null; d = d.plusDays(1)) {
            if (!Holidays.isWorkingDay(d)) continue;
            boolean beforeHoliday = Holidays.isHoliday(d.plusDays(1)) && !Holidays.isWorkingDay(d.plusDays(2));
            boolean afterHoliday = Holidays.isHoliday(d.minusDays(1)) && !Holidays.isWorkingDay(d.minusDays(2));
            if (beforeHoliday || afterHoliday) bridge = d;
        }
        if (bridge == null) return;
        LocalDate day = bridge;
        Long ops = byName(staff, "Hafiz Iskandar").departmentId;
        List<Employee> team = staff.stream()
                .filter(e -> e.departmentId.equals(ops) && !e.fullName.startsWith("Hafiz") && !e.fullName.startsWith("Daniel Lim")
                        && !e.joinDate.isAfter(today))
                .filter(e -> list.stream().noneMatch(l -> l.employeeId.equals(e.id) && !l.startDate.isAfter(day) && !l.endDate.isBefore(day)))
                .limit(5).toList();
        String why = Holidays.name(day.plusDays(1)).or(() -> Holidays.name(day.minusDays(1))).map(n -> "Long weekend for " + n).orElse("Long weekend");
        for (int i = 0; i < team.size(); i++) {
            LeaveRequest l = leave(team.get(i), alType, day, 1, i < 4 ? "APPROVED" : "PENDING", why, staff);
            l.createdAt = today.minusDays(10 - i).atTime(9, 30).atZone(Time.MYT).toInstant();
            if (l.decidedAt != null) l.decidedAt = l.createdAt.plusSeconds(3600 * 3);
            list.add(l);
        }
    }

    private static LocalDate nextWorkday(LocalDate d) {
        while (!Holidays.isWorkingDay(d)) d = d.plusDays(1);
        return d;
    }

    private void item(Employee e, String code, String label, int amount, boolean recurring, String period, boolean epf, boolean socso, boolean pcb, boolean additional) {
        SalaryItem i = new SalaryItem();
        i.companyId = e.companyId;
        i.employeeId = e.id;
        i.code = code;
        i.label = label;
        i.amount = BigDecimal.valueOf(amount).setScale(2);
        i.recurring = recurring;
        i.period = period;
        i.epf = epf;
        i.socso = socso;
        i.pcb = pcb;
        i.additional = additional;
        salaryItems.save(i);
    }

    private void user(Long companyId, Employee e, String role, boolean demo) {
        AppUser u = new AppUser();
        u.companyId = companyId;
        u.employeeId = e.id;
        u.email = e.email;
        u.passwordHash = encoder.encode(UUID.randomUUID().toString());
        u.role = role;
        u.displayName = e.fullName;
        u.demo = demo;
        users.save(u);
    }

    private static LeaveType leaveType(Long cid, String code, String name, int days, boolean paid, boolean doc) {
        LeaveType t = new LeaveType();
        t.companyId = cid;
        t.code = code;
        t.name = name;
        t.daysPerYear = days;
        t.paid = paid;
        t.needsDocument = doc;
        return t;
    }

    private static TicketCategory category(Long cid, String name, int sla) {
        TicketCategory c = new TicketCategory();
        c.companyId = cid;
        c.name = name;
        c.slaHours = sla;
        return c;
    }

    private static Employee byName(List<Employee> staff, String prefix) {
        return staff.stream().filter(e -> e.fullName.startsWith(prefix)).findFirst().orElseThrow(() -> new IllegalStateException("No " + prefix));
    }

    private static String emailFor(String name) {
        String[] w = name.toLowerCase(Locale.ROOT).replaceAll("\\b(binti|bin|a/p|a/l)\\b", " ").replaceAll("[^a-z ]", "").trim().split("\\s+");
        return (w.length > 1 ? w[0] + "." + w[1] : w[0]) + "@teraju.demo";
    }

    private static String pick(Random r, String... s) {
        return s[r.nextInt(s.length)];
    }
}
