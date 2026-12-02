"use client";

import { rm } from "@/lib/format";

export type TraceStep = { step: number; label: string; detail: string; amount: number };

/** The payslip "working": each engine step on its own ruled line, like a calculation slip. */
export function Trace({ steps, compact }: { steps: TraceStep[]; compact?: boolean }) {
  return (
    <ol className="divide-y divide-dashed divide-rule-2">
      {steps.map((s) => (
        <li key={s.step} className={`grid grid-cols-[28px_1fr_auto] gap-x-3 ${compact ? "py-2" : "py-2.5"}`}>
          <span className="num pt-px text-[12px] text-ink-3">{String(s.step).padStart(2, "0")}</span>
          <span className="min-w-0">
            <span className="block text-[13.5px] font-medium text-ink">{s.label}</span>
            <span className="block text-[12.5px] leading-snug text-ink-2">{s.detail}</span>
          </span>
          <span className={`num pt-px text-right text-[14px] ${s.step === 11 ? "text-ink-3" : "text-ink"}`}>
            {s.step === 11 ? (s.amount > 0 ? `${s.amount} flag${s.amount > 1 ? "s" : ""}` : "clean") : rm(s.amount)}
          </span>
        </li>
      ))}
    </ol>
  );
}
