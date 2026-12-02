"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { Empty, ErrorNote, KpiStrip, Loading, PageHeader, Panel, Status, Tabs } from "@/components/ui";
import { useApi } from "@/lib/api";
import { ago, until } from "@/lib/format";
import type { Ticket } from "@/lib/tickets";

export default function Helpdesk() {
  const router = useRouter();
  const [queue, setQueue] = useState("open");
  const { data: all, error, reload } = useApi<Ticket[]>("/tickets");
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!all) return <Loading label="Loading the queue" />;
  const isOpen = (t: Ticket) => !["RESOLVED", "CLOSED"].includes(t.status);
  const open = all.filter(isOpen);
  const breach = open.filter((t) => t.slaState === "BREACHED" || t.slaState === "AT_RISK");
  const unassigned = open.filter((t) => !t.assigneeUserId);
  const done = all.filter((t) => !isOpen(t));
  const met = done.filter((t) => t.slaState === "MET").length;
  const rows = { open, unassigned, breach, done }[queue] ?? open;
  const ordered = queue === "done" ? rows : [...rows].sort((a, b) => a.slaDueAt.localeCompare(b.slaDueAt));

  return (
    <>
      <PageHeader title="Helpdesk" sub="Questions from employees about pay, leave and documents. Targets count working hours, Monday to Friday, 9 am to 6 pm." />
      <KpiStrip
        items={[
          { label: "Open", value: open.length },
          { label: "Not assigned", value: unassigned.length, attention: unassigned.length > 0 },
          { label: "Past or near SLA", value: breach.length, attention: breach.length > 0 },
          { label: "Resolved within SLA", value: done.length ? `${Math.round((met / done.length) * 100)}%` : "—", note: `${done.length} resolved` },
        ]}
      />
      <Tabs
        value={queue}
        onChange={setQueue}
        tabs={[
          { id: "open", label: `Open (${open.length})` },
          { id: "unassigned", label: `Not assigned (${unassigned.length})` },
          { id: "breach", label: `SLA risk (${breach.length})` },
          { id: "done", label: `Resolved (${done.length})` },
        ]}
      />
      <Panel flush>
        {ordered.length === 0 ? (
          <Empty title="The queue is clear" />
        ) : (
          <div className="overflow-x-auto">
            <table className="grid">
              <thead>
                <tr>
                  <th>Ticket</th>
                  <th>From</th>
                  <th>Category</th>
                  <th>Status</th>
                  <th>Owner</th>
                  <th>SLA</th>
                  <th className="r">Updated</th>
                </tr>
              </thead>
              <tbody>
                {ordered.map((t) => (
                  <tr key={t.id} className="link" onClick={() => router.push(`/helpdesk/${t.id}`)}>
                    <td>
                      <span className="block font-medium">{t.subject}</span>
                      <span className="num block text-[12px] text-ink-3">{t.number}{t.priority === "HIGH" && <span className="ml-2 text-bad">High priority</span>}</span>
                    </td>
                    <td className="text-ink-2">{t.requesterName}</td>
                    <td className="text-[13px] text-ink-2">{t.category}</td>
                    <td><Status s={t.status} /></td>
                    <td className="text-[13px]">{t.assigneeName?.split(" ")[0] ?? <span className="text-ink-3">Nobody</span>}</td>
                    <td className="whitespace-nowrap text-[13px]">
                      {isOpen(t) ? (
                        <span className={t.slaState === "BREACHED" ? "text-bad" : t.slaState === "AT_RISK" ? "mark" : "text-ink-2"}>{until(t.slaDueAt)}</span>
                      ) : (
                        <Status s={t.slaState} />
                      )}
                    </td>
                    <td className="r whitespace-nowrap text-[13px] text-ink-3">{ago(t.updatedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>
    </>
  );
}
