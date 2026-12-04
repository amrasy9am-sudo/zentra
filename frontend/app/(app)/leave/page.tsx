"use client";

import { useState } from "react";
import { LeaveTable } from "@/components/LeaveTable";
import { Button, ErrorNote, Loading, PageHeader, Panel, Tabs, Toast } from "@/components/ui";
import { useApi, useSession } from "@/lib/api";
import type { Leave } from "@/lib/leave";
import type { CoverCheck } from "@/lib/calendar";

export default function LeaveApprovals() {
  const s = useSession();
  const { data, error, reload } = useApi<Leave[]>("/leave/requests");
  const [tab, setTab] = useState("pending");
  const [toast, setToast] = useState<string | null>(null);
  // what approving each pending request would do to its team's cover
  const pendingIds = (data ?? []).filter((l) => l.status === "PENDING").map((l) => l.id).join(",");
  const { data: impact, reload: reloadImpact } = useApi<Record<string, CoverCheck>>(pendingIds && (s?.role === "HR_ADMIN" || s?.role === "MANAGER") ? `/calendar/impact?ids=${pendingIds}` : null);
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading leave requests" />;
  const pending = data.filter((l) => l.status === "PENDING");
  const upcoming = data.filter((l) => l.status === "APPROVED" && new Date(l.endDate) >= new Date(new Date().toDateString()));
  const rows = tab === "pending" ? pending : tab === "upcoming" ? upcoming.sort((a, b) => a.startDate.localeCompare(b.startDate)) : data;
  return (
    <>
      <PageHeader
        title={s?.role === "MANAGER" ? "Leave approvals" : "Leave"}
        sub={s?.role === "MANAGER" ? "Requests from your department. Approved leave flows into payroll automatically." : "Every request in the company. Unpaid leave is deducted in payroll for the month it falls in."}
        actions={<><Button href="/calendar?tab=cover">Team cover</Button><Button href="/calendar">Calendar</Button></>}
      />
      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { id: "pending", label: <>Waiting {pending.length > 0 && <span className="mark num ml-1">{pending.length}</span>}</> },
          { id: "upcoming", label: `Approved, upcoming (${upcoming.length})` },
          { id: "all", label: `All (${data.length})` },
        ]}
      />
      <Panel flush>
        <LeaveTable rows={rows} impact={impact} canDecide={s?.role === "HR_ADMIN" || s?.role === "MANAGER"} selfId={s?.employeeId} onChanged={(m) => { setToast(m); reload(); reloadImpact(); }} />
      </Panel>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
