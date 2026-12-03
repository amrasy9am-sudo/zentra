"use client";

import Link from "next/link";
import { ago } from "@/lib/format";
import type { InboxItem } from "@/lib/work";
import { Empty } from "./ui";

const MARK: Record<InboxItem["tone"], string> = {
  warn: "bg-bad",
  act: "bg-navy",
  info: "bg-rule-2",
};

/** The list of things waiting for someone, each linking straight to where it is done. */
export function InboxList({ items, limit, emptyText = "Nothing is waiting for you." }: { items: InboxItem[]; limit?: number; emptyText?: string }) {
  const shown = limit ? items.slice(0, limit) : items;
  if (shown.length === 0) return <Empty title="All clear">{emptyText}</Empty>;
  return (
    <ul className="divide-y divide-rule">
      {shown.map((i) => (
        <li key={i.key}>
          <Link href={i.href} className="group flex items-start gap-3 px-4 py-3 hover:bg-canvas">
            <span className={`mt-[7px] h-2 w-2 shrink-0 rounded-full ${MARK[i.tone]}`} aria-hidden />
            <span className="min-w-0 flex-1">
              <span className="block text-[14px] font-medium text-ink group-hover:text-navy">{i.title}</span>
              {i.detail && <span className="mt-0.5 block text-[13px] text-ink-2">{i.detail}</span>}
            </span>
            <span className="shrink-0 pt-0.5 text-[12px] text-ink-3">{i.tone === "warn" ? "Overdue" : i.tone === "info" ? "FYI" : i.at ? ago(i.at) : ""}</span>
          </Link>
        </li>
      ))}
    </ul>
  );
}
