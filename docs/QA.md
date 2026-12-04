# QA report

Date: 3 December 2026. Build: the `main` branch at the commit that adds this file.
Scope: every feature for every role (HR admin, manager, employee), from sign-in to Form EA, on desktop and phone.

## How it was tested

| Layer | What runs | Where |
| --- | --- | --- |
| Statutory engine | 38 unit tests: official SOCSO and EIS rows, EPF Third Schedule bands, PCB reference cases, overtime rates, the HRD levy base | `backend/src/test/.../statutory` |
| Calendar logic | 8 unit tests: Selangor holidays and the replacement-day rule, the break planner | `backend/src/test/.../calendar` |
| API, end to end | 45 tests against a real PostgreSQL: each role's journey, business rules, permissions, every payslip adding up, the workflows, the calendar for each role | `ApiFlowTest`, `ApiRulesTest`, `WorkflowTest`, `CalendarApiTest` |
| API, exploratory QA | 262 checks of permissions, data scoping, validation, arithmetic and robustness | `qa/api_qa.py` (run against any stack) |
| Browser | 36 Playwright tests on the production build: every flow, plus a sweep of every page for every role on desktop and phone | `frontend/e2e` |

The backend tests and browser tests run in GitHub Actions on every push. The exploratory script is run by hand:
`python3 qa/api_qa.py http://localhost:8080` against a freshly seeded stack.

## Exploratory API checks

| Area | Checks | Passed |
| --- | --- | --- |
| Sign-in and sessions | 8 | 8 |
| Permissions (each HR-only action tried as manager and employee; each shared page as all three) | 76 | 76 |
| Data scoping (managers stay in their department, employees see only their own records) | 20 | 20 |
| Payroll arithmetic (every payslip and run total, spot checks against the official schedules) | 20 | 20 |
| Payroll workflow (duplicate runs, locking rules, PDFs, verification codes) | 9 | 9 |
| Employees (validation, duplicates, salary changes, LINDUNG 24 Jam) | 16 | 16 |
| Leave (weekends, overlaps, balances, half days, approvals, cancelling) | 14 | 14 |
| Attendance | 3 | 3 |
| Overtime (rates, limits, approvals) | 16 | 16 |
| Claims (receipts, limits, duplicates, two-step approval) | 18 | 18 |
| Announcements | 8 | 8 |
| Form EA and letters | 7 | 7 |
| Helpdesk (internal notes, status changes) | 10 | 10 |
| Inbox (badge counts match the underlying lists) | 4 | 4 |
| Calendar (scoping per role, holidays in leave, planner, cover checks, .ics, minimum cover rules) | 24 | 24 |
| Robustness (malformed JSON, wrong types, unknown addresses, SQL-like input) | 9 | 9 |
| **Total** | **262** | **262** |

The API log showed no server errors (HTTP 500) during the run.

## Browser sweep

For each role, every page the role can reach was opened on a 1440 px desktop and a 390 px phone, along with the public pages.
Each page had to:

* show its heading and finish loading;
* show no broken values (`NaN`, `undefined`, `null`, `Invalid Date`) and no untranslated Malay text;
* log no console errors;
* never scroll sideways on a phone.

Every link in each role's navigation also had to open.

## Bugs found and fixed

| # | Found by | Problem | Fix |
| --- | --- | --- | --- |
| 1 | API QA | A manager could open the profile of anyone in the company by changing the address (name, age, marital status, children) | Managers open profiles in their own department only; employees only their own |
| 2 | API QA | The same IC number or email could be registered twice | Duplicate IC or email is refused and names the existing record; the department must belong to the company |
| 3 | API QA | A manager or employee posting an empty form to an HR-only action got validation messages (400) instead of "no access" (403) | HR-only areas are refused at the security layer, before the request body is read |
| 4 | Browser sweep | Eight pages scrolled sideways on a phone because a wide table stretched its panel | Panels and grid columns can shrink; wide tables scroll inside their panel |
| 5 | Browser flow | The clock-in test sometimes chose a button before the page had loaded | The test waits for the page to settle |
| 6 | Earlier pass | Letter PDF failed (wrong table name); SLA counts differed between the inbox and the overview; "Paid" shown for payroll not yet paid | Fixed before this pass, covered by tests |
| 7 | Calendar work | A public holiday inside a leave request was taken from the balance (only weekends were skipped) | Leave counts Monday to Friday minus Selangor public holidays, including replacement days |

## Checked and confirmed correct

These looked wrong at first and turned out to follow the rules:

* **PCB under RM10.** For RM3,500 single, no PCB is deducted from January to October. The RM20 for the year is then caught up as RM10 in November and RM10 in December, as the LHDN formula requires. Monthly amounts under RM10 are not deducted; they are carried forward.
* **EIS for RM2,900.** It is RM5.70, from the RM2,800.01 to RM2,900 band of the official table.
* **Closing a ticket.** An employee may close their own ticket. Changing its status otherwise, or assigning it, stays with HR.

## Language

Every screen, PDF (payslip, Form EA, letters), message and demo record is in English. The company name Teraju Logistik Sdn Bhd and people's names are unchanged.

Official names with no common English form are kept and explained in English:

* LHDN, the Inland Revenue Board;
* LINDUNG 24 Jam, SOCSO's 24-hour accident cover (SKBBK).

The search box (Ctrl+K) also understands common Malay words, such as *cuti* or *tuntutan*, so staff can search either way.

## Known limits

* **Public holidays.** Overtime uses fixed-date holidays every year, plus the movable and special 2026 holidays declared for Selangor. The movable dates for 2027 must be added once they are gazetted.
* **Overtime and PCB.** Overtime is treated as normal remuneration for PCB. Some employers classify it as additional remuneration.
* **The keep-awake ping.** It depends on GitHub's scheduler, which can run a few minutes late, and GitHub stops it after 60 days without commits to the repository.
