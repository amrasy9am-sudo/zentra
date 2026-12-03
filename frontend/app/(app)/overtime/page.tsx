"use client";

import { useState } from "react";
import { RejectModal } from "@/components/DecisionModal";
import { Button, Empty, ErrorNote, KpiStrip, Loading, Money, PageHeader, Panel, Status, Tabs, Toast } from "@/components/ui";
import { api, refreshInbox, useApi, useSession } from "@/lib/api";
import { date, periodLabel, shortName } from "@/lib/format";
import type { Overtime } from "@/lib/work";

export default function OvertimeApprovals() {
  const s = useSession();
  const { data, error, reload } = useApi<Overtime[]>("/overtime");
  const [tab, setTab] = useState("pending");
  const [busy, setBusy] = useState<number | null>(null);
  const [reject, setReject] = useState<Overtime | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  async function decide(o: Overtime, decision: "APPROVED" | "REJECTED", comment?: string) {
    setBusy(o.id);
    setErr(null);
    try {
      await api(`/overtime/${o.id}/decision`, { body: { decision, comment: comment ?? null } });
      setReject(null);
      setToast(`${decision === "APPROVED" ? "Approved" : "Rejected"} ${shortName(o.employeeName)}'s overtime.`);
      reload();
      refreshInbox();
    } catch (x) {
      if (decision === "REJECTED") setErr((x as Error).message);
      else setToast((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function approveAll(list: Overtime[]) {
    for (const o of list) await decide(o, "APPROVED");
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading overtime" />;
  const month = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" }).slice(0, 7);
  const pending = data.filter((o) => o.status === "PENDING");
  const mine = data.filter((o) => o.employeeId === s?.employeeId);
  const decidable = pending.filter((o) => o.employeeId !== s?.employeeId);
  const monthApproved = data.filter((o) => o.status === "APPROVED" && o.workDate.startsWith(month));
  const rows = tab === "pending" ? pending : tab === "month" ? monthApproved : data;

  // who is close to the 104-hour monthly limit
  const byPerson = new Map<string, number>();
  for (const o of data) if ((o.status === "APPROVED" || o.status === "PENDING") && o.workDate.startsWith(month)) byPerson.set(o.employeeName, (byPerson.get(o.employeeName) ?? 0) + Number(o.hours));
  const near = [...byPerson.entries()].filter(([, h]) => h >= 80);

  return (
    <>
      <PageHeader
        title={s?.role === "MANAGER" ? "Overtime approvals" : "Overtime"}
        sub="Rates follow the Employment Act: 1.5× on a working day, 2× on Sunday, 3× on a public holiday, on basic ÷ 26 ÷ 8. Approved overtime is paid with that month's payroll."
        actions={decidable.length > 1 ? <Button variant="primary" onClick={() => approveAll(decidable)} busy={busy !== null}>Approve all {decidable.length}</Button> : undefined}
      />
      <KpiStrip
        items={[
          { label: "Waiting for approval", value: pending.length, attention: pending.length > 0, note: `${pending.reduce((a, o) => a + Number(o.hours), 0)} hours` },
          { label: `Approved in ${periodLabel(month, true)}`, value: <Money v={monthApproved.reduce((a, o) => a + Number(o.amount), 0)} />, note: `${monthApproved.reduce((a, o) => a + Number(o.hours), 0)} hours, ${new Set(monthApproved.map((o) => o.employeeId)).size} people` },
          { label: "Near the 104-hour limit", value: near.length, attention: near.length > 0, note: near.length ? near.map(([n]) => shortName(n)).join(", ") : "Nobody this month" },
        ]}
      />
      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { id: "pending", label: <>Waiting {pending.length > 0 && <span className="mark num ml-1">{pending.length}</span>}</> },
          { id: "month", label: `Approved this month (${monthApproved.length})` },
          { id: "all", label: `All (${data.length})` },
        ]}
      />
      <Panel flush>
        {rows.length === 0 ? (
          <Empty title={tab === "pending" ? "Nothing waiting" : "Nothing here"}>Overtime appears here as soon as staff log it.</Empty>
        ) : (
          <div className="overflow-x-auto">
            <table className="tbl">
              <thead>
                <tr>
                  <th>Employee</th>
                  <th>Date</th>
                  <th className="r">Hours</th>
                  <th>Rate</th>
                  <th className="r">Pay</th>
                  <th>Reason</th>
                  <th>Status</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((o) => (
                  <tr key={o.id}>
                    <td className="font-medium">{o.employeeName}</td>
                    <td className="whitespace-nowrap">{date(o.workDate)}<span className="block text-[12px] text-ink-3">{o.dayLabel}</span></td>
                    <td className="r num">{Number(o.hours)}</td>
                    <td className="num whitespace-nowrap text-[13px] text-ink-2">{Number(o.multiplier)}× RM{Number(o.hourlyRate).toFixed(2)}</td>
                    <td className="r"><Money v={o.amount} /></td>
                    <td className="max-w-[240px] text-[13px] text-ink-2">{o.reason}{o.comment && <span className="block text-ink-3">{o.approverName?.split(" ")[0]}: {o.comment}</span>}</td>
                    <td>
                      <Status s={o.status} />
                      {o.paidPeriod && <span className="block text-[12px] text-ink-3">{periodLabel(o.paidPeriod, true)} payroll</span>}
                    </td>
                    <td className="whitespace-nowrap text-right">
                      {o.status === "PENDING" && o.employeeId !== s?.employeeId && (
                        <span className="inline-flex gap-1.5">
                          <Button small variant="primary" busy={busy === o.id} onClick={() => decide(o, "APPROVED")}>Approve</Button>
                          <Button small onClick={() => { setErr(null); setReject(o); }}>Reject</Button>
                        </span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>
      {mine.length > 0 && <p className="mt-3 text-[12.5px] text-ink-3">Your own overtime is approved by someone else and is not shown with buttons here.</p>}
      <RejectModal
        title={`Reject ${reject ? shortName(reject.employeeName) : ""}'s overtime`}
        open={!!reject}
        onClose={() => setReject(null)}
        busy={busy === reject?.id}
        error={err}
        onReject={(r) => reject && decide(reject, "REJECTED", r)}
      />
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
