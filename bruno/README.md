# Kursbul API: Bruno collection

A [Bruno](https://www.usebruno.com) collection (plain-text `.bru` files) for manual testing of the Kursbul API: auth, account, social sign-in, identities and reference data. Provider requests are in `06 Providers`, profile and branch interests in `07 Users`, public course and provider search in `08 Search` (no token needed), applications in `09 Applications`, the course space, inbox and notification preferences in `10 Course space`, chat and reports in `11 Chat and reports`, provider stats, activity history and the public beacons in `12 Stats and activity`, platform admin tools in `13 Admin`, provider exports (Excel, PDF) in `14 Exports`, students and enrolments in `17 Students` (set `studentId`, `courseId` and `enrolmentId` by hand from the answers; doc 30). Picture uploads (logo, course and venue photos, multipart; there is no cover photo since 2026-12-13) are in `06 Providers`; point the `file` field of those requests at any JPEG or PNG on your disk (doc 25) and set `imageId` by hand for the admin request `13 Admin / Remove image`. Request shapes come from `docs/13-auth.md`, `docs/14-api-reference-data.md` and the controllers/DTOs. This repo is public: only fake `example.com` addresses and placeholder passwords live here; tokens are secret environment variables and are never written to the files.

## Setup

1. Install Bruno from https://www.usebruno.com/downloads (or `winget install Bruno.Bruno`).
2. In Bruno: **Open Collection** and choose this `bruno/` folder.
3. Top right, choose the environment **local** (`local-provider` is the same with a PROVIDER_MANAGER account). Open the environment and set `password` (at least 10 characters, a letter and a digit; the file only has a placeholder). Change `email` if you like.
4. Start the API with the local profile (separate terminal, not done by Bruno):

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The API listens on http://localhost:8080. Swagger UI (local only): http://localhost:8080/swagger-ui/index.html.

## Environment variables

Plain vars in `environments/local.bru`: `baseUrl`, `email`, `password`, `firstName`, `lastName`, `birthDate`, `accountType` (USER or PROVIDER_MANAGER), `termsVersion`, `privacyVersion`, `code`, `newPassword`.
Secret vars (kept by Bruno on your machine, not in the file): `accessToken`, `refreshToken`, `accountId`, `googleIdToken`, `appleIdentityToken`, `rawNonce`, `signupToken`. Scripts also set `cityId`, `districtId`, `branchId` and `identityId` while you run requests.

## Run order

1. `01 Auth / Register` (202). The API console prints `verification code for account <uuid>: 123456`.
2. Copy that code into the `code` environment variable.
3. `01 Auth / Login`: stores `accessToken`, `refreshToken` and `accountId`. Unverified accounts can log in but most endpoints answer 403 `EMAIL_NOT_VERIFIED`.
4. `02 Account / Confirm email code` (204). Use `Resend email code` for a new code (60 s cooldown).
5. `02 Account / Get account`, then `05 Reference data`: `Cities` first (stores `cityId`), `Districts of a city` (stores `districtId`), `Neighborhoods of a district`, `Branches` (stores `branchId` for slug `yks`), `Branch detail`, and the other lists.
6. Optional: `01 Auth / Refresh`, `Password reset request` then `Password reset confirm` (set `code` and `newPassword`; afterwards update `password`), `Change password`, `Log out everywhere`.
7. Last: `Logout`, or `Delete account` (permanent; the body sends the `password`).

Access tokens live 15 minutes: run `Refresh` or `Login` when you get 401. The collection sends `Bearer {{accessToken}}` on every request except the public ones (register, login, refresh, password reset, social sign-in, Apple notification, Apple Android callback and handoff).

## Providers (06 Providers)

Use the environment **local-provider** (PROVIDER_MANAGER, provider.manager@example.com) and the normal run order above (Register, Login, Confirm email code). Then:

1. Run `05 Reference data` `Cities` and `Districts of a city` and `Neighborhoods of a district` first: the location requests use `districtId` (Kadıköy) and `neighborhoodId` (required). Address and coordinates are optional; `showExactAddress` makes them public.
2. `Create provider` (stores `providerId`, `providerVersion`; you become OWNER). The provider stays incomplete until a primary location exists. After a later login use `Get my account's provider` to pick up `providerId` again.
3. `Create location` (primary, all 5 accessibility answers; stores `locationId`, `locationVersion`), `List locations`, `Get location`, `Update location`.
4. `Add transit stop`, `List transit stops`, `Delete transit stop`; `Get service areas`, `Put service areas`.
5. `Update provider` and `Update location` send the stored version (409 `STALE_VERSION` when it is old: run the Get request again). Scripts refresh the versions after every create, get and update.
6. Invitations: `Create invitation` for `inviteEmail`. The API console prints `invitation for provider <uuid>: <token>`; copy the token into `invitationToken`. To accept it, register and verify a second PROVIDER_MANAGER account with that email (change `email` in the environment, or use a copy of it), log in and run `Accept invitation`. Then log in again as the owner for `List members` (stores `memberAccountId`), `Change member role`, `Remove member`. `Revoke invitation` kills an open one.
7. `Delete provider` is permanent (body sends the `password`; password-less owners use `Request deletion code` and a `code`). An owner who is the sole owner cannot delete the account before the provider is gone.

## Applications (09 Applications)

Needs no new entries in `environments/*.bru`: the new variables are runtime variables that the scripts set (or that you set yourself in Bruno's variables tab, never in a committed file):

- `publicCourseId`: id of a published course. Set it by hand from `08 Search / Course search` (take an `id` from the answer; use a SPORTS course for `Apply to a sports course` and an EDUCATION course for `Apply to an education course`).
- `courseId`: id of one of your own provider's courses (provider requests only; there is no Bruno request for courses yet).
- `applicationId`, `applicationVersion`: stored by the apply and provider requests, refreshed after every provider action.
- `childBirthDate`, `tryoutAt`: computed by pre-request scripts (a child of 10 or 15 years, a tryout one week ahead).

Applicant side (normal user environment, verified email; `{{accountId}}` is the account you logged in as):

1. `Apply to a course` (201, stores `applicationId`). A child needs the `guardian` block and `consents.guardianConsent`; the sports variant adds `health` and `healthDataConsent`; the education variant adds `grade`. Same child and course twice gives 409 `DUPLICATE_APPLICATION`; 20 applications in 24 hours give 429 `APPLICATION_LIMIT_REACHED`.
2. `My applications` (filter `status`), `Get application`, `Withdraw` (before a decision), `Leave course` (after acceptance), `My courses` (Kurslarım, accepted applications).

Provider side (environment **local-provider**, OWNER or STAFF; admins get 403):

1. `Provider list applications` stores the first row's `applicationId` and `applicationVersion`; `Provider list applications of a course` needs `courseId`.
2. `Provider get application` shows the whole form with the health data and refreshes `applicationVersion`.
3. `Provider Review application`, `Provider invite to tryout` (only on courses with tryouts), `Provider Accept application`, `Provider reject application`, `Provider remove from course`. Every action sends `version`: a missing one is 400 `VERSION_REQUIRED`, an old one 409 `STALE_VERSION`, a move the status machine does not allow 409 `INVALID_STATUS_TRANSITION`.

Details: `docs/19-api-applications.md`.

## Course space (10 Course space)

No new entries in `environments/*.bru`: only runtime variables, set by the scripts or by you in Bruno's variables tab (never in a committed file):

- `providerId`, `courseId`: your provider and one of its courses (provider requests); for the member requests `courseId` is a course your account is ACCEPTED in. There is no Bruno request for courses yet, so set `courseId` by hand.
- `announcementId`, `eventId`: stored by the list and post requests.
- `notificationId`: stored by `My notifications`.

Provider side (environment **local-provider**, OWNER or STAFF; admins get 403): `Provider list announcements`, `Provider post announcement` (201, tells the members in the app), `Provider get / update / delete announcement`, the same five for events (`past=true` lists the past ones), `Provider list members` (student names only; to remove one use `09 Applications / Provider remove from course`). An archived course answers 409 `COURSE_ARCHIVED` on every write.

Member side (a user with an ACCEPTED application; anyone else gets 404 `COURSE_NOT_FOUND`): `My course announcements`, `My course announcement`, `My course events`, `My course event`, `My upcoming events` (all your courses, soonest first, with the course name). Read only.

Any account: `My notifications` (the inbox), `Unread count`, `Mark notification read`, `Mark all notifications read`, `Get notification preferences`, `Put notification preferences`.

Details: `docs/20-api-course-space.md`.

## Chat and reports (11 Chat and reports)

No new entries in `environments/*.bru`: only runtime variables, set by the scripts or by you in Bruno's variables tab (never in a committed file):

- `providerId`, `courseId`: the provider and the public course a user writes to (user requests), or your own provider (provider requests). There is no Bruno request for courses yet, so set `courseId` by hand.
- `conversationId`: the user's thread, stored by `Start conversation (user)` and `My conversations`.
- `messageId`: the newest message the user's side has seen, stored by `Conversation messages` and `Poll new messages`; used as the polling cursor (`after`), the scroll-back cursor (`before`) and the target of `Report a message`.
- `applicationId`: an application to one of your provider's courses (provider start request); set it by hand, `09 Applications / Provider list applications` shows the ids.
- `providerConversationId`, `providerMessageId`: the provider's view of the thread, stored by the provider list and start requests.

User side (any verified account, self only; admins get 403): `Start conversation (user)` (201 new thread, 200 reused; the provider and course must be public), `My conversations`, `Get conversation`, `Conversation messages`, `Poll new messages`, `Older messages`, `Send message (user)`, `Mark conversation read (user)`, `Block provider`, `Unblock provider`, and the reports: `Report a message`, `Report a course`, `Report a provider`, `My reports`.

Provider side (environment **local-provider**, OWNER or STAFF; admins get 403): `Provider start conversation from application` (only for an active application, or to reuse an existing thread), `Provider list conversations`, `Provider get conversation`, `Provider conversation messages`, `Provider reply`, `Provider mark conversation read`, `Provider block user`, `Provider unblock user`. To try both sides, log in as the user, start a thread, then switch to the provider environment (the thread id is the same value: copy `conversationId` into `providerConversationId`, or run `Provider list conversations`).

Details: `docs/21-api-chat-and-reports.md`.

## Stats and activity (12 Stats and activity)

No new entries in `environments/*.bru`. Variables used: `providerId` (your own provider, set by hand or by `06 Providers`), `courseId` (one of its courses, optional filter), `publicCourseId` (stored by `08 Search / Course search`, used by the beacons).

Provider side (environment **local-provider**, OWNER or STAFF; a manager of another provider and admins get 403): `Stats overview`, `Stats funnel`, `Stats applications`, `Stats who applies`, `Stats demand` and `Activity history`. Optional query parameters are in each request's docs: `from` / `to` (default last 30 days, max 400 days), `type`, `lessonFormat`, `courseId` (a foreign course is 404), and for the history `targetType`, `targetId`, `actorKind`, `page`, `size`. Counts of 1 to 4 people are merged or hidden (`count: null`, `suppressed: true`).

Public (no token): `Beacon contact tap` and `Beacon apply start` count one tap or one start on a public course (204, 404 for anything not public, 60 per minute per IP). Searching and opening a public course page are counted anonymously as well (impressions, page views, one `search_log` row without the search text).

Details: `docs/22-api-stats-and-activity.md`.

## Admin (13 Admin)

No new entries in `environments/*.bru`, and no admin token is stored anywhere in the repository. An admin account cannot be created through the API: make one by hand as described in `docs/setup/admin-account.md` (sign up, verify the email, then the database owner changes the account type with SQL). To use this folder, put **that admin account's** email and password into the `email` and `password` variables of your local environment in Bruno (on your machine only) and run `01 Auth / Login`: the `accessToken` it stores is the admin token for every request here. Any other account gets 403.

Runtime variables, set by the scripts or by you in Bruno's variables tab (never in a committed file): `reportId` (stored by `Report queue`), `reportTargetId` (stored by `Report detail`; copy it into `providerId`, `courseId` or `messageId` according to the report's `targetType`), `providerId`, `courseId`, `messageId`, `targetAccountId` (stored by `Find account by email`; or copy the reporter's id from a report), `lookupEmail` (the exact email to look up).

Reports: `Report queue`, `Report detail`, `Resolve report`, `Dismiss report` (closing never acts on the target). Actions: `Deactivate provider`, `Activate provider`, `Suspend account`, `Reactivate account`, `Unpublish course` (puts the course on admin hold), `Release course hold`, `Remove message` (all take an optional `note`, at most 500 characters, no personal data; the note of a provider or course action is shown to that provider's team). Reading: `Activity log`, `Find account by email`, `Get account`, `Get provider`. Single views and every action are written to the activity log. Admin routes are limited to 120 requests a minute per admin account.

Details: `docs/23-api-admin.md`.

## Exports (14 Exports)

No new environment entries. Variables used: `providerId`, `courseId` (your own provider and one of its courses). Environment **local-provider**, OWNER or STAFF (a manager of another provider and admins get 403).

`Applicants xlsx` (needs `acknowledgeKvkk=true`, otherwise 400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`; optional `statuses`; health data is never exported), `Stats xlsx` and `Summary pdf` (optional `from` / `to`). The answer is a file download (`Content-Disposition: attachment`), so use "Save response" in Bruno to open it. 30 exports an hour per account (429). Every export is written to the activity log (counts and flags only).

Details: `docs/24-api-exports.md`.

## Legal versions (15 Legal)

No new environment entries. `Legal versions` (`GET /api/v1/legal/versions`, public, no token) shows the current version and the Turkish and English page address of each legal text, and stores `currentTermsVersion` and `currentPrivacyVersion`. `02 Account / Accept new legal versions` (`POST /accounts/{accountId}/consents`, 204) sends those two; use it when `Get account` shows `legalUpdateRequired: true`. `09 Applications / Withdraw health consent` (`DELETE /accounts/{accountId}/applications/{applicationId}/health-consent`, 204) deletes the health data of the application stored in `applicationId`; run `Apply to a sports course` first (it sends a health block). The apply requests send `guardianVersion` and `healthConsentVersion` next to `privacyNoticeVersion`: every one must be the current version (400 `LEGAL_VERSION_OUTDATED` otherwise; the `termsVersion` and `privacyVersion` of the environments too). Details: `docs/26-api-legal.md`.

## Membership (16 Membership)

`Get membership` shows the state and entitlements of `{{providerId}}` (any manager). `Attach Apple purchase` (owner only) sends the JWS of a sandbox purchase from the iOS app: set the `signedTransaction` variable by hand; a made-up value is 400 `INVALID_SIGNED_DATA`. The public `POST /api/v1/store/apple/notifications` is called by Apple only (docs/27). Rules are off by default (`MEMBERSHIP_ENFORCE=false`).

## Google and Apple tokens

- **Google:** the ID token must come from a real Google sign-in in the web app (Google Identity Services, a client id listed in `GOOGLE_CLIENT_IDS`). Copy the `idToken` into `googleIdToken` right away (it expires within about an hour), then run `03 Social sign-in / Google sign-in`. `SIGNUP_REQUIRED` stores `signupToken` (valid 10 minutes); fill `birthDate` etc. and run `Complete social sign-up`.
- **Apple:** only works on kursbul.app, not on localhost. Create a random `rawNonce`, give Apple its lowercase hex SHA-256, then put the identity token in `appleIdentityToken` and the raw nonce in `rawNonce`.
- Without client ids configured the API answers 503 `PROVIDER_NOT_CONFIGURED`; an invalid token gives 401 `INVALID_SOCIAL_TOKEN`.
- `Apple Android callback` (Apple's form post, 303 redirect) and `Apple handoff` (set `appleHandoff` and `rawNonce`) are the Android Apple sign-in (docs/13); both are public and only work end to end on kursbul.app.
- `Apple notification` has a placeholder payload: expect 400 `INVALID_NOTIFICATION` unless you paste a real Apple-signed JWT.

## curl

One command per request. Set the variables first (bash):

```bash
BASE=http://localhost:8080
TOKEN=...        # accessToken from the login answer
ACCOUNT_ID=...   # accountId from the login answer
REFRESH_TOKEN=...
EMAIL=test.user@example.com
PASSWORD=...
```

The same commands are in `curl/auth.sh`, `curl/account.sh` and `curl/reference.sh`, `curl/providers.sh` (for example `./curl/auth.sh login`; they read the variables from the environment and contain no secrets). The examples print the status line and headers (`-i`). Further variables used below: `FIRST_NAME`, `LAST_NAME`, `BIRTH_DATE`, `ACCOUNT_TYPE`, `TERMS_VERSION`, `PRIVACY_VERSION`, `CODE`, `NEW_PASSWORD`, `GOOGLE_ID_TOKEN`, `APPLE_IDENTITY_TOKEN`, `RAW_NONCE`, `SIGNUP_TOKEN`, `IDENTITY_ID`, `CITY_ID`, `DISTRICT_ID`, `BRANCH_ID`, `PROVIDER_ID`, `PROVIDER_VERSION`, `LOCATION_ID`, `LOCATION_VERSION`, `STOP_ID`, `INVITATION_ID`, `INVITATION_TOKEN`, `MEMBER_ACCOUNT_ID`, `INVITE_EMAIL`. Requests with a body need the JSON content type (the API answers 415 without it), also `DELETE /accounts/{id}`.

### Auth: Register

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/register" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "email": "$EMAIL",
  "password": "$PASSWORD",
  "firstName": "$FIRST_NAME",
  "lastName": "$LAST_NAME",
  "birthDate": "$BIRTH_DATE",
  "accountType": "$ACCOUNT_TYPE",
  "acceptedTermsVersion": "$TERMS_VERSION",
  "acceptedPrivacyVersion": "$PRIVACY_VERSION"
}
JSON
```

### Auth: Login

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/login" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "email": "$EMAIL",
  "password": "$PASSWORD",
  "deviceLabel": "curl"
}
JSON
```

### Auth: Refresh

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/refresh" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "refreshToken": "$REFRESH_TOKEN",
  "deviceLabel": "curl"
}
JSON
```

### Auth: Logout

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/logout" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "refreshToken": "$REFRESH_TOKEN"
}
JSON
```

### Auth: Password reset request

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/password-reset/request" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "email": "$EMAIL"
}
JSON
```

### Auth: Password reset confirm

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/password-reset/confirm" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "email": "$EMAIL",
  "code": "$CODE",
  "newPassword": "$NEW_PASSWORD"
}
JSON
```

### Account: Get account

```bash
curl -sS -i -X GET "$BASE/api/v1/accounts/$ACCOUNT_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Account: Confirm email code

```bash
curl -sS -i -X POST "$BASE/api/v1/accounts/$ACCOUNT_ID/email-verification/confirm" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "code": "$CODE"
}
JSON
```

### Account: Resend email code

```bash
curl -sS -i -X POST "$BASE/api/v1/accounts/$ACCOUNT_ID/email-verification/resend" \
  -H "Authorization: Bearer $TOKEN"
```

### Account: Change password

```bash
curl -sS -i -X PUT "$BASE/api/v1/accounts/$ACCOUNT_ID/password" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "currentPassword": "$PASSWORD",
  "newPassword": "$NEW_PASSWORD"
}
JSON
```

### Account: Log out everywhere

```bash
curl -sS -i -X POST "$BASE/api/v1/accounts/$ACCOUNT_ID/sessions/revoke-all" \
  -H "Authorization: Bearer $TOKEN"
```

### Account: Request deletion code

```bash
curl -sS -i -X POST "$BASE/api/v1/accounts/$ACCOUNT_ID/deletion-code" \
  -H "Authorization: Bearer $TOKEN"
```

### Account: Delete account

```bash
curl -sS -i -X DELETE "$BASE/api/v1/accounts/$ACCOUNT_ID" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "password": "$PASSWORD"
}
JSON
```

### Social sign-in: Google sign-in

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/google" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "idToken": "$GOOGLE_ID_TOKEN",
  "deviceLabel": "curl"
}
JSON
```

### Social sign-in: Apple sign-in

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/apple" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "identityToken": "$APPLE_IDENTITY_TOKEN",
  "rawNonce": "$RAW_NONCE",
  "deviceLabel": "curl"
}
JSON
```

