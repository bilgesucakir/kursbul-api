# 23. API: platform admin tools

Status: built (branch `feature/admin`, API step 9b). Requirements: [11-activity-log.md](11-activity-log.md) ("admin sees everything", "moderation actions, logins to admin tools"), [21-api-chat-and-reports.md](21-api-chat-and-reports.md) (reports), [09-open-questions.md](09-open-questions.md) Q9 (moderation: none before publishing, the admin handles reports) and Q62 (`provider.active`), [07-privacy-kvkk.md](07-privacy-kvkk.md). Schema: [12-data-model.md](12-data-model.md) (`report`, `activity_log`); migrations **V16** (`report.resolution_note`) and **V17** (`course.admin_hold_at`, `admin_hold_note`). Code: the area `admin` (`controller/admin`, `service/admin` + `service/admin/impl`, `dto/admin`, `AdminRateLimitConfig` in `config`), the two `Session` and `ActivityActions` additions below. **Not in scope:** exports (Excel / PDF), admin stats, plan gating, notifying the people an action concerns.

Every route lives under **`/api/v1/admin/...`**, needs a logged-in account of type **`ADMIN`** with a verified email, and is checked with `@PreAuthorize("@access.isAdmin()")` on the controller class. The role comes from the database on each request (doc 13). A `USER` or `PROVIDER_MANAGER` (also the owner of the provider named in the path) gets **403 `FORBIDDEN`**, no token **401**; an unknown id is **404** for an admin. JSON only, unknown fields are 400 `INVALID_REQUEST`, no `/me`. The existing routes keep their behaviour: an admin can still read a provider (`GET /providers/{id}`) and an account (`GET /accounts/{id}`) as before, and is still 403 on chat, applications, stats and the provider history (nothing was widened).

## How an admin account comes to exist

**There is no public way, on purpose.** Sign-up only accepts `USER` or `PROVIDER_MANAGER` (doc 13) and no endpoint changes an account type. An admin is made by hand in the database: sign up and verify the email like anyone, then change `account_type` with SQL as the database owner. Steps and the SQL are in [setup/admin-account.md](setup/admin-account.md). The role is read from the database on every request, so the next request of that account is already an admin request. Taking the role away is the same statement the other way round. An admin account can never be suspended through the API (below).

## 1. Reports

| Endpoint | Answer |
|---|---|
| `GET /admin/reports?status=&targetType=&page=&size=` | 200 page (`size` 1 to 100, default 20). **OPEN reports first, oldest first**, then the closed ones, oldest first. `status` is `OPEN`, `RESOLVED` or `DISMISSED`, `targetType` `MESSAGE`, `COURSE`, `PROVIDER` (`REVIEW`); another value is 400 |
| `GET /admin/reports/{reportId}` | 200 the report with the **context of its target**. **Logged** (`ADMIN_REPORT_VIEWED`) |
| `POST /admin/reports/{reportId}/resolve` / `dismiss` `{note?}` | 200 the closed report (list item). Only an `OPEN` report: else **409 `REPORT_NOT_OPEN`**. Sets `status`, `resolved_by`, `resolved_at`, `resolution_note` |

List item: `id, targetType, targetId, status, reason, reporter {accountId, name}, createdAt, resolvedAt`. `reporter` is null when the reporter's account was deleted (doc 21). **The reporter is shown minimally** (decision, doc 07 is silent): the account id and the display name ("first last"), no email, phone or birth date. The admin can open the account view for more (that view is logged).

Detail: the same fields plus `resolvedBy {accountId, name}`, `resolutionNote` and `target {exists, message, course, provider, image}`; only the part that fits `targetType` is filled and `exists` is false when the target is gone (deleted course, provider, thread or account).

- **MESSAGE:** `{conversationId, providerId, providerName, user {accountId, name}, reported, before[], after[]}`. A message item is `{id, side (USER|PROVIDER), senderAccountId, senderName, body, createdAt}`. **`before` and `after` hold up to 5 messages each, from the same conversation only** (never another thread of the provider or the user), ordered oldest first by `(created_at, id)` like the chat (doc 21). The admin reads message text here and nowhere else (doc 06: "only the two sides, and the admin for a report"); every view is logged.
- **COURSE:** `{id, name, type, lessonFormat, status, acceptingApplications, publiclyVisible, providerId, providerName, providerActive}`.
- **IMAGE:** `{id, kind, providerId, providerName, courseId, locationId, image {id, width, height, urls}, publiclyVisible}` (the three public addresses, so the admin can look at the picture; `exists` is false once it is removed).\n- **PROVIDER:** `{id, name, providerType, active, publiclyVisible}`. No contact data or member list (the provider view below has the members).

