"use client";

import { InboxList } from "@/components/InboxList";
import { ErrorNote, Loading, PageHeader, Panel } from "@/components/ui";
import { useApi } from "@/lib/api";
import type { Inbox } from "@/lib/work";

export default function InboxPage() {
  const { data, error, reload } = useApi<Inbox>("/inbox");
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Gathering what needs you" />;
  const open = data.items.filter((i) => i.tone !== "info");
  const fyi = data.items.filter((i) => i.tone === "info");
  return (
    <>
      <PageHeader
        title="Inbox"
        sub={open.length === 0 ? "Nothing is waiting for you." : `${open.length} thing${open.length === 1 ? "" : "s"} waiting for you. Each one opens the page where you deal with it.`}
      />
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
        <Panel title="Needs you" flush>
          <InboxList items={open} emptyText="Approvals, payroll flags and replies from HR show up here as they arrive." />
        </Panel>
        <Panel title="For your information" flush>
          <InboxList items={fyi} emptyText="Decisions on your requests from the last week appear here." />
        </Panel>
      </div>
    </>
  );
}
