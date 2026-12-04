import { expect, test } from "@playwright/test";
import { apiJson, signIn, watchErrors } from "./helpers";

test.describe.configure({ mode: "serial" });

test("HR reviews every payroll flag and locks the month", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "HR_ADMIN");
  await page.goto("/payroll");
  const banner = page.getByRole("link", { name: /Review flags|Review and lock/ });
  await banner.click();
  await expect(page.locator("h1")).toContainText("Payroll for");
  const lockButton = page.getByRole("button", { name: /^Lock / });
  await expect(lockButton).toBeDisabled();

  // clear the flags one by one
  const buttons = page.getByRole("button", { name: "Mark reviewed" });
  for (let left = await buttons.count(); left > 0; left--) {
    await buttons.first().click();
    await expect(buttons).toHaveCount(left - 1);
  }
  await expect(page.getByText("Every flag has been reviewed")).toBeVisible();
  await expect(lockButton).toBeEnabled();

  await lockButton.click();
  const dialog = page.getByRole("dialog");
  const phrase = (await dialog.locator(".num.font-semibold").innerText()).trim();
  await expect(dialog.getByRole("button", { name: "Lock and publish" })).toBeDisabled();
  await dialog.getByRole("textbox").fill("LOCK WRONG");
  await expect(dialog.getByRole("button", { name: "Lock and publish" })).toBeDisabled();
  await dialog.getByRole("textbox").fill(phrase.toLowerCase());
  await dialog.getByRole("button", { name: "Lock and publish" }).click();
  await expect(page.getByText(/locked\. Payslips are now visible/)).toBeVisible();
  await expect(page.locator("h1")).toContainText("Locked");
  await expect(page.getByRole("link", { name: "Statutory summary" })).toBeVisible();

  // the payslip PDF downloads
  await page.getByRole("row").nth(1).click();
  await expect(page).toHaveURL(/\/payslips\/\d+$/);
  const href = await page.getByRole("link", { name: "Download PDF" }).getAttribute("href");
  const pdf = await page.request.get(href!);
  expect(pdf.status()).toBe(200);
  expect(pdf.headers()["content-type"]).toContain("application/pdf");
  expect((await pdf.body()).subarray(0, 4).toString()).toBe("%PDF");
  await expect(page.getByText("How this was calculated")).toBeVisible();
  check();
});

test("employee applies for leave, manager approves, employee sees it", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  await page.goto("/me/leave");
  await page.getByLabel("Leave type").selectOption({ label: "Sick leave" });
  // next Wednesday at least three weeks out, so it never collides with seeded leave
  const d = new Date();
  d.setDate(d.getDate() + 21);
  while (d.getDay() !== 3) d.setDate(d.getDate() + 1);
  // and not a public holiday, which would not be charged as leave
  const to = new Date(d);
  to.setDate(to.getDate() + 35);
  const cal = await apiJson<{ events: { kind: string; date: string }[] }>(page.request, `/calendar?from=${d.toISOString().slice(0, 10)}&to=${to.toISOString().slice(0, 10)}`);
  const holidays = new Set(cal.events.filter((e) => e.kind === "HOLIDAY").map((e) => e.date));
  while (holidays.has(d.toISOString().slice(0, 10))) d.setDate(d.getDate() + 7);
  const day = d.toISOString().slice(0, 10);
  await page.getByLabel("From", { exact: true }).fill(day);
  await page.getByLabel("Reason", { exact: true }).fill("Dental appointment");
  await expect(page.getByText(/1 working day/)).toBeVisible();
  await page.getByRole("button", { name: "Send request" }).click();
  await expect(page.getByText("Sent to your manager.")).toBeVisible();
  const row = page.getByRole("row").filter({ hasText: "Sick leave" }).filter({ hasText: "Pending" }).first();
  await expect(row).toBeVisible();

  await signIn(page, "MANAGER");
  await page.goto("/team");
  const pending = page.getByRole("row").filter({ hasText: "Daniel Lim" }).filter({ hasText: "Dental appointment" });
  await pending.getByRole("button", { name: "Approve" }).click();
  await expect(page.getByText(/Approved Daniel/)).toBeVisible();

  await signIn(page, "EMPLOYEE");
  await page.goto("/me/leave");
  await expect(page.getByRole("row").filter({ hasText: "Sick leave" }).filter({ hasText: "Approved" }).first()).toBeVisible();
  check();
});

test("manager has to give a reason to reject, and the reason is shown on the request", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "MANAGER");
  await page.goto("/leave");
  const row = page.getByRole("row").filter({ has: page.getByRole("button", { name: "Reject" }) }).first();
  const who = (await row.getByRole("cell").first().innerText()).trim();
  await row.getByRole("button", { name: "Reject" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByRole("button", { name: "Reject request" })).toBeDisabled();
  await dialog.getByRole("textbox").fill("Short-staffed that week, please pick another day");
  await dialog.getByRole("button", { name: "Reject request" }).click();
  await expect(page.getByText(new RegExp(`Rejected ${who.split(" ")[0]}`))).toBeVisible();
  await page.getByRole("tab", { name: /All/ }).click();
  const rejected = page.getByRole("row").filter({ hasText: who }).filter({ hasText: "Rejected" }).first();
  await expect(rejected.getByText("Short-staffed that week, please pick another day")).toBeVisible();
  check();
});

