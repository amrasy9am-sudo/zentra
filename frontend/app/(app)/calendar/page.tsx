"use client";

import Link from "next/link";
import { useEffect, useMemo, useState } from "react";
import { Badge, Button, Empty, ErrorNote, Loading, PageHeader, Panel, Tabs } from "@/components/ui";
import { useApi, useSession } from "@/lib/api";
import { periodLabel } from "@/lib/format";
import { addDays, dayLabel, isWeekend, iso, todayMy, type CalEvent, type CalView, type DayCover, type Plan, type PlanOption } from "@/lib/calendar";

// ------------------------------------------------------------------ layers

type Layer = { id: string; label: string; kinds: CalEvent["kind"][] };
const LAYERS: Layer[] = [
  { id: "holidays", label: "Public holidays", kinds: ["HOLIDAY"] },
  { id: "people", label: "People away", kinds: ["LEAVE"] },
  { id: "overtime", label: "Overtime", kinds: ["OVERTIME"] },
  { id: "money", label: "Pay and statutory", kinds: ["PAYDAY", "STATUTORY", "PAYROLL"] },
  { id: "milestones", label: "Service milestones", kinds: ["MILESTONE"] },
  { id: "helpdesk", label: "Helpdesk deadlines", kinds: ["HELPDESK"] },
  { id: "news", label: "Announcements", kinds: ["ANNOUNCEMENT"] },
];
const KIND_LABEL: Record<CalEvent["kind"], string> = {
  HOLIDAY: "Public holiday",
  LEAVE: "Leave",
  OVERTIME: "Overtime",
  PAYDAY: "Pay day",
  STATUTORY: "Statutory",
  PAYROLL: "Payroll",
  MILESTONE: "Milestone",
  HELPDESK: "Helpdesk",
  ANNOUNCEMENT: "Announcement",
};
const CHIP: Record<CalEvent["tone"], string> = {
  holiday: "bg-mark-soft text-ink",
  leave: "bg-navy text-white",
  pending: "border border-dashed border-navy text-navy",
  work: "bg-navy-wash text-navy-ink",
  money: "bg-good-wash text-good",
  warn: "bg-mark text-ink",
  people: "border border-rule-2 text-ink-2",
  bad: "bg-bad-wash text-bad",
  info: "border border-rule-2 text-ink-3",
};
const COVER_TONE: Record<DayCover["status"], string> = { OK: "bg-good", AT_RISK: "bg-mark", SHORT: "bg-bad" };

