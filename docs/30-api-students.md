# 30: Students and enrolments (club management step M1)

> Built 2026-12-07 on `feature/students-m1` (V29). Plan and owner decisions: [doc 29](29-club-management-plan.md) (sections 2, 3, 9, 10). Data: [doc 12](12-data-model.md) (`student`, `course_enrolment`). Code: `controller/student`, `service/student` (+ `impl`), `dto/student`, `entity/student`, `repository/student`, `util/student/StudentRules`, `mapper/student`.

A **student** is one person of one kurum (provider); an **enrolment** is a student in a course. An accepted application creates both; the kurum can add students by hand. No health data lives on a student (doc 29 Q-F). Aidat, yoklama and equipment are later steps (M3 to M5).

## 1. Endpoints

All under `/api/v1/providers/{providerId}/students`. Who: **OWNER and STAFF of that provider** (`@access.isProviderMember`). An admin and every other account get 403 `FORBIDDEN`, also for ids that do not exist. Another provider's student, enrolment or course under your own provider id is 404. Writes need the entitlement `STUDENT_MANAGEMENT` (section 4).

| Route | Answer |
|---|---|
| `GET /` filters `courseId` (open enrolment in that course; a foreign course is 404), `status`, `source`, `appliedViaApp`, `q` (name, Turkish letters folded, max 100), `sort` `NAME_ASC` (default) / `NAME_DESC` / `NEWEST` / `AGE_ASC` (youngest first) / `AGE_DESC` / `COURSE_ASC` / `COURSE_DESC` (the first open course by name, or the filtered course; no open course last), ties by name (else 400), `page`, `size` (max 100) | 200 page of rows: `id, firstName, lastName, birthDate, age, status, source, appliedViaApp, linkedToAccount, openCourses[{id, name}], createdAt` |
| `GET /counts` filters `courseId` (a foreign course is 404), `source`, `appliedViaApp`, `q` (as in the list; **no** `status` filter, a `status` parameter is ignored) | 200 `{total, byStatus: {ACTIVE, PASSIVE}}`, every status present (0 when none), `total` their sum: the numbers of the status tabs, computed with the same filters as the list (so the tab numbers follow a course filter or a search) |
| `GET /{studentId}` | 200 all fields + `version`, `enrolments[]` (open first, then ended; `id, courseId, courseName, startDate, endDate, open, source, applicationId, firstDuesPeriodStart, personalAmount, createdAt` and the course's current price, see "Enrolment answer" below) |
| `POST /` | 201 a MANUAL student. Body: `firstName, lastName, birthDate` (required), `gender, schoolGrade (1-13), guardianFirstName, guardianLastName, guardianPhone, guardianEmail, guardianRelationship, studentPhone, studentEmail, note (max 1000), courseIds (max 20), courses (max 20)`. `courseIds` enrols in those courses with defaults (start today, regular price); **`courses`** takes options per course, the same fields as `POST /{studentId}/enrolments`: `[{courseId, startDate?, firstDuesPeriodStart?, keepDiscountedPrice?}]`. An id in both lists takes the entry of `courses`; the same course twice in `courses` is 400 `DUPLICATE_COURSE`; more than 20 distinct courses together is 400 `TOO_MANY_COURSES`. The checks of an enrolment (`INVALID_START_DATE`, `INVALID_FIRST_DUES_PERIOD`, course fit, archived, capacity `COURSE_FULL`, `NO_ACTIVE_DISCOUNT` for `keepDiscountedPrice`) run for every course **before anything is saved, in one transaction: one wrong course and no student and no enrolment is created**. `appliedViaApp` and `source` are not fields (400 `INVALID_REQUEST`, unknown field) |
| `PUT /{studentId}` | 200. The same fields plus `version` (required; 409 `STALE_VERSION`). A full replace of the editable form |
| `POST /{studentId}/status` `{status}` | 200. `ACTIVE` / `PASSIVE` |
| `DELETE /{studentId}` | 204, MANUAL students only; 409 `STUDENT_HAS_EQUIPMENT_OUT` while the student still has returnable equipment out ([doc 34](34-api-equipment.md)) |
| `POST /{studentId}/enrolments` `{courseId, startDate?, firstDuesPeriodStart?, keepDiscountedPrice?}` | 201 enrolment. `startDate` default today. `keepDiscountedPrice: true` stores the active discounted price as `personalAmount` (409 `NO_ACTIVE_DISCOUNT` when the course has none, [doc 33](33-api-dues.md) section 10) |
| `POST /{studentId}/enrolments/{enrolmentId}/end` `{endDate?}` (body optional) | 200 enrolment. `endDate` default today |
| `PUT /{studentId}/enrolments/{enrolmentId}` `{startDate, firstDuesPeriodStart?, personalAmount?}` | 200 enrolment (`null` clears the first dues period and the personal amount; `personalAmount` above 0, at most 1 000 000, 2 decimals, 400 `VALIDATION_FAILED`; 400 `PERSONAL_AMOUNT_ON_FREE_COURSE` on a free course; logged by field name) |

### Enrolment answer (EnrolmentResponse)
Every enrolment answer (student detail, enrol, end, update, create) carries the course's current price, as in the course list ([doc 16](16-api-courses.md)), so the student page needs no course list: `courseFree`, `coursePriceAmount`, `courseCurrency`, `courseBillingPeriod` (null for a free course), `courseDiscountedPriceAmount` (the price after the discount) and `courseHasActiveDiscount` (the discount runs today, Turkish calendar). The student's own amount stays `personalAmount` (null = the regular price).

## 2. Rules

- **Under 18** (on today, Turkish calendar): guardian first name, last name and a phone **or** an email are required (400 `GUARDIAN_REQUIRED`). The student's own phone and email are only for **18 and over** (400 `STUDENT_CONTACT_ADULT_ONLY`). Adults: no guardian required (may be given). Phones are normalised to `+90XXXXXXXXXX` (400 `INVALID_PHONE`), emails lower-cased. Birth date: 1900 or later, not in the future (400 `INVALID_BIRTH_DATE`).
- **Course fit** (hard block, the application form rules of doc 03, checked when the student is enrolled, also in `POST` with `courseIds`; the whole request fails and nothing is saved): EDUCATION needs a grade (400 `GRADE_REQUIRED`) inside the course range (`GRADE_OUT_OF_RANGE`); other types check the age band (`AGE_OUT_OF_RANGE`); SPORTS courses with a gender rule need the student's gender (`GENDER_REQUIRED`) and a match (`GENDER_MISMATCH`). Edits to a student later do not re-check old enrolments.
- **Capacity:** the places taken in a course are its **open enrolments**, whatever their source (decision Q-B). Enrolling by hand into a full course is 409 `COURSE_FULL` (the course row is locked while counting). A course without capacity has no limit. **Accepting an application is not blocked by capacity** (as before, doc 05: "Capacity isn't counted automatically"; there was no count on accept to change). The backfill makes the counts equal to the number of `ACCEPTED` applications.
- **One open enrolment per course and student** (409 `ALREADY_ENROLLED`, also guarded by a partial unique index). An archived course takes no new students (409 `COURSE_ARCHIVED`); drafts do. A PASSIVE student cannot be enrolled (409 `STUDENT_PASSIVE`). Dates: start not before 2000 and at most a year ahead (400 `INVALID_START_DATE`); first dues period not before 2000 (400 `INVALID_FIRST_DUES_PERIOD`); end date not before the start or in the future (400 `INVALID_END_DATE`).
- **`appliedViaApp` / `source` never change:** no request field, no setter after create, the columns are not updatable, and the database checks `applied_via_app = (source = 'APPLICATION')`. `JOIN_CODE` is used since M6: a student created when a kurum member accepts a pending join ([doc 31](31-api-course-joins.md)); matching an existing student to a join changes neither field.
- **Delete:** only MANUAL students. 409 `STUDENT_FROM_APPLICATION` for a student that came from an application (make it PASSIVE instead); 409 `STUDENT_NOT_MANUAL` for any other non-manual source. The enrolments go with the student, and so do the closed and given-away equipment loans; open returnable loans block the delete (409 `STUDENT_HAS_EQUIPMENT_OUT`, [doc 34](34-api-equipment.md)).
- **Courses with students cannot be deleted:** 409 `COURSE_HAS_STUDENTS` (a new check next to `COURSE_HAS_APPLICATIONS`, doc 16); archive instead.

### One path to end an application enrolment (decision)
An enrolment that an application opened (`applicationId` set) is ended **only** by the application: the kurum's `remove` ([doc 19](19-api-applications.md)) or the user's `leave`. Ending it here is 409 `ENROLMENT_FROM_APPLICATION`, so course-space membership (which still follows the application) and the enrolment never disagree. Consequence: **`PASSIVE` is refused (409 `STUDENT_HAS_APPLICATION_ENROLMENTS`)** while the student has an open application enrolment; remove the student from those courses first. For MANUAL enrolments `PASSIVE` ends all of them (end date today, or the start date if that is later). An enrolment whose application is gone (account deleted) has no `applicationId` and can be ended by hand. The start date and first dues period of an application enrolment can still be edited (kurum bookkeeping).

## 3. Application hooks (every plan)
In the application services, in the same transaction, whatever the provider's plan:
- **Accepted:** find the student of the same provider and `linked_account_id` = the applying account, same first and last name (case and Turkish letters ignored) and birth date; reuse it (a PASSIVE one becomes ACTIVE), else create it from the application (names, birth date, gender, grade, guardian block; the phone only from 18; the notes are not copied), `source APPLICATION`, `appliedViaApp true`, `created_by` = the manager who accepted. Then open an enrolment (start today, source `APPLICATION`, `application_id`), unless the student already has an open one in that course.
- **Removed (kurum) or left (user):** end that enrolment (end date today). Rejected, withdrawn and the other statuses never had one.
- Edits by the kurum stay on the student; the application is not changed.

## 4. Plan gate
Entitlement `STUDENT_MANAGEMENT` (V29): on for `PRO`, `FREE_PERIOD`, `DEFAULT`; off for `STARTER` ([doc 27](27-api-membership.md)). With `kursbul.membership.enforce` on, every **write** (create, update, status, delete, enrol, end, update enrolment) needs it: 403 `PLAN_FEATURE_NOT_INCLUDED`. **Reads are never gated**, so after a downgrade the list stays readable (Q-I); there is no student limit. The application hooks are not gated. With enforcement off every provider counts as PRO.

## 5. Error codes
| Status | Code |
|---|---|
| 400 | `INVALID_REQUEST` (unknown field, bad sort), `DUPLICATE_COURSE`, `TOO_MANY_COURSES` (create with `courses`), `VALIDATION_FAILED`, `INVALID_BIRTH_DATE`, `GUARDIAN_REQUIRED`, `STUDENT_CONTACT_ADULT_ONLY`, `INVALID_PHONE`, `AGE_OUT_OF_RANGE`, `GENDER_REQUIRED`, `GENDER_MISMATCH`, `GRADE_REQUIRED`, `GRADE_OUT_OF_RANGE`, `INVALID_START_DATE`, `INVALID_END_DATE`, `INVALID_FIRST_DUES_PERIOD`, `PERSONAL_AMOUNT_ON_FREE_COURSE` |
| 403 | `FORBIDDEN` (not a manager of the provider; admins too), `PLAN_FEATURE_NOT_INCLUDED` (writes, enforcement on, plan lacks it) |
| 404 | `STUDENT_NOT_FOUND`, `ENROLMENT_NOT_FOUND`, `COURSE_NOT_FOUND`, `PROVIDER_NOT_FOUND` |
| 409 | `STALE_VERSION`, `COURSE_FULL`, `NO_ACTIVE_DISCOUNT` (enrol with `keepDiscountedPrice`), `ALREADY_ENROLLED`, `COURSE_ARCHIVED`, `STUDENT_PASSIVE`, `ENROLMENT_ALREADY_ENDED`, `ENROLMENT_FROM_APPLICATION`, `STUDENT_HAS_APPLICATION_ENROLMENTS`, `STUDENT_FROM_APPLICATION`, `STUDENT_NOT_MANUAL`, `COURSE_HAS_STUDENTS` (course delete), `STUDENT_HAS_EQUIPMENT_OUT` (student delete, doc 34) |

## 6. Activity log (doc 11)
Target `STUDENT`; actions `STUDENT_CREATED {source, courses?}`, `STUDENT_UPDATED {fields}` (names of changed fields), `STUDENT_STATUS_CHANGED {from, to}`, `STUDENT_DELETED {source}`, `STUDENT_ENROLLED {courseId, source}`, `STUDENT_ENROLMENT_ENDED {courseId, reason}` (`KURUM`, `STUDENT_PASSIVE`, `APPLICATION_ENDED`), `STUDENT_ENROLMENT_UPDATED {courseId, fields}`. Never a name, phone, email or note. For students linked to an account the entry's subject is that account, so it is deleted with the account.

## 7. Privacy (KVKK, doc 07)
- Deleting a **provider** deletes its students and enrolments (database cascade). Deleting a course with students is refused.
- Deleting an **account** sets `student.linked_account_id` to null (the kurum keeps its record as data controller; the link and the account's activity entries go). Open enrolments of such a student stay until the kurum ends them. To be settled with the lawyer (doc 29 section 9: retention of passive students).
- **Download my data** ([doc 17](17-api-users.md)) has a new section `linkedStudents`: the students linked to the account with their enrolments (names, birth date, guardian block, status, source, courses). The kurum's private note and `created_by` are left out (decision: the kurum is the controller; ask the kurum).
- The student response shows `linkedToAccount` (yes / no) only, never the account.

## 8. Migration V29 and backfill
Tables `student`, `course_enrolment`; entitlement key `STUDENT_MANAGEMENT` (constraint widened, rows for `DEFAULT`, `PRO`, `FREE_PERIOD` on, `STARTER` off). Backfill from existing applications: one student per provider, account, folded first and last name and birth date for every `ACCEPTED` application and every `LEFT` / `REMOVED` one with `accepted_at` whose course still exists; the student is `ACTIVE` if any of its applications is `ACCEPTED`, else `PASSIVE`; data from the preferred application (an accepted one first, then the newest); `applied_via_app true`, source `APPLICATION`, linked account = the applicant. One enrolment per such application: open for `ACCEPTED`, ended for `LEFT` / `REMOVED` with end date = the Turkish calendar day of `final_status_at` (else `updated_at`), never before the start; start = the day of `accepted_at`. **Not covered by a test** (the migration test runs on an empty database); the SQL was checked by reading only.

## 9. Decisions where the docs were silent
- Capacity is only enforced on manual enrolment (no count existed on accept); accept stays unblocked.
- `PASSIVE` is refused while application enrolments are open (one path, section 2).
- Students that only have ended enrolments after the backfill are `PASSIVE`.
- `created_by` is nullable (set null when the account goes); backfilled students have none.
- Gender is optional on a student (needed only for a SPORTS course with a gender rule); school grade is optional (needed for EDUCATION).
- The status route takes no `version` (the status flip is idempotent).
- Two accepts of the same child racing in different courses could create two students (no unique index on the folded key, because kurum edits would collide with it); rare, noted.
- Not done: Excel import (dropped, Q-P), per-student personal price was built with M4 (V33: `personal_amount`, [doc 33](33-api-dues.md)), course join codes (M6), duplicate warnings for same-name students.
