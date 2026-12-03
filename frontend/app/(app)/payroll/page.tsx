"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { Button, Empty, ErrorNote, Field, inputCls, Loading, Modal, Money, PageHeader, Panel, Status } from "@/components/ui";
import { api, useApi } from "@/lib/api";
import { date, periodLabel } from "@/lib/format";
import type { Run } from "@/lib/types";

function nextPeriod(runs: Run[]) {
  const now = new Date(new Date().toLocaleString("en-US", { timeZone: "Asia/Kuala_Lumpur" }));
  const cur = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
  if (!runs.some((r) => r.period === cur)) return cur;
  const [y, m] = runs[0].period.split("-").map(Number);
  return m === 12 ? `${y + 1}-01` : `${y}-${String(m + 1).padStart(2, "0")}`;
}

export default function PayrollRuns() {
  const router = useRouter();
  const { data, error, reload } = useApi<Run[]>("/payroll/runs");
  const [open, setOpen] = useState(false);
  const [period, setPeriod] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  async function create() {
    setBusy(true);
    setErr(null);
    try {
      const r = await api<Run>("/payroll/runs", { body: { period } });
      router.push(`/payroll/${r.id}`);
    } catch (e) {
      setErr((e as Error).message);
      setBusy(false);
    }
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading payroll runs" />;
  const current = data.find((r) => r.status !== "LOCKED");

  return (
    <>
      <PageHeader
        title="Payroll"
        sub="One run per month. Calculate, review every flag, then lock to publish payslips and the statutory figures."
        actions={
          <Button
            variant="primary"
            onClick={() => {
              setPeriod(nextPeriod(data));
              setOpen(true);
            }}
          >
            Start a payroll run
          </Button>
        }
      />

      {current && (
        <Panel className="mb-6">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div>
              <div className="flex items-center gap-2">
                <span className="text-[16px] font-semibold">{periodLabel(current.period)}</span>
                <Status s={current.status} />
              </div>
              <p className="mt-1 text-ink-2">
                {current.employeeCount} employees, pay day {date(current.payDate)}.{" "}
                {current.openFlags > 0 ? <span className="mark">{current.openFlags} flags need review before you can lock.</span> : "All flags reviewed. Ready to lock."}
              </p>
            </div>
            <Button variant="primary" href={`/payroll/${current.id}`}>
              {current.openFlags > 0 ? "Review flags" : "Review and lock"}
            </Button>
          </div>
        </Panel>
      )}

      <Panel title="All runs" flush>
        {data.length === 0 ? (
          <Empty title="No payroll runs yet">Start this month’s run to calculate everyone’s pay.</Empty>
        ) : (
          <div className="overflow-x-auto">
            <table className="tbl">
              <thead>
                <tr>
                  <th>Month</th>
                  <th>Status</th>
                  <th className="r">People</th>
                  <th className="r">Gross</th>
                  <th className="r">EPF</th>
                  <th className="r">SOCSO, EIS, SKBBK</th>
                  <th className="r">PCB</th>
                  <th className="r">Net paid</th>
                  <th className="r">Employer cost</th>
                  <th>Locked</th>
                </tr>
              </thead>
              <tbody>
                {data.map((r) => (
                  <tr key={r.id} className="link" onClick={() => router.push(`/payroll/${r.id}`)}>
                    <td className="font-medium">{periodLabel(r.period)}</td>
                    <td><Status s={r.status} /></td>
                    <td className="r num">{r.employeeCount}</td>
                    <td className="r"><Money v={r.gross} unit={false} /></td>
                    <td className="r"><Money v={r.epfTotal} unit={false} /></td>
                    <td className="r"><Money v={r.perkesoTotal} unit={false} /></td>
                    <td className="r"><Money v={r.pcbTotal} unit={false} /></td>
                    <td className="r"><Money v={r.net} unit={false} /></td>
                    <td className="r font-medium"><Money v={r.employerCost} unit={false} /></td>
                    <td className="text-[13px] text-ink-3">{r.lockedAt ? `${date(r.lockedAt)}, ${r.lockedBy?.split(" ")[0]}` : "—"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>

      <Modal
        open={open}
        onClose={() => setOpen(false)}
        title="Start a payroll run"
        footer={
          <>
            <Button onClick={() => setOpen(false)}>Cancel</Button>
            <Button variant="primary" onClick={create} busy={busy}>
              Calculate {period && periodLabel(period)}
            </Button>
          </>
        }
      >
        <Field label="Month" hint="Everyone active in that month is included. Approved unpaid leave and one-off pay items are picked up automatically.">
          <input type="month" className={inputCls} value={period} onChange={(e) => setPeriod(e.target.value)} />
        </Field>
        {err && <p className="mt-3 text-[13px] text-bad">{err}</p>}
      </Modal>
    </>
  );
}