`note` (optional, 0 to 500 characters, trimmed, blank = none; unknown fields 400; longer than 500 is 400 `VALIDATION_FAILED`) is **internal**: it is stored in `report.resolution_note`, shown only to admins, **never** to the reporter (who only sees the new status in `GET /accounts/{id}/reports`) and not copied into the activity log. It must not contain personal data; this is a rule for the people who use the tool, the API cannot check it.

**Resolving or dismissing does not act on the target.** Taking something down is a separate call (section 2). Two admins closing the same report at once: the row is locked, the second gets 409. Once closed, the reporter may report the same target again (doc 21).

## 2. Moderation actions

All take an optional `{note}` body (same rules as above), answer 404 for an unknown id and write one activity-log entry in the same transaction. They answer **409 when nothing would change**, so a double click is visible.

| Endpoint | Effect | 409 |
|---|---|---|
| `POST /admin/providers/{providerId}/deactivate` / `activate` | Sets `provider.active`. While false the provider **and its courses vanish** from search, the public pages and the beacons (`PublicVisibility`, doc 18: the same 404 as an unknown id), nobody can start a thread with it, and **sending in existing threads is 409 `CONVERSATION_UNAVAILABLE`** for both sides (doc 21); reading stays. The managers still see their provider with `active: false`. Answer: the admin provider view | `PROVIDER_ALREADY_INACTIVE`, `PROVIDER_ALREADY_ACTIVE` |
| `POST /admin/accounts/{accountId}/suspend` / `reactivate` | Uses the existing account status: `DISABLED` is "suspended", `ACTIVE` is back. Suspending **revokes every refresh token and bumps the token version** (`SessionService.revokeAll`), so the person is logged out at once, a new login is **403 `ACCOUNT_DISABLED`** and a refresh is 401. Reactivating does not bring old sessions back (they stay revoked); the person logs in again. A provider whose managers are all suspended is hidden by the same visibility rule, without touching `active`. Answer: the admin account view | `ADMIN_ACCOUNT_PROTECTED` (the target is an admin, **also the caller themselves**), `ACCOUNT_ALREADY_SUSPENDED`, `ACCOUNT_NOT_SUSPENDED` |
| `POST /admin/courses/{courseId}/unpublish` | `PUBLISHED` to **`DRAFT`**, `published_at` cleared, and the course is put on **admin hold** (`course.admin_hold_at`, `admin_hold_note`, V17). While held, the provider's publish is **409 `COURSE_ON_ADMIN_HOLD`**. Answer `{id, providerId, name, status, onAdminHold}` | `INVALID_COURSE_STATE` (not published) |
| `POST /admin/courses/{courseId}/release-hold` `{note?}` | Clears the hold. The course stays `DRAFT`; **the provider publishes it again itself**. Answer as above | `COURSE_NOT_ON_HOLD` |
| `DELETE /admin/images/{imageId}` | Removes a picture of any kind (logo, cover, course photo, venue photo; doc 25): the `image` row is deleted, a database trigger queues its files for deletion from R2 (the job deletes them), and the providers team sees `ADMIN_IMAGE_REMOVED` (kind and note, no keys) in its history. Optional `{note}`. 200 `{id, kind, providerId}`; 404 `IMAGE_NOT_FOUND` | |\n| `POST /admin/messages/{messageId}/remove` | Replaces the body with the fixed marker **`[removed by admin]`**. The row, side, sender, time, read marks and reports stay. Both sides and the report detail show the marker. Answer `{id, conversationId, body}` | `MESSAGE_ALREADY_REMOVED` |

