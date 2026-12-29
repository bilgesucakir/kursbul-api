# 32: Attendance, Yoklama (club management step M3)

> Built 2026-12-07 on `feature/attendance-m3` (V31). Plan and owner decisions: [doc 29](29-club-management-plan.md) (section 5, Q-Q, Q-H, Q-I). Data: [doc 12](12-data-model.md) (`attendance_session`, `attendance_entry`). Students and enrolments: [doc 30](30-api-students.md). Excel exports in general: [doc 24](24-api-exports.md). Code: `controller/attendance`, `service/attendance` (+ `impl`), `dto/attendance`, `entity/attendance`, `repository/attendance`, `mapper/attendance`, `util/attendance/AttendanceRules`.

> **API gaps closed 2026-12-10 (`feat/api-gaps-club`, no migration):** a student's attendance across the kurum's courses (section 1a), a `studentId` filter on the course list and a course summary (section 1b), a provider-wide Excel export (section 5), and the duplicate-time error now names the yoklama that holds the time (section 2).

A **yoklama** is one lesson of one course: a **date and time picked by the kurum, kept to the second**. The kurum ticks the students who came; everybody else on the list is absent. Each student can have a short note (mainly for absent ones). A yoklama can be opened and corrected later (logged) or deleted, and a course's yoklamas can be exported to Excel for a day or a date range. Aidat and equipment are later steps (M4, M5); the veli side (reading the attendance of a linked student) is not in this step.

## 1. Endpoints

All under `/api/v1/providers/{providerId}/courses/{courseId}/attendance`. Who: **OWNER and STAFF of that provider** (`@access.isProviderMember`). An admin and every other account get 403 `FORBIDDEN`, also for ids that do not exist. A course that is not the provider's is 404 `COURSE_NOT_FOUND`; a session of another course or provider is 404 `ATTENDANCE_NOT_FOUND`. Create, update and delete need the entitlement `ATTENDANCE` (section 4).

| Route | Answer |
|---|---|
| `GET /roster?at=` | 200 `{date, students[{id, firstName, lastName, passive}]}`: the students with an enrolment open on the **Turkish day** of `at` (ISO instant, default now), sorted by name |
| `POST /` `{heldAt, entries?[{studentId, present, note?}]}` | 201 the yoklama (as `GET /{sessionId}`) |
| `GET /` filters `studentId`, `from`, `to` (dates, both included, Turkish days), `page`, `size` (max 100) | 200 page, **newest first**: `id, courseId, heldAt, heldDate, heldTime, presentCount, absentCount, createdByName, updatedByName, createdAt, updatedAt, studentPresent`. With `studentId` only the yoklamas that hold a mark of that student are listed and `studentPresent` says whether he or she was present (null without the filter); `presentCount` / `absentCount` stay those of the whole yoklama. A student of another kurum or an unknown id is 404 `STUDENT_NOT_FOUND` |
| `GET /summary` filters `studentId`, `from`, `to` | 200 `{sessionCount, presentCount, absentCount}` (section 1b) |
| `GET /{sessionId}` | 200 `id, courseId, version, heldAt, heldDate, heldTime, presentCount, absentCount, createdByName, updatedByName, createdAt, updatedAt, entries[{studentId, firstName, lastName, passive, present, note}]` (entries sorted by name) |
| `PUT /{sessionId}` `{version, heldAt, entries?}` | 200 the corrected yoklama; 409 `STALE_VERSION` when the version moved |
| `DELETE /{sessionId}` | 204; the entries go with it |
| `GET /export?from=&to=&acknowledgeKvkk=true` | 200 `.xlsx` of this course (section 5) |
| `GET /api/v1/providers/{providerId}/attendance/export?courseId=&from=&to=&acknowledgeKvkk=true` | 200 `.xlsx` of all courses of the kurum (section 5) |
| `GET /api/v1/providers/{providerId}/attendance/count` | 200 `{sessions}`: how many yoklamas the kurum has over all courses; 0 = nothing to export, so the apps disable the download button |

`heldAt` is an ISO 8601 instant (`2026-03-10T12:30:15Z`, or with an offset). Responses show it as the UTC instant **and** on the Turkish clock: `heldDate` (`2026-03-10`) and `heldTime` (`15:30:15`). `createdByName` / `updatedByName` are the manager's first and last name, or null when that account has been deleted.

### 1a. One student's attendance across the courses (provider-scoped)

`GET /api/v1/providers/{providerId}/students/{studentId}/attendance?courseId=&from=&to=&page=&size=`. Who: OWNER and STAFF of that provider (`@access.isProviderMember`); an admin and every other account get 403 `FORBIDDEN`. A student of another kurum (or an unknown id) is 404 `STUDENT_NOT_FOUND`, a `courseId` that is not the provider's is 404 `COURSE_NOT_FOUND`. There is no `/me` or account-side URL. A read: **never gated** by the plan. The student may be PASSIVE (the history stays readable).

