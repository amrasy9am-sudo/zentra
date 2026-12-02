"use client";

import { useRouter } from "next/navigation";
import { Empty, ErrorNote, Loading, Money, PageHeader, Panel } from "@/components/ui";
import { useApi } from "@/lib/api";
import { periodLabel, rm } from "@/lib/format";
import type { PayslipRow } from "@/lib/types";

export default function MyPayslips() {
  const router = useRouter();
  const { data, error, reload } = useApi<PayslipRow[]>("/me/payslips");
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading payslips" />;
  const ytd = data.filter((p) => p.period.startsWith(String(new Date().getFullYear())));
  const sum = (k: keyof PayslipRow) => ytd.reduce((a, p) => a + Number(p[k]), 0);
  return (
    <>
      <PageHeader title="My payslips" sub="Published payslips. Each one has a code anyone can check on the public verification page, for example a bank processing your loan." />
      {ytd.length > 0 && (
        <div className="mb-6 grid grid-cols-2 gap-px overflow-hidden rounded-[6px] border border-rule bg-rule md:grid-cols-4">
          {[
            ["Gross this year", sum("gross")],
            ["EPF saved this year", sum("epfEe") + sum("epfEr")],
            ["Tax (PCB) this year", sum("pcb")],
            ["Take-home this year", sum("net")],
          ].map(([k, v]) => (
            <div key={k as string} className="bg-paper px-4 py-3">
              <div className="text-[12.5px] text-ink-3">{k}</div>
              <Money v={v as number} className="text-[20px] font-semibold" />
            </div>
          ))}
        </div>
      )}
      <Panel flush>
        {data.length === 0 ? (
          <Empty title="No payslips yet" />
        ) : (
          <table className="grid">
            <thead>
              <tr>
                <th>Month</th>
                <th className="r">Gross</th>
                <th className="r">Deductions</th>
                <th className="r">Take-home</th>
                <th>Verification code</th>
              </tr>
            </thead>
            <tbody>
              {data.map((p) => (
                <tr key={p.id} className="link" onClick={() => router.push(`/payslips/${p.id}`)}>
                  <td className="font-medium">{periodLabel(p.period)}</td>
                  <td className="r num">{rm(p.gross)}</td>
                  <td className="r num">{rm(p.totalDeductions)}</td>
                  <td className="r num font-semibold">{rm(p.net)}</td>
                  <td className="num text-[13px] text-ink-3">{p.verificationCode}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Panel>
    </>
  );
}
