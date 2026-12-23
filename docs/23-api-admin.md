# 23. API: platform admin tools

Status: built (branch `feature/admin`, API step 9b). Requirements: [11-activity-log.md](11-activity-log.md) ("admin sees everything", "moderation actions, logins to admin tools"), [21-api-chat-and-reports.md](21-api-chat-and-reports.md) (reports), [09-open-questions.md](09-open-questions.md) Q9 (moderation: none before publishing, the admin handles reports) and Q62 (`provider.active`), [07-privacy-kvkk.md](07-privacy-kvkk.md). Schema: [12-data-model.md](12-data-model.md) (`report`, `activity_log`); migrations **V16** (`report.resolution_note`) and **V17** (`course.admin_hold_at`, `admin_hold_note`). Code: the area `admin` (`controller/admin`, `service/admin` + `service/admin/impl`, `dto/admin`, `AdminRateLimitConfig` in `config`), the two `Session` and `ActivityActions` additions below. **Not in scope:** exports (Excel / PDF), admin stats, plan gating, notifying the people an action concerns.

**Admin panel step (branch `feature/admin-panel-routes`, 2026-12-06):** sections 6 and 7 below add the routes the web admin panel needs (web `kursbul-vue-ui/docs/admin-panel.md` sections 3, 8, 9; owner decisions A1, A2, A3, A6, A7 of 2026-12-06). No migration. Code: `AdminManageController` + `AdminEditService` / `AdminDeletionService`, `AdminDirectoryController` + `AdminDirectoryService`, `service/admin/support/AdminPatcher`; `AccountDeletionService` and `ProviderDeletionService` gained `deleteWithoutReauthentication` (the same deletion, used by the admin). CORS now allows `PATCH`. **Still not built from that list:** reading conversations per course or provider (A5: needs the Aydınlatma Metni and docs 06 / 07 changed first); "add a Diğer name to the fixed list" is built since 2026-12-10 (section 11).

**2FA and lists step (branch `feature/admin-2fa-lists`, 2026-12-07, migration V28):** section 8 adds the provider, course, image and membership lists, the admin course view and the counts on the account view; section 9 adds **two-factor sign-in for admins** (A4): from now on every `/api/v1/admin/**` route also needs an admin with 2FA switched on (403 `ADMIN_2FA_REQUIRED` otherwise, setting `kursbul.admin.require-2fa`, default true). Code: `AdminCatalogController` + `AdminCatalogService`; `TwoFactorController`, `AdminTwoFactorService`, `TwoFactorSignInService`, `AdminTwoFactorFilter`, `util/auth/Totp`.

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
| `DELETE /admin/images/{imageId}` | Removes a picture of any kind (logo, course photo, venue photo; doc 25): the `image` row is deleted, a database trigger queues its files for deletion from R2 (the job deletes them), and the providers team sees `ADMIN_IMAGE_REMOVED` (kind and note, no keys) in its history. Optional `{note}`. 200 `{id, kind, providerId}`; 404 `IMAGE_NOT_FOUND` | |\n| `POST /admin/messages/{messageId}/remove` | Replaces the body with the fixed marker **`[removed by admin]`**. The row, side, sender, time, read marks and reports stay. Both sides and the report detail show the marker. Answer `{id, conversationId, body}` | `MESSAGE_ALREADY_REMOVED` |

**Course takedown: DRAFT plus an admin hold, not ARCHIVED (decision).** Doc 16 has two ways out of `PUBLISHED`. `ARCHIVED` is an end state ("ended, kept for history", not editable, cannot be undone by anyone), which is wrong for a moderation step that the admin may have to take back and the provider should be able to fix. `DRAFT` alone would let the provider publish again at once, so the takedown also sets the **hold** (V17): the only route that makes a course `PUBLISHED` is the provider's publish, and it refuses a held course. The provider's own responses (`CourseResponse`) show `onAdminHold` and `adminHoldNote`: the note explains the takedown, so it is shown to the provider's team (and never to the public; public pages never show a draft anyway). Admins must put **no personal data** in it. Editing or duplicating does not lift the hold (a duplicate starts without one); only `release-hold` does. Applications and the course space stay as they are (doc 16). For a hard stop on everything of a provider, deactivate the provider instead.

**Message removal (decision):** a marker instead of deleting the row, so threads, unread counts and report links keep working. There is no flag column; clients can recognise the exact marker string. The old text is gone (no copy is kept); the admin should read the message in the report first. Reports on the message stay open until closed by hand.

