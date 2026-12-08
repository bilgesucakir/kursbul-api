# 11: Activity Log (history of changes)

> **Built so far:** the `ActivityLogService`, written in the same transaction as the change, for providers, members, locations ([doc 15](15-api-providers.md)) and courses ([doc 16](16-api-courses.md)); auth events as in [doc 13](13-auth.md). Entries hold names of changed fields only, no values. **Step 9a:** the provider history endpoint (`GET /providers/{providerId}/activity`, [doc 22](22-api-stats-and-activity.md)). **Step 9b ([doc 23](23-api-admin.md)):** admin entries (`ADMIN_LOGIN`, report handling, provider / account / course / message moderation, views of a report, an account and a provider, the account lookup) and the admin view of the whole log (`GET /admin/activity`). **Step 9c ([doc 24](24-api-exports.md)):** export entries (`EXPORT_APPLICANTS`, `EXPORT_STATS`, `EXPORT_SUMMARY`: course id or period, row count, flags; never a value from the file). **KVKK step (2026-12-05):** the nightly clean-up job writes `RETENTION_RUN` (actor role `SYSTEM`, counts only); new user entries `ACCOUNT_EMAIL_CHANGED`, `ACCOUNT_SESSION_REVOKED` (target `SESSION`) and `ACCOUNT_DATA_EXPORTED` (section counts only); `ACCOUNT_PROFILE_UPDATED` lists `language` among the changed fields. None of them holds an email, name, code, token or IP. Users see nothing, so there is no user-side history. The examples below are written with sports courses but apply to every course type.

