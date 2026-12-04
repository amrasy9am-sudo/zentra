"use client";

import Link from "next/link";
import { useState } from "react";
import { Button, ErrorNote, Loading, Money, PageHeader, Panel, Status, Toast } from "@/components/ui";
import { InboxList } from "@/components/InboxList";
import { api, useApi } from "@/lib/api";
import type { Inbox } from "@/lib/work";
import { date, periodLabel, time } from "@/lib/format";
import type { Balance } from "@/lib/leave";
import { dayLabel, type Plan } from "@/lib/calendar";

type Summary = {
  name: string;
  role: string;
  employeeNo?: string;
  position?: string;
  department?: string;
  joinDate?: string;
  latestPayslip?: { id: number; period: string; net: number; gross: number };
  nextPayDate?: string | null;
  leaveBalances?: Balance[];
  upcomingLeave?: { id: number; start: string; end: string; status: string; days: number }[];
  openTickets?: { id: number; number: string; subject: string; status: string }[];
  attendanceThisMonth?: number;
  today: string;
};
type Log = { id: number; workDate: string; clockIn: string | null; clockOut: string | null };

export default function MyHome() {
  const { data, error, reload } = useApi<Summary>("/me/summary");
  const { data: logs, reload: reloadLogs } = useApi<Log[]>("/attendance/me");
  const { data: inbox } = useApi<Inbox>("/inbox");
  const { data: plan } = useApi<Plan>("/calendar/plan?days=1&months=4");
  const [busy, setBusy] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading />;
  const todayLog = logs?.find((l) => l.workDate === data.today);
  const al = data.leaveBalances?.find((b) => b.code === "AL");
  const mc = data.leaveBalances?.find((b) => b.code === "MC");

  async function clock() {
    setBusy(true);
    try {
      const r = await api<{ action: string }>("/attendance/clock", { body: { location: "Web" } });
      setToast(r.action === "IN" ? "Clocked in. Have a good day." : "Clocked out. See you tomorrow.");
      reloadLogs();
    } catch (e) {
      setToast((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeader title={`Hi, ${data.name.split(" ")[0]}`} sub={data.position ? `${data.position}, ${data.department}. ${data.employeeNo}.` : undefined} />

      <div className="mb-6 flex flex-wrap items-center justify-between gap-4 rounded-[6px] border border-rule bg-paper px-5 py-4">
        <div>
          <div className="text-[12.5px] text-ink-3">Today, {date(data.today)}</div>
          <div className="mt-0.5 text-[15px]">
            {!todayLog ? "You have not clocked in yet." : todayLog.clockOut ? `In at ${time(todayLog.clockIn)}, out at ${time(todayLog.clockOut)}.` : `Clocked in at ${time(todayLog.clockIn)}.`}
          </div>
        </div>
        {!todayLog?.clockOut && (
          <Button variant="primary" onClick={clock} busy={busy}>
            {todayLog ? "Clock out" : "Clock in"}
          </Button>
        )}
      </div>

      {inbox && inbox.items.length > 0 && (
        <Panel title="Waiting for you" actions={<Link href="/inbox" className="text-[13px] text-navy hover:underline">Open inbox</Link>} flush className="mb-6">
          <InboxList items={inbox.items} limit={4} />
        </Panel>
      )}

      <nav aria-label="Quick actions" className="mb-6 flex flex-wrap gap-2">
        <Button href="/me/leave">Apply for leave</Button>
        <Button href="/me/overtime">Log overtime</Button>
        <Button href="/me/claims">Send a claim</Button>
        <Button href="/me/documents">Form EA and letters</Button>
        <Button href="/me/tickets">Ask HR</Button>
      </nav>

      {(() => {
        // the nearest break where one day of leave buys at least four days off, without leaving the team short
        const next = plan?.groups.flatMap((g) => g.options.map((o) => ({ g, o }))).find(({ o }) => o.leaveDays === 1 && o.daysOff >= 4 && o.cover !== "SHORT" && o.balanceOk);
        if (!next) return null;
        return (
          <div className="mb-6 flex flex-wrap items-center justify-between gap-3 rounded-[6px] border border-mark bg-mark-soft px-5 py-3.5">
            <p className="text-[14px]">
              <b>{next.g.title}.</b> Take {dayLabel(next.o.leaveDates[0], { weekday: "long", day: "numeric", month: "short" })} off and you get{" "}
              <b className="num">{next.o.daysOff}</b> days in a row, {dayLabel(next.o.start)} to {dayLabel(next.o.end)}. Your team stays covered.
            </p>
            <span className="flex gap-2">
              <Button small variant="primary" href={next.o.applyHref}>Apply</Button>
              <Button small href="/calendar?tab=plan">More ideas</Button>
            </span>
          </div>
        );
      })()}

      <div className="grid gap-6 md:grid-cols-3">
        <Panel title="Latest payslip">
          {data.latestPayslip ? (
            <>
              <div className="text-[13px] text-ink-3">{periodLabel(data.latestPayslip.period)}, take-home</div>
              <Money v={data.latestPayslip.net} className="mt-1 block text-[28px] font-semibold text-navy" />
              <div className="mt-3 flex gap-2">
                <Button small href={`/payslips/${data.latestPayslip.id}`}>Open</Button>
                <Button small variant="ghost" href="/me/payslips">All payslips</Button>
              </div>
              {data.nextPayDate && <p className="mt-3 text-[12.5px] text-ink-3">Next pay day {date(data.nextPayDate)}.</p>}
            </>
          ) : (
            <p className="text-ink-2">Your first payslip appears here after HR locks the month.</p>
          )}
        </Panel>
        <Panel title="Leave left this year">
          <div className="grid grid-cols-2 gap-3">
            <div>
              <div className="text-[13px] text-ink-3">Annual</div>
              <div className="num text-[28px] font-semibold">{al ? Number(al.remaining) : "—"}<span className="text-[14px] font-normal text-ink-3"> / {al?.entitled}</span></div>
            </div>
            <div>
              <div className="text-[13px] text-ink-3">Sick</div>
              <div className="num text-[28px] font-semibold">{mc ? Number(mc.remaining) : "—"}<span className="text-[14px] font-normal text-ink-3"> / {mc?.entitled}</span></div>
            </div>
          </div>
          {data.upcomingLeave && data.upcomingLeave.length > 0 && (
            <ul className="mt-3 space-y-1 text-[13px]">
              {data.upcomingLeave.map((l) => (
                <li key={l.id} className="flex items-center justify-between gap-2">
                  <span>{l.start === l.end ? date(l.start) : `${date(l.start, false)} – ${date(l.end)}`}</span>
                  <Status s={l.status} />
                </li>
              ))}
            </ul>
          )}
          <div className="mt-3"><Button small href="/me/leave">Apply for leave</Button></div>
        </Panel>
        <Panel title="Questions to HR">
          {data.openTickets && data.openTickets.length > 0 ? (
            <ul className="space-y-2">
              {data.openTickets.map((t) => (
                <li key={t.id}>
                  <Link href={`/helpdesk/${t.id}`} className="block hover:text-navy">
                    <span className="block text-[13.5px] font-medium">{t.subject}</span>
                    <span className="flex items-center gap-2 text-[12px] text-ink-3"><span className="num">{t.number}</span> <Status s={t.status} /></span>
                  </Link>
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-ink-2">Nothing open.</p>
          )}
          <div className="mt-3"><Button small href="/me/tickets">Ask HR</Button></div>
        </Panel>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
