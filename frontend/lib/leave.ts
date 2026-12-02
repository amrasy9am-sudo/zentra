export type Leave = {
  id: number;
  employeeId: number;
  employeeName: string;
  departmentId: number;
  leaveTypeId: number;
  leaveType: string;
  leaveCode: string;
  startDate: string;
  endDate: string;
  days: number;
  reason: string | null;
  status: string;
  approverName: string | null;
  comment: string | null;
  decidedAt: string | null;
  createdAt: string;
};

export type Balance = { leaveTypeId: number; code: string; name: string; entitled: number; taken: number; pending: number; remaining: number; paid: boolean };

export type AttendanceDay = {
  date: string;
  present: number;
  late: number;
  onLeave: number;
  absent: number;
  headcount: number;
  noRecords: boolean;
  rows: { employeeId: number; name: string; departmentId: number; position: string; clockIn: string | null; clockOut: string | null; status: string; hours: number | null; location: string | null }[];
};