**Every meaningful action is recorded** (decided 2026-11-28): by users, by providers and by platform admins. It works like a changelog or audit trail: who did what, to what, and when. Used for:
- history views for providers and the admin (a course's change history, what happened to an application)
- disputes and support ("I never withdrew!" → check the log)
- security (spotting misuse, e.g. mass exports)
- stats (doc 10), counted from the same events

## What is logged

### User actions
| Action | Example entry |
|---|---|
| Account created / deleted | "Account created" |
| Application submitted | "Applied to *Volleyball 8–12 (girls)*" or "Applied to *Piyano (birebir)*" |
| Application withdrawn | "Withdrew application" |
| Left a course | "Left the course" |
| Profile changed | "Changed phone number" (the field name only, **not** the old / new value) |
| Consent given / withdrawn | KVKK consents, with the consent text version |

### Provider actions (by owner / staff, the person is recorded)
| Action | Example entry |
|---|---|
| Course created / deleted | "Created course *Volleyball 13–17*" |
| Course **changed** | "Changed price: ₺1,500 → ₺1,750", "Changed schedule", "Changed age range 13–17 → 12–16" (**old → new** for course fields, which are public listing data) |
| Accepting applications on / off | "Closed applications" / "Opened applications" |
| Application status changed | "Moved to *waiting for tryout*" (sports), "Rejected (reason: didn't attend the tryout)" |
| Tryout details entered / changed (sports only) | "Set tryout: 14 Dec 10:00, Kadıköy" |
| Student removed from course | "Removed student (reason: …)" |
| Announcement / event posted, edited, deleted | |
| Location / provider page changed | old → new for public fields |
| Manager added / removed, role changed | "Added staff member", "Made X owner" |
| **Export made** | "Exported applicant list of *Volleyball 8–12* (health data is never exported)" |

### Admin / system actions
- Moderation actions, deletions on request, logins to admin tools. **Built (doc 23):** every admin action and every single view of a report, account or provider is recorded with actor role `ADMIN` (ids and fixed words only; the notes of provider-scoped actions are shown to that provider's team); admin logins as `ADMIN_LOGIN`. Deletions on request by an admin are not built.
- System events: e.g. an automatic status change, if any

## Who sees what (decided 2026-11-28)

| Viewer | Sees |
|---|---|
| **User** | ❌ **Nothing.** The log isn't shown to users. They see only the current status of their applications in Başvurularım. |
| **Provider owner / staff** | **Only their own provider's log:** their courses, applications and provider page, and who on the team changed what. Owners see every manager's actions, staff see course and application history. |
| **Platform admin** (the app owner) | **Everything**, across all providers and users, for support and security |

## Rules

- **Append-only.** Entries are never edited or deleted by users or providers. Only the system writes them.
- Each entry: timestamp, actor (user / manager / admin / system), actor role, action type, target (course, application…), and a small details field (e.g. old → new for public course fields, rejection reason).
- **No sensitive values in the log.** No height, weight or support-needs text, no passwords or tokens, and no old / new values of personal profile fields (only "phone changed").
- The log is **not** the same as application logs (debug / server logs). Those still contain no personal data at all (CLAUDE.md privacy rule).

## KVKK and deletion

- ✅ **When a user deletes their account, their activity log entries are deleted too** (decided 2026-11-28), together with their applications (doc 07). This covers entries where the user was the actor (applied, withdrew, left…) and provider entries about that user's applications. The provider's history then no longer shows them.
- Stats already aggregated (anonymous counts, doc 10) stay, since they contain no personal data. So past monthly numbers don't change.
- When a provider is deleted, its course history is deleted or anonymised the same way (decide in phase 2, with open question #23).
- ✅ **Retention: 2 years**, then deleted by a nightly job (decided 2026-11-28; built 2026-12-05, see [doc 07](07-privacy-kvkk.md)).
- Security-relevant entries (exports, role changes, admin actions) may need longer retention. Decide with the legal check.

## Technical notes (phase 2–3)

- One `activity_log` table (or an event table), written in the **same transaction** as the change, so the log can't miss a change or record one that didn't happen.
- Index by target (course / application id) and time, for timelines.
- Stats (doc 10) can be computed from these events plus the anonymous search / view events.
- **Course joins (M6, [doc 31](31-api-course-joins.md)):** target `COURSE_JOIN` with `COURSE_JOIN_SUBMITTED`, `COURSE_JOIN_WITHDRAWN`, `COURSE_JOIN_ACCEPTED`, `COURSE_JOIN_REJECTED`, `COURSE_JOIN_EXPIRED`; target `COURSE` with `COURSE_JOIN_CODE_CREATED`, `COURSE_JOIN_CODE_UPDATED`, `COURSE_JOIN_CODE_RENEWED`. Details hold ids and flags only, never the code, a name, a phone or the reject reason.
- **Attendance (M3, [doc 32](32-api-attendance.md)):** target `ATTENDANCE_SESSION` with `ATTENDANCE_CREATED`, `ATTENDANCE_UPDATED`, `ATTENDANCE_DELETED`; target `COURSE` with `EXPORT_ATTENDANCE`. Details hold ids, counts and dates only, never a student name or a note.
- **Dues (M4, [doc 33](33-api-dues.md)):** target `DUES_PAYMENT` with `DUES_RECORDED` (`via` SINGLE, BULK or MULTI), `DUES_CORRECTED` (old and new amount and paid-on date, changed field names), `DUES_CANCELLED`; target `COURSE` or the provider with `EXPORT_DUES`. Details hold ids, enum values, dates and money values only, never a name, a note or the cancel reason. `STUDENT_ENROLMENT_UPDATED` lists `personalAmount` as a changed field name (never the value) and the enrolment create and join accept log `keptDiscountedPrice`; `STUDENT_DELETED` counts `duesRecords`.
- **Equipment (M5 + M2, [doc 34](34-api-equipment.md)):** target `EQUIPMENT_ITEM` with `EQUIPMENT_CREATED` (`quantity`), `EQUIPMENT_UPDATED` (changed field names), `EQUIPMENT_DELETED`, `EQUIPMENT_QUANTITY_INCREASED` (`quantity`, `oldTotal`, `newTotal`), `EQUIPMENT_ADJUSTED` (`delta`, `reason`, `oldTotal`, `newTotal`), `EQUIPMENT_GIVEN` (`returnable`, `loanCount`, `totalQuantity`, `via` STUDENTS or COURSE, `courseId`), `EQUIPMENT_RETURNED` (`loanId`, `quantity`, `condition`), `EQUIPMENT_IMPORTED` (`created`, `increased`, `skipped`, `addedQuantity`); target provider with `EXPORT_EQUIPMENT` (`openLoans`, `items`). Details hold ids, counts, numbers and enum values only, never an item name, a student name or a note. `STUDENT_DELETED` counts `equipmentLoans`.