## 3. Read views

| Endpoint | Answer |
|---|---|
| `GET /admin/activity` | 200 page of the **whole activity log**, newest first (`occurredAt`, then row id desc). Filters: `providerId`, `actorAccountId`, `subjectAccountId`, `targetType` (case insensitive, up to 50 characters), `targetId`, `action` (case insensitive), `actorKind` (`MANAGER` = OWNER or STAFF, `USER`, `ADMIN`, `SYSTEM`), `from`, `to` (inclusive local days, Istanbul; `to` before `from` is 400 `INVALID_PERIOD`), `page`, `size` (1 to 100) |
| `POST /admin/accounts/lookup` `{email}` | 200 one account found by its **exact email** (trimmed, case insensitive; no wildcard, no prefix, no listing). The email is in the **body, never in the URL**, so it stays out of proxy and access logs (the earlier `GET ?email=` was removed). 404 `ACCOUNT_NOT_FOUND`; a blank or missing email is 400 `VALIDATION_FAILED`. **Logged** (found or not) |
| `GET /admin/accounts/{accountId}` | 200 `{account, memberships[]}`. **Logged** |
| `GET /admin/providers/{providerId}` | 200 `{id, name, providerType, active, publiclyVisible, planCode, membership {state, planCode, freeTrial, expiresAt, source, autoRenew}, members[], createdAt, updatedAt}`; a member is `{accountId, firstName, lastName, role, accountStatus, joinedAt}`. No emails or phones. **Logged** |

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
| `ADMIN_EDITED` (section 6) | ACCOUNT, PROVIDER, LOCATION or COURSE | yes for PROVIDER, LOCATION, COURSE; no for ACCOUNT (subject = the account) | `fields` (the names of the changed fields, never their values) and `note` |
| `ADMIN_ACCOUNT_DELETED` | ACCOUNT | no, and **no subject**: the entry must survive the deletion it records | `note` if given |
| `ADMIN_PROVIDER_DELETED` | PROVIDER | **no** (the provider's log is deleted with it) | `note` if given |
| `ADMIN_COURSE_DELETED` | COURSE | yes | `note` if given |
| `ADMIN_PLAN_CHANGED` | PROVIDER_MEMBERSHIP | yes | `from`, `to` (plan codes) and `note` |
| `ADMIN_BRANCH_ADDED` (section 11) | BRANCH or SUB_BRANCH, no id | no | `type`, `branchId`, `subBranchId`, `mapped`, `movedCourses`, `note` (never the custom name) |
| `ADMIN_ACCOUNTS_LISTED` (section 7, A1) | ACCOUNT, no id | no | `page`, `type`, `status`, `nameSearch` (true / false: **never the searched text**), `results` |
| `ADMIN_APPLICATIONS_LISTED` | APPLICATION, no id | no | `page`, `status`, `courseId`, `providerId`, `results` |
| `ADMIN_APPLICATION_VIEWED` | APPLICATION | no (the team does not see the admin reading) ; subject = the applying account | none |

The owner's own service writes its usual entry too when an admin edits or deletes through it (`COURSE_UPDATED`, `PROVIDER_UPDATED`, `LOCATION_UPDATED`, `ACCOUNT_PROFILE_UPDATED`, `COURSE_DELETED`, with actor role ADMIN), as before when an admin used the provider routes; `ADMIN_EDITED` / `ADMIN_*_DELETED` add the note. The edit, plan and course-deletion notes are **shown to the provider's team** ("Kursbul tarafından düzenlendi" in the web), so they are written for them.

**The note of an action that is scoped to a provider (deactivate, activate, unpublish, release-hold) is shown to that provider's team** in its history (doc 22: admins show as kind `ADMIN`, no id, but the details are returned), so write it for them ("price is misleading", not a name). That is deliberate: the provider learns why. The notes of the other actions stay internal.

Subject accounts: account actions and views set the target account as `subject_account_id`, so the entries disappear with that account's deletion (doc 11 / 07 rule). Report entries have no subject (the log holds only the report id and the target id). **Not logged:** reading the activity log itself (it would log its own reads), the report queue list. The 2-year cleanup job of doc 11 still does not exist.

## 6. Edits, deletions and the plan switch (admin panel A7, A2, A3)

| Endpoint | Answer |
|---|---|
| `PATCH /admin/accounts/{accountId}` `{note, changes}` | 200 the admin account view. Fields: `firstName`, `lastName`, `phone`, `homeCityId`, `homeDistrictId`, `homeNeighborhoodId`, `language`: what the person edits themself (doc 13). **Never `email`** (400 `UNKNOWN_FIELD`: it changes only through the person's own email-change flow with the code); `birthDate` neither (the person cannot change it either). An admin account (also oneself) is 409 `ADMIN_ACCOUNT_PROTECTED` |
| `PATCH /admin/providers/{providerId}` `{note, version, changes}` | 200 `ProviderResponse` (doc 15). Every field of the owner's `ProviderRequest`, `workingHours` included (V32: the object of doc 15 "Working hours", or null to clear, which only the admin edit can do: the owner's PUT keeps the hours when it leaves the field out; without it in `changes` the hours stay, and the `fields` of the log entry name `workingHours` only when it was sent and differs) |
| `PATCH /admin/providers/{providerId}/locations/{locationId}` `{note, version, changes}` | 200 `LocationResponse`. Every field of `LocationRequest`; the location is looked up **together with the provider of the path** (another provider's location: 404) |
| `PATCH /admin/courses/{courseId}` `{note, version, changes}` | 200 `CourseResponse` (doc 16). Every field of `CourseRequest`. The admin hold is not touched. **Course discount (İndirim, doc 16, built V26):** `discountType`, `discountValue` and `discountEndsAt` are editable here like any other field and the owner's rules apply to the admin exactly (400 `INVALID_DISCOUNT`, `DISCOUNT_INCONSISTENT`, `DISCOUNT_ON_FREE_COURSE`; setting a discount on a free course in the same edit that makes it paid is fine). Clear a discount with `{"changes": {"discountType": null, "discountValue": null, "discountEndsAt": null}}`. The history entry lists the field names only, and the discount change also writes `COURSE_DISCOUNT_CHANGED` (doc 16). Example: `{"note": "Indirim eklendi", "version": 3, "changes": {"discountType": "PERCENT", "discountValue": 25}}` on a paid 200 TRY course answers `discountedPriceAmount` 150.00 and `hasActiveDiscount` true. The sponsor deals of doc 28 are a separate thing and never part of a course edit |
| `DELETE /admin/accounts/{accountId}` `{note?}` | 200 `{id, targetType, removed {applications, conversations}}`. The person's own deletion (doc 07: listeners, Apple revoke, membership Q58, the account's log, the row and its cascade) **without the re-authentication**. 409 `ADMIN_ACCOUNT_PROTECTED` (an admin, also oneself), 409 `SOLE_PROVIDER_OWNER` (delete or hand over the provider first) |
| `DELETE /admin/providers/{providerId}` `{note?}` | 200 `{…, removed {courses, locations, applications, conversations}}`. The owner's own deletion (doc 07: applications deleted and their users told, the provider's log, courses, locations, pictures queued for R2, threads, invitations); the managers' accounts stay |
| `DELETE /admin/courses/{courseId}` `{note?}` | 200 `{…, removed {}}`. The provider's own deletion: 409 `COURSE_HAS_APPLICATIONS` when it has applications (unpublish or archive it instead, doc 16) |
| `POST /admin/providers/{providerId}/membership/plan` `{plan, note}` | 200 the admin provider view. `plan` is `STARTER` or `PRO` (else 400 `VALIDATION_FAILED`). Changes the plan of the **running** (ACTIVE or GRACE) membership row; dates, source and payer stay. 409 `NO_RUNNING_MEMBERSHIP` (free period or nothing: there is no admin grant, Q57), 409 `PLAN_ALREADY_SET` |

