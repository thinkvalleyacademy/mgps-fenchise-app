#!/usr/bin/env python3
"""Seed a realistic demo franchise into a running MGPS deployment via its API.

Creates three branches, "Mother's Goose Play School - Sonbhadra / Prayagraj / Varanasi",
each with its own tenant database (skipped for a branch that already exists):
  * academic year, Playgroup/Nursery/LKG/UKG x 2 sections, subjects, departments, houses
  * staff, school admin + two class-teacher logins; a PARENT login (Sonbhadra) with two children
  * fee categories/structures, ~120 students in all with fees and payments (some families behind)
  * 24 school days of student + staff attendance, staff leave, announcements
  * the built-in MGPS curriculum, an uploaded PDF timetable per class
  * Unit Test 1/2 + Term 1 with marks and progress reports, Term 2 date sheet
  * public enquiries with follow-up status and notes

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


# --------------------------------------------------------------------------- data
BOYS = ["Aarav", "Vivaan", "Reyansh", "Arjun", "Ayaan", "Krishna", "Ishaan", "Shaurya", "Atharv", "Kabir",
        "Rudra", "Advik", "Divyansh", "Aditya", "Yuvraj", "Laksh", "Daksh", "Parth", "Om", "Shivansh",
        "Harsh", "Kartik", "Pranav", "Ansh", "Vihaan", "Aryan", "Dhruv", "Mohammad Zaid", "Ayush", "Rishabh"]
GIRLS = ["Aadhya", "Saanvi", "Ananya", "Diya", "Pari", "Myra", "Kiara", "Anika", "Navya", "Ira", "Siya",
         "Riya", "Avni", "Prisha", "Khushi", "Aarohi", "Shreya", "Vanshika", "Tanvi", "Anvi", "Ishita",
         "Mahi", "Nandini", "Sara", "Trisha", "Aaradhya", "Kavya", "Zoya", "Jiya", "Mishka"]
SURNAMES = ["Sharma", "Verma", "Gupta", "Singh", "Yadav", "Mishra", "Pandey", "Tiwari", "Maurya", "Jaiswal",
            "Srivastava", "Chaurasia", "Dubey", "Shukla", "Tripathi", "Agrahari", "Kesarwani", "Patel",
            "Kushwaha", "Rai", "Upadhyay", "Chaudhary", "Saxena", "Khan", "Ansari", "Bharti", "Sonkar", "Dwivedi"]
FATHERS = ["Rajesh", "Sanjay", "Amit", "Vikas", "Manoj", "Deepak", "Alok", "Ravi", "Sunil", "Pankaj", "Ashok",
           "Vinod", "Rohit", "Saurabh", "Nitin", "Anurag", "Vivek", "Gaurav", "Rakesh", "Abhishek", "Prashant",
           "Dinesh", "Mukesh", "Arvind", "Imran", "Santosh"]
MOTHERS = ["Priya", "Neha", "Pooja", "Ritu", "Shalini", "Anjali", "Kiran", "Swati", "Rashmi", "Archana",
           "Sarita", "Meenakshi", "Preeti", "Shweta", "Nidhi", "Divya", "Rekha", "Seema"]
MEDICAL = ["Peanut allergy", "Mild asthma - inhaler in bag", "Lactose intolerant", "Wears spectacles",
           "Allergic to dust", ""]
CLASS_DEFS = [("Playgroup", "PG", "Pre-Nursery", 2, 1100), ("Nursery", "NUR", "Nursery", 3, 1300),
              ("LKG", "LKG", "KG-1", 4, 1500), ("UKG", "UKG", "KG-2", 5, 1700)]
SUBJECTS = ["English", "Hindi", "Numbers", "EVS", "Rhymes & Music", "Art & Craft"]

BRANCHES = [
    {"key": "SBD", "city": "Sonbhadra", "address": "Churk Road, near Collectorate, Robertsganj", "pin": "231216",
     "plan": "BASIC", "theme": "#5AB0FF", "per_class": 12, "tuition_add": 0,
     "localities": ["Robertsganj", "Churk", "Pipri", "Shahganj", "Ghorawal", "Raipur", "Chopan"],
     "admin": ("Anita", "Verma", ADMIN_EMAIL), "teachers": [("Sunita", "Sharma", TEACHER_EMAIL, ["LKG", "UKG"]),
                                                           ("Pooja", "Singh", TEACHER2_EMAIL, ["Playgroup", "Nursery"])],
     "staff": [("Anita", "Verma", "Principal", "Administration", "M.A., B.Ed.", 14),
               ("Sunita", "Sharma", "Class Teacher - LKG", "Pre-Primary", "B.Ed., NTT", 8),
               ("Kavita", "Mishra", "Class Teacher - UKG", "Pre-Primary", "B.Ed.", 6),
               ("Neha", "Yadav", "Class Teacher - Nursery", "Pre-Primary", "NTT", 4),
               ("Pooja", "Singh", "Class Teacher - Playgroup", "Pre-Primary", "Montessori Diploma", 5),
               ("Ritika", "Jaiswal", "Music & Dance Teacher", "Activities", "B.Mus.", 3),
               ("Rakesh", "Gupta", "Accountant", "Administration", "B.Com.", 10),
               ("Shyam", "Lal", "Van Driver", "Support", "High School", 12)]},
    {"key": "PRJ", "city": "Prayagraj", "address": "12 Tashkent Marg, Civil Lines", "pin": "211001",
     "plan": "BASIC", "theme": "#E5732A", "per_class": 9, "tuition_add": 300,
     "localities": ["Civil Lines", "George Town", "Ashok Nagar", "Tagore Town", "Kareli", "Jhunsi", "Naini"],
     "admin": ("Ritu", "Srivastava", "admin.prayagraj@example.com"),
     "teachers": [("Shikha", "Tripathi", "teacher.prayagraj@example.com", ["LKG", "UKG"]),
                  ("Megha", "Kesarwani", "teacher2.prayagraj@example.com", ["Playgroup", "Nursery"])],
     "staff": [("Ritu", "Srivastava", "Principal", "Administration", "M.Ed.", 12),
               ("Shikha", "Tripathi", "Class Teacher - UKG", "Pre-Primary", "B.Ed.", 7),
               ("Megha", "Kesarwani", "Class Teacher - Nursery", "Pre-Primary", "NTT", 3),
               ("Farha", "Khan", "Class Teacher - LKG", "Pre-Primary", "B.Ed., ECCE", 5),
               ("Ankit", "Dubey", "Sports & Yoga Coach", "Activities", "B.P.Ed.", 4),
               ("Sandeep", "Agrahari", "Office Assistant", "Administration", "B.A.", 6)]},
    {"key": "VNS", "city": "Varanasi", "address": "B-21 Durgakund Road, Lanka", "pin": "221005",
     "plan": "FREE", "theme": "#2E9E6B", "per_class": 9, "tuition_add": 200,
     "localities": ["Lanka", "Sigra", "Mahmoorganj", "Bhelupur", "Sundarpur", "Shivpur", "Pandeypur"],
     "admin": ("Shweta", "Pandey", "admin.varanasi@example.com"),
     "teachers": [("Nidhi", "Upadhyay", "teacher.varanasi@example.com", ["LKG", "UKG"]),
                  ("Sana", "Ansari", "teacher2.varanasi@example.com", ["Playgroup", "Nursery"])],
     "staff": [("Shweta", "Pandey", "Principal", "Administration", "M.A., B.Ed.", 11),
               ("Nidhi", "Upadhyay", "Class Teacher - LKG", "Pre-Primary", "B.Ed.", 6),
               ("Sana", "Ansari", "Class Teacher - Playgroup", "Pre-Primary", "NTT", 2),
               ("Preeti", "Rai", "Class Teacher - UKG", "Pre-Primary", "B.El.Ed.", 5),
               ("Vivek", "Shukla", "Accountant", "Administration", "M.Com.", 8),
               ("Ramesh", "Sonkar", "Van Driver", "Support", "Intermediate", 9)]},
]

ANNOUNCEMENTS = [
    ("Winter timings from 1 December", "School timings are 9:30 am to 1:30 pm from 1 December till 15 February."),
    ("Annual Day - 'Little Stars' on 24 January", "Rehearsals begin 5 January. Children may stay till 2 pm on rehearsal days. Costume details will be shared in the diary."),
    ("Parent-Teacher Meeting on Saturday", "PTM for all classes this Saturday, 10 am to 12 noon. Term 1 progress reports will be shared."),
    ("Christmas celebration", "Christmas celebration on 24 December. Children can come dressed in red and white."),
]

ENQUIRIES = [
    ("Meena Tiwari", "Nursery", "Is van facility available from Churk? What are the van charges?", "CONTACTED", "Called on 2 Dec. Van available, Rs 700/month. Will visit."),
    ("Arvind Pandey", "LKG", "What is the admission process for 2027-28 session?", "VISIT_SCHEDULED", "School visit fixed for Saturday 11 am."),
    ("Shalini Gupta", "Playgroup", "Can we visit the school on Saturday with our daughter?", "ADMITTED", "Admitted in Playgroup B. Fees paid."),
    ("Mohd. Irfan", "Nursery", "Do you have a day-care facility after school hours?", "CLOSED", "No day-care yet; parent chose another school."),
    ("Kavita Kushwaha", "UKG", "My son is moving from Lucknow mid-session. Is mid-session admission possible?", "NEW", None),
    ("Rahul Saxena", "Playgroup", "What is the minimum age for Playgroup?", "NEW", None),
    ("Deepika Rai", "LKG", "Please share the fee structure for LKG and whether there is a sibling discount.", "CONTACTED", "Shared fee card on WhatsApp. Sibling discount 10% on tuition."),
    ("Sudhir Chaudhary", "Nursery", "Is there CCTV in classrooms and can parents view it?", "NEW", None),
    ("Anjali Mehrotra", "Franchise", "I want to open a Mother's Goose branch in Mirzapur. Whom should I contact?", "VISIT_SCHEDULED", "Franchise meeting with owner on Monday."),
    ("Pradeep Yadav", "UKG", "Do you prepare children for Class 1 entrance tests?", "NEW", None),
]


def phone(rng):
    return f"{rng.choice('9876')}{rng.randint(100000000, 999999999)}"


def school_days(n, until):
    days, cur = [], until
    while len(days) < n:
        cur -= dt.timedelta(days=1)
        if cur.weekday() < 6:   # Mon-Sat
            days.append(cur)
    return sorted(days)


def ensure_user(token, body):
    """Create a login unless it already works."""
    if try_login(body["email"], body["password"])[0]:
        return None
    return call("POST", "/users", body, token=token)


def teacher_logins(admin, sid, b, classes):
    """Class-teacher logins (only teachers take attendance)."""
    by_name = {c["name"]: c["classId"] for c in classes}
    for fn, ln, email, names in b["teachers"]:
        u = ensure_user(admin, {"schoolId": sid, "firstName": fn, "lastName": ln, "email": email,
                                "phone": phone(random.Random(email)), "password": PW["teacher"], "role": "TEACHER"})
        if u:
            call("PUT", f"/access/teachers/{oid(u.get('profile') or u, 'userId')}/classes",
                 {"classIds": [by_name[n] for n in names]}, token=admin)


def extras_for_existing(admin, sid, b):
    years = call("GET", f"/academic/years?schoolId={sid}", token=admin) or []
    year = years[0]
    year_id = oid(year, "yearId")
    if not year.get("isActive", year.get("active")):
        call("PATCH", f"/academic/years/{year_id}/activate?schoolId={sid}", token=admin)
    classes = [{"classId": oid(c, "classId"), "name": c["name"]}
               for c in call("GET", f"/academic/classes?schoolId={sid}", token=admin) or []]
    teacher_logins(admin, sid, b, classes)
    seed_extras(admin, sid, year_id, dt.date.fromisoformat(year["startDate"]), classes)
    seed_exams(admin, sid, year_id, classes)


def seed_branch(super_token, b, plans):
    rng = random.Random(b["key"])
    name = f"Mother's Goose Play School - {b['city']}"
    a_fn, a_ln, a_email = b["admin"]
    plan_id = next((p["planId"] for p in plans if p.get("planName") == b["plan"]), plans[0]["planId"] if plans else None)
    school = call("POST", "/schools", {
        "name": name, "adminEmail": a_email, "adminPassword": PW["admin"], "adminPhone": phone(rng),
        "address": b["address"], "city": b["city"], "state": "Uttar Pradesh", "postalCode": b["pin"],
        "subscriptionPlanId": plan_id, "logoUrl": logo_data_url()}, token=super_token)
    school_id = school["schoolId"]
    call("PUT", f"/schools/{school_id}/theme", {"themeColor": b["theme"]}, token=super_token)
    print(f"[{b['city']}] school created db={school['databaseName']}")
    call("POST", "/users", {"schoolId": school_id, "firstName": a_fn, "lastName": a_ln, "email": a_email,
         "phone": phone(rng), "password": PW["admin"], "role": "SCHOOL_ADMIN"}, token=super_token)
    admin, profile = login(a_email, PW["admin"])
    sid = profile.get("schoolId") or school_id

    # ---- academic structure -------------------------------------------------
    year = call("POST", "/academic/years", {"schoolId": sid, "name": "2026-27",
                "startDate": "2026-04-01", "endDate": "2027-03-31"}, token=admin)
    year_id = oid(year, "yearId")
    call("PATCH", f"/academic/years/{year_id}/activate?schoolId={sid}", token=admin)
    classes = []
    for cname, code, grade, age, fee in CLASS_DEFS:
        c = call("POST", "/academic/classes", {"schoolId": sid, "academicYearId": year_id, "name": cname,
                 "gradeLevel": grade, "code": code, "description": f"{cname} 2026-27"}, token=admin)
        sections = [call("POST", "/academic/sections", {"schoolId": sid, "classId": oid(c, "classId"), "name": s,
                    "capacity": 20}, token=admin) for s in ("A", "B")]
        subjects = [call("POST", "/academic/subjects", {"schoolId": sid, "classId": oid(c, "classId"), "name": sub,
                    "code": f"{code}-{i + 1:02d}", "subjectType": "CORE" if i < 4 else "CO_SCHOLASTIC",
                    "description": sub}, token=admin) for i, sub in enumerate(SUBJECTS)]
        classes.append({"cls": c, "name": cname, "classId": oid(c, "classId"), "age": age,
                        "tuition": fee + b["tuition_add"], "sections": sections, "subjects": subjects})

    heads = {"Administration": f"{a_fn} {a_ln}", "Pre-Primary": " ".join(b["staff"][1][:2]),
             "Activities": f"{a_fn} {a_ln}", "Support": f"{a_fn} {a_ln}"}
    depts = {n: oid(call("POST", "/academic/departments", {"schoolId": sid, "name": n, "code": code,
                         "headName": heads[n]}, token=admin), "departmentId")
             for n, code in [("Pre-Primary", "PP"), ("Administration", "ADM"), ("Activities", "ACT"), ("Support", "SUP")]}
    for hn, col, motto in [("Sunflower", "Yellow", "Shine bright"), ("Lotus", "Pink", "Grow with grace"),
                           ("Peacock", "Blue", "Be proud, be kind"), ("Banyan", "Green", "Strong roots")]:
        call("POST", "/academic/houses", {"schoolId": sid, "name": hn, "color": col, "motto": motto}, token=admin)

    # ---- staff --------------------------------------------------------------
    staff = []
    for i, (fn, ln, desig, dept, qual, exp) in enumerate(b["staff"]):
        staff.append(call("POST", "/staff", {"schoolId": sid, "departmentId": depts[dept], "firstName": fn,
                     "lastName": ln, "dateOfBirth": d(dt.date(2000 - exp - rng.randint(22, 28), rng.randint(1, 12), rng.randint(1, 28))),
                     "designation": desig, "email": f"{fn.lower()}.{ln.lower()}.{b['key'].lower()}@example.com",
                     "phone": phone(rng), "address": f"{rng.choice(b['localities'])}, {b['city']}",
                     "qualification": qual, "experienceYears": exp,
                     "joiningDate": d(dt.date(2026 - min(exp, rng.randint(1, 6)), rng.choice([4, 6, 7]), 1)),
                     "payrollEmployeeId": f"MG{b['key']}-{101 + i}"}, token=admin))

    # ---- fees ---------------------------------------------------------------
    cat = {n: oid(call("POST", "/fees/categories", {"schoolId": sid, "name": n, "description": desc,
                   "isActive": True}, token=admin), "categoryId", "feeCategoryId")
           for n, desc in [("Tuition Fee", "Monthly tuition"), ("Admission Fee", "One-time at admission"),
                           ("Annual Charges", "Books, uniform kit and activities"),
                           ("Transport Fee", "School van, monthly")]}
    structures = {}
    for c in classes:
        mk = lambda cat_name, amount, due, rec, **x: oid(call("POST", "/fees/structures", dict(
            {"schoolId": sid, "academicYearId": year_id, "classId": c["classId"], "feeCategoryId": cat[cat_name],
             "amount": amount, "dueDate": due, "recurrenceType": rec, "isDefault": True, "isActive": True}, **x),
            token=admin), "structureId", "feeStructureId")
        structures[c["classId"]] = [
            mk("Tuition Fee", c["tuition"], "2026-04-10", "MONTHLY", fineType="FLAT", fineAmount=50, gracePeriodDays=10),
            mk("Admission Fee", 3500, "2026-04-05", "ONE_TIME"),
            mk("Annual Charges", 4800, "2026-04-30", "ONE_TIME")]

    # ---- students -----------------------------------------------------------
    students = []   # (student, class)
    used = set()
    for c in classes:
        for k in range(b["per_class"]):
            girl = rng.random() < 0.48
            while True:
                fn, ln = rng.choice(GIRLS if girl else BOYS), rng.choice(SURNAMES)
                if (fn, ln) not in used:
                    used.add((fn, ln)); break
            if ln in ("Khan", "Ansari"):
                fn = rng.choice(["Zoya", "Sara", "Inaya", "Alina"] if girl else ["Mohammad Zaid", "Ayaan", "Rehan", "Arham"])
            father = rng.choice(["Imran", "Salman", "Arif", "Javed"] if ln in ("Khan", "Ansari") else FATHERS)
            mother_led = rng.random() < 0.2
            parent = f"{rng.choice(MOTHERS)} {ln}" if mother_led else f"{father} {ln}"
            ph = phone(rng)
            born = dt.date(2026 - c["age"] - 1, rng.randint(4, 12), rng.randint(1, 28))
            st = call("POST", "/students/admission", {
                "schoolId": sid, "academicYearId": year_id, "classId": c["classId"],
                "sectionId": oid(c["sections"][k % 2], "sectionId"), "firstName": fn, "lastName": ln,
                "dateOfBirth": d(born), "gender": "FEMALE" if girl else "MALE",
                "email": f"{parent.split()[0].lower()}.{ln.lower()}{rng.randint(10, 99)}@example.com", "phone": ph,
                "address": f"House {rng.randint(3, 280)}, {rng.choice(b['localities'])}, {b['city']}",
                "parentName": parent, "parentPhone": ph,
                "medicalInfo": rng.choice(MEDICAL) if rng.random() < 0.15 else "",
                "feeStructureIds": structures[c["classId"]]}, token=admin)
            students.append((st, c))

    # ---- fee payments: most families up to date, some behind ------------------
    paid = 0
    for i, (st, c) in enumerate(students):
        habit = rng.random()   # <0.7 regular, <0.9 two months behind, else defaulter
        for f in call("GET", f"/fees/student/{oid(st, 'studentId')}", token=admin) or []:
            cat_name = f.get("feeCategoryName", "")
            due_now = float(f.get("totalDueTillDate") or f.get("outstandingBalance") or f.get("amountDue") or 0)
            if cat_name == "Admission Fee":
                amount = due_now
            elif cat_name == "Tuition Fee":
                amount = due_now if habit < 0.7 else (max(0, due_now - 2 * c["tuition"]) if habit < 0.9 else 0)
            elif cat_name == "Annual Charges":
                amount = due_now if habit < 0.8 else round(due_now / 2)
            else:
                amount = 0
            if amount <= 0:
                continue
            mode = rng.choice(["CASH", "UPI", "UPI", "BANK_TRANSFER"])
            txn = None if mode == "CASH" else (f"{rng.randint(10**11, 10**12 - 1)}" if mode == "UPI"
                                               else f"NEFT{rng.randint(10**9, 10**10 - 1)}")
            try:
                call("POST", "/fees/payments", {"schoolId": sid, "studentFeeId": oid(f, "studentFeeId"),
                     "amountPaid": amount, "paymentMode": mode, "transactionId": txn,
                     "remarks": {"Tuition Fee": "Tuition fee", "Admission Fee": "Admission fee",
                                 "Annual Charges": "Annual charges"}.get(cat_name, "")}, token=admin)
                paid += 1
            except RuntimeError as e:
                print("  payment skipped:", str(e)[:200])

    # ---- logins -------------------------------------------------------------
    class_refs = [{"classId": c["classId"], "name": c["name"]} for c in classes]
    teacher_logins(admin, sid, b, class_refs)
    if b["key"] == "SBD":   # the demo parent: two siblings in LKG and UKG
        parent = call("POST", "/users", {"schoolId": sid, "firstName": "Rajesh", "lastName": "Sharma",
                      "email": PARENT_EMAIL, "phone": "9839012745", "password": PW["parent"], "role": "PARENT"},
                      token=admin)
        parent_id = oid(parent.get("profile") or parent, "userId")
        kids = [next(st for st, sc in students if sc is classes[2]), next(st for st, sc in students if sc is classes[3])]
        for child in kids:
            cid_ = oid(child, "studentId")
            cur = call("GET", f"/students/{cid_}", token=admin)
            body = {k: cur.get(k) for k in ("firstName", "lastName", "dateOfBirth", "gender", "email", "phone",
                                            "address", "parentName", "parentPhone", "medicalInfo", "photoUrl")}
            body.update(lastName="Sharma", parentName="Rajesh Sharma", parentPhone="9839012745", phone="9839012745",
                        email=PARENT_EMAIL, address="House 41, Robertsganj, Sonbhadra")
            call("PUT", f"/students/{cid_}", body, token=admin)
        call("PUT", f"/access/parents/{parent_id}/students",
             {"students": [{"studentId": oid(k, "studentId"), "relationship": "FATHER"} for k in kids]}, token=admin)

    # ---- attendance: last 24 school days, taken by the class teachers ---------
    days = school_days(24, dt.date.today() + dt.timedelta(days=1))
    toks = {}
    for fn, ln, email, names in b["teachers"]:
        tok, _ = login(email, PW["teacher"])
        for n in names:
            toks[n] = tok
    regular = {oid(st, "studentId"): (0.72 if rng.random() < 0.1 else rng.uniform(0.86, 0.98)) for st, _ in students}
    marked = 0
    for day in days:
        for c in classes:
            entries = []
            for st, sc in students:
                if sc is not c:
                    continue
                r = rng.random()
                p = regular[oid(st, "studentId")]
                status = "PRESENT" if r < p else ("LEAVE" if r < p + 0.04 else "ABSENT")
                entries.append({"studentId": oid(st, "studentId"), "status": status,
                                "remarks": rng.choice(["Fever", "Family function", "Cold and cough"]) if status == "LEAVE" else ""})
            call("POST", "/students/attendance/class", {"schoolId": sid, "classId": c["classId"],
                 "attendanceDate": d(day), "entries": entries}, token=toks[c["name"]])
            marked += len(entries)
        for s_ in staff:
            call("POST", f"/staff/{oid(s_, 'staffId')}/attendance", {"attendanceDate": d(day),
                 "status": "PRESENT" if rng.random() < 0.95 else "ABSENT"}, token=admin)

    # ---- staff leave: one approved, one waiting ---------------------------------
    today = dt.date.today()
    lv = call("POST", f"/staff/{oid(staff[2], 'staffId')}/leave", {"schoolId": sid, "leaveType": "SICK",
              "startDate": d(today - dt.timedelta(days=12)), "endDate": d(today - dt.timedelta(days=11)),
              "reason": "Viral fever"}, token=admin)
    call("PATCH", f"/staff/leave/{oid(lv, 'leaveId')}/approve", {"approvedBy": f"{a_fn} {a_ln}",
         "remarks": "Get well soon"}, token=admin)
    call("POST", f"/staff/{oid(staff[1], 'staffId')}/leave", {"schoolId": sid, "leaveType": "CASUAL",
         "startDate": d(today + dt.timedelta(days=8)), "endDate": d(today + dt.timedelta(days=10)),
         "reason": "Sister's wedding in Lucknow"}, token=admin)

    for title, body in ANNOUNCEMENTS:
        call("POST", "/announcements", {"schoolId": sid, "title": title, "body": body}, token=admin)

    seed_extras(admin, sid, year_id, dt.date(2026, 4, 1), class_refs)
    seed_exams(admin, sid, year_id, class_refs)
    print(f"[{b['city']}] {len(students)} students, {len(staff)} staff, {paid} payments, {marked} attendance marks")
    return school["databaseName"]


def main():
    super_token, _ = login(SUPER_EMAIL, PW["super"])
    print("super admin login OK")
    schools = call("GET", "/schools", token=super_token)
    schools = schools.get("content", schools) if isinstance(schools, dict) else schools
    by_name = {x.get("name"): x for x in schools or []}
    plans = call("GET", "/subscription-plans", token=super_token) or []
    codes = []
    for b in BRANCHES:
        name = f"Mother's Goose Play School - {b['city']}"
        if name in by_name:
            admin, profile = try_login(b["admin"][2], PW["admin"])
            if not admin:
                raise RuntimeError(f"{name} exists but is incomplete; run ./seed_demo.sh --remove first")
            extras_for_existing(admin, profile.get("schoolId") or by_name[name].get("schoolId"), b)
            print(f"[{b['city']}] already seeded - extras refreshed")
            codes.append(by_name[name].get("databaseName"))
        else:
            codes.append(seed_branch(super_token, b, plans))

    # Public enquiries from the website, with the office's follow-up on most of them.
    existing = call("GET", "/enquiries?size=1000", token=super_token) or []
    existing = existing.get("content", existing) if isinstance(existing, dict) else existing
    have = {e.get("fullName") for e in existing}
    rng = random.Random("enq")
    for name, cls_, q, status, notes in ENQUIRIES:
        if name in have:
            continue
        e = call("POST", "/enquiries", {"fullName": name, "email": f"{name.split()[-1].lower()}.{rng.randint(10, 99)}@example.com",
                 "mobileNumber": phone(rng), "studentClass": cls_, "query": q}, host=PUBLIC_HOST)
        if status != "NEW":
            call("PATCH", f"/enquiries/{oid(e, 'id', 'enquiryId')}", {"status": status, "notes": notes}, token=super_token)
    login(TEACHER_EMAIL, PW["teacher"])
    login(PARENT_EMAIL, PW["parent"])
    print(f"SCHOOL_CODE={codes[0]}")
    print("DONE")


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as e:
        print("FAILED:", e, file=sys.stderr)
        sys.exit(1)
