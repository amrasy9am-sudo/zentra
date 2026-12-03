"use client";

import { FormEvent, useEffect, useState } from "react";
import { Button, Empty, ErrorNote, Field, inputCls, Loading, Money, PageHeader, Panel, Status, Toast } from "@/components/ui";
import { api, refreshInbox, useApi } from "@/lib/api";
import { date, periodLabel } from "@/lib/format";
import type { OtQuote, Overtime } from "@/lib/work";

const today = () => new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });

export default function MyOvertime() {
  const { data, error, reload } = useApi<Overtime[]>("/overtime?mine=true");
  const [f, setF] = useState({ workDate: today(), hours: "2", reason: "" });
  const [quote, setQuote] = useState<OtQuote | null>(null);
  const [qErr, setQErr] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  useEffect(() => {
    const h = Number(f.hours);
    if (!f.workDate || !h) return setQuote(null);
    const t = setTimeout(() => {
      api<OtQuote>(`/overtime/quote?date=${f.workDate}&hours=${h}`)
        .then((q) => { setQuote(q); setQErr(null); })
        .catch((e) => { setQuote(null); setQErr((e as Error).message); });
    }, 250);
    return () => clearTimeout(t);
  }, [f.workDate, f.hours]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy("send");
    setErr(null);
    try {
      await api("/overtime", { body: { workDate: f.workDate, hours: Number(f.hours), reason: f.reason } });
      setF({ ...f, reason: "" });
      setToast("Sent to your manager for approval.");
      reload();
      refreshInbox();
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function cancel(o: Overtime) {
    setBusy(`c${o.id}`);
    try {
      await api(`/overtime/${o.id}/cancel`, { method: "POST" });
      setToast("Overtime cancelled.");
      reload();
    } catch (x) {
      setToast((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading />;
  const month = today().slice(0, 7);
  const thisMonth = data.filter((o) => o.workDate.startsWith(month) && (o.status === "APPROVED" || o.status === "PENDING"));
  const approvedPay = thisMonth.filter((o) => o.status === "APPROVED").reduce((s, o) => s + Number(o.amount), 0);
  const hours = thisMonth.reduce((s, o) => s + Number(o.hours), 0);

  return (
    <>
      <PageHeader title="My overtime" sub="Log overtime the day after you work it. Your manager approves it and it is paid with that month's salary." />
      <div className="grid gap-6 lg:grid-cols-[380px_1fr]">
        <div className="space-y-6">
          <Panel title="Log overtime">
            <form onSubmit={submit} className="space-y-3">
              <div className="grid grid-cols-2 gap-3">
                <Field label="Date worked"><input type="date" required max={today()} className={inputCls} value={f.workDate} onChange={(e) => setF({ ...f, workDate: e.target.value })} /></Field>
                <Field label="Hours beyond normal"><input type="number" required min="0.5" max="12" step="0.5" className={inputCls} value={f.hours} onChange={(e) => setF({ ...f, hours: e.target.value })} /></Field>
              </div>
              <Field label="What was it for?"><textarea required className={`${inputCls} h-20 py-2`} value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} placeholder="e.g. Late delivery run to Port Klang" /></Field>
              {quote && (
                <div className="rounded-[5px] bg-canvas px-3 py-2.5 text-[13px] leading-relaxed text-ink-2">
                  <div className="font-medium text-ink">{quote.dayLabel}</div>
                  <div className="num">
                    {Number(quote.hours)} h × RM{Number(quote.hourlyRate).toFixed(2)} × {Number(quote.multiplier)} = <span className="font-semibold text-navy">RM{Number(quote.amount).toFixed(2)}</span>
                  </div>
                  <div className="text-[12px] text-ink-3">
                    Hourly rate is basic ÷ 26 days ÷ 8 hours (Employment Act s60I). {Number(quote.monthHours)} of {quote.monthCap} hours used this month.
                    {!quote.actCovered && " Your pay is above RM4,000, so overtime is paid under company policy at the same rates."}
                  </div>
                </div>
              )}
              {qErr && <p className="text-[13px] text-bad">{qErr}</p>}
              {err && <p className="text-[13px] text-bad">{err}</p>}
              <Button type="submit" variant="primary" busy={busy === "send"}>Send for approval</Button>
            </form>
          </Panel>
          <Panel title={periodLabel(month)}>
            <div className="grid grid-cols-2 gap-4">
              <div>
                <div className="text-[12.5px] text-ink-3">Hours logged</div>
                <div className="num mt-1 text-[22px] font-semibold">{hours}</div>
              </div>
              <div>
                <div className="text-[12.5px] text-ink-3">Approved pay</div>
                <Money v={approvedPay} className="mt-1 block text-[22px] font-semibold text-navy" />
              </div>
            </div>
          </Panel>
        </div>
        <Panel title="History" flush>
          {data.length === 0 ? (
            <Empty title="No overtime yet">Overtime you log appears here with its approval and the payroll it was paid in.</Empty>
          ) : (
            <div className="overflow-x-auto">
              <table className="tbl">
                <thead>
                  <tr>
                    <th>Date</th>
                    <th className="r">Hours</th>
                    <th>Rate</th>
                    <th className="r">Pay</th>
                    <th>Status</th>
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  {data.map((o) => (
                    <tr key={o.id}>
                      <td className="whitespace-nowrap">
                        {date(o.workDate)}
                        <span className="block max-w-[260px] text-[12px] text-ink-3">{o.reason}</span>
                        {o.comment && <span className="block text-[12px] text-bad">{o.approverName?.split(" ")[0]}: {o.comment}</span>}
                      </td>
                      <td className="r num">{Number(o.hours)}</td>
                      <td className="text-[13px] text-ink-2">{Number(o.multiplier)}× <span className="text-ink-3">{o.dayLabel.split(":")[0]}</span></td>
                      <td className="r"><Money v={o.amount} /></td>
                      <td>
                        <Status s={o.status} />
                        {o.paidPeriod && <span className="block text-[12px] text-ink-3">In {periodLabel(o.paidPeriod, true)} payroll</span>}
                      </td>
                      <td className="text-right">
                        {o.status === "PENDING" && <Button small variant="ghost" busy={busy === `c${o.id}`} onClick={() => cancel(o)}>Cancel</Button>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Panel>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