**How an edit works (decision).** `changes` holds only the fields to change, named as in the owner's request; a field sent as `null` is cleared. The server reads the object through the owner's service, writes it as the owner's request, lays `changes` over it (`AdminPatcher`), validates the result with the request's own constraints and saves it **through the owner's service**, so every rule of doc 13 / 15 / 16 applies unchanged (type rules, location checks, pins, optimistic locking with `version`: 409 `STALE_VERSION`). Errors: `note` missing, blank or over 500 characters 400 `VALIDATION_FAILED`; a name that is not a field of the request, or `version` inside `changes`, 400 `UNKNOWN_FIELD`; `changes` not an object 400 `INVALID_REQUEST`; nothing would change 409 `NO_CHANGES`; the owner's own codes (for example 400 `TRYOUT_SPORTS_ONLY`) as they are. Why a merge and not a full `PUT`: the panel edits one section at a time, and the log should name exactly the fields the admin changed.

**Plan switch (decision).** Only to fix a problem (A3), for example a store purchase that arrived with the wrong product. The next store notification for that purchase sets the plan from the store's product again: the store stays the source of truth. Creating a membership by hand stays impossible.

**Deletion (decision).** The deletion entries are written after the deletion, with no subject and (account, provider) no provider scope, so they survive the log clean-up that the deletion itself does. Softer actions (suspend, deactivate, unpublish) come first in the panel; the API does not force that order.