### Social sign-in: Complete social sign-up

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/social/complete" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "signupToken": "$SIGNUP_TOKEN",
  "birthDate": "$BIRTH_DATE",
  "accountType": "$ACCOUNT_TYPE",
  "acceptedTermsVersion": "$TERMS_VERSION",
  "acceptedPrivacyVersion": "$PRIVACY_VERSION",
  "firstName": "$FIRST_NAME",
  "lastName": "$LAST_NAME"
}
JSON
```

### Social sign-in: Apple notification

```bash
curl -sS -i -X POST "$BASE/api/v1/auth/apple/notifications" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "payload": "PASTE_APPLE_SIGNED_JWT_HERE"
}
JSON
```

### Identities: List

```bash
curl -sS -i -X GET "$BASE/api/v1/accounts/$ACCOUNT_ID/identities" \
  -H "Authorization: Bearer $TOKEN"
```

### Identities: Link Google

```bash
curl -sS -i -X POST "$BASE/api/v1/accounts/$ACCOUNT_ID/identities/google" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "idToken": "$GOOGLE_ID_TOKEN"
}
JSON
```

### Identities: Link Apple

```bash
curl -sS -i -X POST "$BASE/api/v1/accounts/$ACCOUNT_ID/identities/apple" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "identityToken": "$APPLE_IDENTITY_TOKEN",
  "rawNonce": "$RAW_NONCE"
}
JSON
```

### Identities: Unlink

```bash
curl -sS -i -X DELETE "$BASE/api/v1/accounts/$ACCOUNT_ID/identities/$IDENTITY_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Legal: versions, accept again, withdraw health consent

