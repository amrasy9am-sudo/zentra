export type InboxItem = { key: string; tone: "act" | "warn" | "info"; title: string; detail: string; href: string; count: number; at: string | null };
export type Inbox = { total: number; counts: Record<string, number>; items: InboxItem[] };

export type Overtime = {
  id: number;
  employeeId: number;
  employeeName: string;
  departmentId: number | null;
  workDate: string;
  hours: number;
  dayType: "NORMAL" | "REST_DAY" | "PUBLIC_HOLIDAY";
  dayLabel: string;
  multiplier: number;
  hourlyRate: number;
  amount: number;
  actCovered: boolean;
  reason: string;
  status: string;
  approverName: string | null;
  comment: string | null;
  decidedAt: string | null;
  paidPeriod: string | null;
  createdAt: string;
};

export type OtQuote = {
  workDate: string;
  hours: number;
  dayType: string;
  dayLabel: string;
  multiplier: number;
  hourlyRate: number;
  amount: number;
  actCovered: boolean;
  monthHours: number;
  monthCap: number;
};

export type Claim = {
  id: number;
  employeeId: number;
  employeeName: string;
  departmentId: number | null;
  category: string;
  categoryLabel: string;
  expenseDate: string;
  description: string;
  km: number | null;
  amount: number;
  hasReceipt: boolean;
  receiptName: string | null;
  status: "PENDING_MANAGER" | "PENDING_HR" | "APPROVED" | "REJECTED" | "CANCELLED";
  managerName: string | null;
  managerAt: string | null;
  hrName: string | null;
  hrAt: string | null;
  comment: string | null;
  paidPeriod: string | null;
  createdAt: string;
};

export type ClaimRule = { code: string; label: string; receipt: boolean; limit: number; per: "MONTH" | "YEAR" | "CLAIM"; note: string; used: number; left: number };
export type ClaimPolicy = { mileageRate: number; submitWithinDays: number; rules: ClaimRule[] };

export type Announcement = {
  id: number;
  title: string;
  body: string;
  authorName: string;
  requiresAck: boolean;
  pinned: boolean;
  createdAt: string;
  read: boolean;
  readAt: string | null;
  readCount: number | null;
  audience: number | null;
};

export type EaForm = {
  year: number;
  employeeId: number;
  name: string;
  employeeNo: string;
  position: string;
  icNo: string;
  joinDate: string;
  salary: number;
  bonusCommission: number;
  allowances: number;
  grossIncome: number;
  exemptAllowances: number;
  pcb: number;
  zakat: number;
  epf: number;
  perkeso: number;
  skbbk: number;
  reimbursed: number;
  months: string[];
  draftMonths: string[];
  complete: boolean;
};

export type Letter = { id: number; employeeId: number; employeeName: string; kind: string; addressee: string | null; purpose: string | null; code: string; createdAt: string };

export const CLAIM_STATUS: Record<string, string> = {
  PENDING_MANAGER: "With department head",
  PENDING_HR: "With HR",
  APPROVED: "Approved",
  REJECTED: "Not approved",
  CANCELLED: "Cancelled",
};

export const LETTER_KIND: Record<string, string> = {
  EMPLOYMENT_CONFIRMATION: "Confirmation of employment",
  SALARY_CONFIRMATION: "Confirmation of employment and salary",
};
