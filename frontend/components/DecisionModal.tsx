"use client";

import { useState } from "react";
import { Button, Field, inputCls, Modal } from "./ui";

/** Asks for the reason before rejecting something; the reason is shown to the employee. */
export function RejectModal({ title, open, onClose, onReject, busy, error }: {
  title: string;
  open: boolean;
  onClose: () => void;
  onReject: (reason: string) => void;
  busy?: boolean;
  error?: string | null;
}) {
  const [reason, setReason] = useState("");
  return (
    <Modal
      open={open}
      onClose={() => { setReason(""); onClose(); }}
      title={title}
      footer={
        <>
          <Button onClick={() => { setReason(""); onClose(); }}>Cancel</Button>
          <Button variant="danger" busy={busy} disabled={!reason.trim()} onClick={() => onReject(reason)}>Reject</Button>
        </>
      }
    >
      <Field label="Reason, shown to the employee">
        <textarea className={`${inputCls} h-24 py-2`} value={reason} onChange={(e) => setReason(e.target.value)} />
      </Field>
      {error && <p className="mt-3 text-[13px] text-bad">{error}</p>}
    </Modal>
  );
}