- Filters: `courseId` (one course; default all courses of the kurum), `from` / `to` (Turkish calendar days, both included, either may be left out; `from` after `to` is 400 `INVALID_PERIOD`), `page` (default 0), `size` (default 20, 1 to 100).
- Answer 200 `{summary{sessionCount, presentCount, absentCount}, items[], page, size, totalElements, totalPages}`. `items` are the student's marks, **newest first**: `sessionId, courseId, courseName, heldAt, heldDate, heldTime, present, note` (the kurum's own note, as in the yoklama itself). `summary` counts **every mark that matches the filters**, not only the page; `sessionCount` is the number of yoklamas the student has a mark in, so `presentCount + absentCount == sessionCount`. A student with no marks gets an empty page and zeros.

### 1b. Course list by student and course summary

- `GET .../courses/{courseId}/attendance?studentId=` keeps only the yoklamas with a mark of that student (table above). It is an **exact student filter** (an id), not a free-text name search: the client picks the student from the roster or the student list.
- `GET .../courses/{courseId}/attendance/summary?studentId=&from=&to=` answers 200 `{sessionCount, presentCount, absentCount}`. Without `studentId` it counts the whole course in the range: `sessionCount` = the yoklamas of the course (also those with an empty roster), `presentCount` / `absentCount` = the **marks** of all students (one student in one yoklama is one mark). With `studentId` it counts that student's marks only (`sessionCount == presentCount + absentCount`). `from` after `to` is 400 `INVALID_PERIOD`; a foreign student is 404 `STUDENT_NOT_FOUND`. Never gated.

## 2. Rules

- **Time:** the fraction of a second is cut, the seconds are kept (`...15.987Z` is stored as `...15Z`). The time must be after 2000-01-01 and **at most one day in the future** (400 `ATTENDANCE_TIME_INVALID`). Past dates are free: the kurum may enter an old lesson later.
- **Unique per course and time:** a second yoklama of the course at the same second is 409 `ATTENDANCE_ALREADY_EXISTS` (the unique index is the last guard against two requests racing). The error body names the yoklama that holds the time, like `EQUIPMENT_ALREADY_EXISTS` does: `details.existing = {id, heldAt, heldDate, heldTime}` (ids and times only, so the screen can open it). It is the same for a correction that moves a yoklama onto the time of another one. Only in the rare race where two requests pass the check together the 409 carries no `details` (the database has already refused the insert, so nothing can be looked up). A second lesson on the same day at another time is a normal second yoklama, and another course may use the same moment.
- **Roster = enrolment open on that day** (doc 30): `start_date <= day` and (`end_date` is null or `end_date >= day`), both days included, the day being the Turkish calendar day of `heldAt`. PASSIVE students that were enrolled that day stay on the roster (`passive: true`).
- **Create:** every listed `studentId` must be on the roster of that day, else 400 `STUDENT_NOT_ENROLLED` (also for a student of another kurum or an unknown id, with the same answer) and nothing is saved. A student listed twice is 400 `ATTENDANCE_DUPLICATE_STUDENT`. **Roster students that are not listed are saved absent**, so every yoklama holds the whole roster; `entries` may be empty or left out (everybody absent). `present` is required for a listed student.
- **Note:** optional, trimmed, a blank note is none, at most 500 characters (400 `VALIDATION_FAILED`). It may be written for a present student too.
- **Update = full replace** of time and entries, with the `version` that was read (a change of the entries alone also moves the version and `updatedAt`). The new time may not be another yoklama's (409 `ATTENDANCE_ALREADY_EXISTS`). A listed student must be on the roster of the (new) day **or already be in this yoklama** (so an enrolment that was edited later does not lock an old yoklama). Roster students that are left out become absent without a note; students that are in the yoklama, not listed and no longer on the roster are **removed**.
- An archived or draft course may have yoklamas (the course status is not checked); a course with yoklamas is deleted together with them, but a course with students cannot be deleted at all (doc 30).

## 3. Activity log (doc 11)

Target `ATTENDANCE_SESSION` (the session id); actions `ATTENDANCE_CREATED {courseId, present, absent}`, `ATTENDANCE_UPDATED {courseId, heldAtChanged, entriesChanged}`, `ATTENDANCE_DELETED {courseId}`, and `EXPORT_ATTENDANCE` (target `COURSE`; `{from, to, sessions, rowCount}`). Numbers, ids and dates only: never a name or a note. The owner sees them in the provider history; STAFF history shows course and application targets only (so `EXPORT_ATTENDANCE` yes, the session entries no), like the student entries.

## 4. Plan gate

