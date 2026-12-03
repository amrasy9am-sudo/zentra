"use client";

import { Suspense } from "react";
import { useSearchParams } from "next/navigation";
import { Button, ErrorNote, Loading, PageHeader, Panel } from "@/components/ui";
import { useApi } from "@/lib/api";
import { date, periodLabel, rm } from "@/lib/format";
import type { PayslipRow, Run } from "@/lib/types";

type Stat = {
  run: Run;
  employer: { name: string; epfNo: string; socsoCode: string; lhdnNo: string; ssmNo: string };
  epf: { employee: number; employer: number; due: string };
  perkeso: { socsoEmployee: number; socsoEmployer: number; eisEmployee: number; eisEmployer: number; skbbk: number };
  pcb: { total: number; zakat: number };
  hrd: { levy: number };
  lines: PayslipRow[];
};

function Box({ title, body, total, due, refNo }: { title: string; body: [string, number][]; total: number; due: string; refNo: string }) {
  return (
    <div className="rounded-[6px] border border-rule bg-paper">
      <div className="border-b border-rule px-4 py-3">
        <div className="font-semibold">{title}</div>
        <div className="num text-[12px] text-ink-3">{refNo}</div>
      </div>
      <div className="px-4 py-2 text-[13.5px]">
        {body.map(([k, v]) => (
          <div key={k} className="flex justify-between border-b border-rule py-1.5 last:border-0">
            <span className="text-ink-2">{k}</span>
            <span className="num">{rm(v)}</span>
          </div>
        ))}
      </div>
      <div className="flex items-baseline justify-between border-t border-ink px-4 py-3">
        <span className="text-[12.5px] text-ink-3">Pay by {due}</span>
        <span className="num text-[20px] font-semibold">RM {rm(total)}</span>
      </div>
    </div>
  );
}

function Statutory() {
  const period = useSearchParams().get("period") ?? "";
  const { data, error, reload } = useApi<Stat>(period ? `/reports/statutory?period=${period}` : null);
  if (!period) return <ErrorNote msg="Choose a month from the payroll register." />;
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Preparing the statutory summary" />;
  const due = date(data.epf.due);
  const p = data.perkeso;

  function csv() {
    const head = ["Employee no", "Name", "Gross", "EPF employee", "EPF employer", "SOCSO employee", "SOCSO employer", "EIS employee", "EIS employer", "SKBBK", "PCB", "Net"];
    const lines = data!.lines.map((l) => [l.employeeNo, `"${l.name}"`, l.gross, l.epfEe, l.epfEr, l.socsoEe, l.socsoEr, l.eisEe, l.eisEr, l.skbbkEe, l.pcb, l.net].join(","));
    const blob = new Blob([[head.join(","), ...lines].join("\n")], { type: "text/csv" });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = `zentra-statutory-${period}.csv`;
    a.click();
  }

  return (
    <>
      <PageHeader
        back={{ href: "/reports", label: "Reports" }}
        title={`Statutory summary, ${periodLabel(period)}`}
        sub={`${data.employer.name}, SSM ${data.employer.ssmNo}. Figures from the ${data.run.status.toLowerCase()} payroll run for ${data.run.employeeCount} employees.`}
        actions={<Button onClick={csv}>Download CSV</Button>}
      />
      <div className="mb-6 grid gap-4 md:grid-cols-2 xl:grid-cols-4">
        <Box title="EPF" refNo={`Employer no. ${data.employer.epfNo}`} due={due} total={Number(data.epf.employee) + Number(data.epf.employer)} body={[["Employee share", data.epf.employee], ["Employer share", data.epf.employer]]} />
        <Box
          title="SOCSO and EIS"
          refNo={`Employer code ${data.employer.socsoCode}`}
          due={due}
          total={Number(p.socsoEmployee) + Number(p.socsoEmployer) + Number(p.eisEmployee) + Number(p.eisEmployer) + Number(p.skbbk)}
          body={[["SOCSO employee", p.socsoEmployee], ["SOCSO employer", p.socsoEmployer], ["EIS employee", p.eisEmployee], ["EIS employer", p.eisEmployer], ["SKBBK (LINDUNG 24 Jam)", p.skbbk]]}
        />
        <Box title="LHDN (PCB / CP39)" refNo={`Employer no. ${data.employer.lhdnNo}`} due={due} total={Number(data.pcb.total)} body={[["Monthly tax deductions", data.pcb.total], ["Zakat (paid to the state)", data.pcb.zakat]]} />
        <Box title="HRD Corp" refNo="Levy at 1% of wages" due={due} total={Number(data.hrd.levy)} body={[["Levy", data.hrd.levy]]} />
      </div>
      <Panel title="By employee" flush>
        <div className="overflow-x-auto">
          <table className="tbl text-[13px]">
            <thead>
              <tr>
                <th>No.</th>
                <th>Name</th>
                <th className="r">Wages</th>
                <th className="r">EPF ee</th>
                <th className="r">EPF er</th>
                <th className="r">SOCSO ee</th>
                <th className="r">SOCSO er</th>
                <th className="r">EIS ee</th>
                <th className="r">EIS er</th>
                <th className="r">SKBBK</th>
                <th className="r">PCB</th>
              </tr>
            </thead>
            <tbody>
              {data.lines.map((l) => (
                <tr key={l.id}>
                  <td className="num text-ink-3">{l.employeeNo}</td>
                  <td>{l.name}</td>
                  <td className="r num">{rm(l.gross)}</td>
                  <td className="r num">{rm(l.epfEe)}</td>
                  <td className="r num">{rm(l.epfEr)}</td>
                  <td className="r num">{rm(l.socsoEe)}</td>
                  <td className="r num">{rm(l.socsoEr)}</td>
                  <td className="r num">{rm(l.eisEe)}</td>
                  <td className="r num">{rm(l.eisEr)}</td>
                  <td className="r num">{rm(l.skbbkEe)}</td>
                  <td className="r num">{rm(l.pcb)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Panel>
      <p className="mt-3 text-[12px] text-ink-3">Contributions for a wage month are due by the 15th of the following month. The CSV has one line per employee for preparing the portal uploads.</p>
    </>
  );
}

export default function Page() {
  return (
    <Suspense fallback={<Loading />}>
      <Statutory />
    </Suspense>
  );
}
