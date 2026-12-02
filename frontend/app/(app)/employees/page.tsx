"use client";

import { useRouter } from "next/navigation";
import { useMemo, useState } from "react";
import { Avatar, Button, Empty, ErrorNote, inputCls, Loading, Money, PageHeader, Panel, Status } from "@/components/ui";
import { useApi, useSession } from "@/lib/api";
import { date } from "@/lib/format";
import type { Employee } from "@/lib/types";

type Dept = { id: number; name: string; headcount: number };

export default function People() {
  const router = useRouter();
  const s = useSession();
  const { data, error, reload } = useApi<Employee[]>("/employees");
  const { data: depts } = useApi<Dept[]>("/departments");
  const [q, setQ] = useState("");
  const [dept, setDept] = useState<string>("");
  const [status, setStatus] = useState<string>("");

  const rows = useMemo(() => {
    const t = q.trim().toLowerCase();
    return (data ?? []).filter(
      (e) =>
        (!t || e.fullName.toLowerCase().includes(t) || e.employeeNo.toLowerCase().includes(t) || e.position.toLowerCase().includes(t)) &&
        (!dept || String(e.departmentId) === dept) &&
        (!status || e.status === status),
    );
  }, [data, q, dept, status]);

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading people" />;
  const hr = s?.role === "HR_ADMIN";
  const foreign = data.filter((e) => !e.citizen).length;

  return (
    <>
      <PageHeader
        title="People"
        sub={hr ? `${data.length} people on the payroll, ${foreign} of them non-Malaysian.` : `${data.length} people in your department.`}
        actions={hr && <Button variant="primary" href="/employees/new">Add employee</Button>}
      />
      <div className="mb-4 flex flex-wrap gap-2">
        <input className={`${inputCls} w-64`} placeholder="Search name, number or position" value={q} onChange={(e) => setQ(e.target.value)} aria-label="Search people" />
        {hr && (
          <select className={`${inputCls} w-44`} value={dept} onChange={(e) => setDept(e.target.value)} aria-label="Department">
            <option value="">All departments</option>
            {depts?.map((d) => (
              <option key={d.id} value={d.id}>{d.name}</option>
            ))}
          </select>
        )}
        <select className={`${inputCls} w-36`} value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status">
          <option value="">Any status</option>
          <option value="ACTIVE">Active</option>
          <option value="PROBATION">Probation</option>
        </select>
        <span className="ml-auto self-center text-[13px] text-ink-3">{rows.length} shown</span>
      </div>
      <Panel flush>
        {rows.length === 0 ? (
          <Empty title="Nobody matches">Clear the search or pick another department.</Empty>
        ) : (
          <div className="overflow-x-auto">
            <table className="grid">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Position</th>
                  <th>Department</th>
                  <th>Joined</th>
                  <th>Status</th>
                  {hr && <th className="r">Basic salary</th>}
                </tr>
              </thead>
              <tbody>
                {rows.map((e) => (
                  <tr key={e.id} className="link" onClick={() => router.push(`/employees/${e.id}`)}>
                    <td>
                      <span className="flex items-center gap-2.5">
                        <Avatar name={e.fullName} size={26} />
                        <span>
                          <span className="block font-medium">{e.fullName}</span>
                          <span className="block text-[12px] text-ink-3">{e.employeeNo}{!e.citizen && " · non-Malaysian"}</span>
                        </span>
                      </span>
                    </td>
                    <td className="text-ink-2">{e.position}</td>
                    <td className="text-ink-2">{e.department}</td>
                    <td className="text-ink-2">{date(e.joinDate)}</td>
                    <td><Status s={e.status} /></td>
                    {hr && <td className="r"><Money v={e.basicSalary} unit={false} /></td>}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>
    </>
  );
}