## 7. Lists and counts (admin panel 3.1, 3.3, 3.6, 3.9)

| Endpoint | Answer |
|---|---|
| `GET /admin/overview` | 200 `{accountsByType {USER, PROVIDER_MANAGER, ADMIN}, accountsByStatus {ACTIVE, DISABLED}, providers {active, inactive, noActiveManager}, coursesByStatus {DRAFT, PUBLISHED, ARCHIVED}, coursesOnAdminHold, applicationsLast30Days, openReports}`. Counts only. `noActiveManager`: active providers whose managers are all suspended (hidden from the public, doc 18). Not logged |
| `GET /admin/accounts?type=&status=&q=&page=&size=` | 200 page of `{id, accountType, status, firstName, lastName, emailVerified, createdAt}`, newest first. **No email, phone or birth date** (A1). Any other query parameter (such as `email` or `phone`) is 400 `INVALID_REQUEST`, never silently ignored, so contact data cannot be put in the URL. `q` (up to 100 characters) is a "contains" on "first last", Turkish-folded (below), `%` and `_` are plain characters. **Every page is logged** (`ADMIN_ACCOUNTS_LISTED`, without the searched text) |
| `GET /admin/applications?status=&courseId=&providerId=&type=&from=&to=&page=&size=` | 200 page of `{id, status, courseId, courseType, courseName, providerId, providerName, accountId, applicantFirstName, applicantLastName, submittedAt, updatedAt}`, newest first. `from` / `to` are local days (Istanbul) of `submittedAt`, `to` before `from` is 400 `INVALID_PERIOD`. No contact or health data. Every page is logged |
| `GET /admin/applications/{applicationId}` | 200 every answer of the form (applicant with phone, guardian, notes, tryout, rejection, removal, the times) **except the health data** (height, weight, support needs; owner decision A6, 2026-12-06: **the admin never sees it**. The answer has no field for it and the health row is never read). **Logged** (`ADMIN_APPLICATION_VIEWED`). 404 `APPLICATION_NOT_FOUND` |
| `GET /admin/branches` | 200 `{types [{type, courseCount, publishedCount, categories [{id, slug, nameTr, nameEn, active, courseCount, publishedCount, branches [{…, subBranches [{…}]}]}]}], uncategorized []}`: all five types, inactive entries included. `courseCount` counts courses of every status |
| `GET /admin/custom-branches?type=&page=&size=` | 200 page of `{name, type, courseCount, publishedCount}`: the "Diğer" names (`course.custom_branch_name`), grouped per type, most used first (`size` default 50) |

**Turkish letters (decision, 2026-12-06).** Storing is plain UTF-8 and was never a problem. Matching is: Postgres `lower()` / `ilike` follow the database locale, so "ZIPZIP" lower-cases to "zipzip", not "zıpzıp", and "Işık" is not found by "ISIK". The name search and the "Diğer" grouping therefore use **`fold_tr`** (V11, the function the public search already uses; its Java twin is `Text.fold`): İ, I, ı → i, and ş, ğ, ü, ö, ç, â, î, û → s, g, u, o, c, a, i, u, then lower case. So "Işıkçı", "IŞIKÇI", "isikci" and "işikçi" find the same person, and "Zıpzıp Şişe", "ZIPZIP ŞİŞE" and "zipzip sise" are one "Diğer" name. The price: names that differ only in those letters fall together ("Çan" and "Can"), the same as in the public search.

## 8. Lists of providers, courses, pictures and memberships, the course view, account counts (admin panel 3.3 to 3.8)

Branch `feature/admin-2fa-lists`, 2026-12-07, no migration. Code: `AdminCatalogController`, `AdminCatalogService` + `AdminCatalogServiceImpl`. Read only, newest first, `page` / `size` (1 to 100, default 20) like section 7. **No email, phone, birth date or health data in any of them**, so reading them is **not logged** (only the views of people are, section 4); "visible" always comes from the same fragments as the public search (`PublicVisibilitySql`).

