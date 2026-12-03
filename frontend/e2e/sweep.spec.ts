import { expect, Page, test } from "@playwright/test";
import { apiJson, Role, signIn } from "./helpers";

/**
 * QA sweep: every page each role can reach, on a desktop and on a phone. Each page must render a heading,
 * finish loading, show no broken values, log no errors, and never scroll sideways on a phone.
 */

const BROKEN = /\bNaN\b|\bundefined\b|Invalid Date|\[object Object\]|\bnull\b|RM\s*-?Infinity/;
// Malay words that would mean a screen was not translated (names and the company name are allowed)
const MALAY = /\b(gaji|cuti|tuntutan|borang|pekerja|majikan|kehadiran|pengumuman|potongan|cukai|sila|anda)\b/i;

async function pagesFor(page: Page, role: Role): Promise<string[]> {
  const common = ["/inbox", "/announcements", "/me", "/me/payslips", "/me/leave", "/me/overtime", "/me/claims", "/me/documents", "/me/tickets"];
  const mine = await apiJson<{ id: number }[]>(page.request, "/me/payslips");
  const own = mine.length ? [`/payslips/${mine[0].id}`] : [];
  if (role === "EMPLOYEE") return [...common, ...own];
  const people = await apiJson<{ id: number }[]>(page.request, "/employees");
  const team = ["/team", "/leave", "/leave/calendar", "/overtime", "/claims", "/employees", `/employees/${people[0].id}`];
  if (role === "MANAGER") return [...team, ...common, ...own];
  const runs = await apiJson<{ id: number; period: string; status: string }[]>(page.request, "/payroll/runs");
  const locked = runs.find((r) => r.status === "LOCKED")!;
  const run = await apiJson<{ payslips: { id: number }[] }>(page.request, `/payroll/runs/${runs[0].id}`);
  const tickets = await apiJson<{ id: number }[]>(page.request, "/tickets");
  return [
    "/dashboard", "/employees", `/employees/${people[0].id}`, "/employees/new", "/departments", "/payroll", `/payroll/${runs[0].id}`,
    `/payroll/${locked.id}`, `/payslips/${run.payslips[0].id}`, "/leave", "/leave/calendar", "/overtime", "/claims", "/attendance",
    "/helpdesk", `/helpdesk/${tickets[0].id}`, "/announcements", "/documents", "/reports", `/reports/statutory?period=${locked.period}`,
    "/audit", "/settings", ...common,
  ];
}

for (const role of ["HR_ADMIN", "MANAGER", "EMPLOYEE"] as Role[]) {
  for (const device of ["desktop", "phone"] as const) {
    test(`sweep: every ${role.toLowerCase().replace("_", " ")} page on a ${device}`, async ({ page }) => {
      test.setTimeout(240_000);
      if (device === "phone") await page.setViewportSize({ width: 390, height: 844 });
      await signIn(page, role);
      const problems: string[] = [];
      let current = "";
      page.on("pageerror", (e) => problems.push(`${current}: ${e.message}`));
      page.on("console", (m) => {
        if (m.type() === "error" && !/favicon|status of 4\d\d/.test(m.text())) problems.push(`${current}: console ${m.text()}`);
      });
      for (const path of await pagesFor(page, role)) {
        current = path;
        await page.goto(path);
        await expect(page.locator("h1").first(), path).toBeVisible();
        await expect(page.getByRole("status").filter({ hasText: /Loading|Gathering|Building/ }), path).toHaveCount(0, { timeout: 20_000 });
        const text = await page.locator("main").innerText();
        const broken = text.match(BROKEN);
        if (broken) problems.push(`${path}: shows "${broken[0]}"`);
        const malay = text.match(MALAY);
        if (malay) problems.push(`${path}: untranslated word "${malay[0]}"`);
        if (await page.getByText(/Request failed|Something went wrong|Application error/).count()) problems.push(`${path}: error message on screen`);
        if (device === "phone") {
          const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
          if (overflow > 1) problems.push(`${path}: scrolls sideways by ${overflow}px on a phone`);
        }
      }
      expect(problems, problems.join("\n")).toEqual([]);
    });
  }
}

test("sweep: every link in the navigation opens a page for each role", async ({ page }) => {
  test.setTimeout(180_000);
  for (const role of ["HR_ADMIN", "MANAGER", "EMPLOYEE"] as Role[]) {
    await signIn(page, role);
    await page.goto("/inbox");
    const nav = page.getByRole("navigation", { name: "Main" }).first();
    const hrefs = await nav.locator("a[href^='/']").evaluateAll((as) => [...new Set(as.map((a) => a.getAttribute("href")!))]);
    expect(hrefs.length, role).toBeGreaterThan(5);
    for (const href of hrefs) {
      const r = await page.request.get(href);
      expect(r.status(), `${role} ${href}`).toBe(200);
    }
  }
});

test("sweep: public pages on a phone and a desktop", async ({ page }) => {
  for (const size of [{ width: 390, height: 844 }, { width: 1440, height: 900 }]) {
    await page.setViewportSize(size);
    for (const path of ["/?stay=1", "/calculator", "/verify"]) {
      await page.goto(path);
      await expect(page.locator("h1").first(), path).toBeVisible();
      const text = await page.locator("body").innerText();
      expect(text, path).not.toMatch(BROKEN);
      expect(text, path).not.toMatch(MALAY);
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      expect(overflow, `${path} at ${size.width}px`).toBeLessThanOrEqual(1);
    }
  }
});