**Course takedown: DRAFT plus an admin hold, not ARCHIVED (decision).** Doc 16 has two ways out of `PUBLISHED`. `ARCHIVED` is an end state ("ended, kept for history", not editable, cannot be undone by anyone), which is wrong for a moderation step that the admin may have to take back and the provider should be able to fix. `DRAFT` alone would let the provider publish again at once, so the takedown also sets the **hold** (V17): the only route that makes a course `PUBLISHED` is the provider's publish, and it refuses a held course. The provider's own responses (`CourseResponse`) show `onAdminHold` and `adminHoldNote`: the note explains the takedown, so it is shown to the provider's team (and never to the public; public pages never show a draft anyway). Admins must put **no personal data** in it. Editing or duplicating does not lift the hold (a duplicate starts without one); only `release-hold` does. Applications and the course space stay as they are (doc 16). For a hard stop on everything of a provider, deactivate the provider instead.

**Message removal (decision):** a marker instead of deleting the row, so threads, unread counts and report links keep working. There is no flag column; clients can recognise the exact marker string. The old text is gone (no copy is kept); the admin should read the message in the report first. Reports on the message stay open until closed by hand.

## 3. Read views

| Endpoint | Answer |
|---|---|
| `GET /admin/activity` | 200 page of the **whole activity log**, newest first (`occurredAt`, then row id desc). Filters: `providerId`, `actorAccountId`, `subjectAccountId`, `targetType` (case insensitive, up to 50 characters), `targetId`, `action` (case insensitive), `actorKind` (`MANAGER` = OWNER or STAFF, `USER`, `ADMIN`, `SYSTEM`), `from`, `to` (inclusive local days, Istanbul; `to` before `from` is 400 `INVALID_PERIOD`), `page`, `size` (1 to 100) |
| `POST /admin/accounts/lookup` `{email}` | 200 one account found by its **exact email** (trimmed, case insensitive; no wildcard, no prefix, no listing). The email is in the **body, never in the URL**, so it stays out of proxy and access logs (the earlier `GET ?email=` was removed). 404 `ACCOUNT_NOT_FOUND`; a blank or missing email is 400 `VALIDATION_FAILED`. **Logged** (found or not) |
| `GET /admin/accounts/{accountId}` | 200 `{account, memberships[]}`. **Logged** |
| `GET /admin/providers/{providerId}` | 200 `{id, name, providerType, active, publiclyVisible, planCode, membership {state, planCode, freePeriodEndsAt, expiresAt, source, autoRenew}, members[], createdAt, updatedAt}`; a member is `{accountId, firstName, lastName, role, accountStatus, joinedAt}`. No emails or phones. **Logged** |

An activity entry is `{id, occurredAt, actorAccountId, actorRole, providerId, subjectAccountId, action, targetType, targetId, details}` as stored (the admin sees account ids; the provider history of doc 22 hides them). `details` never holds personal values (doc 11).

`account` is the `AccountResponse` of doc 13 (names, email, phone, birth date, home place, `status`, `emailVerified`, `hasPassword`; never a hash, token or code). `memberships` holds the provider the account manages (at most one: `{providerId, providerName, role, joinedAt}`).

## 4. Activity log

Every action and single view below writes an entry in the **same transaction** (`ActivityLogService`, actor role `ADMIN`, actor = the admin). Ids and fixed words only; **never a note, a reason or message text** (the notes of the moderation actions are the one exception, see below).

