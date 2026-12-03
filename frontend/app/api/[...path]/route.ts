import { NextRequest, NextResponse } from "next/server";
import { API_URL, TOKEN_COOKIE, USER_COOKIE } from "@/lib/server";

type Fresh = { token: string; user: string };

/**
 * Backend-for-frontend proxy. The browser only talks to this Vercel domain; the JWT stays in an
 * httpOnly cookie and is attached here, so scripts on the page can never read it.
 *
 * Demo sessions end when the demo company is rebuilt overnight. Instead of throwing the visitor back to the
 * landing page, the proxy signs them in again as the same role and repeats the request once.
 */
async function proxy(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  if (path[0] === "session") return NextResponse.json({ detail: "Not found" }, { status: 404 });
  const target = `${API_URL}/api/v1/${path.map(encodeURIComponent).join("/")}${req.nextUrl.search}`;
  const body = req.method === "GET" || req.method === "HEAD" ? undefined : await req.arrayBuffer();
  const token = req.cookies.get(TOKEN_COOKIE)?.value;

  let res: Response;
  let fresh: Fresh | null = null;
  try {
    res = await send(req, target, body, token);
    if (res.status === 401 && token) {
      fresh = await renewDemo(req.cookies.get(USER_COOKIE)?.value);
      if (fresh) res = await send(req, target, body, fresh.token);
    }
  } catch {
    return NextResponse.json(
      { detail: "The API is waking up (free hosting sleeps when idle). Give it a few seconds and try again." },
      { status: 503 },
    );
  }

  const out = new NextResponse(res.body, { status: res.status });
  for (const h of ["content-type", "content-disposition"]) {
    const v = res.headers.get(h);
    if (v) out.headers.set(h, v);
  }
  if (res.status === 401 || res.status === 403) out.headers.set("x-zentra-auth", String(res.status));
  const opts = { httpOnly: true, secure: process.env.NODE_ENV === "production", sameSite: "lax" as const, path: "/", maxAge: 8 * 3600 };
  if (fresh) {
    out.cookies.set(TOKEN_COOKIE, fresh.token, opts);
    out.cookies.set(USER_COOKIE, fresh.user, opts);
  } else if (res.status === 401 && token) {
    // not a demo session, or the demo is still being rebuilt: forget it
    out.cookies.delete(TOKEN_COOKIE);
    out.cookies.delete(USER_COOKIE);
  }
  return out;
}

function send(req: NextRequest, target: string, body: ArrayBuffer | undefined, token: string | undefined) {
  const headers: Record<string, string> = { accept: req.headers.get("accept") || "application/json" };
  if (token) headers.authorization = `Bearer ${token}`;
  const ct = req.headers.get("content-type");
  if (ct) headers["content-type"] = ct;
  return fetch(target, { method: req.method, headers, body, cache: "no-store", signal: AbortSignal.timeout(90_000) });
}

async function renewDemo(userCookie: string | undefined): Promise<Fresh | null> {
  let role: string | undefined;
  try {
    role = JSON.parse(userCookie || "{}").role;
  } catch {
    return null;
  }
  if (role !== "HR_ADMIN" && role !== "MANAGER" && role !== "EMPLOYEE") return null;
  const r = await fetch(`${API_URL}/api/v1/auth/demo/${role}`, { method: "POST", cache: "no-store", signal: AbortSignal.timeout(60_000) });
  if (!r.ok) return null;
  const b = await r.json();
  return { token: b.token, user: JSON.stringify({ role: b.role, name: b.name, employeeId: b.employeeId }) };
}

export const GET = proxy;
export const POST = proxy;
export const PATCH = proxy;
export const PUT = proxy;
export const DELETE = proxy;
export const dynamic = "force-dynamic";
export const maxDuration = 60;
