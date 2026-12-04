export type NavItem = { href: string; label: string; keywords?: string };
export type NavGroup = { label: string; items: NavItem[] };

const mine: NavGroup = {
  label: "Your space",
  items: [
    { href: "/me", label: "Home", keywords: "clock in out today" },
    { href: "/me/payslips", label: "Payslips", keywords: "salary gaji slip" },
    { href: "/me/leave", label: "My leave", keywords: "cuti apply annual sick mc" },
    { href: "/calendar", label: "Calendar", keywords: "kalendar holidays cuti umum long weekend plan break" },
    { href: "/me/overtime", label: "My overtime", keywords: "ot lebih masa log" },
    { href: "/me/claims", label: "My claims", keywords: "tuntutan expense receipt resit mileage" },
    { href: "/me/documents", label: "Documents", keywords: "ea form borang letter surat bank loan" },
    { href: "/me/tickets", label: "Ask HR", keywords: "helpdesk ticket question" },
  ],
};

export function navFor(role: string | null | undefined): NavGroup[] {
  const groups = navGroups(role);
  // the calendar sits with the company pages for HR and managers, so do not repeat it under "Your space"
  const seen = new Set<string>();
  return groups.map((g) => ({ ...g, items: g.items.filter((i) => (seen.has(i.href) ? false : (seen.add(i.href), true))) }));
}

function navGroups(role: string | null | undefined): NavGroup[] {
  const inbox: NavGroup = { label: "", items: [{ href: "/inbox", label: "Inbox", keywords: "tasks to do pending approvals notifications" }] };
  if (role === "HR_ADMIN")
    return [
      inbox,
      {
        label: "Company",
        items: [
          { href: "/dashboard", label: "Overview", keywords: "dashboard kpi" },
          { href: "/calendar", label: "Calendar", keywords: "kalendar holidays cuti umum team cover deadlines statutory pay day" },
          { href: "/employees", label: "People", keywords: "employees staff pekerja" },
          { href: "/departments", label: "Departments" },
          { href: "/payroll", label: "Payroll", keywords: "run lock gaji" },
          { href: "/leave", label: "Leave", keywords: "cuti approvals" },
          { href: "/overtime", label: "Overtime", keywords: "ot approvals" },
          { href: "/claims", label: "Claims", keywords: "expense reimbursement tuntutan" },
          { href: "/attendance", label: "Attendance", keywords: "clock kehadiran" },
          { href: "/helpdesk", label: "Helpdesk", keywords: "tickets" },
          { href: "/announcements", label: "Announcements", keywords: "pengumuman notice" },
          { href: "/documents", label: "EA forms and letters", keywords: "borang ea documents surat" },
          { href: "/reports", label: "Reports", keywords: "statutory epf socso pcb" },
        ],
      },
      { label: "Controls", items: [{ href: "/audit", label: "Audit log" }, { href: "/settings", label: "Statutory rules", keywords: "settings rates" }] },
      mine,
    ];
  if (role === "MANAGER")
    return [
      inbox,
      {
        label: "Your team",
        items: [
          { href: "/team", label: "Today", keywords: "who is in" },
          { href: "/leave", label: "Leave approvals", keywords: "cuti" },
          { href: "/overtime", label: "Overtime approvals", keywords: "ot" },
          { href: "/claims", label: "Claim approvals", keywords: "expense tuntutan" },
          { href: "/calendar", label: "Calendar", keywords: "team calendar kalendar holidays cover" },
          { href: "/employees", label: "People" },
        ],
      },
      { label: "Company", items: [{ href: "/announcements", label: "Announcements", keywords: "pengumuman" }] },
      mine,
    ];
  return [inbox, mine, { label: "Company", items: [{ href: "/announcements", label: "Announcements", keywords: "pengumuman" }] }];
}

export type Action = { label: string; href: string; keywords?: string };

export function actionsFor(role: string | null | undefined): Action[] {
  const all: Action[] = [
    { label: "Apply for leave", href: "/me/leave", keywords: "cuti" },
    { label: "Plan a long weekend", href: "/calendar?tab=plan", keywords: "cuti panjang break holiday planner" },
    { label: "Log overtime", href: "/me/overtime", keywords: "ot" },
    { label: "Send an expense claim", href: "/me/claims", keywords: "tuntutan receipt" },
    { label: "Download my Form EA", href: "/me/documents", keywords: "ea tax cukai" },
    { label: "Get a confirmation letter for the bank", href: "/me/documents", keywords: "surat pengesahan loan" },
    { label: "Ask HR a question", href: "/me/tickets", keywords: "ticket" },
    { label: "Clock in or out", href: "/me", keywords: "attendance" },
  ];
  if (role === "HR_ADMIN")
    return [
      { label: "Review this month's payroll", href: "/payroll", keywords: "run lock" },
      { label: "Add an employee", href: "/employees/new", keywords: "new hire onboard" },
      { label: "Post an announcement", href: "/announcements?new=1", keywords: "notice" },
      { label: "Statutory contributions report", href: "/reports/statutory", keywords: "epf socso eis pcb" },
      { label: "Check team cover for the next six weeks", href: "/calendar?tab=cover", keywords: "leave clash minimum" },
      ...all,
    ];
  if (role === "MANAGER") return [{ label: "See who is in today", href: "/team" }, { label: "Check team cover for the next six weeks", href: "/calendar?tab=cover" }, ...all];
  return all;
}
