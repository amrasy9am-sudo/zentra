"use client";

import { ErrorNote, Loading, PageHeader, Panel, Badge } from "@/components/ui";
import { useApi } from "@/lib/api";
import { periodLabel, rm } from "@/lib/format";

type Band = { from: number; to: number | null; rate: number; bCategory1And3: number; bCategory2: number };
type Rule = {
  version: string;
  effectiveFrom: string;
  effectiveTo: string | null;
  epfEmployeeRate: number;
  epfEmployerRateLow: number;
  epfEmployerRateHigh: number;
  epfEmployerThreshold: number;
  epfForeignRate: number;
  socsoEmployeeRate: number;
  socsoEmployerRate: number;
  eisRate: number;
  skbbkRate: number;
  socsoCeiling: number;
  hrdLevyRate: number;
  minimumWage: number;
  individualRelief: number;
  spouseRelief: number;
  childRelief: number;
  epfReliefCap: number;
  taxBands: Band[];
};
type Settings = {
  company: { name: string; ssmNo: string; epfNo: string; socsoCode: string; lhdnNo: string; hrdRegistered: boolean; payDay: number; state: string };
  leaveTypes: { id: number; code: string; name: string; daysPerYear: number; paid: boolean; needsDocument: boolean }[];
  ticketCategories: { id: number; name: string; slaHours: number }[];
  activeRules: Rule;
  rules: Rule[];
};

const pct = (v: number) => `${Math.round(Number(v) * 10000) / 100}%`;

export default function SettingsPage() {
  const { data, error, reload } = useApi<Settings>("/settings");
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading />;
  const c = data.company;
  const rows: [string, (r: Rule) => string][] = [
    ["EPF employee", (r) => pct(r.epfEmployeeRate)],
    ["EPF employer, up to RM5,000 / above", (r) => `${pct(r.epfEmployerRateLow)} / ${pct(r.epfEmployerRateHigh)}`],
    ["EPF non-Malaysian, each side", (r) => pct(r.epfForeignRate)],
    ["SOCSO employee / employer", (r) => `${pct(r.socsoEmployeeRate)} / ${pct(r.socsoEmployerRate)}`],
    ["EIS, each side", (r) => pct(r.eisRate)],
    ["SKBBK (LINDUNG 24 Jam), employee", (r) => (Number(r.skbbkRate) ? pct(r.skbbkRate) : "not in force")],
    ["SOCSO wage ceiling", (r) => `RM ${rm(r.socsoCeiling, 0)}`],
    ["HRD Corp levy", (r) => pct(r.hrdLevyRate)],
    ["Minimum wage", (r) => `RM ${rm(r.minimumWage, 0)}`],
    ["Reliefs: self / spouse / child", (r) => `${rm(r.individualRelief, 0)} / ${rm(r.spouseRelief, 0)} / ${rm(r.childRelief, 0)}`],
  ];
  return (
    <>
      <PageHeader
        title="Statutory rules"
        sub="Rates are versioned. Each payslip stores the version it was calculated with, so a locked month can always be explained, even after the law changes. SOCSO and SKBBK amounts come from PERKESO's published contribution table; LINDUNG 24 Jam is voluntary for Malaysians since 10 July 2026 and mandatory for non-Malaysians."
      />
      <Panel title="Rule sets" flush className="mb-6">
        <div className="overflow-x-auto">
          <table className="tbl text-[13px]">
            <thead>
              <tr>
                <th></th>
                {data.rules.map((r) => (
                  <th key={r.version} className="r">
                    <span className="num block text-[13px] font-semibold text-ink">{r.version}</span>
                    <span className="block font-normal">{periodLabel(r.effectiveFrom, true)} – {r.effectiveTo ? periodLabel(r.effectiveTo, true) : "onwards"}</span>
                    {r.version === data.activeRules.version && <Badge tone="navy">In force</Badge>}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map(([label, f]) => (
                <tr key={label}>
                  <td className="text-ink-2">{label}</td>
                  {data.rules.map((r, i) => {
                    const v = f(r);
                    const changed = i > 0 && f(data.rules[i - 1]) !== v;
                    return (
                      <td key={r.version} className="r num">
                        {changed ? <span className="mark">{v}</span> : v}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Panel>
      <div className="grid gap-6 lg:grid-cols-2">
        <Panel title="PCB tax bands (LHDN computerised method)" flush>
          <table className="tbl text-[13px]">
            <thead>
              <tr>
                <th>Chargeable income, yearly</th>
                <th className="r">Rate</th>
                <th className="r">B, category 1 and 3</th>
                <th className="r">B, category 2</th>
              </tr>
            </thead>
            <tbody>
              {data.activeRules.taxBands.map((b) => (
                <tr key={b.from}>
                  <td className="num">{b.to && Number(b.to) < 999_999_999 ? `${rm(b.from, 0)} – ${rm(b.to, 0)}` : `Above ${rm(b.from, 0)}`}</td>
                  <td className="r num">{pct(b.rate)}</td>
                  <td className="r num">{rm(b.bCategory1And3, 0)}</td>
                  <td className="r num">{rm(b.bCategory2, 0)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
        <div className="space-y-6">
          <Panel title="Employer">
            <dl className="grid grid-cols-[140px_1fr] gap-y-1.5 text-[13.5px]">
              <dt className="text-ink-3">Company</dt><dd>{c.name}</dd>
              <dt className="text-ink-3">SSM</dt><dd className="num">{c.ssmNo}</dd>
              <dt className="text-ink-3">EPF employer no.</dt><dd className="num">{c.epfNo}</dd>
              <dt className="text-ink-3">SOCSO employer code</dt><dd className="num">{c.socsoCode}</dd>
              <dt className="text-ink-3">LHDN employer no.</dt><dd className="num">{c.lhdnNo}</dd>
              <dt className="text-ink-3">Pay day</dt><dd>{c.payDay}th of each month</dd>
            </dl>
          </Panel>
          <Panel title="Leave types" flush>
            <table className="tbl text-[13px]">
              <tbody>
                {data.leaveTypes.map((l) => (
                  <tr key={l.id}>
                    <td>{l.name}</td>
                    <td className="r num">{l.daysPerYear} days</td>
                    <td className="text-ink-3">{l.paid ? "paid" : "unpaid"}{l.needsDocument && ", needs document"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Panel>
        </div>
      </div>
    </>
  );
}
