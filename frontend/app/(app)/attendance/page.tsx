"use client";

import { useMemo, useState } from "react";
import { AttendanceTable } from "@/components/AttendanceTable";
import { ErrorNote, inputCls, KpiStrip, Loading, PageHeader, Panel, Tabs } from "@/components/ui";
import { useApi } from "@/lib/api";
import { date } from "@/lib/format";
import type { AttendanceDay } from "@/lib/leave";

export default function Attendance() {
  const today = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });
  // the demo keeps 90 days of clock-in history
  const earliest = new Date(Date.now() - 90 * 86400000).toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });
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
        actions={<input type="date" className={`${inputCls} w-44`} value={day} min={earliest} max={today} onChange={(e) => setDay(e.target.value)} aria-label="Day" />}
      />
      {error && <ErrorNote msg={error} retry={reload} />}
      {!data ? (
        <Loading />
      ) : (
        <>
          {data.noRecords && (
            <div className="mb-6 rounded-[6px] border border-rule bg-paper px-4 py-3 text-[13.5px] text-ink-2">
              Nobody clocked in on this day, so ZENTRA shows it as having no attendance record rather than marking {data.headcount} people absent. That usually
              means a public holiday or a day before clock-in was in use. The demo keeps 90 days of history.
            </div>
          )}
          <KpiStrip
            items={[
              { label: "Clocked in", value: `${data.present}/${data.headcount}` },
              { label: "Late", value: data.late, attention: data.late > 0 },
              { label: "On leave", value: data.onLeave },
              { label: "Absent without leave", value: data.noRecords ? "—" : data.absent, attention: !data.noRecords && data.absent > 0 },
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