```bash
curl -sS -i "$BASE/api/v1/legal/versions"
curl -sS -i -X POST "$BASE/api/v1/accounts/$ACCOUNT_ID/consents" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  --data "{\"termsVersion\":\"$TERMS_VERSION\",\"privacyVersion\":\"$PRIVACY_VERSION\"}"
curl -sS -i -X DELETE "$BASE/api/v1/accounts/$ACCOUNT_ID/applications/$APPLICATION_ID/health-consent" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Cities

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/cities" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Districts of a city

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/cities/$CITY_ID/districts" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Neighborhoods of a district

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/districts/$DISTRICT_ID/neighborhoods" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Course types

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/course-types" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Branch categories

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/branch-categories?type=SPORTS" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Branches

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/branches?type=SPORTS&featured=true" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Branch detail

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/branches/$BRANCH_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Disability types

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/disability-types" \
  -H "Authorization: Bearer $TOKEN"
```

### Reference data: Lesson formats

```bash
curl -sS -i -X GET "$BASE/api/v1/reference/lesson-formats" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Create provider

```bash
curl -sS -i -X POST "$BASE/api/v1/providers" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "providerType": "CLUB",
  "name": "Kadıköy Gençlik Spor Kulübü",
  "description": "Kadıköy'de çocuklar ve gençler için voleybol, yüzme ve jimnastik kursları.",
  "phone": "+90 532 123 45 67",
  "email": "info@example.com",
  "website": "https://www.example.com/kadikoy-genclik",
  "socialLinks": {
    "instagram": "https://www.instagram.com/example",
    "other": "https://www.example.com/blog"
  },
  "workingHours": {
    "days": [
      { "day": "MONDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "TUESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "WEDNESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "THURSDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "FRIDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "SATURDAY", "open": true, "opensAt": "10:00", "closesAt": "17:00" },
      { "day": "SUNDAY", "open": false }
    ],
    "publicHolidaysClosed": true
  },
  "workingHoursText": "Arife günleri 13:00'e kadar",
  "ageMin": 6,
  "ageMax": 18,
  "activitiesText": "Voleybol, yüzme, jimnastik",
  "activeAthleteCount": 120,
  "worksWithDisabilities": true,
  "disabilityApproach": "INCLUSIVE",
  "disabilityTypes": ["PHYSICAL", "VISUAL"],
  "staffExperienceText": "Antrenörlerimiz engelli sporcularla çalışma eğitimi almıştır.",
  "keyPeople": [
    {
      "name": "Ayşe Yılmaz",
      "title": "Kulüp Başkanı",
      "phone": "+90 532 765 43 21",
      "email": "ayse.yilmaz@example.com"
    }
  ]
}
JSON
```

### Providers: Get provider

```bash
curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Get my account's provider

