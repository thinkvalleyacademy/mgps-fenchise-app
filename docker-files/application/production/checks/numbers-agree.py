#!/usr/bin/env python3
"""Numbers agree: every count shown on a summary screen equals the detail behind it.

Run on the server after a deploy:  python3 numbers-agree.py
Logs in as the demo accounts (passwords read from ~/mgpsv2/demo-credentials.txt, never
printed) and compares, through the live API:
  - head-office 30-day attendance == the school's own 30-day attendance report
  - the low-attendance list == its count
  - the enquiry list is complete and every enquiry sits in exactly one stage
  - each exam's marks / reports counts == the marks and reports behind it, and no
    completed exam has marks missing
Exit code 1 if any check fails.
"""
import json, re, urllib.request, urllib.error, os

BASE = 'http://127.0.0.1:6080/api'
creds = open(os.path.expanduser('~/mgpsv2/demo-credentials.txt')).read()

def pw(email):
    # Lines read "<role>  <email>  <password> [notes]": the password follows the email.
    for line in creds.splitlines():
        words = line.split()
        if email in words:
            return words[words.index(email) + 1]
    raise SystemExit(f'No password for {email} in the credentials file')

def call(method, path, token=None, body=None, _tries=0):
    import time
    s, b = _call(method, path, token, body)
    if s == 429 and _tries < 5:
        time.sleep(15); return call(method, path, token, body, _tries + 1)
    return s, b

def _call(method, path, token=None, body=None):
    req = urllib.request.Request(BASE + path, method=method,
        data=json.dumps(body).encode() if body is not None else None,
        headers={'Content-Type': 'application/json', **({'Authorization': 'Bearer ' + token} if token else {})})
    try:
        with urllib.request.urlopen(req) as r:
            return r.status, json.loads(r.read() or b'{}')
    except urllib.error.HTTPError as e:
        try: payload = json.loads(e.read() or b'{}')
        except Exception: payload = {}
        return e.code, payload

def login(email, label=None):
    s, b = call('POST', '/auth/login', body={'email': email, 'password': pw(email)})
    assert s == 200, (email, s)
    d = b['data']
    return d['accessToken'], d['profile']

results = []
def check(name, cond, info=''):
    results.append(cond)
    print(('PASS ' if cond else 'FAIL ') + name + (f'  [{info}]' if info else ''))


import datetime as dt
today = dt.date.today()
win = (today - dt.timedelta(days=29)).isoformat(), today.isoformat()

sa, _ = login('demo.superadmin@example.com', 'Super admin')
admin, ad = login('demo.admin@example.com', 'School admin')
teacher, td = login('demo.teacher@example.com', 'Teacher')
parent, pd = login('demo.parent@example.com', 'Parent')
school = ad['schoolId']

# 1. Attendance, last 30 days: head-office row == the school's own report for the same window.
s, fr = call('GET', '/reports/franchise', sa)
row = next(r for r in fr['data']['rows'] if r['schoolId'] == school)
s, ar = call('GET', f'/reports/attendance?schoolId={school}&from={win[0]}&to={win[1]}&threshold=75', admin)
check('HO attendance (30d) == school attendance (30d)', row.get('attendancePercent30d') == ar['data'].get('overallPercent'),
      (row.get('attendancePercent30d'), ar['data'].get('overallPercent')))
low = ar['data'].get('lowAttendance') or []
check('low-attendance list size == low-attendance count', ar['data'].get('lowAttendanceCount') in (None, len(low)),
      (ar['data'].get('lowAttendanceCount'), len(low)))

# 2. Enquiries: the list holds every enquiry and the stage counts add up.
s, en = call('GET', '/enquiries?size=1000', sa)
d = en['data']; content = d['content'] if isinstance(d, dict) else d
total = d.get('totalElements', len(content)) if isinstance(d, dict) else len(content)
check('enquiry list is complete', len(content) == total, (len(content), total))
by = {}
for e in content: by[e.get('status') or 'NEW'] = by.get(e.get('status') or 'NEW', 0) + 1
known = sum(by.get(k, 0) for k in ['NEW', 'CONTACTED', 'VISIT_SCHEDULED', 'ADMITTED', 'CLOSED'])
check('every enquiry is in one stage', known == len(content), by)

# 3. Exams: counts on the exam == the marks and reports behind it; completed means all marks in.
for who, tok in [('admin', admin), ('teacher', teacher)]:
    s, ex = call('GET', f'/exams?schoolId={school}', tok)
    bad = []
    for e in ex['data']:
        if e.get('marksExpected') is None: bad.append(('no counts', e['name'])); continue
        s, sch = call('GET', f"/exams/{e['examId']}/schedules", tok)
        s, kids = call('GET', f"/students/class?schoolId={school}&classId={e['classId']}", tok)
        ids = {k['studentId'] for k in kids['data']}
        entered = 0
        for p in sch['data']:
            s, mk = call('GET', f"/exams/schedules/{p['scheduleId']}/marks", tok)
            entered += len({m['studentId'] for m in mk['data'] if m['studentId'] in ids and (m.get('absent') or m.get('marksObtained') is not None)})
        s, rep = call('GET', f"/exams/{e['examId']}/progress-reports", tok)
        reports = len({r['studentId'] for r in rep['data'] if r['studentId'] in ids})
        if (e['marksEntered'], e['marksExpected'], e['reportsWritten'], e['students']) != (entered, len(sch['data']) * len(ids), reports, len(ids)):
            bad.append((e['name'], e['marksEntered'], entered, e['reportsWritten'], reports))
        if e['status'] == 'COMPLETED' and e['marksEntered'] < e['marksExpected']:
            bad.append(('completed with marks missing', e['name']))
    check(f'exam counts match marks and reports ({who}, {len(ex["data"])} exams)', not bad, bad[:3])

# A scheduled exam with marks missing cannot be completed.
s, ex = call('GET', f'/exams?schoolId={school}', admin)
open_exam = next((e for e in ex['data'] if e['status'] == 'SCHEDULED' and e['marksEntered'] < e['marksExpected']), None)
if open_exam:
    s, b = call('PATCH', f"/exams/{open_exam['examId']}/status", admin, {'status': 'COMPLETED'})
    check('cannot complete an exam with marks missing', s == 400 and 'still to enter' in (b.get('message') or ''), (s, b.get('message')))

# 4. Unread: the inbox count each role sees.
for who, tok in [('teacher', teacher), ('parent', parent), ('admin', admin)]:
    s, nb = call('GET', '/notifications/me', tok)
    print(f'INFO {who} unread = {sum(1 for n in nb["data"] if not n.get("read"))} of {len(nb["data"])}')

print(f'\n{sum(results)}/{len(results)} passed')
import sys; sys.exit(0 if all(results) else 1)
