import { expect, test } from "@playwright/test";
import { apiJson, signIn, watchErrors } from "./helpers";

test.describe.configure({ mode: "serial" });

const RUN = Date.now().toString(36);
const today = () => new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });
/** A 1x1 PNG, standing in for a phone photo of a receipt. */
const PNG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==", "base64");

test("Ctrl+K jumps to pages, tasks and people", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "HR_ADMIN");
  await page.goto("/dashboard");
  // the shortcut is wired up once the page is interactive
  await expect(page.locator("h1")).toHaveText("Overview");
  await page.waitForLoadState("networkidle");
  await page.keyboard.press("Control+k");
  const box = page.getByRole("combobox", { name: "Search" });
  await expect(box).toBeFocused();
  await box.fill("claims");
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL(/\/claims$/);

  await page.getByRole("button", { name: /Search or jump to/ }).click();
  await page.getByRole("combobox", { name: "Search" }).fill("daniel lim");
  await expect(page.getByRole("option", { name: /Daniel Lim Wei Jie/ })).toBeVisible();
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL(/\/employees\/\d+$/);
  await expect(page.locator("h1")).toContainText("Daniel Lim");
  check();
});

test("navigation badges and the inbox show what is waiting", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "MANAGER");
  const inbox = await apiJson<{ total: number; counts: Record<string, number> }>(page.request, "/inbox");
  await page.goto("/inbox");
  await expect(page.locator("h1")).toHaveText("Inbox");
  const nav = page.getByRole("navigation", { name: "Main" }).first();
  await expect(nav.getByRole("link", { name: /^Inbox/ })).toContainText(String(inbox.total));
  if (inbox.counts["/overtime"]) await expect(nav.getByRole("link", { name: /Overtime approvals/ })).toContainText(String(inbox.counts["/overtime"]));
  await page.getByRole("link", { name: /overtime request/ }).first().click();
  await expect(page).toHaveURL(/\/overtime$/);
  check();
});

test("overtime: employee logs it with the pay worked out, manager approves", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  const mine = await apiJson<{ workDate: string; status: string }[]>(page.request, "/overtime?mine=true");
  // a working day in the last two weeks with no overtime logged yet
  const d = new Date(today() + "T00:00:00");
  let day = "";
  for (let i = 1; i < 30; i++) {
    d.setDate(d.getDate() - 1);
    const iso = d.toLocaleDateString("en-CA");
    if (d.getDay() % 6 !== 0 && !mine.some((o) => o.workDate === iso && o.status !== "CANCELLED" && o.status !== "REJECTED")) {
      day = iso;
      break;
    }
  }
  await page.goto("/me/overtime");
  await page.getByLabel("Date worked").fill(day);
  await page.getByLabel("Hours beyond normal").fill("2.5");
  await page.getByLabel("What was it for?").fill(`Night loading ${RUN}`);
  // basic 4,500 / 26 / 8 = 21.63 an hour, 1.5x on a working day
  await expect(page.getByText(/2\.5 h × RM21\.63 × 1\.5 = RM81\.13/)).toBeVisible();
  await page.getByRole("button", { name: "Send for approval" }).click();
  await expect(page.getByText("Sent to your manager for approval.")).toBeVisible();

  await signIn(page, "MANAGER");
  await page.goto("/overtime");
  const row = page.getByRole("row").filter({ hasText: `Night loading ${RUN}` });
  await row.getByRole("button", { name: "Approve" }).click();
  await expect(page.getByText(/Approved Daniel/)).toBeVisible();

  await signIn(page, "EMPLOYEE");
  await page.goto("/me/overtime");
  await expect(page.getByRole("row").filter({ hasText: `Night loading ${RUN}` }).getByText("Approved")).toBeVisible();
  check();
});

