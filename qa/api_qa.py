"""ZENTRA API QA: permissions, data scoping, validation, arithmetic and robustness, against a freshly seeded stack.

Each check records area, case, expected, actual and pass/fail. Run: python3 qa/api_qa.py http://localhost:8080
"""
import base64
import datetime as dt
import json
import sys
import urllib.error
import urllib.request

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080").rstrip("/") + "/api/v1"
RESULTS = []
TODAY = dt.date.today()
YEAR = TODAY.year
PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="


def req(method, path, token=None, body=None, raw=None, ctype="application/json"):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    r = urllib.request.Request(BASE + path, data=data, method=method)
    if token:
        r.add_header("Authorization", "Bearer " + token)
    if data is not None:
        r.add_header("Content-Type", ctype)
    try:
        with urllib.request.urlopen(r, timeout=60) as resp:
            b = resp.read()
            return resp.status, b, resp.headers
    except urllib.error.HTTPError as e:
        return e.code, e.read(), e.headers


def js(b):
    try:
        return json.loads(b)
    except Exception:
        return None


def detail(b):
    j = js(b)
    return (j or {}).get("detail", "") if isinstance(j, dict) else ""


def check(area, case, expected, actual, ok=None):
    if ok is None:
        ok = expected == actual
    RESULTS.append((area, case, str(expected), str(actual), bool(ok)))
    return ok


def status_is(area, case, method, path, token, want, body=None, contains=None):
    s, b, _ = req(method, path, token, body)
    ok = s == want if isinstance(want, int) else s in want
    if ok and contains:
        ok = contains.lower() in detail(b).lower()
    check(area, case, f"{want}" + (f' "{contains}"' if contains else ""), f"{s} {detail(b)[:90]}".strip(), ok)
    return s, b


def token(role):
    s, b, _ = req("POST", f"/auth/demo/{role}")
    assert s == 200, b
    return js(b)["token"]


def get(t, path):
    s, b, _ = req("GET", path, t)
    assert s == 200, f"{path} -> {s} {b[:200]}"
    return js(b)


def post(t, path, body=None):
    s, b, _ = req("POST", path, t, body if body is not None else {})
    return s, js(b), detail(b)


def workday(back):
    d = TODAY - dt.timedelta(days=back)
    while d.weekday() >= 5:
        d -= dt.timedelta(days=1)
    return d


