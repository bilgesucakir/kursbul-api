# 17. API: users (profile, branch interests) and IDOR protection

Status: built (branch `feature/users`, API step 4). Schema: [12-data-model.md](12-data-model.md) section 2 (`account`, `account_branch_interest`), **no migration needed**. Requirements: [03-users-and-applicants.md](03-users-and-applicants.md). Code: the area `account` (`AccountController`, `BranchInterestController`, `AccountService`, `BranchInterestService`, `dto/account`), `service/activitylog/ActivityLogService`. Tests: `UserProfileTest` and the IDOR matrix `security/IdorMatrixTest`.

Every endpoint needs a logged-in account with a **verified email** (doc 13), except `GET /accounts/{accountId}`, which an unverified account may still call. JSON only, unknown fields are 400 `INVALID_REQUEST`. No `/me`: the account id is in the path and checked on the server (`@access`).

## Endpoints

| Endpoint | Who | Answer |
|---|---|---|
| `GET /api/v1/accounts/{accountId}` | self, admin | 200 account (now with phone and home location) |
| `PUT /api/v1/accounts/{accountId}/profile` | **self only** (an admin gets 403) | 200 account |
| `POST /api/v1/accounts/{accountId}/consents` `{termsVersion, privacyVersion}` | **self only** | 204; accepts the current terms and privacy notice again after a new version, see [doc 26](26-api-legal.md) |
| `DELETE /api/v1/accounts/{accountId}/applications/{applicationId}/health-consent` | **self only** | 204; withdraws the health data consent of one application and deletes its health data, see [doc 19](19-api-applications.md) and [doc 26](26-api-legal.md) |
| `GET /api/v1/accounts/{accountId}/data-export` | **self only** | 200 JSON attachment, see "Data export" |
| `GET /api/v1/accounts/{accountId}/sessions`, `DELETE .../sessions/{sessionId}` | **self only** | list / 204 (doc 13 "Settings") |
| `POST .../email-change/code`, `POST .../email-change`, `POST .../email-change/confirm` | **self only** | 202 / 202 / 204 (doc 13 "Settings") |
| `GET /api/v1/accounts/{accountId}/blocks` | **self only** | 200 `[{providerId, providerName, conversationId, blockedAt}]` |
| `GET /api/v1/accounts/{accountId}/saved-courses`, `GET .../saved-courses/ids`, `PUT` and `DELETE .../saved-courses/{courseId}` | **self only** | list / ids / 204 / 204, see "Saved courses" |
| `GET /api/v1/accounts/{accountId}/branch-interests` | self, admin | 200 `[{id, slug, nameTr, nameEn, type}]` |
| `PUT /api/v1/accounts/{accountId}/branch-interests` `{branchIds}` | **self only** | 200 the new list |

The profile update lives under `/profile` (not on `PUT /accounts/{accountId}`) so it is clear that only these fields are replaced: the account itself (email, birth date, type, status) is not editable through it.

### Account response (`GET`, and the answer of `PUT /profile`)

```json
{
  "id": "…", "accountType": "USER", "email": "…", "emailVerified": true,
  "firstName": "Ayşe", "lastName": "Yılmaz", "phone": "+905321234567",
  "birthDate": "1990-05-17", "status": "ACTIVE", "hasPassword": true,
  "homeCityId": 34, "homeCityName": "İstanbul",
  "homeDistrictId": 1, "homeDistrictName": "…",
  "homeNeighborhoodId": null, "homeNeighborhoodName": null,
  "language": "TR",
  "createdAt": "…",
  "acceptedTermsVersion": "2026-12-01", "acceptedPrivacyVersion": "2026-12-01",
  "legalUpdateRequired": false
}
```
`phone` and the home location fields are `null` when unset. `acceptedTermsVersion` and `acceptedPrivacyVersion` are the versions of the newest account-level `TERMS` and `PRIVACY_NOTICE` rows (`null` when there is none). `legalUpdateRequired` is `true` when either of them is not the current version (or is missing). The API **does not block** any other request in that case: the apps show an accept screen and call `POST .../consents` ([doc 26](26-api-legal.md)).

## Profile update (`UpdateProfileRequest`)

```json
{ "firstName": "Ayşe", "lastName": "Yılmaz", "phone": "0532 123 45 67",
  "homeCityId": 34, "homeDistrictId": 1, "homeNeighborhoodId": null,
  "language": "EN" }
```

