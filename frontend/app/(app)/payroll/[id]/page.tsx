"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useMemo, useState } from "react";
import { Badge, Button, ErrorNote, inputCls, KpiStrip, Loading, Modal, Money, PageHeader, Panel, Status, Toast } from "@/components/ui";
import { api, useApi } from "@/lib/api";
import { date, dateTime, FLAG_TEXT, periodLabel, rm } from "@/lib/format";
import type { PayslipRow, Run } from "@/lib/types";

type Detail = { run: Run; payslips: PayslipRow[]; previous: Run | null };

export default function RunDetail() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const { data, error, reload, setData } = useApi<Detail>(`/payroll/runs/${id}`);
  const [notes, setNotes] = useState<Record<number, string>>({});
  const [busy, setBusy] = useState<string | null>(null);
  const [lockOpen, setLockOpen] = useState(false);
  const [confirm, setConfirm] = useState("");
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [q, setQ] = useState("");

  const rows = useMemo(() => {
    if (!data) return [];
    const s = q.trim().toLowerCase();
    return data.payslips.filter((p) => !s || p.name.toLowerCase().includes(s) || p.department.toLowerCase().includes(s) || p.employeeNo.toLowerCase().includes(s));
  }, [data, q]);

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading the run" />;
  const { run, previous } = data;
  const open = data.payslips.filter((p) => !p.acknowledged);
  const reviewed = data.payslips.filter((p) => p.acknowledged && p.flags.length > 0);
  const phrase = `LOCK ${periodLabel(run.period, true).toUpperCase()}`;
  const locked = run.status === "LOCKED";
  const diff = (a: number, b?: number | null) => (b ? ((a - b) / b) * 100 : null);

  async function ack(p: PayslipRow) {
    setBusy(`ack-${p.id}`);
    try {
      const r = await api<Run>(`/payroll/runs/${run.id}/acknowledge`, { body: { payslipId: p.id, note: notes[p.id] || null } });
      setData({ ...data!, run: r, payslips: data!.payslips.map((x) => (x.id === p.id ? { ...x, acknowledged: true, acknowledgeNote: notes[p.id] || null } : x)) });
    } catch (e) {
      setToast((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function recalc() {
    setBusy("calc");
    try {
      await api(`/payroll/runs/${run.id}/calculate`, { method: "POST" });
      await reload();
      setToast("Recalculated with the latest salaries, leave and pay items.");
    } catch (e) {
      setToast((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function lock() {
    setBusy("lock");
    setErr(null);
    try {
      await api(`/payroll/runs/${run.id}/lock`, { body: { confirmation: confirm } });
      setLockOpen(false);
      await reload();
      setToast(`${periodLabel(run.period)} locked. Payslips are now visible to employees.`);
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  const d = diff(Number(run.employerCost), previous?.employerCost);

  return (
    <>
      <PageHeader
        back={{ href: "/payroll", label: "Payroll" }}
        title={
          <span className="flex items-center gap-3">
            Payroll for {periodLabel(run.period)} <Status s={run.status} />
          </span>
        }
        sub={
          locked
            ? `Locked by ${run.lockedBy} on ${dateTime(run.lockedAt)}. Pay day ${date(run.payDate)}.`
            : `Pay day ${date(run.payDate)}. Review each flag, then lock to publish ${run.employeeCount} payslips.`
        }
        actions={
          locked ? (
            <Button href={`/reports/statutory?period=${run.period}`}>Statutory summary</Button>
          ) : (
            <>
              <Button onClick={recalc} busy={busy === "calc"}>Recalculate</Button>
              <Button variant="primary" disabled={open.length > 0} onClick={() => { setConfirm(""); setErr(null); setLockOpen(true); }}>
                Lock {periodLabel(run.period, true)}
              </Button>
            </>
          )
        }
      />

      <KpiStrip
        items={[
          { label: "Gross pay", value: rm(run.gross, 0), note: previous ? `${periodLabel(previous.period, true)}: ${rm(previous.gross, 0)}` : undefined },
          { label: "EPF, employee and employer", value: rm(run.epfTotal, 0) },
          { label: "SOCSO, EIS and SKBBK", value: rm(run.perkesoTotal, 0) },
          { label: "PCB withheld", value: rm(run.pcbTotal, 0) },
          { label: "Net to banks", value: rm(run.net, 0) },
          { label: "Employer cost", value: rm(run.employerCost, 0), note: d === null ? undefined : `${d >= 0 ? "+" : ""}${d.toFixed(1)}% on ${periodLabel(previous!.period, true)}` },
        ]}
      />

      {!locked && (
        <Panel
          className="mb-6"
          title={open.length ? <span><span className="mark">{open.length} to review</span></span> : "Flags"}
          actions={<span className="text-[12.5px] text-ink-3">{reviewed.length} reviewed</span>}
          flush
        >
          {open.length === 0 ? (
            <p className="px-4 py-4 text-ink-2">Every flag has been reviewed. You can lock this run.</p>
          ) : (
            <ul className="divide-y divide-rule">
              {open.map((p) => (
                <li key={p.id} className="grid gap-3 px-4 py-3 md:grid-cols-[minmax(0,1.2fr)_minmax(0,1.3fr)_auto] md:items-center">
                  <div className="min-w-0">
                    <Link href={`/payslips/${p.id}`} className="font-medium hover:text-navy">{p.name}</Link>
                    <div className="text-[12.5px] text-ink-3">{p.department} · gross <Money v={p.gross} /> · net <Money v={p.net} /></div>
                  </div>
                  <ul className="space-y-0.5 text-[13px]">
                    {p.flags.map((f) => (
                      <li key={f} className="text-ink">{FLAG_TEXT[f] ?? f}</li>
                    ))}
                  </ul>
                  <div className="flex items-center gap-2">
                    <input
                      className={`${inputCls} h-8 w-48 text-[13px]`}
                      placeholder="Note (optional)"
                      value={notes[p.id] ?? ""}
                      onChange={(e) => setNotes({ ...notes, [p.id]: e.target.value })}
                      aria-label={`Note for ${p.name}`}
                    />
                    <Button small onClick={() => ack(p)} busy={busy === `ack-${p.id}`}>Mark reviewed</Button>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      )}

      <Panel
        title={`Payslips (${data.payslips.length})`}
        actions={<input className={`${inputCls} h-8 w-56 text-[13px]`} placeholder="Search name or department" value={q} onChange={(e) => setQ(e.target.value)} aria-label="Search payslips" />}
        flush
      >
        <div className="overflow-x-auto">
          <table className="grid text-[13px]">
            <thead>
              <tr>
                <th>Employee</th>
                <th>Department</th>
                <th className="r">Gross</th>
                <th className="r">EPF</th>
                <th className="r">SOCSO</th>
                <th className="r">EIS</th>
                <th className="r">SKBBK</th>
                <th className="r">PCB</th>
                <th className="r">Other</th>
                <th className="r">Net</th>
                <th className="r">Employer cost</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {rows.map((p) => (
                <tr key={p.id} className="link" onClick={() => router.push(`/payslips/${p.id}`)}>
                  <td className="font-medium">{p.name}</td>
                  <td className="text-ink-2">{p.department}</td>
                  <td className="r num">{rm(p.gross)}</td>
                  <td className="r num">{rm(p.epfEe)}</td>
                  <td className="r num">{rm(p.socsoEe)}</td>
                  <td className="r num">{rm(p.eisEe)}</td>
                  <td className="r num">{rm(p.skbbkEe)}</td>
                  <td className="r num">{rm(p.pcb)}</td>
                  <td className="r num">{rm(p.otherDeductions)}</td>
                  <td className="r num font-semibold">{rm(p.net)}</td>
                  <td className="r num">{rm(p.employerCost)}</td>
                  <td>{p.flags.length > 0 && (p.acknowledged ? <Badge tone="muted">Reviewed</Badge> : <Badge tone="mark">Flag</Badge>)}</td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr className="font-semibold">
                <td className="px-3 py-2.5" colSpan={2}>Total</td>
                <td className="r num px-3">{rm(run.gross)}</td>
                <td colSpan={6}></td>
                <td className="r num px-3">{rm(run.net)}</td>
                <td className="r num px-3">{rm(run.employerCost)}</td>
                <td></td>
              </tr>
            </tfoot>
          </table>
        </div>
      </Panel>

      <Modal
        open={lockOpen}
        onClose={() => setLockOpen(false)}
        title={`Lock ${periodLabel(run.period)}`}
        footer={
          <>
            <Button onClick={() => setLockOpen(false)}>Cancel</Button>
            <Button variant="primary" onClick={lock} busy={busy === "lock"} disabled={confirm.trim().toUpperCase() !== phrase}>
              Lock and publish
            </Button>
          </>
        }
      >
        <p className="text-ink-2">
          Locking publishes {run.employeeCount} payslips to employees, gives each one a verification code, and freezes the figures used for KWSP,
          PERKESO, LHDN and HRD Corp. It cannot be undone.
        </p>
        <label className="mt-4 block">
          <span className="mb-1 block text-[12.5px] text-ink-2">
            Type <span className="num font-semibold text-ink">{phrase}</span> to confirm
          </span>
          <input className={inputCls} value={confirm} onChange={(e) => setConfirm(e.target.value)} autoFocus />
        </label>
        {err && <p className="mt-3 text-[13px] text-bad">{err}</p>}
      </Modal>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
