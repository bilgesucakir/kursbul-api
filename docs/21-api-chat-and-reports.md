# 21. API: chat and reports

Status: built (branch `feature/chat`, API step 8). Requirements: [06-course-space-events-notifications.md](06-course-space-events-notifications.md) ("Contact and messaging": who can start a chat, block, report), [07-privacy-kvkk.md](07-privacy-kvkk.md) (messages are personal data), [10-provider-stats-and-reports.md](10-provider-stats-and-reports.md) (response time), [11-activity-log.md](11-activity-log.md). Schema: [12-data-model.md](12-data-model.md) sections 9 and 10 (`conversation`, `message`, `conversation_read_state`, `report`); migration **V15** (`application.accepted_at`, three indexes). Code: the area `chat` (`AccountChatController`, `ProviderChatController`, `ChatService`, `ChatNotifier`) and the area `report` (`AccountReportController`, `ReportService`); `PublicVisibilityChecker` in `service/search/support`.

Every endpoint needs a logged-in account with a **verified email** (doc 13). JSON only, unknown fields are 400 `INVALID_REQUEST`. No `/me`: the account id or the provider id is in the path and checked on the server (`@access`). **Reviews are not built** (postponed, doc 02): nothing in this step exposes the `review` table, and a report of a review is refused.

## Chat: the rules in short

- **One thread per provider and user account** (unique `(provider_id, user_account_id)`). `course_id` of the thread is the course it was started from, or the last course a message referred to; a message can carry its own `courseId`.
- **User side:** any logged-in, verified account may start a thread with a **publicly visible** provider (`PublicVisibility`: active provider with at least one active manager), before applying, while applying and afterwards. A given `courseId` must be a public course of that provider. A hidden provider or course answers the **same 404** as a missing one (`PROVIDER_NOT_FOUND`, `COURSE_NOT_FOUND`). A manager cannot message the provider they manage (409 `OWN_PROVIDER`).
- **Provider side:** any of its managers (OWNER and STAFF are equal) can read every thread of the provider, reply and block. **A provider never sends a raw account id.** It starts a thread **from an application**: `POST /providers/{providerId}/applications/{applicationId}/conversation`, allowed for a **new** thread only while the application is active (`SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING`, `ACCEPTED`), else 409 `APPLICATION_NOT_ACTIVE`. If the thread already exists, the route reuses it (200) whatever the application's status is: after an application ended (`REJECTED`, `WITHDRAWN`, `LEFT`, `REMOVED`) the existing thread stays usable for both sides, but a provider cannot start a new one unless the user applies again.
- **Replies show the provider's name.** The manager who wrote a message is stored (`sender_account_id`, for the provider's own records) but never shown: the user sees `providerName` and `side: PROVIDER`.
- **Block:** when **either** side has blocked, **nobody** can send (409 `CONVERSATION_BLOCKED`), including the start routes. Reading old messages stays possible, and so does reporting a message. Only the side that blocked can unblock: the user's `unblock` clears only `user_blocked_at`, the provider's only `provider_blocked_at` (so a thread blocked by both stays blocked until both unblock). The provider's block belongs to the provider, not to one manager: any manager can lift it. Block and unblock are idempotent.
- **Inactive provider:** while `provider.active = false` (admin switch) sending is 409 `CONVERSATION_UNAVAILABLE` for both sides; reading stays.
- **Admins have no access to the chat routes** (403 on every chat route, like the application routes). The admin reads a message only as part of a report ([doc 23](23-api-admin.md): the reported message with up to 5 messages before and after it, every view logged) and can replace a message body with a removal marker. Step 9b built the report queue and the actions.

## Endpoints

### User side (`/api/v1/accounts/{accountId}`, self only; an admin gets 403 as well)