test("employee asks HR, HR replies and resolves, employee sees the reply", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  await page.goto("/me/tickets");
  await page.getByLabel("About").selectOption({ label: "Payroll and payslips" });
  await page.getByLabel("Subject", { exact: true }).fill("EPF amount question");
  await page.getByLabel("Details", { exact: true }).fill("Why is my EPF RM495 this month?");
  await page.getByRole("button", { name: "Send to HR" }).click();
  await expect(page).toHaveURL(/\/helpdesk\/\d+$/);
  const url = page.url();
  await expect(page.locator("h1")).toHaveText("EPF amount question");

  await signIn(page, "HR_ADMIN");
  await page.goto(url);
  await page.getByLabel("Message").fill("Checking the band, internal only");
  await page.getByLabel("Internal note").check();
  await page.getByRole("button", { name: "Add note" }).click();
  await expect(page.getByText("internal note, not visible to the employee")).toBeVisible();
  await page.getByLabel("Message").fill("EPF is 11% of the RM4,500 wage band, which is RM495.");
  await page.getByRole("button", { name: "Send reply" }).click();
  await expect(page.getByText("EPF is 11% of the RM4,500 wage band")).toBeVisible();
  await page.getByRole("button", { name: "Resolve" }).click();
  await expect(page.getByText(/Resolved\./)).toBeVisible();

  await signIn(page, "EMPLOYEE");
  await page.goto(url);
  await expect(page.getByText("EPF is 11% of the RM4,500 wage band")).toBeVisible();
  await expect(page.getByText("Checking the band, internal only")).toHaveCount(0);
  await page.getByRole("button", { name: /close it/ }).click();
  await expect(page.getByText(/Closed\./)).toBeVisible();
  check();
});

test("HR adds an employee, changes the salary and records a LINDUNG 24 Jam opt-out", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "HR_ADMIN");
  await page.goto("/employees/new");
  await page.getByLabel("Full name as in IC").fill("Nur Iman binti Test");
  await page.getByLabel("IC number").fill("990412-10-5522");
  await expect(page.getByText("Date of birth 1999-04-12")).toBeVisible();
  await page.getByLabel("Position", { exact: true }).fill("Payroll Clerk");
  await page.getByLabel("Department").selectOption({ label: "Finance" });
  await page.getByLabel("Basic salary (RM)").fill("1500");
  await page.getByRole("button", { name: "Add employee" }).click();
  await expect(page.getByText(/must be at least the minimum wage/)).toBeVisible();
  await page.getByLabel("Basic salary (RM)").fill("2600");
  await page.getByRole("button", { name: "Add employee" }).click();
  await expect(page).toHaveURL(/\/employees\/\d+$/);
  await expect(page.locator("h1")).toContainText("Nur Iman binti Test");
  await expect(page.getByText("Probation")).toBeVisible();

  await page.getByRole("button", { name: "Change salary" }).click();
  await page.getByLabel("New basic salary (RM)").fill("2900");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Basic salary updated")).toBeVisible();
  await expect(page.getByText("2,900.00").first()).toBeVisible();

  await page.getByRole("button", { name: "Record opt-out" }).click();
  await expect(page.getByText(/opted out of LINDUNG 24 Jam/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Record opt-in" })).toBeVisible();

  await page.goto("/audit");
  await expect(page.getByText(/Basic salary 2600(\.00)? → 2900/)).toBeVisible();
  check();
});

test("employee clocks in and the button switches to clock out", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  await page.goto("/me");
  const clockIn = page.getByRole("button", { name: "Clock in" });
  const clockOut = page.getByRole("button", { name: "Clock out" });
  // wait until the page knows today's state before deciding which button to press
  await expect(clockIn.or(clockOut).or(page.getByText(/In at \d\d:\d\d, out at/))).toBeVisible();
  if (await clockIn.isVisible()) {
    await clockIn.click();
    await expect(page.getByText("Clocked in. Have a good day.")).toBeVisible();
    await expect(clockOut).toBeVisible();
  }
  if (await clockOut.isVisible()) {
    await clockOut.click();
    await expect(page.getByText("Clocked out. See you tomorrow.")).toBeVisible();
  }
  await expect(page.getByText(/In at \d\d:\d\d, out at \d\d:\d\d\./)).toBeVisible();
  check();
});

test("role switcher moves between the three views", async ({ page }) => {
  await signIn(page, "HR_ADMIN");
  await page.goto("/dashboard");
  await page.getByRole("button", { name: "Manager" }).first().click();
  await expect(page).toHaveURL(/\/team$/);
  await page.getByRole("button", { name: "Employee" }).first().click();
  await expect(page).toHaveURL(/\/me$/);
});

test("the layout works on a phone", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await signIn(page, "HR_ADMIN");
  await page.goto("/dashboard");
  await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Helpdesk" }).last().click();
  await expect(page).toHaveURL(/\/helpdesk$/);
  await expect(page.locator("h1")).toHaveText("Helpdesk");
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(overflow, "page scrolls sideways on a phone").toBeLessThanOrEqual(1);
});
