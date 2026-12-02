import { cookies } from "next/headers";

export const API_URL = (process.env.API_URL || "http://localhost:8080").replace(/\/$/, "");
export const TOKEN_COOKIE = "zt_token";
export const USER_COOKIE = "zt_user";

export type Session = { role: "HR_ADMIN" | "MANAGER" | "EMPLOYEE"; name: string; employeeId: number | null };

export async function readSession(): Promise<Session | null> {
  const c = await cookies();
  const raw = c.get(USER_COOKIE)?.value;
  if (!raw || !c.get(TOKEN_COOKIE)) return null;
  try {
    return JSON.parse(raw) as Session;
  } catch {
    return null;
  }
}
