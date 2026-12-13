# 07: Privacy and KVKK

The platform targets Turkey, so it has to comply with **KVKK** (Kişisel Verilerin Korunması Kanunu, Law No. 6698). It handles personal data, much of it about **minors**.

> This is a product checklist, not legal advice. A legal review is needed before launch.

## Right to deletion

When a **user** or a **provider** asks for their data to be deleted, it has to be deleted. **Built so far** ([doc 13](13-auth.md), [doc 15](15-api-providers.md)): account deletion and provider deletion (owner, with re-authentication). Deleting applications, course spaces and chats comes with the steps that create them (API steps 6–8); the **nightly clean-up job** (below, `RetentionService`) and the **"download my data" export** (`GET /accounts/{accountId}/data-export`, [doc 17](17-api-users.md)). Reports a person filed are deleted with the account ([doc 21](21-api-chat-and-reports.md)).

### User deletion
- Delete the user account and personal profile.
- **Delete all of their applications.** Applications hold personal data (often a child's), so they go with the account.
- **Delete their activity log entries** (doc 11).
- Remove them from course spaces. Decide what happens to anything they posted there. Their **read marks** ("x people read this", doc 20) are deleted with the account (database cascade); the provider's counts drop by one and never named them. Their **saved courses** ("Kaydettiklerim", `saved_course`, doc 17) are deleted with the account too (database cascade); a **deleted** course takes the saved-course rows of all accounts with it, while an unpublished, archived or hidden course keeps them (not listed, back when it is public again). The provider only ever sees how many accounts saved a course (`saveCount`, doc 22), never which.
- Providers lose access to those applications. Open: is the provider notified ("an applicant deleted their account")?

### Provider deletion
- Delete the provider page, courses, locations, course spaces, announcements and events.
- ✅ **Delete all applications to its courses too** (decided 2026-11-28). Affected users are notified ("This course is no longer on Kursbul").
- Chats with the provider: delete them, or anonymise the provider side (decide in phase 2).
- Reviews of the provider's courses are deleted with the courses.

### Hard or soft delete
- KVKK expects real deletion, destruction or anonymisation. Proposal: real deletion of personal fields, keeping only anonymous counts if needed for statistics.
- Some records may have to be kept for legal reasons (e.g. payment records with providers). Decide in phase 2.

## Data about minors

- Under-18 applicants (most learners in sports, music, art and school lessons) are entered by a guardian. Get **explicit consent** from the guardian when submitting.
- ✅ **Accounts are 18+ only** (decided 2026-11-28). Under-18 sign-ups are rejected, and minors exist only as applicants under a guardian's account.

## Possibly sensitive data

- **Height and weight are on the application form for SPORTS courses only** (decided 2026-11-28 for sports; the other four types don't ask for them, decided 2026-12-02, [research/course-types.md](research/course-types.md)). **They are optional** (owner decision 2026-12-06): an applicant can leave them out and still apply, and they come both or neither. They may count as health-related data, a *special category* under KVKK with stricter rules. So:
  - collect explicit consent with a clear explanation of why (the provider uses them for grouping and fitness)
  - show them only to that course's provider, delete them with the application, and keep them out of logs
  - **withdrawing the consent is built** (2026-12-06): `DELETE /accounts/{accountId}/applications/{applicationId}/health-consent` deletes the health data and marks the consent row withdrawn; the application stays and the provider gets a short note ([doc 26](26-api-legal.md))
  - **providers can never export health data** (owner decision 2026-12-06): no height, weight or support-needs column in the applicant Excel, and no option to add one (doc 24). The applicant's own "download my data" file keeps their own health data (their right of access).
  - ⚠️ **legal check needed** on whether they're special-category data, and whether collecting them for *every sports* course is proportionate (still open, even though they are now optional)
- **Support needs** on the application form (doc 03) are **health data**, a special category under KVKK (Art. 6):
  - a yes/no question, with the text box shown only if yes. Never required to describe them.
  - **separate explicit consent** for this field, not bundled with the general consent
  - visible only to the provider of that course, never in search or public pages
  - deleted with the application, and kept out of logs and analytics
  - encrypted at rest at field level if possible (decide in phase 2)
- **Health reports (*sağlık raporu*) are never collected.** A sports course can say one is needed (sports only), but there is no upload and no storage. The provider and the family handle it outside the app (decided 2026-11-28).
- **Health warnings** on a course (any type) are public listing information written by the provider, not personal data.
- Provider and course disability info (what they *offer*) is **not** personal data. It's public listing information.

## Provider stats and exports (doc 10)

- Stats are aggregate only, with a minimum group size (e.g. 5) so nobody can be identified.
- Search and view tracking is anonymous (no user id, no IP).
- Applicant list exports: own courses only, a KVKK warning before export, health-related fields left out by default, every export logged.

## Outside services: what leaves our server (OpenStreetMap, decided 2026-12-05)

Venue pins are suggested from OpenStreetMap Nominatim (doc 15). The calls are made **from our server only**, never from the apps, and carry:
- **Nominatim (address search):** the address text the provider typed plus the mahalle, ilçe and il names. Nothing else: no account id, name, email, phone, provider name or token.
- **Transit stops:** the API sends nothing for them. Since 2026-12-12 the API no longer sends venue coordinates to Overpass; the clients read nearby stops from map data (web: OpenFreeMap tiles in the browser; iOS: Apple MapKit) and the provider saves the ones to keep.
- Nominatim: our fixed `User-Agent: Kursbul/1.0 (+https://kursbul.app)` and the server's IP address (the outside service sees our server, not the user).
- Answers are cached in memory (24 h) and not stored in the database; only the stops a provider ticks are saved, as the provider's own data. Logs hold provider and location ids and counts, never the address text or the coordinates.
- A venue address is business data of a provider (a club, a school, a person working alone), not data about applicants or children. Even so, the address text of an individual's home studio can be personal: the provider chooses whether it is shown (`show_exact_address`) and can place the pin without typing the street.
- Wherever the apps show OSM data or an OSM map: "© OpenStreetMap contributors".

## Pictures (R2, decided and built 2026-12-05, doc 25)

- **What can be uploaded:** a provider logo, up to 8 photos per course and up to 8 photos per venue. **No profile photos** of users, applicants or children, and no pictures in chat. The provider cover photo was removed on 2026-12-13 (never shown, so not collected; V37 deleted the stored ones). Providers upload through the API only, and only JPEG or PNG (checked by content, 10 MB at most, 40 megapixels at most).
- **Metadata and GPS are stripped:** every upload is decoded to pixels and written again, so EXIF (camera, time, **GPS position**), XMP, comments and PNG text chunks never reach storage. The only thing taken from the metadata is the orientation, used to rotate the picture upright. The uploaded original is **not kept**; only three resized copies are stored.
- **What is stored where:** the files are in **Cloudflare R2** (a separate bucket per environment) under random keys `img/<random uuid>/<size>.jpg|png`; the key says nothing about the provider, course or file name. The database (`image`) holds the key, the size in pixels, the kind, the parent (provider, course or venue) and who uploaded it (account id, set null when that account is deleted). The files are public by design (a public picture is shown to everyone) but unguessable and served from our own domain `images.kursbul.app`; the bucket itself is private and the `r2.dev` address is off.
- **Venue photos follow the venue's privacy:** a venue that hides its exact address (`show_exact_address = false`) never shows its photos in a public answer, because a photo of the entrance can reveal where a home studio is. The provider's own answers always show them. The owner decides what to upload.
- **Deletion:** removing a picture, replacing a logo, deleting a course, a venue or a provider, an admin removal, or deleting the provider's data all delete the `image` rows, and a database trigger queues their files; a job deletes them from R2 (retried until it works). A short delay (minutes) between the row going and the files going is possible; the files are unreachable from the API at once because no answer holds their address any more. `image.created_by` (the uploader) just becomes empty when that account is deleted; the provider's pictures stay with the provider.
- **Outside service:** R2 receives only the processed picture bytes and the random key (from our server, never from the apps). It never receives account data, names or the original file.
- **Logs and the activity log** hold picture ids and kinds, never keys, file names or addresses of files.

## Activity log (doc 11)

- Append-only history of user, provider and admin actions. No height, weight, support-needs text or personal old / new values in it.
- On account deletion, the user's entries are **deleted**, along with entries about their applications (decided 2026-11-28). Anonymous aggregate stats stay.
- ✅ **Kept for 2 years**, then deleted (decided 2026-11-28). Whether security-relevant entries need longer is part of the legal check.

## Retention of old applications (decided 2026-11-28)

- The user sees **all** their applications in Başvurularım, including rejected and withdrawn ones.
- **Rejected and withdrawn applications are deleted automatically 2 years after their final status** (same 2 years as the activity log), with a nightly job. If the account is deleted earlier, they go immediately.
- Accepted, left and removed applications are kept while the account exists, since they're the user's course history.
- **Built (2026-12-05):** the job treats `REJECTED`, `WITHDRAWN` and `COURSE_DELETED` as ended (doc 12 gives `COURSE_DELETED` the same 2 years; current code never sets it). The 2 years count from `final_status_at` (from `updated_at` if that is empty).
- ✅ Confirmed by the owner (Q25c, 2026-11-30).

## Nightly clean-up job (built 2026-12-05)

`RetentionService` (`service/retention`, implementation in `service/retention/impl`), started by `RetentionJob` (`job`) every night at **04:15 Europe/Istanbul**, only when `kursbul.stats.jobs-enabled=true` (the same switch as the other jobs). Periods and size are in `kursbul.retention.*` (`ended-applications` 2y, `notifications` 90d, `activity-log` 2y, `chat-threads` 2y, `expired-codes` 1d, `batch-size` 1000, `cron`).

| What | Deleted when | Children |
|---|---|---|
| Ended applications (`REJECTED`, `WITHDRAWN`, `COURSE_DELETED`) | 2 years after they ended | health row, consent rows (foreign key cascade), activity log entries about the application |
| Notifications | 90 days after creation | none |
| Activity log entries | 2 years after `occurred_at` | none |
| Chat threads | 2 years after the **last message** (creation time if there is none) | messages and read marks (cascade) |
| Expired one-time codes (and the pending new address of an email change) | 1 day after they expired | none |

Every table is deleted in batches of about 1000 rows per statement, in a loop, each batch in its own transaction. A failing step is logged (counts only) and does not stop the others. Each run writes **one** activity log entry `RETENTION_RUN` (actor role `SYSTEM`, details: the counts only), also when nothing was deleted. The service can be called with a given "now" (`run(Instant)`), which is how the tests work. Accepted, left, removed and open applications are never deleted by the job.

**Doc conflicts found:** none on the periods (07, 11 and 12 all say 2 years / 90 days). Additions that the docs did not say: chat threads after 2 years (owner decision 2026-12-04), the purge of expired codes, and `COURSE_DELETED`.

## Store purchases (membership, step 10, doc 27)

For a paid membership we store: the provider, the plan, the store transaction ids and product id, the dates, whether it renews, and the **account id of the payer** (needed for the Q58 rule; deleted when the account is deleted, never shown to other managers). We keep a list of processed store notification ids (type and result, not the signed payload). **No card, bank or Apple ID data ever reaches us**: payment happens in the App Store / Google Play. Logs hold no purchase data.

## Aidat payment reminders (2026-12-12, doc 33 section 17)

For a MONTHLY course whose kurum switched the reminders on, a daily job emails students who have no aidat record for the month. For a student with an account the in-app notice and the email go to the account itself (switchable in the notification preferences). For a student **without an account** the email goes to an address **the kurum entered** (the guardian's for a student under 18, the student's own otherwise): Kursbul sends it because the kurum keeps the student's aidat on Kursbul, the mail says so and says that the kurum is the contact to stop it, and the kurum is responsible for having the right to use that address. The mail and the in-app notice carry the course name, the kurum name and the payment days, **never the student's name**, and nothing about a payment (Kursbul only records). We store only that a reminder was sent (`dues_reminder_sent`: enrolment, month, kind, time; no address, no text); it goes with the student, the course or the provider. The job logs counts only, never a name or an address. A reminder that reaches someone who paid in cash but was not marked is accepted (owner decision): the kurum keeps the records right.

## Must-haves (draft)

- Privacy notice (*aydınlatma metni*) shown at sign-up and on the application form
- Explicit consent checkboxes where needed
- Provider data access limited to applications to its own courses
- Data export on request ("give me my data"): **built**, `GET /accounts/{accountId}/data-export` ([doc 17](17-api-users.md))
- Encryption in transit (HTTPS) and at rest (DB provider)
- Data-retention policy: activity log 2 years, rejected / withdrawn applications auto-deleted after 2 years
- Terms of use stating that providers are responsible for their listings
