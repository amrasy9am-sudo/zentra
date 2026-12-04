"use client";

import Link from "next/link";
import { useState } from "react";
import { HBars } from "@/components/charts";
import { Button, ErrorNote, inputCls, Loading, Money, PageHeader, Panel, Toast } from "@/components/ui";
import { api, useApi, useSession } from "@/lib/api";

type Dept = { id: number; name: string; headEmployeeId: number | null; headName: string | null; headcount: number; monthlyBasic: number | null; minCoverPct: number };

/** The share of a team that must be at work on a working day. Leave approvals and the calendar warn below it. */
function Cover({ d, canEdit, onSaved }: { d: Dept; canEdit: boolean; onSaved: (msg: string) => void }) {
  const [edit, setEdit] = useState(false);
  const [v, setV] = useState(String(d.minCoverPct));
  const [busy, setBusy] = useState(false);
  const min = Math.ceil((d.headcount * d.minCoverPct) / 100);
  async function save() {
    setBusy(true);
    try {
      await api(`/departments/${d.id}/cover`, { method: "PATCH", body: { minCoverPct: Number(v) } });
      setEdit(false);
      onSaved(`${d.name} now needs at least ${v}% at work.`);
    } catch (e) {
      onSaved((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  if (edit)
    return (
      <span className="inline-flex items-center gap-1.5">
        <input aria-label={`Minimum cover for ${d.name}, percent`} type="number" min={0} max={100} className={`${inputCls} h-7 w-16 text-right`} value={v} onChange={(e) => setV(e.target.value)} />
        <span className="text-ink-3">%</span>
        <Button small variant="primary" busy={busy} onClick={save}>Save</Button>
        <Button small variant="ghost" onClick={() => setEdit(false)}>Cancel</Button>
      </span>
    );
  return (
    <span className="inline-flex items-center gap-2">
      <span><span className="num">{d.minCoverPct}%</span> <span className="text-[12px] text-ink-3">({min} of {d.headcount})</span></span>
      {canEdit && <button type="button" className="text-[12.5px] text-navy hover:underline" onClick={() => setEdit(true)}>Change</button>}
    </span>
  );
}

export default function Departments() {
  const { data, error, reload } = useApi<Dept[]>("/departments");
  const s = useSession();
  const [toast, setToast] = useState<string | null>(null);
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading departments" />;
  const total = data.reduce((a, d) => a + d.headcount, 0);
  const basic = data.reduce((a, d) => a + Number(d.monthlyBasic ?? 0), 0);
  const sorted = [...data].sort((a, b) => b.headcount - a.headcount);
  return (
    <>
      <PageHeader title="Departments" sub={`${data.length} departments, ${total} people, RM ${Math.round(basic).toLocaleString("en-MY")} in monthly basic salary.`} />
      <div className="grid gap-6 lg:grid-cols-[1.5fr_1fr]">
        <Panel flush>
          <table className="tbl">
            <thead>
              <tr>
                <th>Department</th>
                <th>Head</th>
                <th className="r">People</th>
                <th className="r">Monthly basic</th>
                <th className="r">Average</th>
                <th>Minimum at work</th>
              </tr>
            </thead>
            <tbody>
              {sorted.map((d) => (
                <tr key={d.id}>
                  <td className="font-medium"><Link className="hover:text-navy" href={`/employees?department=${d.id}`}>{d.name}</Link></td>
                  <td>{d.headEmployeeId ? <Link className="hover:text-navy" href={`/employees/${d.headEmployeeId}`}>{d.headName}</Link> : "—"}</td>
                  <td className="r num">{d.headcount}</td>
                  <td className="r"><Money v={d.monthlyBasic} unit={false} /></td>
                  <td className="r"><Money v={d.headcount ? Number(d.monthlyBasic) / d.headcount : 0} unit={false} /></td>
                  <td className="whitespace-nowrap"><Cover d={d} canEdit={s?.role === "HR_ADMIN"} onSaved={(m) => { setToast(m); reload(); }} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
        <Panel title="Headcount">
          <HBars unit="" rows={sorted.map((d) => ({ label: d.name, value: d.headcount, note: `${Math.round((d.headcount / total) * 100)}%` }))} />
        </Panel>
      </div>
      <p className="mt-3 max-w-[720px] text-[12.5px] text-ink-3">
        Minimum at work is the share of a team that must be in on a working day. Leave approvals, the inbox and the <Link href="/calendar?tab=cover" className="text-navy hover:underline">team cover calendar</Link> warn when leave would take a team below it.
      </p>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
