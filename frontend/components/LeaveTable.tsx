"use client";

import { useState } from "react";
import { Button, Empty, Field, inputCls, Modal, Status } from "@/components/ui";
import { api } from "@/lib/api";
import { date } from "@/lib/format";
import type { Leave } from "@/lib/leave";

export function LeaveTable({ rows, onChanged, canDecide, showEmployee = true, selfId }: { rows: Leave[]; onChanged: (msg: string) => void; canDecide: boolean; showEmployee?: boolean; selfId?: number | null }) {
  const [reject, setReject] = useState<Leave | null>(null);
  const [comment, setComment] = useState("");
  const [busy, setBusy] = useState<number | null>(null);
  const [err, setErr] = useState<string | null>(null);

  async function decide(l: Leave, decision: "APPROVED" | "REJECTED", c?: string) {
    setBusy(l.id);
    setErr(null);
    try {
      await api(`/leave/requests/${l.id}/decision`, { body: { decision, comment: c || null } });
      setReject(null);
      onChanged(`${decision === "APPROVED" ? "Approved" : "Rejected"} ${l.employeeName.split(" ")[0]}’s ${l.leaveType.toLowerCase()}.`);
    } catch (e) {
      setErr((e as Error).message);
      if (decision === "APPROVED") onChanged((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  if (rows.length === 0) return <Empty title="Nothing here">New requests appear here as soon as they are submitted.</Empty>;

  return (
    <>
      <div className="overflow-x-auto">
        <table className="grid">
          <thead>
            <tr>
              {showEmployee && <th>Employee</th>}
              <th>Type</th>
              <th>Dates</th>
              <th className="r">Days</th>
              <th>Reason</th>
              <th>Status</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {rows.map((l) => (
              <tr key={l.id}>
                {showEmployee && <td className="font-medium">{l.employeeName}</td>}
                <td className="text-ink-2">{l.leaveType}</td>
                <td className="whitespace-nowrap">{l.startDate === l.endDate ? date(l.startDate) : `${date(l.startDate, false)} – ${date(l.endDate)}`}</td>
                <td className="r num">{Number(l.days)}</td>
                <td className="max-w-[280px] text-[13px] text-ink-2">
                  {l.reason}
                  {l.comment && <span className="block text-ink-3">{l.approverName?.split(" ")[0]}: {l.comment}</span>}
                </td>
                <td><Status s={l.status} /></td>
                <td className="whitespace-nowrap text-right">
                  {canDecide && l.status === "PENDING" && l.employeeId !== selfId && (
                    <span className="inline-flex gap-1.5">
                      <Button small variant="primary" busy={busy === l.id} onClick={() => decide(l, "APPROVED")}>Approve</Button>
                      <Button small onClick={() => { setComment(""); setErr(null); setReject(l); }}>Reject</Button>
                    </span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <Modal
        open={!!reject}
        onClose={() => setReject(null)}
        title={`Reject ${reject?.employeeName.split(" ")[0] ?? ""}’s request`}
        footer={
          <>
            <Button onClick={() => setReject(null)}>Cancel</Button>
            <Button variant="danger" busy={busy === reject?.id} disabled={!comment.trim()} onClick={() => reject && decide(reject, "REJECTED", comment)}>Reject request</Button>
          </>
        }
      >
        <Field label="Reason, shown to the employee">
          <textarea className={`${inputCls} h-24 py-2`} value={comment} onChange={(e) => setComment(e.target.value)} />
        </Field>
        {err && <p className="mt-3 text-[13px] text-bad">{err}</p>}
      </Modal>
    </>
  );
}
