# 31: Course join codes and pending joins (club management step M6, API part)

> Built 2026-12-07 on `feature/join-codes-m6` (V30). Plan and owner decisions: [doc 29](29-club-management-plan.md) (section 7.2, Q-B, Q-E, Q-L, Q-M, Q-N, Q-O). Students and enrolments: [doc 30](30-api-students.md). Data: [doc 12](12-data-model.md) (`course_join_code`, `course_join`). Code: `controller/coursejoin`, `service/coursejoin` (+ `impl`, `support/CourseJoinNotifier`), `dto/coursejoin`, `entity/coursejoin`, `repository/coursejoin`, `util/coursejoin/JoinCodes`, `mapper/coursejoin`, `job/CourseJoinExpiryJob`, `config/CourseJoinProperties`.

A kurum gives every course **one code**. A signed-in user types the code, fills in the student (the application form fields, no health data) and creates a **pending join**. A kurum member (OWNER or STAFF) **accepts** it (matched to an existing student, or a new student is created) or **rejects** it. There is no application or request screen on the user side (Q-M). Until the answer there is **no access** to anything of the course. The "Cocuklarim" screens and push are not part of this API step.

## 1. Endpoints

### Kurum side: the code (`/api/v1/providers/{providerId}/courses/{courseId}/join-code`)
Who: **OWNER and STAFF** (`@access.isProviderMember`). An admin and other accounts get 403 `FORBIDDEN`. Another provider's course under your own provider id is 404 `COURSE_NOT_FOUND`. **Writes** need the entitlement `STUDENT_MANAGEMENT` (403 `PLAN_FEATURE_NOT_INCLUDED`); **reads are never gated**.

| Route | Answer |
|---|---|
| `GET` | 200 `{code, expiresAt, enabled, usable, createdAt, updatedAt}`. `usable` = enabled and not past its end date. 404 `JOIN_CODE_NOT_FOUND` when the course has no code yet or is archived |
| `PUT` `{expiresAt, enabled?}` | 200 the same body. Creates the code on the first call (`enabled` default true), later changes the end date and the switch. `expiresAt` is **required**, must be in the future (400 `JOIN_CODE_EXPIRY_INVALID`) and at most 180 days ahead (400 `JOIN_CODE_EXPIRY_TOO_FAR`). 409 `COURSE_ARCHIVED` |
| `POST /renew` (no body) | 200. A new code in the same row; **the old code stops working at once**. 404 `JOIN_CODE_NOT_FOUND` when there is none yet |

The course row is locked for the writes, so two members cannot create two codes.

