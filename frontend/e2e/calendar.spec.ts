import { expect, test } from "@playwright/test";
import { apiJson, expectHealthy, signIn, watchErrors } from "./helpers";

test("HR sees holidays, money dates and team cover on one calendar", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "HR_ADMIN");
  await page.goto("/calendar");
  await expectHealthy(page);
  await expect(page.locator("h1")).toHaveText("Calendar");
  await expect(page.getByRole("button", { name: "Pay and statutory" })).toBeVisible();
  await expect(page.getByRole("link", { name: /\.ics/ })).toHaveAttribute("href", /\/api\/calendar\/ics\?from=/);

  // a day opens in the side panel with links back to the pages that handle each item
  const view = await apiJson<{ events: { kind: string; date: string; title: string }[] }>(page.request, "/calendar");
  const pay = view.events.find((e) => e.kind === "PAYDAY")!;
  await page.getByRole("button", { name: new RegExp(`^\\w+ ${Number(pay.date.slice(8))} `) }).first().click();
  await expect(page.getByText(pay.title, { exact: true }).last()).toBeVisible();

  await page.getByRole("tab", { name: "Team cover" }).click();
  await expect(page.getByText("Days to watch")).toBeVisible();
  check();
});

test("an employee plans a long weekend and lands on a filled-in leave form", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  await page.goto("/calendar?tab=plan");
  await expect(page.getByText(/Operations needs at least \d+%/)).toBeVisible();
  const apply = page.getByRole("link", { name: "Apply" }).first();
  await expect(apply).toBeVisible();
  const href = (await apply.getAttribute("href"))!;
  const from = new URL(href, "http://x").searchParams.get("from")!;
  await apply.click();
  await expect(page).toHaveURL(/\/me\/leave\?/);
  await expect(page.locator('input[type="date"]').first()).toHaveValue(from);
  await expect(page.getByText(/working days? charged/)).toBeVisible();
  check();
});

test("a public holiday inside leave is not charged", async ({ page }) => {
  await signIn(page, "EMPLOYEE");
  const types = await apiJson<{ id: number; code: string }[]>(page.request, "/leave/types");
  const al = types.find((t) => t.code === "AL")!;
  const p = await apiJson<{ workingDays: number; holidays: { name: string }[] }>(page.request, `/calendar/preview?start=2027-01-21&end=2027-01-25&leaveTypeId=${al.id}`);
  expect(Number(p.workingDays)).toBe(2);
  expect(p.holidays.map((h) => h.name)).toEqual(["Thaipusam"]);
});

test("a manager sees what approving each request does to team cover", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "MANAGER");
  await page.goto("/leave");
  await expect(page.locator("h1")).toHaveText("Leave approvals");
  await expect(page.getByText(/If approved: Operations would be \d+ of \d+ at work/).first()).toBeVisible();
  check();
});
