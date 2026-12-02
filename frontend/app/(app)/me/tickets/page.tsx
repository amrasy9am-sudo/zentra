"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { Button, Empty, ErrorNote, Field, inputCls, Loading, PageHeader, Panel, Status, Toast } from "@/components/ui";
import { api, useApi } from "@/lib/api";
import { ago } from "@/lib/format";
import type { Ticket } from "@/lib/tickets";

type Category = { id: number; name: string; slaHours: number };

export default function AskHr() {
  const router = useRouter();
  const { data, error, reload } = useApi<Ticket[]>("/tickets?queue=requested");
  const { data: cats } = useApi<Category[]>("/tickets/categories");
  const [f, setF] = useState({ categoryId: "", subject: "", body: "", priority: "NORMAL" });
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const cat = cats?.find((c) => String(c.id) === f.categoryId);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setErr(null);
    try {
      const t = await api<Ticket>("/tickets", { body: { ...f, categoryId: Number(f.categoryId) } });
      router.push(`/helpdesk/${t.id}`);
    } catch (x) {
      setErr((x as Error).message);
      setBusy(false);
    }
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  return (
    <>
      <PageHeader title="Ask HR" sub="Questions about pay, leave, claims or letters. You can follow the conversation here and reply any time." />
      <div className="grid gap-6 lg:grid-cols-[400px_1fr]">
        <Panel title="New question">
          <form onSubmit={submit} className="space-y-3">
            <Field label="About" hint={cat ? `HR aims to reply within ${cat.slaHours} working hours.` : undefined}>
              <select required className={inputCls} value={f.categoryId} onChange={(e) => setF({ ...f, categoryId: e.target.value })}>
                <option value="">Choose a topic</option>
                {cats?.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </Field>
            <Field label="Subject"><input required maxLength={160} className={inputCls} value={f.subject} onChange={(e) => setF({ ...f, subject: e.target.value })} /></Field>
            <Field label="Details"><textarea required className={`${inputCls} h-32 py-2`} value={f.body} onChange={(e) => setF({ ...f, body: e.target.value })} /></Field>
            <label className="flex items-center gap-2 text-[13px] text-ink-2">
              <input type="checkbox" checked={f.priority === "HIGH"} onChange={(e) => setF({ ...f, priority: e.target.checked ? "HIGH" : "NORMAL" })} /> Urgent, it affects this month’s pay
            </label>
            {err && <p className="text-[13px] text-bad">{err}</p>}
            <Button type="submit" variant="primary" busy={busy}>Send to HR</Button>
          </form>
        </Panel>
        <Panel title="My questions" flush>
          {!data ? (
            <Loading />
          ) : data.length === 0 ? (
            <Empty title="No questions yet" />
          ) : (
            <table className="grid">
              <thead>
                <tr>
                  <th>Subject</th>
                  <th>Status</th>
                  <th className="r">Updated</th>
                </tr>
              </thead>
              <tbody>
                {data.map((t) => (
                  <tr key={t.id} className="link" onClick={() => router.push(`/helpdesk/${t.id}`)}>
                    <td>
                      <span className="block font-medium">{t.subject}</span>
                      <span className="num block text-[12px] text-ink-3">{t.number} · {t.category}</span>
                    </td>
                    <td><Status s={t.status} /></td>
                    <td className="r text-[13px] text-ink-3">{ago(t.updatedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Panel>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
