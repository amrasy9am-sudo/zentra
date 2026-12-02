import { NextRequest, NextResponse } from "next/server";
import { API_URL, TOKEN_COOKIE, USER_COOKIE } from "@/lib/server";

/**
 * Backend-for-frontend proxy. The browser only talks to this Vercel domain; the JWT stays in an
 * httpOnly cookie and is attached here, so scripts on the page can never read it.
 */
async function proxy(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  if (path[0] === "session") return NextResponse.json({ detail: "Not found" }, { status: 404 });
  const target = `${API_URL}/api/v1/${path.map(encodeURIComponent).join("/")}${req.nextUrl.search}`;
  const headers: Record<string, string> = { accept: req.headers.get("accept") || "application/json" };
  const token = req.cookies.get(TOKEN_COOKIE)?.value;
  if (token) headers.authorization = `Bearer ${token}`;
  const ct = req.headers.get("content-type");
  if (ct) headers["content-type"] = ct;

  let res: Response;
  try {
    res = await fetch(target, {
      method: req.method,
      headers,
      body: req.method === "GET" || req.method === "HEAD" ? undefined : await req.arrayBuffer(),
      cache: "no-store",
      signal: AbortSignal.timeout(90_000),
    });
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
  // the API no longer recognises this session (for example after the nightly demo rebuild): forget it
  if (res.status === 401 && token) {
    out.cookies.delete(TOKEN_COOKIE);
    out.cookies.delete(USER_COOKIE);
  }
  return out;
}

export const GET = proxy;
export const POST = proxy;
export const PATCH = proxy;
export const PUT = proxy;
export const DELETE = proxy;
export const dynamic = "force-dynamic";
export const maxDuration = 60;
