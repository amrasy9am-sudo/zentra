"use client";

import { Trace, TraceStep } from "@/components/Trace";
import { Badge, Money, Panel } from "@/components/ui";
import { FLAG_TEXT, periodLabel, rm } from "@/lib/format";
import type { PayslipRow } from "@/lib/types";

export type PayslipDetail = {
  payslip: PayslipRow;
  companyName: string;
  position: string;
  runStatus: string;
  payDate: string;
  items: { code: string; label: string; amount: number }[];
  trace: TraceStep[];
};

function Line({ label, v, strong }: { label: string; v: number; strong?: boolean }) {
  return (
    <div className={`flex justify-between gap-4 py-1.5 ${strong ? "border-t border-ink pt-2 font-semibold" : "border-b border-rule"}`}>
      <span className={strong ? "" : "text-ink-2"}>{label}</span>
      <span className="num">{rm(v)}</span>
    </div>
  );
}

export function PayslipView({ d }: { d: PayslipDetail }) {
  const p = d.payslip;
  const earnings = d.items.filter((i) => Number(i.amount) > 0);
  const deductions = d.items.filter((i) => Number(i.amount) < 0);
  return (
    <div className="grid gap-6 xl:grid-cols-[1fr_420px]">
      <div className="rounded-[6px] border border-rule bg-paper">
        <div className="flex flex-wrap items-start justify-between gap-4 border-b-2 border-navy px-6 py-5">
          <div>
            <div className="font-cond text-[18px] font-semibold text-navy">{d.companyName}</div>
            <div className="mt-1 text-[13px] text-ink-3">Payslip for {periodLabel(p.period)}, paid {new Date(d.payDate).toLocaleDateString("en-MY", { day: "numeric", month: "long", year: "numeric" })}</div>
          </div>
          <div className="text-right">
            <div className="font-medium">{p.name}</div>
            <div className="text-[13px] text-ink-3">{p.employeeNo} · {d.position} · {p.department}</div>
          </div>
        </div>
        <div className="grid gap-8 px-6 py-5 md:grid-cols-2">
          <div>
            <h3 className="mb-1 text-[13px] font-semibold text-navy">Earnings</h3>
            <Line label="Basic salary" v={p.basicPaid} />
            {earnings.map((i) => <Line key={i.code + i.label} label={i.label} v={i.amount} />)}
            <Line label="Gross pay" v={p.gross} strong />
          </div>
          <div>
            <h3 className="mb-1 text-[13px] font-semibold text-navy">Deductions</h3>
            <Line label="EPF" v={p.epfEe} />
            <Line label="SOCSO" v={p.socsoEe} />
            <Line label="EIS" v={p.eisEe} />
            {Number(p.skbbkEe) > 0 && <Line label="SKBBK (Lindung 24 Jam)" v={p.skbbkEe} />}
            <Line label="PCB / MTD" v={p.pcb} />
            {Number(p.zakat) > 0 && <Line label="Zakat" v={p.zakat} />}
            {deductions.map((i) => <Line key={i.code + i.label} label={i.label} v={Math.abs(i.amount)} />)}
            <Line label="Total deductions" v={p.totalDeductions} strong />
          </div>
        </div>
        <div className="mx-6 mb-5 flex items-center justify-between bg-navy px-5 py-4 text-white">
          <span className="font-medium">Net pay</span>
          <span className="num text-[24px] font-semibold">RM {rm(p.net)}</span>
        </div>
        <div className="grid gap-x-8 border-t border-rule px-6 py-4 text-[13px] md:grid-cols-2">
          <div>
            <div className="mb-1 text-ink-3">Paid by the employer on top</div>
            <div className="flex justify-between"><span className="text-ink-2">EPF</span><span className="num">{rm(p.epfEr)}</span></div>
            <div className="flex justify-between"><span className="text-ink-2">SOCSO</span><span className="num">{rm(p.socsoEr)}</span></div>
            <div className="flex justify-between"><span className="text-ink-2">EIS</span><span className="num">{rm(p.eisEr)}</span></div>
            {Number(p.hrdLevy) > 0 && <div className="flex justify-between"><span className="text-ink-2">HRD Corp levy</span><span className="num">{rm(p.hrdLevy)}</span></div>}
            <div className="mt-1 flex justify-between font-semibold"><span>Total cost to employer</span><span className="num">{rm(p.employerCost)}</span></div>
          </div>
          <div className="mt-4 md:mt-0">
            <div className="mb-1 text-ink-3">Record</div>
            <div className="flex justify-between"><span className="text-ink-2">Rule set</span><span className="num">{p.ruleVersion}</span></div>
            <div className="flex justify-between"><span className="text-ink-2">Verification code</span><span className="num">{p.verificationCode ?? "issued when locked"}</span></div>
            {p.flags.length > 0 && (
              <div className="mt-2 space-y-1">
                {p.flags.map((f) => (
                  <div key={f}><Badge tone={p.acknowledged ? "muted" : "mark"}>{FLAG_TEXT[f] ?? f}</Badge></div>
                ))}
                {p.acknowledgeNote && <div className="text-ink-3">Note: {p.acknowledgeNote}</div>}
              </div>
            )}
          </div>
        </div>
      </div>

      <Panel title="How this was calculated" actions={<span className="text-[12px] text-ink-3">Net <Money v={p.net} /></span>}>
        <Trace steps={d.trace} />
        <p className="mt-3 text-[12px] leading-relaxed text-ink-3">
          EPF uses the Third Schedule wage bands. SOCSO, EIS and SKBBK use the PERKESO assumed wage, capped at RM6,000. PCB follows the LHDN
          computerised method with year-to-date income and EPF.
        </p>
      </Panel>
    </div>
  );
}
