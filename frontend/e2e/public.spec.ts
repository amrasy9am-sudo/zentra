import { expect, test } from "@playwright/test";
import { apiJson, signIn, watchErrors } from "./helpers";

test("landing page shows a live calculation and sign-in choices", async ({ page }) => {
  const check = watchErrors(page);
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "Payroll that shows its working." })).toBeVisible();
  await expect(page.getByText("Server ready")).toBeVisible();
  const trace = page.getByLabel("Live calculation");
  await expect(trace.getByText("Validate")).toBeVisible();
  await expect(trace.locator("ol > li")).toHaveCount(11);
  const before = await trace.getByText("Take-home").locator("..").innerText();
  await page.getByLabel("Basic salary in ringgit").fill("6500");
  await expect(async () => {
    expect(await trace.getByText("Take-home").locator("..").innerText()).not.toBe(before);
  }).toPass();
  await expect(page.getByRole("button", { name: /Aina Sofea/ })).toBeVisible();
  await expect(page.getByRole("button", { name: /Hafiz Iskandar/ })).toBeVisible();
  await expect(page.getByRole("button", { name: /Daniel Lim/ })).toBeVisible();
  check();
});

test("signing in from the landing page opens the right home for each role", async ({ page }) => {
  const check = watchErrors(page);
  for (const [who, path] of [["Aina Sofea", "/dashboard"], ["Hafiz Iskandar", "/team"], ["Daniel Lim", "/me"]] as const) {
    await page.goto("/");
    await page.getByRole("button", { name: new RegExp(who) }).click();
    await expect(page).toHaveURL(new RegExp(`${path}$`));
    await expect(page.locator("h1").first()).toBeVisible();
    await page.getByRole("button", { name: "Sign out" }).first().click();
    await expect(page).toHaveURL(/\/$/);
  }
  check();
});

test("app pages send signed-out visitors to the landing page", async ({ page }) => {
  await page.goto("/payroll");
  await expect(page).toHaveURL(/\/\?next=%2Fpayroll$/);
});

test("salary calculator matches the payroll engine and reacts to every input", async ({ page }) => {
  const check = watchErrors(page);
  await page.goto("/calculator");
  await page.getByLabel("Basic salary (RM)").fill("4500");
  await page.getByLabel("Fixed allowance (RM)").fill("300");
  await page.getByLabel("Month", { exact: true }).fill("2026-01");
  // January 2026, single, RM4,800 gross: PCB 98.00, take-home 4,140.75 (see PayrollEngineTest)
  await expect(page.getByText("RM 98.00")).toBeVisible();
  await expect(page.getByText("RM 4,140.75")).toBeVisible();
  await page.getByLabel("Month", { exact: true }).fill("2026-12");
  await expect(page.getByText("SKBBK 35.65")).toBeVisible();
  await page.getByLabel("Opted out of LINDUNG 24 Jam").check();
  await expect(page.getByText("SKBBK 0.00")).toBeVisible();
  await page.getByLabel("Malaysian citizen").uncheck();
  await expect(page.getByText(/Non-Malaysian, band wage/)).toBeVisible();
  check();
});

test("payslip verification accepts a real code and rejects a made-up one", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  const slips = await apiJson<{ verificationCode: string; period: string }[]>(page.request, "/me/payslips");
  const code = slips[0].verificationCode;
  await page.goto("/verify");
  await page.getByLabel("Verification code").fill("ZT-AAAA-BBBB");
  await page.getByRole("button", { name: "Check" }).click();
  await expect(page.getByText(/No published payslip has this code/)).toBeVisible();
  await page.getByLabel("Verification code").fill(code);
  await page.getByRole("button", { name: "Check" }).click();
  await expect(page.getByText("Genuine payslip")).toBeVisible();
  await expect(page.getByText("Teraju Logistik Sdn Bhd")).toBeVisible();
  await page.goto(`/verify?code=${code}`);
  await expect(page.getByText("Genuine payslip")).toBeVisible();
  check();
});

test("an expired demo session is renewed instead of throwing the visitor out", async ({ page, context }) => {
  await context.addCookies([
    { name: "zt_token", value: "stale.token.value", url: "http://localhost:3000" },
    { name: "zt_user", value: JSON.stringify({ role: "HR_ADMIN", name: "Old", employeeId: 1 }), url: "http://localhost:3000" },
  ]);
  // the landing page sends a signed-in visitor straight to their home, and the proxy signs them in again
  await page.goto("/");
  await expect(page).toHaveURL(/\/dashboard$/);
  await expect(page.locator("h1")).toHaveText("Overview");
  // the landing page is still reachable on purpose
  await page.goto("/?stay=1");
  await expect(page.getByText("Server ready")).toBeVisible();
});

test("a signed-in visitor who opens the landing page goes straight back to work", async ({ page }) => {
  await signIn(page, "EMPLOYEE");
  await page.goto("/");
  await expect(page).toHaveURL(/\/me$/);
  await page.goto("/?next=%2Fme%2Fclaims");
  await expect(page).toHaveURL(/\/me\/claims$/);
});
