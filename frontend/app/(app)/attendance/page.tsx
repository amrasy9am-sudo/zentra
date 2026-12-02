"use client";

import { useMemo, useState } from "react";
import { AttendanceTable } from "@/components/AttendanceTable";
import { ErrorNote, inputCls, KpiStrip, Loading, PageHeader, Panel, Tabs } from "@/components/ui";
import { useApi } from "@/lib/api";
import { date } from "@/lib/format";
import type { AttendanceDay } from "@/lib/leave";

export default function Attendance() {
  const today = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });
  const [day, setDay] = useState(today);
  const [tab, setTab] = useState("all");
  const { data, error, reload } = useApi<AttendanceDay>(`/attendance/day?date=${day}`);
  const rows = useMemo(() => {
    if (!data) return [];
    if (tab === "all") return data.rows;
    if (tab === "late") return data.rows.filter((r) => r.status === "LATE");
    if (tab === "missing") return data.rows.filter((r) => r.status === "ABSENT" || r.status === "NOT_IN");
    return data.rows.filter((r) => r.status === "ON_LEAVE");
  }, [data, tab]);

  return (
    <>
      <PageHeader
        title="Attendance"
        sub={`Clock-ins for ${date(day)}. Late means after 9:15 am.`}
        actions={<input type="date" className={`${inputCls} w-44`} value={day} max={today} onChange={(e) => setDay(e.target.value)} aria-label="Day" />}
      />
      {error && <ErrorNote msg={error} retry={reload} />}
      {!data ? (
        <Loading />
      ) : (
        <>
          <KpiStrip
            items={[
              { label: "Clocked in", value: `${data.present}/${data.headcount}` },
              { label: "Late", value: data.late, attention: data.late > 0 },
              { label: "On leave", value: data.onLeave },
              { label: "Absent without leave", value: data.absent, attention: data.absent > 0 },
            ]}
          />
          <Tabs
            value={tab}
            onChange={setTab}
            tabs={[
              { id: "all", label: "Everyone" },
              { id: "late", label: `Late (${data.late})` },
              { id: "missing", label: "Not in" },
              { id: "leave", label: `On leave (${data.onLeave})` },
            ]}
          />
          <Panel flush>
            <AttendanceTable rows={rows} />
          </Panel>
        </>
      )}
    </>
  );
}
