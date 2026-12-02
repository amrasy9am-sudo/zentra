"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { ReactNode, useEffect, useState } from "react";
import { homeFor, signInAs, useSession } from "@/lib/api";
import { ROLE_LABEL } from "@/lib/format";
import { Avatar } from "./ui";

type Item = { href: string; label: string };
type Group = { label: string; items: Item[] };

function navFor(role: string | null | undefined): Group[] {
  const mine: Group = {
    label: "Your space",
    items: [
      { href: "/me", label: "Home" },
      { href: "/me/payslips", label: "Payslips" },
      { href: "/me/leave", label: "Leave" },
      { href: "/me/tickets", label: "Ask HR" },
    ],
  };
  if (role === "HR_ADMIN")
    return [
      {
        label: "Company",
        items: [
          { href: "/dashboard", label: "Overview" },
          { href: "/employees", label: "People" },
          { href: "/departments", label: "Departments" },
          { href: "/payroll", label: "Payroll" },
          { href: "/leave", label: "Leave" },
          { href: "/attendance", label: "Attendance" },
          { href: "/helpdesk", label: "Helpdesk" },
          { href: "/reports", label: "Reports" },
        ],
      },
      { label: "Controls", items: [{ href: "/audit", label: "Audit log" }, { href: "/settings", label: "Statutory rules" }] },
      mine,
    ];
  if (role === "MANAGER")
    return [
      {
        label: "Your team",
        items: [
          { href: "/team", label: "Today" },
          { href: "/leave", label: "Leave approvals" },
          { href: "/leave/calendar", label: "Team calendar" },
          { href: "/employees", label: "People" },
        ],
      },
      mine,
    ];
  return [mine];
}

export default function Shell({ children }: { children: ReactNode }) {
  const path = usePathname();
  const router = useRouter();
  const session = useSession();
  const [open, setOpen] = useState(false);
  const [switching, setSwitching] = useState<string | null>(null);

  useEffect(() => setOpen(false), [path]);
  useEffect(() => {
    if (session && !session.role) router.replace("/");
  }, [session, router]);

  const groups = navFor(session?.role);
  const isActive = (href: string) => {
    if (href === "/me") return path === "/me";
    if (href === "/leave") return path === "/leave";
    return path === href || path.startsWith(href + "/");
  };

  async function switchTo(role: "HR_ADMIN" | "MANAGER" | "EMPLOYEE") {
    setSwitching(role);
    try {
      await signInAs(role);
      window.location.href = homeFor(role);
    } catch {
      setSwitching(null);
    }
  }

  async function signOut() {
    await fetch("/api/session", { method: "DELETE" });
    window.location.href = "/";
  }

  const sidebar = (
    <nav className="flex h-full flex-col" aria-label="Main">
      <div className="px-5 pb-5 pt-6">
        <Link href={homeFor(session?.role)} className="block">
          <span className="font-cond text-[21px] font-semibold tracking-[0.06em] text-navy">ZENTRA</span>
        </Link>
        <div className="mt-0.5 text-[12.5px] text-ink-3">Teraju Logistik Sdn Bhd</div>
      </div>
      <div className="flex-1 overflow-y-auto px-3">
        {groups.map((g) => (
          <div key={g.label} className="mb-5">
            <div className="mb-1 px-2 text-[12px] text-ink-3">{g.label}</div>
            {g.items.map((it) => (
              <Link
                key={it.href}
                href={it.href}
                aria-current={isActive(it.href) ? "page" : undefined}
                className={`mb-px block rounded-[5px] px-2 py-[7px] text-[13.5px] ${
                  isActive(it.href) ? "bg-navy font-medium text-white" : "text-ink-2 hover:bg-canvas hover:text-ink"
                }`}
              >
                {it.label}
              </Link>
            ))}
          </div>
        ))}
      </div>
      <div className="border-t border-rule px-4 py-4">
        {session?.name && (
          <div className="mb-3 flex items-center gap-2.5">
            <Avatar name={session.name} />
            <div className="min-w-0">
              <div className="truncate text-[13px] font-medium">{session.name.replace(/\s+(binti|bin|a\/p|a\/l)\s+.*/i, "")}</div>
              <div className="text-[12px] text-ink-3">{ROLE_LABEL[session.role ?? ""]}, demo</div>
            </div>
          </div>
        )}
        <div className="text-[12px] text-ink-3">See it as</div>
        <div className="mt-1 flex gap-1">
          {(["HR_ADMIN", "MANAGER", "EMPLOYEE"] as const).map((r) => (
            <button
              key={r}
              onClick={() => switchTo(r)}
              disabled={session?.role === r || !!switching}
              className={`flex-1 rounded-[4px] border px-1 py-1 text-[12px] ${
                session?.role === r ? "border-navy bg-navy-wash text-navy" : "border-rule-2 text-ink-2 hover:border-ink-3"
              }`}
            >
              {switching === r ? "…" : ROLE_LABEL[r]}
            </button>
          ))}
        </div>
        <button onClick={signOut} className="mt-3 text-[12.5px] text-ink-3 hover:text-navy">
          Sign out
        </button>
      </div>
    </nav>
  );

  return (
    <div className="min-h-screen lg:grid lg:grid-cols-[232px_1fr]">
      <aside className="sticky top-0 hidden h-screen border-r border-rule bg-[#fbfbf9] lg:block">{sidebar}</aside>
      <div className="flex items-center justify-between border-b border-rule bg-paper px-4 py-3 lg:hidden">
        <span className="font-cond text-[19px] font-semibold tracking-[0.06em] text-navy">ZENTRA</span>
        <button onClick={() => setOpen(true)} className="rounded border border-rule-2 px-3 py-1 text-[13px]" aria-expanded={open}>
          Menu
        </button>
      </div>
      {open && (
        <div className="fixed inset-0 z-40 lg:hidden">
          <div className="absolute inset-0 bg-ink/30" onClick={() => setOpen(false)} />
          <aside className="absolute inset-y-0 left-0 w-[264px] bg-[#fbfbf9]">{sidebar}</aside>
        </div>
      )}
      <main className="min-w-0 px-4 py-6 sm:px-8 lg:px-10 lg:py-8">
        <div className="mx-auto max-w-[1240px]">{children}</div>
      </main>
    </div>
  );
}
