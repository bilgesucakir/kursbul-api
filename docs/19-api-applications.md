# 19. API: applications

Status: built (branch `feature/applications`, API step 6). Requirements: [05-applications.md](05-applications.md) (flow, statuses, rules), [03-users-and-applicants.md](03-users-and-applicants.md) (the form), [07-privacy-kvkk.md](07-privacy-kvkk.md) (health data, guardian, retention). Schema: [12-data-model.md](12-data-model.md) section 7 (`application`, `application_health`, `consent_record`, `notification`); migration `V13__applications.sql` (`applicant_grade`, the Turkish-folded unique index, two indexes). Code: the area `application` (`AccountApplicationController`, `ProviderApplicationController`, `ApplicationService`, `ProviderApplicationService`, `ApplicationMapper` in `mapper/application`, `ApplicationNotifier` in `service/application/support`, `dto/application`), `mail.ApplicationNoticeEmail`. Tests: `application/ApplicationFlowTest` and the routes in `security/IdorMatrixTest`.

Every endpoint needs a logged-in account with a **verified email** (doc 13). JSON only, unknown fields are 400 `INVALID_REQUEST`. No `/me`: the account id or the provider id is in the path and checked on the server (`@access`).

## Endpoints

### Applicant side (self only: an admin gets 403 as well)

| Endpoint | Answer |
|---|---|
| `POST /api/v1/accounts/{accountId}/applications` | 201 the application (full form, see "Response") |
| `GET /api/v1/accounts/{accountId}/applications?status=&page=&size=` | 200 page of summaries, newest first. **Başvurularım** (every status, also ended ones) |
| `GET /api/v1/accounts/{accountId}/applications/{applicationId}` | 200 the application. Tryout details only while `TRYOUT_PENDING` |
| `POST .../applications/{applicationId}/withdraw` | 200. Only from `SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING` |
| `POST .../applications/{applicationId}/leave` | 200. Only from `ACCEPTED` (to `LEFT`) |
| `GET /api/v1/accounts/{accountId}/courses?page=&size=` | 200 page of `MyCourseResponse` (**Kurslarım**: the `ACCEPTED` applications **and** the open enrolments of students linked to the account, see [doc 31](31-api-course-joins.md) section 4, with the response fields; course id, type, names, `providerId`, applicant name). The combined "upcoming events" list is `GET /accounts/{accountId}/events` ([doc 20](20-api-course-space.md)) |

### Provider side (OWNER and STAFF of the provider; an admin gets 403)

| Endpoint | Answer |
|---|---|
| `GET /api/v1/providers/{providerId}/applications?courseId=&status=&unseen=&q=&sort=&page=&size=` | 200 page of `ProviderApplicationSummaryResponse` rows (see below), `sort` default `NEWEST` |
| `GET /api/v1/providers/{providerId}/courses/{courseId}/applications?status=&unseen=&q=&sort=&page=&size=` | the same, for one course |
| `GET /api/v1/providers/{providerId}/applications/{applicationId}` | 200 the full form data, **health data decrypted here**. The first time any manager opens it, `provider_seen_at` is set (see "Seen by the provider") |
| `POST .../applications/{applicationId}/review` `{version}` | `SUBMITTED` to `IN_REVIEW` |
| `POST .../applications/{applicationId}/tryout-invitation` `{version, tryoutAt, tryoutPlace, tryoutNotes?}` | to `TRYOUT_PENDING` (only courses with `tryoutRequired`) |
| `POST .../applications/{applicationId}/accept` `{version}` | to `ACCEPTED` |
| `POST .../applications/{applicationId}/reject` `{version, reason?, note?}` | to `REJECTED`. `reason` is `DID_NOT_ATTEND_TRYOUT`, `AGE_NOT_SUITABLE`, `TRYOUT_RESULT`, `COURSE_FULL` or `OTHER` |
| `POST .../applications/{applicationId}/remove` `{version, note?}` | `ACCEPTED` to `REMOVED` |

