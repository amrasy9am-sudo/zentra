"use client";

import { FormEvent, useEffect, useState } from "react";
import { PublicHeader } from "@/components/PublicHeader";
import { Button, inputCls } from "@/components/ui";
import { date, dateTime, periodLabel, rm } from "@/lib/format";

type Payslip = { valid: boolean; code: string; company: string; employee: string; ic: string | null; period: string; net: number; gross: number; lockedAt: string; ruleVersion: string };
type Letter = { code: string; kind: string; company: string; employee: string; ic: string | null; position: string; joinDate: string; basicSalary?: number; issuedOn: string; stillEmployed: boolean };

export default function Verify() {
  const [code, setCode] = useState("");
  const [slip, setSlip] = useState<Payslip | null>(null);
  const [letter, setLetter] = useState<Letter | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function check(c: string) {
    setBusy(true);
    setErr(null);
    setSlip(null);
    setLetter(null);
    const value = c.trim().toUpperCase();
    const isLetter = value.startsWith("ZL-");
    try {
      const r = await fetch(isLetter ? `/api/public/letters/${encodeURIComponent(value)}` : `/api/public/verify/${encodeURIComponent(value)}`);
      const b = await r.json();
      if (!r.ok)
        throw new Error(r.status === 404
          ? isLetter ? "No letter has this code. Check for typos; letter codes look like ZL-7KQ2-M9XD." : "No published payslip has this code. Check for typos; payslip codes look like ZT-7KQ2-M9XD."
          : b.detail);
      if (isLetter) setLetter(b);
      else setSlip(b);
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
        <h1 className="font-cond text-[36px] font-semibold leading-tight">Verify a payslip or letter</h1>
        <p className="mt-2 text-ink-2">Banks and landlords can confirm a ZENTRA payslip or employment letter is genuine. Enter the code printed at the bottom of it.</p>
        <form onSubmit={submit} className="mt-6 flex gap-2">
          <input className={`${inputCls} num h-11 text-[16px] uppercase`} placeholder="ZT-XXXX-XXXX or ZL-XXXX-XXXX" value={code} onChange={(e) => setCode(e.target.value)} aria-label="Verification code" />
          <Button type="submit" variant="primary" busy={busy}>Check</Button>
        </form>
        {err && <p className="mt-4 text-[14px] text-bad">{err}</p>}
        {slip && (
          <div className="mt-6 rounded-[6px] border-2 border-good bg-paper">
            <div className="bg-good-wash px-5 py-3 font-semibold text-good">Genuine payslip</div>
            <dl className="grid grid-cols-[140px_1fr] gap-y-2 px-5 py-4 text-[14px]">
              <dt className="text-ink-3">Employer</dt><dd>{slip.company}</dd>
              <dt className="text-ink-3">Employee</dt><dd>{slip.employee}{slip.ic && <span className="num ml-2 text-ink-3">{slip.ic}</span>}</dd>
              <dt className="text-ink-3">Month</dt><dd>{periodLabel(slip.period)}</dd>
              <dt className="text-ink-3">Gross pay</dt><dd className="num">RM {rm(slip.gross)}</dd>
              <dt className="text-ink-3">Net pay</dt><dd className="num font-semibold">RM {rm(slip.net)}</dd>
              <dt className="text-ink-3">Published</dt><dd>{dateTime(slip.lockedAt)}</dd>
              <dt className="text-ink-3">Code</dt><dd className="num">{slip.code}</dd>
            </dl>
          </div>
        )}
        {letter && (
          <div className="mt-6 rounded-[6px] border-2 border-good bg-paper">
            <div className="bg-good-wash px-5 py-3 font-semibold text-good">Genuine letter</div>
            <dl className="grid grid-cols-[140px_1fr] gap-y-2 px-5 py-4 text-[14px]">
              <dt className="text-ink-3">Employer</dt><dd>{letter.company}</dd>
              <dt className="text-ink-3">Employee</dt><dd>{letter.employee}{letter.ic && <span className="num ml-2 text-ink-3">{letter.ic}</span>}</dd>
              <dt className="text-ink-3">Position</dt><dd>{letter.position}</dd>
              <dt className="text-ink-3">Employed since</dt><dd>{date(letter.joinDate)}</dd>
              {letter.basicSalary !== undefined && (<><dt className="text-ink-3">Basic salary</dt><dd className="num">RM {rm(letter.basicSalary)} a month</dd></>)}
              <dt className="text-ink-3">Issued</dt><dd>{date(letter.issuedOn)}</dd>
              <dt className="text-ink-3">Still employed</dt><dd className={letter.stillEmployed ? "text-good" : "text-bad"}>{letter.stillEmployed ? "Yes, as of today" : "No, has since left"}</dd>
            </dl>
          </div>
        )}
      </main>
    </>
  );
}
