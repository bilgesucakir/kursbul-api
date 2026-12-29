# 20. API: course space, events, in-app notifications

Status: built (branch `feature/course-space`, API step 7). Requirements: [06-course-space-events-notifications.md](06-course-space-events-notifications.md), [05-applications.md](05-applications.md) (who is a member), [09-open-questions.md](09-open-questions.md) (Q48: group and one-to-one, every type). Schema: [12-data-model.md](12-data-model.md) sections 2, 8 and 11 (`announcement`, `course_event`, `notification`, `notification_preference`): **no migration was needed**, the tables already existed (V1). Code: the area `coursespace` (`ProviderCourseSpaceController`, `AccountCourseSpaceController`, `CourseSpaceService`, `MemberSpaceService`, `CourseSpaceNotifier`, `dto/coursespace`) and the area `notification` (`NotificationController`, `NotificationService`, `NotificationPreferenceService`, `NotificationPreferences`, `dto/notification`); `ApplicationNotifier` reads the preferences. Tests: `coursespace/CourseSpaceTest` and the routes in `security/IdorMatrixTest`.

**Read marks ("x people read this", added with migration `V20__course_space_reads.sql`, branch `feature/map-reads`):** the tables `announcement_read` and `event_read`, `service/coursespace/CourseSpaceReadService`, the `POST .../read` routes and the counts on the provider side, see "Read marks" below. Tests: `coursespace/CourseSpaceReadsTest` and the routes in `security/IdorMatrixTest`.

Every endpoint needs a logged-in account with a **verified email** (doc 13). JSON only, unknown fields are 400 `INVALID_REQUEST`. No `/me`: the account id or the provider id is in the path and checked on the server (`@access`).

## Who is in a course space

- **Members** = accounts with an `ACCEPTED` application to the course, **or** (since M6, [doc 31](31-api-course-joins.md) section 4) accounts linked to a student with an **open enrolment** in the course (accepted joins, matched or hand-enrolled students). Nothing is stored: the check is a live query on every request (doc 12, section 8). A parent with two accepted children is **one** member: the content exists once and one notification is written per post.
- **Staff** = OWNER and STAFF of the course's provider (`@access.isProviderMember`). They are equal here. **Admins get 403 on the provider routes**, like on the application routes (doc 19: the member list holds students' names), and 403 on the account routes (self only).
- The space works the same for `GROUP` and `ONE_TO_ONE` courses and for all five types (Q48). Nothing in the code looks at the type or the lesson format.
- **Students and guardians are read only in v1.** No replies, comments or reactions on announcements (a `POST` on the member routes is 405). This is a **decision that can change**: chat comes in step 8, and replies under an announcement may come with it.

### When access ends