```bash
curl -sS -i -X GET "$BASE/api/v1/accounts/$ACCOUNT_ID/provider" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Update provider

```bash
curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "version": $PROVIDER_VERSION,
  "providerType": "CLUB",
  "name": "Kadıköy Gençlik Spor Kulübü (güncel)",
  "description": "Kadıköy'de çocuklar ve gençler için voleybol, yüzme ve jimnastik kursları.",
  "phone": "+90 532 123 45 67",
  "email": "info@example.com",
  "website": "https://www.example.com/kadikoy-genclik",
  "socialLinks": {
    "instagram": "https://www.instagram.com/example",
    "other": "https://www.example.com/blog"
  },
  "workingHours": {
    "days": [
      { "day": "MONDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "TUESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "WEDNESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "THURSDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "FRIDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "SATURDAY", "open": true, "opensAt": "10:00", "closesAt": "17:00" },
      { "day": "SUNDAY", "open": false }
    ],
    "publicHolidaysClosed": true
  },
  "workingHoursText": "Arife günleri 13:00'e kadar",
  "ageMin": 6,
  "ageMax": 18,
  "activitiesText": "Voleybol, yüzme, jimnastik",
  "activeAthleteCount": 120,
  "worksWithDisabilities": true,
  "disabilityApproach": "INCLUSIVE",
  "disabilityTypes": ["PHYSICAL", "VISUAL"],
  "staffExperienceText": "Antrenörlerimiz engelli sporcularla çalışma eğitimi almıştır.",
  "keyPeople": [
    {
      "name": "Ayşe Yılmaz",
      "title": "Kulüp Başkanı",
      "phone": "+90 532 765 43 21",
      "email": "ayse.yilmaz@example.com"
    }
  ]
}
JSON
```

### Providers: Create location

```bash
curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/locations" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "label": "Moda şubesi",
  "addressLine": "Moda Caddesi No: 1, Kadıköy",
  "districtId": $DISTRICT_ID,
  "neighborhoodId": $NEIGHBORHOOD_ID,
  "latitude": 40.9903,
  "longitude": 29.0290,
  "primary": true,
  "accessibility": {
    "STEP_FREE_ACCESS": true,
    "LIFT_OR_SINGLE_FLOOR": true,
    "ACCESSIBLE_TOILET": true,
    "ACCESSIBLE_CHANGING_ROOM": false,
    "ACCESSIBLE_PARKING": false
  },
  "otherAccessibilityText": "Girişte rampa var."
}
JSON
```

### Providers: List locations

```bash
curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/locations" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Get location

