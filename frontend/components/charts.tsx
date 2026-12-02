"use client";

import { periodLabel, rm } from "@/lib/format";

type Point = { period: string; employerCost: number; gross: number; net: number; status: string };

/** Monthly employer cost: plain columns, the unlocked month drawn as an outline. */
export function CostTrend({ data }: { data: Point[] }) {
  const max = Math.max(...data.map((d) => Number(d.employerCost)), 1);
  const top = Math.ceil(max / 50000) * 50000;
  const H = 180;
  return (
    <div>
      <div className="relative flex h-[200px] items-end gap-3 border-b border-ink pl-12">
        {[0, 0.5, 1].map((f) => (
          <div key={f} className="absolute left-0 right-0 flex items-center" style={{ bottom: f * H }}>
            <span className="num w-11 pr-2 text-right text-[11px] text-ink-3">{rm(top * f / 1000, 0)}k</span>
            <span className="h-px flex-1 bg-rule" />
          </div>
        ))}
        {data.map((d) => {
          const h = (Number(d.employerCost) / top) * H;
          const locked = d.status === "LOCKED";
          return (
            <div key={d.period} className="group relative z-10 flex flex-1 flex-col items-center justify-end" style={{ height: H }}>
              <span className="num mb-1 text-[11.5px] text-ink-2 opacity-0 group-hover:opacity-100">{rm(d.employerCost, 0)}</span>
              <div
                className={`w-full max-w-[46px] ${locked ? "bg-navy" : "border-2 border-dashed border-navy bg-navy-wash"}`}
                style={{ height: Math.max(h, 2) }}
                title={`${periodLabel(d.period)}: RM ${rm(d.employerCost)}${locked ? "" : " (not locked)"}`}
              />
            </div>
          );
        })}
      </div>
      <div className="flex gap-3 pl-12 pt-1.5">
        {data.map((d) => (
          <div key={d.period} className="flex-1 text-center text-[11.5px] text-ink-3">
            {periodLabel(d.period, true).replace(/ \d{2}(\d{2})$/, " ’$1")}
          </div>
        ))}
      </div>
    </div>
  );
}

/** Horizontal bars with the value written at the end; sorted by the caller. */
export function HBars({ rows, unit = "RM" }: { rows: { label: string; value: number; note?: string }[]; unit?: string }) {
  const max = Math.max(...rows.map((r) => r.value), 1);
  return (
    <ul className="space-y-2.5">
      {rows.map((r) => (
        <li key={r.label} className="grid grid-cols-[110px_1fr] items-center gap-3">
          <span className="truncate text-[13px] text-ink-2" title={r.label}>
            {r.label}
          </span>
          <span className="flex items-center gap-2">
            <span className="h-[14px] bg-navy" style={{ width: `${(r.value / max) * 78}%`, minWidth: 2 }} />
            <span className="num whitespace-nowrap text-[12.5px] text-ink">
              {unit === "RM" ? `${rm(r.value, 0)}` : r.value}
              {r.note && <span className="ml-1 text-ink-3">{r.note}</span>}
            </span>
          </span>
        </li>
      ))}
    </ul>
  );
}

/** A single 100% bar split into parts, with a legend underneath. */
export function SplitBar({ parts }: { parts: { label: string; value: number; tone: string }[] }) {
  const total = parts.reduce((a, b) => a + b.value, 0) || 1;
  return (
    <div>
      <div className="flex h-3 overflow-hidden rounded-[2px]">
        {parts.map((p) => (
          <span key={p.label} className={p.tone} style={{ width: `${(p.value / total) * 100}%` }} title={`${p.label}: ${p.value}`} />
        ))}
      </div>
      <div className="mt-2 flex flex-wrap gap-x-4 gap-y-1">
        {parts.map((p) => (
          <span key={p.label} className="flex items-center gap-1.5 text-[12.5px] text-ink-2">
            <span className={`h-2 w-2 ${p.tone}`} />
            {p.label} <span className="num text-ink">{p.value}</span>
          </span>
        ))}
      </div>
    </div>
  );
}