| Action | Target | Scoped to provider | Details |
|---|---|---|---|
| `ADMIN_LOGIN` | ACCOUNT (the admin) | no | none. Written by `SessionService.startSession` for every sign-in method of an account of type ADMIN |
| `ADMIN_REPORT_VIEWED` | REPORT | no | `targetType` |
| `ADMIN_REPORT_RESOLVED` / `ADMIN_REPORT_DISMISSED` | REPORT | no | `targetType`, `targetId` (no note: it is in the report row) |
| `ADMIN_ACCOUNT_LOOKUP` | ACCOUNT (null when not found) | no | `found` (never the email) |
| `ADMIN_ACCOUNT_VIEWED` | ACCOUNT | no | none |
| `ADMIN_PROVIDER_VIEWED` | PROVIDER | **no**, so the team's history has no "an admin looked" noise (filter by `targetId` in the admin log) | none |
| `ADMIN_PROVIDER_DEACTIVATED` / `ADMIN_PROVIDER_ACTIVATED` | PROVIDER | yes | `note` if given |
| `ADMIN_COURSE_UNPUBLISHED` (sets the hold), `ADMIN_COURSE_HOLD_RELEASED` | COURSE | yes | `note` if given |
| `ADMIN_ACCOUNT_SUSPENDED` / `ADMIN_ACCOUNT_REACTIVATED` | ACCOUNT | no | `note` if given |
| `ADMIN_MESSAGE_REMOVED` | MESSAGE | yes (hidden from the provider's history like all message targets, doc 22) | `note` if given |

**The note of an action that is scoped to a provider (deactivate, activate, unpublish, release-hold) is shown to that provider's team** in its history (doc 22: admins show as kind `ADMIN`, no id, but the details are returned), so write it for them ("price is misleading", not a name). That is deliberate: the provider learns why. The notes of the other actions stay internal.

Subject accounts: account actions and views set the target account as `subject_account_id`, so the entries disappear with that account's deletion (doc 11 / 07 rule). Report entries have no subject (the log holds only the report id and the target id). **Not logged:** reading the activity log itself (it would log its own reads), the report queue list. The 2-year cleanup job of doc 11 still does not exist.

## 5. Rate limit

Admin routes are limited **per admin account**: `kursbul.rate-limit.admin-per-account-per-minute`, default **120 a minute** (429 `TOO_MANY_REQUESTS` with `Retry-After`; in memory like the other limits). Implemented as an interceptor on `/api/v1/admin/**` that counts only requests of an account of type ADMIN, so refused calls of other accounts do not use up an admin's budget. The test profile raises it to 100000 (`AdminRateLimitTest` uses 4).

## Errors

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED` (note too long, blank email, size / page), `INVALID_REQUEST` (unknown field or enum value, bad uuid, missing `email`), `INVALID_PERIOD` |
| 401 | no or invalid token |
| 403 | `FORBIDDEN` (not an admin), `EMAIL_NOT_VERIFIED` |
| 404 | `REPORT_NOT_FOUND`, `PROVIDER_NOT_FOUND`, `ACCOUNT_NOT_FOUND`, `COURSE_NOT_FOUND`, `MESSAGE_NOT_FOUND` |
| 409 | `REPORT_NOT_OPEN`, `PROVIDER_ALREADY_ACTIVE`, `PROVIDER_ALREADY_INACTIVE`, `ACCOUNT_ALREADY_SUSPENDED`, `ACCOUNT_NOT_SUSPENDED`, `ADMIN_ACCOUNT_PROTECTED`, `INVALID_COURSE_STATE`, `COURSE_NOT_ON_HOLD`, `MESSAGE_ALREADY_REMOVED` |
| 429 | `TOO_MANY_REQUESTS` |

## Decisions where the docs were silent

- Reporter shown as account id plus display name; target context as described in section 1.
- The report note is a new column (V16), internal, not in the log; the admin notes of other actions are in the log details.
- Course takedown goes to `DRAFT` with an admin hold; message removal is a marker; account suspension is the existing `DISABLED` status (the only other status there is, nothing else sets it).
- Actions answer 409 when nothing changes; no automatic action when a report is closed; nobody is notified (reporter, provider, suspended person).
- `ADMIN_LOGIN` is written for every sign-in method in `startSession`. Failed logins and token refreshes are not logged.
- Views of a provider or an account are logged without provider scope; moderation actions on a provider or course are scoped to it.
- Provider and account views are new `/admin` routes; the old routes were not widened.

## Not built

- Exports, admin stats, notifications about moderation, an appeal flow, a bulk action, deleting an account or a provider on request (the owner's own deletion flows exist; deletion by an admin does not).
- Creating or removing an admin through the API (SQL only, see above), two-factor authentication for admins (worth adding before the admin web tool is used on the live system).
- Listing or searching accounts (by design), a user-side or provider-side view of what the admin did beyond the provider history entries.
- The 2-year activity-log cleanup job and a retention rule that keeps admin entries longer (doc 11 leaves it open).

## Tests

`AdminReportsTest` (queue order and filters, detail per target type with the message window from one thread only, resolve / dismiss, 409, note limits, log), `AdminModerationTest` (provider switch against search, pages, beacons and chat; suspension against tokens, refresh and login, self and admin protection; course takedown, hold blocks publish, release; message removal), `AdminReadTest` (activity filters, exact email, account and provider views, view logging, admin login), `AdminAccessMatrixTest` (every admin route: 401, 403 for users and managers with no change, 404 for an admin; the route list is compared with the registered routes), `AdminRateLimitTest`.
