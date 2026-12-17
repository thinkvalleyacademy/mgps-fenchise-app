#!/usr/bin/env python3
"""Seed a self-contained demo school into a running MGPS deployment via its API.

Creates (only if the demo school doesn't exist yet):
  * "Mother's Goose Demo School" with its own tenant database
  * academic year, 4 pre-primary classes x 2 sections, subjects, departments, houses
  * staff, a TEACHER login linked to two classes, a PARENT login linked to two children
  * fee categories/structures, ~24 admitted students with fees, some payments
  * a second TEACHER login (Playgroup + Nursery); teachers mark the attendance
  * the built-in MGPS curriculum for every class and an uploaded PDF timetable per class
  * a week of attendance, a term exam with marks, announcements, public enquiries

The demo super admin must already exist (see seed_demo.sh, which inserts it).
Usage:  DEMO_PASSWORD_ADMIN=... DEMO_PASSWORD_TEACHER=... DEMO_PASSWORD_PARENT=... \
        DEMO_PASSWORD_SUPER=... python3 seed_demo.py
"""
import base64
import datetime as dt
import json
import os
import random
import sys
import time
import urllib.error
import urllib.request

BASE = os.environ.get("MGPS_BASE", "http://127.0.0.1:6090/api")
HOST = os.environ.get("MGPS_HOST", "mgpsfren.thinkvalleysoftwares.in")
PUBLIC_HOST = os.environ.get("MGPS_PUBLIC_HOST", "mothersgoose.in")

SUPER_EMAIL = "demo.superadmin@example.com"
ADMIN_EMAIL = "demo.admin@example.com"
TEACHER_EMAIL = "demo.teacher@example.com"
PARENT_EMAIL = "demo.parent@example.com"
PW = {k: os.environ[f"DEMO_PASSWORD_{k.upper()}"] for k in ("super", "admin", "teacher", "parent")}

SCHOOL_NAME = "Mother's Goose Demo School"
random.seed(2026)
_ip = 0


def call(method, path, body=None, token=None, host=HOST, ok=(200, 201)):
    """JSON request through Traefik. Each call uses its own fake client IP so
    the per-IP login/enquiry rate limits don't throttle the seeding run."""
    global _ip
    _ip += 1
    headers = {"Host": host, "Content-Type": "application/json",
               "CF-Connecting-IP": f"10.77.{_ip // 250}.{_ip % 250 + 1}"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body).encode() if body is not None else None
    for attempt in range(10):
        req = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                status, raw = r.status, r.read()
        except urllib.error.HTTPError as e:
            status, raw = e.code, e.read()
        if status not in (502, 503, 504):
            break
        time.sleep(6)  # backend restarting / Traefik health check catching up
    try:
        payload = json.loads(raw) if raw else None
    except ValueError:
        raise RuntimeError(f"{method} {path} -> {status}: non-JSON {raw[:200]!r}")
    if status not in ok:
        raise RuntimeError(f"{method} {path} -> {status}: {raw[:400]!r}")
    if isinstance(payload, dict) and "success" in payload and "data" in payload:
        return payload["data"]
    return payload


def login(email, password, school_code=None):
    body = {"email": email, "password": password}
    if school_code:
        body["schoolCode"] = school_code
    data = call("POST", "/auth/login", body)
    return data["accessToken"], data.get("profile") or {}


def try_login(email, password, school_code=None):
    try:
        return login(email, password, school_code)
    except RuntimeError:
        return None, None


def oid(obj, *prefer):
    """Id of a created object: the API names it classId, studentId, id, ..."""
    if isinstance(obj, list) and len(obj) == 1:   # e.g. fee structures: one per class
        obj = obj[0]
    for k in prefer + ("id",):
        if isinstance(obj, dict) and obj.get(k):
            return obj[k]
    raise KeyError(f"none of {prefer + ('id',)} in {list(obj)}")


