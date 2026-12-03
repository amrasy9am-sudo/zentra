"use client";

import { FormEvent, useState } from "react";
import { EaView } from "@/components/EaView";
import { Badge, Button, Empty, ErrorNote, Field, inputCls, Loading, PageHeader, Panel, Toast } from "@/components/ui";
import { api, useApi } from "@/lib/api";
import { date } from "@/lib/format";
import type { EaForm, Letter } from "@/lib/work";
import { LETTER_KIND } from "@/lib/work";

export default function MyDocuments() {
  const year = Number(new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" }).slice(0, 4));
  const [eaYear, setEaYear] = useState(year);
  const { data: ea, error } = useApi<EaForm>(`/documents/ea/${eaYear}`);
  const { data: letters, reload } = useApi<Letter[]>("/documents/letters");
  const [f, setF] = useState({ kind: "EMPLOYMENT_CONFIRMATION", addressee: "", purpose: "" });
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  async function issue(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setErr(null);
    try {
      const l = await api<Letter>("/documents/letters", { body: f });
      setToast("Your letter is ready.");
      reload();
      window.open(`/api/documents/letters/${l.id}/pdf`, "_blank");
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeader title="Documents" sub="Your Borang EA and letters, whenever you need them. No need to ask HR and wait." />
      <div className="grid gap-6 lg:grid-cols-2">
        <Panel
          title={`Borang EA ${eaYear}`}
          actions={
            <select aria-label="Year" className="h-8 rounded-[5px] border border-rule-2 bg-paper px-2 text-[13px]" value={eaYear} onChange={(e) => setEaYear(Number(e.target.value))}>
              {[year, year - 1].map((y) => <option key={y}>{y}</option>)}
            </select>
          }
          flush
        >
          {error ? <div className="p-4"><ErrorNote msg={error} /></div> : !ea ? <Loading /> : ea.months.length === 0 ? (
            <Empty title={`No payroll for ${eaYear}`}>Your EA form appears here once you have been paid in that year.</Empty>
          ) : (
            <>
              <div className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
                <div className="text-[13px] text-ink-2">
                  {ea.complete ? <Badge tone="good">Final</Badge> : <Badge tone="mark">Draft</Badge>}
                  <span className="ml-2">{ea.complete ? `Built from ${ea.months.length} locked payslips.` : `${ea.draftMonths.join(", ")} not locked yet. Final by 28 February ${eaYear + 1}.`}</span>
                </div>
                <Button small variant="primary" href={`/api/documents/ea/${eaYear}/pdf`}>Download PDF</Button>
              </div>
              <EaView f={ea} />
              <p className="px-4 py-3 text-[12.5px] text-ink-3">Use these figures for your e-Filing on MyTax. Keep the form; you do not send it to LHDN.</p>
            </>
          )}
        </Panel>

        <div className="space-y-6">
          <Panel title="Get a letter">
            <form onSubmit={issue} className="space-y-3">
              <Field label="Kind of letter">
                <select className={inputCls} value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value })}>
                  <option value="EMPLOYMENT_CONFIRMATION">Confirmation of employment</option>
                  <option value="SALARY_CONFIRMATION">Confirmation of employment and salary</option>
                </select>
              </Field>
              <Field label="Addressed to" hint="Leave empty for “To whom it may concern”."><input className={inputCls} value={f.addressee} onChange={(e) => setF({ ...f, addressee: e.target.value })} placeholder="e.g. The Manager, Maybank Shah Alam" /></Field>
              <Field label="Purpose"><input className={inputCls} value={f.purpose} onChange={(e) => setF({ ...f, purpose: e.target.value })} placeholder="e.g. Housing loan application" /></Field>
              {err && <p className="text-[13px] text-bad">{err}</p>}
              <Button type="submit" variant="primary" busy={busy}>Create letter</Button>
              <p className="text-[12.5px] text-ink-3">The bank can check it is genuine with the code printed on it, on this site’s verify page.</p>
            </form>
          </Panel>
          <Panel title="Your letters" flush>
            {!letters ? <Loading /> : letters.length === 0 ? <Empty title="No letters yet" /> : (
              <ul className="divide-y divide-rule">
                {letters.map((l) => (
                  <li key={l.id} className="flex items-center justify-between gap-3 px-4 py-3">
                    <div className="min-w-0">
                      <div className="text-[14px]">{LETTER_KIND[l.kind]}</div>
                      <div className="text-[12.5px] text-ink-3">{date(l.createdAt)}{l.addressee && `, to ${l.addressee}`}. Code {l.code}</div>
                    </div>
                    <Button small href={`/api/documents/letters/${l.id}/pdf`}>PDF</Button>
                  </li>
                ))}
              </ul>
            )}
          </Panel>
        </div>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
