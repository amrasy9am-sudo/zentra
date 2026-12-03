import { date, periodLabel } from "@/lib/format";
import type { Claim } from "@/lib/work";

/** Where a claim is: sent, department head, HR, paid. */
export function ClaimSteps({ c }: { c: Claim }) {
  const rejected = c.status === "REJECTED";
  const steps: { label: string; done: boolean; when?: string | null; bad?: boolean }[] = [
    { label: "Sent", done: true, when: c.createdAt },
    { label: c.managerName ? `Head: ${c.managerName.split(" ")[0]}` : "Department head", done: !!c.managerAt, when: c.managerAt, bad: rejected && !c.hrAt },
    { label: c.hrName ? `HR: ${c.hrName.split(" ")[0]}` : "HR", done: !!c.hrAt, when: c.hrAt, bad: rejected && !!c.hrAt },
    { label: c.paidPeriod ? `In ${periodLabel(c.paidPeriod, true)} payroll` : "Paid with salary", done: !!c.paidPeriod },
  ];
  if (c.status === "CANCELLED") return <span className="text-[12px] text-ink-3">Cancelled</span>;
  return (
    <ol className="flex flex-wrap items-center gap-x-1.5 gap-y-1 text-[12px]">
      {steps.map((s, i) => (
        <li key={i} className="flex items-center gap-1.5" title={s.when ? date(s.when) : undefined}>
          <span className={`h-1.5 w-1.5 rounded-full ${s.bad ? "bg-bad" : s.done ? "bg-good" : "bg-rule-2"}`} aria-hidden />
          <span className={s.bad ? "text-bad" : s.done ? "text-ink-2" : "text-ink-3"}>{s.bad ? "Not approved" : s.label}</span>
          {i < steps.length - 1 && <span className="text-rule-2" aria-hidden>—</span>}
        </li>
      ))}
    </ol>
  );
}
