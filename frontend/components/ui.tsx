"use client";

import Link from "next/link";
import { ReactNode, useEffect, useRef } from "react";
import { rm } from "@/lib/format";

export function PageHeader({ title, sub, actions, back }: { title: ReactNode; sub?: ReactNode; actions?: ReactNode; back?: { href: string; label: string } }) {
  return (
    <header className="mb-6">
      {back && (
        <Link href={back.href} className="mb-2 inline-block text-[13px] text-ink-3 hover:text-navy">
          ‹ {back.label}
        </Link>
      )}
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <h1 className="font-cond text-[26px] font-semibold leading-tight tracking-[-0.01em] text-ink">{title}</h1>
          {sub && <p className="mt-1 max-w-[70ch] text-ink-2">{sub}</p>}
        </div>
        {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
      </div>
    </header>
  );
}

export type Kpi = { label: string; value: ReactNode; note?: ReactNode; attention?: boolean };

/** KPI strip: one row divided by rules, no cards. */
export function KpiStrip({ items }: { items: Kpi[] }) {
  return (
    <div className="mb-8 flex flex-wrap overflow-hidden rounded-[6px] border border-rule bg-paper">
      {items.map((k, i) => (
        <div key={i} className="-ml-px min-w-[170px] flex-1 border-l border-rule px-5 py-4">
          <div className="text-[12.5px] text-ink-3">{k.label}</div>
          <div className="num mt-1.5 text-[26px] font-semibold leading-none text-ink">
            {k.attention ? <span className="mark">{k.value}</span> : k.value}
          </div>
          {k.note && <div className="mt-1.5 text-[12.5px] text-ink-2">{k.note}</div>}
        </div>
      ))}
    </div>
  );
}

export function Money({ v, className = "", unit = true }: { v: number | string | null | undefined; className?: string; unit?: boolean }) {
  return (
    <span className={`num whitespace-nowrap ${className}`}>
      {unit && <span className="mr-0.5 text-[0.78em] font-normal text-ink-3">RM</span>}
      {rm(v)}
    </span>
  );
}

type Tone = "neutral" | "good" | "bad" | "navy" | "mark" | "muted";
const TONES: Record<Tone, string> = {
  neutral: "bg-canvas text-ink-2 border-rule-2",
  good: "bg-good-wash text-good border-transparent",
  bad: "bg-bad-wash text-bad border-transparent",
  navy: "bg-navy-wash text-navy border-transparent",
  mark: "bg-mark text-ink border-transparent",
  muted: "bg-transparent text-ink-3 border-rule-2",
};

export function Badge({ tone = "neutral", children }: { tone?: Tone; children: ReactNode }) {
  return <span className={`inline-flex items-center whitespace-nowrap rounded-[3px] border px-1.5 py-[1px] text-[12px] font-medium ${TONES[tone]}`}>{children}</span>;
}

const STATUS: Record<string, [Tone, string]> = {
  DRAFT: ["neutral", "Draft"],
  CALCULATED: ["navy", "Calculated"],
  LOCKED: ["good", "Locked"],
  PENDING: ["mark", "Pending"],
  APPROVED: ["good", "Approved"],
  REJECTED: ["bad", "Rejected"],
  CANCELLED: ["muted", "Cancelled"],
  OPEN: ["mark", "Open"],
  IN_PROGRESS: ["navy", "In progress"],
  WAITING: ["neutral", "Waiting on employee"],
  RESOLVED: ["good", "Resolved"],
  CLOSED: ["muted", "Closed"],
  ACTIVE: ["good", "Active"],
  PROBATION: ["navy", "Probation"],
  RESIGNED: ["muted", "Resigned"],
  PRESENT: ["good", "Present"],
  LATE: ["mark", "Late"],
  ON_LEAVE: ["navy", "On leave"],
  ABSENT: ["bad", "Absent"],
  NOT_IN: ["neutral", "Not in yet"],
  REST_DAY: ["muted", "Rest day"],
  NO_RECORD: ["muted", "No record"],
  ON_TRACK: ["neutral", "On track"],
  AT_RISK: ["mark", "At risk"],
  BREACHED: ["bad", "Past SLA"],
  MET: ["good", "SLA met"],
  MISSED: ["bad", "SLA missed"],
  HIGH: ["bad", "High"],
  NORMAL: ["neutral", "Normal"],
  LOW: ["muted", "Low"],
  PENDING_MANAGER: ["mark", "With department head"],
  PENDING_HR: ["navy", "With HR"],
};

export function Status({ s }: { s: string }) {
  const [tone, label] = STATUS[s] ?? ["neutral", s];
  return <Badge tone={tone}>{label}</Badge>;
}

type BtnProps = {
  children: ReactNode;
  onClick?: () => void;
  href?: string;
  variant?: "primary" | "secondary" | "ghost" | "danger";
  disabled?: boolean;
  type?: "button" | "submit";
  busy?: boolean;
  small?: boolean;
};

export function Button({ children, onClick, href, variant = "secondary", disabled, type = "button", busy, small }: BtnProps) {
  const base = `inline-flex items-center justify-center gap-2 whitespace-nowrap rounded-[5px] border font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50 ${small ? "h-7 px-2.5 text-[12.5px]" : "h-9 px-3.5 text-[13.5px]"}`;
  const v = {
    primary: "border-navy bg-navy text-white hover:bg-navy-ink",
    secondary: "border-rule-2 bg-paper text-ink hover:border-ink-3",
    ghost: "border-transparent bg-transparent text-navy hover:bg-navy-wash",
    danger: "border-bad bg-paper text-bad hover:bg-bad-wash",
  }[variant];
  if (href && (href.startsWith("/api") || href.startsWith("http")))
    return (
      <a href={href} target="_blank" rel="noreferrer" className={`${base} ${v}`}>
        {children}
      </a>
    );
  if (href)
    return (
      <Link href={href} className={`${base} ${v}`}>
        {children}
      </Link>
    );
  return (
    <button type={type} onClick={onClick} disabled={disabled || busy} className={`${base} ${v}`}>
      {busy ? "Working…" : children}
    </button>
  );
}

export function Panel({ title, actions, children, flush, className = "" }: { title?: ReactNode; actions?: ReactNode; children: ReactNode; flush?: boolean; className?: string }) {
  return (
    <section className={`min-w-0 rounded-[6px] border border-rule bg-paper ${className}`}>
      {(title || actions) && (
        <div className="flex items-center justify-between gap-3 border-b border-rule px-4 py-3">
          <h2 className="text-[14px] font-semibold text-ink">{title}</h2>
          {actions}
        </div>
      )}
      {/* wide tables scroll inside the panel instead of pushing the page sideways on a phone */}
      <div className={`min-w-0 overflow-x-auto ${flush ? "" : "p-4"}`}>{children}</div>
    </section>
  );
}

export function Loading({ label = "Loading" }: { label?: string }) {
  return (
    <div className="flex items-center gap-3 py-10 text-ink-3" role="status">
      <span className="inline-block h-[3px] w-10 animate-pulse rounded bg-navy/40" />
      {label}…
    </div>
  );
}

export function ErrorNote({ msg, retry }: { msg: string; retry?: () => void }) {
  return (
    <div className="my-4 flex flex-wrap items-center gap-3 rounded-[6px] border border-bad/30 bg-bad-wash px-4 py-3 text-[13.5px] text-bad">
      <span>{msg}</span>
      {retry && (
        <button onClick={retry} className="font-medium underline underline-offset-2">
          Try again
        </button>
      )}
    </div>
  );
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="px-4 py-10 text-center">
      <div className="font-medium text-ink">{title}</div>
      {children && <div className="mt-1 text-ink-3">{children}</div>}
    </div>
  );
}

