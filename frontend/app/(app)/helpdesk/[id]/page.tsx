"use client";

import { useParams } from "next/navigation";
import { useState } from "react";
import { Avatar, Button, ErrorNote, inputCls, Loading, PageHeader, Panel, Status, Toast } from "@/components/ui";
import { api, useApi, useSession } from "@/lib/api";
import { dateTime, ROLE_LABEL, until } from "@/lib/format";
import type { Message, Ticket } from "@/lib/tickets";

type Detail = { ticket: Ticket; messages: Message[]; agents?: { id: number; name: string }[] };

export default function TicketPage() {
  const { id } = useParams<{ id: string }>();
  const s = useSession();
  const hr = s?.role === "HR_ADMIN";
  const { data, error, reload } = useApi<Detail>(`/tickets/${id}`);
  const [body, setBody] = useState("");
  const [internal, setInternal] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading the ticket" />;
  const t = data.ticket;
  const open = !["RESOLVED", "CLOSED"].includes(t.status);

  async function send() {
    setBusy("send");
    try {
      await api(`/tickets/${id}/messages`, { body: { body, internal } });
      setBody("");
      setInternal(false);
      await reload();
    } catch (e) {
      setToast((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function patch(b: Record<string, unknown>, msg: string) {
    setBusy(JSON.stringify(b));
    try {
      await api(`/tickets/${id}`, { method: "PATCH", body: b });
      await reload();
      setToast(msg);
    } catch (e) {
      setToast((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  return (
    <>
      <PageHeader
        back={hr ? { href: "/helpdesk", label: "Helpdesk" } : { href: "/me/tickets", label: "Ask HR" }}
        title={t.subject}
        sub={<span className="num">{t.number} · {t.category} · opened {dateTime(t.createdAt)} by {t.requesterName}</span>}
      />
      <div className="grid gap-6 lg:grid-cols-[1fr_300px]">
        <div>
          <ol className="space-y-3">
            {data.messages.map((m) => (
              <li key={m.id} className={`rounded-[6px] border px-4 py-3 ${m.internal ? "border-dashed border-ink-3 bg-mark-soft" : m.authorRole === "HR_ADMIN" ? "border-navy/25 bg-navy-wash/50" : "border-rule bg-paper"}`}>
                <div className="mb-1.5 flex items-center gap-2 text-[13px]">
                  <Avatar name={m.authorName} size={22} />
                  <span className="font-medium">{m.authorName.replace(/\s+(binti|bin|a\/p|a\/l)\s+.*/i, "")}</span>
                  <span className="text-ink-3">{m.internal ? "internal note, not visible to the employee" : ROLE_LABEL[m.authorRole] === "HR admin" ? "HR" : ""}</span>
                  <span className="ml-auto text-ink-3">{dateTime(m.createdAt)}</span>
                </div>
                <p className="whitespace-pre-wrap text-[14px] leading-relaxed">{m.body}</p>
              </li>
            ))}
          </ol>
          {t.status !== "CLOSED" && (
            <div className="mt-4 rounded-[6px] border border-rule bg-paper p-3">
              <textarea
                className={`${inputCls} h-28 py-2`}
                placeholder={hr ? "Reply to the employee, or tick internal note" : "Add a reply"}
                value={body}
                onChange={(e) => setBody(e.target.value)}
                aria-label="Message"
              />
              <div className="mt-2 flex items-center justify-between gap-3">
                {hr ? (
                  <label className="flex items-center gap-2 text-[13px] text-ink-2">
                    <input type="checkbox" checked={internal} onChange={(e) => setInternal(e.target.checked)} /> Internal note
                  </label>
                ) : (
                  <span />
                )}
                <Button variant="primary" disabled={!body.trim()} busy={busy === "send"} onClick={send}>
                  {internal ? "Add note" : "Send reply"}
                </Button>
              </div>
            </div>
          )}
        </div>

        <aside className="space-y-4">
          <Panel>
            <dl className="space-y-3 text-[13.5px]">
              <div className="flex justify-between"><dt className="text-ink-3">Status</dt><dd><Status s={t.status} /></dd></div>
              <div className="flex justify-between"><dt className="text-ink-3">Priority</dt><dd><Status s={t.priority} /></dd></div>
              <div className="flex justify-between gap-2"><dt className="text-ink-3">SLA</dt><dd className={t.slaState === "BREACHED" ? "text-bad" : ""}>{open ? until(t.slaDueAt) : <Status s={t.slaState} />}</dd></div>
              <div className="flex justify-between"><dt className="text-ink-3">First reply</dt><dd>{t.firstResponseAt ? dateTime(t.firstResponseAt) : "Not yet"}</dd></div>
              <div className="flex justify-between"><dt className="text-ink-3">Owner</dt><dd>{t.assigneeName ?? "Nobody"}</dd></div>
            </dl>
          </Panel>
          {hr && open && (
            <Panel title="Actions">
              <div className="space-y-3">
                <label className="block">
                  <span className="mb-1 block text-[12.5px] text-ink-2">Assign to</span>
                  <select
                    className={inputCls}
                    value={t.assigneeUserId ?? ""}
                    onChange={(e) => e.target.value && patch({ assigneeUserId: Number(e.target.value) }, "Assigned.")}
                  >
                    <option value="">Nobody</option>
                    {data.agents?.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
                  </select>
                </label>
                <div className="flex flex-wrap gap-2">
                  {t.status !== "IN_PROGRESS" && <Button small onClick={() => patch({ status: "IN_PROGRESS" }, "Marked in progress.")}>In progress</Button>}
                  <Button small variant="primary" onClick={() => patch({ status: "RESOLVED" }, "Resolved. The employee can reopen it by replying.")}>Resolve</Button>
                </div>
              </div>
            </Panel>
          )}
          {!hr && t.status === "RESOLVED" && (
            <Button onClick={() => patch({ status: "CLOSED" }, "Closed. Thanks for confirming.")}>This is sorted, close it</Button>
          )}
        </aside>
      </div>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