It is a **full replace** (like the provider update, doc 15): a field left out is cleared. The names are required, so only the phone and the home location can be cleared. There is **no `version`**: only the owner of the account edits it, so last write wins.

| Field | Rule |
|---|---|
| `firstName`, `lastName` | Required. **Same as sign-up** (doc 13, "Input rules"): trimmed, runs of spaces collapsed, 1 to 100 characters, starts with a letter, then letters, spaces, `'`, `’`, `-`, `.` (`Text.PERSON_NAME`). 400 `VALIDATION_FAILED` otherwise |
| `phone` | Optional. A **Turkish mobile number** in any usual notation: `0532 123 45 67`, `+90 532 123 4567`, `+90 (532) 123-45-67`, `0090 532 …`, `5321234567`. Stored as **E.164 `+905XXXXXXXXX`** (`ProviderRules.normalizePhone`, plus "must start with 5"). Blank or missing clears it. Landlines (`0212 …`), foreign numbers and anything else: 400 `INVALID_PHONE`. Longer than 30 characters: 400 `VALIDATION_FAILED` |
| `homeCityId`, `homeDistrictId` | **Go together** (both or none): 400 `HOME_LOCATION_INCOMPLETE` if only one (or only the neighbourhood) is given. The city must exist (400 `UNKNOWN_CITY`); the district must belong to that city (400 `UNKNOWN_DISTRICT`) |
| `language` | Optional, `TR` or `EN` (400 otherwise). **Unlike the other fields, left out or `null` keeps the current language** (a client that does not know the setting cannot reset it). It is the language of all emails to the account (doc 13). A change shows as `language` in the `fields` of the activity entry |
| `homeNeighborhoodId` | Optional. Must belong to that district (400 `UNKNOWN_NEIGHBORHOOD`) |
| all three home ids missing or `null` | Clears the home location |
| `email`, `birthDate`, `accountType`, `status`, `id`, `tokenVersion`… | **Not in the body**: sending them is 400 `INVALID_REQUEST` (nothing is silently ignored) |

- Any account type may set its phone and home location (a provider manager has them too); the home location is only *used* for users (search default, "a course near you" notifications, later steps).
- **Nothing security-related changes**: no token version bump, no session is revoked. Changing the name does not change tokens.
- The phone number is personal data: never logged. The activity log entry `ACCOUNT_PROFILE_UPDATED` (actor role `USER`, subject = the account) holds **field names only** (`{"fields": ["firstName", "phone"]}`), never values.

## Data export (KVKK, "download my data")

`GET /api/v1/accounts/{accountId}/data-export`: self only (an admin gets 403, nobody can export another account), verified email. Answers 200 `application/json` as an **attachment** named `kursbul-verilerim-YYYY-MM-DD.json` (date in Europe/Istanbul), `Cache-Control: no-store`. **5 per day per account** (`kursbul.rate-limit.data-exports-per-account-per-day`, 429 `TOO_MANY_REQUESTS` with `Retry-After`). No re-authentication (the access token is enough; an owner decision). Activity entry `ACCOUNT_DATA_EXPORTED` with section counts only.

Shape (`formatVersion` 1; new fields may be added, a changed meaning raises the version):

