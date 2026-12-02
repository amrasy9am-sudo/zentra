"use client";

import Link from "next/link";
import { Status } from "@/components/ui";
import { time } from "@/lib/format";
import type { AttendanceDay } from "@/lib/leave";

export function AttendanceTable({ rows, link = true }: { rows: AttendanceDay["rows"]; link?: boolean }) {
  return (
    <div className="overflow-x-auto">
      <table className="grid">
        <thead>
          <tr>
            <th>Employee</th>
            <th>Position</th>
            <th>Status</th>
            <th className="r">In</th>
            <th className="r">Out</th>
            <th className="r">Hours</th>
            <th>Where</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.employeeId}>
              <td className="font-medium">{link ? <Link className="hover:text-navy" href={`/employees/${r.employeeId}`}>{r.name}</Link> : r.name}</td>
              <td className="text-ink-2">{r.position}</td>
              <td><Status s={r.status} /></td>
              <td className="r num">{r.clockIn ? time(r.clockIn) : "—"}</td>
              <td className="r num">{r.clockOut ? time(r.clockOut) : "—"}</td>
              <td className="r num">{r.hours ?? "—"}</td>
              <td className="text-[13px] text-ink-3">{r.location ?? ""}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
