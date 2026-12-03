"use client";

import { FormEvent, useRef, useState } from "react";
import { ClaimSteps } from "@/components/ClaimSteps";
import { Button, Empty, ErrorNote, Field, inputCls, Loading, Money, PageHeader, Panel, Toast } from "@/components/ui";
import { api, refreshInbox, useApi } from "@/lib/api";
import { date, rm } from "@/lib/format";
import { readReceipt } from "@/lib/receipt";
import type { Claim, ClaimPolicy } from "@/lib/work";

const today = () => new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });
const PER: Record<string, string> = { MONTH: "a month", YEAR: "a year", CLAIM: "per claim" };

export default function MyClaims() {
  const { data, error, reload } = useApi<Claim[]>("/claims?mine=true");
  const { data: policy, reload: reloadPolicy } = useApi<ClaimPolicy>("/claims/policy");
  const [f, setF] = useState({ category: "", expenseDate: today(), description: "", amount: "", km: "" });
  const [receipt, setReceipt] = useState<{ name: string; type: string; base64: string } | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const fileRef = useRef<HTMLInputElement>(null);

  const rule = policy?.rules.find((r) => r.code === f.category);
  const mileage = f.category === "MILEAGE";
  const amount = mileage ? Number(f.km || 0) * (policy?.mileageRate ?? 0.6) : Number(f.amount || 0);
  const over = rule && amount > Number(rule.left);

  async function pick(file: File | undefined) {
    if (!file) return setReceipt(null);
    try {
      setReceipt(await readReceipt(file));
      setErr(null);
    } catch (x) {
      setReceipt(null);
      setErr((x as Error).message);
    }
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy("send");
    setErr(null);
    try {
      await api("/claims", {
        body: {
          category: f.category,
          expenseDate: f.expenseDate,
          description: f.description,
          amount: mileage ? null : Number(f.amount),
          km: mileage ? Number(f.km) : null,
          receiptName: receipt?.name,
          receiptType: receipt?.type,
          receiptBase64: receipt?.base64,
        },
      });
      setF({ ...f, description: "", amount: "", km: "" });
      setReceipt(null);
      if (fileRef.current) fileRef.current.value = "";
      setToast("Claim sent. You can follow it below.");
      reload();
      reloadPolicy();
      refreshInbox();
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function cancel(c: Claim) {
    setBusy(`c${c.id}`);
    try {
      await api(`/claims/${c.id}/cancel`, { method: "POST" });
      setToast("Claim cancelled.");
      reload();
      reloadPolicy();
    } catch (x) {
      setToast((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data || !policy) return <Loading />;
  const waiting = data.filter((c) => c.status.startsWith("PENDING")).reduce((s, c) => s + Number(c.amount), 0);
  const thisMonth = today().slice(0, 7);
  const toBePaid = data.filter((c) => c.status === "APPROVED" && (!c.paidPeriod || c.paidPeriod >= thisMonth)).reduce((s, c) => s + Number(c.amount), 0);

  return (
    <>
      <PageHeader title="My claims" sub="Snap the receipt and send it. Your department head approves, HR checks, and the money comes with your next salary." />
      <div className="grid gap-6 lg:grid-cols-[400px_1fr]">
        <div className="space-y-6">
          <Panel title="New claim">
            <form onSubmit={submit} className="space-y-3">
              <Field label="What for">
                <select required className={inputCls} value={f.category} onChange={(e) => setF({ ...f, category: e.target.value })}>
                  <option value="">Choose</option>
                  {policy.rules.map((r) => <option key={r.code} value={r.code}>{r.label}</option>)}
                </select>
              </Field>
              {rule && (
                <p className="text-[12.5px] text-ink-3">
                  {rule.note} Limit RM{rm(rule.limit, 0)} {PER[rule.per]}
                  {rule.per !== "CLAIM" && <>; <span className={Number(rule.left) <= 0 ? "text-bad" : "text-ink-2"}>RM{rm(rule.left)} left</span></>}.
                </p>
              )}
              <div className="grid grid-cols-2 gap-3">
                <Field label="Date of expense"><input type="date" required max={today()} className={inputCls} value={f.expenseDate} onChange={(e) => setF({ ...f, expenseDate: e.target.value })} /></Field>
                {mileage ? (
                  <Field label="Distance (km)"><input type="number" required min="1" step="0.1" className={inputCls} value={f.km} onChange={(e) => setF({ ...f, km: e.target.value })} /></Field>
                ) : (
                  <Field label="Amount (RM)"><input type="number" required min="0.01" step="0.01" className={inputCls} value={f.amount} onChange={(e) => setF({ ...f, amount: e.target.value })} /></Field>
                )}
              </div>
              <Field label={mileage ? "Where did you go?" : "Description"}>
                <input required className={inputCls} value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} placeholder={mileage ? "e.g. Office to Westports and back" : "e.g. Parking at KLIA cargo"} />
              </Field>
              {!mileage && (
                <Field label={rule?.receipt === false ? "Receipt (optional)" : "Receipt photo or PDF"} hint="Photos are made smaller before sending.">
                  <input ref={fileRef} type="file" accept="image/*,application/pdf" capture="environment" className="block w-full text-[13px] file:mr-3 file:rounded-[5px] file:border file:border-rule-2 file:bg-paper file:px-3 file:py-1.5 file:text-[13px]" onChange={(e) => pick(e.target.files?.[0])} />
                </Field>
              )}
              {amount > 0 && (
                <p className={`text-[13px] ${over ? "text-bad" : "text-ink-2"}`}>
                  {mileage && <>{f.km} km × RM{policy.mileageRate} = </>}RM{rm(amount)}
                  {over && " is more than you have left under this limit."}
                </p>
              )}
              {err && <p className="text-[13px] text-bad">{err}</p>}
              <Button type="submit" variant="primary" busy={busy === "send"}>Send claim</Button>
            </form>
          </Panel>
          <Panel title="Your money">
            <div className="grid grid-cols-2 gap-4">
              <div>
                <div className="text-[12.5px] text-ink-3">Waiting for approval</div>
                <Money v={waiting} className="mt-1 block text-[20px] font-semibold" />
              </div>
              <div>
                <div className="text-[12.5px] text-ink-3">Approved, coming with your salary</div>
                <Money v={toBePaid} className="mt-1 block text-[20px] font-semibold text-navy" />
              </div>
            </div>
          </Panel>
        </div>
        <Panel title="Your claims" flush>
          {data.length === 0 ? (
            <Empty title="No claims yet">Claims you send appear here, and you can follow each one until it is paid.</Empty>
          ) : (
            <ul className="divide-y divide-rule">
              {data.map((c) => (
                <li key={c.id} className="flex flex-wrap items-start justify-between gap-3 px-4 py-3">
                  <div className="min-w-0">
                    <div className="text-[14px] font-medium">{c.categoryLabel}<span className="ml-2 font-normal text-ink-3">{date(c.expenseDate)}</span></div>
                    <div className="text-[13px] text-ink-2">{c.description}{c.km && <span className="text-ink-3"> ({Number(c.km)} km)</span>}</div>
                    <div className="mt-1.5"><ClaimSteps c={c} /></div>
                    {c.comment && <div className="mt-1 text-[12.5px] text-bad">{c.comment}</div>}
                  </div>
                  <div className="text-right">
                    <Money v={c.amount} className="text-[15px] font-semibold" />
                    <div className="mt-1 flex justify-end gap-1">
                      {c.hasReceipt && <Button small variant="ghost" href={`/api/claims/${c.id}/receipt`}>Receipt</Button>}
                      {c.status.startsWith("PENDING") && <Button small variant="ghost" busy={busy === `c${c.id}`} onClick={() => cancel(c)}>Cancel</Button>}
                    </div>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
