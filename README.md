# ZENTRA — Workforce & Payroll OS

Payroll and HR for Malaysian SMEs. ZENTRA calculates EPF, SOCSO, EIS, SKBBK and PCB for every employee, explains each figure in eleven steps, and wraps it in the everyday HR work around payroll: people records, leave, attendance and an HR helpdesk with SLAs.

**Live demo:** https://zentra-hr.vercel.app (no sign-up; pick HR admin, manager or employee)
The API runs on a free instance. A scheduled GitHub Action pings it every 10 minutes so it does not fall asleep; if it ever does, the first request can take up to a minute.

![Payslip with its calculation trace](docs/screens/payslip-trace.png)

## What it does

| Area | What you can do in the demo |
| --- | --- |
| Payroll | Calculate a month for 48 staff, review flags (variance over 20%, unpaid leave, below the upcoming minimum wage), lock the run, download payslip PDFs |
| Statutory engine | EPF Third Schedule wage bands, SOCSO assumed wage with the RM6,000 ceiling, EIS, SKBBK (LINDUNG 24 Jam accident cover), LHDN computerised PCB with year-to-date figures, HRD Corp levy |
| Versioned rules | Rule sets 2025.10, 2026.06, 2027.06, 2028.06 and 2031.06. Each payslip stores the version that produced it |
| Payslip verification | Every locked payslip gets a code that a bank or landlord can check on a public page |
| Leave | Employment Act entitlements by length of service, balance checks, manager approval. Public holidays inside leave are not charged. Unpaid leave flows into payroll |
| Calendar | One calendar for everything with a date: Selangor public holidays with replacement days worked out automatically, leave, overtime, pay day, statutory payment deadlines with the amounts, Employment Act service milestones, helpdesk deadlines and announcements. Each item links to the page that handles it, and the month exports to Google Calendar or Outlook (.ics) |
| Attendance | Web clock-in and clock-out, daily view with late, absent and on-leave status |
| Helpdesk | Employees ask HR about pay or leave. Working-hour SLAs, assignment, internal notes hidden from employees |
| Reports | Payroll register, statutory summary per month (EPF, SOCSO, LHDN, HRD Corp) with CSV export, workforce make-up |
| Controls | Role-based access (HR admin, manager, employee), tenant isolation on every query, append-only audit log |

### Paper and chat replaced by workflows

| Before | In ZENTRA |
| --- | --- |
| Paper OT slips, overtime worked out with a calculator | Staff log overtime with the pay shown before they send it (basic ÷ 26 ÷ 8, then 1.5× on a working day, 2× on Sunday, 3× on a public holiday). Overtime is capped at the legal 104 hours a month. The manager approves, and the amount goes into that month's payroll as SOCSO and EIS wages, taxable, but not EPF wages |
| Claim forms with stapled receipts, checked at month end | Staff photograph the receipt, and the policy limit is checked when the claim is sent. Mileage is RM0.60/km, toll and parking RM300 a month, meals RM200, outpatient medical RM500 a year. The claim goes to the department head, then HR, and is reimbursed with the next payroll, untaxed. Duplicates are refused |
| Form EA typed into Excel every February | Built from the year's payslips. Each employee downloads their own; it stays a draft until December is locked |
| Confirmation letters edited in Word for bank loans | Staff create the letter themselves, as a PDF with a code the bank can check on the public verify page |
| Notices lost in the WhatsApp group | Announcements that can ask for an acknowledgement, so HR sees exactly who has not read a policy |
| Opening every page to find out what is pending | One inbox per person, badges in the navigation, and Ctrl+K to jump to any page, task or employee |
| Half the team asking for the same day before a long weekend, found out after approving | Each department has a minimum share that must be at work. Leave approvals, the inbox and the team cover view show what approving a request would do to the team, with the names of those already off |
| Counting on a wall calendar for the best days to take off | The break planner finds the leave days that buy the longest break around Selangor holidays, checks each one against the team's cover and the leave balance, and opens the leave form already filled in. The leave form itself shows the days charged, the holidays skipped and a bridge day worth adding |
| Remembering the 15th for EPF, SOCSO, EIS, PCB and the HRD levy | The calendar puts each month's statutory payments on the 15th with the amounts from the locked payroll, and warns when the 15th or pay day falls on a weekend or public holiday |

## Architecture

```
Browser ──> Next.js on Vercel ──(BFF proxy, JWT in httpOnly cookie)──> Spring Boot API on Render ──> PostgreSQL on Neon
                                                                         │
                                                                         ├─ PayrollEngine (pure Java, no framework)
                                                                         ├─ Flyway migrations
                                                                         └─ OpenPDF payslips
```

* **Backend:** Java 21, Spring Boot 3.3, Spring Security (stateless JWT, method security), Spring Data JPA, Flyway, PostgreSQL, OpenPDF, springdoc OpenAPI.
* **Frontend:** Next.js 15 (App Router), React 19, TypeScript, Tailwind CSS 4, IBM Plex. The browser only talks to the Next.js server; it attaches the token, so scripts on the page never see it.
* **Statutory engine:** `backend/src/main/java/my/zentra/statutory`. A pure function from pay inputs to a result plus a trace. It has no Spring dependency and its own unit tests.
* **Demo tenant:** a deterministic seed (fixed random seed) builds Teraju Logistik Sdn Bhd with 48 staff, locked payroll from January, leave, attendance and tickets. It rebuilds itself daily.

## Tests and CI

The latest full QA pass (262 exploratory API checks, a page-by-page sweep for every role on desktop and phone, and the bugs it found) is written up in [docs/QA.md](docs/QA.md).

GitHub Actions runs on every push:

* Engine unit tests: reference cases checked against the EPF, SOCSO and LHDN schedules.
* An end-to-end API test on a real PostgreSQL. It seeds the demo, then walks each role: dashboard, payroll calculation, flag review, the lock that is refused while flags are open, locking, the payslip PDF, public verification, leave approval, helpdesk tickets and access rules.
* A production build of the frontend.

## Screens

| | |
| --- | --- |
| ![Landing](docs/screens/landing.png) | ![HR overview](docs/screens/dashboard.png) |
| ![Payroll run review](docs/screens/payroll-run.png) | ![Statutory rules](docs/screens/statutory-rules.png) |
| ![Helpdesk](docs/screens/helpdesk.png) | ![Manager view](docs/screens/manager.png) |

## Run it locally

```bash
# API (needs Java 21 and an empty PostgreSQL database)
cd backend
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/zentra \
SPRING_DATASOURCE_USERNAME=zentra SPRING_DATASOURCE_PASSWORD=zentra \
mvn spring-boot:run

# Web
cd frontend
npm install
API_URL=http://localhost:8080 npm run dev
```

API docs are served at `/swagger-ui.html`.

## Deployment

* API: Render web service from `backend/Dockerfile` (free plan, Singapore, health check `/actuator/health/liveness`). Environment: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `JWT_SECRET`, `DEMO_RESET_KEY`, `PUBLIC_URL`.
* Database: Neon PostgreSQL (Singapore).
* Web: Vercel, root directory `frontend`, environment `API_URL`.

## Notes

The rates follow the schedules published for 2026. This is a portfolio project, not tax advice, and the demo company and people are fictional.

Built by Mohamad Amirul Asyraf.