| Endpoint | Answer |
|---|---|
| `POST /conversations` `{providerId, courseId?, body}` | **201** new thread, **200** existing thread reused; both send `body` as a message. The conversation (below) |
| `GET /conversations?page=&size=` | 200 page, **newest activity first** (`last_message_at`), page size 1 to 100 (default 20) |
| `GET /conversations/{conversationId}` | 200 |
| `GET /conversations/{conversationId}/messages?before=&after=&size=` | 200 `{items, hasMore}`, paging and polling (below) |
| `POST /conversations/{conversationId}/messages` `{body, courseId?}` | 201 the message |
| `POST /conversations/{conversationId}/read` | 200 the conversation with `unreadCount` 0 |
| `POST /conversations/{conversationId}/block` / `unblock` | 200 the conversation |
| `POST /reports`, `GET /reports?page=&size=` | reports, below |

Conversation (user view): `id, providerId, providerName, providerLogo (the provider's logo as an image object like `logo` of the public provider page, null without one; the logos of a page are read in one query), courseId, courseName, startedBy (USER|PROVIDER), lastMessageAt, lastMessage {preview (first 100 characters), side, createdAt}, unreadCount, blockedByMe, canSend, createdAt`. `canSend` is false while either side has blocked (who did is not said; `blockedByMe` says only whether it was this side).

### Provider side (`/api/v1/providers/{providerId}`, OWNER and STAFF only; an admin gets 403 as well)

