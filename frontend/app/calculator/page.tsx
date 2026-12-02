"use client";

import { useEffect, useState } from "react";
import { PublicHeader } from "@/components/PublicHeader";
import { Trace, TraceStep } from "@/components/Trace";
import { Field, inputCls } from "@/components/ui";
import { rm } from "@/lib/format";

type Result = {
  ruleVersion: string;
  gross: number;
  epfEmployee: number;
  epfEmployer: number;
  socsoEmployee: number;
  socsoEmployer: number;
  eisEmployee: number;
  eisEmployer: number;
  skbbkEmployee: number;
  pcb: number;
  totalDeductions: number;
  net: number;
  hrdLevy: number;
  employerCost: number;
  flags: string[];
  trace: TraceStep[];
};

export default function Calculator() {
  const [f, setF] = useState({ basic: "3500", allowance: "0", bonus: "0", marital: "SINGLE", children: "0", citizen: true, age: "30", month: "2026-12", skbbkOptOut: false });
  const [r, setR] = useState<Result | null>(null);
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => {
    const t = setTimeout(async () => {
      setErr(null);
      try {
        const res = await fetch("/api/public/calculator", {
          method: "POST",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ ...f, basic: Number(f.basic), allowance: Number(f.allowance), bonus: Number(f.bonus), children: Number(f.children), age: Number(f.age) }),
        });
        const b = await res.json();
        if (!res.ok) throw new Error(b.detail || "Could not calculate.");
        setR(b.result);
      } catch (e) {
        setErr((e as Error).message);
      }
    }, 300);
    return () => clearTimeout(t);
  }, [f]);

  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) =>
    setF({ ...f, [k]: e.target.type === "checkbox" ? (e.target as HTMLInputElement).checked : e.target.value });

  return (
    <>
      <PublicHeader />
      <main className="mx-auto max-w-[1080px] px-5 py-10 sm:px-8">
        <h1 className="font-cond text-[36px] font-semibold leading-tight">Malaysian salary calculator</h1>
        <p className="mt-2 max-w-[64ch] text-ink-2">
          EPF, SOCSO, EIS, SKBBK and monthly tax (PCB) for one month, worked out the way a payroll that started in January would. Same engine as the
          ZENTRA payroll.
        </p>
        <div className="mt-8 grid gap-8 lg:grid-cols-[320px_1fr]">
          <div className="space-y-3">
            <Field label="Basic salary (RM)"><input inputMode="decimal" className={`${inputCls} num`} value={f.basic} onChange={set("basic")} /></Field>
            <Field label="Fixed allowance (RM)"><input inputMode="decimal" className={`${inputCls} num`} value={f.allowance} onChange={set("allowance")} /></Field>
            <Field label="Bonus this month (RM)" hint="Taxed as additional remuneration"><input inputMode="decimal" className={`${inputCls} num`} value={f.bonus} onChange={set("bonus")} /></Field>
            <Field label="Month"><input type="month" className={inputCls} value={f.month} onChange={set("month")} /></Field>
            <Field label="Tax status">
              <select className={inputCls} value={f.marital} onChange={set("marital")}>
                <option value="SINGLE">Single</option>
                <option value="MARRIED_SPOUSE_NOT_WORKING">Married, spouse not working</option>
                <option value="MARRIED_SPOUSE_WORKING">Married, spouse working</option>
              </select>
            </Field>
            <div className="grid grid-cols-2 gap-3">
              <Field label="Children"><input type="number" min={0} max={12} className={inputCls} value={f.children} onChange={set("children")} /></Field>
              <Field label="Age"><input type="number" min={16} max={80} className={inputCls} value={f.age} onChange={set("age")} /></Field>
            </div>
            <label className="flex items-center gap-2 text-[13.5px]">
              <input type="checkbox" checked={f.citizen} onChange={set("citizen")} /> Malaysian citizen
            </label>
            {f.citizen && (
              <label className="flex items-center gap-2 text-[13.5px]">
                <input type="checkbox" checked={f.skbbkOptOut} onChange={set("skbbkOptOut")} /> Opted out of LINDUNG 24 Jam
              </label>
            )}
          </div>
          <div>
            {err && <p className="mb-3 text-[13.5px] text-bad">{err}</p>}
            {!r ? (
              <p className="text-ink-3">Calculating on the live API. The first request after a quiet spell can take up to a minute.</p>
            ) : (
              <>
                <div className="grid grid-cols-2 gap-px overflow-hidden rounded-[6px] border border-rule bg-rule sm:grid-cols-4">
                  {[
                    ["Take-home", r.net, true],
                    ["Your deductions", r.totalDeductions, false],
                    ["Monthly tax (PCB)", r.pcb, false],
                    ["Cost to employer", r.employerCost, false],
                  ].map(([k, v, hi]) => (
                    <div key={k as string} className="bg-paper px-4 py-3">
                      <div className="text-[12.5px] text-ink-3">{k as string}</div>
                      <div className={`num text-[22px] font-semibold ${hi ? "text-navy" : ""}`}>RM {rm(v as number)}</div>
                    </div>
                  ))}
                </div>
                <div className="mt-6 rounded-[6px] border border-rule bg-paper px-5 py-1">
                  <Trace steps={r.trace} />
                </div>
                <p className="mt-2 text-[12px] text-ink-3">Rule set {r.ruleVersion}. An estimate for planning, not tax advice.</p>
              </>
            )}
          </div>
        </div>
      </main>
    </>
  );
}
