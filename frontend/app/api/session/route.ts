import { NextResponse } from "next/server";
import { readSession, TOKEN_COOKIE, USER_COOKIE } from "@/lib/server";

export const dynamic = "force-dynamic";

export async function GET() {
  const s = await readSession();
  return NextResponse.json(s ?? { role: null });
}

export async function DELETE() {
  const res = NextResponse.json({ ok: true });
  res.cookies.delete(TOKEN_COOKIE);
  res.cookies.delete(USER_COOKIE);
  return res;
}