test("claims: receipt photo, department head, then HR; approved claims go into payroll", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  await page.goto("/me/claims");
  await page.getByLabel("What for").selectOption("TOLL_PARKING");
  await expect(page.getByText(/Limit RM300 a month/)).toBeVisible();
  await page.getByLabel("Amount (RM)").fill("17.40");
  await page.getByLabel("Description").fill(`Parking at Westports ${RUN}`);
  await page.getByRole("button", { name: "Send claim" }).click();
  await expect(page.getByText(/need a photo of the receipt/)).toBeVisible();
  await page.getByLabel("Receipt photo or PDF").setInputFiles({ name: "receipt.png", mimeType: "image/png", buffer: PNG });
  await page.getByRole("button", { name: "Send claim" }).click();
  await expect(page.getByText("Claim sent. You can follow it below.")).toBeVisible();
  await expect(page.getByRole("listitem").filter({ hasText: `Parking at Westports ${RUN}` })).toContainText("Department head");

  await signIn(page, "MANAGER");
  await page.goto("/claims");
  const row = page.getByRole("row").filter({ hasText: `Parking at Westports ${RUN}` });
  await row.getByRole("button", { name: "Receipt" }).click();
  await expect(page.getByTitle("Receipt")).toBeVisible();
  await page.getByRole("dialog").getByRole("button", { name: "Approve" }).click();
  await expect(page.getByText("Approved. It now goes to HR.")).toBeVisible();

  await signIn(page, "HR_ADMIN");
  await page.goto("/claims");
  await page.getByRole("row").filter({ hasText: `Parking at Westports ${RUN}` }).getByRole("button", { name: "Approve" }).click();
  await expect(page.getByText("Approved. It will be paid with the next payroll.")).toBeVisible();

  // the next calculation of an open run pays it; the employee can follow that
  const runs = await apiJson<{ id: number; status: string }[]>(page.request, "/payroll/runs");
  const open = runs.find((r) => r.status !== "LOCKED");
  if (open) {
    expect((await page.request.post(`/api/payroll/runs/${open.id}/calculate`)).status()).toBe(200);
    await signIn(page, "EMPLOYEE");
    await page.goto("/me/claims");
    await expect(page.getByRole("listitem").filter({ hasText: `Parking at Westports ${RUN}` })).toContainText(/In \w{3} \d{4} payroll/);
  }
  check();
});

test("announcements: HR asks for an acknowledgement and sees who has read it", async ({ page }) => {
  const check = watchErrors(page);
  const title = `Playwright notice ${Date.now()}`;
  await signIn(page, "HR_ADMIN");
  await page.goto("/announcements?new=1");
  await page.getByLabel("Title").fill(title);
  await page.getByLabel("Message").fill("Please confirm you have seen this test notice.");
  await page.getByLabel(/Ask everyone to acknowledge/).check();
  await page.getByRole("button", { name: "Post" }).click();
  await expect(page.getByText("Posted. Everyone sees it in their inbox.")).toBeVisible();

  await signIn(page, "EMPLOYEE");
  await page.goto("/inbox");
  await page.getByRole("link", { name: new RegExp(`Read and acknowledge: ${title}`) }).click();
  await expect(page).toHaveURL(/\/announcements$/);
  const post = page.getByRole("article").filter({ hasText: title });
  await post.getByRole("button", { name: "I have read this" }).click();
  await expect(page.getByText("Thanks, HR can see you have read it.")).toBeVisible();
  await expect(post.getByText("Acknowledged")).toBeVisible();

  await signIn(page, "HR_ADMIN");
  await page.goto("/announcements");
  await page.getByRole("article").filter({ hasText: title }).getByRole("button", { name: /Read by 1 of/ }).click();
  await expect(page.getByRole("dialog").getByText("Daniel Lim Wei Jie")).toBeVisible();
  check();
});

test("documents: Form EA downloads, a bank letter is created and can be verified", async ({ page }) => {
  const check = watchErrors(page);
  await signIn(page, "EMPLOYEE");
  await page.goto("/me/documents");
  await expect(page.getByRole("heading", { name: /Form EA \d{4}/ })).toBeVisible();
  await expect(page.getByText("PCB deducted and paid to LHDN")).toBeVisible();
  const ea = await page.request.get(`/api/documents/ea/${today().slice(0, 4)}/pdf`);
  expect(ea.status()).toBe(200);
  expect((await ea.body()).subarray(0, 4).toString()).toBe("%PDF");

  await page.getByLabel("Kind of letter").selectOption("SALARY_CONFIRMATION");
  await page.getByLabel("Addressed to").fill("The Manager, Playwright Bank");
  await page.getByLabel("Purpose").fill("Car loan");
  const popup = page.waitForEvent("popup");
  await page.getByRole("button", { name: "Create letter" }).click();
  await (await popup).close();
  await expect(page.getByText("Your letter is ready.")).toBeVisible();
  const item = page.getByRole("listitem").filter({ hasText: "Playwright Bank" }).first();
  const code = (await item.innerText()).match(/ZL-[A-Z0-9]{4}-[A-Z0-9]{4}/)![0];

  await page.goto(`/verify?code=${code}`);
  await expect(page.getByText("Genuine letter")).toBeVisible();
  await expect(page.getByText("RM 4,500.00 a month")).toBeVisible();
  check();
});