All provider actions answer 200 with the updated application (detail view). Page size: 1 to 100 (default 20), page from 0.

### Sorting and the shared "seen" state of the provider (V26, owner decisions 2026-12-06)

- **`sort`** (both list routes) is an enum whitelist, never a field name: `NEWEST` (default, `submittedAt` desc), `OLDEST`, `NAME_ASC`, `NAME_DESC` (applicant first name, then last name, **Turkish order** through `fold_tr`: Ahmet, Çiğdem, Işık, Zeynep; ties by the raw text, then the id), `STATUS` (`SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING`, `ACCEPTED`, `REJECTED`, `WITHDRAWN`, `LEFT`, `REMOVED`, `COURSE_DELETED`, i.e. the open ones first; ties newest first). Any other value is **400 `INVALID_REQUEST`**.
- **One seen state per provider, not per manager.** `application.provider_seen_at` is set **once**, the first time **any** manager of the provider opens the application (`GET .../applications/{id}`); it is not reset by a status action and not changed when a second manager opens it. Nobody is recorded as who opened it. Listing does not mark. Existing applications were backfilled from `first_response_at` (V26).
- The provider list rows are `ProviderApplicationSummaryResponse`: the `ApplicationSummaryResponse` fields plus `providerSeenAt` (null until seen) and `unseen` (`true` while `providerSeenAt` is null: the "new" badge). `unseen=true` lists only the new ones, `unseen=false` only the seen ones. `q` (up to 100 characters) finds a part of the applicant's name, first and last together, with the Turkish letters folded ("isik" finds "Işık"). The applicant's own list does not have these two fields. The provider's course list ([doc 16](16-api-courses.md)) carries the same number per course (`newApplicationCount`); for the whole provider it is still the `unseen=true` list's `totalElements`.

```json
{ "items": [ { "id": "…", "version": 0, "status": "SUBMITTED", "courseName": "Resim Atölyesi", "applicantFirstName": "Ahmet",
               "applicantLastName": "Deneme", "applicantAge": 30, "submittedAt": "2026-12-07T09:00:00Z",
               "providerSeenAt": null, "unseen": true } ], "page": 0, "size": 20, "totalElements": 1, "totalPages": 1 }
```

