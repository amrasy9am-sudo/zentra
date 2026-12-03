import { Money } from "./ui";
import type { EaForm } from "@/lib/work";

/** Borang EA figures as a readable table, with the same section letters as the form. */
export function EaView({ f }: { f: EaForm }) {
  const rows: [string, string, number][] = [
    ["B1(a)", "Salary and wages, including overtime", f.salary],
    ["B1(b)", "Commission and bonus", f.bonusCommission],
    ["B1(c)", "Taxable allowances", f.allowances],
  ];
  return (
    <table className="tbl">
      <tbody>
        {rows.map(([k, l, v]) => (
          <tr key={k}><td className="w-16 text-[12px] text-ink-3">{k}</td><td>{l}</td><td className="r"><Money v={v} /></td></tr>
        ))}
        <tr><td></td><td className="font-semibold">Total employment income</td><td className="r font-semibold"><Money v={f.grossIncome} /></td></tr>
        <tr><td className="text-[12px] text-ink-3">D1</td><td>PCB deducted and paid to LHDN</td><td className="r"><Money v={f.pcb} /></td></tr>
        {Number(f.zakat) > 0 && <tr><td className="text-[12px] text-ink-3">D3</td><td>Zakat through salary</td><td className="r"><Money v={f.zakat} /></td></tr>}
        <tr><td className="text-[12px] text-ink-3">E1</td><td>EPF, your share</td><td className="r"><Money v={f.epf} /></td></tr>
        <tr><td className="text-[12px] text-ink-3">E2</td><td>SOCSO and EIS, your share</td><td className="r"><Money v={f.perkeso} /></td></tr>
        {Number(f.reimbursed) > 0 && <tr><td className="text-[12px] text-ink-3">F</td><td className="text-ink-2">Claims reimbursed (not income, not taxed)</td><td className="r text-ink-2"><Money v={f.reimbursed} /></td></tr>}
      </tbody>
    </table>
  );
}