| Endpoint | Answer |
|---|---|
| `GET /admin/providers?q=&active=&visible=&type=&page=&size=` | page of `{id, name, providerType, city, active, publiclyVisible, planCode, courseCount, createdAt}`. `q` is a Turkish-folded "contains" on the name; `active` is the switch, `visible` what the public sees; inactive and hidden providers are in the list. `city` is the primary venue's city (null without one), `planCode` the provider's plan row |
| `GET /admin/courses?q=&status=&type=&providerId=&onHold=&page=&size=` | page of `{id, name, providerId, providerName, type, status, onAdminHold, acceptingApplications, publiclyVisible, updatedAt}`, most recently changed first; drafts, archived and held courses included |
| `GET /admin/courses/{courseId}` | `{course, providerId, providerName, providerActive, publiclyVisible, counts {applications {status: n}, applicationsTotal, savedBy, conversations}}`. `course` is the provider's own `CourseResponse` (every field, `onAdminHold`, `adminHoldNote`). Counts only: the applications and the accepted members are read through `GET /admin/applications?courseId=` (`status=ACCEPTED`); **conversations are not readable here** (A5 waits for the legal text). 404 `COURSE_NOT_FOUND` |
| `GET /admin/images?kind=&providerId=&page=&size=` | page of `{id, kind, providerId, providerName, courseId, locationId, image {id, width, height, urls}, publiclyVisible, createdAt}` |
| `GET /admin/memberships?state=&plan=&freeTrial=&source=&page=&size=` | page of `{providerId, providerName, state, planCode, freeTrial, source, expiresAt, autoRenew}` (`plan` STARTER or PRO, `freeTrial` true or false; V38), one row per provider, same rules as doc 27 (a running ACTIVE / GRACE row, else the free period, else NONE with the newest bought membership's end and source). `plan` is `STARTER`, `PRO` or `FREE_PERIOD` (else 400 `VALIDATION_FAILED`). No payer |

**Counts on the account view.** `GET /admin/accounts/{accountId}` (and the lookup) now answers `{account, memberships, counts {applications, savedCourses, conversations, reportsMade}}`: plain numbers, no contents. `conversations` are the threads the person has as a user.

## 9. Two-factor sign-in for admins (owner decision A4)

Branch `feature/admin-2fa-lists`, 2026-12-07, migration **V28** (`admin_two_factor`, `admin_recovery_code`). The auth side is also in [doc 13](13-auth.md#two-factor-sign-in-for-admins).

**Design.** TOTP, RFC 6238 (HMAC-SHA1, 6 digits, 30 seconds), written with `javax.crypto` in `util/auth/Totp` (checked against the RFC test vectors). A code is accepted for the current step and one step either side (phone clock drift) and **only once**: `admin_two_factor.last_used_step` holds the newest accepted step and a step at or below it is refused (row lock, so two parallel requests with the same code cannot both pass). The secret (20 random bytes) is made on the server, stored **only encrypted** with `FieldEncryptor` and never logged, never in the activity log. It is shown once, at enrolment, as the `otpauth://` address (for the QR code) and as Base32 text. Recovery codes: 10 per enrolment, 10 characters each (`ABCDE-FGHJK`, no look-alike letters), stored only as `HMAC-SHA256(TOKEN_PEPPER)` hashes (purpose `admin-recovery`), single use.

**Enrolment** (the admin's own account only: `@access.isSelf(#accountId) and @access.isAdmin()`, everyone else 403 `FORBIDDEN`; not under `/admin`, so an admin without 2FA can use them):

| Endpoint | Answer |
|---|---|
| `GET /accounts/{accountId}/two-factor` | `{enabled, enrolmentPending, recoveryCodesRemaining}` |
| `POST /accounts/{accountId}/two-factor/enrolment` | 201 `{otpauthUri, secret}`, shown once. Starting again before the confirm replaces the secret. 409 `TWO_FACTOR_ALREADY_ENABLED` once on. Limit: the resend numbers (5 an hour per account) |
| `POST /accounts/{accountId}/two-factor/confirm` `{code}` | 200 `{recoveryCodes[]}`, shown once; 2FA is on from now. 400 `INVALID_TWO_FACTOR_CODE`, 409 `TWO_FACTOR_NOT_STARTED` / `TWO_FACTOR_ALREADY_ENABLED`. Limit: the code-check numbers (10 per 15 minutes per account) |

**Sign-in.** For an account of type `ADMIN` with 2FA on, **every** first-factor method answers a challenge instead of tokens: `POST /auth/login` gives `{result: "TWO_FACTOR_REQUIRED", challengeToken, challengeExpiresIn}`, `POST /auth/google` and `/auth/apple` the same (`result` is a new value of `SocialSignInResponse`). Login now also answers `result: "SESSION"` with the old fields. The challenge token is our own JWT (HS256, `use = two_factor`, `sub` = account id, 5 minutes, `kursbul.admin.two-factor-challenge-ttl`); it is never accepted as an access token. `POST /api/v1/auth/2fa/verify {challengeToken, code, deviceLabel?}` (public) takes the 6-digit code or a recovery code and answers the normal token response. `ADMIN_LOGIN` is written when the session starts, i.e. here. **Every failure** (bad or expired challenge, wrong code, a code already used, a recovery code unknown or used, a suspended account) is the same 401 `INVALID_TWO_FACTOR_CODE` with the same text, so nothing tells which part was wrong. Rate limits: like login, per IP and per account (30 / 10 per 15 minutes by default, buckets `2fa-ip`, `2fa-account`), 429 `TOO_MANY_REQUESTS`. A refresh does not need the code again (the session already passed it).

**The gate.** `AdminTwoFactorFilter` (after the email check): an ADMIN without 2FA calling `/api/v1/admin/**` gets **403 `ADMIN_2FA_REQUIRED`**, so the web can send the admin to the enrolment. It reads the database on every request. Switch: `kursbul.admin.require-2fa` (env `ADMIN_REQUIRE_2FA`, default **true**; tests keep it on and enrol their admin with a helper). **Bootstrap:** an account that was just made an admin by SQL has no 2FA, so the first admin routes are blocked until it enrols; whoever holds that session can enrol first, so enrol straight after promoting the account (setup/admin-account.md).

**Disable / reset: SQL by the database owner only, no API route** (lost device and lost recovery codes):
`delete from admin_recovery_code where account_id = '<id>'; delete from admin_two_factor where account_id = '<id>';` then the admin enrols again. Both tables are deleted with the account.

**Activity log** (actor and subject = the admin, ids only, no provider scope): `ADMIN_2FA_ENROLMENT_STARTED`, `ADMIN_2FA_ENABLED` (details: how many recovery codes), `ADMIN_2FA_RECOVERY_CODE_USED` (details: how many are left), plus the existing `ADMIN_LOGIN` after a verified sign-in. Failed codes are **not** logged and there is no lockout beyond the rate limit (a lockout would let anyone who knows the password lock the admin out; the 429 slows guessing the same way as at login).

## 10. Promotions (Kampanyalar, doc 28)

Admin CRUD of sponsor promotions under `/api/v1/admin/promotions` (`AdminPromotionController`, admins only, same class-level check and rate limit as the other admin routes). Full request and answer shapes, validation and error codes are in [doc 28](28-promotions.md) section 3.

| Route | Answer |
|---|---|
| `GET /admin/promotions?status=&page=&size=` | 200 page of the admin view |
| `GET /admin/promotions/{promotionId}` | 200 the admin view; 404 `PROMOTION_NOT_FOUND` |
| `POST /admin/promotions` | 201 the admin view (DRAFT unless `status: ACTIVE`). **Logged** `ADMIN_PROMOTION_CREATED` |
| `PUT /admin/promotions/{promotionId}` `{…, version}` | 200; full replace with the version (400 `VERSION_REQUIRED`, 409 `STALE_VERSION`, 409 `PROMOTION_ENDED`). **Logged** `ADMIN_PROMOTION_CHANGED` (names of the changed fields) |
| `POST /admin/promotions/{promotionId}/end` | 200; ACTIVE to ENDED, else 409 `PROMOTION_NOT_ACTIVE`. **Logged** `ADMIN_PROMOTION_ENDED` |
| `DELETE /admin/promotions/{promotionId}` | 204; drafts only, else 409 `PROMOTION_NOT_DRAFT`. **Logged** `ADMIN_PROMOTION_DELETED` |

The log entries (target type `PROMOTION`, no provider scope) hold the status, changed field names and the version, never sponsor text, titles or codes; views are not logged. Promotions are never part of a course edit (section 6). Users read the active ones through `GET /api/v1/promotions` (doc 28).

## 11. "Diğer" names into the fixed list, and admin transit stops (2026-12-10, no migration)

Code: `AdminBranchController` + `AdminBranchService` / `AdminBranchServiceImpl`; `PUT .../transit-stops` is in `AdminManageController` / `AdminEditService.replaceTransitStops` (`LocationService.replaceStops`). Admins only, behind the 2FA gate like every `/admin` route.

**`POST /api/v1/admin/custom-branches/promote`** body `{type, name, categoryId?, parentBranchId?, targetBranchId?, nameTr?, nameEn?, slug?, note?}`. `type` and `name` are the group exactly as `GET /admin/custom-branches` shows it (matched like that list: `fold_tr(trim(...))`, per type).

- **Create a branch** (no `parentBranchId`, no `targetBranchId`): `categoryId`, `nameTr`, `nameEn` required; the category must be of `type` (400 `CATEGORY_TYPE_MISMATCH`; unknown 404 `BRANCH_CATEGORY_NOT_FOUND`).
- **Create a sub-branch** (`parentBranchId`): the parent must be an active branch of `type` (400 `BRANCH_TYPE_MISMATCH`; 404 `BRANCH_NOT_FOUND`); `categoryId` is ignored.
- **Map onto an existing branch** (`targetBranchId`): nothing is created; the branch must be active and of `type`; `categoryId`, `parentBranchId`, `nameTr`, `nameEn` and `slug` must be absent (400 `VALIDATION_FAILED`).
- **Slug:** given (`^[a-z0-9]+(-[a-z0-9]+)*$`, else 400 `INVALID_SLUG`) or derived from `nameTr` (Turkish fold, lower case, hyphens). A branch slug is unique in the whole list; a sub-branch slug within its parent: 409 `BRANCH_SLUG_EXISTS`.
- **Same name:** 409 `BRANCH_EXISTS` when an active branch or sub-branch of that type already has the folded `nameTr` or the folded custom name; the message and `details {existingId, existingKind}` say which, so the admin can map instead (`targetBranchId`).
- A name no course of that type uses: 404 `CUSTOM_BRANCH_NOT_FOUND`.
- Then **every course of that type whose custom name matches** (any status) gets `branch_id` = the branch (for a sub-branch: the parent, plus a `course_sub_branch` link), `custom_branch_name` null, `version` + 1. One transaction; the reference cache is evicted after the commit (doc 14).
- Answer **200** `{branchId, subBranchId, movedCourses}`: `branchId` is the new branch, the target branch, or the parent of the new sub-branch; `subBranchId` only for a sub-branch (else null).
- **Logged** `ADMIN_BRANCH_ADDED`, target `BRANCH` or `SUB_BRANCH` without a target id (integer ids), no provider scope; details `type, branchId, subBranchId?, mapped, movedCourses, note?`, never the custom name.

**`PUT /api/v1/admin/providers/{providerId}/locations/{locationId}/transit-stops`** body `{note, stops: [{stopName, mode, lineRefs?, distanceM?, wheelchair?, source?}]}`: each stop has the owner's rules (doc 15 "Transit stops": `source` MANUAL or OSM, GTFS is 400 `INVALID_TRANSIT_SOURCE`, always `confirmedByProvider`). The list **replaces** all stops of the location (an empty list clears them); at most 30 (409 `TRANSIT_STOP_LIMIT_REACHED`). `note` required (1 to 500, no personal data). Answer 200 the saved stops (as the owner's list). 404 `PROVIDER_NOT_FOUND`, 404 `LOCATION_NOT_FOUND` (a location of another provider). **Logged** `ADMIN_EDITED` (target `LOCATION`, provider-scoped so the kurum owner sees the note in the history (staff do not see LOCATION entries); details `fields: ["transitStops"]`, `stopCount`, `note`; no stop names).

## 5. Rate limit

Admin routes are limited **per admin account**: `kursbul.rate-limit.admin-per-account-per-minute`, default **120 a minute** (429 `TOO_MANY_REQUESTS` with `Retry-After`; in memory like the other limits). Implemented as an interceptor on `/api/v1/admin/**` that counts only requests of an account of type ADMIN, so refused calls of other accounts do not use up an admin's budget. The test profile raises it to 100000 (`AdminRateLimitTest` uses 4).

## Errors

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED` (note too long, missing or blank where required, blank email, size / page, plan not STARTER / PRO), `INVALID_REQUEST` (unknown field or enum value, bad uuid, missing `email`, `changes` not an object), `UNKNOWN_FIELD` (a field in `changes` that cannot be edited), `INVALID_PERIOD`, the promotion codes `INVALID_URL`, `INVALID_PROMOTION_PERIOD`, `PROMOTION_STATUS_INVALID`, `VERSION_REQUIRED` (doc 28), and the owner's own rule codes on an edit |
| 401 | no or invalid token |
| 403 | `FORBIDDEN` (not an admin), `EMAIL_NOT_VERIFIED`, `ADMIN_2FA_REQUIRED` (admin without two-factor, section 9) |
| 404 | `COURSE_NOT_FOUND` (also the course view), `REPORT_NOT_FOUND`, `PROVIDER_NOT_FOUND`, `ACCOUNT_NOT_FOUND`, `COURSE_NOT_FOUND`, `MESSAGE_NOT_FOUND`, `APPLICATION_NOT_FOUND`, `PROMOTION_NOT_FOUND`, the location's own 404 |
| 409 | `REPORT_NOT_OPEN`, `PROVIDER_ALREADY_ACTIVE`, `PROVIDER_ALREADY_INACTIVE`, `ACCOUNT_ALREADY_SUSPENDED`, `ACCOUNT_NOT_SUSPENDED`, `ADMIN_ACCOUNT_PROTECTED`, `INVALID_COURSE_STATE`, `COURSE_NOT_ON_HOLD`, `MESSAGE_ALREADY_REMOVED`, `NO_CHANGES`, `STALE_VERSION`, `SOLE_PROVIDER_OWNER`, `COURSE_HAS_APPLICATIONS`, `NO_RUNNING_MEMBERSHIP`, `PLAN_ALREADY_SET`, `PROMOTION_ENDED`, `PROMOTION_NOT_ACTIVE`, `PROMOTION_NOT_DRAFT` |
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

- Exports, admin stats, notifications about moderation (nobody is told about an admin edit or deletion either, except the provider's history and the users of a deleted provider's applications), an appeal flow, a bulk action.
- Creating or removing an admin through the API (SQL only, see above). Turning 2FA off for an admin is SQL only too (section 9). Not done in 2FA: regenerating recovery codes, a lockout after failed codes (the rate limit only), logging failed codes.
- Reading conversations per course or provider (A5): waits for docs 06 / 07 and the Aydınlatma Metni to say that Kursbul staff can read messages for support and safety.
- From the web panel spec: a user-side view of what the admin did (beyond the provider history entries). ("Add a Diğer name to the fixed list" is built, section 11.)
- The application status history (the activity log holds it; the admin filters `targetId`).
- The 2-year activity-log cleanup job and a retention rule that keeps admin entries longer (doc 11 leaves it open).

## Tests

`AdminReportsTest` (queue order and filters, detail per target type with the message window from one thread only, resolve / dismiss, 409, note limits, log), `AdminModerationTest` (provider switch against search, pages, beacons and chat; suspension against tokens, refresh and login, self and admin protection; course takedown, hold blocks publish, release; message removal), `AdminReadTest` (activity filters, exact email, account and provider views, view logging, admin login), `AdminAccessMatrixTest` (every admin route: 401, 403 for users and managers with no change, 404 for an admin; the route list is compared with the registered routes), `AdminRateLimitTest`, `AdminManageTest` (edits change only the sent fields, owner rules, stale version, body checks, email never, admin protected, location under the wrong provider 404, the three deletions with their refusals and surviving log entries, plan switch), `AdminDirectoryTest` (overview, account list without contact data and logged without the search text, Turkish folding, applications without health data and logged, branch and "Diğer" counts). `AdminCatalogTest` (provider, course, image and membership lists with paging, filters, hidden things and no contact data; the course view; the account counts), `TwoFactorTest` (RFC 6238 vectors, enrolment and confirm, encrypted secret and hashed recovery codes, the sign-in challenge for password and Google, wrong / reused / malformed codes with one answer, recovery code single use, the admin gate and its enrolment exception). The shared test helper `admin()` enrols its admin, so every admin test runs with 2FA on. `IdorMatrixTest` covers the new id routes (and the three two-factor routes) (403 for everyone else, also the owner of the id).
