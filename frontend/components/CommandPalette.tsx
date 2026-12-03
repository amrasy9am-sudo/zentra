"use client";

import { useRouter } from "next/navigation";
import { useEffect, useMemo, useRef, useState } from "react";
import { api } from "@/lib/api";
import { actionsFor, navFor } from "./nav";

type Entry = { kind: "Page" | "Action" | "Person"; label: string; sub?: string; href: string; hay: string };
type Person = { id: number; fullName: string; position: string; department: string; employeeNo: string };

/** Ctrl+K / Cmd+K: jump to any page, person or task by typing. */
export function CommandPalette({ role, open, onClose }: { role: string | null | undefined; open: boolean; onClose: () => void }) {
  const router = useRouter();
  const [q, setQ] = useState("");
  const [sel, setSel] = useState(0);
  const [people, setPeople] = useState<Person[] | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const list = useRef<HTMLUListElement>(null);

  useEffect(() => {
    if (!open) return;
    setQ("");
    setSel(0);
    setTimeout(() => input.current?.focus(), 0);
    if (!people && (role === "HR_ADMIN" || role === "MANAGER")) api<Person[]>("/employees").then(setPeople).catch(() => setPeople([]));
  }, [open, role, people]);

  const entries = useMemo<Entry[]>(() => {
    const out: Entry[] = [];
    for (const g of navFor(role))
      for (const it of g.items) out.push({ kind: "Page", label: it.label, sub: g.label || undefined, href: it.href, hay: `${it.label} ${g.label} ${it.keywords ?? ""}`.toLowerCase() });
    for (const a of actionsFor(role)) out.push({ kind: "Action", label: a.label, href: a.href, hay: `${a.label} ${a.keywords ?? ""}`.toLowerCase() });
    for (const p of people ?? [])
      out.push({ kind: "Person", label: p.fullName, sub: `${p.position}, ${p.department}`, href: `/employees/${p.id}`, hay: `${p.fullName} ${p.position} ${p.department} ${p.employeeNo}`.toLowerCase() });
    return out;
  }, [role, people]);

  const results = useMemo(() => {
    const words = q.toLowerCase().trim().split(/\s+/).filter(Boolean);
    if (words.length === 0) return entries.filter((e) => e.kind !== "Person").slice(0, 12);
    return entries
      .filter((e) => words.every((w) => e.hay.includes(w)))
      .sort((a, b) => Number(!a.label.toLowerCase().startsWith(words[0])) - Number(!b.label.toLowerCase().startsWith(words[0])))
      .slice(0, 12);
  }, [q, entries]);

  useEffect(() => setSel(0), [q]);
  useEffect(() => {
    list.current?.querySelector(`[data-i="${sel}"]`)?.scrollIntoView({ block: "nearest" });
  }, [sel]);

  function go(e: Entry | undefined) {
    if (!e) return;
    onClose();
    router.push(e.href);
  }

  if (!open) return null;
  return (
    <div className="fixed inset-0 z-50 flex items-start justify-center bg-ink/30 px-4 pt-[12vh]" onMouseDown={onClose}>
      <div
        role="dialog"
        aria-modal="true"
        aria-label="Go to"
        className="w-full max-w-[560px] overflow-hidden rounded-[8px] border border-rule-2 bg-paper shadow-2xl"
        onMouseDown={(e) => e.stopPropagation()}
      >
        <input
          ref={input}
          autoFocus
          value={q}
          onChange={(e) => setQ(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "ArrowDown") {
              e.preventDefault();
              setSel((s) => Math.min(s + 1, results.length - 1));
            } else if (e.key === "ArrowUp") {
              e.preventDefault();
              setSel((s) => Math.max(s - 1, 0));
            } else if (e.key === "Enter") {
              e.preventDefault();
              go(results[sel]);
            } else if (e.key === "Escape") onClose();
          }}
          placeholder={role === "EMPLOYEE" ? "Go to a page or task, e.g. claim, EA, leave" : "Search pages, tasks and people"}
          aria-label="Search"
          role="combobox"
          aria-expanded="true"
          aria-controls="palette-list"
          aria-activedescendant={results[sel] ? `palette-${sel}` : undefined}
          className="h-12 w-full border-b border-rule bg-paper px-4 text-[15px] text-ink placeholder:text-ink-3 focus:outline-none"
        />
        <ul ref={list} id="palette-list" role="listbox" className="max-h-[50vh] overflow-y-auto py-1">
          {results.length === 0 && <li className="px-4 py-6 text-center text-[13.5px] text-ink-3">Nothing matches “{q}”.</li>}
          {results.map((r, i) => (
            <li
              key={r.kind + r.href + r.label}
              id={`palette-${i}`}
              data-i={i}
              role="option"
              aria-selected={i === sel}
              onMouseEnter={() => setSel(i)}
              onClick={() => go(r)}
              className={`flex cursor-pointer items-baseline justify-between gap-3 px-4 py-2 ${i === sel ? "bg-navy-wash" : ""}`}
            >
              <span className="min-w-0">
                <span className={`text-[14px] ${i === sel ? "text-navy" : "text-ink"}`}>{r.label}</span>
                {r.sub && <span className="ml-2 truncate text-[12.5px] text-ink-3">{r.sub}</span>}
              </span>
              <span className="shrink-0 text-[11.5px] text-ink-3">{r.kind}</span>
            </li>
          ))}
        </ul>
        <div className="flex gap-4 border-t border-rule px-4 py-2 text-[11.5px] text-ink-3">
          <span>↑ ↓ to move</span>
          <span>Enter to open</span>
          <span>Esc to close</span>
        </div>
      </div>
    </div>
  );
}