Entitlement **`ATTENDANCE`** (V31): on for `PRO`, `FREE_PERIOD`, `DEFAULT`; off for `STARTER` ([doc 27](27-api-membership.md)). With `kursbul.membership.enforce` on, **create, update and delete** need it: 403 `PLAN_FEATURE_NOT_INCLUDED`. **Reads are never gated** (roster, list, one yoklama), so after a downgrade the records stay readable (doc 29 Q-I). With enforcement off every provider counts as PRO.

**The export is a read**, so it is not gated by `ATTENDANCE`. Doc 24 says every Excel export needs `EXPORT_EXCEL` (on for every plan, STARTER too), so the export needs exactly that, through the same check point (`StatsEntitlements.requireStats(..., EXPORTS)`) as the applicant list. Result: after a downgrade the kurum can still download its old attendance.

## 5. Excel export (doc 24 style)

`GET .../attendance/export?from=2026-03-01&to=2026-03-31&acknowledgeKvkk=true`

- `from` required (a date), `to` optional (default `from`: one day), **at most 366 days** both ends included, `from` not before 2000: otherwise 400 `EXPORT_RANGE_INVALID`. More than 50 000 rows: 400 `EXPORT_TOO_LARGE` (choose a shorter range).
- **`acknowledgeKvkk=true` is required** (400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`), like the applicant list: the file has the names of children and the kurum's notes. The check runs before anything is read and logged.
- Sheet **`Yoklama`**: columns `Tarih` (a real date cell, `dd.mm.yyyy`), `Saat` (text `HH:mm:ss`, Turkish time), `Öğrenci` (`First Last`), `Durum` (`Geldi` / `Gelmedi`), `Not`. **One row per student per yoklama**, sorted by date-time (oldest first) and then by name (first name, then last name, Turkish letters folded). Sheet **`Bilgi`**: the KVKK warning, the course name, the range, the date, the number of yoklamas and rows, "Saatler Türkiye saatidir".
- File name `yoklama-<course-slug>-<day>.xlsx`; the sheets and the look are in [doc 24](24-api-exports.md) section 4a (ASCII, at most 40 characters of the course name, no student data), `Content-Type` the xlsx type, `Content-Disposition: attachment`, `Cache-Control: no-store`, no token in the URL.
- **Formula injection:** every text from a person is a string cell, never part of a formula and a text starting with `=`, `+`, `-`, `@`, tab, CR or LF gets a leading apostrophe (same `XlsxSheet` / `SafeText` as doc 24). Tests check the apostrophe, the cell types and the sheet XML.
- Rate limit: the shared 30 exports an hour per account; refused requests (403, 404, 400) do not use the budget. Plan: `EXPORT_EXCEL`.
- **Language:** Turkish headers only. Doc 24 exports have no language switch (the sheet and header names are Turkish whatever the account language), so there is no English variant either.
- **Provider-wide export (built 2026-12-10):** `GET /api/v1/providers/{providerId}/attendance/export?from=&to=&courseId=&acknowledgeKvkk=true` for all courses of the kurum (`courseId` optional, narrows it to one course, 404 `COURSE_NOT_FOUND` for a foreign one). OWNER and STAFF only (admin and other accounts 403). The same rules as the course export: `from` required, `to` default `from`, at most 366 days, 50 000 rows, `acknowledgeKvkk=true`, `EXPORT_EXCEL`, the shared 30 exports an hour, Turkish headers only, formula-injection guard, `Cache-Control: no-store`. The sheet `Yoklama` has one more column: `Tarih`, `Saat`, **`Kurs`**, `Öğrenci`, `Durum`, `Not`; one row per student per yoklama, sorted by date-time, then course name (Turkish letters folded), then student name. The course export keeps its five columns unchanged. Sheet `Bilgi` says `Tüm kurslar` (or the course name when narrowed). File name `kursbul-yoklama-<from>[-<to>].xlsx` (with `courseId`: `kursbul-<course-slug>-yoklama-...`). Activity log `EXPORT_ATTENDANCE` with target `PROVIDER` (the provider id; target `COURSE` when `courseId` is given), details `{from, to, sessions, rowCount}`: the owner sees it in the history, STAFF history shows course and application targets only (so a provider-target export is owner-visible only, like the provider-wide dues export).

## 6. Error codes

| Status | Code |
|---|---|
| 400 | `ATTENDANCE_TIME_INVALID`, `STUDENT_NOT_ENROLLED`, `ATTENDANCE_DUPLICATE_STUDENT`, `INVALID_PERIOD` (list, summary and student route: from after to), `EXPORT_RANGE_INVALID`, `EXPORT_TOO_LARGE`, `KVKK_ACKNOWLEDGEMENT_REQUIRED`, `VALIDATION_FAILED` (missing `heldAt` or `version`, a note over 500 characters, more than 1000 entries), `INVALID_REQUEST` (unknown field) |
| 401 | `UNAUTHENTICATED` |
| 403 | `FORBIDDEN` (not a manager of the provider; admins too), `PLAN_FEATURE_NOT_INCLUDED` (writes need `ATTENDANCE`, the export needs `EXPORT_EXCEL`; enforcement on) |
| 404 | `COURSE_NOT_FOUND`, `ATTENDANCE_NOT_FOUND`, `STUDENT_NOT_FOUND` (student route, `studentId` filter and summary), `PROVIDER_NOT_FOUND` |
| 409 | `ATTENDANCE_ALREADY_EXISTS` (with `details.existing`), `STALE_VERSION` |
| 429 | `TOO_MANY_REQUESTS` (export limit) |

## 7. Privacy (KVKK, doc 07)

- Deleting a **student**, a **course** or a **provider** deletes the attendance rows (database cascades). Deleting an **account** sets `created_by` / `updated_by` to null (the kurum keeps the yoklama as data controller).
- **Download my data** ([doc 17](17-api-users.md)): each `linkedStudents` entry has an `attendance` list with `sessionId, courseId, courseName, heldAt, present` (decision below). The kurum's **note is not included**, the same rule as the kurum's private student note in M1: the note is the kurum's own text about the student (often a reason for absence told by phone), the kurum is the data controller, and the linked account asks the kurum for it.
- No health data: the note is free text, and the UI should say not to write medical details in it (doc 29 Q-F).

## 8. Migration V31

Tables `attendance_session` (id, course_id FK cascade, held_at timestamptz, created_by / updated_by FK account set null, created_at, updated_at, version; **unique (course_id, held_at)**, which also serves "the list of a course newest first" and the export range) and `attendance_entry` (session_id FK cascade, student_id FK cascade, present boolean, note varchar 500; PK (session_id, student_id); index on `student_id` for "all yoklama of a student" and the cascade of a deleted student). The entitlement key `ATTENDANCE` is added to the check constraint and seeded (`DEFAULT`, `PRO`, `FREE_PERIOD` on, `STARTER` off). No backfill.

## 9. Decisions where the docs were silent

- `updated_by` was added next to `created_by` (the list shows "created / updated by name").
- A new yoklama may be dated up to **one day** ahead (a lesson tomorrow, a clock that is a bit off), nothing earlier than 2000.
- `heldAt` is an instant (like every other date-time in the API); the Turkish `heldDate` and `heldTime` are added to the answers so clients do not have to convert.
- The roster day is the Turkish calendar day of the instant, also for rows after midnight UTC.
- The correction is a full replace (a PUT), and keeps students that are already in the yoklama even when their enrolment changed later.
- The export asks for `acknowledgeKvkk=true` (names of children), has a row cap of 50 000 and a plan check of `EXPORT_EXCEL`, not `ATTENDANCE`.
- The kurum's note is not in "download my data" (M1 rule).
- Not built: the veli side (a linked account reading its student's attendance: `GET /accounts/{accountId}/students/{studentId}/attendance`; the data is only in "download my data" for now), a grid sheet (students x dates) and attendance rates (doc 29 "later maybe"), push notifications for absences (M7).

## 10. Tests

`AttendanceApiTest` (roster edges and Turkish name order, passive flag, create with missing students absent, seconds kept and the fraction cut, empty entries, not-enrolled and foreign students refused with nothing saved, duplicate time, same day other time, time limits, note length, list order and counts and filters, correction with version and conflicts, a student kept after an enrolment edit, delete, log without names, admin and foreign manager refused, cascades of student / course / provider, "download my data" without the note, export content and order and Geldi / Gelmedi and formula escaping, one day export and range limits, KVKK flag, access and 404), `AttendancePlanGateTest` (free period and PRO write, STARTER only reads and exports), and the attendance routes in `IdorMatrixTest` (foreign provider id 403 for everyone else, foreign course and foreign or other-course session 404, anonymous 401).

`AttendanceGapsTest` (2026-12-10): the duplicate-time error with `details.existing` on create and on a correction, one student's attendance across two courses (order, filters, paging, summary over all matches, note, empty student), the student route for the own team only (admin, other kurum, anonymous, foreign student, foreign course), the course list with `studentId` and `studentPresent`, the course summary (all students, one student, range, an empty roster), and the provider-wide export (course column, order, formula guard, narrowing to one course, activity log target, KVKK flag, range errors, 403 / 404 / 401). `AttendancePlanGateTest` also checks that the summary, the student route and the provider-wide export still work after a downgrade. `IdorMatrixTest` has the four new routes (foreign provider id 403, foreign course or student 404, anonymous 401, STAFF reads).