| Endpoint | Answer |
|---|---|
| `POST /applications/{applicationId}/conversation` `{body}` | **201** new thread, **200** reused; sends `body` as the provider |
| `GET /conversations?sort=&page=&size=` | 200 page of all threads of the provider. `sort`: `NEWEST` (default, newest activity first), `OLDEST`, `NAME_ASC`, `NAME_DESC` (the user's first name, then last name, **Turkish order** through `fold_tr`; ties by the raw text, then the id). Threads without a message come last in `NEWEST` and `OLDEST`. Any other value is **400 `INVALID_REQUEST`** |
| `GET /conversations/{conversationId}` | 200 |
| `GET /conversations/{conversationId}/messages?before=&after=&size=` | 200 `{items, hasMore}` |
| `POST /conversations/{conversationId}/messages` `{body, courseId?}` | 201 the message (a reply as the provider) |
| `POST /conversations/{conversationId}/read` | 200 the thread with `unreadCount` 0; the read mark is shared by all managers of the provider |
| `POST /conversations/{conversationId}/block` / `unblock` | 200 |

Conversation (provider view): `id, userFirstName, userLastName, courseId, courseName, startedBy, lastMessageAt, lastMessage, unreadCount, blockedByMe, canSend, createdAt`.

### Messages, paging and polling

`MessageResponse`: `id, side (USER|PROVIDER), own (from the viewer's side), senderName, body, courseId, createdAt`. **Always oldest first** inside a page. Cursors are **message ids** (not times), ordered by `(created_at, id)`:

| Request | Gives |
|---|---|
| no cursor | the newest `size` messages (default 30, 1 to 100); `hasMore` = older ones exist |
| `before={messageId}` | up to `size` messages **older** than that one (scrolling back); `hasMore` = even older ones exist |
| `after={messageId}` | up to `size` messages **newer** than that one, oldest first (**polling**: send the id of the last message you have); `hasMore` = more newer ones exist |

`before` and `after` together is 400 `INVALID_REQUEST`. A cursor id that is not a message of this thread (missing, or of another thread) is 404 `MESSAGE_NOT_FOUND`. There are no websockets and no server-sent events; the client polls `after=` (and the notification count, doc 20). `senderName` is the provider's name for provider messages, in the provider's view the account holder's name for user messages, and `null` on one's own user messages.

## Validation, limits and errors

| Field | Rule | Failure |
|---|---|---|
| `body` | required, **trimmed**, 1 to 2000 characters, not blank (the length counts what is stored) | 400 `VALIDATION_FAILED` |
| `providerId` | required, a public provider | 404 `PROVIDER_NOT_FOUND` |
| `courseId` | optional, a **public** course **of that provider** (start and message) | 404 `COURSE_NOT_FOUND` |
| bodies | unknown fields (`accountId`, `userAccountId`, `senderAccountId`, `side`, `startedBy`, ...) | 400 `INVALID_REQUEST` |

Limits (in memory, per instance, like doc 13; all configurable under `kursbul.rate-limit.*`): **30 messages per minute** (`chat-messages-per-account-per-minute`) and **500 per day** (`chat-messages-per-account-per-day`) **per sending account** (a manager's replies count for the manager, not for the provider); **20 new threads per day** per account (`chat-starts-per-account-per-day`, only a truly new thread counts; 429 `CHAT_START_LIMIT_REACHED`); reports **20 per day** (`reports-per-account-per-day`). The answer is 429 `TOO_MANY_REQUESTS` (or `CHAT_START_LIMIT_REACHED`) with `Retry-After`. The checks run after validation and the block check, and a refused request saves nothing (the whole request is one transaction).

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST` |
| 403 | `FORBIDDEN` (someone else's account or provider, an admin), `EMAIL_NOT_VERIFIED` |
| 404 | `CONVERSATION_NOT_FOUND` (not yours, or missing), `MESSAGE_NOT_FOUND`, `PROVIDER_NOT_FOUND`, `COURSE_NOT_FOUND`, `APPLICATION_NOT_FOUND` |
| 409 | `CONVERSATION_BLOCKED`, `CONVERSATION_UNAVAILABLE`, `APPLICATION_NOT_ACTIVE`, `OWN_PROVIDER`, `CONVERSATION_EXISTS` (two starts at once: try again) |
| 429 | `TOO_MANY_REQUESTS`, `CHAT_START_LIMIT_REACHED` |

## Unread counts and read marks

**Provider side: one shared read mark per provider (built, owner decision 2026-12-06, V26).** Opening a conversation on the provider side (`POST .../read`) or replying moves **one** mark, `conversation.provider_read_at`, forward to now (never back) and so clears the unread count for **every** manager. Nobody is recorded as who read it. The unread `NEW_MESSAGE` notices of the thread are marked read for all managers of the provider at the same moment. The provider `unreadCount` counts the user's messages after `provider_read_at`. Existing threads were backfilled from the newest per-manager mark, and the per-manager rows of `conversation_read_state` were deleted (V26); the table now holds only the **user's** marks. The user side is unchanged: `conversation_read_state` is keyed `(conversation_id, account_id)`, **read marks are per account**. `unreadCount` = messages of the **other** side with no read mark at or after their time; a side's own messages never count. `POST .../read` moves the mark to now (only forward). **Sending a message also marks the thread read for the sender** (for the provider side: the shared mark). Marking a thread read also marks that account's unread `NEW_MESSAGE` notices of the thread as read.

## Notifications and email

- Each message writes an in-app `NEW_MESSAGE` notification for the **other side**: the user's account, or **every active manager** of the provider (disabled accounts are skipped). Payload: `{conversationId, providerId}`, **never text, names or course**. The sender is not told about their own message.
- **Coalesced:** a recipient who already has an **unread** `NEW_MESSAGE` notice for the thread gets no new one. A new notice appears after they read the thread (`POST .../read`), mark the notice read (doc 20), or send a message there.
- **Email, decided:** exactly **one email each time a new notice is written** (so at most one email per thread and recipient until they read it), and only while the recipient's `EMAIL` switch for `NEW_MESSAGE` is on (default on, doc 20). The mail is generic ("you have a new message", Turkish and English): no message text, no name, no course. It goes out after the transaction committed; a failure is logged without an address and never fails the request. Push does not exist yet (doc 06 asks for push; the `PUSH` switch is stored and waits for the push step). Simple and safe: no timers, no extra state.

## Application steps in the thread (2026-12-10, V35)

Application steps show as **quiet lines inside the user's conversation with the provider** (owner decision 2026-12-10). One thread per (provider, user account) as before.

- **New application:** `ApplicationService.submit` finds or creates the thread of (the course's provider, the applicant's account), sets the thread's course to the application's course and adds a `SUBMITTED` line. A thread made this way has `startedBy = USER`, **does not count** toward the 20-new-threads-per-day limit and needs no first text message (the thread then has `lastMessage = null`). Two applications at the same moment take turns (a transaction lock on the pair), so the unique key never fails.
- **Every later status change** adds a line in the **same transaction** (`ChatEventService.recordStep`, called from the one provider `transition` method and from `endByApplicant`): `IN_REVIEW`, `TRYOUT_PENDING`, `ACCEPTED`, `REJECTED`, `WITHDRAWN`, `LEFT`, `REMOVED`, `COURSE_DELETED`. The thread is created if it is somehow missing. There is no scheduled expiry of applications. `COURSE_DELETED` is supported by the service but never set today (doc 19: a course with applications cannot be deleted). The tryout invitation cannot be changed today (only `SUBMITTED` / `IN_REVIEW` can be invited, doc 19); a future "changed invitation" just calls `recordStep` again.
- **Quiet:** a line does **not** count in `unreadCount` (either side), writes **no** `NEW_MESSAGE` notice and **no** email (the application notices of doc 19 already tell people), moves no read mark, but **does** move the thread up (`lastMessageAt`). A blocked thread still gets lines (no notice anyway) and stays closed for text. Lines are not messages: they do not count for the sending limits or the provider's response time (doc 10), are not in the data export (they come from the applications, doc 17) and cannot be reported.
- **Table `message` (V35):** `kind` (`TEXT` | `APPLICATION_EVENT`, default `TEXT`), `application_id` (FK, on delete set null), `event_status`, `event_course_name` (snapshot, varchar 150), `tryout_at`, `tryout_place` (varchar 200, like the application). `body` is nullable; a check constraint says `TEXT` needs a body and no event fields, `APPLICATION_EVENT` needs `event_status` and has **no sender account** (`sender_account_id` null). `sender_side` of a line is the side that caused the step.
- **Snapshot contents:** status, application id, course id and course name at that time and, for `TRYOUT_PENDING` only, the tryout time and place. **Never** `tryoutNotes`, nothing from the application form, never health data.
- **API shape.** In the messages list (and polling with `after=`, which returns lines too), `MessageResponse` is `{id, kind, side, own, senderName, body, courseId, createdAt, event}`. For a line: `kind = "APPLICATION_EVENT"`, `body = null`, `senderName = null`, `event = {applicationId, status, courseId, courseName, tryoutAt, tryoutPlace}` (`tryoutAt` and `tryoutPlace` are `null` unless `status` is `TRYOUT_PENDING`; `applicationId` and `courseId` become `null` if the application or course is gone). `side` = the side that caused the step: `USER` for `SUBMITTED`, `WITHDRAWN`, `LEFT`; `PROVIDER` for every other status (also `COURSE_DELETED`). `own` is computed as always (side equals the viewer's side). For `TEXT`: `kind = "TEXT"`, `event = null`.
- **Thread responses** (user and provider side) gain `lastEvent: {status, courseName} | null`, set when the **newest item** of the thread is a line. `lastMessage` stays the newest **TEXT** message (or `null`), so a thread can have both.
- **Reporting a line:** 404 `MESSAGE_NOT_FOUND`, like an unreadable message. An admin cannot remove a line either (404 `MESSAGE_NOT_FOUND`).
- **Application answers carry the thread:** `conversationId` (uuid or `null`) on the applicant's and the provider's application detail and list (docs 19), so the web can link "Konuşmayı aç". Lists look it up with **one query per page**.
- Deleting the account still removes the thread and its lines (cascade). Retention deletes the thread with its lines 2 years after the last item.

## Reports

`/api/v1/accounts/{accountId}/reports`, self only (an admin gets 403). **Provider managers report as themselves through the same route** (an account, not "the provider").

| Endpoint | Answer |
|---|---|
| `POST` `{targetType, targetId, reason}` | **201** `{id, targetType, status: OPEN, createdAt}` |
| `GET ?page=&size=` | 200 page of **my** reports, newest first, the same minimal fields (`id, targetType, status, createdAt`): no reason, no target id |

- `targetType`: `MESSAGE`, `COURSE`, `PROVIDER` or `IMAGE` (a picture, doc 25). **`REVIEW` is 400 `REPORT_TARGET_NOT_SUPPORTED`** (reviews postponed); any other value is 400 `INVALID_REQUEST`.
- `reason`: required, trimmed, 1 to 500 characters (400 `VALIDATION_FAILED`).
- **`MESSAGE`:** the reporter must be able to read it: the user of its thread, or a member of the thread's provider (one query, `MessageRepository.isReadableBy`). Anyone else, an admin included, gets the same 404 `MESSAGE_NOT_FOUND` as for a missing id. A blocked thread can still be reported. Message text is **not copied** into the report.
- **`COURSE` / `PROVIDER`:** must be publicly visible (same 404 `COURSE_NOT_FOUND` / `PROVIDER_NOT_FOUND` as for a missing one).
- **`IMAGE`:** the picture must be publicly visible now (the provider is active, and it is the logo, a photo of a published course, or a photo of a venue that shows its exact address); otherwise 404 `IMAGE_NOT_FOUND`, the same answer as for an unknown id. An admin removes a picture with `DELETE /admin/images/{imageId}` (doc 23).\n- **One OPEN report per reporter and target:** 409 `ALREADY_REPORTED` (checked first, so a duplicate does not use up the quota; the partial unique index of V15 catches a race). Once the report is closed (`RESOLVED` / `DISMISSED`, by an admin, doc 23) the reporter can report again.
- 20 reports per account per day (429).
- **Account deletion (changed 2026-12-05, KVKK step):** reports the account filed are handled by `listener/report/ReportDeletionListener`. **Open** reports are deleted. **Closed** (resolved / dismissed) reports are kept as the admin's resolution history **without** the reporter: `reporter_account_id` null and `reason` replaced by a fixed text, so the free text (which could hold personal data) is gone. What stays: target type and id, status, the admin's note and the dates. Reports **about** the deleted account's content are untouched (the target has no foreign key): the admin just finds nothing behind the id. Nobody but the admin ever sees them.
- **Admin handling (step 9b, doc 23):** the queue, detail, resolve and dismiss are built; closing a report does not act on the target (provider switch, suspension, course takedown and message removal are separate admin actions). **Not built:** notifying the reporter of the outcome.

## Privacy (doc 07)

- **Who reads a thread:** the user account and the managers of that provider, nobody else. Admins get 403 in this step. Another account's thread is a 404 `CONVERSATION_NOT_FOUND`, the same as a missing one.
- **What the provider learns about the user:** the account holder's **first and last name** (as on the account) and nothing else: **never email, phone or account id**, and nothing of the application form unless the provider already has it from the application itself (the thread is not linked to an application in the answer).
- **What the user learns about the provider side:** the provider's name; never the manager's name, email or id.
- **Message bodies are not encrypted at rest.** Doc 07 asks for access rules, deletion and keeping them out of logs; field encryption (`FieldEncryptor`) is used for health data only. Encrypting would also break the cheap `length` and preview queries. Bodies are **never** in logs, the activity log, notification payloads or emails.
- **Activity log (doc 11):** `CONVERSATION_STARTED`, `MESSAGE_SENT` (every message), `CONVERSATION_BLOCKED`, `CONVERSATION_UNBLOCKED`, `REPORT_CREATED` (targets `CONVERSATION`, `MESSAGE`, `REPORT`). Details: ids, the side and (reports) the target type, **never text or a reason**. Provider scope = the thread's provider; the subject account is the user (so the entries are deleted with the user's account).
- **Deletion (doc 07):** deleting the **user's account** deletes their threads, messages and read marks (database cascade) and the log entries about them. Deleting a **manager's account** keeps their replies with `sender_account_id` null: the thread and the provider name stay. Deleting the **provider** deletes all its threads and messages (cascade). Deleting a **course** keeps the threads (`course_id` set null). Retention beyond that (how long old threads live) is not decided and no job exists.

## Response time (doc 10)

Nothing is stored for it. The first provider reply of a thread is derivable from `message`: `min(created_at) where sender_side = 'PROVIDER'` minus `min(created_at) where sender_side = 'USER'` per `conversation_id` (for provider-started threads the response time of the *user* is the same query the other way round). A test checks the query. The stats job (doc 10) can aggregate it per provider without any new column.

## Decisions where the docs were silent

- **Start routes double as "reuse and send"** (201 new, 200 reused) for both sides, with a required first message, so no empty threads exist.
- **Provider start only from an application** (no account id ever from a provider); existing threads are reused whatever the status.
- **Per-account read marks** for managers; **per-account** sending limits.
- **Email = one per new coalesced notice**, EMAIL switch respected; no email on every message.
- **Unblock only clears the caller's own block**; either side blocking is enough to stop sending.
- **`OWN_PROVIDER`**: a manager cannot open a thread with the provider they manage.
- **Inactive provider** stops sending in existing threads (409 `CONVERSATION_UNAVAILABLE`).
- **A message's `courseId`** must be a public course of the provider and becomes the thread's course; a message without one keeps it.
- **Plan gating:** the `CHAT` entitlement (doc 12) exists in the schema, but nothing checks entitlements yet (plans come with the billing step), so chat is on for every provider.
- **Cursor paging by message id**, oldest first in a page, `hasMore` instead of totals.
- `acceptedAt` on applications comes with this step (V15, doc 19).

## Blocked providers (2026-12-05)

`GET /api/v1/accounts/{accountId}/blocks` (self only) lists the providers the account blocked in chat: `[{providerId, providerName, conversationId, blockedAt}]`, provider by name only. There is one thread per provider, so to **unblock** the client calls the existing `POST /accounts/{accountId}/conversations/{conversationId}/unblock` with `conversationId`; no second unblock route exists.

**Retention:** chat threads and their messages are deleted by the nightly clean-up job 2 years after the last message ([doc 07](07-privacy-kvkk.md)).

## Not built

- Push notifications (and the `PUSH` switch), websockets / server-sent events, typing indicators.
- Images and files in messages (they would go through the upload checks and R2).
- Editing and deleting a single message, "delete conversation" for one side.
- Retention of old threads and a deletion job.
- Admin read access to chats (only through a report, doc 23) and reviews (later).
- Assignment of a thread to one manager (the provider-wide shared read mark is built, V26).

## IDOR protection (doc 17 rules, applied)

1. Account routes: `@PreAuthorize("@access.isSelf(#accountId)")` (admins too: 403). Provider routes: `@PreAuthorize("@access.isProviderMember(#providerId)")`. A foreign or random id is **403 `FORBIDDEN`**.
2. Children are scoped by their parent: a thread is looked up with `findByIdAndUserAccount_Id` (user side) or `findByIdAndProvider_Id` (provider side), a message cursor with `findByIdAndConversation_Id`, an application with `findByIdAndCourse_Provider_Id`. A foreign id is **404**, the same as a missing one. A message report checks `isReadableBy(messageId, accountId)`.
3. Bodies name no owner or side: `accountId`, `userAccountId`, `senderAccountId`, `side`, `startedBy` are unknown fields (400). The sender is the caller; the side comes from the route.
4. `IdorMatrixTest` covers every chat and report route (11 account routes, 9 provider routes): user A on B's account id, an admin and a manager on it: 403; A's own account id with B's conversation id, with a B message id as a cursor and as a report target, and with random ids: 404, unchanged; owner and STAFF of P1, a user, the user on the other side of the thread and an admin on P2's provider id: 403 (and owner2 on P1); P1's id with P2's conversation or application id: 404; no token: 401; every answer is searched for the other side's message texts, names, email and ids; the lists hold only the caller's own threads; a snapshot of the other side's conversations, messages, read marks, reports and notifications is compared before and after.
