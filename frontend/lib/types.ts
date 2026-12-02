export type Run = {
  id: number;
  period: string;
  payDate: string;
  status: "DRAFT" | "CALCULATED" | "LOCKED";
  employeeCount: number;
  gross: number;
  net: number;
  employerCost: number;
  epfTotal: number;
  perkesoTotal: number;
  pcbTotal: number;
  hrdTotal: number;
  openFlags: number;
  lockedBy: string | null;
  lockedAt: string | null;
};

export type PayslipRow = {
  id: number;
  employeeId: number;
  employeeNo: string;
  name: string;
  department: string;
  period: string;
  basicPaid: number;
  gross: number;
  epfEe: number;
  epfEr: number;
  socsoEe: number;
  socsoEr: number;
  eisEe: number;
  eisEr: number;
  skbbkEe: number;
  pcb: number;
  zakat: number;
  otherDeductions: number;
  totalDeductions: number;
  net: number;
  hrdLevy: number;
  employerCost: number;
  ruleVersion: string;
  flags: string[];
  acknowledged: boolean;
  acknowledgeNote: string | null;
  verificationCode: string | null;
};

export type SalaryItem = { id: number; code: string; label: string; amount: number; recurring: boolean; period: string | null; epf: boolean; socso: boolean; pcb: boolean; additional: boolean };

export type Employee = {
  id: number;
  employeeNo: string;
  fullName: string;
  email: string;
  position: string;
  departmentId: number;
  department: string;
  managerId: number | null;
  joinDate: string;
  status: string;
  basicSalary: number | null;
  age: number;
  citizen: boolean;
  marital: string;
  children: number;
  icMasked: string | null;
  bankName: string | null;
  bankAccountMasked: string | null;
  items: SalaryItem[] | null;
  skbbkOptOut: boolean;
};

export const MARITAL: Record<string, string> = {
  SINGLE: "Single",
  MARRIED_SPOUSE_NOT_WORKING: "Married, spouse not working",
  MARRIED_SPOUSE_WORKING: "Married, spouse working",
};
