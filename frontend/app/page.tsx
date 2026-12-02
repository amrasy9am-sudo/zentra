"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { Trace, TraceStep } from "@/components/Trace";
import { homeFor, signInAs } from "@/lib/api";
import { rm } from "@/lib/format";

type Calc = { month: string; result: { gross: number; net: number; epfEmployee: number; pcb: number; employerCost: number; ruleVersion: string; trace: TraceStep[] } };

const ROLES = [
  { role: "HR_ADMIN" as const, who: "Aina Sofea", title: "HR admin", does: "Run December payroll, clear the flags, lock it, answer tickets." },
  { role: "MANAGER" as const, who: "Hafiz Iskandar", title: "Operations manager", does: "See who is in today and approve team leave." },
  { role: "EMPLOYEE" as const, who: "Daniel Lim", title: "Employee", does: "Open payslips, apply for leave, ask HR a question." },
];

export default function Landing() {
  const [ready, setReady] = useState<"checking" | "waking" | "ready">("checking");
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [basic, setBasic] = useState("4500");
  const [calc, setCalc] = useState<Calc | null>(null);
  const [expired, setExpired] = useState(false);
  const t = useRef<ReturnType<typeof setTimeout>>(null);

  useEffect(() => {
    setExpired(new URLSearchParams(window.location.search).has("expired"));
    let stop = false;
    let tries = 0;
    async function poll() {
      try {
        const r = await fetch("/api/public/demo/status", { cache: "no-store" });
        const b = await r.json();
        if (b.ready) {
          if (!stop) setReady("ready");
          return;
        }
      } catch {}
      if (stop) return;
      setReady("waking");
      if (++tries < 40) setTimeout(poll, 3000);
    }
    poll();
    return () => {
      stop = true;
    };
  }, []);

  useEffect(() => {
    if (t.current) clearTimeout(t.current);
    const v = Number(basic);
    if (!v || v < 100 || v > 100000) return;
    t.current = setTimeout(async () => {
      try {
        const r = await fetch("/api/public/calculator", {
          method: "POST",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ basic: v, allowance: 300, month: "2026-12" }),
        });
        if (r.ok) setCalc(await r.json());
      } catch {}
    }, 350);
  }, [basic, ready]);

  async function go(role: (typeof ROLES)[number]["role"]) {
    setBusy(role);
    setErr(null);
    try {
      await signInAs(role);
      const next = new URLSearchParams(window.location.search).get("next");
      window.location.href = next && next.startsWith("/") ? next : homeFor(role);
    } catch (e) {
      setErr((e as Error).message);
      setBusy(null);
    }
  }

  const r = calc?.result;

  return (
    <div className="min-h-screen">
      <div className="mx-auto grid max-w-[1180px] gap-12 px-5 py-10 sm:px-8 lg:grid-cols-[minmax(0,1fr)_440px] lg:gap-16 lg:py-16">
        <div className="max-w-[560px]">
          <div className="font-cond text-[22px] font-semibold tracking-[0.06em] text-navy">ZENTRA</div>
          <div className="text-[13px] text-ink-3">Workforce &amp; Payroll OS for Malaysian SMEs</div>

          <h1 className="mt-12 font-cond text-[44px] font-semibold leading-[1.05] tracking-[-0.015em] text-ink sm:text-[54px]">
            Payroll that shows its working.
          </h1>
          <p className="mt-5 text-[16px] leading-relaxed text-ink-2">
            ZENTRA runs payroll, leave, attendance and an HR helpdesk for a 48-person logistics company. Every EPF, SOCSO, EIS, SKBBK and
            PCB figure carries the eleven steps that produced it, so when someone asks why their pay changed, HR can show them.
          </p>

          <div className="mt-10">
            <div className="flex items-baseline justify-between gap-4 border-b border-ink pb-2">
              <h2 className="text-[15px] font-semibold">Open the live demo</h2>
              <ServerState s={ready} />
            </div>
            {expired && <p className="mt-3 text-[13px] text-ink-2">Your demo session ended. Pick a role to continue.</p>}
            <ul>
              {ROLES.map((x) => (
                <li key={x.role} className="border-b border-rule">
                  <button
                    onClick={() => go(x.role)}
                    disabled={!!busy}
                    className="group grid w-full grid-cols-[1fr_auto] items-center gap-4 py-4 text-left disabled:opacity-60"
                  >
                    <span>
                      <span className="block text-[15px] font-medium text-ink group-hover:text-navy">
                        {x.who}, <span className="font-normal text-ink-2">{x.title}</span>
                      </span>
                      <span className="mt-0.5 block text-[13.5px] text-ink-3">{x.does}</span>
                    </span>
                    <span className="rounded-[5px] border border-navy px-3 py-1.5 text-[13px] font-medium text-navy group-hover:bg-navy group-hover:text-white">
                      {busy === x.role ? (ready === "ready" ? "Signing in…" : "Waiting for server…") : "Sign in"}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
            {err && <p className="mt-3 text-[13px] text-bad">{err}</p>}
            <p className="mt-3 text-[12.5px] text-ink-3">No sign-up. The demo company is fictional and resets itself every day, so feel free to lock payroll or approve leave.</p>
          </div>

          <div className="mt-10 flex flex-wrap gap-x-6 gap-y-2 text-[13.5px]">
            <Link href="/calculator" className="text-navy underline-offset-4 hover:underline">Salary calculator</Link>
            <Link href="/verify" className="text-navy underline-offset-4 hover:underline">Verify a payslip</Link>
            <a href="https://github.com/amrasy9am-sudo/zentra" className="text-navy underline-offset-4 hover:underline">Source code</a>
          </div>
        </div>

        <aside aria-label="Live calculation" className="self-start lg:sticky lg:top-10">
          <div className="rounded-[6px] border border-rule-2 bg-paper">
            <div className="border-b border-rule px-5 py-4">
              <div className="text-[12.5px] text-ink-3">Try it: December 2026 payslip, single, RM300 allowance</div>
              <label className="mt-2 flex items-center gap-2">
                <span className="text-[13px] text-ink-2">Basic salary</span>
                <span className="num text-ink-3">RM</span>
                <input
                  inputMode="decimal"
                  value={basic}
                  onChange={(e) => setBasic(e.target.value.replace(/[^0-9.]/g, ""))}
                  className="num w-28 border-b border-ink bg-transparent text-[22px] font-semibold focus:border-navy focus:outline-none"
                  aria-label="Basic salary in ringgit"
                />
              </label>
            </div>
            <div className="px-5 py-1">
              {r ? <Trace steps={r.trace} compact /> : <div className="py-16 text-center text-[13px] text-ink-3">{ready === "ready" ? "Calculating…" : "The calculator runs on the live API, which is waking up."}</div>}
            </div>
            {r && (
              <div className="grid grid-cols-2 border-t border-rule">
                <div className="px-5 py-3">
                  <div className="text-[12px] text-ink-3">Take-home</div>
                  <div className="num text-[22px] font-semibold text-navy">RM {rm(r.net)}</div>
                </div>
                <div className="border-l border-rule px-5 py-3">
                  <div className="text-[12px] text-ink-3">Cost to employer</div>
                  <div className="num text-[22px] font-semibold">RM {rm(r.employerCost)}</div>
                </div>
              </div>
            )}
          </div>
          {r && <p className="mt-2 text-[12px] text-ink-3">Rule set {r.ruleVersion}. PCB uses the LHDN computerised formula with year-to-date figures from January.</p>}
        </aside>
      </div>
      <footer className="border-t border-rule">
        <div className="mx-auto flex max-w-[1180px] flex-wrap justify-between gap-2 px-5 py-5 text-[12.5px] text-ink-3 sm:px-8">
          <span>Built by Mohamad Amirul Asyraf. Spring Boot 3, Java 21, PostgreSQL, Next.js.</span>
          <span>Figures follow the 2026 KWSP, PERKESO and LHDN schedules. Not tax advice.</span>
        </div>
      </footer>
    </div>
  );
}

function ServerState({ s }: { s: "checking" | "waking" | "ready" }) {
  if (s === "ready")
    return (
      <span className="flex items-center gap-1.5 text-[12.5px] text-good">
        <span className="h-1.5 w-1.5 rounded-full bg-good" /> Server ready
      </span>
    );
  return (
    <span className="flex items-center gap-1.5 text-[12.5px] text-ink-3">
      <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-mark" />
      {s === "checking" ? "Checking server" : "Waking the server, up to a minute"}
    </span>
  );
}
