import Link from "next/link";

export function PublicHeader() {
  return (
    <header className="border-b border-rule bg-paper">
      <div className="mx-auto flex max-w-[1080px] items-center justify-between px-5 py-4 sm:px-8">
        <Link href="/" className="font-cond text-[19px] font-semibold tracking-[0.06em] text-navy">ZENTRA</Link>
        <nav className="flex gap-5 text-[13.5px]">
          <Link href="/calculator" className="text-ink-2 hover:text-navy">Calculator</Link>
          <Link href="/verify" className="text-ink-2 hover:text-navy">Verify a payslip</Link>
          <Link href="/" className="font-medium text-navy">Live demo</Link>
        </nav>
      </div>
    </header>
  );
}