```bash
curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Update location

```bash
curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "version": $LOCATION_VERSION,
  "label": "Moda şubesi (güncel)",
  "addressLine": "Moda Caddesi No: 1, Kadıköy",
  "districtId": $DISTRICT_ID,
  "neighborhoodId": $NEIGHBORHOOD_ID,
  "latitude": 40.9903,
  "longitude": 29.0290,
  "primary": true,
  "accessibility": {
    "STEP_FREE_ACCESS": true,
    "LIFT_OR_SINGLE_FLOOR": true,
    "ACCESSIBLE_TOILET": true,
    "ACCESSIBLE_CHANGING_ROOM": false,
    "ACCESSIBLE_PARKING": false
  },
  "otherAccessibilityText": "Girişte rampa var."
}
JSON
```

### Providers: Delete location

```bash
curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Add transit stop

```bash
curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID/transit-stops" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "stopName": "Kadıköy İskelesi",
  "mode": "FERRY",
  "lineRefs": ["M4"],
  "distanceM": 450,
  "wheelchair": "YES"
}
JSON
```

### Providers: List transit stops

```bash
curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID/transit-stops" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Delete transit stop

```bash
curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID/transit-stops/$STOP_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Get service areas

```bash
curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/service-areas" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Put service areas

```bash
curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID/service-areas" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "districtIds": [$DISTRICT_ID]
}
JSON
```

### Providers: Create invitation

```bash
curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/invitations" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "email": "$INVITE_EMAIL",
  "role": "STAFF"
}
JSON
```

### Providers: List invitations

```bash
curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/invitations" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Revoke invitation

