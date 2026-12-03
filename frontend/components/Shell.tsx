"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { ReactNode, useCallback, useEffect, useState } from "react";
import { api, homeFor, signInAs, useSession } from "@/lib/api";
import { ROLE_LABEL } from "@/lib/format";
import type { Inbox } from "@/lib/work";
import { CommandPalette } from "./CommandPalette";
import { navFor } from "./nav";
import { Avatar } from "./ui";

export default function Shell({ children }: { children: ReactNode }) {
  const path = usePathname();
  const router = useRouter();
  const session = useSession();
  const [open, setOpen] = useState(false);
  const [palette, setPalette] = useState(false);
  const [switching, setSwitching] = useState<string | null>(null);
  const [inbox, setInbox] = useState<Inbox | null>(null);

  const loadInbox = useCallback(() => {
    api<Inbox>("/inbox").then(setInbox).catch(() => {});
  }, []);

  useEffect(() => setOpen(false), [path]);
  useEffect(() => {
    if (session && !session.role) router.replace("/");
  }, [session, router]);
  useEffect(() => {
    if (session?.role) loadInbox();
  }, [session?.role, path, loadInbox]);
  useEffect(() => {
    window.addEventListener("zentra:inbox", loadInbox);
    return () => window.removeEventListener("zentra:inbox", loadInbox);
  }, [loadInbox]);

  // Ctrl+K or Cmd+K anywhere, or "/" when not typing, opens the search
  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      const typing = e.target instanceof HTMLElement && (e.target.isContentEditable || ["INPUT", "TEXTAREA", "SELECT"].includes(e.target.tagName));
      if ((e.key === "k" || e.key === "K") && (e.ctrlKey || e.metaKey)) {
        e.preventDefault();
        setPalette((p) => !p);
      } else if (e.key === "/" && !typing) {
        e.preventDefault();
        setPalette(true);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  const groups = navFor(session?.role);
  const exact = new Set(["/me", "/leave", "/inbox"]);
  const isActive = (href: string) => (exact.has(href) ? path === href : path === href || path.startsWith(href + "/"));
  const badge = (href: string) => (href === "/inbox" ? inbox?.total ?? 0 : inbox?.counts[href] ?? 0);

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

  const searchButton = (
    <button
      onClick={() => setPalette(true)}
      className="flex h-8 w-full items-center justify-between rounded-[5px] border border-rule-2 bg-paper px-2.5 text-[13px] text-ink-3 hover:border-ink-3"
    >
      <span>Search or jump to…</span>
      <kbd className="font-sans text-[11px] text-ink-3">Ctrl K</kbd>
    </button>
  );

  const sidebar = (
    <nav className="flex h-full flex-col" aria-label="Main">
      <div className="px-5 pb-4 pt-6">
        <Link href={homeFor(session?.role)} className="block">
          <span className="font-cond text-[21px] font-semibold tracking-[0.06em] text-navy">ZENTRA</span>
        </Link>
        <div className="mt-0.5 text-[12.5px] text-ink-3">Teraju Logistik Sdn Bhd</div>
      </div>
      <div className="px-3 pb-4">{searchButton}</div>
      <div className="flex-1 overflow-y-auto px-3">
        {groups.map((g, gi) => (
          <div key={g.label || gi} className="mb-5">
            {g.label && <div className="mb-1 px-2 text-[12px] text-ink-3">{g.label}</div>}
            {g.items.map((it) => {
              const n = badge(it.href);
              const active = isActive(it.href);
              return (
                <Link
                  key={it.href}
                  href={it.href}
                  prefetch
                  aria-current={active ? "page" : undefined}
                  className={`mb-px flex items-center justify-between rounded-[5px] px-2 py-[7px] text-[13.5px] ${
                    active ? "bg-navy font-medium text-white" : "text-ink-2 hover:bg-canvas hover:text-ink"
                  }`}
                >
                  <span>{it.label}</span>
                  {n > 0 && (
                    <span
                      className={`num min-w-[20px] rounded-full px-1.5 text-center text-[11.5px] font-semibold leading-[18px] ${active ? "bg-white text-navy" : "bg-mark text-ink"}`}
                      aria-label={`${n} waiting`}
                    >
                      {n}
                    </span>
                  )}
                </Link>
              );
            })}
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
      <div className="sticky top-0 z-30 flex items-center justify-between gap-2 border-b border-rule bg-paper px-4 py-2.5 lg:hidden">
        <span className="font-cond text-[19px] font-semibold tracking-[0.06em] text-navy">ZENTRA</span>
        <div className="flex items-center gap-2">
          <button onClick={() => setPalette(true)} className="rounded border border-rule-2 px-3 py-1 text-[13px]" aria-label="Search">
            Search
          </button>
          <Link href="/inbox" className="relative rounded border border-rule-2 px-3 py-1 text-[13px]">
            Inbox
            {(inbox?.total ?? 0) > 0 && <span className="num ml-1.5 rounded-full bg-mark px-1.5 text-[11px] font-semibold">{inbox?.total}</span>}
          </Link>
          <button onClick={() => setOpen(true)} className="rounded border border-rule-2 px-3 py-1 text-[13px]" aria-expanded={open}>
            Menu
          </button>
        </div>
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
      <CommandPalette role={session?.role} open={palette} onClose={() => setPalette(false)} />
    </div>
  );
}
