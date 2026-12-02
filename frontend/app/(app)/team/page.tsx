"use client";

import { useState } from "react";
import { AttendanceTable } from "@/components/AttendanceTable";
import { LeaveTable } from "@/components/LeaveTable";
import { ErrorNote, KpiStrip, Loading, PageHeader, Panel, Toast } from "@/components/ui";
import { useApi, useSession } from "@/lib/api";
import { date } from "@/lib/format";
import type { AttendanceDay, Leave } from "@/lib/leave";

export default function Team() {
  const s = useSession();
  const { data: day, error, reload } = useApi<AttendanceDay>("/attendance/day");
  const { data: leave, reload: reloadLeave } = useApi<Leave[]>("/leave/requests");
  const [toast, setToast] = useState<string | null>(null);
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!day || !leave) return <Loading label="Loading your team" />;
  const pending = leave.filter((l) => l.status === "PENDING");
  const soon = leave
    .filter((l) => l.status === "APPROVED" && l.startDate > day.date)
    .sort((a, b) => a.startDate.localeCompare(b.startDate))
    .slice(0, 6);
  return (
    <>
      <PageHeader title={`Good ${new Date().getHours() < 12 ? "morning" : "afternoon"}, ${s?.name?.split(" ")[0] ?? ""}`} sub={`Your team on ${date(day.date)}.`} />
      <KpiStrip
        items={[
          { label: "In today", value: `${day.present}/${day.headcount}` },
          { label: "Late", value: day.late, attention: day.late > 0 },
          { label: "On leave", value: day.onLeave },
          { label: "Requests waiting for you", value: pending.length, attention: pending.length > 0 },
        ]}
      />
      <div className="grid gap-6">
        <Panel title="Waiting for your decision" flush>
          <LeaveTable rows={pending} canDecide selfId={s?.employeeId} onChanged={(m) => { setToast(m); reloadLeave(); reload(); }} />
        </Panel>
        <div className="grid gap-6 xl:grid-cols-[1.6fr_1fr]">
          <Panel title="Today" flush>
            <AttendanceTable rows={day.rows} />
          </Panel>
          <Panel title="Coming up">
            {soon.length === 0 ? (
              <p className="text-ink-2">No approved leave coming up.</p>
            ) : (
              <ul className="divide-y divide-rule">
                {soon.map((l) => (
                  <li key={l.id} className="py-2">
                    <div className="font-medium">{l.employeeName}</div>
                    <div className="text-[13px] text-ink-2">
                      {l.leaveType}, {l.startDate === l.endDate ? date(l.startDate) : `${date(l.startDate, false)} – ${date(l.endDate)}`}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </Panel>
        </div>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
