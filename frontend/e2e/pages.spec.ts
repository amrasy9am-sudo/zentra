import { expect, test } from "@playwright/test";
import { apiJson, expectHealthy, signIn, watchErrors } from "./helpers";

test("HR admin can open every screen without errors", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "HR_ADMIN");
  const runs = await apiJson<{ id: number; period: string; status: string }[]>(page.request, "/payroll/runs");
  const locked = runs.find((r) => r.status === "LOCKED")!;
  const run = await apiJson<{ payslips: { id: number }[] }>(page.request, `/payroll/runs/${locked.id}`);
  const employees = await apiJson<{ id: number }[]>(page.request, "/employees");
  const tickets = await apiJson<{ id: number }[]>(page.request, "/tickets");

  const pages: [string, string | RegExp][] = [
    ["/dashboard", "Overview"],
    ["/employees", "People"],
    [`/employees/${employees[0].id}`, /./],
    ["/employees/new", "Add employee"],
    ["/departments", "Departments"],
    ["/payroll", "Payroll"],
    [`/payroll/${locked.id}`, /Payroll for/],
    [`/payslips/${run.payslips[0].id}`, /./],
    ["/leave", "Leave"],
    ["/leave/calendar", /Who is away/],
    ["/attendance", "Attendance"],
    ["/helpdesk", "Helpdesk"],
    [`/helpdesk/${tickets[0].id}`, /./],
    ["/reports", /Reports/],
    [`/reports/statutory?period=${locked.period}`, /Statutory summary/],
    ["/audit", "Audit log"],
    ["/settings", "Statutory rules"],
    ["/me", /Hi, Aina/],
    ["/me/payslips", "My payslips"],
    ["/me/leave", "My leave"],
    ["/me/tickets", "Ask HR"],
    ["/inbox", "Inbox"],
    ["/overtime", "Overtime"],
    ["/claims", "Claims"],
    ["/announcements", "Announcements"],
    ["/documents", "EA forms and letters"],
    ["/me/overtime", "My overtime"],
    ["/me/claims", "My claims"],
    ["/me/documents", "Documents"],
  ];
  for (const [path, title] of pages) {
    await page.goto(path);
    await expect(page.locator("h1").first(), path).toContainText(title);
    await expectHealthy(page);
  }
  check();
});

test("manager screens load and stay inside the department", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "MANAGER");
  for (const [path, title] of [["/team", /Good (morning|afternoon), Hafiz/], ["/leave", "Leave approvals"], ["/leave/calendar", /Who is away/], ["/employees", "People"], ["/me", /Hi, Hafiz/], ["/inbox", "Inbox"], ["/overtime", "Overtime approvals"], ["/claims", "Claim approvals"], ["/announcements", "Announcements"]] as const) {
    await page.goto(path);
    await expect(page.locator("h1").first(), path).toContainText(title);
    await expectHealthy(page);
  }
  await expect(page.getByRole("link", { name: "Payroll" })).toHaveCount(0);
  await page.goto("/employees");
  await expect(page.getByRole("columnheader", { name: "Basic salary" })).toHaveCount(0);
  check();
});

test("employee screens load and HR-only screens are refused", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  for (const [path, title] of [["/me", /Hi, Daniel/], ["/me/payslips", "My payslips"], ["/me/leave", "My leave"], ["/me/tickets", "Ask HR"], ["/inbox", "Inbox"], ["/me/overtime", "My overtime"], ["/me/claims", "My claims"], ["/me/documents", "Documents"], ["/announcements", "Announcements"]] as const) {
    await page.goto(path);
    await expect(page.locator("h1").first(), path).toContainText(title);
    await expectHealthy(page);
  }
  const nav = page.getByRole("navigation", { name: "Main" }).first();
  await expect(nav.getByRole("link", { name: "Payroll" })).toHaveCount(0);
  await expect(nav.getByRole("link", { name: "People" })).toHaveCount(0);
  // typing an HR address shows the API's refusal instead of data
  await page.goto("/dashboard");
  await expect(page.getByText("You do not have access to this.")).toBeVisible();
  check();
});
