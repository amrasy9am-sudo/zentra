import { NextResponse } from "next/server";
import { API_URL, TOKEN_COOKIE, USER_COOKIE } from "@/lib/server";

export const dynamic = "force-dynamic";
export const maxDuration = 60;

export async function POST(_req: Request, ctx: { params: Promise<{ role: string }> }) {
  const { role } = await ctx.params;
  let res: Response;
  try {
    res = await fetch(`${API_URL}/api/v1/auth/demo/${encodeURIComponent(role)}`, {
      method: "POST",
      cache: "no-store",
      signal: AbortSignal.timeout(90_000),
    });
  } catch {
    return NextResponse.json({ detail: "The API is still waking up. Try again in a few seconds." }, { status: 503 });
  }
  const body = await res.json().catch(() => ({}));
  if (!res.ok) return NextResponse.json(body, { status: res.status });

  const secure = process.env.NODE_ENV === "production";
  const out = NextResponse.json({ role: body.role, name: body.name, employeeId: body.employeeId });
  const opts = { httpOnly: true, secure, sameSite: "lax" as const, path: "/", maxAge: 8 * 3600 };
  out.cookies.set(TOKEN_COOKIE, body.token, opts);
  out.cookies.set(USER_COOKIE, JSON.stringify({ role: body.role, name: body.name, employeeId: body.employeeId }), opts);
  return out;
}
