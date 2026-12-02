"use client";

import { useState } from "react";
import { Button, ErrorNote, Loading, PageHeader } from "@/components/ui";
import { useApi } from "@/lib/api";
import { periodLabel, shortName } from "@/lib/format";
import type { Leave } from "@/lib/leave";

function monthNow() {
  const d = new Date(new Date().toLocaleString("en-US", { timeZone: "Asia/Kuala_Lumpur" }));
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`;
}
function shift(m: string, by: number) {
  const [y, mo] = m.split("-").map(Number);
  const d = new Date(y, mo - 1 + by, 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`;
}

export default function LeaveCalendar() {
  const [month, setMonth] = useState(monthNow());
  const { data, error, reload } = useApi<Leave[]>(`/leave/calendar?month=${month}`);
  const [y, m] = month.split("-").map(Number);
  const first = new Date(y, m - 1, 1);
  const days = new Date(y, m, 0).getDate();
  const lead = (first.getDay() + 6) % 7; // Monday first
  const today = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });
  const cells: (string | null)[] = [...Array(lead).fill(null), ...Array.from({ length: days }, (_, i) => `${month}-${String(i + 1).padStart(2, "0")}`)];

  return (
    <>
      <PageHeader
        back={{ href: "/leave", label: "Leave" }}
        title={`Who is away, ${periodLabel(month)}`}
        sub="Approved leave in solid colour, pending requests outlined."
        actions={
          <>
            <Button onClick={() => setMonth(shift(month, -1))}>Previous</Button>
            <Button onClick={() => setMonth(monthNow())}>This month</Button>
            <Button onClick={() => setMonth(shift(month, 1))}>Next</Button>
          </>
        }
      />
      {error && <ErrorNote msg={error} retry={reload} />}
      {!data ? (
        <Loading />
      ) : (
        <div className="overflow-hidden rounded-[6px] border border-rule bg-paper">
          <div className="grid grid-cols-7 border-b border-rule bg-canvas text-[12px] text-ink-3">
            {["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].map((d) => (
              <div key={d} className="px-2 py-1.5">{d}</div>
            ))}
          </div>
          <div className="grid grid-cols-7">
            {cells.map((c, i) => {
              const away = c ? data.filter((l) => l.startDate <= c && l.endDate >= c) : [];
              const weekend = i % 7 >= 5;
              return (
                <div key={i} className={`min-h-[96px] border-b border-r border-rule p-1.5 ${weekend ? "bg-[#fafaf7]" : ""} ${i % 7 === 6 ? "border-r-0" : ""}`}>
                  {c && (
                    <>
                      <div className={`num mb-1 text-[12px] ${c === today ? "inline-block rounded-[3px] bg-navy px-1 text-white" : "text-ink-3"}`}>{Number(c.slice(8))}</div>
                      {!weekend &&
                        away.slice(0, 4).map((l) => (
                          <div
                            key={l.id}
                            title={`${l.employeeName}, ${l.leaveType} (${l.status.toLowerCase()})`}
                            className={`mb-0.5 truncate rounded-[2px] px-1 text-[11.5px] leading-[18px] ${
                              l.status === "APPROVED" ? (l.leaveCode === "MC" ? "bg-[#dfe6f5] text-navy" : "bg-navy text-white") : "border border-dashed border-navy text-navy"
                            }`}
                          >
                            {shortName(l.employeeName)}
                          </div>
                        ))}
                      {!weekend && away.length > 4 && <div className="text-[11px] text-ink-3">+{away.length - 4} more</div>}
                    </>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}
      <p className="mt-3 text-[12px] text-ink-3">Light blue: sick leave. Navy: annual and other leave.</p>
    </>
  );
}