def logo_data_url():
    """The school's real logo from the public site, as the data URL the
    onboarding form would upload."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..",
                        "mgps-public-frontend", "public", "mgps_logo.png")
    with open(path, "rb") as fh:
        return "data:image/png;base64," + base64.b64encode(fh.read()).decode()


def d(x):
    return x.isoformat()


TEACHER2_EMAIL = "demo.teacher2@example.com"
TRACKS = {"Playgroup": "PLAY_NURSERY", "Nursery": "PLAY_NURSERY", "LKG": "LKG", "UKG": "UKG"}
PERIODS = ["9:00", "9:40", "10:20", "11:00", "11:30", "12:10"]
WEEK = {
    "Mon": ["Circle Time", "English", "Snack Break", "Numbers", "Rhymes & Music", "Free Play"],
    "Tue": ["Circle Time", "Hindi", "Snack Break", "EVS", "Art & Craft", "Story Time"],
    "Wed": ["Circle Time", "English", "Snack Break", "Numbers", "Outdoor Play", "Free Play"],
    "Thu": ["Circle Time", "Hindi", "Snack Break", "EVS", "Rhymes & Music", "Story Time"],
    "Fri": ["Circle Time", "English", "Snack Break", "Numbers", "Art & Craft", "Show & Tell"],
    "Sat": ["Assembly", "Activity Day", "Snack Break", "Sports", "Clean-up", "Dispersal"],
}


def timetable_pdf(title):
    """A one-page landscape PDF timetable (no external libraries)."""
    def esc(t):
        return t.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
    ops = ["BT /F1 20 Tf 40 545 Td (" + esc(title) + ") Tj ET"]
    x0, y0, cw, rh = 30, 500, 120, 56
    cols = ["Day"] + PERIODS
    widths = [70] + [cw] * len(PERIODS)
    rows = [cols] + [[day] + WEEK[day] for day in WEEK]
    for r, row in enumerate(rows):
        x = x0
        y = y0 - r * rh
        for c, text in enumerate(row):
            ops.append(f"{x} {y - rh} {widths[c]} {rh} re S")
            size = 11 if r == 0 or c == 0 else 10
            ops.append(f"BT /F1 {size} Tf {x + 6} {y - rh / 2 - 4} Td (" + esc(text) + ") Tj ET")
            x += widths[c]
    ops.append("BT /F1 9 Tf 40 40 Td (Sample timetable uploaded by the school office - MGPS demo) Tj ET")
    stream = "\n".join(ops).encode()
    objs = [b"<< /Type /Catalog /Pages 2 0 R >>",
            b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 842 595] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            b"<< /Length " + str(len(stream)).encode() + b" >>\nstream\n" + stream + b"\nendstream"]
    out, offsets = bytearray(b"%PDF-1.4\n"), []
    for i, obj in enumerate(objs, 1):
        offsets.append(len(out))
        out += f"{i} 0 obj\n".encode() + obj + b"\nendobj\n"
    xref = len(out)
    out += f"xref\n0 {len(objs) + 1}\n0000000000 65535 f \n".encode()
    out += b"".join(f"{o:010d} 00000 n \n".encode() for o in offsets)
    out += f"trailer\n<< /Size {len(objs) + 1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    return "data:application/pdf;base64," + base64.b64encode(bytes(out)).decode()


def first_monday(start):
    return start + dt.timedelta(days=(7 - start.weekday()) % 7)


def seed_extras(admin, sid, year_id, year_start, classes):
    """Sample curriculum from the built-in MGPS library + an uploaded timetable per class.
    Safe to re-run: the curriculum loader skips weeks/days that already exist, and
    timetables are only uploaded for classes that don't have one yet."""
    mapping = [{"classId": c["classId"], "track": TRACKS[c["name"]]} for c in classes if c["name"] in TRACKS]
    res = call("POST", "/curriculum/load", {"schoolId": sid, "academicYearId": year_id,
               "firstMonday": d(first_monday(year_start)), "classes": mapping}, token=admin)
    print(f"curriculum: {res}")
    existing = {t.get("classId") for t in call("GET", f"/timetable/documents?schoolId={sid}", token=admin) or []}
    uploaded = 0
    for c in classes:
        if c["classId"] in existing:
            continue
        call("POST", "/timetable/documents", {"schoolId": sid, "classId": c["classId"],
             "title": f"{c['name']} timetable 2026-27", "fileName": f"{c['name'].lower()}-timetable.pdf",
             "dataUrl": timetable_pdf(f"{c['name']} - Weekly Timetable 2026-27")}, token=admin)
        uploaded += 1
    print(f"timetables uploaded: {uploaded}")