```json
{ "formatVersion": 1, "exportedAt": "…",
  "account": { "id", "accountType", "email", "emailVerifiedAt", "language", "createdAt" },
  "profile": { "firstName", "lastName", "phone", "birthDate", "homeCity", "homeDistrict", "homeNeighborhood" },
  "identities": [ { "provider": "EMAIL_PASSWORD|GOOGLE|APPLE", "email", "createdAt", "lastUsedAt" } ],
  "branchInterests": [ { "branchId", "slug", "nameTr", "nameEn" } ],
  "applications": [ { "id", "status", "courseId", "courseName", "providerName",
      "applicant": { "firstName", "lastName", "birthDate", "gender", "phone", "grade" }, "relationship",
      "guardian": { … }, "notes", "healthWarningsAcknowledgedAt",
      "health": { "heightCm", "weightKg", "hasSupportNeeds", "supportNeedsText" },
      "tryout": { "at", "place", "notes" }, "rejectionReason", "rejectionNote", "removalNote",
      "submittedAt", "updatedAt", "acceptedAt", "finalStatusAt" } ],
  "consents": [ { "type", "textVersion", "givenAt", "withdrawnAt", "applicationId" } ],
  "notificationPreferences": [ { "type", "channel", "enabled" } ],
  "notifications": [ { "id", "type", "payload", "readAt", "createdAt" } ],
  "chatThreads": [ { "id", "providerId", "providerName", "courseName", "startedBy", …, "messages": [ { "id", "side", "senderName", "body", "createdAt" } ] } ],
  "reports": [ { "id", "targetType", "targetId", "reason", "status", "createdAt" } ],
  "blockedProviders": [ { "providerId", "providerName", "conversationId", "blockedAt" } ],
  "sessions": [ { "id", "createdAt", "lastUsedAt", "deviceLabel", "current" } ],
  "providerMemberships": [ { "providerId", "providerName", "role", "joinedAt" } ],
  "devices": [ { "platform", "createdAt", "lastSeenAt" } ],
  "courseSpaceReads": [ { "itemType": "ANNOUNCEMENT|EVENT", "itemId", "readAt" } ],
  "savedCourses": [ { "courseId", "courseName", "savedAt", "visible" } ],
  "linkedStudents": [ { "id", "providerId", "providerName", "firstName", "lastName", "birthDate", "gender", "schoolGrade", "guardianFirstName", "guardianLastName", "guardianPhone", "guardianEmail", "guardianRelationship", "studentPhone", "studentEmail", "status", "source", "appliedViaApp", "createdAt", "enrolments": [ { "id", "courseId", "courseName", "startDate", "endDate", "source" } ], "attendance": [ { "sessionId", "courseId", "courseName", "heldAt", "present" } ], "dues": [ { "id", "courseId", "courseName", "billingPeriod", "periodStart", "periodLabel", "amount", "differentAmountEntered", "paidOn", "status" } ] } ] }
```