function monthOf(s: string) {
  return s.slice(0, 7);
}
function shiftMonth(m: string, by: number) {
  const [y, mo] = m.split("-").map(Number);
  const d = new Date(y, mo - 1 + by, 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`;
}
function gridFor(month: string) {
  const [y, m] = month.split("-").map(Number);
  const first = new Date(y, m - 1, 1);
  const start = new Date(first);
  start.setDate(1 - ((first.getDay() + 6) % 7)); // back to Monday
  const days: string[] = [];
  for (let i = 0; i < 42; i++) {
    const d = new Date(start);
    d.setDate(start.getDate() + i);
    days.push(iso(d));
  }
  // drop a sixth row that lies wholly in the next month
  return days.slice(35).every((d) => monthOf(d) !== month) ? days.slice(0, 35) : days;
}
function covers(e: CalEvent, d: string) {
  return e.date <= d && (e.endDate ?? e.date) >= d;
}

// ------------------------------------------------------------------ page

export default function CalendarPage() {
  const s = useSession();
  const [tab, setTab] = useState("month");
  const [month, setMonth] = useState(monthOf(todayMy()));
  const [day, setDay] = useState(todayMy());

  useEffect(() => {
    const q = new URLSearchParams(window.location.search);
    if (q.get("tab")) setTab(q.get("tab")!);
    const d = q.get("day");
    if (d && /^\d{4}-\d{2}-\d{2}$/.test(d)) {
      setDay(d);
      setMonth(monthOf(d));
    }
  }, []);

  const approver = s?.role === "HR_ADMIN" || s?.role === "MANAGER";
  const tabs = [
    { id: "month", label: "Month" },
    ...(s?.employeeId ? [{ id: "plan", label: "Plan a break" }] : []),
    ...(approver ? [{ id: "cover", label: "Team cover" }] : []),
  ];

  return (
    <>
      <PageHeader
        title="Calendar"
        sub={
          s?.role === "HR_ADMIN"
            ? "Holidays, leave, overtime, pay day, statutory deadlines and service milestones for the whole company, with the cover each team has left."
            : s?.role === "MANAGER"
              ? "Your department's leave, overtime and milestones on one calendar, with how many people are left at work each day."
              : "Holidays, your leave and overtime, pay day, and who in your team is away."
        }
      />
      <Tabs tabs={tabs} value={tab} onChange={setTab} />
      {tab === "month" && <MonthView month={month} setMonth={setMonth} day={day} setDay={setDay} role={s?.role ?? null} />}
      {tab === "plan" && <PlanView />}
      {tab === "cover" && (
        <CoverView
          hr={s?.role === "HR_ADMIN"}
          open={(d) => {
            setDay(d);
            setMonth(monthOf(d));
            setTab("month");
          }}
        />
      )}
    </>
  );
}

// ------------------------------------------------------------------ month

function ArrowButton({ dir, label, onClick }: { dir: "prev" | "next"; label: string; onClick: () => void }) {
  return (
    <button type="button" onClick={onClick} aria-label={label} title={label}
      className="grid h-8 w-8 place-items-center rounded-[5px] border border-rule-2 bg-paper text-ink-2 transition-colors hover:border-navy hover:bg-navy-wash hover:text-navy">
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden>
        {dir === "prev" ? <path d="M15 18l-6-6 6-6" /> : <path d="M9 18l6-6-6-6" />}
      </svg>
    </button>
  );
}

function MonthView({ month, setMonth, day, setDay, role }: { month: string; setMonth: (m: string) => void; day: string; setDay: (d: string) => void; role: string | null }) {
  const cells = useMemo(() => gridFor(month), [month]);
  const from = cells[0];
  const to = cells[cells.length - 1];
  const { data, error, reload } = useApi<CalView>(`/calendar?from=${from}&to=${to}`);
  const [off, setOff] = useState<Set<string>>(new Set());
  const today = todayMy();

  if (error) return <ErrorNote msg={error} retry={reload} />;
  const present = new Set((data?.events ?? []).map((e) => e.kind));
  const layers = LAYERS.filter((l) => l.kinds.some((k) => present.has(k)) || (l.id === "holidays"));
  const visible = (data?.events ?? []).filter((e) => !LAYERS.some((l) => off.has(l.id) && l.kinds.includes(e.kind)));
  const showCover = !off.has("cover");
  const coverBy = new Map<string, DayCover[]>();
  for (const c of data?.cover ?? []) coverBy.set(c.date, [...(coverBy.get(c.date) ?? []), c]);
  const worst = (d: string) => {
    const cs = coverBy.get(d) ?? [];
    return cs.find((c) => c.status === "SHORT") ?? cs.find((c) => c.status === "AT_RISK") ?? (cs.length === 1 ? cs[0] : undefined);
  };
  const toggle = (id: string) => setOff((o) => {
    const n = new Set(o);
    if (n.has(id)) n.delete(id);
    else n.add(id);
    return n;
  });
  const ics = `/api/calendar/ics?from=${month}-01&to=${iso(new Date(Number(month.slice(0, 4)), Number(month.slice(5)), 0))}`;

  return (
    <>
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <ArrowButton dir="prev" label={`Previous month, ${periodLabel(shiftMonth(month, -1))}`} onClick={() => setMonth(shiftMonth(month, -1))} />
          <h2 className="font-cond min-w-[150px] text-center text-[20px] font-semibold">{periodLabel(month)}</h2>
          <ArrowButton dir="next" label={`Next month, ${periodLabel(shiftMonth(month, 1))}`} onClick={() => setMonth(shiftMonth(month, 1))} />
          {month !== monthOf(today) && <Button small variant="ghost" onClick={() => { setMonth(monthOf(today)); setDay(today); }}>Today</Button>}
        </div>
        <a href={ics} className="text-[13px] text-navy hover:underline" download>Add this month to Google Calendar or Outlook (.ics)</a>
      </div>

      <div className="mb-3 flex flex-wrap gap-1.5" role="group" aria-label="Show on the calendar">
        {layers.map((l) => (
          <button key={l.id} type="button" aria-pressed={!off.has(l.id)} onClick={() => toggle(l.id)}
            className={`h-7 rounded-full border px-3 text-[12.5px] ${off.has(l.id) ? "border-rule-2 text-ink-3" : "border-navy bg-navy-wash text-navy-ink"}`}>
            {l.label}
          </button>
        ))}
        {(data?.cover.length ?? 0) > 0 && (
          <button type="button" aria-pressed={showCover} onClick={() => toggle("cover")}
            className={`h-7 rounded-full border px-3 text-[12.5px] ${showCover ? "border-navy bg-navy-wash text-navy-ink" : "border-rule-2 text-ink-3"}`}>
            Team cover
          </button>
        )}
      </div>

      {!data ? (
        <Loading label="Loading the calendar" />
      ) : (
        <div className="grid gap-6 xl:grid-cols-[1fr_340px]">
          <div className="self-start overflow-x-auto rounded-[6px] border border-rule bg-paper">
            <div className="grid min-w-[640px] grid-cols-7 border-b border-rule bg-canvas text-[12px] text-ink-3">
              {["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].map((d) => <div key={d} className="px-2 py-1.5">{d}</div>)}
            </div>
            <div className="grid min-w-[640px] grid-cols-7">
              {cells.map((d, i) => {
                const inMonth = monthOf(d) === month;
                const hol = visible.find((e) => e.kind === "HOLIDAY" && e.date === d);
                const evs = visible.filter((e) => e.kind !== "HOLIDAY" && covers(e, d) && !(e.kind === "LEAVE" && isWeekend(d)));
                // only flag days that need attention; the day panel has the full numbers
                const w0 = showCover && !hol && !isWeekend(d) ? worst(d) : undefined;
                const w = w0 && w0.status !== "OK" ? w0 : undefined;
                const sel = d === day;
                return (
                  <button
                    key={d}
                    type="button"
                    onClick={() => setDay(d)}
                    aria-label={`${dayLabel(d, { weekday: "long", day: "numeric", month: "long" })}${hol ? `, ${hol.title}` : ""}, ${evs.length} item${evs.length === 1 ? "" : "s"}`}
                    aria-pressed={sel}
                    className={`relative flex min-h-[104px] flex-col items-stretch border-b border-r border-rule p-1.5 text-left align-top ${i % 7 === 6 ? "border-r-0" : ""} ${hol ? "bg-mark-soft/60" : isWeekend(d) ? "bg-[#fafaf7]" : ""} ${inMonth ? "" : "opacity-45"} ${sel ? "outline outline-2 -outline-offset-2 outline-navy" : "hover:bg-navy-wash/40"}`}
                  >
                    <span className="flex items-start justify-between gap-1">
                      <span className={`num text-[12px] ${d === today ? "rounded-[3px] bg-navy px-1 text-white" : "text-ink-3"}`}>{Number(d.slice(8))}</span>
                      {w && (
                        <span className={`num whitespace-nowrap rounded-[3px] px-1 text-[11px] ${w.status === "SHORT" ? "bg-bad text-white" : w.status === "AT_RISK" ? "bg-mark text-ink" : "text-ink-3"}`}
                          title={`${w.department}: ${w.onDuty} of ${w.headcount} at work, minimum ${w.minOnDuty}`}>
                          {w.onDuty}/{w.headcount}
                        </span>
                      )}
                    </span>
                    {hol && <span className="mt-0.5 line-clamp-2 text-[11.5px] font-medium leading-[14px] text-ink">{hol.title}</span>}
                    <span className="mt-1 flex flex-col gap-0.5">
                      {evs.slice(0, 3).map((e) => (
                        <span key={e.id} className={`truncate rounded-[2px] px-1 text-[11.5px] leading-[18px] ${CHIP[e.tone]}`}>{e.title}</span>
                      ))}
                      {evs.length > 3 && <span className="text-[11px] text-ink-3">+{evs.length - 3} more</span>}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
          <DayPanel day={day} events={visible.filter((e) => covers(e, day))} cover={showCover ? coverBy.get(day) ?? [] : []} role={role} />
          {data.notes.length > 0 && <p className="text-[12px] text-ink-3 xl:col-span-2">{data.notes.join(" ")}</p>}
        </div>
      )}
    </>
  );
}

function DayPanel({ day, events, cover, role }: { day: string; events: CalEvent[]; cover: DayCover[]; role: string | null }) {
  const sorted = [...cover].sort((a, b) => ["SHORT", "AT_RISK", "OK"].indexOf(a.status) - ["SHORT", "AT_RISK", "OK"].indexOf(b.status));
  return (
    <Panel title={dayLabel(day, { weekday: "long", day: "numeric", month: "long", year: "numeric" })} className="self-start">
      {events.length === 0 && cover.length === 0 && <p className="text-[13px] text-ink-3">Nothing on this day.</p>}
      <ul className="space-y-3">
        {events.map((e) => (
          <li key={e.id} className="text-[13px]">
            <div className="flex items-center gap-2">
              <span className={`inline-block h-2.5 w-2.5 shrink-0 rounded-[2px] ${CHIP[e.tone]}`} aria-hidden />
              <span className="text-[11.5px] uppercase tracking-[0.02em] text-ink-3">{KIND_LABEL[e.kind]}</span>
            </div>
            <div className="mt-0.5 font-medium">{e.title}</div>
            {e.detail && <p className="text-ink-2">{e.detail}</p>}
            {e.href && <Link href={e.href} className="text-[12.5px] text-navy hover:underline">Open</Link>}
          </li>
        ))}
      </ul>
      {sorted.length > 0 && (
        <div className={events.length ? "mt-4 border-t border-rule pt-3" : ""}>
          <div className="mb-2 text-[12px] font-medium text-ink-3">At work</div>
          <ul className="space-y-2.5">
            {sorted.map((c) => (
              <li key={c.departmentId} className="text-[13px]">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-medium">{c.department}</span>
                  <span className="num">{c.onDuty} of {c.headcount}</span>
                </div>
                <div className="mt-1 h-1.5 overflow-hidden rounded-full bg-rule">
                  <div className={`h-full ${COVER_TONE[c.status]}`} style={{ width: `${(c.onDuty / Math.max(1, c.headcount)) * 100}%` }} />
                </div>
                <p className="mt-1 text-[12px] text-ink-3">
                  Minimum {c.minOnDuty} ({c.minCoverPct}%).{" "}
                  {c.status === "SHORT" && <span className="text-bad">Below the minimum. </span>}
                  {c.status === "AT_RISK" && <span className="text-ink">Approving the pending request{c.pending.length > 1 ? "s" : ""} would take the team below it. </span>}
                  {c.away.length > 0 && <>Away: {c.away.join(", ")}. </>}
                  {c.pending.length > 0 && <>Waiting: {c.pending.join(", ")}.</>}
                </p>
              </li>
            ))}
          </ul>
          {role === "HR_ADMIN" && <p className="mt-3 text-[12px] text-ink-3">Change a department&rsquo;s minimum on <Link href="/departments" className="text-navy hover:underline">Departments</Link>.</p>}
        </div>
      )}
    </Panel>
  );
}

// ------------------------------------------------------------------ break planner

/** One square per day of the break: navy for leave, yellow for public holidays, grey for weekends. */
function BreakStrip({ o, holidays }: { o: PlanOption; holidays: Set<string> }) {
  const days: string[] = [];
  for (let d = o.start; d <= o.end; d = addDays(d, 1)) days.push(d);
  return (
    <span className="flex flex-wrap gap-[3px]" aria-hidden>
      {days.map((d) => {
        const leave = o.leaveDates.includes(d);
        const hol = holidays.has(d);
        return (
          <span key={d} title={dayLabel(d)}
            className={`num grid h-6 w-6 place-items-center rounded-[3px] text-[10.5px] ${leave ? "bg-navy text-white" : hol ? "bg-mark text-ink" : "bg-rule text-ink-3"}`}>
            {Number(d.slice(8))}
          </span>
        );
      })}
    </span>
  );
}

function CoverBadge({ o }: { o: PlanOption }) {
  if (o.cover === "SHORT") return <Badge tone="bad">Team short</Badge>;
  if (o.cover === "AT_MIN") return <Badge tone="mark">Team at minimum</Badge>;
  return <Badge tone="good">Team cover OK</Badge>;
}

function PlanView() {
  const [days, setDays] = useState(2);
  const [months, setMonths] = useState(6);
  const { data, error, reload, loading } = useApi<Plan>(`/calendar/plan?days=${days}&months=${months}`);
  const hol = useMemo(() => new Set((data?.groups ?? []).flatMap((g) => g.holidayDates)), [data]);
  const best = useMemo(() => {
    const all = (data?.groups ?? []).flatMap((g) => g.options.map((o) => ({ o, g })));
    return all.filter(({ o }) => o.cover !== "SHORT" && o.balanceOk).sort((a, b) => b.o.value - a.o.value || b.o.daysOff - a.o.daysOff || a.o.start.localeCompare(b.o.start)).slice(0, 3);
  }, [data]);
  if (error) return <ErrorNote msg={error} retry={reload} />;

  return (
    <>
      <div className="mb-5 flex flex-wrap items-end gap-6">
        <div>
          <div className="mb-1 text-[12.5px] text-ink-3">Days of leave to spend on one break</div>
          <div className="inline-flex overflow-hidden rounded-[5px] border border-rule-2" role="group" aria-label="Days of leave">
            {[1, 2, 3, 4, 5].map((n) => (
              <button key={n} type="button" aria-pressed={days === n} onClick={() => setDays(n)}
                className={`num h-8 w-10 border-r border-rule-2 text-[13.5px] last:border-r-0 ${days === n ? "bg-navy text-white" : "bg-paper hover:bg-navy-wash"}`}>{n}</button>
            ))}
          </div>
        </div>
        <div>
          <div className="mb-1 text-[12.5px] text-ink-3">Look ahead</div>
          <div className="inline-flex overflow-hidden rounded-[5px] border border-rule-2" role="group" aria-label="Look ahead">
            {[3, 6, 12].map((n) => (
              <button key={n} type="button" aria-pressed={months === n} onClick={() => setMonths(n)}
                className={`h-8 border-r border-rule-2 px-3 text-[13.5px] last:border-r-0 ${months === n ? "bg-navy text-white" : "bg-paper hover:bg-navy-wash"}`}>{n} months</button>
            ))}
          </div>
        </div>
        {data && (
          <p className="max-w-[520px] text-[13px] text-ink-2">
            You have <b className="num">{Number(data.annualLeft)}</b> day{Number(data.annualLeft) === 1 ? "" : "s"} of annual leave left this year. {data.department} needs at least {data.minCoverPct}% of its {data.headcount} people at work, so every suggestion is checked against the leave your team has already taken or asked for.
          </p>
        )}
      </div>

      {!data || loading ? (
        <Loading label="Finding your best breaks" />
      ) : data.groups.length === 0 ? (
        <Empty title="No public holidays to build on">Try looking further ahead.</Empty>
      ) : (
        <>
          {best.length > 0 && (
            <Panel title="Best value" className="mb-6">
              <ul className="divide-y divide-rule">
                {best.map(({ o, g }) => (
                  <li key={g.title + o.start} className="flex flex-wrap items-center gap-x-5 gap-y-2 py-3 first:pt-0 last:pb-0">
                    <div className="min-w-[210px]">
                      <div className="font-cond text-[22px] font-semibold leading-tight"><span className="num">{o.leaveDays}</span> day{o.leaveDays === 1 ? "" : "s"} of leave, <span className="num">{o.daysOff}</span> days off</div>
                      <div className="text-[12.5px] text-ink-3">{g.title}, {dayLabel(o.start)} to {dayLabel(o.end)}</div>
                    </div>
                    <BreakStrip o={o} holidays={hol} />
                    <span className="ml-auto flex items-center gap-2"><CoverBadge o={o} /><Button small variant="primary" href={o.applyHref}>Apply</Button></span>
                  </li>
                ))}
              </ul>
            </Panel>
          )}
          <div className="grid gap-4 lg:grid-cols-2">
            {data.groups.map((g) => (
              <Panel key={g.holidayDates.join()} title={g.title} actions={<span className="text-[12px] text-ink-3">{g.holidayDates.map((d) => dayLabel(d)).join(", ")}</span>}>
                {g.provisional && <p className="mb-2 text-[12px] text-ink-3">The date depends on the sighting of the moon and can move by a day.</p>}
                <ul className="space-y-3">
                  {g.options.map((o) => (
                    <li key={o.start + o.leaveDays} className="flex flex-wrap items-center gap-x-4 gap-y-1.5">
                      <div className="w-[118px] text-[13px]"><b className="num">{o.leaveDays}</b> leave → <b className="num">{o.daysOff}</b> days off</div>
                      <BreakStrip o={o} holidays={hol} />
                      <span className="ml-auto flex items-center gap-2">
                        <CoverBadge o={o} />
                        <Button small href={o.applyHref} variant={o.cover === "SHORT" || !o.balanceOk ? "ghost" : "secondary"}>Apply</Button>
                      </span>
                      {(o.cover !== "OK" || !o.balanceOk) && (
                        <p className="w-full text-[12px] text-ink-3">
                          {o.cover !== "OK" && o.tightestDay && <>On {dayLabel(o.tightestDay)} your team would be {o.onDuty} of {o.headcount} at work (minimum {o.minOnDuty}){o.colleaguesAway.length > 0 && <>; already off: {o.colleaguesAway.join(", ")}</>}. </>}
                          {!o.balanceOk && <>You have {Number(o.balanceLeft)} day{Number(o.balanceLeft) === 1 ? "" : "s"} of annual leave left for that year.</>}
                        </p>
                      )}
                    </li>
                  ))}
                </ul>
              </Panel>
            ))}
          </div>
          <p className="mt-4 text-[12px] text-ink-3">
            Navy squares are leave days, yellow ones public holidays, grey ones weekends. Public holidays inside your leave are not taken from your balance. Holidays are Selangor&rsquo;s, including replacement days when a holiday falls on a Sunday.
          </p>
        </>
      )}
    </>
  );
}

// ------------------------------------------------------------------ team cover

function CoverView({ hr, open }: { hr: boolean; open: (d: string) => void }) {
  const from = todayMy();
  const to = addDays(from, 41);
  const { data, error, reload } = useApi<CalView>(`/calendar?from=${from}&to=${to}`);
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Working out cover" />;
  const days = [...new Set(data.cover.map((c) => c.date))].sort();
  const depts = [...new Map(data.cover.map((c) => [c.departmentId, c.department])).entries()].sort((a, b) => a[1].localeCompare(b[1]));
  const at = new Map(data.cover.map((c) => [`${c.departmentId}:${c.date}`, c]));
  const problems = data.cover.filter((c) => c.status !== "OK").sort((a, b) => a.date.localeCompare(b.date));
  return (
    <>
      <p className="mb-4 max-w-[720px] text-[13.5px] text-ink-2">
        People at work on each working day of the next six weeks, after approved leave. Red is below the team&rsquo;s minimum; yellow means it is fine now, but approving what is pending would take it below.
        {hr && <> Minimums are set per department on <Link href="/departments" className="text-navy hover:underline">Departments</Link>.</>}
      </p>
      <div className="mb-6 overflow-x-auto rounded-[6px] border border-rule bg-paper">
        <table className="tbl">
          <thead>
            <tr>
              <th className="sticky left-0 bg-paper">Department</th>
              {days.map((d) => <th key={d} className="r whitespace-nowrap text-[11px]">{dayLabel(d, { day: "numeric", month: "short" })}</th>)}
            </tr>
          </thead>
          <tbody>
            {depts.map(([id, name]) => (
              <tr key={id}>
                <td className="sticky left-0 whitespace-nowrap bg-paper font-medium">{name}</td>
                {days.map((d) => {
                  const c = at.get(`${id}:${d}`);
                  if (!c) return <td key={d} />;
                  return (
                    <td key={d} className="r p-0.5">
                      <button type="button" onClick={() => open(d)} title={`${c.onDuty} of ${c.headcount} at work, minimum ${c.minOnDuty}`}
                        className={`num h-7 w-9 rounded-[3px] text-[12px] ${c.status === "SHORT" ? "bg-bad text-white" : c.status === "AT_RISK" ? "bg-mark text-ink" : "text-ink-2 hover:bg-navy-wash"}`}>
                        {c.onDuty}
                      </button>
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <Panel title="Days to watch">
        {problems.length === 0 ? (
          <p className="text-[13px] text-ink-3">Every team stays above its minimum for the next six weeks, even if every pending request is approved.</p>
        ) : (
          <ul className="divide-y divide-rule">
            {problems.map((c) => (
              <li key={c.departmentId + c.date} className="flex flex-wrap items-center justify-between gap-2 py-2.5 text-[13px] first:pt-0 last:pb-0">
                <span>
                  <b>{dayLabel(c.date)}</b>, {c.department}: {c.onDuty} of {c.headcount} at work, minimum {c.minOnDuty}.{" "}
                  <span className="text-ink-3">{c.away.length > 0 && <>Away: {c.away.join(", ")}. </>}{c.pending.length > 0 && <>Waiting: {c.pending.join(", ")}.</>}</span>
                </span>
                <span className="flex items-center gap-2">
                  {c.status === "SHORT" ? <Badge tone="bad">Below minimum</Badge> : <Badge tone="mark">Pending would breach</Badge>}
                  <Button small href="/leave">Leave requests</Button>
                </span>
              </li>
            ))}
          </ul>
        )}
      </Panel>
    </>
  );
}
