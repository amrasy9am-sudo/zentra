"use client";

import Link from "next/link";
import { HBars, SplitBar } from "@/components/charts";
import { ErrorNote, Loading, PageHeader, Panel, Status } from "@/components/ui";
import { useApi } from "@/lib/api";
import { periodLabel, rm } from "@/lib/format";

type Overview = {
  year: number;
  payroll: { period: string; status: string; headcount: number; gross: number; net: number; epf: number; perkeso: number; pcb: number; hrd: number; employerCost: number }[];
  headcountByDepartment: Record<string, number>;
  citizens: number;
  nonCitizens: number;
  tenure: Record<string, number>;
  leaveDaysByType: Record<string, number>;
  tickets: { total: number; resolved: number; slaMetPercent: number };
};

export default function Reports() {
  const { data, error, reload } = useApi<Overview>("/reports/overview");
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Building reports" />;
  const t = data.payroll.reduce(
    (a, p) => ({ gross: a.gross + Number(p.gross), epf: a.epf + Number(p.epf), perkeso: a.perkeso + Number(p.perkeso), pcb: a.pcb + Number(p.pcb), hrd: a.hrd + Number(p.hrd), cost: a.cost + Number(p.employerCost), net: a.net + Number(p.net) }),
    { gross: 0, epf: 0, perkeso: 0, pcb: 0, hrd: 0, cost: 0, net: 0 },
  );
  const latestLocked = [...data.payroll].reverse().find((p) => p.status === "LOCKED");

  return (
    <>
      <PageHeader
        title={`Reports, ${data.year}`}
        sub="Payroll totals by month, workforce make-up, leave taken and helpdesk performance."
        actions={latestLocked && <Link className="text-[13.5px] font-medium text-navy hover:underline" href={`/reports/statutory?period=${latestLocked.period}`}>Statutory summary for {periodLabel(latestLocked.period, true)}</Link>}
      />
      <Panel title="Payroll register" flush className="mb-6">
        <div className="overflow-x-auto">
          <table className="tbl text-[13px]">
            <thead>
              <tr>
                <th>Month</th>
                <th className="r">People</th>
                <th className="r">Gross</th>
                <th className="r">EPF (both)</th>
                <th className="r">SOCSO, EIS, SKBBK</th>
                <th className="r">PCB</th>
                <th className="r">HRD levy</th>
                <th className="r">Net</th>
                <th className="r">Employer cost</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {data.payroll.map((p) => (
                <tr key={p.period}>
                  <td className="font-medium">{p.status === "LOCKED" ? <Link className="hover:text-navy" href={`/reports/statutory?period=${p.period}`}>{periodLabel(p.period)}</Link> : periodLabel(p.period)}</td>
                  <td className="r num">{p.headcount}</td>
                  <td className="r num">{rm(p.gross)}</td>
                  <td className="r num">{rm(p.epf)}</td>
                  <td className="r num">{rm(p.perkeso)}</td>
                  <td className="r num">{rm(p.pcb)}</td>
                  <td className="r num">{rm(p.hrd)}</td>
                  <td className="r num">{rm(p.net)}</td>
                  <td className="r num font-medium">{rm(p.employerCost)}</td>
                  <td><Status s={p.status} /></td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr className="font-semibold">
                <td className="px-3 py-2.5">Year to date</td>
                <td></td>
                <td className="r num px-3">{rm(t.gross)}</td>
                <td className="r num px-3">{rm(t.epf)}</td>
                <td className="r num px-3">{rm(t.perkeso)}</td>
                <td className="r num px-3">{rm(t.pcb)}</td>
                <td className="r num px-3">{rm(t.hrd)}</td>
                <td className="r num px-3">{rm(t.net)}</td>
                <td className="r num px-3">{rm(t.cost)}</td>
                <td></td>
              </tr>
            </tfoot>
          </table>
        </div>
      </Panel>
      <div className="grid gap-6 lg:grid-cols-3">
        <Panel title="Headcount by department">
          <HBars unit="" rows={Object.entries(data.headcountByDepartment).sort((a, b) => b[1] - a[1]).map(([k, v]) => ({ label: k, value: v }))} />
          <div className="mt-5">
            <SplitBar parts={[{ label: "Malaysian", value: data.citizens, tone: "bg-navy" }, { label: "Non-Malaysian", value: data.nonCitizens, tone: "bg-[#9aa7cc]" }]} />
          </div>
        </Panel>
        <Panel title="Length of service">
          <HBars unit="" rows={Object.entries(data.tenure).map(([k, v]) => ({ label: k, value: v }))} />
        </Panel>
        <Panel title="Leave days taken">
          <HBars unit="" rows={Object.entries(data.leaveDaysByType).sort((a, b) => Number(b[1]) - Number(a[1])).map(([k, v]) => ({ label: k, value: Number(v) }))} />
          <div className="mt-5 border-t border-rule pt-3 text-[13px] text-ink-2">
            Helpdesk: {data.tickets.total} tickets, {data.tickets.resolved} resolved, <span className="font-semibold text-ink">{data.tickets.slaMetPercent}%</span> within SLA.
          </div>
        </Panel>
      </div>
    </>
  );
}
