"use client";

import { useState } from "react";
import { ClaimSteps } from "@/components/ClaimSteps";
import { RejectModal } from "@/components/DecisionModal";
import { Button, Empty, ErrorNote, KpiStrip, Loading, Money, Modal, PageHeader, Panel, Tabs, Toast } from "@/components/ui";
import { api, refreshInbox, useApi, useSession } from "@/lib/api";
import { date, shortName } from "@/lib/format";
import type { Claim } from "@/lib/work";

export default function ClaimApprovals() {
  const s = useSession();
  const { data, error, reload } = useApi<Claim[]>("/claims");
  const [tab, setTab] = useState("mine");
  const [busy, setBusy] = useState<number | null>(null);
  const [reject, setReject] = useState<Claim | null>(null);
  const [view, setView] = useState<Claim | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const hr = s?.role === "HR_ADMIN";

  async function decide(c: Claim, decision: "APPROVED" | "REJECTED", comment?: string) {
    setBusy(c.id);
    setErr(null);
    try {
      const r = await api<Claim>(`/claims/${c.id}/decision`, { body: { decision, comment: comment ?? null } });
      setReject(null);
      setView(null);
      setToast(decision === "REJECTED" ? `Rejected; ${shortName(c.employeeName)} sees your reason.` : r.status === "APPROVED" ? "Approved. It will be paid with the next payroll." : "Approved. It now goes to HR.");
      reload();
      refreshInbox();
    } catch (x) {
      if (decision === "REJECTED") setErr((x as Error).message);
      else setToast((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading claims" />;
  const waitingForMe = data.filter((c) => c.employeeId !== s?.employeeId && (hr ? c.status === "PENDING_HR" || c.status === "PENDING_MANAGER" : c.status === "PENDING_MANAGER"));
  const toPay = data.filter((c) => c.status === "APPROVED" && !c.paidPeriod);
  const rows = tab === "mine" ? waitingForMe : tab === "pay" ? toPay : data;
  const sum = (l: Claim[]) => l.reduce((a, c) => a + Number(c.amount), 0);

  return (
    <>
      <PageHeader
        title={hr ? "Claims" : "Claim approvals"}
        sub={hr
          ? "Claims arrive with the receipt attached and the limit already checked. Approve to have them paid with the next payroll; HR can also approve for a department head who is away."
          : "Claims from your department. Once you approve, HR checks the receipt and it is paid with the next payroll."}
      />
      <KpiStrip
        items={[
          { label: "Waiting for you", value: waitingForMe.length, attention: waitingForMe.length > 0, note: <Money v={sum(waitingForMe)} /> },
          { label: "Approved, not yet paid", value: toPay.length, note: <>Goes into the next payroll run: <Money v={sum(toPay)} /></> },
          { label: "With department heads", value: data.filter((c) => c.status === "PENDING_MANAGER").length, note: hr ? "You are reminded in your inbox after five days" : undefined },
        ]}
      />
      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { id: "mine", label: <>Waiting for you {waitingForMe.length > 0 && <span className="mark num ml-1">{waitingForMe.length}</span>}</> },
          { id: "pay", label: `To be paid (${toPay.length})` },
          { id: "all", label: `All (${data.length})` },
        ]}
      />
      <Panel flush>
        {rows.length === 0 ? (
          <Empty title="Nothing here">Claims appear here as soon as staff send them.</Empty>
        ) : (
          <div className="overflow-x-auto">
            <table className="tbl">
              <thead>
                <tr>
                  <th>Employee</th>
                  <th>Claim</th>
                  <th className="r">Amount</th>
                  <th>Progress</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((c) => (
                  <tr key={c.id}>
                    <td className="font-medium">{c.employeeName}</td>
                    <td className="max-w-[300px]">
                      {c.categoryLabel} <span className="text-ink-3">{date(c.expenseDate)}</span>
                      <span className="block text-[13px] text-ink-2">{c.description}{c.km && ` (${Number(c.km)} km)`}</span>
                      {c.comment && <span className="block text-[12px] text-ink-3">Note: {c.comment}</span>}
                    </td>
                    <td className="r"><Money v={c.amount} /></td>
                    <td><ClaimSteps c={c} /></td>
                    <td className="whitespace-nowrap text-right">
                      <span className="inline-flex gap-1.5">
                        {c.hasReceipt && <Button small variant="ghost" onClick={() => setView(c)}>Receipt</Button>}
                        {waitingForMe.includes(c) && (
                          <>
                            <Button small variant="primary" busy={busy === c.id} onClick={() => decide(c, "APPROVED")}>Approve</Button>
                            <Button small onClick={() => { setErr(null); setReject(c); }}>Reject</Button>
                          </>
                        )}
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>
      <Modal
        open={!!view}
        onClose={() => setView(null)}
        title={view ? `${view.categoryLabel}, RM${Number(view.amount).toFixed(2)}` : ""}
        footer={
          view && (
            <>
              <Button href={`/api/claims/${view.id}/receipt`}>Open in new tab</Button>
              {waitingForMe.includes(view) && <Button variant="primary" busy={busy === view.id} onClick={() => decide(view, "APPROVED")}>Approve</Button>}
            </>
          )
        }
      >
        {view && <iframe title="Receipt" src={`/api/claims/${view.id}/receipt`} className="h-[420px] w-full rounded border border-rule bg-canvas" />}
      </Modal>
      <RejectModal
        title={`Reject ${reject ? shortName(reject.employeeName) : ""}'s claim`}
        open={!!reject}
        onClose={() => setReject(null)}
        busy={busy === reject?.id}
        error={err}
        onReject={(r) => reject && decide(reject, "REJECTED", r)}
      />
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