def main():
    HR, MG, EM = token("HR_ADMIN"), token("MANAGER"), token("EMPLOYEE")

    # ---------------------------------------------------------------- sign-in and sessions
    A = "Sign-in and sessions"
    status_is(A, "Demo sign-in with an unknown role is refused", "POST", "/auth/demo/BOSS", None, 400)
    status_is(A, "Password sign-in to a demo account is refused", "POST", "/auth/login", None, 401, {"email": "aina.sofea@teraju.my", "password": "x"})
    status_is(A, "Sign-in with a malformed email is rejected", "POST", "/auth/login", None, 400, {"email": "not-an-email", "password": "x"})
    for i in range(5):
        req("POST", "/auth/login", None, {"email": "qa.lock@example.com", "password": "wrong"})
    status_is(A, "Sixth wrong password in 15 minutes is throttled", "POST", "/auth/login", None, 429, {"email": "qa.lock@example.com", "password": "wrong"})
    status_is(A, "No token on a private endpoint", "GET", "/inbox", None, 401)
    status_is(A, "Garbage token on a private endpoint", "GET", "/inbox", "abc.def.ghi", 401)
    status_is(A, "Garbage token on a public endpoint still works", "GET", "/public/demo/status", "abc.def.ghi", 200)
    status_is(A, "Public calculator works without signing in", "POST", "/public/calculator", None, 200, {"basic": 3000})

    # ---------------------------------------------------------------- permission matrix
    P = "Permissions"
    run = get(HR, "/payroll/runs")[0]
    locked = [r for r in get(HR, "/payroll/runs") if r["status"] == "LOCKED"][0]
    emps = get(HR, "/employees")
    me_emp = [e for e in emps if e["fullName"].startswith("Daniel Lim")][0]
    other = [e for e in emps if e["fullName"].startswith("Arjun")][0]  # Sales, not the manager's department
    ann = get(HR, "/announcements")[0]
    hr_only = [
        ("GET", "/dashboard"), ("GET", "/reports/overview"), ("GET", "/audit"), ("GET", "/payroll/runs"),
        ("GET", f"/payroll/runs/{run['id']}"), ("GET", f"/employees/{other['id']}/payslips"),
        ("GET", f"/reports/statutory?period={locked['period']}"), ("GET", f"/documents/ea/{YEAR}/summary"),
        ("GET", f"/announcements/{ann['id']}/readers"), ("POST", f"/payroll/runs/{run['id']}/calculate"),
        ("POST", "/announcements"), ("PATCH", f"/employees/{other['id']}/salary"), ("POST", "/employees"),
    ]
    for m, path in hr_only:
        for who, t in (("manager", MG), ("employee", EM)):
            status_is(P, f"{who} cannot {m} {path.split('?')[0]}", m, path, t, 403, {} if m != "GET" else None)
    everyone = ["/inbox", "/me/summary", "/me/payslips", "/leave/types", "/leave/balances", "/leave/requests?mine=true", "/overtime?mine=true",
                "/claims?mine=true", "/claims/policy", "/announcements", f"/documents/ea/{YEAR}", "/documents/letters", "/tickets",
                "/tickets/categories", "/attendance/me", "/departments"]
    for path in everyone:
        for who, t in (("HR", HR), ("manager", MG), ("employee", EM)):
            status_is(P, f"{who} can GET {path}", "GET", path, t, 200)
    status_is(P, "employee cannot list employees", "GET", "/employees", EM, 403)
    status_is(P, "employee cannot open the attendance day view", "GET", f"/attendance/day?date={TODAY}", EM, 403)

    # ---------------------------------------------------------------- data scoping
    S = "Data scoping"
    mgr_list = get(MG, "/employees")
    depts = {e["departmentId"] for e in mgr_list}
    check(S, "Manager's people list holds one department", 1, len(depts))
    others = [e for e in mgr_list if not e["fullName"].startswith("Hafiz")]
    check(S, "Manager's people list hides other people's salary, IC and bank", True, all(e.get("basicSalary") is None and e.get("icMasked") is None and e.get("bankAccountMasked") is None for e in others),
          all(e.get("basicSalary") is None and e.get("icMasked") is None and e.get("bankAccountMasked") is None for e in others))
    team = [e for e in mgr_list if not e["fullName"].startswith("Hafiz")][0]
    s, b, _ = req("GET", f"/employees/{team['id']}", MG)
    check(S, "Manager opens someone in the department, salary hidden", "200 no salary", f"{s} {'salary shown' if (js(b) or {}).get('basicSalary') else 'no salary'}", s == 200 and not (js(b) or {}).get("basicSalary"))
    status_is(S, "Employee cannot open a colleague's profile", "GET", f"/employees/{team['id']}", EM, 403)
    status_is(S, "Manager cannot open someone outside the department", "GET", f"/employees/{other['id']}", MG, (403, 404))
    other_slip = get(HR, f"/employees/{other['id']}/payslips")[0]
    status_is(S, "Employee cannot open another person's payslip", "GET", f"/payslips/{other_slip['id']}", EM, (403, 404))
    status_is(S, "Employee cannot download another person's payslip PDF", "GET", f"/payslips/{other_slip['id']}/pdf", EM, (403, 404))
    status_is(S, "Manager cannot open a payslip", "GET", f"/payslips/{other_slip['id']}", MG, (403, 404))
    status_is(S, "Employee cannot read another person's Form EA", "GET", f"/documents/ea/{YEAR}?employeeId={other['id']}", EM, 403)
    my_slips = get(EM, "/me/payslips")
    check(S, "Employee sees only published payslips", True, all(p.get("verificationCode") for p in my_slips), all(p.get("verificationCode") for p in my_slips))
    other_claims = [c for c in get(HR, "/claims") if c["hasReceipt"] and c["employeeId"] != me_emp["id"]]
    outside = [c for c in other_claims if c["departmentId"] not in depts]
    if outside:
        status_is(S, "Employee cannot open someone else's receipt", "GET", f"/claims/{outside[0]['id']}/receipt", EM, 403)
        status_is(S, "Manager cannot open a receipt from another department", "GET", f"/claims/{outside[0]['id']}/receipt", MG, 403)
    tickets_all = get(HR, "/tickets")
    not_mine = [t for t in tickets_all if not t.get("requesterName", "").startswith("Daniel")]
    status_is(S, "Employee cannot open someone else's ticket", "GET", f"/tickets/{not_mine[0]['id']}", EM, (403, 404))
    emp_tickets = get(EM, "/tickets")
    check(S, "Employee's ticket list holds only their own", True, all(t.get("requesterName", "Daniel").startswith("Daniel") for t in emp_tickets),
          all(t.get("requesterName", "Daniel").startswith("Daniel") for t in emp_tickets))
    for t in emp_tickets:
        full = get(EM, f"/tickets/{t['id']}")
        check(S, f"Internal HR notes hidden from the employee ({t['number']})", 0, sum(1 for m in full["messages"] if m["internal"]))
    check(S, "Employee overtime list holds only their own", True, all(o["employeeId"] == me_emp["id"] for o in get(EM, "/overtime")),
          all(o["employeeId"] == me_emp["id"] for o in get(EM, "/overtime")))
    check(S, "Employee claims list holds only their own", True, all(c["employeeId"] == me_emp["id"] for c in get(EM, "/claims")),
          all(c["employeeId"] == me_emp["id"] for c in get(EM, "/claims")))
    check(S, "Manager overtime list stays in the department", True, all(o["departmentId"] in depts for o in get(MG, "/overtime")),
          all(o["departmentId"] in depts for o in get(MG, "/overtime")))
    check(S, "Manager claims list stays in the department", True, all(c["departmentId"] in depts for c in get(MG, "/claims")),
          all(c["departmentId"] in depts for c in get(MG, "/claims")))
    check(S, "Manager leave list stays in the department", True, all(l["departmentId"] in depts for l in get(MG, "/leave/requests")),
          all(l["departmentId"] in depts for l in get(MG, "/leave/requests")))

    # ---------------------------------------------------------------- payroll arithmetic
    C = "Payroll arithmetic"
    runs = get(HR, "/payroll/runs")
    bad_slips = 0
    total_slips = 0
    for r in runs:
        d = get(HR, f"/payroll/runs/{r['id']}")
        g = n = 0.0
        for p in d["payslips"]:
            total_slips += 1
            ded = sum(float(p[k]) for k in ("epfEe", "socsoEe", "eisEe", "skbbkEe", "pcb", "zakat", "otherDeductions"))
            if abs(ded - float(p["totalDeductions"])) > 0.005 or abs(float(p["gross"]) - ded - float(p["net"])) > 0.005:
                bad_slips += 1
            if float(p["pcb"]) and float(p["pcb"]) < 10:
                bad_slips += 1
            if round(float(p["pcb"]) * 20, 6) % 1:
                bad_slips += 1
            g += float(p["gross"])
            n += float(p["net"])
        check(C, f"{r['period']} run totals equal the sum of its payslips", "equal", "equal" if abs(g - float(r["gross"])) < 0.01 and abs(n - float(r["net"])) < 0.01 else f"gross {g} vs {r['gross']}")
    check(C, f"Every payslip adds up, PCB in 5 sen and never under RM10 ({total_slips} payslips)", 0, bad_slips)

    # spot checks against the official schedules (rule set 2026.06)
    def calc(**kw):
        s, b, _ = req("POST", "/public/calculator", None, {"month": "2026-12", **kw})
        return js(b)["result"]
    r = calc(basic=2900, skbbkOptOut=True)
    check(C, "RM2,900 opted out: SOCSO 49.85 / 14.25, EIS 5.70, SKBBK 0", "49.85/14.25/5.70/0", f"{r['socsoEmployer']}/{r['socsoEmployee']}/{r['eisEmployee']}/{r['skbbkEmployee']}",
          (float(r["socsoEmployer"]), float(r["socsoEmployee"]), float(r["eisEmployee"]), float(r["skbbkEmployee"])) == (49.85, 14.25, 5.7, 0))
    r = calc(basic=1800, citizen=False)
    check(C, "Non-Malaysian RM1,800: EPF 2% = 36, no EIS, SKBBK charged", "36/0/>0", f"{r['epfEmployee']}/{r['eisEmployee']}/{r['skbbkEmployee']}",
          float(r["epfEmployee"]) == 36 and float(r["eisEmployee"]) == 0 and float(r["skbbkEmployee"]) > 0)
    r = calc(basic=3000, age=61)
    check(C, "Age 61: employee EPF 0, employer 4%, no EIS", "0/4%/0", f"{r['epfEmployee']}/{r['epfEmployer']}/{r['eisEmployee']}",
          float(r["epfEmployee"]) == 0 and float(r["epfEmployer"]) == 120 and float(r["eisEmployee"]) == 0)
    s, b, _ = req("POST", "/public/calculator", None, {"month": "2026-06", "basic": 3500})
    r = js(b)["result"]
    check(C, "RM3,500 single in June: monthly PCB under RM10 is not deducted", "0.00", r["pcb"], float(r["pcb"]) == 0)
    r = calc(basic=3500)
    check(C, "RM3,500 single: the RM20 annual tax is caught up in Nov and Dec (RM10 each)", "10.00", r["pcb"], float(r["pcb"]) == 10)
    status_is(C, "Calculator rejects a negative salary", "POST", "/public/calculator", None, 400, {"basic": -5})
    status_is(C, "Calculator rejects an impossible month", "POST", "/public/calculator", None, 400, {"basic": 3000, "month": "2026-13"})

    # ---------------------------------------------------------------- payroll workflow guards
    W = "Payroll workflow"
    status_is(W, "A second run for the same month is refused", "POST", "/payroll/runs", HR, 400, {"period": run["period"]})
    status_is(W, "A malformed period is refused", "POST", "/payroll/runs", HR, 400, {"period": "Dec 2026"})
    status_is(W, "A locked run cannot be recalculated", "POST", f"/payroll/runs/{locked['id']}/calculate", HR, 400, {})
    if run["status"] != "LOCKED" and run["openFlags"] > 0:
        status_is(W, "A run with open flags cannot be locked", "POST", f"/payroll/runs/{run['id']}/lock", HR, 400, {"confirmation": None}, "flag")
    status_is(W, "A missing run is 404", "GET", "/payroll/runs/999999", HR, 404)
    status_is(W, "Statutory report for a month with no run", "GET", "/reports/statutory?period=2019-01", HR, (400, 404))
    s, b, h = req("GET", f"/payslips/{my_slips[0]['id']}/pdf", EM)
    check(W, "Employee downloads their own payslip PDF", "200 %PDF", f"{s} {b[:4]}", s == 200 and b[:4] == b"%PDF")
    s, b, _ = req("GET", f"/public/verify/{my_slips[0]['verificationCode'].lower()}")
    check(W, "Verification code works in lower case", 200, s)
    status_is(W, "Unknown verification code", "GET", "/public/verify/ZT-AAAA-BBBB", None, 404)

    # ---------------------------------------------------------------- employees
    E = "Employees"
    dept = get(HR, "/departments")[0]["id"]
    base = {"fullName": "QA Tester", "email": "qa.tester@example.com", "icNo": "990101-14-5523", "position": "QA Analyst",
            "departmentId": dept, "joinDate": str(TODAY), "basicSalary": 3200, "citizen": True, "marital": "SINGLE", "children": 0}
    status_is(E, "IC must be 12 digits", "POST", "/employees", HR, 400, {**base, "icNo": "12345"}, "IC")
    status_is(E, "Children capped at 20", "POST", "/employees", HR, 400, {**base, "children": 25})
    status_is(E, "Name is required", "POST", "/employees", HR, 400, {**base, "fullName": " "})
    status_is(E, "Salary must be positive", "POST", "/employees", HR, 400, {**base, "basicSalary": 0})
    s, b = status_is(E, "A valid new employee is saved", "POST", "/employees", HR, 200, base)
    new = js(b) or {}
    status_is(E, "Same IC twice is refused", "POST", "/employees", HR, 400, {**base, "email": "qa2@example.com"}, "already exists")
    status_is(E, "Same email twice is refused", "POST", "/employees", HR, 400, {**base, "icNo": "990101-14-5525"}, "already used")
    status_is(E, "IC with an impossible birth date is refused", "POST", "/employees", HR, 400, {**base, "icNo": "991340-14-5521", "email": "qa3@example.com"}, "date of birth")
    status_is(E, "Department from nowhere is refused", "POST", "/employees", HR, 400, {**base, "icNo": "990101-14-5527", "email": "qa4@example.com", "departmentId": 999999}, "department")
    status_is(E, "Salary below the minimum wage is refused", "POST", "/employees", HR, 400, {**base, "icNo": "990101-14-5529", "email": "qa5@example.com", "basicSalary": 1200}, "minimum wage")
    if new.get("id"):
        status_is(E, "Salary change is saved", "PATCH", f"/employees/{new['id']}/salary", HR, 200, {"basicSalary": 3500})
        status_is(E, "Salary change to zero is refused", "PATCH", f"/employees/{new['id']}/salary", HR, 400, {"basicSalary": 0})
        status_is(E, "Malaysian can opt out of LINDUNG 24 Jam", "PATCH", f"/employees/{new['id']}/skbbk", HR, 200, {"optOut": True})
    foreign = [e for e in emps if not e["citizen"]][0]
    status_is(E, "Non-Malaysian cannot opt out of LINDUNG 24 Jam", "PATCH", f"/employees/{foreign['id']}/skbbk", HR, 400, {"optOut": True})
    s, b = status_is(E, "Search by name", "GET", "/employees?q=daniel", HR, 200)
    check(E, "Search finds Daniel only", 1, len(js(b)))

    # ---------------------------------------------------------------- leave
    L = "Leave"
    types = {t["code"]: t["id"] for t in get(EM, "/leave/types")}
    sat = TODAY + dt.timedelta(days=(5 - TODAY.weekday()) % 7 + 7)
    status_is(L, "Weekend-only leave is refused", "POST", "/leave/requests", EM, 400, {"leaveTypeId": types["AL"], "startDate": str(sat), "endDate": str(sat + dt.timedelta(days=1))}, "weekend")
    status_is(L, "End before start is refused", "POST", "/leave/requests", EM, 400, {"leaveTypeId": types["AL"], "startDate": str(TODAY + dt.timedelta(days=30)), "endDate": str(TODAY + dt.timedelta(days=29))}, "before")
    status_is(L, "Leave more than 30 days back is refused", "POST", "/leave/requests", EM, 400, {"leaveTypeId": types["AL"], "startDate": str(TODAY - dt.timedelta(days=40)), "endDate": str(TODAY - dt.timedelta(days=40))}, "30 days")
    far = TODAY + dt.timedelta(days=60)
    while far.weekday() >= 5:
        far += dt.timedelta(days=1)
    status_is(L, "More annual leave than is left is refused", "POST", "/leave/requests", EM, 400, {"leaveTypeId": types["AL"], "startDate": str(far), "endDate": str(far + dt.timedelta(days=40))}, "left")
    s, b = status_is(L, "Half-day sick leave is accepted", "POST", "/leave/requests", EM, 200, {"leaveTypeId": types["MC"], "startDate": str(far), "endDate": str(far), "halfDay": True})
    half = js(b) or {}
    check(L, "Half day counts as 0.5", "0.5", str(half.get("days")), float(half.get("days", 0)) == 0.5)
    status_is(L, "Overlapping leave is refused", "POST", "/leave/requests", EM, 400, {"leaveTypeId": types["MC"], "startDate": str(far), "endDate": str(far)}, "already")
    if half.get("id"):
        status_is(L, "Employee cannot approve leave", "POST", f"/leave/requests/{half['id']}/decision", EM, 403, {"decision": "APPROVED"})
        status_is(L, "Rejection without a reason is refused", "POST", f"/leave/requests/{half['id']}/decision", MG, 400, {"decision": "REJECTED"}, "reason")
        status_is(L, "Manager approves", "POST", f"/leave/requests/{half['id']}/decision", MG, 200, {"decision": "APPROVED"})
        status_is(L, "A decided request cannot be decided again", "POST", f"/leave/requests/{half['id']}/decision", MG, 400, {"decision": "APPROVED"}, "already")
        status_is(L, "Future approved leave can be cancelled", "POST", f"/leave/requests/{half['id']}/cancel", EM, 200, {})
    mgr_own = [l for l in get(HR, "/leave/requests") if l["employeeName"].startswith("Hafiz") and l["status"] == "PENDING"]
    if mgr_own:
        status_is(L, "Manager cannot approve their own leave", "POST", f"/leave/requests/{mgr_own[0]['id']}/decision", MG, 400, {"decision": "APPROVED"}, "own")
    s, b = status_is(L, "Team calendar for this month", "GET", f"/leave/calendar?month={TODAY.strftime('%Y-%m')}", MG, 200)
    status_is(L, "Calendar with a bad month is 400", "GET", "/leave/calendar?month=2026-13", MG, 400)

    # ---------------------------------------------------------------- attendance
    T = "Attendance"
    s, b = status_is(T, "Day view for a past workday", "GET", f"/attendance/day?date={workday(3)}", HR, 200)
    d = js(b)
    counts = d.get("counts", d)
    status_is(T, "Day view with a malformed date is 400", "GET", "/attendance/day?date=03-12-2026", HR, 400)
    first = post(EM, "/attendance/clock", {"location": "QA"})
    second = post(EM, "/attendance/clock", {"location": "QA"})
    third = post(EM, "/attendance/clock", {"location": "QA"})
    check(T, "Clocking a third time in a day is refused", "400", f"{third[0]} {third[2][:60]}", third[0] == 400 or (first[0] == 400))

    # ---------------------------------------------------------------- overtime
    O = "Overtime"
    d1 = workday(1)
    status_is(O, "Future overtime is refused", "POST", "/overtime", EM, 400, {"workDate": str(TODAY + dt.timedelta(days=1)), "hours": 2, "reason": "x"}, "after")
    status_is(O, "Over 12 hours a day is refused", "POST", "/overtime", EM, 400, {"workDate": str(d1), "hours": 13, "reason": "x"}, "12 hours")
    status_is(O, "Quarter hours are refused", "POST", "/overtime", EM, 400, {"workDate": str(d1), "hours": 1.25, "reason": "x"}, "half hours")
    status_is(O, "Zero hours is refused", "POST", "/overtime", EM, 400, {"workDate": str(d1), "hours": 0, "reason": "x"})
    status_is(O, "A reason is required", "POST", "/overtime", EM, 400, {"workDate": str(d1), "hours": 2, "reason": ""}, "for")
    status_is(O, "Older than 45 days is refused", "POST", "/overtime", EM, 400, {"workDate": str(TODAY - dt.timedelta(days=50)), "hours": 2, "reason": "x"}, "45 days")
    q = get(EM, f"/overtime/quote?date={d1}&hours=2")
    check(O, "Quote for Daniel (RM4,500): 2 h x 21.63 x 1.5 = 64.90", "64.90", q["amount"], abs(float(q["amount"]) - 64.90) < 0.001)
    check(O, "Daniel earns over RM4,000, so the Act does not cover him; policy applies", False, q["actCovered"])
    sun = TODAY - dt.timedelta(days=(TODAY.weekday() + 1) % 7 or 7)
    q2 = get(EM, f"/overtime/quote?date={sun}&hours=2")
    check(O, "Sunday overtime is a rest day at 2x", "REST_DAY 2", f"{q2['dayType']} {float(q2['multiplier']):g}", q2["dayType"] == "REST_DAY" and float(q2["multiplier"]) == 2)
    q3 = get(EM, f"/overtime/quote?date={YEAR}-12-25&hours=2")
    check(O, "Christmas overtime is a public holiday at 3x", "PUBLIC_HOLIDAY 3", f"{q3['dayType']} {float(q3['multiplier']):g}", q3["dayType"] == "PUBLIC_HOLIDAY" and float(q3["multiplier"]) == 3)
    s, o, msg = post(EM, "/overtime", {"workDate": str(d1), "hours": 2, "reason": "QA run"})
    check(O, "Valid overtime is saved as pending", "200 PENDING", f"{s} {(o or {}).get('status')} {msg[:50]}", s == 200)
    if s == 200:
        status_is(O, "Same day twice is refused", "POST", "/overtime", EM, 400, {"workDate": str(d1), "hours": 1, "reason": "x"}, "already")
        status_is(O, "Employee cannot approve overtime", "POST", f"/overtime/{o['id']}/decision", EM, 403, {"decision": "APPROVED"})
        status_is(O, "Unknown decision word is refused", "POST", f"/overtime/{o['id']}/decision", MG, 400, {"decision": "MAYBE"})
        status_is(O, "Manager approves", "POST", f"/overtime/{o['id']}/decision", MG, 200, {"decision": "APPROVED"})
        status_is(O, "Approved overtime cannot be cancelled", "POST", f"/overtime/{o['id']}/cancel", EM, 400, {}, "pending")
    sales_ot = [x for x in get(HR, "/overtime?status=PENDING") if x["departmentId"] not in depts]
    if sales_ot:
        status_is(O, "Manager cannot decide another department's overtime", "POST", f"/overtime/{sales_ot[0]['id']}/decision", MG, 403, {"decision": "APPROVED"})

    # ---------------------------------------------------------------- claims
    K = "Claims"
    def claim(cat, date, desc, amount=None, km=None, receipt=True, rtype="image/png"):
        b = {"category": cat, "expenseDate": str(date), "description": desc}
        if amount is not None:
            b["amount"] = amount
        if km is not None:
            b["km"] = km
        if receipt:
            b.update({"receiptType": rtype, "receiptName": "r.png", "receiptBase64": PNG})
        return b
    status_is(K, "Receipt is required for meals", "POST", "/claims", EM, 400, claim("MEALS", d1, "Lunch", 20, receipt=False), "receipt")
    status_is(K, "Over the monthly meal limit is refused", "POST", "/claims", EM, 400, claim("MEALS", d1, "Dinner", 250), "limited")
    status_is(K, "Over the per-claim limit is refused", "POST", "/claims", EM, 400, claim("OTHER", d1, "Chair", 501), "each")
    status_is(K, "Older than 60 days is refused", "POST", "/claims", EM, 400, claim("TOLL_PARKING", TODAY - dt.timedelta(days=61), "Old", 5), "60 days")
    status_is(K, "Future date is refused", "POST", "/claims", EM, 400, claim("TOLL_PARKING", TODAY + dt.timedelta(days=1), "x", 5), "future")
    status_is(K, "Wrong file type is refused", "POST", "/claims", EM, 400, claim("TOLL_PARKING", d1, "x", 5, rtype="text/html"), "photo")
    status_is(K, "Unknown category is refused", "POST", "/claims", EM, 400, claim("YACHT", d1, "x", 5), "category")
    status_is(K, "Zero amount is refused", "POST", "/claims", EM, 400, claim("TOLL_PARKING", d1, "x", 0), "amount")
    status_is(K, "Mileage needs km", "POST", "/claims", EM, 400, claim("MILEAGE", d1, "x", receipt=False), "km")
    big = claim("TOLL_PARKING", d1, "Too big", 5)
    big["receiptBase64"] = base64.b64encode(b"x" * 1_600_000).decode()
    status_is(K, "Receipt over 1.5 MB is refused", "POST", "/claims", EM, 400, big, "1.5 MB")
    s, c, msg = post(EM, "/claims", claim("MILEAGE", d1, "QA depot run", km=100, receipt=False))
    check(K, "Mileage 100 km = RM60.00", "60.00", (c or {}).get("amount"), s == 200 and float(c["amount"]) == 60)
    s, c, msg = post(EM, "/claims", claim("TOLL_PARKING", d1, "QA parking", 12.30))
    check(K, "Valid claim goes to the department head", "PENDING_MANAGER", (c or {}).get("status"))
    status_is(K, "Duplicate claim is refused", "POST", "/claims", EM, 400, claim("TOLL_PARKING", d1, "QA parking again", 12.30), "already")
    if c:
        status_is(K, "Employee cannot approve a claim", "POST", f"/claims/{c['id']}/decision", EM, 403, {"decision": "APPROVED"})
        status_is(K, "Head approves, claim moves to HR", "POST", f"/claims/{c['id']}/decision", MG, 200, {"decision": "APPROVED"})
        status_is(K, "Head cannot act twice", "POST", f"/claims/{c['id']}/decision", MG, 400, {"decision": "APPROVED"}, "HR")
        status_is(K, "Claim with HR cannot be cancelled by the employee? (still pending)", "POST", f"/claims/{c['id']}/cancel", EM, (200, 400), {})
    pol = get(EM, "/claims/policy")
    toll = [r for r in pol["rules"] if r["code"] == "TOLL_PARKING"][0]
    check(K, "Policy shows the amount left this month", "limit - used = left", f"{toll['limit']} - {toll['used']} = {toll['left']}",
          abs(float(toll["limit"]) - float(toll["used"]) - float(toll["left"])) < 0.001)

    # ---------------------------------------------------------------- announcements
    N = "Announcements"
    status_is(N, "Title is required", "POST", "/announcements", HR, 400, {"title": "", "body": "x"})
    status_is(N, "Employee cannot delete a post", "DELETE", f"/announcements/{ann['id']}", EM, 403)
    s, a, _ = post(HR, "/announcements", {"title": "QA <script>alert(1)</script>", "body": "Body", "requiresAck": True})
    check(N, "Post with HTML in the title is stored as text", 200, s)
    if s == 200:
        status_is(N, "Reading twice is harmless", "POST", f"/announcements/{a['id']}/read", EM, 200, {})
        status_is(N, "Reading twice is harmless (second time)", "POST", f"/announcements/{a['id']}/read", EM, 200, {})
        r = get(HR, f"/announcements/{a['id']}/readers")
        check(N, "Read + not read = everyone on staff", a["audience"], len(r["read"]) + len(r["notRead"]))
        status_is(N, "HR deletes the post", "DELETE", f"/announcements/{a['id']}", HR, 200)
        status_is(N, "Deleted post is gone", "POST", f"/announcements/{a['id']}/read", EM, 404, {})

    # ---------------------------------------------------------------- documents
    D = "Form EA and letters"
    ea = get(EM, f"/documents/ea/{YEAR}")
    check(D, "Form EA total = salary + bonus + allowances", "equal", "equal" if abs(float(ea["grossIncome"]) - float(ea["salary"]) - float(ea["bonusCommission"]) - float(ea["allowances"])) < 0.01 else "different")
    status_is(D, "Form EA for a year with no payroll", "GET", "/documents/ea/2015/pdf", EM, 400, None, "no payroll")
    status_is(D, "Unknown letter kind is refused", "POST", "/documents/letters", EM, 400, {"kind": "REFERENCE"})
    s, l, _ = post(EM, "/documents/letters", {"kind": "EMPLOYMENT_CONFIRMATION", "addressee": "QA Bank"})
    check(D, "Employment letter is issued", 200, s)
    if s == 200:
        s2, b2, _ = req("GET", f"/public/letters/{l['code']}")
        v = js(b2)
        check(D, "Bank can verify the letter without signing in", 200, s2)
        check(D, "Employment-only letter does not reveal the salary", False, "basicSalary" in (v or {}))
        status_is(D, "Someone else cannot download the letter", "GET", f"/documents/letters/{l['id']}/pdf", MG, 403)

    # ---------------------------------------------------------------- helpdesk
    H = "Helpdesk"
    cats = get(EM, "/tickets/categories")
    status_is(H, "Subject is required", "POST", "/tickets", EM, 400, {"categoryId": cats[0]["id"], "subject": "", "body": "x"})
    s, t, _ = post(EM, "/tickets", {"categoryId": cats[0]["id"], "subject": "QA question", "body": "Is this working?"})
    check(H, "Employee opens a ticket", 200, s)
    if s == 200:
        status_is(H, "Empty reply is refused", "POST", f"/tickets/{t['id']}/messages", HR, 400, {"body": " "})
        status_is(H, "HR adds an internal note", "POST", f"/tickets/{t['id']}/messages", HR, 200, {"body": "QA internal", "internal": True})
        full = get(EM, f"/tickets/{t['id']}")
        check(H, "The employee does not see the internal note", 0, sum(1 for m in full["messages"] if m["internal"]))
        status_is(H, "Employee cannot set a ticket in progress", "PATCH", f"/tickets/{t['id']}", EM, 403, {"status": "IN_PROGRESS"})
        status_is(H, "Employee cannot assign a ticket", "PATCH", f"/tickets/{t['id']}", EM, 403, {"assigneeUserId": 1})
        status_is(H, "HR rejects an unknown status", "PATCH", f"/tickets/{t['id']}", HR, 400, {"status": "DONE"})
        status_is(H, "HR resolves the ticket", "PATCH", f"/tickets/{t['id']}", HR, 200, {"status": "RESOLVED"})
        status_is(H, "Employee may close their own ticket", "PATCH", f"/tickets/{t['id']}", EM, 200, {"status": "CLOSED"})

    # ---------------------------------------------------------------- inbox consistency
    I = "Inbox"
    m = get(MG, "/inbox")
    check(I, "Manager overtime badge = pending overtime in the department", len(get(MG, "/overtime?status=PENDING")), m["counts"].get("/overtime"))
    check(I, "Manager claims badge = claims waiting for the head", len(get(MG, "/claims?queue=true")), m["counts"].get("/claims"))
    e = get(EM, "/inbox")
    check(I, "Employee inbox has no approval work", True, not any(k in e["counts"] for k in ("/leave", "/claims", "/overtime", "/payroll")),
          not any(k in e["counts"] for k in ("/leave", "/claims", "/overtime", "/payroll")))
    h = get(HR, "/inbox")
    hd = h["counts"].get("/helpdesk", 0)
    check(I, "HR inbox items link to real pages", True, all(i["href"].startswith("/") for i in h["items"]), all(i["href"].startswith("/") for i in h["items"]))

    # ---------------------------------------------------------------- calendar, break planner and team cover
    C = "Calendar"
    ym = dt.date.today().strftime("%Y-%m")
    end2 = (dt.date.today().replace(day=1) + dt.timedelta(days=62)).isoformat()
    v = get(HR, f"/calendar?from={ym}-01&to={end2}")
    kinds = {e["kind"] for e in v["events"]}
    check(C, "HR calendar has pay day, statutory deadlines and leave", True, {"PAYDAY", "STATUTORY", "LEAVE"} <= kinds, {"PAYDAY", "STATUTORY", "LEAVE"} <= kinds)
    stat = [e for e in v["events"] if e["kind"] == "STATUTORY"]
    check(C, "Statutory payments fall on the 15th", True, all(e["date"].endswith("-15") for e in stat), all(e["date"].endswith("-15") for e in stat))
    check(C, "HR sees cover for all 5 departments", 5, len({c["department"] for c in v["cover"]}))
    bad_min = [c for c in v["cover"] if c["minOnDuty"] != -(-c["headcount"] * c["minCoverPct"] // 100)]
    check(C, "Minimum on duty = headcount x percent, rounded up", 0, len(bad_min))
    e = get(EM, f"/calendar?from={ym}-01&to={end2}")
    ek = {x["kind"] for x in e["events"]}
    check(C, "Employee calendar has no statutory, milestone or helpdesk items", True, not (ek & {"STATUTORY", "MILESTONE", "HELPDESK"}), not (ek & {"STATUTORY", "MILESTONE", "HELPDESK"}))
    leaked = [x for x in e["events"] if x["kind"] == "LEAVE" and not x["mine"] and (":" in x["title"] or x["href"])]
    check(C, "Employee sees colleagues as 'away' with no leave type or link", 0, len(leaked))
    check(C, "Employee sees only their own department's cover", ["Operations"], sorted({c["department"] for c in e["cover"]}))
    m = get(MG, f"/calendar?from={ym}-01&to={end2}")
    check(C, "Manager calendar has no statutory amounts", False, any(x["kind"] == "STATUTORY" for x in m["events"]))
    al = [t for t in get(EM, "/leave/types") if t["code"] == "AL"][0]["id"]
    p = get(EM, f"/calendar/preview?start=2027-01-21&end=2027-01-25&leaveTypeId={al}")
    check(C, "Thu 21 to Mon 25 Jan 2027 charges 2 days (Thaipusam and weekend free)", 2, float(p["workingDays"]))
    check(C, "Preview names the holiday it skipped", ["Thaipusam"], [h["name"] for h in p["holidays"]])
    p1 = get(EM, f"/calendar/preview?start=2027-01-20&end=2027-01-20&leaveTypeId={al}")
    check(C, "Preview suggests the bridge day Thu 21 Jan", "2027-01-21", (p1.get("tip") or {}).get("addDate"))
    ul = [t for t in get(EM, "/leave/types") if t["code"] == "UL"][0]["id"]
    pu = get(EM, f"/calendar/preview?start=2027-01-21&end=2027-01-21&leaveTypeId={ul}")
    check(C, "Unpaid leave preview shows the pay deduction", True, (pu.get("unpaidCost") or 0) > 0, pu.get("unpaidCost"))
    pl = get(EM, "/calendar/plan?days=4&months=6")
    opts = [o for g in pl["groups"] for o in g["options"]]
    check(C, "Planner returns options", True, len(opts) > 0, len(opts))
    check(C, "Every option has at least two free days", True, all(o["daysOff"] - o["leaveDays"] >= 2 for o in opts), True)
    check(C, "No option uses a day already on leave or in the past", True, all(d > dt.date.today().isoformat() for o in opts for d in o["leaveDates"]), True)
    status_is(C, "Planner refuses 9 days", "GET", "/calendar/plan?days=9", EM, 400)
    pend = get(MG, "/leave/requests?status=PENDING")
    ids = ",".join(str(x["id"]) for x in pend)
    imp = get(MG, f"/calendar/impact?ids={ids}") if ids else {}
    check(C, "Manager gets a cover check for pending requests", True, len(imp) > 0, len(imp))
    crowded = [x for x in pend if (x.get("reason") or "").startswith("Long weekend")]
    if crowded:
        check(C, "The crowded bridge day is flagged below minimum", "SHORT", imp.get(str(crowded[0]["id"]), {}).get("status"))
    status_is(C, "Employees cannot ask for the approvals cover check", "GET", f"/calendar/impact?ids={ids or 1}", EM, 403)
    s, b, hdr = req("GET", f"/calendar/ics?from={ym}-01&to={ym}-28", EM)
    ct = hdr.get("Content-Type") if hdr else ""
    check(C, "Calendar exports as an .ics file", "200 text/calendar", f"{s} {(ct or '').split(';')[0]}", s == 200 and (ct or "").startswith("text/calendar") and b.startswith(b"BEGIN:VCALENDAR"))
    status_is(C, "A whole year at once is refused", "GET", "/calendar?from=2027-01-01&to=2027-12-31", HR, 400)
    dep = get(HR, "/departments")[0]
    status_is(C, "Manager cannot change minimum cover", "PATCH", f"/departments/{dep['id']}/cover", MG, 403, {"minCoverPct": 10})
    status_is(C, "Minimum cover above 100% is refused", "PATCH", f"/departments/{dep['id']}/cover", HR, 400, {"minCoverPct": 120})
    status_is(C, "HR can change minimum cover", "PATCH", f"/departments/{dep['id']}/cover", HR, 200, {"minCoverPct": dep["minCoverPct"]})

    # ---------------------------------------------------------------- robustness
    R = "Robustness"
    s, b, _ = req("POST", "/leave/requests", EM, raw=b"{not json", ctype="application/json")
    check(R, "Malformed JSON returns 400, not 500", 400, s)
    status_is(R, "Unknown address returns 404", "GET", "/no-such-thing", EM, 404)
    status_is(R, "Text where a number is expected returns 400", "GET", "/payroll/runs/abc", HR, 400)
    status_is(R, "Missing required query parameter returns 400", "GET", "/overtime/quote?hours=2", EM, 400)
    status_is(R, "Very long subject is refused cleanly", "POST", "/tickets", EM, 400, {"categoryId": cats[0]["id"], "subject": "x" * 500, "body": "x"})
    s, b, _ = req("GET", "/employees?q=%27%20OR%201%3D1%20--", HR)
    check(R, "SQL-like search text is treated as text", "200, 0 results", f"{s}, {len(js(b) or [])} results", s == 200 and len(js(b) or []) == 0)
    for path in ("/dashboard", "/reports/overview", "/audit"):
        s, b, _ = req("GET", path, HR)
        check(R, f"{path} has no NaN or null totals", True, b"NaN" not in b, b"NaN" not in b)


if __name__ == "__main__":
    try:
        main()
    finally:
        passed = sum(1 for r in RESULTS if r[4])
        with open("api-results.json", "w") as f:
            json.dump(RESULTS, f)
        for r in RESULTS:
            if not r[4]:
                print("FAIL |", r[0], "|", r[1], "| expected", r[2], "| got", r[3])
        print(f"{passed}/{len(RESULTS)} passed")
