"use client";

import Link from "next/link";
import { HBars } from "@/components/charts";
import { ErrorNote, Loading, Money, PageHeader, Panel } from "@/components/ui";
import { useApi } from "@/lib/api";

type Dept = { id: number; name: string; headEmployeeId: number | null; headName: string | null; headcount: number; monthlyBasic: number | null };

export default function Departments() {
  const { data, error, reload } = useApi<Dept[]>("/departments");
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
          <table className="grid">
            <thead>
              <tr>
                <th>Department</th>
                <th>Head</th>
                <th className="r">People</th>
                <th className="r">Monthly basic</th>
                <th className="r">Average</th>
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
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
        <Panel title="Headcount">
          <HBars unit="" rows={sorted.map((d) => ({ label: d.name, value: d.headcount, note: `${Math.round((d.headcount / total) * 100)}%` }))} />
        </Panel>
      </div>
    </>
  );
}