The member routes check `ACCEPTED` on every request, so access ends **at once** when the application becomes `LEFT` (the student leaves: `POST /accounts/{id}/applications/{id}/leave`), `REMOVED` (the staff removes the student: the application's `remove` action, doc 19) or anything else. A former member, an applicant who is not accepted yet (`SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING`, `WITHDRAWN`, `REJECTED`) and a stranger all get **exactly the same 404 `COURSE_NOT_FOUND`** as for a course that does not exist (same body: no existence leak). Applying again and being accepted again brings the access back. Notifications already written stay in the inbox (they hold ids only).

### Course status

| Course | Space |
|---|---|
| `PUBLISHED` | read and write for staff, read for members |
| `DRAFT` | same as published. A draft that has members is a course that was **unpublished** after people were accepted (nothing forbids it in doc 16), and the members must not lose their space. A never-published draft has no accepted members, so nothing is visible except to staff |
| `ARCHIVED` | **read only for staff too**: create, update and delete answer 409 `COURSE_ARCHIVED` (the code the course API already uses). Members and staff can still read everything, and the member list stays |
| deleted | a course with any application cannot be deleted (409 `COURSE_HAS_APPLICATIONS`, doc 19), so a deleted course never has members. A course without applications is deleted with its announcements and events (database cascade) and nobody is affected |

A provider that was **deactivated** by an admin (`provider.active = false`) does not change the space (members keep reading; staff keep their access). Open: whether a suspended provider should freeze its spaces.

## Endpoints

### Provider side (`/api/v1/providers/{providerId}/courses/{courseId}`, OWNER and STAFF)

| Endpoint | Answer |
|---|---|
| `GET .../announcements?page=&size=` | 200 page, **pinned first, then newest** |
| `POST .../announcements` `{title, body, pinned?}` | 201 the announcement. Tells the members (below) |
| `GET .../announcements/{announcementId}` | 200 |
| `PUT .../announcements/{announcementId}` `{title, body, pinned?}` | 200, full replace (`pinned` missing = false). Tells nobody |
| `DELETE .../announcements/{announcementId}` | 204 |
| `GET .../events?past=false&page=&size=` | 200 page. **Upcoming by default, soonest first**; `past=true`: events that are over, newest first |
| `POST .../events` `{title, startsAt, endsAt?, place?, description?, linkUrl?}` | 201 the event. Tells the members |
| `GET .../events/{eventId}` | 200 |
| `PUT .../events/{eventId}` | 200, full replace. Tells nobody |
| `DELETE .../events/{eventId}` | 204 |
| `GET .../members?page=&size=` | 200 page of the accepted students: `{applicationId, applicantFirstName, applicantLastName, acceptedAt}`, ordered by first name |

Page size 1 to 100 (default 20), page from 0.

Every announcement and event of these answers (lists, one item, and the answer of create and update) also holds **`readCount`** and **`audienceCount`** (numbers, see "Read marks").

**Removing a member** is not a new endpoint: use the existing application action `POST /api/v1/providers/{providerId}/applications/{applicationId}/remove` `{version, note?}` (doc 19) with the `applicationId` of the member list. `ACCEPTED` becomes `REMOVED`, the student gets the usual application notification, and the space is closed to them at once. **Closing the space when the course ends** is archiving the course (`POST .../courses/{courseId}/archive`, doc 16).

### Member side (`/api/v1/accounts/{accountId}`, self only; an admin gets 403 as well)

| Endpoint | Answer |
|---|---|
| `GET /courses/{courseId}/announcements?page=&size=` | 200 page, pinned first, then newest |
| `GET /courses/{courseId}/announcements/{announcementId}` | 200. **Marks it read** for the account (once) |
| `POST /courses/{courseId}/announcements/{announcementId}/read` | 204, no body. Marks it read without opening the detail (for lists that show the whole text). Idempotent: 204 every time |
| `GET /courses/{courseId}/events?past=false&page=&size=` | 200 page, upcoming (soonest first) or past |
| `GET /courses/{courseId}/events/{eventId}` | 200. **Marks it read** for the account (once) |
| `POST /courses/{courseId}/events/{eventId}/read` | 204, no body, like the announcement one. Also for events seen only in the combined upcoming list below |
| `GET /events?from=&page=&size=` | 200 page: the **combined "Upcoming events"** of Kurslarım: events of **every course where the account has an `ACCEPTED` application or a linked student with an open enrolment** (doc 31), soonest first, each with `courseId` and `courseName`. `from` (ISO time) defaults to now |
| `GET /courses/{courseId}/attendance?size=` | 200 `MemberAttendanceResponse`, see "My yoklama and aidat" below |
| `GET /courses/{courseId}/dues` | 200 `MemberDuesResponse`, see below |

Leaving stays `POST /accounts/{accountId}/applications/{applicationId}/leave` (doc 19). The list of courses is `GET /accounts/{accountId}/courses` (Kurslarım, doc 19).

#### My yoklama and aidat (read only, `feature/member-space-data`)

Membership is the same as for the rest of the space (an `ACCEPTED` application, or a student linked to the account with an open enrolment; anyone else: 404 `COURSE_NOT_FOUND`; another account's id in the path: 403). **Only the students linked to the caller's account with an open enrolment in that course are ever read**: an accepted application without a linked student gives `students: []`. The kurum's notes and staff names are never shown. Both are reads: never gated by a plan.

`GET /api/v1/accounts/{accountId}/courses/{courseId}/attendance?size=50` (`size` 1..200, the sessions per student):

```json
{ "courseId": "…", "courseName": "Yüzme",
  "students": [ { "studentId": "…", "firstName": "Ece", "lastName": "Demir",
      "summary": { "sessionCount": 3, "presentCount": 2, "absentCount": 1 },
      "sessions": [ { "sessionId": "…", "heldAt": "2026-12-18T15:30:00Z", "heldDate": "2026-12-18", "heldTime": "18:30:00", "present": true } ] } ] }
```

`summary` counts all marks of the student in the course, `sessions` are the newest first (the Turkish day and clock in `heldDate` / `heldTime`).

`GET /api/v1/accounts/{accountId}/courses/{courseId}/dues`:

```json
{ "courseId": "…", "courseName": "Yüzme", "billingPeriod": "MONTHLY", "priceAmount": 500.00, "currency": "TRY", "courseFree": false,
  "reminder": { "enabled": true, "startDay": 1, "endDay": 10 },
  "students": [ { "studentId": "…", "firstName": "Ece", "lastName": "Demir", "paidUntil": "2026-11-30",
      "payments": [ { "id": "…", "billingPeriod": "MONTHLY", "periodStart": "2026-11-01", "periodEnd": "2026-11-30", "periodLabel": null, "amount": 500.00, "paidOn": "2026-11-02" } ],
      "due": [ { "periodStart": "2026-12-01", "periodEnd": "2026-12-31", "dueDate": "2026-12-10", "amount": 500.00, "overdue": false } ] } ] }
```

- `reminder` is the payment period of the course (days of the month, doc 33 section 17); `enabled: false` with null days when off. `billingPeriod` and `priceAmount` are null and `courseFree` is true for a course without aidat (old payments are still listed, `due` is empty).
- `payments`: the `RECORDED` records of the student in the course (cancelled ones are not shown), newest period first, at most 200. `periodStart` / `periodEnd` are null for `ONE_TIME`. `paidUntil` is the last day of the latest recorded period of the course's current billing period (null when none, and for `ONE_TIME`).
- `due`: the periods **not recorded yet**, by the same rule as the kurum's "paid until" view (doc 33 section 8a) so both sides agree: `MONTHLY` every month from the student's first aidat period up to this month (the last 24); `YEARLY` the 12 months that hold today; `ONE_TIME` one row without dates; `PER_TERM` and `PER_SESSION` have no calendar rule, so `due` is empty. `dueDate` is the end day of the payment period (clamped to the month length) when reminders are set, else the last day of the period (null for `ONE_TIME`); `overdue` is true when `dueDate` has passed (always for `ONE_TIME`). `amount` is the student's personal amount, else the course price.

"Upcoming" means **not over yet**: the end time (or the start time, when there is no end) is not before the moment. An event that started an hour ago and ends in an hour is still upcoming; one that started an hour ago without an end time is past. A `courseName` is the course's current name.

### Inbox and preferences (`/api/v1/accounts/{accountId}`, any account, self only)

| Endpoint | Answer |
|---|---|
| `GET /notifications?unreadOnly=false&page=&size=` | 200 page, newest first. Row: `{id, type, payload, read, readAt, createdAt}` |
| `GET /notifications/unread-count` | 200 `{unread}` |
| `POST /notifications/{notificationId}/read` | 200 the row. Idempotent (the first `readAt` stays) |
| `POST /notifications/read-all` | 200 `{updated}` (only this account's) |
| `GET /notification-preferences` | 200 `{preferences: [{type, channel, enabled}]}`: all 8 types on `PUSH` and `EMAIL` (16 entries) |
| `PUT /notification-preferences` `{preferences: [{type, channel, enabled}]}` | 200 the full list. **Only the listed switches change**; 1 to 16 entries (was 14 until 2026-12-24, which refused the full list once `DUES_REMINDER` was added); the same type and channel twice is 400 `DUPLICATE_PREFERENCE` |

## Validation

| Field | Rule | Failure |
|---|---|---|
| announcement `title` | required, not blank, up to 150 (trimmed) | 400 `VALIDATION_FAILED` |
| announcement `body` | required, not blank, up to 5000 (trimmed, line breaks kept) | 400 `VALIDATION_FAILED` |
| announcement `pinned` | optional boolean | wrong type: 400 `INVALID_REQUEST` |
| event `title` | required, up to 150 | 400 `VALIDATION_FAILED` |
| event `startsAt` | required, ISO instant (`2027-06-12T10:00:00Z`). Past times are allowed (a result of last week can be posted) | 400 `VALIDATION_FAILED`; unreadable: 400 `INVALID_REQUEST` |
| event `endsAt` | optional, **not before `startsAt`** (equal is fine; the database also checks it) | 400 `EVENT_END_BEFORE_START` |
| event `place` | optional, up to 200 | 400 `VALIDATION_FAILED` |
| event `description` | optional, up to 2000 | 400 `VALIDATION_FAILED` |
| event `linkUrl` | optional, an absolute `http` or `https` address with a host, no credentials, no spaces, up to 300 (`ProviderRules.httpUrl`, the same check as the provider's links) | 400 `INVALID_URL` |
| bodies | unknown fields (`courseId`, `providerId`, `authorAccountId` ...) | 400 `INVALID_REQUEST` |

No registration for official events through Kursbul (doc 06): an event only informs and links out. There is **no optimistic locking** on announcements and events: the tables have no version column, so the last write wins (a small text edited by two managers; adding a column later is a migration).

## Notifications

Push does not exist yet. Each event writes **in-app `notification` rows** in the same transaction as the post (`CourseSpaceNotifier`):

| Event | Goes to | Type | Payload (ids only) | Email |
|---|---|---|---|---|
| New announcement | every member account (deduplicated per account, active accounts only) | `NEW_ANNOUNCEMENT` | `{courseId, announcementId}` | no (doc 06: push only) |
| New event | the same | `NEW_EVENT` | `{courseId, eventId}` | no |
| Aidat payment reminder (monthly, 2026-12-12, [doc 33](33-api-dues.md) section 17) | the account linked to a student without a record for the month, on the first and the last day of the kurum's payment period | `DUES_REMINDER` | `{kind (FIRST or LAST), courseId, courseName, providerId, providerName, periodStart, startDay, endDay, dueDay}` | yes, when the `EMAIL` switch is on (default on); students without an account get an email only |
| **Weekly course match digest** (2026-12-24, see below) | every account whose `NEW_COURSE_MATCH` `PUSH` switch is not off and that has at least one new matching course | `NEW_COURSE_MATCH` | `{kind: WEEKLY_DIGEST, courseCount, weekStart, branchIds ("3,7"), districtId?, cityId?, searchQuery}` | no (doc 06: push only) |

- **Not backfilled:** someone who is accepted later does not get notifications for older posts (they read the list).
- Titles and bodies are **not** in the payload (they can be edited or deleted later; the client opens the announcement by id with `GET .../announcements/{announcementId}`). Adding the title is a small change if the inbox needs it.
- The staff are not told about their own posts.
- **In-app rows are written whatever the preferences say.** The preferences switch the *channels* (push later, email now).

### Preferences (`notification_preference`, doc 12)

Per account, notification type and channel (`PUSH`, `EMAIL`). **A missing row is the default: everything on, `NEW_COURSE_MATCH` included** (owner decision 2026-12-29; it was opt-in and off before, doc 06). `PUT` stores a row for each switch it lists. Today the switches are read for exactly one thing:

- **Application emails respect the `EMAIL` switch** of their type (doc 19): `APPLICATION_STATUS` (confirmation, in review, accepted, rejected, removed), `TRYOUT_INVITE`, `NEW_APPLICATION` (the provider's managers). Off means the email is not sent; the in-app row is still written.
- **Security and account mail is never affected**: verification codes, password reset, the account and provider deletion codes and manager invitations do not look at the preferences at all (they are sent by `EmailSender.sendCode` / `sendProviderInvitation`, which never read the table).
- **The aidat reminder email respects the `EMAIL` switch of `DUES_REMINDER`** (doc 33 section 17): off means no email, the in-app row is still written. A student without an account has no switches: the email goes to the address the kurum entered.
- The `PUSH` switches and `NEW_ANNOUNCEMENT` / `NEW_EVENT` / `NEW_MESSAGE` are stored and returned, and wait for the push step.
- **`NEW_COURSE_MATCH` on `PUSH` is the switch of the weekly digest** (on by default since 2026-12-29): on or never saved means the account gets the in-app row **and** the push; off means neither (unlike the other types, its in-app row is not written for an account that switched it off). The `EMAIL` switch of `NEW_COURSE_MATCH` is stored but not used (no digest email). A settings screen shows one toggle, "İlgilendiğim branşlarda yeni kurslar (haftalık)", that sends `{type: NEW_COURSE_MATCH, channel: PUSH, enabled}`.

### Weekly course match digest (`NEW_COURSE_MATCH`, owner decision 2026-12-24)

"Bu hafta ilgilendiğiniz branşlarda N yeni kurs açıldı." (doc 06: weekly, replacing the earlier "daily digest at most").

- **When:** `CourseMatchDigestJob`, Monday 10:00 Europe/Istanbul (`kursbul.course-match.digest-cron`, default `0 0 10 * * MON`), only where `kursbul.stats.jobs-enabled=true` (prod), like the other jobs.
- **Which week:** a digest belongs to the week named by its Monday (`weekStart`) and counts the courses whose `published_at` is in the **seven days before that Monday 00:00 Turkish time** (`[Monday − 7 days, Monday)`). The window does not depend on the hour the job runs. A course first published, unpublished and published again counts in the week of its last publish.
- **Who:** `ACTIVE` accounts that did not switch `NEW_COURSE_MATCH` `PUSH` off and have at least one interested branch (`account_branch_interest`, doc 17).
- **Which courses:** public courses (the search's visibility rules: `PUBLISHED`, provider active, membership when enforced) whose `branch_id` is one of the account's interested branches. **When the account has a location preference** (`homeDistrictId` and / or `homeCityId`, doc 17), the course must also be there by the search's own place rule (doc 18): a `VENUE` course whose venue is in the district / city, or a `CLIENT_HOME` / `OUTDOORS` course whose provider serves it; online and to-be-agreed courses are then left out, so the count matches the search the digest opens. Without a location preference every matching course counts (online included).
- **What is sent:** one in-app `notification` row per account and week with N > 0; the push follows it (doc 35, Android channel `courses`), title as above (English: "N new courses opened in your interested branches this week"), no body. **N = 0 sends nothing.**
- **Tap / deep link:** the payload holds `searchQuery`, the query string of the search to open with the doc 18 parameter names: `branchIds=3,7` (the branches of the new courses, sorted) plus `&districtId=12` / `&cityId=34` when the account has them. The web opens `/courses?<searchQuery>`; Android opens its search with the same filters. `branchIds`, `districtId` and `cityId` are also in the payload on their own.
- **Once per week, on any number of instances:** `course_match_digest_sent` (V39, PK `account_id, week_start`, only the count is stored) is claimed with `insert … on conflict do nothing` in the same transaction as the in-app row. A rerun of the job, or a second instance, finds the claim and sends nothing. Each account is delivered in its own transaction; one failure is logged (account id and exception type only) and the run goes on.
- **Not built:** a "near me" digest without branches, choosing "branches only, ignore my location" (the default of doc 06 is used: both must match), an email digest.

## Read marks ("x people read this")

**What it is.** A member (an account with an `ACCEPTED` application) reading an announcement or an event marks it read, **once per account**. The provider side sees **how many**, never who. Members see no counts.

**When an item is marked (decision).** Two triggers, both on the member routes, both once per (item, account):
1. **Opening the detail** (`GET .../announcements/{id}`, `GET .../events/{id}`) marks it. This is the simple case and needs no extra call from a client that has a detail screen.
2. **`POST .../read`** marks it without the detail. It is needed because the **list answers already hold the whole text** (`body`, `description`), so a list-only client never calls the detail route. It is a `POST` (a state change, not a read; 204 and no body, 404 for an item the member cannot see). **Listing never marks anything**: a list is loaded in bulk and a long list must not count as "read" for all its items.
A `GET` that marks is not "safe" in the strict HTTP sense; it was accepted because the mark is idempotent, per account, and invisible to the member. A second opening keeps the first time (`on conflict do nothing`). The combined `GET /accounts/{id}/events` does not mark (it is a list); a client marks the event with the `POST` on its course route, using the `courseId` the list gives.

**Who can mark.** The member check is the one of every member route: no `ACCEPTED` application means 404 `COURSE_NOT_FOUND`, the same body as for a course that does not exist (a stranger, an applicant not accepted yet, a former member, someone else's account id is 403). An item of another course is 404 `ANNOUNCEMENT_NOT_FOUND` / `EVENT_NOT_FOUND`. Staff reading an item never marks it (the staff routes do not write). Nothing is stored for a refused request.

**Counts on the provider side (OWNER and STAFF alike).**
- `readCount`: how many **accounts** read the item **and are accepted members now**. A member who left or was removed no longer counts, so the number is never larger than the audience.
- `audienceCount`: how many accounts have an `ACCEPTED` application to the course now (a parent with two accepted children counts once). It is the same number for every item of the course, and members who join later also count: they can read old announcements and events, so the audience is "the members who can read it now", not "who were members when it was posted".
- Cost: **two queries for a whole list**, however long the page is (one `count ... group by item` over the page's ids, one count of the audience), plus none per row. No N+1.
- **Never who:** no query that feeds the provider answers returns an account id; the answers hold two numbers per item.
- The numbers are plain numbers: with small groups ("1 of 2 read") a provider could guess who read it; the same is true for any read receipt, and members are told nothing here because the product decision is that providers see counts only. If the owner wants a minimum group size like the stats (doc 22), hide the numbers below it.

**Data** (`V20`, doc 12): `announcement_read (announcement_id, account_id, read_at)` and `event_read (event_id, account_id, read_at)`, primary key (item, account), foreign keys with `on delete cascade` to the item and to the account (so a deleted announcement, event, course or account takes its marks with it), an index on `account_id`. Two tables instead of one with an "item type" column, so both sides can be real foreign keys. No entities: the SQL is two small statements and the upsert is atomic. A mark is **not an activity log entry** (a reading is not an action on the data of the provider or the account, and it would fill the log); it is also not a notification.

**The account's own marks are in "download my data"** (doc 17): `courseSpaceReads: [{itemType: ANNOUNCEMENT | EVENT, itemId, readAt}]`, oldest first, and the section count is in the export's activity entry.

## Activity log (doc 11)

`ANNOUNCEMENT_CREATED` / `_UPDATED` / `_DELETED` and `EVENT_CREATED` / `_UPDATED` / `_DELETED` (targets `ANNOUNCEMENT`, `COURSE_EVENT`; actor role `OWNER` or `STAFF`; provider scope = the course's provider). Details hold **ids, flags and counts only**: `{courseId, pinned?, notified?}`. Never a title, body, place or link. Reads, read marks and the member list are not logged.

## Rate limit

Posting is limited **per account: 60 new announcements and events per hour together** (`kursbul.rate-limit.course-space-posts-per-account-per-hour`, default 60; the in-memory limiter, so per instance like the auth limits, doc 13). The 61st answers 429 `TOO_MANY_REQUESTS` with `Retry-After`. Edits and deletes are not counted. The check runs after the course lookup and the archived check, so a refused request does not use up the quota.

## Privacy

- The **member list** holds the student's first and last name and the application id: **never the account's email, phone or id**, no guardian, health or application text. (A parent's own account data is never shown to staff.)
- Announcements and events do not show their author (`author_account_id` is stored for the log and set to null when the account is deleted).
- Everything in a space is visible only to its members and the provider's staff. Nothing is public and nothing appears in search.
- The read counts are numbers only: no account id, name or list of readers (see "Read marks"). Members see no counts.
- Account deletion: the read marks, the notifications and preferences go with the account (cascade); the posts of a deleted staff account stay with no author.

## Error codes (new in this step)

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST`, `INVALID_URL`, `EVENT_END_BEFORE_START`, `DUPLICATE_PREFERENCE` |
| 403 | `FORBIDDEN` (someone else's account or provider, an admin) |
| 404 | `COURSE_NOT_FOUND` (another provider's course, or not a member), `ANNOUNCEMENT_NOT_FOUND`, `EVENT_NOT_FOUND`, `NOTIFICATION_NOT_FOUND` |
| 409 | `COURSE_ARCHIVED` (a write on an archived course) |
| 429 | `TOO_MANY_REQUESTS` (60 posts per hour) |

## IDOR protection (doc 17 rules, applied)

1. Account routes: `@PreAuthorize("@access.isSelf(#accountId)")` (admins too: 403). Provider routes: `@PreAuthorize("@access.isProviderMember(#providerId)")`. A foreign or random id is **403 `FORBIDDEN`**.
2. Children are scoped by their parent: the staff side looks a course up with `findByIdAndProvider_Id`, an announcement or event with `findByIdAndCourse_IdAndCourse_Provider_Id`; the member side checks the account's `ACCEPTED` application to the course first and then `findByIdAndCourse_Id`; notifications use `findByIdAndAccount_Id`, `findByAccount_Id`, `countByAccount_IdAndReadAtIsNull` and an update scoped by `account.id`. A foreign id is **404**, the same as a missing one.
3. Bodies name no owner: `courseId`, `providerId`, `authorAccountId`, `accountId` are unknown fields (400). The author is the caller.
4. `IdorMatrixTest` covers every new route (11 provider routes, 13 account routes; the two `POST .../read` routes are in the same matrix and the read marks of the other side are compared before and after): user A on B's account id and admin 403; A's own account id with B's course id, announcement id, event id and notification id 404 (also random ids); owner1, STAFF of P1, a plain user, an admin and a member on P2's provider id 403 (and owner2 on P1); P1's id with P2's course id 404 and P1's course with P2's announcement or event id 404 (owner and STAFF); no token 401; every answer is searched for the other side's names, titles and places; the other side's announcements, events, notifications and preferences are compared before and after.

## Decisions where the docs were silent

- **Read only for students and guardians in v1** (can change, see above).
- **Admins** are refused on the provider routes and on the account routes (docs 19 rule).
- **STAFF = OWNER** in the space (both post, edit, delete, list members).
- **Archived course:** read only for staff too (409 `COURSE_ARCHIVED`), readable for members. **Unpublished (draft) course with members:** works as normal.
- **Updates** of an announcement or event are full replaces without a notification; **no version column**, last write wins.
- **`acceptedAt` of a member** is the application's `accepted_at` column (**V15**, API step 8; before that it was `updated_at`).
- **"Upcoming"** = not over yet (end, else start, not before now). Combined list: `from` parameter added (default now).
- **Notifications are not backfilled** and carry ids only.
- **Rate limit** 60 posts per account per hour, configurable.
- **Read marks:** opening the detail marks, plus `POST .../read`; the list never marks; counts only for staff; `readCount` counts current members only; no activity log entry; no per-account rate limit on the mark (one cheap `insert ... do nothing`, at most one row per item and account).

## Not built

- ~~"New course in one of your interested branches" (`NEW_COURSE_MATCH`): nothing generates these notifications yet~~ **built 2026-12-24 as the weekly digest** (section "Weekly course match digest"). Still not built: "a course opened near you" without a branch interest, and the opt-in toggle in the web and Android apps.
- Push (APNs / FCM) and **device tokens** (the `device_token` table exists, no endpoints), so the `PUSH` switches change nothing today.
- Email for announcements and events (doc 06 says push only).
- Replies, comments and reactions (step 8 chat, or later).
- Deleting old notifications after 90 days (doc 12, needs the job step).
- Attachments and images in announcements.
- **An "unread" flag for the member's own lists** (`read: true / false` per item, or an unread count per course): the data exists (the read tables), the answer does not carry it yet. A client that wants a badge needs it; one grouped query per list would do.
- Hiding the provider's counts below a minimum group size (doc 22 method), if the owner wants it.

## Membership (step 10, [doc 27](27-api-membership.md))

Course-space events (`POST/PUT .../events`) need `COURSE_SPACE_EVENTS`: 403 `PLAN_FEATURE_NOT_INCLUDED` only while `kursbul.membership.enforce` is on. Announcements are not gated.
