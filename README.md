# ZENTRA — Workforce & Payroll OS

Payroll and HR for Malaysian SMEs. ZENTRA calculates EPF, SOCSO, EIS, SKBBK and PCB for every employee, explains each figure in eleven steps, and wraps it in the everyday HR work around payroll: people records, leave, attendance and an HR helpdesk with SLAs.

**Live demo:** https://zentra-hr.vercel.app (no sign-up; pick HR admin, manager or employee)
The API runs on a free instance that sleeps when idle, so the first request after a quiet spell can take up to a minute.

![Payslip with its calculation trace](docs/screens/payslip-trace.png)

## What it does

| Area | What you can do in the demo |
| --- | --- |
| Payroll | Calculate a month for 48 staff, review flags (variance over 20%, unpaid leave, below the upcoming minimum wage), lock the run, download payslip PDFs |
| Statutory engine | EPF Third Schedule wage bands, PERKESO assumed wage with the RM6,000 ceiling, EIS, SKBBK (Lindung 24 Jam), LHDN computerised PCB with year-to-date figures, HRD Corp levy |
| Versioned rules | Rule sets 2025.10, 2026.06, 2027.06 and 2028.06. Each payslip stores the version that produced it |
| Payslip verification | Every locked payslip gets a code that a bank or landlord can check on a public page |
| Leave | Employment Act entitlements by length of service, balance checks, manager approval, team calendar. Unpaid leave flows into payroll |
| Attendance | Web clock-in and clock-out, daily view with late, absent and on-leave status |
| Helpdesk | Employees ask HR about pay or leave. Working-hour SLAs, assignment, internal notes hidden from employees |
| Reports | Payroll register, statutory summary per month (KWSP, PERKESO, LHDN, HRD Corp) with CSV export, workforce make-up |
| Controls | Role-based access (HR admin, manager, employee), tenant isolation on every query, append-only audit log |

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

GitHub Actions runs on every push:

* Engine unit tests: reference cases checked against the KWSP, PERKESO and LHDN schedules.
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
