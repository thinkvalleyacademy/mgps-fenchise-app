# Daily Curriculum (Academic Planner)

Day-by-day lesson plans per class, seeded from the built-in Mother Goose curriculum and edited per school.
Requirement background: `docs/archive/YEARLY_SCHEDULE_REQUIREMENT.md`.

## Tracks

| Track | Classes |
| --- | --- |
| `PLAY_NURSERY` | Playgroup and Nursery (Playgroup runs a lighter version; see each week's `trackNote`) |
| `LKG` | LKG |
| `UKG` | UKG |

## Data model (tenant DB, migration `tenant/V7`)

`curriculum_weeks` (theme shared by all classes) → `curriculum_class_weeks` (per class outcome and checklist)
→ `curriculum_day_plans` (per class per weekday, status) → `curriculum_periods` (P1..Pn).

A day plan becomes `customized` when its title, home connection or periods are edited. Re-running the
library load never overwrites customized or completed days, so it is safe to run after each app release to
pick up newly written weeks.

## Library content

```
mgpsfren-backend/src/main/resources/curriculum/mgps/
  calendar.json                 38 teaching weeks: weekNo, month, phase, theme, title, gapWeeksBefore
  tracks/{TRACK}/week-NN.json   one file per written week per track
```

Standards: NCF-FS 2022 (domains and curricular goals CG-1 to CG-13), Aadharshila 2024 (year phases:
`INITIATION` weeks 1-4, `EXPLORATION` weeks 5-32, `REINFORCEMENT` weeks 33-38) and NCERT Learning Outcomes
(weekly observation checklist). Every period's `learningDomain` is `<Domain> · CG-n`, every checklist item ends
with `(CG-n)`, and periods are play blocks, not textbook subjects. Play/Nursery/LKG files use no worksheets.

`gapWeeksBefore` is the number of non-teaching weeks before that week (summer, Diwali, winter break).
Schools adjust real dates afterwards with the shift endpoint.

Week file shape:

```json
{
  "weekNo": 1, "title": "This Is Me",
  "learningOutcome": "...", "assessmentChecklist": ["..."], "trackNote": "...",
  "days": [
    { "day": "MONDAY", "title": "...", "homeConnection": "...",
      "periods": [
        { "periodNo": 1, "subject": "English", "learningDomain": "Language and literacy",
          "topic": "...", "objective": "...", "materials": "...", "steps": ["..."],
          "assessment": "...", "durationMinutes": 35 } ] } ]
}
```

`CurriculumLibraryTest` validates every file (5 weekdays, required fields), so a broken file fails CI.

## API

| Method | Path | Who |
| --- | --- | --- |
| GET | `/curriculum/library` | CURRICULUM_VIEW |
| POST | `/curriculum/load` `{schoolId, academicYearId, firstMonday, classes:[{classId, track}]}` | admin, principal |
| GET | `/curriculum/weeks?schoolId&academicYearId` | CURRICULUM_VIEW |
| GET | `/curriculum/weeks/{weekId}?classId` | CURRICULUM_VIEW, not parents |
| GET | `/curriculum/weeks/{weekId}/parent-summary?classId` | CURRICULUM_VIEW |
| GET | `/curriculum/day?schoolId&classId&date` (default today) | CURRICULUM_VIEW, not parents |
| PUT | `/curriculum/weeks/{weekId}` `{theme, title}` | admin, principal |
| POST | `/curriculum/weeks/{weekId}/shift` `{weeks}` | admin, principal |
| PUT | `/curriculum/class-weeks/{id}` | CURRICULUM_MANAGE |
| PUT | `/curriculum/days/{dayPlanId}` | CURRICULUM_MANAGE |
| POST | `/curriculum/days/{dayPlanId}/complete` `{completed, teacherNote}` | CURRICULUM_MANAGE |
| PUT/DELETE | `/curriculum/days/{dayPlanId}/periods/{periodNo}` | CURRICULUM_MANAGE |
| PATCH | `/curriculum/periods/{periodId}/done` `{done}` | CURRICULUM_MANAGE |

CURRICULUM_MANAGE: school admin, principal, teacher. CURRICULUM_VIEW: those plus parent and staff.

On top of the permissions, `AccessScopeService` limits teachers to their assigned classes and parents to their children's classes for every day, week, parent-summary and edit call.