SKILLS = ["Language and communication", "Early numeracy", "Fine motor skills", "Gross motor skills",
          "Social and emotional", "Creativity and expression", "General awareness"]
RATINGS = ["Excellent", "Good", "Good", "Developing", "Excellent", "Needs support"]
REMARKS = ["A cheerful learner who participates eagerly in class.",
           "Shows steady progress; encourage reading picture books at home.",
           "Very creative and curious. Needs a little help sharing with friends.",
           "Confident speaker. Practise writing numbers 1-20 at home.",
           "Works neatly and listens well. Keep up the good work!"]

# name, type, start, end, max marks, pass marks, subjects, finished (marks + results) or upcoming
EXAM_PLAN = [
    ("Unit Test 1", "UNIT_TEST", dt.date(2026, 7, 20), dt.date(2026, 7, 23), 25, 9, 3, True),
    ("Term 1 Assessment", "TERM", dt.date(2026, 9, 14), dt.date(2026, 9, 18), 50, 17, 4, True),
    ("Unit Test 2", "UNIT_TEST", dt.date(2026, 11, 16), dt.date(2026, 11, 19), 25, 9, 3, True),
    ("Term 2 Assessment", "TERM", dt.date(2027, 1, 18), dt.date(2027, 1, 22), 50, 17, 4, False),
]


def seed_exams(admin, sid, year_id, classes):
    """Demo exams for every class: three finished exams with marks (and progress
    reports for the term exam) plus one upcoming exam with its date sheet only.
    Safe to re-run: an exam a class already has (same name) is left alone, apart
    from filling in marks/progress reports it is missing."""
    existing = call("GET", f"/exams?schoolId={sid}&academicYearId={year_id}", token=admin) or []
    have = {(e.get("classId"), e.get("name")): e for e in existing}
    created = marked = reports = 0
    for c in classes:
        cid = c["classId"]
        subjects = call("GET", f"/academic/subjects?classId={cid}", token=admin) or []
        students = call("GET", f"/students/class?schoolId={sid}&classId={cid}", token=admin) or []
        rng = random.Random(f"{cid}")  # same marks on every run for a class
        ability = {oid(st, "studentId"): rng.uniform(0.55, 0.98) for st in students}
        for name, etype, start, end, max_m, pass_m, n_sub, finished in EXAM_PLAN:
            exam = have.get((cid, name))
            if not exam:
                exam = call("POST", "/exams", {"schoolId": sid, "academicYearId": year_id, "classId": cid,
                            "name": name, "examType": etype, "startDate": d(start), "endDate": d(end)}, token=admin)
                created += 1
            eid = oid(exam, "examId")
            scheds = call("GET", f"/exams/{eid}/schedules", token=admin) or []
            if not scheds:
                for k, sub in enumerate(subjects[:n_sub]):
                    scheds.append(call("POST", "/exams/schedules", {"examId": eid, "subjectId": oid(sub, "subjectId"),
                                  "examDate": d(start + dt.timedelta(days=k)), "startTime": "09:30:00",
                                  "endTime": "10:30:00", "roomNumber": f"Room {k + 1}", "maxMarks": max_m,
                                  "passingMarks": pass_m}, token=admin))
            if not finished:
                continue
            for sc in scheds:
                sc_id = oid(sc, "scheduleId", "examScheduleId")
                if call("GET", f"/exams/schedules/{sc_id}/marks", token=admin):
                    continue
                entries = []
                for st in students:
                    sid_ = oid(st, "studentId")
                    absent = rng.random() < 0.04
                    score = 0 if absent else max(pass_m - 2, min(max_m, round(max_m * ability[sid_] + rng.uniform(-3, 3))))
                    entries.append({"studentId": sid_, "marksObtained": score, "absent": absent,
                                    "remarks": "Absent (unwell)" if absent else ""})
                if entries:
                    call("POST", "/exams/marks", {"examScheduleId": sc_id, "entries": entries}, token=admin)
                    marked += 1
            if etype == "TERM":
                done = {r.get("studentId") for r in call("GET", f"/exams/{eid}/progress-reports", token=admin) or []}
                for st in students:
                    sid_ = oid(st, "studentId")
                    if sid_ in done:
                        continue
                    call("PUT", f"/exams/{eid}/progress-reports/{sid_}", {
                        "overallRemarks": rng.choice(REMARKS),
                        "ratings": [{"skillArea": sk, "rating": rng.choice(RATINGS), "comment": ""} for sk in SKILLS]},
                        token=admin)
                    reports += 1
            if exam.get("status") != "COMPLETED":
                call("PATCH", f"/exams/{eid}/status", {"status": "COMPLETED"}, token=admin)
    print(f"exams: {created} created, {marked} papers marked, {reports} progress reports")


