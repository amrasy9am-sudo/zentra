export type CalEvent = {
  id: string;
  date: string;
  endDate: string | null;
  kind: "HOLIDAY" | "LEAVE" | "OVERTIME" | "PAYDAY" | "STATUTORY" | "PAYROLL" | "MILESTONE" | "HELPDESK" | "ANNOUNCEMENT";
  title: string;
  detail: string | null;
  href: string | null;
  tone: "holiday" | "leave" | "pending" | "work" | "money" | "warn" | "people" | "bad" | "info";
  mine: boolean;
};

export type DayCover = {
  date: string;
  departmentId: number;
  department: string;
  headcount: number;
  onDuty: number;
  minOnDuty: number;
  minCoverPct: number;
  status: "OK" | "AT_RISK" | "SHORT";
  away: string[];
  pending: string[];
};

export type CalView = { from: string; to: string; scope: "company" | "department" | "personal"; events: CalEvent[]; cover: DayCover[]; notes: string[] };

export type CoverCheck = {
  status: "OK" | "AT_MIN" | "SHORT";
  date: string;
  departmentId: number;
  department: string;
  headcount: number;
  onDuty: number;
  minOnDuty: number;
  minCoverPct: number;
  alsoAway: string[];
  otherPending: number;
};

export type PlanOption = {
  start: string;
  end: string;
  leaveDates: string[];
  leaveDays: number;
  daysOff: number;
  value: number;
  cover: "OK" | "AT_MIN" | "SHORT";
  tightestDay: string | null;
  onDuty: number;
  minOnDuty: number;
  headcount: number;
  colleaguesAway: string[];
  balanceOk: boolean;
  balanceLeft: number;
  applyHref: string;
};
export type PlanGroup = { title: string; holidayDates: string[]; holidayNames: string[]; provisional: boolean; options: PlanOption[] };
export type Plan = { maxLeave: number; from: string; to: string; department: string; minCoverPct: number; headcount: number; annualLeft: number; groups: PlanGroup[] };

export type Preview = {
  workingDays: number;
  weekendDays: number;
  holidays: { date: string; name: string }[];
  leaveType: string | null;
  paid: boolean;
  balanceLeft: number | null;
  balanceAfter: number | null;
  unpaidCost: number | null;
  cover: CoverCheck | null;
  awayFrom: string;
  awayTo: string;
  daysInARow: number;
  tip: { addDate: string; awayFrom: string; awayTo: string; daysInARow: number; text: string } | null;
  overlap: string | null;
};

/** yyyy-mm-dd in Malaysia time. */
export function iso(d: Date) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

export function todayMy() {
  return new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kuala_Lumpur" });
}

export function addDays(s: string, n: number) {
  const d = new Date(s + "T00:00:00");
  d.setDate(d.getDate() + n);
  return iso(d);
}

export function dayLabel(s: string, opts: Intl.DateTimeFormatOptions = { weekday: "short", day: "numeric", month: "short" }) {
  return new Date(s + "T00:00:00").toLocaleDateString("en-GB", opts);
}

export function isWeekend(s: string) {
  const w = new Date(s + "T00:00:00").getDay();
  return w === 0 || w === 6;
}

/** "Operations would be 13 of 18 at work on Thu 24 Dec, below its minimum of 14." */
export function coverSentence(c: CoverCheck, verb = "would be") {
  const at = `${c.onDuty} of ${c.headcount} at work on ${dayLabel(c.date)}`;
  if (c.status === "SHORT") return `${c.department} ${verb} ${at}, below its minimum of ${c.minOnDuty}.`;
  if (c.status === "AT_MIN") return `${c.department} ${verb} ${at}, exactly its minimum.`;
  return `${c.department} ${verb} ${at}. Cover is fine.`;
}
