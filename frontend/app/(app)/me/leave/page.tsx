"use client";

import { FormEvent, useMemo, useState } from "react";
import { Button, ErrorNote, Field, inputCls, Loading, PageHeader, Panel, Status, Toast } from "@/components/ui";
import { api, useApi } from "@/lib/api";
import { date } from "@/lib/format";
import type { Balance, Leave } from "@/lib/leave";

function workdays(a: string, b: string) {
  if (!a || !b || b < a) return 0;
  let n = 0;
  for (let d = new Date(a + "T00:00:00"); d <= new Date(b + "T00:00:00"); d.setDate(d.getDate() + 1)) if (d.getDay() % 6 !== 0) n++;
  return n;
}

export default function MyLeave() {
  const { data: bal, reload: reloadBal } = useApi<Balance[]>("/leave/balances");
  const { data: mine, error, reload } = useApi<Leave[]>("/leave/requests?mine=true");
  const [f, setF] = useState({ leaveTypeId: "", startDate: "", endDate: "", reason: "", halfDay: false });
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const s = useMemo(() => bal?.find((b) => String(b.leaveTypeId) === f.leaveTypeId), [bal, f.leaveTypeId]);
  const days = f.halfDay && workdays(f.startDate, f.endDate || f.startDate) === 1 ? 0.5 : workdays(f.startDate, f.endDate || f.startDate);
  const own = mine ?? [];

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy("apply");
    setErr(null);
    try {
      await api("/leave/requests", { body: { ...f, leaveTypeId: Number(f.leaveTypeId), endDate: f.endDate || f.startDate } });
      setF({ leaveTypeId: f.leaveTypeId, startDate: "", endDate: "", reason: "", halfDay: false });
      setToast("Sent to your manager.");
      reload();
      reloadBal();
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function cancel(l: Leave) {
    setBusy(`c${l.id}`);
    try {
      await api(`/leave/requests/${l.id}/cancel`, { method: "POST" });
      setToast("Request cancelled.");
      reload();
      reloadBal();
    } catch (x) {
      setToast((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!bal || !mine) return <Loading />;
  return (
    <>
      <PageHeader title="My leave" sub="Entitlements follow the Employment Act and rise with years of service." />
      <div className="mb-6 overflow-x-auto rounded-[6px] border border-rule bg-paper">
        <table className="grid">
          <thead>
            <tr>
              <th>Type</th>
              <th className="r">Entitled</th>
              <th className="r">Taken</th>
              <th className="r">Pending</th>
              <th className="r">Left</th>
            </tr>
          </thead>
          <tbody>
            {bal.filter((b) => ["AL", "MC", "HOSP", "UL"].includes(b.code) || Number(b.taken) > 0).map((b) => (
              <tr key={b.leaveTypeId}>
                <td>{b.name}{!b.paid && <span className="ml-2 text-[12px] text-ink-3">deducted from pay</span>}</td>
                <td className="r num">{b.entitled}</td>
                <td className="r num">{Number(b.taken)}</td>
                <td className="r num">{Number(b.pending)}</td>
                <td className="r num font-semibold">{Number(b.remaining)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="grid gap-6 lg:grid-cols-[380px_1fr]">
        <Panel title="Apply">
          <form onSubmit={submit} className="space-y-3">
            <Field label="Leave type">
              <select required className={inputCls} value={f.leaveTypeId} onChange={(e) => setF({ ...f, leaveTypeId: e.target.value })}>
                <option value="">Choose</option>
                {bal.map((b) => <option key={b.leaveTypeId} value={b.leaveTypeId}>{b.name}</option>)}
              </select>
            </Field>
            <div className="grid grid-cols-2 gap-3">
              <Field label="From"><input type="date" required className={inputCls} value={f.startDate} onChange={(e) => setF({ ...f, startDate: e.target.value, endDate: f.endDate && f.endDate < e.target.value ? e.target.value : f.endDate })} /></Field>
              <Field label="To"><input type="date" className={inputCls} min={f.startDate} value={f.endDate} onChange={(e) => setF({ ...f, endDate: e.target.value })} /></Field>
            </div>
            <label className="flex items-center gap-2 text-[13px] text-ink-2">
              <input type="checkbox" checked={f.halfDay} onChange={(e) => setF({ ...f, halfDay: e.target.checked })} /> Half day (single day only)
            </label>
            <Field label="Reason"><textarea className={`${inputCls} h-20 py-2`} value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} /></Field>
            {f.startDate && (
              <p className="text-[13px] text-ink-2">
                {days} working day{days === 1 ? "" : "s"}
                {s && s.paid && <>; you would have {Number(s.remaining) - days} left.</>}
                {s && !s.paid && <>; deducted from that month’s pay.</>}
              </p>
            )}
            {err && <p className="text-[13px] text-bad">{err}</p>}
            <Button type="submit" variant="primary" busy={busy === "apply"}>Send request</Button>
          </form>
        </Panel>
        <Panel title="My requests" flush>
          <table className="grid">
            <thead>
              <tr>
                <th>Type</th>
                <th>Dates</th>
                <th className="r">Days</th>
                <th>Status</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {own.map((l) => (
                <tr key={l.id}>
                  <td>{l.leaveType}</td>
                  <td className="whitespace-nowrap">{l.startDate === l.endDate ? date(l.startDate) : `${date(l.startDate, false)} – ${date(l.endDate)}`}
                    {l.comment && <span className="block text-[12px] text-ink-3">{l.approverName?.split(" ")[0]}: {l.comment}</span>}
                  </td>
                  <td className="r num">{Number(l.days)}</td>
                  <td><Status s={l.status} /></td>
                  <td className="text-right">
                    {(l.status === "PENDING" || (l.status === "APPROVED" && l.startDate > new Date().toLocaleDateString("en-CA"))) && (
                      <Button small variant="ghost" busy={busy === `c${l.id}`} onClick={() => cancel(l)}>Cancel</Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