**Who may do what on the provider side (decided, doc 09 Q4b says staff handle applications):** OWNER and STAFF are equal here (`@access.isProviderMember`). Admins are **not** let in (applications hold children's and health data; an admin tool for this, if ever needed, is an admin step of its own).

## Submitting (`ApplicationRequest`)

```json
{
  "courseId": "…",
  "applicant": { "firstName": "Elif", "lastName": "Demir", "birthDate": "2016-04-02", "gender": "FEMALE",
                 "phone": "0532 123 45 67", "grade": null },
  "relationship": "CHILD",
  "guardian": { "firstName": "Ayşe", "lastName": "Demir", "phone": "0532 123 45 67", "relationship": "MOTHER" },
  "notes": "Has played for two years.",
  "health": { "heightCm": 140, "weightKg": 35.5, "hasSupportNeeds": true, "supportNeedsText": "Uses a hearing aid" },
  "healthWarningsAcknowledged": true,
  "consents": { "privacyNoticeVersion": "2026-12-01", "guardianConsent": true, "guardianVersion": "2026-12-01",
                "healthDataConsent": true, "healthConsentVersion": "2026-12-01" }
}
```

Names are trimmed and their spaces collapsed, then follow the sign-up rule (`Text.PERSON_NAME`, 1 to 100 characters). The phone is optional and normalised to `+90…` (`ProviderRules.normalizePhone`, any Turkish number, 400 `INVALID_PHONE` otherwise). `notes` up to 2000 characters. `status`, `accountId`, `providerId`, `version`, tryout and decision fields are not in the body: sending them is 400 `INVALID_REQUEST`.

### The checks, in this order

| # | Rule | Failure |
|---|---|---|
| 1 | The course is **publicly visible**: `PUBLISHED` and the provider active (the same `PublicVisibility` fragment as search, doc 18). A draft, archived or hidden course answers **exactly like a course that does not exist** | 404 `COURSE_NOT_FOUND` |
| 2 | The course is **accepting applications** | 409 `COURSE_NOT_ACCEPTING_APPLICATIONS` |
| 3 | **Daily limit: 20 applications per account in the last 24 hours** (every status counts, also withdrawn ones). Setting `kursbul.rate-limit.applications-per-account-per-day`. It is a count of rows in the database (so it survives restarts and works across instances), not the in-memory limiter | 429 `APPLICATION_LIMIT_REACHED` with `Retry-After` |
| 4 | Body validation (names, birth date, gender, sizes, version string) | 400 `VALIDATION_FAILED`; birth date before 1900 or in the future: 400 `INVALID_BIRTH_DATE` |
| 5 | **`relationship: SELF`** means the applicant is the account holder: first name, last name (case and Turkish letters ignored) and birth date must equal the account's. `CHILD` and `OTHER` have no check | 400 `SELF_APPLICANT_MISMATCH` |
| 6 | **Not Eğitim:** `grade` must be absent (400 `GRADE_EDUCATION_ONLY`); the **age** (computed on the day of applying, Europe/Istanbul) must be within `ageMin`–`ageMax` (an empty `ageMax` is open) | 400 `AGE_OUT_OF_RANGE` |
| 6 | **SPORTS only:** a `MALE` or `FEMALE` course needs an applicant of that gender; `ALL` takes both. The other four types never look at the gender | 400 `GENDER_MISMATCH` |
| 6 | **Eğitim:** `grade` (1 to 12, 13 = university; 400 `VALIDATION_FAILED` outside 1 to 13) is **required** and must be within `gradeMin`–`gradeMax`; "all grade levels" takes any. The age is not looked at | 400 `GRADE_REQUIRED`, `GRADE_OUT_OF_RANGE` |
| 7 | **Guardian**: required (all four fields) when the applicant is **under 18 on the day of applying**; **refused** otherwise (an adult sending a guardian block is an error, nothing is silently ignored). The client pre-fills it from the account | 400 `GUARDIAN_REQUIRED`, `GUARDIAN_NOT_ALLOWED` |
| 8 | **Health block** (`heightCm` 50 to 250, `weightKg` 10 to 300 with one decimal, `hasSupportNeeds`, `supportNeedsText` up to 1000): **Optional for every course type** (owner decision 2026-12-06: height and weight are no longer mandatory for sports; the old error `HEALTH_REQUIRED` is gone). Height and weight are **SPORTS only** (refused on the other four types, decided 2026-12-03) and come **both or neither**. Support needs (`hasSupportNeeds` + text) work for every type. The text is only allowed when `hasSupportNeeds` is true and is never required; it is encrypted. Any health data in the request needs the health-data consent. No health block means no health row and no `HEALTH_DATA` consent record | 400 `BODY_MEASURES_SPORTS_ONLY`, `BODY_MEASURES_BOTH_OR_NONE`, `SUPPORT_NEEDS_TEXT_WITHOUT_NEEDS` |
| 9 | **Consents** (below) | 400 `GUARDIAN_CONSENT_REQUIRED`, `HEALTH_CONSENT_REQUIRED` |
| 10 | **Health warnings**: when the course has `healthWarnings`, `healthWarningsAcknowledged` must be true (the time is stored). Any course type | 400 `HEALTH_WARNINGS_NOT_ACKNOWLEDGED` |
| 11 | **One active application per applicant and course.** Same applicant = same account + same first name, last name and birth date with **case and Turkish letters ignored** (`IŞIL` = `ışıl`, folded like search, `Text.fold` / `fold_tr`). Active = `SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING`, `ACCEPTED`. A parent can apply for two children, and again after `WITHDRAWN`, `REJECTED`, `LEFT` or `REMOVED`. Two requests racing past the check are stopped by the unique index (V13) | 409 `DUPLICATE_APPLICATION` |

Courses with `healthReportRequired` need nothing here: health reports are never uploaded or stored (doc 07); the course page says it.

### Consents (`consent_record`, doc 07)

Every text has its own version (up to 20 characters of letters, digits, `.`, `_`, `-`), and **each must be the current one** from `GET /api/v1/legal/versions` ([doc 26](26-api-legal.md)); an old one is 400 `LEGAL_VERSION_OUTDATED` (the message names the text). `privacyNoticeVersion` is always required (the privacy notice, *aydınlatma metni*). `healthConsentVersion` is required when a health block is sent (missing: 400 `VERSION_REQUIRED`). `guardianVersion` is required when the applicant is under 18 (missing: 400 `VERSION_REQUIRED`). A version for a block that is not sent is ignored. One row per consent, each with **the version of its own text** and the time of the application:

| Row | When |
|---|---|
| `PRIVACY_NOTICE` | always; stores `privacyNoticeVersion` |
| `GUARDIAN_FOR_MINOR` | when the applicant is under 18; `consents.guardianConsent` must be `true` (else 400); stores `guardianVersion` |
| `HEALTH_DATA` | when a health block is sent; `consents.healthDataConsent` must be `true` (else 400); stores `healthConsentVersion`. Separate from the privacy notice (doc 07: separate explicit consent) |

A checkbox that does not apply (`guardianConsent` for an adult, `healthDataConsent` without health data, `healthWarningsAcknowledged` on a course without warnings) is **ignored and nothing is stored**. Data that does not apply (guardian block for an adult, health block for a non-sports course, grade outside Eğitim) is **refused**.

The rows are tied to the application: they are deleted with it (cascade).

### Withdrawing the health data consent

`DELETE /api/v1/accounts/{accountId}/applications/{applicationId}/health-consent` (self only, 204, no body). In one transaction: `withdrawn_at = now` on the active `HEALTH_DATA` row, the `application_health` row (height, weight, support needs, encrypted text) is **deleted**, an activity entry `APPLICATION_HEALTH_CONSENT_WITHDRAWN` is written (no health value), and the provider's members get an in-app note (`type: APPLICATION_STATUS`, payload `{applicationId, courseId, providerId, status: "HEALTH_CONSENT_WITHDRAWN"}`, no email, no health detail). It works in every status. **The application stays**; the provider's detail view shows `health: null` afterwards. Another account's application under your own account id is 404 `APPLICATION_NOT_FOUND`; an application with no active health consent (never sent, or already withdrawn) is 404 `HEALTH_CONSENT_NOT_FOUND`. The withdrawn consent row is kept as proof and shows `withdrawnAt` in the data export. More in [doc 26](26-api-legal.md).

## Response (`ApplicationResponse`, applicant detail and provider detail)

`id, version, status, courseId, courseType, courseName, providerId, providerName, applicant {firstName, lastName, birthDate, age, gender, phone, grade}, relationship, guardian {…} | null, notes, healthWarningsAcknowledged, health {heightCm, weightKg, hasSupportNeeds, supportNeedsText} | null, tryout {at, place, notes} | null, rejectionReason, rejectionNote, removalNote, submittedAt, updatedAt, firstResponseAt, acceptedAt, finalStatusAt, conversationId, history`. `conversationId` is the id of the chat thread of this provider and this account (`null` if none), so the web can link to it ([doc 21](21-api-chat-and-reports.md), "Application steps in the thread").

- `courseName` and `providerName` are the **snapshots** taken when applying. `courseId` / `courseType` / `providerId` are `null` if the course were gone; `providerId` lets the web link the kurum page.
- `firstResponseAt` is filled in the **provider view only**.
- `history` (2026-12-23, owner): **every status the application went through, newest first**, as `[{status, at}]` (both views, the "Süreç" of the web and the apps). It is read from the application's step lines in the chat thread (doc 21, "Application steps in the thread"; one per status change, so `IN_REVIEW` and each `TRYOUT_PENDING` show too). A step whose line is gone (an application from before V35, or a thread removed by retention after 2 quiet years) comes from the application's own dates: `submittedAt` (SUBMITTED), `acceptedAt` (ACCEPTED) and `finalStatusAt` (the ended status); `IN_REVIEW` and `TRYOUT_PENDING` keep no date of their own and then do not show. Only the status and the time: no tryout place, no notes. Lists (`ApplicationSummaryResponse`) do not carry it.
- `acceptedAt` (**V15**, `application.accepted_at`) is the moment the provider accepted the application: `null` until then, **kept** when the student leaves or is removed, `null` for applications that were never accepted. Both views show it. It is the time the course-space member list shows as `acceptedAt` (doc 20) and what a future review rule ("accepted at least 30 / 60 days", doc 09 Q63) measures.
- It never holds the account's **email or account id**.
- `ApplicationSummaryResponse` (lists): `id, version, status, courseId, courseType, courseName, providerName, applicantFirstName, applicantLastName, applicantAge, applicantGrade, relationship, submittedAt, updatedAt, conversationId` (the provider list adds `providerSeenAt`, `unseen`; `conversationId` is looked up with one query per page). **No health data, no tryout details, no phone numbers** in a list.

## Status machine

All changes go through one method (`ProviderApplicationService.transition`) or `ApplicationService.endByApplicant`. An illegal move is **409 `INVALID_STATUS_TRANSITION`**.

| From | To | By | Rule |
|---|---|---|---|
| `SUBMITTED` | `IN_REVIEW` | provider | |
| `SUBMITTED`, `IN_REVIEW` | `TRYOUT_PENDING` | provider | only courses with `tryoutRequired` (else 409 `TRYOUT_NOT_REQUIRED`); `tryoutAt` (future, else 400 `TRYOUT_DATE_IN_PAST`) and `tryoutPlace` required. Allowed straight from `SUBMITTED` (doc 12 only shows `IN_REVIEW`; the lenient reading was taken) |
| `SUBMITTED`, `IN_REVIEW` | `ACCEPTED` | provider | **only for courses without tryouts**. Creates (or reuses) the provider's student and opens an enrolment, on every plan ([doc 30](30-api-students.md)) |
| `TRYOUT_PENDING` | `ACCEPTED` | provider | for courses with tryouts this is the **only** way to `ACCEPTED` |
| `SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING` | `REJECTED` | provider | reason and note optional |
| `ACCEPTED` | `REMOVED` | provider | note optional; ends the enrolment (doc 30) |
| `SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING` | `WITHDRAWN` | applicant | |
| `ACCEPTED` | `LEFT` | applicant | ends the enrolment (doc 30) |

`COURSE_DELETED` (doc 12) is never set: a course with any application cannot be deleted (409 `COURSE_HAS_APPLICATIONS`, unchanged), and provider deletion deletes the applications.

**Every status change (and every new application) also adds a quiet step line to the chat thread of the user with the provider, in the same transaction** (V35): `SUBMITTED` (user), `IN_REVIEW` (provider), `TRYOUT_PENDING` (provider, with time and place, never the notes), `ACCEPTED` (provider), `REJECTED` (provider), `WITHDRAWN` (user), `LEFT` (user), `REMOVED` (provider), `COURSE_DELETED` (provider, never set today). Not unread, no notice or email. Details in [doc 21](21-api-chat-and-reports.md), "Application steps in the thread".

- **`first_response_at`** is set on the first provider action (any status change). **`final_status_at`** is set when the application reaches `REJECTED`, `WITHDRAWN`, `LEFT` or `REMOVED` (the retention clock of doc 07; `ACCEPTED` is not final). The 2-year deletion job is not built yet.
- **Tryout details** are stored on the application. The applicant sees them **only while `TRYOUT_PENDING`**, in the detail view only (never in the list, never on the public page, never after acceptance or rejection). The provider always sees what it entered.
- The rejection and removal **reason and note are shown to the applicant** (they are addressed to them: doc 05 notifies the user of every status change). The provider UI should say so next to the field. There are no hidden "internal" provider notes in the schema.

### Optimistic locking

Provider actions need the `version` they read: missing is 400 `VERSION_REQUIRED`, an old one **409 `STALE_VERSION`**, and nothing changes. The check runs **before** the transition check. A race caught by the database (`@Version`) gives the same 409. Withdraw and leave need no version: they work on the current status, and a provider action that read an older version loses (409) after the applicant withdrew.

## Notifications (doc 05)

Push does not exist yet. Each event writes an **in-app `notification` row** (`APPLICATION_STATUS`, `NEW_APPLICATION`, `TRYOUT_INVITE`; payload `{applicationId, courseId, providerId, status}`, ids only) in the same transaction, and sends a short **email after the commit** (a mail that cannot be sent is logged without any address and never fails the request). **The `EMAIL` switch of the notification preferences ([doc 20](20-api-course-space.md)) is respected:** an email of type `APPLICATION_STATUS`, `TRYOUT_INVITE` or `NEW_APPLICATION` is not sent when the account turned it off (missing row = default = on); the in-app row is written anyway. Security mail is never affected.

| Event | Goes to | In-app | Email |
|---|---|---|---|
| New application | the applicant (confirmation) | yes | yes |
| New application | every active member of the provider (OWNER and STAFF) | yes | yes |
| In review, accepted, rejected, removed | the applicant | yes | yes |
| Tryout invitation | the applicant | yes | yes, **with date and place** |
| Withdrawn, left | the provider's members | yes | no (doc 05: push / in-app) |
| Provider deleted | each applicant with a running application | yes (`status: COURSE_UNAVAILABLE`) | no |
| Health consent withdrawn | the provider's members | yes (`status: HEALTH_CONSENT_WITHDRAWN`, ids only) | no |

Emails (`EmailTemplates.applicationBody`, Turkish and English, like the other mails) hold **only the course name and what happened** (and date and place for a tryout): never health data, never the applicant's name, never the provider's free text (notes, reasons). The tryout reminder (doc 05, "suggestion") is not built (it needs a job).

## Privacy and data (docs 07, 11, 12)

- `application_health.support_needs_text` is **encrypted at rest** with `FieldEncryptor` (AES-256-GCM, `v1:…`). It is decrypted in exactly two views: the **provider's detail view** and the **applicant's own detail view** (also the answer to the submit). Lists never load `application_health`.
- A provider reads **only applications to its own courses**: every query is scoped by the provider id of the path (`course.provider.id`). The provider sees the applicant's and guardian's names, phones, birth date, gender, grade, notes and health block; **never the account's email or id**.
- The applicant sees only their own account's applications (scoped by the account id of the path).
- **Activity log** (doc 11): `APPLICATION_SUBMITTED` (`{courseType, minor, healthData}`) and `APPLICATION_STATUS_CHANGED` (`{from, to, reason?}`; actor role `USER`, `OWNER` or `STAFF`), target `APPLICATION`, provider scope = the course's provider, subject = the applicant's account (so the entries go with the account). Never a name, phone, note, height, weight or support text.
- Deleting the **account** deletes its applications, health rows, consent rows and log entries (database cascade + the existing explicit log delete). Deleting the **provider** deletes the applications to its courses explicitly **before** the courses (the foreign key is `ON DELETE SET NULL`) and writes an in-app note for each affected applicant.
- Not built: the nightly deletion of rejected / withdrawn applications after 2 years (doc 07; needs the job step), the exports (doc 10), "give me my data".

## Error codes (new in this step)

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST`, `INVALID_PHONE`, `VERSION_REQUIRED`, `INVALID_BIRTH_DATE`, `SELF_APPLICANT_MISMATCH`, `AGE_OUT_OF_RANGE`, `GENDER_MISMATCH`, `GRADE_REQUIRED`, `GRADE_OUT_OF_RANGE`, `GRADE_EDUCATION_ONLY`, `GUARDIAN_REQUIRED`, `GUARDIAN_NOT_ALLOWED`, `GUARDIAN_CONSENT_REQUIRED`, `LEGAL_VERSION_OUTDATED`, `BODY_MEASURES_SPORTS_ONLY`, `BODY_MEASURES_BOTH_OR_NONE`, `HEALTH_CONSENT_REQUIRED`, `SUPPORT_NEEDS_TEXT_WITHOUT_NEEDS`, `HEALTH_WARNINGS_NOT_ACKNOWLEDGED`, `TRYOUT_DATE_IN_PAST` |
| 403 | `FORBIDDEN` (someone else's account or provider, an admin), `EMAIL_NOT_VERIFIED` |
| 404 | `COURSE_NOT_FOUND` (not public, or another provider's course), `APPLICATION_NOT_FOUND` (not yours, or not this provider's), `HEALTH_CONSENT_NOT_FOUND` (withdrawing: no active health consent) |
| 409 | `COURSE_NOT_ACCEPTING_APPLICATIONS`, `DUPLICATE_APPLICATION`, `INVALID_STATUS_TRANSITION`, `TRYOUT_NOT_REQUIRED`, `STALE_VERSION`, `COURSE_HAS_APPLICATIONS` (course delete, unchanged) |
| 429 | `APPLICATION_LIMIT_REACHED` |

## IDOR protection (doc 17 rules, applied)

1. Account routes: `@PreAuthorize("@access.isSelf(#accountId)")`. Provider routes: `@PreAuthorize("@access.isProviderMember(#providerId)")`. A foreign or random id is **403 `FORBIDDEN`** (no probing).
2. Children are scoped by their parent: `findByIdAndAccount_Id(applicationId, accountId)` on the applicant side, `findByIdAndCourse_Provider_Id(applicationId, providerId)` and `findByIdAndProvider_Id(courseId, providerId)` on the provider side. Another parent's application or course is a **404**, the same as a missing one. The `courseId` filter of the provider list is checked the same way (a foreign course id is 404, not an empty page).
3. The body names no owner: `accountId` and `providerId` are unknown fields (400). The `courseId` in the submit body is a public course, not an owned one.
4. `IdorMatrixTest` covers every new route (two users and two providers, each with an application): user A on B's account id (all 6 account routes) 403; B's application id under A's own account id 404 (get, withdraw, leave, also a random id); owner1 / staff / user on P2's provider id 403 on all 8 application routes; P1's id with P2's application or course id 404 (7 routes); an admin and a plain user 403; STAFF may read and act; no token 401; every answer is searched for the other side's names, support text and notes, and the other side's rows are compared before and after.

## Decisions where the docs were silent

- **Guardian block for an adult:** refused (400 `GUARDIAN_NOT_ALLOWED`), not ignored. **Checkboxes** that do not apply are ignored.
- **`SELF`:** the applicant must have the account holder's name (folded) and birth date. `CHILD` / `OTHER` are not checked.
- **Support-needs question** (doc 03 asks it for every type): stored in the health block for every type since V14 (height and weight may be empty). Since 2026-12-06 the whole block is optional, also for sports.
- **Providers never export health data** (owner decision 2026-12-06, doc 24). They still see the health block in the application detail view.
- **Daily limit** counts rows of the last 24 hours (not a calendar day), all statuses.
- **Admins** cannot read applications (children's and health data).
- **Reason and note** of a rejection or removal are visible to the applicant.
- `final_status_at` is not set on `ACCEPTED`.

## Not built

- Push notifications and the tryout reminder (no push infrastructure, no job runner). Notification preferences came with the course space (doc 20).
- Retention job for rejected / withdrawn applications (2 years), exports, "give me my data".
- The `COURSE_DELETED` status path (courses with applications cannot be deleted).
- ~~Upcoming events in Kurslarım~~ built in step 7: `GET /accounts/{accountId}/events` ([doc 20](20-api-course-space.md)).
- Re-inviting to a tryout (changing date or place) from `TRYOUT_PENDING`: not a transition in the docs.
