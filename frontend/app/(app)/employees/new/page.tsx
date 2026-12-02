"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { Button, Field, inputCls, PageHeader, Panel } from "@/components/ui";
import { api, useApi } from "@/lib/api";
import type { Employee } from "@/lib/types";

type Dept = { id: number; name: string };

export default function NewEmployee() {
  const router = useRouter();
  const { data: depts } = useApi<Dept[]>("/departments");
  const [f, setF] = useState({
    fullName: "",
    email: "",
    icNo: "",
    position: "",
    departmentId: "",
    joinDate: new Date().toISOString().slice(0, 10),
    basicSalary: "",
    citizen: true,
    marital: "SINGLE",
    children: "0",
    bankName: "Maybank",
    bankAccount: "",
    skbbkOptOut: false,
  });
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) =>
    setF({ ...f, [k]: e.target.type === "checkbox" ? (e.target as HTMLInputElement).checked : e.target.value });

  const ic = f.icNo.replace(/-/g, "");
  const icOk = /^\d{12}$/.test(ic);
  const born = icOk ? `${Number(ic.slice(0, 2)) > new Date().getFullYear() % 100 ? "19" : "20"}${ic.slice(0, 2)}-${ic.slice(2, 4)}-${ic.slice(4, 6)}` : null;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setErr(null);
    try {
      const r = await api<Employee>("/employees", {
        body: { ...f, departmentId: Number(f.departmentId), basicSalary: Number(f.basicSalary), children: Number(f.children), email: f.email || null },
      });
      router.push(`/employees/${r.id}`);
    } catch (x) {
      setErr((x as Error).message);
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeader back={{ href: "/employees", label: "People" }} title="Add employee" sub="New staff start on probation. They are included in the next payroll calculation from their join date." />
      <form onSubmit={submit} className="grid max-w-[880px] gap-6">
        <Panel title="Person">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Full name as in IC"><input required className={inputCls} value={f.fullName} onChange={set("fullName")} /></Field>
            <Field label="Work email"><input type="email" className={inputCls} value={f.email} onChange={set("email")} /></Field>
            <Field label="IC number" hint={born ? `Date of birth ${born}` : "12 digits, dashes optional"} error={f.icNo && !icOk ? "Enter 12 digits, for example 980412-10-5521" : undefined}>
              <input required className={`${inputCls} num`} value={f.icNo} onChange={set("icNo")} placeholder="980412-10-5521" />
            </Field>
            <Field label="Citizenship">
              <label className="flex h-9 items-center gap-2 text-[14px]">
                <input type="checkbox" checked={f.citizen} onChange={set("citizen")} /> Malaysian citizen
              </label>
              {f.citizen && (
                <label className="flex items-center gap-2 text-[13px] text-ink-2">
                  <input type="checkbox" checked={f.skbbkOptOut} onChange={set("skbbkOptOut")} /> Opted out of LINDUNG 24 Jam
                </label>
              )}
            </Field>
          </div>
        </Panel>
        <Panel title="Job and pay">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Position"><input required className={inputCls} value={f.position} onChange={set("position")} /></Field>
            <Field label="Department">
              <select required className={inputCls} value={f.departmentId} onChange={set("departmentId")}>
                <option value="">Choose</option>
                {depts?.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
              </select>
            </Field>
            <Field label="Join date"><input type="date" required className={inputCls} value={f.joinDate} onChange={set("joinDate")} /></Field>
            <Field label="Basic salary (RM)" hint="At least the RM1,700 minimum wage; RM2,000 from June 2027.">
              <input required inputMode="decimal" className={`${inputCls} num`} value={f.basicSalary} onChange={set("basicSalary")} />
            </Field>
            <Field label="Tax status for PCB">
              <select className={inputCls} value={f.marital} onChange={set("marital")}>
                <option value="SINGLE">Single</option>
                <option value="MARRIED_SPOUSE_NOT_WORKING">Married, spouse not working</option>
                <option value="MARRIED_SPOUSE_WORKING">Married, spouse working</option>
              </select>
            </Field>
            <Field label="Children claimed"><input type="number" min={0} max={20} className={inputCls} value={f.children} onChange={set("children")} /></Field>
            <Field label="Bank">
              <select className={inputCls} value={f.bankName} onChange={set("bankName")}>
                {["Maybank", "CIMB Bank", "Public Bank", "RHB Bank", "Hong Leong Bank", "Bank Islam", "AmBank", "BSN"].map((b) => <option key={b}>{b}</option>)}
              </select>
            </Field>
            <Field label="Account number"><input className={`${inputCls} num`} value={f.bankAccount} onChange={set("bankAccount")} /></Field>
          </div>
        </Panel>
        {err && <p className="text-[13.5px] text-bad">{err}</p>}
        <div className="flex gap-2">
          <Button type="submit" variant="primary" busy={busy}>Add employee</Button>
          <Button href="/employees">Cancel</Button>
        </div>
      </form>
    </>
  );
}