```bash
curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/invitations/$INVITATION_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Accept invitation

```bash
curl -sS -i -X POST "$BASE/api/v1/provider-invitations/accept" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "token": "$INVITATION_TOKEN"
}
JSON
```

### Providers: List members

```bash
curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/members" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Change member role

```bash
curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID/members/$MEMBER_ACCOUNT_ID" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "role": "OWNER"
}
JSON
```

### Providers: Remove member

```bash
curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/members/$MEMBER_ACCOUNT_ID" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Request deletion code

```bash
curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/deletion-code" \
  -H "Authorization: Bearer $TOKEN"
```

### Providers: Delete provider

```bash
curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  --data @- <<JSON
{
  "password": "$PASSWORD"
}
JSON
```

### PowerShell

Windows PowerShell has an alias `curl` for `Invoke-WebRequest`: always type `curl.exe`. Use the backtick for line breaks (or one line) and PowerShell variables such as `$BASE = "http://localhost:8080"`. The `<<JSON` here-documents above are bash only; in PowerShell put the body in a file and pass it with `--data "@body.json"`:

```powershell
'{"email":"test.user@example.com","password":"ChangeMe2026x"}' | Set-Content body.json
curl.exe -sS -i -X POST "$BASE/api/v1/auth/login" `
  -H "Content-Type: application/json" `
  --data "@body.json"
curl.exe -sS -i "$BASE/api/v1/reference/cities" -H "Authorization: Bearer $TOKEN"
```