### Kurum side: the joins (`/api/v1/providers/{providerId}/course-joins`)
Same who and same 404 rule (another provider's join is 404 `JOIN_NOT_FOUND`). Reads are never gated; **accept and reject need `STUDENT_MANAGEMENT`**.

| Route | Answer |
|---|---|
| `GET /` filters `courseId` (foreign course 404), `status` (`PENDING`, `ACCEPTED`, `REJECTED`, `WITHDRAWN`, `EXPIRED`; else 400 `INVALID_REQUEST`), `page`, `size` (max 100); newest first | 200 page of `{id, courseId, courseName, status, requesterName, studentFirstName, studentLastName, studentBirthDate, studentAge, studentGender, studentGrade, guardian{firstName, lastName, phone, relationship}, studentId, rejectReason, createdAt, decidedAt, expiresAt, suggestedMatches[]}`. `expiresAt` = `createdAt` + the pending time (`kursbul.course-joins.pending-ttl`, 30 days) for a PENDING join, else null (the same value the user side shows). A PENDING join older than 30 days is left out of the `PENDING` filter (it is expired, only the job has not marked it yet) |
| `GET /count` optional `courseId` (a foreign course is 404 `COURSE_NOT_FOUND`) | 200 `{pending}` for the menu badge (overdue ones not counted); with `courseId` only that course's. The course list ([doc 16](16-api-courses.md)) also carries `pendingJoinCount` per row |
| `GET /{joinId}` | 200 one join with `suggestedMatches` |
| `POST /{joinId}/accept` `{studentId?, keepDiscountedPrice?}` (body optional) | 200 the join (ACCEPTED, `studentId` set). `keepDiscountedPrice: true` stores the course's active discounted price as the enrolment's `personalAmount` ([doc 33](33-api-dues.md) section 10); 409 `NO_ACTIVE_DISCOUNT` (and the join stays PENDING) when the course has no active discount |
| `POST /{joinId}/reject` `{reason?}` (body optional, reason max 500) | 200 the join (REJECTED) |

**Suggested matches** (only for open PENDING joins, at most 10, never a decision): students of the same provider with the same folded first and last name and birth date (`NAME_AND_BIRTH_DATE`), or the same guardian phone (`GUARDIAN_PHONE`), or the requester's email as the student's or guardian's email (`ACCOUNT_EMAIL`). Each: `{studentId, firstName, lastName, birthDate, status, matchedBy[], linkedToAccount, matchable}`. `matchable` is false for a student linked to another account or a PASSIVE one.

**Accept** (one transaction, the join row is locked first, so two members cannot answer twice):
- With `studentId`: a student of this provider (404 `STUDENT_NOT_FOUND`), ACTIVE (409 `STUDENT_PASSIVE`), not linked to another account (409 `STUDENT_LINKED_TO_OTHER_ACCOUNT`, one account per student, Q-N). It is linked to the requester's account. Its `source` and `appliedViaApp` **never change** (Q-L).
- Without `studentId`: if the account already has a linked student of this provider with the same folded names and birth date, that one is used (a PASSIVE one becomes ACTIVE; same rule as an accepted application, no second record); otherwise **a new student** is created from the join: `source JOIN_CODE`, `appliedViaApp false`, status ACTIVE, linked to the account, `created_by` the manager, guardian block copied; the grade only for an EDUCATION course. There is no phone or email on the join, so none is copied.
- Then the student is enrolled in the course (start today, enrolment source `JOIN_CODE`); an existing open enrolment is kept. **Capacity:** the open enrolments are the places taken (Q-B); a full course is 409 `COURSE_FULL` and the whole accept is rolled back, the join stays PENDING (the course row is locked while counting). An archived course is 409 `COURSE_ARCHIVED`.
- A join that is not PENDING, or older than 30 days, is 409 `JOIN_NOT_PENDING` for accept and reject.

### User side (`/api/v1/accounts/{accountId}/course-joins`)
Self only (`@access.isSelf`); an admin gets 403 (data about children). A join id of another account under your own account id is 404 `JOIN_NOT_FOUND`. **The code travels in the body**, never in a URL (access logs).

| Route | Answer |
|---|---|
| `POST /lookup` `{code}` | 200 `{courseId, courseName, providerName, courseType, lessonFormat, ageMin, ageMax, gender, genderRequired, gradeRequired, gradeMin, gradeMax, allGradeLevels}`: what the form needs (grade for EDUCATION, gender when the SPORTS course has a gender rule, the age band otherwise) |
| `POST /` `{code, student{firstName, lastName, birthDate, gender?, grade?}, guardian?{firstName, lastName, phone, relationship}, consents{privacyNoticeVersion, guardianVersion?, guardianConsent?}}` | 201 `{id, courseId, courseName, providerName, status, studentFirstName, studentLastName, studentBirthDate, rejectReason, expiresAt, createdAt, decidedAt}`. `expiresAt` = the 30 day end of a PENDING join, else null |
| `GET /` filter `status`, `page`, `size`; newest first | 200 page (PENDING ones are "Onay bekleniyor" in Kurslarim) |
| `GET /{joinId}` | 200 one join (with `rejectReason` when rejected) |
| `POST /{joinId}/withdraw` | 200 WITHDRAWN. 409 `JOIN_NOT_PENDING` otherwise |

**The code:** 8 characters from `ABCDEFGHJKMNPQRSTUVWXYZ23456789` (no 0, O, 1, I, L), `SecureRandom`, unique over all courses (database unique index). A typed code is trimmed, spaces and dashes removed and upper-cased before the lookup; a string that cannot be a code is the same 404 as a wrong one.

**One generic answer:** a wrong code, a disabled code, an expired code, an archived course, a course on admin hold, a deactivated provider and a provider whose plan has **no `STUDENT_MANAGEMENT`** (nobody could accept) are all `404 JOIN_CODE_NOT_FOUND` with the same message, in lookup and in create. Nothing reveals which.

**Form rules** (the application form, doc 03, hard blocks): birth date 1900 or later and not in the future (`INVALID_BIRTH_DATE`); a student under 18 needs the guardian block (`GUARDIAN_REQUIRED`), `guardianConsent true` (`GUARDIAN_CONSENT_REQUIRED`) and `guardianVersion` (`VERSION_REQUIRED`); an adult may not send a guardian (`GUARDIAN_NOT_ALLOWED`); the versions must be the current ones (`LEGAL_VERSION_OUTDATED`; privacy notice always, guardian declaration for a minor); grade only for EDUCATION (`GRADE_EDUCATION_ONLY`) and then required and in range (`GRADE_REQUIRED`, `GRADE_OUT_OF_RANGE`); other types check the age band (`AGE_OUT_OF_RANGE`); a SPORTS gender rule needs the gender (`GENDER_REQUIRED`) and a match (`GENDER_MISMATCH`). No health data and no notes. Unknown fields (also `status`, `accountId`, `courseId`) are 400 `INVALID_REQUEST`.

**Duplicates:** one PENDING join per account, course and student (folded names, birth date): 409 `DUPLICATE_JOIN` (also guarded by a partial unique index). 409 `ALREADY_ENROLLED` when a student of this account (same folded details) already has an open enrolment in the course; 409 `ALREADY_APPLIED` when an open application of the same person to the course exists. After a rejection, withdrawal or expiry the same student may join again.

## 2. Rate limits
In memory like the other limits (`kursbul.rate-limit.*`, doc 13). **Every lookup and every join counts, wrong codes too**, so codes cannot be guessed: `join-code-per-ip` 60 and `join-code-per-account` 20 in `join-code-window` 15 minutes (429 `TOO_MANY_REQUESTS` with `Retry-After`, even the right code is then refused). On top, `course-joins-per-account-per-day` 20 joins in 24 hours (429 `JOIN_LIMIT_REACHED`, counted in the database, every status). The test profile raises the two code limits to 100000.

## 3. Expiry job and clean-up
`CourseJoinExpiryJob` (only with `kursbul.stats.jobs-enabled=true`, profile prod; cron `kursbul.course-joins.expiry-cron`, default 04:45 Europe/Istanbul): every PENDING join older than **30 days** (`pending-ttl`, Q-M) becomes `EXPIRED`, the account gets an in-app note, batches of 500. The same run deletes ended joins (REJECTED, WITHDRAWN, EXPIRED; an ACCEPTED join stays as the record of how the student joined) **two years** after their last change. Until the job runs, an overdue join is already treated as expired (not in the pending list or count, 409 on accept).

## 4. Course space by enrolment
A user is a member of a course space when an **application of the account is ACCEPTED** (as before, doc 20) **or** a student **linked to the account** has an **open enrolment** in the course (end date empty). This covers accepted joins, students that the kurum matched, and students the kurum enrolled by hand. Ending the enrolment ends the access at once. The four places that decide membership use the same rule: the member routes of the space (`MemberSpaceService`), the combined upcoming events list, the audience of the "new announcement / event" notification and the read counts. The kurum's `/members` list is unchanged (it lists accepted applications; students of joins are on the student list, doc 30).

**Kurslarım** (doc 19) lists the same memberships: see "Kurslarım" below.

### Kurslarım (`GET /accounts/{accountId}/courses`)
Since 2026-12-09 Kurslarım is the **union** of (a) the account's `ACCEPTED` applications whose course still exists and (b) the **open enrolments of students linked to the account** (accepted join codes, students the kurum matched, students enrolled by hand; the same rule as the course space, doc 31 section 4). An enrolment that an accepted application of (a) opened is not listed again, and neither is the same person in the same course (names and birth date, case and Turkish letters ignored). Response item (all earlier fields kept):

`applicationId` (null for enrolment rows), `courseId`, `courseType`, `lessonFormat`, `courseName`, `providerId`, `providerName`, `applicantFirstName`, `applicantLastName`, `source` (`APPLICATION` | `ENROLMENT`), `studentId` (enrolment rows only: the account's own linked student), `startDate` (enrolment rows only, the enrolment start).

Application rows keep their snapshots of the course and provider names; enrolment rows use the current course name and provider name and the student's first and last name. Newest first (accepted time of an application, creation time of an enrolment). The merged list is **paged in memory** (an account has few courses); the `PageResponse` shape and the `page` / `size` checks (`size` 1 to 100) are unchanged. Self only (`@access.isSelf`); another account's id is 403.

## 5. Notifications and activity log
- **In-app only** (Q-E: no email, no invitations; push is M7). The existing types are reused so no constraint or preference changes: `NEW_APPLICATION` to every active manager when a join is created; `APPLICATION_STATUS` to the account when it is accepted, rejected or expired, and to the managers when the user withdraws. Payload (ids and status only, never a name): `{kind: "COURSE_JOIN", joinId, courseId, providerId, status}`.
- **Activity log** (doc 11), target `COURSE_JOIN` (`COURSE_JOIN_SUBMITTED {courseId, minor}`, `COURSE_JOIN_WITHDRAWN {courseId}`, `COURSE_JOIN_ACCEPTED {courseId, studentId, matched, enrolled}`, `COURSE_JOIN_REJECTED {courseId, withReason}`, `COURSE_JOIN_EXPIRED {courseId}`) and target `COURSE` (`COURSE_JOIN_CODE_CREATED {enabled}`, `COURSE_JOIN_CODE_UPDATED {fields}`, `COURSE_JOIN_CODE_RENEWED`). **Never the code, a name, a phone or the reject reason.** Accepting also writes `STUDENT_CREATED` / `STUDENT_STATUS_CHANGED` / `STUDENT_ENROLLED` (doc 30).

## 6. Privacy (KVKK, doc 07)
- **Download my data** ([doc 17](17-api-users.md)): new section `courseJoins` (every join of the account: status, course, student and guardian details, consent versions and time, reject reason, dates). Same `formatVersion` 1 (a new key only); the activity entry counts them.
- Deleting an **account** deletes its joins (database cascade). Deleting a **course** deletes its code and joins (a course with students cannot be deleted, doc 30). Deleting a **provider** deletes them with the courses. Deleting a student sets `course_join.student_id` null.
- Only the consent versions are stored on the join (privacy notice, guardian declaration and its time); the consent records of an accepted join are not written to `consent_record` (the application flow does that; see section 8).

## 7. Error codes
| Status | Code |
|---|---|
| 400 | `INVALID_REQUEST` (unknown field, bad status filter), `VALIDATION_FAILED`, `JOIN_CODE_EXPIRY_INVALID`, `JOIN_CODE_EXPIRY_TOO_FAR`, `INVALID_BIRTH_DATE`, `GUARDIAN_REQUIRED`, `GUARDIAN_NOT_ALLOWED`, `GUARDIAN_CONSENT_REQUIRED`, `VERSION_REQUIRED`, `LEGAL_VERSION_OUTDATED`, `AGE_OUT_OF_RANGE`, `GENDER_REQUIRED`, `GENDER_MISMATCH`, `GRADE_REQUIRED`, `GRADE_OUT_OF_RANGE`, `GRADE_EDUCATION_ONLY` |
| 403 | `FORBIDDEN` (not a manager of the provider, not your own account; admins too), `PLAN_FEATURE_NOT_INCLUDED` (writes of the code, accept, reject; enforcement on) |
| 404 | `JOIN_CODE_NOT_FOUND` (the generic answer, and a course without a code), `JOIN_NOT_FOUND`, `COURSE_NOT_FOUND`, `STUDENT_NOT_FOUND`, `PROVIDER_NOT_FOUND` |
| 409 | `DUPLICATE_JOIN`, `ALREADY_ENROLLED`, `ALREADY_APPLIED`, `JOIN_NOT_PENDING`, `COURSE_FULL`, `COURSE_ARCHIVED`, `STUDENT_PASSIVE`, `STUDENT_LINKED_TO_OTHER_ACCOUNT`, `NO_ACTIVE_DISCOUNT` (accept with `keepDiscountedPrice`) |
| 429 | `TOO_MANY_REQUESTS` (code lookups and joins), `JOIN_LIMIT_REACHED` (daily limit) |
| 503 | `JOIN_CODE_UNAVAILABLE` (no free code found after 20 tries; practically never) |

## 8. Decisions where the docs were silent
- **Plain-text code** in the database (the kurum sees it again on the course page; an invitation token is shown once and hashed, this code is shown every time). A leaked code only produces pending joins.
- **A code stops working when the plan has no `STUDENT_MANAGEMENT`** (generic 404 for the user), so users are not left waiting for a join nobody can accept. The kurum's data stays readable.
- **No consent records for the join**: the versions are kept on the join row. `consent_record` is written by the application flow; a join creates no application. To be revisited with the lawyer (doc 29 section 9).
- **The account is the requester's identity**: `requesterName` is the profile name of the account (not an email).
- **Matching is always a person's choice**; the API only suggests. A suggestion by `ACCOUNT_EMAIL` compares the account email with the student's and guardian's emails.
- **Reused notification types** (no V30 change to the notification constraint, no new preference). The client tells joins apart by `payload.kind`.
- **180 days** maximum for the code end date; **30 days** for a pending join (Q-M); **2 years** before ended joins are deleted.
- **A student of a join has no phone or email** (the form asks for none); the kurum can edit the student later.
- Hand-enrolled students of a linked account get the course space too (same rule, section 4).
- Not done: the "Cocuklarim" area, push (M7), a kurum-initiated invitation, a join history on the student page, moving a join to another course, a per-course switch to refuse joins by plan limit, Excel import (dropped, Q-P).

## 9. Migration V30
Tables `course_join_code` (one row per course, `code` varchar(8) unique with a check on the alphabet, `expires_at` not null, `enabled`, `created_by` set null on delete) and `course_join` (status check, the student and guardian fields, consent versions, `student_id` set null on delete, `decided_by`, `version`). A partial unique index allows one PENDING join per course, account, folded names and birth date. Indexes for the kurum list, the user list, the expiry job and the foreign keys. Cascades from `course` and `account`.
