"use client";

import { useState } from "react";
import { Badge, Button, ErrorNote, KpiStrip, Loading, Money, PageHeader, Panel, Tabs } from "@/components/ui";
import { useApi } from "@/lib/api";
import { date } from "@/lib/format";
import type { EaForm, Letter } from "@/lib/work";
import { LETTER_KIND } from "@/lib/work";

type Summary = { year: number; employees: number; gross: number; pcb: number; draftMonths: string[]; complete: boolean; dueDate: string; forms: EaForm[] };

export default function Documents() {
  const year = Number(new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" }).slice(0, 4));
  const { data, error, reload } = useApi<Summary>(`/documents/ea/${year}/summary`);
  const { data: letters } = useApi<Letter[]>("/documents/letters?all=true");
  const [tab, setTab] = useState("ea");
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Building EA forms from payroll" />;
  return (
    <>
      <PageHeader
        title="EA forms and letters"
        sub="Borang EA is built from locked payslips, so there is nothing to type in February. Staff download their own; letters they generate are listed here."
      />
      <KpiStrip
        items={[
          { label: `Borang EA ${year}`, value: data.complete ? "Final" : "Draft", attention: !data.complete, note: data.complete ? "Every month is locked" : `Waiting for ${data.draftMonths.join(", ")} to be locked` },
          { label: "Staff with income this year", value: data.employees, note: `Due to them by ${date(data.dueDate)}` },
          { label: "Employment income paid", value: <Money v={data.gross} />, note: "For Borang E, section B" },
          { label: "PCB remitted", value: <Money v={data.pcb} />, note: "Should match the CP39 submissions" },
        ]}
      />
      <Tabs value={tab} onChange={setTab} tabs={[{ id: "ea", label: `EA forms (${data.forms.length})` }, { id: "letters", label: `Letters issued (${letters?.length ?? 0})` }]} />
      {tab === "ea" ? (
        <Panel flush>
          <div className="overflow-x-auto">
            <table className="tbl">
              <thead>
                <tr>
                  <th>Employee</th>
                  <th className="r">Months</th>
                  <th className="r">Income</th>
                  <th className="r">PCB</th>
                  <th className="r">EPF</th>
                  <th>Status</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {data.forms.map((f) => (
                  <tr key={f.employeeId}>
                    <td className="font-medium">{f.name}<span className="block text-[12px] font-normal text-ink-3">{f.employeeNo}, {f.position}</span></td>
                    <td className="r num">{f.months.length}</td>
                    <td className="r"><Money v={f.grossIncome} /></td>
                    <td className="r"><Money v={f.pcb} /></td>
                    <td className="r"><Money v={f.epf} /></td>
                    <td>{f.complete ? <Badge tone="good">Final</Badge> : <Badge tone="mark">Draft</Badge>}</td>
                    <td className="text-right"><Button small variant="ghost" href={`/api/documents/ea/${year}/pdf?employeeId=${f.employeeId}`}>PDF</Button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Panel>
      ) : (
        <Panel flush>
          <table className="tbl">
            <thead>
              <tr><th>Employee</th><th>Letter</th><th>For</th><th>Issued</th><th>Code</th><th></th></tr>
            </thead>
            <tbody>
              {(letters ?? []).map((l) => (
                <tr key={l.id}>
                  <td className="font-medium">{l.employeeName}</td>
                  <td>{LETTER_KIND[l.kind]}</td>
                  <td className="text-[13px] text-ink-2">{[l.addressee, l.purpose].filter(Boolean).join(", ") || "—"}</td>
                  <td>{date(l.createdAt)}</td>
                  <td className="num text-[13px]">{l.code}</td>
                  <td className="text-right"><Button small variant="ghost" href={`/api/documents/letters/${l.id}/pdf`}>PDF</Button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
      )}
    </>
  );
}
