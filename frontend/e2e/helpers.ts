import { expect, Page, APIRequestContext } from "@playwright/test";

export type Role = "HR_ADMIN" | "MANAGER" | "EMPLOYEE";

export async function signIn(page: Page, role: Role) {
  const r = await page.request.post(`/api/session/demo/${role}`);
  expect(r.status(), await r.text()).toBe(200);
}

/** Fails the test on any console error or uncaught exception in the page. */
export function watchErrors(page: Page) {
  const errors: string[] = [];
  page.on("console", (m) => {
    if (m.type() === "error" && !/favicon|Failed to load resource: the server responded with a status of 4\d\d/.test(m.text())) errors.push(m.text());
  });
  page.on("pageerror", (e) => errors.push(`pageerror: ${e.message}`));
  return () => expect(errors, errors.join("\n")).toEqual([]);
}

/** Every app page: a heading, no error banner, no "Loading" left behind. */
export async function expectHealthy(page: Page) {
  await expect(page.locator("h1").first()).toBeVisible();
  await expect(page.getByRole("status").filter({ hasText: "Loading" })).toHaveCount(0);
  await expect(page.getByText("Try again")).toHaveCount(0);
  await expect(page.getByText(/Request failed|Something went wrong|Application error/)).toHaveCount(0);
}

export async function apiJson<T = any>(request: APIRequestContext, path: string): Promise<T> {
  const r = await request.get(`/api${path}`);
  expect(r.status(), `${path}: ${await r.text()}`).toBe(200);
  return r.json();
}