def extras_for_existing(admin, sid):
    years = call("GET", f"/academic/years?schoolId={sid}", token=admin) or []
    year = years[0]
    year_id = oid(year, "yearId")
    classes = [{"classId": oid(c, "classId"), "name": c["name"]}
               for c in call("GET", f"/academic/classes?schoolId={sid}", token=admin) or []]
    seed_extras(admin, sid, year_id, dt.date.fromisoformat(year["startDate"]), classes)
    seed_exams(admin, sid, year_id, classes)
    if not try_login(TEACHER2_EMAIL, PW["teacher"])[0]:
        t2 = call("POST", "/users", {"schoolId": sid, "firstName": "Pooja", "lastName": "Singh",
                  "email": TEACHER2_EMAIL, "phone": "9876510002", "password": PW["teacher"],
                  "role": "TEACHER"}, token=admin)
        small = [c["classId"] for c in classes if c["name"] in ("Playgroup", "Nursery")]
        call("PUT", f"/access/teachers/{oid(t2.get('profile') or t2, 'userId')}/classes",
             {"classIds": small}, token=admin)
        print("second teacher login created (Playgroup + Nursery)")


def main():
    super_token, _ = login(SUPER_EMAIL, PW["super"])
    print("super admin login OK")

    schools = call("GET", "/schools", token=super_token)
    schools = schools.get("content", schools) if isinstance(schools, dict) else schools
    existing = next((x for x in schools or [] if x.get("name") == SCHOOL_NAME), None)
    if existing:
        code = existing.get("databaseName")
        if try_login(TEACHER_EMAIL, PW["teacher"])[0]:   # logins exist -> core seeding finished
            admin, profile = login(ADMIN_EMAIL, PW["admin"])
            extras_for_existing(admin, profile.get("schoolId") or existing.get("schoolId"))
            print(f"Demo school already seeded — extras refreshed. SCHOOL_CODE={code}")
            return
        raise RuntimeError(f"Demo school exists but is incomplete; run ./seed_demo.sh --remove first")

    # ---- school -------------------------------------------------------------
    plans = call("GET", "/subscription-plans", token=super_token) or []
    plan_id = next((p["planId"] for p in plans if p.get("planName") == "BASIC"), plans[0]["planId"] if plans else None)
    school = call("POST", "/schools", {
        "name": SCHOOL_NAME, "adminEmail": ADMIN_EMAIL, "adminPassword": PW["admin"],
        "adminPhone": "9876500001", "address": "Churk Road, Sahijan Khurd",
        "city": "Sonbhadra", "state": "Uttar Pradesh", "postalCode": "231216",
        "subscriptionPlanId": plan_id, "logoUrl": logo_data_url(),
    }, token=super_token)
    school_id = school["schoolId"]
    print(f"school created: {school['name']} db={school['databaseName']}")

    school_code = school["databaseName"]
    # Registering a school doesn't create its admin; the super admin does that
    # (saved to master + the school's tenant database).
    call("POST", "/users", {"schoolId": school_id, "firstName": "Anita", "lastName": "Verma",
         "email": ADMIN_EMAIL, "phone": "9876500001", "password": PW["admin"], "role": "SCHOOL_ADMIN"},
         token=super_token)
    admin, profile = login(ADMIN_EMAIL, PW["admin"])
    sid = profile.get("schoolId") or school_id

    # ---- academic structure -----------------------------------------------
    today = dt.date.today()
    year = call("POST", "/academic/years", {"schoolId": sid, "name": "2026-27",
                "startDate": "2026-04-01", "endDate": "2027-03-31"}, token=admin)
    year_id = oid(year, "yearId")

    class_defs = [("Playgroup", "PG", "Pre-Nursery"), ("Nursery", "NUR", "Nursery"),
                  ("LKG", "LKG", "KG-1"), ("UKG", "UKG", "KG-2")]
    subjects_by_level = ["English", "Hindi", "Numbers", "EVS", "Rhymes & Music", "Art & Craft"]
    classes = []
    for name, code, grade in class_defs:
        c = call("POST", "/academic/classes", {"schoolId": sid, "academicYearId": year_id, "name": name,
                 "gradeLevel": grade, "code": code, "description": f"{name} 2026-27"}, token=admin)
        sections = [call("POST", "/academic/sections", {"schoolId": sid, "classId": oid(c, "classId"), "name": s,
                    "capacity": 25}, token=admin) for s in ("A", "B")]
        subjects = [call("POST", "/academic/subjects", {"schoolId": sid, "classId": oid(c, "classId"), "name": sub,
                    "code": f"{code}-{i + 1:02d}", "subjectType": "CORE" if i < 4 else "CO_SCHOLASTIC",
                    "description": sub}, token=admin) for i, sub in enumerate(subjects_by_level)]
        classes.append({"cls": c, "sections": sections, "subjects": subjects})
    print(f"classes: {len(classes)} with sections and subjects")

    depts = {n: oid(call("POST", "/academic/departments", {"schoolId": sid, "name": n, "code": c, "headName": h},
                     token=admin), "departmentId")
             for n, c, h in [("Pre-Primary", "PP", "Anita Verma"), ("Administration", "ADM", "Rakesh Gupta"),
                             ("Activities", "ACT", "Pooja Singh")]}
    for n, col, motto in [("Sunflower", "Yellow", "Shine bright"), ("Lotus", "Pink", "Grow with grace"),
                          ("Peacock", "Blue", "Be proud, be kind"), ("Banyan", "Green", "Strong roots")]:
        call("POST", "/academic/houses", {"schoolId": sid, "name": n, "color": col, "motto": motto}, token=admin)

    # ---- staff ------------------------------------------------------------
    staff_defs = [
        ("Anita", "Verma", "Head Mistress", "Pre-Primary", "M.A., B.Ed.", 14),
        ("Sunita", "Sharma", "Class Teacher - LKG", "Pre-Primary", "B.Ed., NTT", 8),
        ("Kavita", "Mishra", "Class Teacher - UKG", "Pre-Primary", "B.Ed.", 6),
        ("Neha", "Yadav", "Class Teacher - Nursery", "Pre-Primary", "NTT", 4),
        ("Pooja", "Singh", "Music & Activity Teacher", "Activities", "B.Mus.", 5),
        ("Rakesh", "Gupta", "Accountant", "Administration", "B.Com.", 10),
    ]
    staff = []
    for i, (fn, ln, desig, dept, qual, exp) in enumerate(staff_defs):
        staff.append(call("POST", "/staff", {"schoolId": sid, "departmentId": depts[dept], "firstName": fn,
                     "lastName": ln, "dateOfBirth": d(dt.date(1984 + i * 2, (i % 12) + 1, 10)),
                     "designation": desig, "email": f"{fn.lower()}.{ln.lower()}@example.com",
                     "phone": f"98765100{i:02d}", "address": "Sonbhadra, Uttar Pradesh", "qualification": qual,
                     "experienceYears": exp, "joiningDate": d(dt.date(2026 - min(exp, 9), 4, 1)),
                     "payrollEmployeeId": f"MGD-{101 + i}"}, token=admin))
    print(f"staff: {len(staff)}")

    # ---- fees -------------------------------------------------------------
    cat = {n: oid(call("POST", "/fees/categories", {"schoolId": sid, "name": n, "description": desc,
                   "isActive": True}, token=admin), "categoryId", "feeCategoryId")
           for n, desc in [("Tuition Fee", "Monthly tuition"), ("Admission Fee", "One-time at admission"),
                           ("Annual Charges", "Books, uniform kit and activities"),
                           ("Transport Fee", "School van, monthly")]}
    tuition = {"Playgroup": 1200, "Nursery": 1400, "LKG": 1600, "UKG": 1800}
    structures = {}
    for c in classes:
        cid, cname = oid(c["cls"], "classId"), c["cls"]["name"]
        structures[cid] = [
            oid(call("POST", "/fees/structures", {"schoolId": sid, "academicYearId": year_id, "classId": cid,
                 "feeCategoryId": cat["Tuition Fee"], "amount": tuition[cname], "dueDate": "2026-04-10",
                 "recurrenceType": "MONTHLY", "fineType": "FLAT", "fineAmount": 50, "gracePeriodDays": 10,
                 "isDefault": True, "isActive": True}, token=admin), "structureId", "feeStructureId"),
            oid(call("POST", "/fees/structures", {"schoolId": sid, "academicYearId": year_id, "classId": cid,
                 "feeCategoryId": cat["Admission Fee"], "amount": 3000, "dueDate": "2026-04-05",
                 "recurrenceType": "ONE_TIME", "isDefault": True, "isActive": True}, token=admin), "structureId", "feeStructureId"),
            oid(call("POST", "/fees/structures", {"schoolId": sid, "academicYearId": year_id, "classId": cid,
                 "feeCategoryId": cat["Annual Charges"], "amount": 4500, "dueDate": "2026-04-30",
                 "recurrenceType": "ONE_TIME", "isDefault": True, "isActive": True}, token=admin), "structureId", "feeStructureId"),
        ]

    # ---- students ---------------------------------------------------------
    first_b = ["Aarav", "Vivaan", "Reyansh", "Arjun", "Ayaan", "Krishna", "Ishaan", "Shaurya", "Atharv", "Kabir",
               "Rudra", "Advik"]
    first_g = ["Aadhya", "Saanvi", "Ananya", "Diya", "Pari", "Myra", "Kiara", "Anika", "Navya", "Ira", "Siya",
               "Riya"]
    surnames = ["Sharma", "Verma", "Gupta", "Singh", "Yadav", "Mishra", "Pandey", "Tiwari", "Maurya", "Jaiswal",
                "Srivastava", "Chaurasia"]
    parents_m = ["Rajesh", "Sanjay", "Amit", "Vikas", "Manoj", "Deepak", "Alok", "Ravi", "Sunil", "Pankaj",
                 "Ashok", "Vinod"]
    students = []  # (student, class entry)
    age_by_class = {"Playgroup": 2, "Nursery": 3, "LKG": 4, "UKG": 5}
    n = 0
    for c in classes:
        for k in range(6):
            girl = k % 2 == 1
            fn = (first_g if girl else first_b)[n % 12]
            ln = surnames[(n * 5) % 12]
            pf = parents_m[(n * 7) % 12]
            sec = c["sections"][k % 2]
            born = dt.date(2026 - age_by_class[c["cls"]["name"]] - 1, (n % 12) + 1, (n * 3) % 27 + 1)
            st = call("POST", "/students/admission", {
                "schoolId": sid, "academicYearId": year_id, "classId": oid(c["cls"], "classId"), "sectionId": oid(sec, "sectionId"),
                "firstName": fn, "lastName": ln, "dateOfBirth": d(born), "gender": "FEMALE" if girl else "MALE",
                "email": f"{pf.lower()}.{ln.lower()}{n}@example.com", "phone": f"9450{n:06d}",
                "address": f"Ward {n % 9 + 1}, Robertsganj, Sonbhadra", "parentName": f"{pf} {ln}",
                "parentPhone": f"9450{n:06d}", "medicalInfo": "Peanut allergy" if n == 5 else "",
                "feeStructureIds": structures[oid(c["cls"], "classId")],
            }, token=admin)
            students.append((st, c))
            n += 1
    print(f"students admitted: {len(students)}")

    # ---- fee payments -----------------------------------------------------
    paid = 0
    for i, (st, _) in enumerate(students):
        fees = call("GET", f"/fees/student/{oid(st, 'studentId')}", token=admin) or []
        for f in fees:
            cat_name = f.get("feeCategoryName", "")
            due_now = float(f.get("totalDueTillDate") or f.get("outstandingBalance") or f.get("amountDue") or 0)
            if cat_name == "Admission Fee":
                amount = due_now
            elif cat_name == "Tuition Fee":
                # 1 in 4 families is behind (shows up in dues/defaulter reports)
                amount = due_now if i % 4 != 3 else 0
            elif cat_name == "Annual Charges":
                amount = due_now if i % 3 == 0 else round(due_now / 2, 2)
            else:
                amount = 0
            if amount > 0:
                body = {"schoolId": sid, "studentFeeId": oid(f, "studentFeeId"), "amountPaid": amount,
                        "paymentMode": ["CASH", "UPI", "BANK_TRANSFER"][i % 3],
                        "transactionId": f"DEMO{i:03d}{paid:03d}" if i % 3 else None,
                        "remarks": "Demo payment"}
                try:
                    call("POST", "/fees/payments", body, token=admin)
                    paid += 1
                except RuntimeError as e:
                    print("  payment skipped:", str(e)[:200])
    print(f"fee payments: {paid}")

    # ---- logins: teacher + parent ------------------------------------------------
    teacher = call("POST", "/users", {"schoolId": sid, "firstName": "Sunita", "lastName": "Sharma",
                   "email": TEACHER_EMAIL, "phone": "9876510001", "password": PW["teacher"],
                   "role": "TEACHER"}, token=admin)
    teacher_id = oid(teacher.get("profile") or teacher, "userId")
    call("PUT", f"/access/teachers/{teacher_id}/classes",
         {"classIds": [oid(classes[2]["cls"], "classId"), oid(classes[3]["cls"], "classId")]}, token=admin)

    parent = call("POST", "/users", {"schoolId": sid, "firstName": "Rajesh", "lastName": "Sharma",
                  "email": PARENT_EMAIL, "phone": "9876510099", "password": PW["parent"],
                  "role": "PARENT"}, token=admin)
    parent_id = oid(parent.get("profile") or parent, "userId")
    lkg_child = next(st for st, sc in students if sc is classes[2])
    ukg_child = next(st for st, sc in students if sc is classes[3])
    for child in (lkg_child, ukg_child):  # make them siblings of the parent login
        cid_ = oid(child, "studentId")
        cur = call("GET", f"/students/{cid_}", token=admin)
        body = {k: cur.get(k) for k in ("firstName", "lastName", "dateOfBirth", "gender", "email", "phone",
                                        "address", "parentName", "parentPhone", "medicalInfo", "photoUrl")}
        body.update(lastName="Sharma", parentName="Rajesh Sharma", parentPhone="9876510099",
                    email=PARENT_EMAIL, address="Ward 3, Robertsganj, Sonbhadra")
        call("PUT", f"/students/{cid_}", body, token=admin)
    call("PUT", f"/access/parents/{parent_id}/students",
         {"students": [{"studentId": oid(lkg_child, "studentId"), "relationship": "FATHER"},
                       {"studentId": oid(ukg_child, "studentId"), "relationship": "FATHER"}]}, token=admin)
    teacher2 = call("POST", "/users", {"schoolId": sid, "firstName": "Pooja", "lastName": "Singh",
                    "email": TEACHER2_EMAIL, "phone": "9876510002", "password": PW["teacher"],
                    "role": "TEACHER"}, token=admin)
    call("PUT", f"/access/teachers/{oid(teacher2.get('profile') or teacher2, 'userId')}/classes",
         {"classIds": [oid(classes[0]["cls"], "classId"), oid(classes[1]["cls"], "classId")]}, token=admin)
    print("teacher + parent logins created and linked")


    # ---- attendance: last 6 school days -------------------------------------
    days, cur = [], today
    while len(days) < 6:
        cur -= dt.timedelta(days=1)
        if cur.weekday() < 6:
            days.append(cur)
    teacher_tok, _ = login(TEACHER_EMAIL, PW["teacher"])
    teacher2_tok, _ = login(TEACHER2_EMAIL, PW["teacher"])
    marked = 0
    for day in days:
        for c in classes:
            entries = []
            for j, (st, sc) in enumerate(students):
                if sc is not c:
                    continue
                r = random.random()
                status = "PRESENT" if r < 0.88 else ("ABSENT" if r < 0.96 else "LEAVE")
                entries.append({"studentId": oid(st, "studentId"), "status": status,
                                "remarks": "Fever" if status == "LEAVE" else ""})
            # Only class teachers take attendance (admins can only view it).
            marker = teacher_tok if c in classes[2:] else teacher2_tok
            call("POST", "/students/attendance/class", {"schoolId": sid, "classId": oid(c["cls"], "classId"),
                 "attendanceDate": d(day), "entries": entries}, token=marker)
            marked += len(entries)
        for s in staff:
            call("POST", f"/staff/{oid(s, 'staffId')}/attendance", {"attendanceDate": d(day),
                 "status": "PRESENT" if random.random() < 0.93 else "ABSENT"}, token=admin)
    print(f"attendance records: {marked} student + {len(days) * len(staff)} staff")

    # ---- exam with marks ---------------------------------------------------
    exams = 0
    for c in classes[2:]:  # LKG and UKG
        exam = call("POST", "/exams", {"schoolId": sid, "academicYearId": year_id, "classId": oid(c["cls"], "classId"),
                    "name": "Term 1 Assessment", "examType": "TERM", "startDate": "2026-09-14",
                    "endDate": "2026-09-18"}, token=admin)
        for k, sub in enumerate(c["subjects"][:4]):
            sched = call("POST", "/exams/schedules", {"examId": oid(exam, "examId"), "subjectId": oid(sub, "subjectId"),
                         "examDate": d(dt.date(2026, 9, 14 + k)), "startTime": "09:30:00", "endTime": "10:30:00",
                         "roomNumber": f"{c['cls']['code']}-A", "maxMarks": 50, "passingMarks": 17},
                         token=admin)
            entries = [{"studentId": oid(st, "studentId"), "marksObtained": random.randint(28, 50), "absent": False,
                        "remarks": ""} for st, sc in students if sc is c]
            call("POST", "/exams/marks", {"examScheduleId": oid(sched, "scheduleId", "examScheduleId"), "entries": entries}, token=admin)
        exams += 1
    print(f"exams with marks: {exams}")

    # ---- announcements ------------------------------------------------------
    for title, body in [
        ("Annual Day rehearsals", "Annual Day rehearsals begin Monday. Children may stay till 1:30 pm on rehearsal days."),
        ("Winter timings from 1 December", "School timings will be 9:30 am to 1:30 pm from 1 December."),
        ("Parent-Teacher Meeting", "PTM for all classes on Saturday, 10 am to 12 noon. Please bring the diary."),
    ]:
        call("POST", "/announcements", {"schoolId": sid, "title": title, "body": body}, token=admin)

    # ---- public enquiries (land on the super admin's Enquiries screen) ---------
    for name, cls_, q in [("Meena Tiwari", "Nursery", "Is van facility available from Churk?"),
                          ("Arvind Pandey", "LKG", "What is the admission process for 2027-28?"),
                          ("Shalini Gupta", "Playgroup", "Can we visit the school on Saturday?")]:
        call("POST", "/enquiries", {"fullName": name, "email": f"{name.split()[0].lower()}@example.com",
             "mobileNumber": "9415000000", "studentClass": cls_, "query": q}, host=PUBLIC_HOST)
    print("enquiries: 3")
    class_refs = [{"classId": oid(c["cls"], "classId"), "name": c["cls"]["name"]} for c in classes]
    seed_extras(admin, sid, year_id, dt.date(2026, 4, 1), class_refs)
    seed_exams(admin, sid, year_id, class_refs)
    # verify the two extra logins actually work
    login(TEACHER_EMAIL, PW["teacher"])
    login(PARENT_EMAIL, PW["parent"])
    print(f"SCHOOL_CODE={school_code}")
    print("DONE")


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as e:
        print("FAILED:", e, file=sys.stderr)
        sys.exit(1)
