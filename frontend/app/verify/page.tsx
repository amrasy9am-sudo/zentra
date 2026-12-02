"use client";

import { FormEvent, useEffect, useState } from "react";
import { PublicHeader } from "@/components/PublicHeader";
import { Button, inputCls } from "@/components/ui";
import { dateTime, periodLabel, rm } from "@/lib/format";

type V = { valid: boolean; code: string; company: string; employee: string; ic: string | null; period: string; net: number; gross: number; lockedAt: string; ruleVersion: string };

export default function Verify() {
  const [code, setCode] = useState("");
  const [v, setV] = useState<V | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function check(c: string) {
    setBusy(true);
    setErr(null);
    setV(null);
    try {
      const r = await fetch(`/api/public/verify/${encodeURIComponent(c.trim())}`);
      const b = await r.json();
      if (!r.ok) throw new Error(r.status === 404 ? "No published payslip has this code. Check for typos; codes look like ZT-7KQ2-M9XD." : b.detail);
      setV(b);
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  useEffect(() => {
    const c = new URLSearchParams(window.location.search).get("code");
    if (c) {
      setCode(c);
      check(c);
    }
  }, []);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (code.trim()) check(code);
  }

  return (
    <>
      <PublicHeader />
      <main className="mx-auto max-w-[640px] px-5 py-12 sm:px-8">
        <h1 className="font-cond text-[36px] font-semibold leading-tight">Verify a payslip</h1>
        <p className="mt-2 text-ink-2">Banks and landlords can confirm a ZENTRA payslip is genuine. Enter the code printed at the bottom of the payslip.</p>
        <form onSubmit={submit} className="mt-6 flex gap-2">
          <input className={`${inputCls} num h-11 text-[16px] uppercase`} placeholder="ZT-XXXX-XXXX" value={code} onChange={(e) => setCode(e.target.value)} aria-label="Verification code" />
          <Button type="submit" variant="primary" busy={busy}>Check</Button>
        </form>
        {err && <p className="mt-4 text-[14px] text-bad">{err}</p>}
        {v && (
          <div className="mt-6 rounded-[6px] border-2 border-good bg-paper">
            <div className="bg-good-wash px-5 py-3 font-semibold text-good">Genuine payslip</div>
            <dl className="grid grid-cols-[140px_1fr] gap-y-2 px-5 py-4 text-[14px]">
              <dt className="text-ink-3">Employer</dt><dd>{v.company}</dd>
              <dt className="text-ink-3">Employee</dt><dd>{v.employee}{v.ic && <span className="num ml-2 text-ink-3">{v.ic}</span>}</dd>
              <dt className="text-ink-3">Month</dt><dd>{periodLabel(v.period)}</dd>
              <dt className="text-ink-3">Gross pay</dt><dd className="num">RM {rm(v.gross)}</dd>
              <dt className="text-ink-3">Net pay</dt><dd className="num font-semibold">RM {rm(v.net)}</dd>
              <dt className="text-ink-3">Published</dt><dd>{dateTime(v.lockedAt)}</dd>
              <dt className="text-ink-3">Code</dt><dd className="num">{v.code}</dd>
            </dl>
          </div>
        )}
      </main>
    </>
  );
}
