import { NextRequest, NextResponse } from "next/server";

const PUBLIC = ["/", "/calculator", "/verify"];

export function middleware(req: NextRequest) {
  const { pathname } = req.nextUrl;
  if (PUBLIC.includes(pathname) || pathname.startsWith("/verify/")) return NextResponse.next();
  if (!req.cookies.get("zt_token")) {
    const url = req.nextUrl.clone();
    url.pathname = "/";
    url.searchParams.set("next", pathname);
    return NextResponse.redirect(url);
  }
  return NextResponse.next();
}

export const config = {
  matcher: ["/((?!api|_next|favicon.ico|icon.svg|robots.txt|opengraph-image|.*\\.(?:png|jpg|svg|ico|txt)$).*)"],
};
