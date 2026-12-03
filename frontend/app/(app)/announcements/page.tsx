"use client";

import { FormEvent, useEffect, useState } from "react";
import { Badge, Button, Empty, ErrorNote, Field, inputCls, Loading, Modal, PageHeader, Panel, Toast } from "@/components/ui";
import { api, refreshInbox, useApi, useSession } from "@/lib/api";
import { ago, date, shortName } from "@/lib/format";
import type { Announcement } from "@/lib/work";

type Readers = { read: { employeeId: number; name: string; department: string; readAt: string }[]; notRead: { employeeId: number; name: string; department: string }[] };

export default function Announcements() {
  const s = useSession();
  const hr = s?.role === "HR_ADMIN";
  const { data, error, reload } = useApi<Announcement[]>("/announcements");
  const [compose, setCompose] = useState(false);
  const [f, setF] = useState({ title: "", body: "", requiresAck: false, pinned: false });
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [readers, setReaders] = useState<{ a: Announcement; r: Readers } | null>(null);

  useEffect(() => {
    if (hr && new URLSearchParams(window.location.search).has("new")) setCompose(true);
  }, [hr]);

  async function markRead(a: Announcement) {
    setBusy(`r${a.id}`);
    try {
      await api(`/announcements/${a.id}/read`, { method: "POST" });
      if (a.requiresAck) setToast("Thanks, HR can see you have read it.");
      reload();
      refreshInbox();
    } finally {
      setBusy(null);
    }
  }

  async function post(e?: FormEvent) {
    e?.preventDefault();
    setBusy("post");
    setErr(null);
    try {
      await api("/announcements", { body: f });
      setCompose(false);
      setF({ title: "", body: "", requiresAck: false, pinned: false });
      setToast("Posted. Everyone sees it in their inbox.");
      reload();
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function remove(a: Announcement) {
    setBusy(`d${a.id}`);
    try {
      await api(`/announcements/${a.id}`, { method: "DELETE" });
      setToast("Announcement removed.");
      reload();
    } finally {
      setBusy(null);
    }
  }

  async function showReaders(a: Announcement) {
    setReaders({ a, r: await api<Readers>(`/announcements/${a.id}/readers`) });
  }

  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading />;
  return (
    <>
      <PageHeader
        title="Announcements"
        sub={hr ? "Posts stay here instead of getting lost in a chat group. For policies, ask staff to acknowledge and see exactly who has not." : "News and policies from HR. Some ask you to confirm you have read them."}
        actions={hr ? <Button variant="primary" onClick={() => setCompose(true)}>New announcement</Button> : undefined}
      />
      {data.length === 0 ? (
        <Panel><Empty title="No announcements yet" /></Panel>
      ) : (
        <div className="space-y-4">
          {data.map((a) => {
            const needsMe = a.requiresAck && !a.read;
            return (
              <article key={a.id} className={`rounded-[6px] border bg-paper px-5 py-4 ${needsMe ? "border-navy" : "border-rule"}`}>
                <header className="flex flex-wrap items-baseline justify-between gap-2">
                  <h2 className="text-[16px] font-semibold text-ink">{a.title}</h2>
                  <div className="flex items-center gap-2 text-[12.5px] text-ink-3">
                    {a.pinned && <Badge tone="navy">Pinned</Badge>}
                    {a.requiresAck && <Badge tone={a.read ? "good" : "mark"}>{a.read ? "Acknowledged" : "Please acknowledge"}</Badge>}
                    <span>{shortName(a.authorName)}, {date(a.createdAt)}</span>
                  </div>
                </header>
                <div className="mt-2 max-w-[75ch] whitespace-pre-line text-[14px] leading-relaxed text-ink-2">{a.body}</div>
                <footer className="mt-3 flex flex-wrap items-center gap-3">
                  {!a.read && (
                    <Button small variant={a.requiresAck ? "primary" : "secondary"} busy={busy === `r${a.id}`} onClick={() => markRead(a)}>
                      {a.requiresAck ? "I have read this" : "Mark as read"}
                    </Button>
                  )}
                  {a.read && a.readAt && <span className="text-[12.5px] text-ink-3">You read this {ago(a.readAt)}.</span>}
                  {hr && a.readCount !== null && (
                    <button onClick={() => showReaders(a)} className="text-[13px] text-navy underline-offset-4 hover:underline">
                      Read by {a.readCount} of {a.audience}
                    </button>
                  )}
                  {hr && <Button small variant="ghost" busy={busy === `d${a.id}`} onClick={() => remove(a)}>Remove</Button>}
                </footer>
              </article>
            );
          })}
        </div>
      )}

      <Modal
        open={compose}
        onClose={() => setCompose(false)}
        title="New announcement"
        footer={
          <>
            <Button onClick={() => setCompose(false)}>Cancel</Button>
            <Button variant="primary" busy={busy === "post"} disabled={!f.title.trim() || !f.body.trim()} onClick={() => post()}>Post</Button>
          </>
        }
      >
        <form id="ann-form" onSubmit={post} className="space-y-3">
          <Field label="Title"><input className={inputCls} value={f.title} maxLength={160} onChange={(e) => setF({ ...f, title: e.target.value })} /></Field>
          <Field label="Message"><textarea className={`${inputCls} h-40 py-2`} value={f.body} onChange={(e) => setF({ ...f, body: e.target.value })} /></Field>
          <label className="flex items-center gap-2 text-[13px] text-ink-2"><input type="checkbox" checked={f.requiresAck} onChange={(e) => setF({ ...f, requiresAck: e.target.checked })} /> Ask everyone to acknowledge it (for policies)</label>
          <label className="flex items-center gap-2 text-[13px] text-ink-2"><input type="checkbox" checked={f.pinned} onChange={(e) => setF({ ...f, pinned: e.target.checked })} /> Pin to the top</label>
          {err && <p className="text-[13px] text-bad">{err}</p>}
        </form>
      </Modal>

      <Modal open={!!readers} onClose={() => setReaders(null)} title={readers ? `Who has read “${readers.a.title}”` : ""}>
        {readers && (
          <div className="grid max-h-[60vh] gap-4 overflow-y-auto sm:grid-cols-2">
            <div>
              <div className="mb-1 text-[12.5px] font-medium text-bad">Not yet ({readers.r.notRead.length})</div>
              <ul className="space-y-0.5 text-[13px]">{readers.r.notRead.map((p) => <li key={p.employeeId}>{shortName(p.name)} <span className="text-ink-3">{p.department}</span></li>)}</ul>
            </div>
            <div>
              <div className="mb-1 text-[12.5px] font-medium text-good">Read ({readers.r.read.length})</div>
              <ul className="space-y-0.5 text-[13px]">{readers.r.read.map((p) => <li key={p.employeeId}>{shortName(p.name)} <span className="text-ink-3">{ago(p.readAt)}</span></li>)}</ul>
            </div>
          </div>
        )}
      </Modal>
      <Toast msg={toast} onDone={() => setToast(null)} />
    </>
  );
}