- There is **no separate applicant record** in the data model: the applicant is inside each application. The health data is **decrypted** (it is the person's own data).
- **Provider side of chat is shown by name only**: a provider message has `side: PROVIDER` and `senderName` = the provider's name, never the manager's name or email. Provider memberships hold the role and the provider name only.
- **Never in the file:** password hashes, refresh or access tokens, one-time codes, device push tokens, IP addresses (none are stored), other people's accounts, the activity log (users see nothing of it, doc 11) and admin notes on reports.
- `savedCourses` is the account's own list, newest saved first, with the course name as it is now and a `visible` flag (false when the course is not public now); hidden ones are included because it is the account's own data. The activity entry `ACCOUNT_DATA_EXPORTED` also counts them (`savedCourses`).
- `linkedStudents` (added with doc 30, same `formatVersion` 1: a new key only) holds the student records a kurum keeps that are linked to this account, with their enrolments. The kurum's private note and who created the record are not included. The activity entry counts them (`linkedStudents`). Since M3 each student also has an `attendance` list (yoklama rows: session, course, `heldAt`, `present`); the kurum's note on a row is not included ([doc 32](32-api-attendance.md)). Since M4 each student also has a `dues` list (aidat records: `id`, `courseId`, `courseName`, `billingPeriod`, `periodStart` (null for a one-time course), `periodLabel`, `amount`, `differentAmountEntered`, `paidOn`, `status`); the kurum's note and the cancel reason are not included ([doc 33](33-api-dues.md)). Since M5 each student also has an `equipment` list (the loans of that student: `id`, `itemName`, `quantity`, `returnable`, `givenOn`, `expectedBackOn`, `returnedQuantity`, `lostQuantity`, `damagedQuantity`, `returnedOn`, `returnCondition`); the kurum's note is not included ([doc 34](34-api-equipment.md)).
- `courseJoins` (added with doc 31, M6, same `formatVersion` 1: a new key only) holds every join the account made with a course code: `id, status, courseId, courseName, providerName, studentFirstName, studentLastName, studentBirthDate, studentGender, studentGrade, guardian{...}, privacyNoticeVersion, guardianVersion, guardianConsentAt, rejectReason, createdAt, decidedAt`. The activity entry counts them (`courseJoins`).
- It is built inside one read transaction, in memory. For the data volume of one account that is fine; a file too large for that would need streaming (not planned).

## Branch interests

`PUT` body: `{ "branchIds": [1, 5, 9] }`.

| Rule | Detail |
|---|---|
| Replaces the whole set | The list is the new complete set; an **empty list clears** it. Missing or `null` list: 400 `VALIDATION_FAILED` |
| At most **20** | More in the request: 400 `VALIDATION_FAILED`. Duplicates are ignored (the limit counts the request list) |
| Every id must be an existing **active** branch | Else 400 `UNKNOWN_BRANCH` and **nothing changes**. Sub-branches are not selectable (doc 03: branches only) |
| **USER accounts only** | Interests feed "a new volleyball course opened" notifications for users (doc 03). Provider-manager and admin accounts get 403 `INTERESTS_FOR_USERS_ONLY` on both `GET` and `PUT` (doc 03 is silent on managers, so the safe option was taken) |
| Guards | `GET`: self or admin. `PUT`: self only |

The list answer is sorted by branch id: `id, slug, nameTr, nameEn, type` (`type` is the course type, e.g. `SPORTS`). Activity log `ACCOUNT_INTERESTS_UPDATED` (only when the set changed) holds the count. The rows are deleted with the account (database cascade, doc 12 deletion map).

## Saved courses ("Kaydettiklerim", V21)

A user saves courses to apply later ([doc 03](03-users-and-applicants.md) "Saved courses"). Code: area `savedcourse` (`SavedCourseController`, `SavedCourseService` + `SavedCourseServiceImpl`, `dto/savedcourse`), table `saved_course` (doc 12, no entity: plain SQL like the read marks), settings `kursbul.saved-courses.max` (500) and `kursbul.rate-limit.saved-courses-per-account-per-minute` (120). Tests: `savedcourse/SavedCourseTest`, `SavedCourseLimitsTest`, the saveCount test in `ProviderStatsTest`, the routes in `IdorMatrixTest`. All routes are **self only** (`@access.isSelf`; an admin gets 403 too) and need a verified email.

| Route | Answer |
|---|---|
| `PUT /api/v1/accounts/{accountId}/saved-courses/{courseId}` | 204, **idempotent** (saving again keeps the first `savedAt`). Only a course that is **public now** (`PublicVisibility.COURSE_PUBLIC`: published, provider active with an active manager) can be saved; any other id (draft, archived, hidden provider, unknown) is the same 404 `COURSE_NOT_FOUND`. At most **500** per account (**every row counts, hidden courses included**, so hidden saves cannot grow without bound): the next new one is 409 `SAVED_COURSES_LIMIT` (saving one that is already saved is still 204). 429 above 120 changes a minute |
| `DELETE /api/v1/accounts/{accountId}/saved-courses/{courseId}` | 204, **idempotent**: also when it was not saved or the course does not exist. Works on a course that is hidden now (it is not in the list, but a client may still know the id). Shares the 120 a minute limit with `PUT` |
| `GET /api/v1/accounts/{accountId}/saved-courses?page=0&size=20` | 200 `PageResponse` (size up to 100), **newest saved first**. Item: `{savedAt, card}`. `card` is the **same card the public search returns** (`CourseCardResponse`, built by the same `CourseCardQueries`, with distance null). A course that is **not public now** (unpublished, archived, provider hidden) is **not returned at all** and `totalElements` does not count it; the row is **kept** in `saved_course` and the course shows up again, with its original `savedAt`, when it is public again. Nothing is deleted when a course is hidden |
| `GET /api/v1/accounts/{accountId}/saved-courses/ids` | 200 `{courseIds: [...]}`: the saved courses that are **public now** (hidden ones left out), newest first (max 500, no paging), for the hearts on search results and the map |

- **Public search stays anonymous.** `/courses/search`, `/courses/map` and the public pages ignore tokens and have **no `saved` flag**; the client calls `/ids` and draws the hearts itself.
- No activity log entry per save or removal (like read marks, doc 20). Nothing is logged with a name or an email.
- **Deleted vs hidden:** a course that is **deleted** takes every saved-course row with it (database cascade, a real delete); a course that is **unpublished, archived or hidden** (provider suspended) keeps the rows, they are just not listed, and they are back when the course is public again. The rows are also deleted with the account (cascade, doc 12). The provider side gets only `saveCount` per course in the stats overview ([doc 22](22-api-stats-and-activity.md)), never who.
- Providers, managers and admins accounts may save courses too (the doc says "users"; the safe, simple option: no account-type check).

## Error codes (new in this step)

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST`, `INVALID_PHONE`, `HOME_LOCATION_INCOMPLETE`, `UNKNOWN_CITY`, `UNKNOWN_DISTRICT`, `UNKNOWN_NEIGHBORHOOD`, `UNKNOWN_BRANCH` |
| 403 | `FORBIDDEN` (someone else's account, or an admin writing), `EMAIL_NOT_VERIFIED`, `INTERESTS_FOR_USERS_ONLY` |
| 404 | `NOT_FOUND` (an admin on a missing account), `COURSE_NOT_FOUND` (saving a course that is not public) |
| 409 | `SAVED_COURSES_LIMIT` |
| 429 | `TOO_MANY_REQUESTS` (saving or removing too fast) |

## IDOR protection

IDOR (insecure direct object reference) means: a caller puts somebody else's id into a URL or a body and gets, changes or deletes somebody else's data. The rule here has four parts, and **all four are required for every endpoint**:

1. **Every endpoint that takes an id is guarded with `@PreAuthorize` and the `@access` bean** (`AccessService`): `isSelf(#accountId)`, `isSelfOrAdmin(#accountId)`, `isProviderMember(#providerId)`, `isAdmin()`. Roles and memberships are read from the database on each request, never from the token. A foreign or random id gives **403 `FORBIDDEN`** to everyone (so ids cannot be probed); only an admin gets a 404.
2. **Every child lookup is scoped by its parent id.** A location, transit stop, invitation, member or course is always loaded together with the provider id of the path (`findOfProvider(locationId, providerId)`, `findByIdAndProvider_Id`, `findByIdAndLocation_Id`, `findByIdAndAccount_Id`, `new ProviderMemberId(providerId, accountId)`). Another parent's child is a **404**, exactly like a missing one. Never `findById(childId)` on its own.
3. **Ids inside a request body are checked against the same owner.** A course body's `locationId` is looked up in the course's own provider (400 `UNKNOWN_LOCATION` otherwise); the account of a branch-interest or profile request is the one in the path, never a body field (a body `accountId` or `providerId` is an unknown field, 400).
4. **The IDOR matrix test** (`security/IdorMatrixTest`) tries every route that takes an id, with two users and two providers, and fails when a status is wrong, an answer contains the other party's data, or the other party's rows changed. **A new endpoint with an id is not done until its route is added to the matrix** (the list of covered routes is in the comment at the top of the class).

What the matrix proves today (13 tests):

| Attack | Expected |
|---|---|
| User A on B's `accountId`, every `/accounts/{id}/**` route (profile, interests, identities, email verification, deletion code, delete, sessions, password, provider) | 403 `FORBIDDEN`, B unchanged, B can still log in |
| An admin on someone else's account | reads allowed (account, interests, provider), every write 403 |
| A deleting B's identity id through A's own URL | 404, B's identity still there |
| owner1, STAFF of P1 or a plain user on P2's `providerId`, every provider route (provider, members, invitations, service areas, locations, transit stops, courses and their actions); owner2 on P1 | 403 `FORBIDDEN`, P2 unchanged, no P2 name, address, invitee email or owner email in the answer |
| A random provider id | the same 403 |
| owner1 with **P1's id and P2's** location, stop, invitation, member or course id (17 routes) | 404, P2 unchanged |
| A stop of location 1 under location 2 of the same provider | 404 |
| P2's `locationId` in the body of a P1 course (create and update) | 400 `UNKNOWN_LOCATION`, nothing attached |
| STAFF of P1 on owner-only actions (edit or delete the provider, members, invitations, service areas write, locations write, stops write) | 403 `OWNER_ONLY`; the STAFF read routes still answer 200 |
| No token, every route (and `POST /providers`, `POST /provider-invitations/accept`, all reference data) | 401 `UNAUTHENTICATED` |

Result of the first run: **no hole found**, no service code had to change.

## Not done / deferred

- **Applicants and applications** (the application form, guardian data): API step 6, doc 05.
- **Notification preferences** (`notification_preference`) and **device tokens**: with the notification step.
- **Consent records** edit (marketing consent): with the notification step.
- The **birth date** (a support case) is not editable through the API. The **email** is changed through the email-change routes (doc 13 "Settings"), not through the profile.
- **Sub-branch interests** and interests for provider-manager accounts: not planned (doc 03 says branches, for users).
- **Optimistic locking** of the profile (no `version`): only the account owner edits it.
- "A course near you opened" and "new course in your branch" notifications use these fields later; nothing reads them yet.
- Profile photo: with the image step.
