"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useState } from "react";
import { Avatar, Badge, Button, ErrorNote, Field, inputCls, Loading, Modal, Money, PageHeader, Panel, Status, Tabs, Toast } from "@/components/ui";
import { api, useApi, useSession } from "@/lib/api";
import { date, periodLabel, rm } from "@/lib/format";
import { MARITAL, type Employee, type PayslipRow } from "@/lib/types";

type Balance = { leaveTypeId: number; code: string; name: string; entitled: number; taken: number; pending: number; remaining: number; paid: boolean };

function Row({ k, v }: { k: string; v: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[150px_1fr] gap-3 border-b border-rule py-2 text-[13.5px] last:border-0">
      <span className="text-ink-3">{k}</span>
      <span className="min-w-0">{v ?? "—"}</span>
    </div>
  );
}

export default function Profile() {
  const { id } = useParams<{ id: string }>();
  const s = useSession();
  const hr = s?.role === "HR_ADMIN";
  const { data: e, error, reload, setData } = useApi<Employee>(`/employees/${id}`);
  const { data: slips } = useApi<PayslipRow[]>(hr ? `/employees/${id}/payslips` : null);
  const { data: bal } = useApi<Balance[]>(`/leave/balances?employeeId=${id}`);
  const [tab, setTab] = useState("details");
  const [edit, setEdit] = useState(false);
  const [salary, setSalary] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!e) return <Loading label="Loading the profile" />;

  async function saveSalary() {
    setBusy(true);
    setErr(null);
    try {
      const r = await api<Employee>(`/employees/${id}/salary`, { method: "PATCH", body: { basicSalary: Number(salary) } });
      setData(r);
      setEdit(false);
      setToast("Basic salary updated. It applies from the next calculation.");
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function toggleSkbbk() {
    setBusy(true);
    try {
      const r = await api<Employee>(`/employees/${id}/skbbk`, { method: "PATCH", body: { optOut: !e!.skbbkOptOut } });
      setData(r);
      setToast(r.skbbkOptOut ? "Recorded: opted out of LINDUNG 24 Jam from the next calculation." : "Recorded: contributing to LINDUNG 24 Jam.");
    } catch (x) {
      setToast((x as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const years = Math.floor((Date.now() - new Date(e.joinDate).getTime()) / (365.25 * 86400000));

  return (
    <>
      <PageHeader
        back={{ href: "/employees", label: "People" }}
        title={
          <span className="flex items-center gap-3">
            <Avatar name={e.fullName} size={40} /> {e.fullName}
          </span>
        }
        sub={`${e.position}, ${e.department}. ${e.employeeNo}. Joined ${date(e.joinDate)}${years > 0 ? `, ${years} year${years > 1 ? "s" : ""} of service` : ""}.`}
        actions={hr && <Button onClick={() => { setSalary(String(e.basicSalary ?? "")); setErr(null); setEdit(true); }}>Change salary</Button>}
      />
      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { id: "details", label: "Details" },
          ...(hr ? [{ id: "pay", label: "Pay history" }] : []),
          { id: "leave", label: "Leave" },
        ]}
      />

      {tab === "details" && (
        <div className="grid gap-6 lg:grid-cols-2">
          <Panel title="Employment">
            <Row k="Status" v={<Status s={e.status} />} />
            <Row k="Position" v={e.position} />
            <Row k="Department" v={e.department} />
            <Row k="Email" v={e.email} />
            <Row k="Citizenship" v={e.citizen ? "Malaysian" : "Non-Malaysian (EPF 2%, no EIS)"} />
            <Row k="Age" v={e.age} />
          </Panel>
          <Panel title="Pay and tax">
            <Row k="Basic salary" v={e.basicSalary !== null ? <Money v={e.basicSalary} /> : <span className="text-ink-3">Only HR can see this</span>} />
            <Row k="Tax status" v={`${MARITAL[e.marital] ?? e.marital}, ${e.children} child${e.children === 1 ? "" : "ren"}`} />
            <Row
              k="LINDUNG 24 Jam"
              v={
                !e.citizen ? (
                  "Contributing (mandatory for non-Malaysians)"
                ) : (
                  <span className="flex flex-wrap items-center gap-2">
                    {e.skbbkOptOut ? "Opted out" : "Contributing"}
                    {hr && (
                      <button onClick={toggleSkbbk} disabled={busy} className="text-[12.5px] text-navy underline-offset-2 hover:underline">
                        {e.skbbkOptOut ? "Record opt-in" : "Record opt-out"}
                      </button>
                    )}
                  </span>
                )
              }
            />
            <Row k="IC" v={e.icMasked} />
            <Row k="Bank" v={e.bankName ? `${e.bankName} ${e.bankAccountMasked ?? ""}` : null} />
            {e.items && e.items.length > 0 && (
              <div className="pt-3">
                <div className="mb-1 text-[12.5px] text-ink-3">Recurring pay items</div>
                {e.items.filter((i) => i.recurring).map((i) => (
                  <div key={i.id} className="flex justify-between py-1 text-[13.5px]">
                    <span>
                      {i.label}{" "}
                      <span className="text-[12px] text-ink-3">
                        {[i.epf && "EPF", i.socso && "SOCSO", i.pcb && "PCB"].filter(Boolean).join(", ") || "not contributory"}
                      </span>
                    </span>
                    <span className={`num ${Number(i.amount) < 0 ? "text-bad" : ""}`}>{rm(i.amount)}</span>
                  </div>
                ))}
              </div>
            )}
          </Panel>
        </div>
      )}

      {tab === "pay" && (
        <Panel flush>
          <table className="tbl text-[13px]">
            <thead>
              <tr>
                <th>Month</th>
                <th className="r">Gross</th>
                <th className="r">EPF</th>
                <th className="r">SOCSO + EIS</th>
                <th className="r">PCB</th>
                <th className="r">Net</th>
                <th>Rule set</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {(slips ?? []).map((p) => (
                <tr key={p.id}>
                  <td><Link className="font-medium hover:text-navy" href={`/payslips/${p.id}`}>{periodLabel(p.period)}</Link></td>
                  <td className="r num">{rm(p.gross)}</td>
                  <td className="r num">{rm(p.epfEe)}</td>
                  <td className="r num">{rm(Number(p.socsoEe) + Number(p.eisEe))}</td>
                  <td className="r num">{rm(p.pcb)}</td>
                  <td className="r num font-semibold">{rm(p.net)}</td>
                  <td className="num text-ink-3">{p.ruleVersion}</td>
                  <td>{p.verificationCode ? <Badge tone="good">Published</Badge> : <Badge>Draft</Badge>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
      )}

      {tab === "leave" && (
        <Panel title={`Leave balances, ${new Date().getFullYear()}`} flush>
          <table className="tbl">
            <thead>
              <tr>
                <th>Type</th>
                <th className="r">Entitled</th>
                <th className="r">Taken</th>
                <th className="r">Pending</th>
                <th className="r">Left</th>
              </tr>
            </thead>
            <tbody>
              {(bal ?? []).filter((b) => b.taken > 0 || b.pending > 0 || ["AL", "MC"].includes(b.code)).map((b) => (
                <tr key={b.leaveTypeId}>
                  <td>{b.name}</td>
                  <td className="r num">{b.entitled}</td>
                  <td className="r num">{Number(b.taken)}</td>
                  <td className="r num">{Number(b.pending)}</td>
                  <td className="r num font-semibold">{Number(b.remaining)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
      )}

      <Modal
        open={edit}
        onClose={() => setEdit(false)}
        title={`Change basic salary for ${e.fullName.split(" ")[0]}`}
        footer={
          <>
            <Button onClick={() => setEdit(false)}>Cancel</Button>
            <Button variant="primary" onClick={saveSalary} busy={busy}>Save</Button>
          </>
        }
      >
        <Field label="New basic salary (RM)" hint={`Currently RM ${rm(e.basicSalary)}. The change is written to the audit log.`}>
          <input className={inputCls} inputMode="decimal" value={salary} onChange={(x) => setSalary(x.target.value.replace(/[^0-9.]/g, ""))} />
        </Field>
        {err && <p className="mt-3 text-[13px] text-bad">{err}</p>}
      </Modal>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
