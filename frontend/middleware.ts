import { NextRequest, NextResponse } from "next/server";

const PUBLIC = ["/", "/calculator", "/verify"];
const HOME: Record<string, string> = { HR_ADMIN: "/dashboard", MANAGER: "/team", EMPLOYEE: "/me" };

export function middleware(req: NextRequest) {
  const { pathname, searchParams } = req.nextUrl;
  const signedIn = !!req.cookies.get("zt_token");

  // already signed in: skip the landing page and go straight to work
  if (pathname === "/" && signedIn && !searchParams.has("expired") && !searchParams.has("stay")) {
    let role: string | undefined;
    try {
      role = JSON.parse(req.cookies.get("zt_user")?.value || "{}").role;
    } catch {}
    const next = searchParams.get("next");
    const target = next && next.startsWith("/") && !next.startsWith("//") ? next : role ? HOME[role] : undefined;
    if (target) return NextResponse.redirect(new URL(target, req.url));
  }

  if (PUBLIC.includes(pathname) || pathname.startsWith("/verify/")) return NextResponse.next();
  if (!signedIn) {
    const url = req.nextUrl.clone();
    url.pathname = "/";
    url.search = "";
    url.searchParams.set("next", pathname + req.nextUrl.search);
    return NextResponse.redirect(url);
  }
  return NextResponse.next();
}

export const config = {
  matcher: ["/((?!api|_next|favicon.ico|icon.svg|robots.txt|opengraph-image|.*\\.(?:png|jpg|svg|ico|txt)$).*)"],
};
