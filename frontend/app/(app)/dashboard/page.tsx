"use client";

import Link from "next/link";
import { CostTrend, HBars, SplitBar } from "@/components/charts";
import { ErrorNote, KpiStrip, Loading, Money, PageHeader, Panel, Status } from "@/components/ui";
import { InboxList } from "@/components/InboxList";
import { useApi } from "@/lib/api";
import type { Inbox } from "@/lib/work";
import { periodLabel, rm } from "@/lib/format";

type Dash = {
  kpi: {
    headcount: number;
    newThisMonth: number;
    payrollPeriod: string;
    payrollStatus: string;
    employerCost: number;
    previousEmployerCost: number | null;
    openFlags: number;
    pendingLeave: number;
    openTickets: number;
    breachingTickets: number;
  };
  trend: { period: string; employerCost: number; gross: number; net: number; status: string }[];
  costByDepartment: { department: string; employerCost: number; headcount: number }[];
  outToday: { employeeId: number; name: string; position: string }[];
  attendanceToday: { present: number; late: number; onLeave: number; absent: number; headcount: number };
  alerts: { level: string; title: string; detail: string; href: string }[];
  ruleVersion: string;
};

export default function Dashboard() {
  const { data: d, error, reload } = useApi<Dash>("/dashboard");
  const { data: inbox } = useApi<Inbox>("/inbox");
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!d) return <Loading label="Loading the overview" />;
  const k = d.kpi;
  // payroll and helpdesk items are already in "Needs you today"
  const alerts = inbox ? d.alerts.filter((a) => !a.href.startsWith("/payroll") && !a.href.startsWith("/helpdesk")) : d.alerts;
  const change = k.previousEmployerCost ? ((Number(k.employerCost) - Number(k.previousEmployerCost)) / Number(k.previousEmployerCost)) * 100 : null;
  const today = new Date().toLocaleDateString("en-MY", { weekday: "long", day: "numeric", month: "long", timeZone: "Asia/Kuala_Lumpur" });

  return (
    <>
      <PageHeader title="Overview" sub={`${today}. Payroll for ${periodLabel(k.payrollPeriod)} is ${k.payrollStatus === "NOT_STARTED" ? "not started" : k.payrollStatus.toLowerCase()}.`} />

      <KpiStrip
        items={[
          { label: "Headcount", value: k.headcount, note: k.newThisMonth ? `${k.newThisMonth} joined this month` : "No new joiners this month" },
          {
            label: `Employer cost, ${periodLabel(k.payrollPeriod, true)}`,
            value: <>{rm(k.employerCost, 0)}</>,
            note: change === null ? "First run" : `${change >= 0 ? "Up" : "Down"} ${Math.abs(change).toFixed(1)}% on last locked month`,
          },
          {
            label: "Payroll flags to review",
            value: k.openFlags,
            attention: k.openFlags > 0,
            note: k.openFlags ? <Link className="text-navy underline-offset-2 hover:underline" href="/payroll">Review before locking</Link> : "Nothing waiting",
          },
          { label: "Leave waiting for a decision", value: k.pendingLeave, attention: k.pendingLeave > 0, note: <Link className="text-navy underline-offset-2 hover:underline" href="/leave">Open approvals</Link> },
          {
            label: "Open helpdesk tickets",
            value: k.openTickets,
            note: k.breachingTickets ? <span className="text-bad">{k.breachingTickets} past SLA</span> : "All within SLA",
          },
        ]}
      />

      {inbox && inbox.items.some((x) => x.tone !== "info") && (
        <Panel title="Needs you today" actions={<Link href="/inbox" className="text-[13px] text-navy hover:underline">All {inbox.total} in the inbox</Link>} flush className="mb-8">
          <InboxList items={inbox.items.filter((x) => x.tone !== "info")} limit={5} />
        </Panel>
      )}

      {alerts.length > 0 && (
        <section className="mb-8" aria-label="Worth knowing">
          <h2 className="mb-2 text-[14px] font-semibold">{inbox ? "Worth knowing" : "Needs attention"}</h2>
          <ul className="divide-y divide-rule border-y border-rule bg-paper">
            {alerts.map((a, i) => (
              <li key={i}>
                <Link href={a.href} className="flex items-start gap-3 px-4 py-3 hover:bg-[#fafbf8]">
                  <span className={`mt-1.5 h-2 w-2 shrink-0 ${a.level === "attention" ? "bg-mark ring-1 ring-ink/20" : "bg-navy"}`} />
                  <span className="min-w-0">
                    <span className="block font-medium">{a.title}</span>
                    <span className="block text-[13px] text-ink-2">{a.detail}</span>
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        </section>
      )}

      <div className="grid gap-6 xl:grid-cols-[1.4fr_1fr]">
        <Panel title="Employer cost by month" actions={<span className="text-[12px] text-ink-3">Dashed: not locked yet</span>}>
          <CostTrend data={d.trend} />
          <table className="tbl mt-4 text-[13px]">
            <thead>
              <tr>
                <th>Month</th>
                <th className="r">Gross</th>
                <th className="r">Net paid</th>
                <th className="r">Employer cost</th>
                <th>Status</th>
              </tr>
            </thead>
            <tbody>
              {[...d.trend].reverse().slice(0, 3).map((t) => (
                <tr key={t.period}>
                  <td>{periodLabel(t.period)}</td>
                  <td className="r"><Money v={t.gross} unit={false} /></td>
                  <td className="r"><Money v={t.net} unit={false} /></td>
                  <td className="r"><Money v={t.employerCost} unit={false} /></td>
                  <td><Status s={t.status} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>

        <div className="space-y-6">
          <Panel title="Cost by department" actions={<span className="text-[12px] text-ink-3">RM per month</span>}>
            <HBars rows={d.costByDepartment.map((c) => ({ label: c.department, value: Number(c.employerCost), note: `· ${c.headcount}` }))} />
          </Panel>
          <Panel title="Today" actions={<Link href="/attendance" className="text-[12.5px] text-navy hover:underline">Attendance</Link>}>
            <SplitBar
              parts={[
                { label: "In", value: d.attendanceToday.present - d.attendanceToday.late, tone: "bg-navy" },
                { label: "Late", value: d.attendanceToday.late, tone: "bg-mark" },
                { label: "On leave", value: d.attendanceToday.onLeave, tone: "bg-[#9aa7cc]" },
                { label: "Absent", value: d.attendanceToday.absent, tone: "bg-bad" },
                {
                  label: "Not in yet",
                  value: Math.max(0, d.attendanceToday.headcount - d.attendanceToday.present - d.attendanceToday.onLeave - d.attendanceToday.absent),
                  tone: "bg-rule-2",
                },
              ]}
            />
            <div className="mt-4 text-[12.5px] text-ink-3">Out today</div>
            {d.outToday.length === 0 ? (
              <p className="mt-1 text-[13.5px] text-ink-2">Everyone is in.</p>
            ) : (
              <ul className="mt-1 space-y-1">
                {d.outToday.map((o) => (
                  <li key={o.employeeId} className="flex justify-between gap-3 text-[13.5px]">
                    <Link href={`/employees/${o.employeeId}`} className="hover:text-navy">{o.name}</Link>
                    <span className="text-ink-3">{o.position}</span>
                  </li>
                ))}
              </ul>
            )}
          </Panel>
        </div>
      </div>
      <p className="mt-6 text-[12px] text-ink-3">Statutory rule set in force: {d.ruleVersion}.</p>
    </>
  );
}
