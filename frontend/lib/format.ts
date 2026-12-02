const nf = new Intl.NumberFormat("en-MY", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const nf0 = new Intl.NumberFormat("en-MY", { maximumFractionDigits: 0 });

export function rm(v: number | string | null | undefined, digits: 0 | 2 = 2) {
  if (v === null || v === undefined || v === "") return "—";
  const n = typeof v === "string" ? Number(v) : v;
  return (digits === 0 ? nf0 : nf).format(n);
}

export function n(v: number | string | null | undefined) {
  return v === null || v === undefined ? 0 : Number(v);
}

const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];

/** "2026-12" → "December 2026" */
export function periodLabel(p: string, short = false) {
  const [y, m] = p.split("-").map(Number);
  const name = MONTHS[m - 1];
  return `${short ? name.slice(0, 3) : name} ${y}`;
}

export function date(d: string | null | undefined, withYear = true) {
  if (!d) return "—";
  const x = new Date(d.length === 10 ? d + "T00:00:00+08:00" : d);
  return x.toLocaleDateString("en-MY", { day: "numeric", month: "short", ...(withYear ? { year: "numeric" } : {}), timeZone: "Asia/Kuala_Lumpur" });
}

export function time(d: string | null | undefined) {
  if (!d) return "—";
  return new Date(d).toLocaleTimeString("en-MY", { hour: "2-digit", minute: "2-digit", hour12: false, timeZone: "Asia/Kuala_Lumpur" });
}

export function dateTime(d: string | null | undefined) {
  if (!d) return "—";
  return `${date(d)}, ${time(d)}`;
}

export function ago(d: string | null | undefined) {
  if (!d) return "—";
  const s = (Date.now() - new Date(d).getTime()) / 1000;
  if (s < 60) return "just now";
  if (s < 3600) return `${Math.round(s / 60)} min ago`;
  if (s < 86400) return `${Math.round(s / 3600)} h ago`;
  return `${Math.round(s / 86400)} d ago`;
}

export function until(d: string) {
  const s = (new Date(d).getTime() - Date.now()) / 1000;
  const abs = Math.abs(s);
  const txt = abs < 3600 ? `${Math.round(abs / 60)} min` : abs < 86400 ? `${Math.round(abs / 3600)} h` : `${Math.round(abs / 86400)} d`;
  return s >= 0 ? `due in ${txt}` : `${txt} overdue`;
}

export const FLAG_TEXT: Record<string, string> = {
  NEGATIVE_NET: "Net pay is below zero",
  BELOW_MINIMUM_WAGE: "Basic pay is below the minimum wage",
  BELOW_UPCOMING_MINIMUM_WAGE: "Below the RM2,000 minimum wage that starts June 2027",
  VARIANCE_OVER_20_PERCENT: "Gross pay moved more than 20% from last month",
  UNPAID_LEAVE_APPLIED: "Unpaid leave was deducted",
  JOINED_MID_MONTH: "Joined part-way through the month; basic pay pro-rated",
};

export const ROLE_LABEL: Record<string, string> = { HR_ADMIN: "HR admin", MANAGER: "Manager", EMPLOYEE: "Employee" };

export function initials(name: string) {
  const parts = name.replace(/\b(binti|bin|a\/p|a\/l)\b/gi, "").trim().split(/\s+/);
  return (parts[0][0] + (parts[1]?.[0] ?? "")).toUpperCase();
}

export function shortName(name: string) {
  return name.replace(/\s+(binti|bin|a\/p|a\/l)\s+.*/i, "");
}