export function Field({ label, hint, children, error }: { label: string; hint?: string; children: ReactNode; error?: string }) {
  return (
    <label className="block">
      <span className="mb-1 block text-[12.5px] font-medium text-ink-2">{label}</span>
      {children}
      {hint && !error && <span className="mt-1 block text-[12px] text-ink-3">{hint}</span>}
      {error && <span className="mt-1 block text-[12px] text-bad">{error}</span>}
    </label>
  );
}

export const inputCls =
  "h-9 w-full rounded-[5px] border border-rule-2 bg-paper px-2.5 text-[14px] text-ink placeholder:text-ink-3 focus:border-navy focus:outline-none";

export function Modal({ open, onClose, title, children, footer }: { open: boolean; onClose: () => void; title: string; children: ReactNode; footer?: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);
  return (
    <dialog ref={ref} onClose={onClose} className="m-auto w-[min(520px,calc(100vw-32px))] rounded-[8px] border border-rule-2 bg-paper p-0 text-ink backdrop:bg-ink/30">
      <div className="border-b border-rule px-5 py-4 text-[16px] font-semibold">{title}</div>
      <div className="px-5 py-4">{children}</div>
      {footer && <div className="flex justify-end gap-2 border-t border-rule px-5 py-3">{footer}</div>}
    </dialog>
  );
}

export function Avatar({ name, size = 28 }: { name: string; size?: number }) {
  const parts = name.replace(/\b(binti|bin|a\/p|a\/l)\b/gi, "").trim().split(/\s+/);
  const ini = (parts[0][0] + (parts[1]?.[0] ?? "")).toUpperCase();
  return (
    <span
      className="inline-flex shrink-0 items-center justify-center rounded-full bg-navy-wash font-cond font-semibold text-navy"
      style={{ width: size, height: size, fontSize: size * 0.4 }}
      aria-hidden
    >
      {ini}
    </span>
  );
}

export function Tabs({ tabs, value, onChange }: { tabs: { id: string; label: ReactNode }[]; value: string; onChange: (id: string) => void }) {
  return (
    <div className="mb-4 flex gap-1 border-b border-rule" role="tablist">
      {tabs.map((t) => (
        <button
          key={t.id}
          role="tab"
          aria-selected={value === t.id}
          onClick={() => onChange(t.id)}
          className={`-mb-px border-b-2 px-3 py-2 text-[13.5px] ${value === t.id ? "border-navy font-medium text-navy" : "border-transparent text-ink-2 hover:text-ink"}`}
        >
          {t.label}
        </button>
      ))}
    </div>
  );
}

export function Toast({ msg, onDone }: { msg: string | null; onDone: () => void }) {
  useEffect(() => {
    if (!msg) return;
    const t = setTimeout(onDone, 3500);
    return () => clearTimeout(t);
  }, [msg, onDone]);
  if (!msg) return null;
  return (
    <div role="status" className="fixed bottom-5 left-1/2 z-50 -translate-x-1/2 rounded-[6px] bg-ink px-4 py-2.5 text-[13.5px] text-white shadow-lg">
      {msg}
    </div>
  );
}
