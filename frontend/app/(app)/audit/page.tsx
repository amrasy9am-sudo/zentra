"use client";

import { useMemo, useState } from "react";
import { Badge, ErrorNote, inputCls, Loading, PageHeader, Panel } from "@/components/ui";
import { useApi } from "@/lib/api";
import { dateTime } from "@/lib/format";

type Entry = { id: number; actor: string; action: string; entity: string; detail: string | null; createdAt: string };

const TONE: Record<string, "good" | "bad" | "navy" | "mark" | "neutral"> = { LOCK: "good", APPROVE: "good", REJECT: "bad", RESOLVE: "mark", CREATE: "navy" };

export default function Audit() {
  const { data, error, reload } = useApi<Entry[]>("/audit");
  const [q, setQ] = useState("");
  const rows = useMemo(() => {
    const t = q.toLowerCase();
    return (data ?? []).filter((e) => !t || `${e.actor} ${e.action} ${e.entity} ${e.detail}`.toLowerCase().includes(t));
  }, [data, q]);
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading the audit log" />;
  return (
    <>
      <PageHeader title="Audit log" sub="Every change to pay, people, leave and tickets, newest first. Entries cannot be edited or deleted." actions={<input className={`${inputCls} w-64`} placeholder="Filter by person, action or record" value={q} onChange={(e) => setQ(e.target.value)} aria-label="Filter" />} />
      <Panel flush>
        <table className="grid text-[13px]">
          <thead>
            <tr>
              <th>When</th>
              <th>Who</th>
              <th>Action</th>
              <th>Record</th>
              <th>Detail</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((e) => (
              <tr key={e.id}>
                <td className="whitespace-nowrap text-ink-3">{dateTime(e.createdAt)}</td>
                <td className="whitespace-nowrap">{e.actor.replace(/\s+(binti|bin|a\/p|a\/l)\s+.*/i, "")}</td>
                <td><Badge tone={TONE[e.action] ?? "neutral"}>{e.action.replace("_", " ").toLowerCase()}</Badge></td>
                <td className="whitespace-nowrap">{e.entity}</td>
                <td className="text-ink-2">{e.detail}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Panel>
    </>
  );
}
