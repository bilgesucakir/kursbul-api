# 33: Dues, Aidat takibi (club management step M4)

> Built 2026-12-07 on `feature/aidat-m4` (V33). Plan and owner decisions: [doc 29](29-club-management-plan.md) (section 4, Q-C, Q-H, Q-K, Q-R, Q-S). Data: [doc 12](12-data-model.md) (`dues_payment`, `course_enrolment.personal_amount`). Students and enrolments: [doc 30](30-api-students.md). Join accept: [doc 31](31-api-course-joins.md). Excel exports in general: [doc 24](24-api-exports.md). Code: `controller/dues`, `service/dues` (+ `impl`), `dto/dues`, `entity/dues`, `repository/dues`, `mapper/dues`, `util/dues/DuesRules`.

> **Payment reminders added 2026-12-12 (`feat/aidat-reminders`, V36):** the kurum sets a payment period for a MONTHLY course ("her ayın 1–5'i arası") and Kursbul sends a first reminder on its first day and a last one on its last day to the students without a record for the month (section 17).

> **API gaps closed 2026-12-10 (`feat/api-gaps-club`, no migration):** the list of a course that became free works (section 2), the bulk `skipped[].reason` is the documented enum `DuesSkipReason` (section 5), the multi-period route takes `periodLabels` (section 6), the totals have a per-course breakdown (section 8) and the new paid-until / overdue view `GET /providers/{providerId}/dues/status` (section 8a).

**Kursbul only records.** An **aidat record** says "this student paid this period of this course, this amount, on this day". Nothing is charged, nothing is a debt, there are no automatic records, no part payments and no pro-rata, and there are no payment links. A period counts as paid when a record that is not cancelled exists. Wording in the API and the files is **kayıt** (record); never "makbuz", "fatura" or "receipt".

## 1. Period key (how a period is identified)

The period follows the **billing period of the course** (`course.billing_period`, doc 02). A **free course has no aidat**: every dues route that **writes** (record, bulk, multi-period) answers 400 `DUES_COURSE_FREE`; **listing is a read and still works** for a course that became free, so its old records stay visible (section 2, "free course list"). The record keeps a **snapshot** of the billing period it was made with (`billing_period`), so a later change of the course does not touch old records.

| Billing period | `period` in the request | Stored `period_start` | `periodEnd` in answers | Unique per student and course |
|---|---|---|---|---|
| `MONTHLY` | any date of the month (required) | first day of that month | last day of the month | the month |
| `YEARLY` | any date of the first month of the 12 months (optional, see below) | first day of that month | start + 12 months - 1 day | the 12 months (overlapping years are refused) |
| `PER_TERM` | the first day of the term (required), plus its last day in **`periodEnd`** (V41, see below) | that date | the stored last day; the start date for a record without one | the days of the term (overlapping terms are refused) |
| `PER_SESSION` | the lesson date (required) | that date | same date | that date |
| `ONE_TIME` | none (a given value is ignored) | fixed `2000-01-01` in the database, **null in the API** | null | the student and course |

- **YEARLY default:** without `period` the month of the enrolment's **first aidat period** is used, else the month of the **enrolment start**. After that the year follows every 12 months from that month (a student that started in March has March to February).
- `period` before 2000 or more than **24 months** after today is 400 `DUES_PERIOD_INVALID`; a missing required period is 400 `DUES_PERIOD_REQUIRED`. `periodLabel` is only kept for `PER_TERM` and is trimmed.
- **A term has a first and a last day (V41, owner 2026-12-27).** The apps let the kurum pick a first and a last month ("Mart – Mayıs 2026") and send the first day of the one and the last day of the other; the name of a term is no longer asked. `periodEnd` is optional: without it only the start is known, as in every record from before V41. It must not be before the start and a term is at most **24 months** long (400 `DUES_PERIOD_INVALID`). It is ignored for every other billing period. Two terms of one student in one course must not share a day: 409 `DUES_ALREADY_RECORDED`, in bulk the skip reason `ALREADY_RECORDED`. A record without a last day counts as its first day only. `periodLabel` still works for old clients and old records keep theirs.
- The database has a unique partial index `(student_id, course_id, billing_period, period_start) where status = 'RECORDED'`: a **cancelled** record leaves the index, so its period can be recorded again. For `YEARLY` the service also refuses an overlap with another recorded year (a row lock on the course makes two parallel requests safe).

## 2. Endpoints

Course routes are under `/api/v1/providers/{providerId}/courses/{courseId}/dues`; there is no `/me` URL anywhere. Who: **OWNER and STAFF of that provider** (`@access.isProviderMember`); an admin and every other account get 403 `FORBIDDEN`, also for ids that do not exist. A course that is not the provider's is 404 `COURSE_NOT_FOUND`; a record of another course or provider is 404 `DUES_NOT_FOUND`; a student of another kurum is 404 `STUDENT_NOT_FOUND` on the history route.

| Route | Answer |
|---|---|
| `GET /?period=&periodEnd=` | 200 `{courseId, billingPeriod, priceAmount, currency, reference, records[], notRecorded[], recordedCount, recordedTotal, courseFree, reminder{enabled,startDay,endDay}}`: the records of the course for the period that holds `period` (default today; `reference` is the period start) and the students with no record (section 4). A `ONE_TIME` course ignores `period`. `recordedCount` and `recordedTotal` leave cancelled records out. **A course that became free** (or has no price or billing period any more) answers 200 too, with `courseFree: true`, `billingPeriod` and `priceAmount` null, `notRecorded: []`, and `records` = the records whose **own period** (by the billing period each was made with) holds `period` (`reference` echoes it), or **all records of the course, newest period first** when no `period` is given (`reference` null); `recordedCount` / `recordedTotal` count the RECORDED ones of that list. A `ONE_TIME` record is only in the list without `period`. The list is not paged (one course). **`reminder`** (2026-12-12) is the payment reminder setting of the course (section 17), so the web needs no extra call |
| `GET /students?period=&periodEnd=` | 200 `{courseId, billingPeriod, priceAmount, currency, today, courseFree, reminder, students[{studentId, firstName, lastName, passive, amount, personalAmount, periods[{start, end, paid{duesId, amount, paidOn, periodLabel} or null}]}]}` (section 8c) |
| `POST /` `{studentId, period?, periodEnd?, periodLabel?, amount?, paidOn?, note?}` | 201 one record (below) |
| `POST /bulk` `{studentIds[1..200], period?, periodEnd?, periodLabel?, paidOn?, note?}` | 200 `{records[], skipped[{studentId, firstName, lastName, reason}]}` (section 5) |
| `POST /multi-period` `{studentId, periods[1..36], periodEnds?[], periodLabels?[], amount?, paidOn?, note?}` | 201 an array of records, oldest period first (section 6) |
| `GET /{duesId}` | 200 one record, also a cancelled one |
| `PUT /{duesId}` `{version, amount, paidOn, note?}` | 200 the corrected record (section 7) |
| `POST /{duesId}/cancel` `{version, reason}` | 200 the cancelled record (section 7) |
| `GET /export?from=&to=&acknowledgeKvkk=true` | 200 `.xlsx` of the course (section 9) |
| `GET /api/v1/providers/{providerId}/students/{studentId}/dues?page=&size=` | 200 page `{items[], page, size, totalElements, ...}`: the student's records across all courses of the kurum, cancelled ones too, newest period first |
| `GET /api/v1/providers/{providerId}/dues/totals?from=&to=&courseId=` | 200 `{from, to, currency, rows[{billingPeriod, periodStart, count, total}], totalCount, totalAmount, courses[{courseId, courseName, count, total}]}` (section 8) |
| `GET /api/v1/providers/{providerId}/dues/status?courseId=&q=&overdueOnly=&sort=&page=&size=` | 200 page `{items[{courseId, courseName, billingPeriod, studentId, firstName, lastName, enrolmentId, currentPeriodStart, currentPeriodEnd, lastPaidPeriodStart, paidUntil, lastPaidOn, overdue, dueOn, late, amount, unpaidLessons, unpaidSince, openAmount}], page, size, totalElements, totalPages, overdueStudentCount, overdueAmount, currency}`: the paid-until / overdue view (section 8a) |
| `GET /api/v1/providers/{providerId}/dues/records?courseId=&q=&from=&to=&sort=&page=&size=` | 200 page of records plus `totalAmount` and `currency` (section 8b) |
| `GET /api/v1/providers/{providerId}/dues/export?from=&to=&acknowledgeKvkk=true` | 200 `.xlsx`, all courses (section 9) |
| `GET .../courses/{courseId}/dues/reminder` | 200 `{enabled, startDay, endDay}` (nulls when off); never gated (section 17) |
| `PUT .../courses/{courseId}/dues/reminder` `{startDay, endDay}` | 200 `{enabled: true, startDay, endDay}`; needs `DUES` (section 17) |
| `DELETE .../courses/{courseId}/dues/reminder` | 204, also when it was off; needs `DUES` (section 17) |

A **record** answer: `id, courseId, courseName, studentId, firstName, lastName, version, billingPeriod, periodStart, periodEnd, periodLabel, amount, prefillAmount, differentAmountEntered, paidOn, note, status (RECORDED | CANCELLED), cancelReason, cancelledAt, cancelledByName, recordedByName, updatedByName, createdAt, updatedAt`. The `*ByName` fields are the manager's first and last name, or null when that account has been deleted. A **not recorded** row: `studentId, firstName, lastName, passive, enrolmentId, periodStart, periodEnd, prefillAmount, personalAmount`.

## 3. Amount, pre-fill and the flag

- **Pre-fill (Q-R)** = the enrolment's `personalAmount`, else the course's **regular price** (`priceAmount`). **Never the İndirim** (the discounted price): a discount is a marketing price, it is only kept for a student through `keepDiscountedPrice` (section 10).
- `amount` is optional on record and multi-period (default = the pre-fill). Above 0, at most 1 000 000, at most 2 decimals (400 `VALIDATION_FAILED`). The record stores both `amount` and the `prefillAmount` that was in force when it was made.
- **`differentAmountEntered` is computed by the server** (`amount` differs from `prefillAmount` by value, `80.0` equals `80.00`). The client cannot send it, nor `status`, `prefillAmount`, `billingPeriod` or any other unknown field (400 `INVALID_REQUEST`). A correction recomputes it against the stored pre-fill.
- `paidOn` defaults to today (Turkish day); not before 2000 and not after today (400 `DUES_PAID_ON_INVALID`). `note`: optional, trimmed, at most 500 characters, a blank note is none. The note is the kurum's own text (the UI should say no health details, doc 29 Q-F).
- **Who may be recorded:** the student must have an enrolment in the course **that covers the period** (start date on or before the end of the period, end date empty or on or after the start of the period). Otherwise 400 `STUDENT_NOT_ENROLLED`, with the same answer for a student of another kurum or an unknown id. A passive student may be recorded.
- A record that exists for the student, course and period is 409 `DUES_ALREADY_RECORDED` (also a yearly overlap, or a term that shares a day with a recorded one).

## 4. "Not recorded" (computed, never stored)

`GET /` returns, for the chosen period, every student for whom all of these hold, sorted by name (first name, then last name, Turkish letters folded):

1. an enrolment of the course **covers** the period (the same rule as in section 3; for `PER_SESSION` the lesson date, for `ONE_TIME` an enrolment that is open now);
2. the period is **on or after the enrolment's first aidat period** (`first_dues_period_start`, doc 30; empty = the month of the enrolment start);
3. there is **no record that is not cancelled** for it (a cancelled one does not count).

A `YEARLY` course has a per-student window: it starts at the student's own first month and repeats every 12 months, so students that started in different months are asked for their own year. Nothing is written for "not recorded"; no debt, no reminder and no automatic record exists (Q-C).

## 5. Bulk: "seçilenler ödedi"

One period for many students of **one course** (at most 200). Each student gets **its own pre-fill** (personal amount or regular price); there is no shared amount. `period` follows section 1 (for `YEARLY` without `period` each student's own first month is used). A student with a record for that period is **skipped and listed** in `skipped` with a `reason` (decision: skip, not fail, so a second click of the button is harmless). `reason` is the enum `DuesSkipReason` (Java `entity/dues/enums`, OpenAPI schema `DuesSkipReason`); the JSON value is the constant name and is stable. **All values:** `ALREADY_RECORDED` = the student already has a RECORDED (not cancelled) record for this period (for `YEARLY` also an overlapping 12 month period, for `PER_TERM` a term that shares a day), nothing new is made and the existing record stays. It is the **only** skip reason: every other problem of a student fails the whole request, e.g. a student that is not enrolled for the period (400 `STUDENT_NOT_ENROLLED`), listed twice (400 `DUES_DUPLICATE_STUDENT`) or in another kurum (the same 400 `STUDENT_NOT_ENROLLED`). A student that is not enrolled for the period fails the **whole request** (400 `STUDENT_NOT_ENROLLED`) and nothing is saved; a student listed twice is 400 `DUES_DUPLICATE_STUDENT`. Records are in the order of the request.

## 6. Several periods of one student

`POST /multi-period` records the given `periods` (each normalised as in section 1) for one student in one request (an optional **`periodLabels`** names the terms of a `PER_TERM` course, see below): **all or nothing**, one record per period, a shared `paidOn` and `note`, and **per period its own pre-fill**; an optional `amount` is used for every period. The same period twice (after normalising, or two overlapping yearly periods or terms) is 400 `DUES_DUPLICATE_PERIOD`; a period that already has a record is 409 `DUES_ALREADY_RECORDED`; a period outside the enrolment is 400 `STUDENT_NOT_ENROLLED`. At most 36 periods. A `ONE_TIME` course has no periods: 400 `DUES_PERIOD_INVALID`.

**Last day per term (2026-12-27):** `periodEnds` (optional, list of dates) is parallel to `periods`, like `periodLabels` below: the same length (400 `VALIDATION_FAILED` otherwise), an entry may be null. The rules of section 1 apply to each; only used for `PER_TERM`.

**Label per period (2026-12-10):** `periodLabels` (optional, list of strings) is parallel to `periods`: the label at index *i* belongs to `periods[i]` (a term name such as "Güz dönemi"). It must have the **same length as `periods`** (400 `VALIDATION_FAILED` otherwise), an entry may be null or blank (no label), each is trimmed and at most 60 characters (400 `VALIDATION_FAILED`). The labels travel with their periods when the records are put in date order. Like `periodLabel` on a single record it is only kept for a `PER_TERM` course; for the other billing periods it is ignored. Without the field no record gets a label (the old request keeps working). The label shows in the record answers (`periodLabel`) and in the Excel `Dönem` column.

## 7. Correct and cancel

- **Correct** (`PUT`): `amount`, `paidOn` and `note` can change (a missing note clears it). The period, student and course cannot. Needs the `version` that was read (409 `STALE_VERSION`). Logged. A cancelled record cannot be corrected (409 `DUES_CANCELLED`).
- **Cancel** (`POST .../cancel`): `reason` is **required** (not blank, at most 500 characters), with the `version`. The record stays and stays visible with `status: CANCELLED`, `cancelReason`, `cancelledAt` and `cancelledByName`. It is **not counted as paid** (not in `recordedCount`, `recordedTotal`, the totals or the paid-period logic), the student is "not recorded" again, and the period can be **recorded again** as a new record. A second cancel is 409 `DUES_CANCELLED`.
- A record is never deleted by the kurum. It goes only with its student, course or provider (section 12).

## 8. Totals

`GET /dues/totals?from=&to=&courseId=` counts and sums the records **by the day they were paid** (`paidOn`), both ends included, **cancelled ones excluded**, grouped by billing period and period start (ordered by period, oldest first; `periodStart` is null for `ONE_TIME`). `from` defaults to 1 January of the current year, `to` to today. The range may be at most 1830 days and not before 2000 (400 `INVALID_PERIOD`). `courseId` limits it to one course (404 `COURSE_NOT_FOUND` for a foreign one). `currency` is `TRY`. It is a read: open after a downgrade.

**Per-course breakdown (2026-12-10):** the same answer has `courses[{courseId, courseName, count, total}]`: the counted records split per course, sorted by course name, only courses with at least one counted record (a course with none in the range is not listed). With `courseId` it holds that one course. The counts and totals of `courses` add up to `totalCount` and `totalAmount`. The existing `rows` (per billing period and period start) are unchanged.

## 8a. Paid until and overdue (read-only view)

`GET /api/v1/providers/{providerId}/dues/status?courseId=&q=&overdueOnly=&sort=&page=&size=`. OWNER and STAFF of the provider (admin and others 403), **never gated** (a read, open after a downgrade). `courseId` (optional) must be a course of the provider (404 `COURSE_NOT_FOUND`), `overdueOnly=true` keeps only the rows with `overdue: true`, `sort` is `COURSE_ASC` (default: course, then student name), `COURSE_DESC`, `NAME_ASC`, `NAME_DESC`, `PAID_UNTIL_ASC` `PAID_UNTIL_DESC` (rows without `paidUntil` last), `AMOUNT_ASC` or `AMOUNT_DESC`, else 400, `q` (up to 100 characters) searches the student name, `size` 1 to 100 (default 20). Kursbul still only records: nothing here is a debt, a charge or a reminder, and nothing is written.

**Who is listed:** every student with an enrolment **open today** (start on or before today, no end or an end on or after today, Turkish day) in a course of the provider that **has aidat** (not free, with a billing period and a price), and whose student status is `ACTIVE` (PASSIVE students and ended enrolments are not listed). A student with two open enrolments in one course appears once (the one that started last). One row per student and course, by default sorted by course name, then student name (first, last, Turkish letters folded).

**Row:** `courseId, courseName, billingPeriod, studentId, firstName, lastName, enrolmentId, currentPeriodStart, currentPeriodEnd, lastPaidPeriodStart, paidUntil, lastPaidOn, overdue, dueOn, late, amount, unpaidLessons, unpaidSince, openAmount`. `amount` is what a new record is pre-filled with. `openAmount` is everything unpaid of the row: `amount`, for `PER_SESSION` times `unpaidLessons`; null when the row is not overdue. `overdueAmount` adds up `openAmount`, and the amount sorts use it. The page also has `overdueStudentCount` (each student once) and `overdueAmount`, over every match with `overdue: true`, not only the page (2026-12-27).

- **`lastPaidPeriodStart` / `paidUntil` ("paid until")**: the start and the **last day** of the latest RECORDED (not cancelled) period of this course, by the period rules of section 1 (`MONTHLY`: last day of the month; `YEARLY`: start + 12 months - 1 day; `PER_TERM`: the stored last day, else the start; `PER_SESSION`: the same date as the start). Only records made with the course's **current** billing period count (a record from before a billing change is ignored here, it stays in the history). Null when nothing is recorded, and always null for `ONE_TIME` (a one-time record has no period). It can lie **after today** (paid in advance), or leave gaps before it: it is simply the end of the latest recorded period. `lastPaidOn` is the latest payment date of those records.
- **`currentPeriodStart` / `currentPeriodEnd`**: the period that holds today: `MONTHLY` this month, `YEARLY` the student's own 12 months (anchored at the enrolment's first aidat period, else its start month, as in section 4) that hold today. Null for `PER_TERM`, `PER_SESSION` and `ONE_TIME` (no calendar period), and null while today is **before the student's first aidat period** (`first_dues_period_start`).
- **`overdue` (the rule):** *the period of today is not recorded.* `MONTHLY`: no RECORDED record for this month. `YEARLY`: no RECORDED record whose 12 months hold today. `ONE_TIME`: no RECORDED record for the student and course (with payment dates, section 18, only from the first of them on). `PER_TERM` (2026-12-27): no RECORDED term that starts on or after the start of the student's open enrolment; Kursbul does not know when the next term begins, so a student who paid one term of this enrolment is not listed again. `false` when the period of today is recorded, or when it has not started for the student yet (first aidat period ahead). `PER_SESSION` (owner 2026-12-27; it was `null` before): a **past lesson** has no RECORDED record. The lessons are the weekdays of the course's program, from the latest of the enrolment's start, its first aidat period, the course's start and 12 months ago, up to yesterday (today's lesson is not over), and not after the end of the enrolment or the course. The yoklama corrects the program: a student marked absent has no lesson to pay that day, one marked present on another day has. A day counts once. `unpaidLessons` is how many are unpaid and `unpaidSince` the first; both null for every other period. A course without a program and without yoklama has no lessons, so nothing is overdue. Consequences to know: a student who paid only **next** month in advance is `overdue: true` (this month is open) with `paidUntil` next month's end; a student who joined this month is overdue for this month until it is recorded (the same students as "not recorded" for today's period in section 4); a cancelled record counts as not recorded. There is no grace period.
- **`dueOn` / `late` (2026-12-27):** `dueOn` is the last payment day the kurum set: the last reminder day of this month (section 17) or the end of the payment dates of a `ONE_TIME` course (section 18); null when none is set. `late` is `overdue` and `dueOn` has passed.

## 8b. The list of payments (2026-12-27)

`GET /api/v1/providers/{providerId}/dues/records?courseId=&q=&from=&to=&sort=&page=&size=`: who paid which period of which course. One row per RECORDED record (cancelled ones are left out), so a student who paid three months is there three times. OWNER and STAFF of the provider, **never gated**. The answer is a page of records (section 2) plus `totalAmount`, the sum over **every match**, and `currency`. Each row also has **`paidLate`**: paid after the period was due. With reminder days on a MONTHLY course that is after the last reminder day of that month, otherwise after the period ended (PER_SESSION: after the lesson day); for ONE_TIME after the end of its payment dates (section 18). **Null** when there is no day to compare with: PER_TERM, and ONE_TIME without payment dates. It uses the setting of today, also for old payments. The Excel file has the same as `Ödeme durumu` (`Zamanında` / `Geç`, empty when not known). Filters, all optional: `courseId` (404 `COURSE_NOT_FOUND` for a foreign one), `q` (student name, up to 100 characters, Turkish letters folded) and the payment date, `from` and `to` (both included, each may be left out; `from` after `to` is 400 `INVALID_PERIOD`), so monthly, yearly, per-term, per-lesson and one-time payments answer the same filter. `sort`: `PAID_ON_DESC` (default), `PAID_ON_ASC`, `AMOUNT_ASC`, `AMOUNT_DESC`, `NAME_ASC`, `NAME_DESC`, else 400; equal dates are ordered by student name. `size` 1 to 100 (default 20).

## 8c. The students with their periods (2026-12-27)

`GET /providers/{providerId}/courses/{courseId}/dues/students?period=&periodEnd=`: what the payment entry screen shows, one row per student with **their own periods** and which are paid (`paid` is null for an unpaid one). OWNER and STAFF, **never gated**. `MONTHLY` and `YEARLY`: from the student's first aidat period (at most 24 months back) to 11 months ahead, only months an enrolment covers; a period that starts after `today` is a future one, it can be paid in advance. `PER_TERM` and `PER_SESSION` have no calendar: the date `period` (default today; for a term also `periodEnd`) plus every recorded one; `PER_SESSION` also has the past lessons without a payment (section 8a). `ONE_TIME`: one period with `start` null. A cancelled record is not paid. A free course answers `courseFree: true` and no students (its old records are in section 2's list). Saving stays with `POST /multi-period` (one call per student, all or nothing for that student).

## 9. Excel export (doc 24 style)

`GET /providers/{providerId}/dues/export` (all courses) and `GET /providers/{providerId}/courses/{courseId}/dues/export`, both with `?from=2026-11-01&to=2026-11-30&acknowledgeKvkk=true`. The records **paid in the range** (by `paidOn`), by payment date, then period, then name.

- `from` required, `to` optional (default `from`), **at most 366 days** both ends included, `from` not before 2000: otherwise 400 `EXPORT_RANGE_INVALID`. More than 50 000 rows: 400 `EXPORT_TOO_LARGE`.
- **`acknowledgeKvkk=true` is required** (400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`): the file has names and the kurum's notes. The check runs before anything is read and logged.
- Sheet **`Aidat`**, columns `Dönem` ("Ekim 2026"; yearly "Mart 2026 - Şubat 2027"; a term "Güz dönemi (14.09.2026)"; a lesson date `dd.mm.yyyy`; "Tek seferlik" for `ONE_TIME`), `Öğrenci` (`First Last`), `Kurs`, `Tutar` (a number cell), `Farklı tutar` (`Evet` / `Hayır`), `Ödeme tarihi` (`dd.mm.yyyy`), `Not`, `Durum` (`Kayıtlı` / `İptal edildi`), and a last column `İptal nedeni` for cancelled rows. Cancelled records are in the file, marked, and **not counted** in the `Bilgi` total. Sheet **`Bilgi`**: the KVKK warning, the scope ("Tüm kurslar" or the course name), the range, the date, the record count and the total of the records that are not cancelled.
- File name `aidat-<day>.xlsx`, or `aidat-<course-slug>-<day>.xlsx` for one course; the sheets and the look are in [doc 24](24-api-exports.md) section 4a (ASCII, no student data); `Content-Type` the xlsx type, `Content-Disposition: attachment`, `Cache-Control: no-store`.
- **Formula injection:** every text is a string cell and a text starting with `=`, `+`, `-`, `@`, tab, CR or LF gets a leading apostrophe (same `XlsxSheet` / `SafeText` as doc 24). Rate limit: the shared 30 exports an hour per account. Plan: `EXPORT_EXCEL`, not `DUES`.

## 10. Personal amount and `keepDiscountedPrice`

- **`course_enrolment.personal_amount`**: optional, above 0, at most 1 000 000, 2 decimals (V33 check). `null` = follow the course's regular price. Set or removed through the **existing enrolment edit** `PUT /providers/{providerId}/students/{studentId}/enrolments/{enrolmentId}` (doc 30) with `{startDate, firstDuesPeriodStart?, personalAmount?}`: like the first aidat period it is a **full replace**, so a request without `personalAmount` removes it. OWNER and STAFF. On a **free** course it is 400 `PERSONAL_AMOUNT_ON_FREE_COURSE`. A change is logged in `STUDENT_ENROLMENT_UPDATED` as the field name `personalAmount` (never the value). Enrolment answers carry `personalAmount`.
- **`keepDiscountedPrice: true`** on manual enrol (`POST .../students/{studentId}/enrolments` and `courseIds`-style creation is unchanged) and on **join accept** (`POST /providers/{providerId}/course-joins/{joinId}/accept` with `{studentId?, keepDiscountedPrice?}`, doc 31): the **active discounted price** of the course (percent or amount discount, not ended, doc 02) is stored as the enrolment's `personalAmount` ("this student keeps the İndirim price"). **Decision (docs were silent): with no active discount the request is refused with 409 `NO_ACTIVE_DISCOUNT`** and nothing is saved (a join stays pending), instead of silently storing the regular price. A free course has no discount, so it is the same 409. The log detail is `keptDiscountedPrice: true`. Without the flag a discount is never stored.

## 11. Plan gate and logging

Entitlement **`DUES`** (V33): on for `PRO`, `FREE_PERIOD`, `DEFAULT`; off for `STARTER` ([doc 27](27-api-membership.md)). With `kursbul.membership.enforce` on, **record, bulk, multi-period, correct, cancel and setting or turning off the payment reminder** need it: 403 `PLAN_FEATURE_NOT_INCLUDED`. **Reads are never gated** (course list, one record, student history, totals, the reminder setting), and the **export is a read** gated by `EXPORT_EXCEL` only, so a downgraded kurum still reads and downloads its records (doc 29 Q-I). Setting `personalAmount` or `keepDiscountedPrice` is part of the enrolment edit and follows the student-management gate (doc 30).

Activity log (doc 11), target `DUES_PAYMENT` (the record id): `DUES_RECORDED {courseId, studentId, billingPeriod, periodStart, differentAmountEntered, via}` (`via` is `SINGLE`, `BULK` or `MULTI`), `DUES_CORRECTED {courseId, studentId, billingPeriod, periodStart, fields[], amountFrom, amountTo, paidOnFrom, paidOnTo, differentAmountEntered}`, `DUES_CANCELLED {courseId, studentId, billingPeriod, periodStart, amount}` and `EXPORT_DUES` (`{from, to, rowCount}`, target `COURSE` or the provider). **Never a name, a note or the cancel reason.**

## 12. Privacy (KVKK, doc 07)

- Deleting a **student**, a **course** or a **provider** deletes the records (database cascades). The student delete log says how many (`duesRecords`). Deleting an **account** sets `recorded_by`, `updated_by` and `cancelled_by` to null.
- **Download my data** ([doc 17](17-api-users.md)): each `linkedStudents` entry has a `dues` list with `id, courseId, courseName, billingPeriod, periodStart (null for ONE_TIME), periodLabel, amount, differentAmountEntered, paidOn, status`. The kurum's **`note` and the cancel reason are not included** (the same rule as the attendance note and the student note).
- No payment data of any kind is held: no card, no account number.

## 13. Error codes

| Status | Code |
|---|---|
| 400 | `DUES_REMINDER_MONTHLY_ONLY` (setting a reminder on a course that is free or not MONTHLY), `DUES_COURSE_FREE` (record, bulk and multi-period only; the list is a read and works), `DUES_PERIOD_REQUIRED`, `DUES_PERIOD_INVALID`, `DUES_PAID_ON_INVALID`, `DUES_DUPLICATE_STUDENT`, `DUES_DUPLICATE_PERIOD`, `STUDENT_NOT_ENROLLED`, `PERSONAL_AMOUNT_ON_FREE_COURSE`, `INVALID_PERIOD` (totals range), `EXPORT_RANGE_INVALID`, `EXPORT_TOO_LARGE`, `KVKK_ACKNOWLEDGEMENT_REQUIRED`, `VALIDATION_FAILED` (amount, note, reason, list sizes, version, `periodLabels` length or size, reminder days outside 1 to 31 or start after end), `INVALID_REQUEST` (unknown field) |
| 401 | `UNAUTHENTICATED` |
| 403 | `FORBIDDEN` (not a manager of the provider; admins too), `PLAN_FEATURE_NOT_INCLUDED` (writes need `DUES`, the export `EXPORT_EXCEL`; enforcement on) |
| 404 | `COURSE_NOT_FOUND`, `DUES_NOT_FOUND`, `STUDENT_NOT_FOUND`, `PROVIDER_NOT_FOUND` |
| 409 | `DUES_ALREADY_RECORDED`, `DUES_CANCELLED`, `STALE_VERSION`, `NO_ACTIVE_DISCOUNT` |
| 429 | `TOO_MANY_REQUESTS` (export limit) |

## 14. Migration V33

`course_enrolment.personal_amount numeric(10,2)` (check null or `> 0` and `<= 1000000`). Table `dues_payment` (id, course_id FK cascade, student_id FK cascade, `billing_period` varchar 20 with a check on the five values, `period_start` date, `period_label` varchar 60, `amount`, `prefill_amount`, `different_amount_entered`, `paid_on`, `note` varchar 500, `status` RECORDED or CANCELLED, `cancel_reason`, `cancelled_at`, `cancelled_by`, `recorded_by`, `updated_by` (FK account, set null), created_at, updated_at, version). Checks: amounts above 0 and at most 1 000 000; `(status = 'CANCELLED') = (cancelled_at and cancel_reason are set)`. Unique partial index `uq_dues_payment_period` on `(student_id, course_id, billing_period, period_start) where status = 'RECORDED'`; indexes on `(course_id, billing_period, period_start)`, `(course_id, paid_on)`, `(student_id, period_start desc)` and the account columns. The `plan_entitlement` check gets `DUES`, and the rows are seeded (DEFAULT, PRO, FREE_PERIOD on; STARTER off). V1 to V32 were not touched.

## 15. Decisions where the docs were silent

- `keepDiscountedPrice` with no active discount: **409 `NO_ACTIVE_DISCOUNT`** (section 10).
- Bulk with students that already have a record: **skipped and listed**, not failed (section 5).
- The record stores the **billing-period snapshot** and the **pre-fill** it was made with; the flag is compared against that pre-fill, also in a correction.
- `ONE_TIME` is stored as `2000-01-01` and shown as no period; a given period is ignored.
- Yearly periods are anchored at each student's own first month, with an overlap check in the service.
- Limits: 24 months ahead for a period, 36 periods per request, 200 students per bulk, 366 days per export, 1830 days for the totals.
- `personalAmount` is a full-replace field of the enrolment edit (a request without it removes it), like `firstDuesPeriodStart`.
- Not built: the veli side (a linked account reading its student's dues; the data is only in "download my data" for now), push notifications for dues (M7), payment links, debts and reminders (Q-C). The paid-until view is an endpoint now (section 8a); a badge on the student list is a client matter.

## 16. Tests

`DuesApiTest` (pre-fill with and without a personal amount and with an active İndirim, the server-side flag, unknown fields refused, amount and date checks, the period key of every billing period, enrolment cover and foreign students, duplicates, cancel and record again, a billing change, "not recorded" with first period and start and end dates for every billing period, bulk with skipped students, multiple periods, corrections with stale version and the log without notes, free courses, the personal amount edit and its log, keepDiscountedPrice on manual enrol (percent, amount, none, expired), history, totals without cancelled records, STAFF allowed and outsiders and admins 403 and foreign ids 404, cascades of student, course and provider, "download my data", the Excel file: header, rows, apostrophe, number cells, `Evet`/`Hayır`, `Kayıtlı`/`İptal edildi`, total, file names, KVKK flag and range errors), `DuesPlanGateTest` (free period and PRO write; after a downgrade reads and export work and every write is 403), `CourseJoinKeepDiscountTest` (join accept with the flag, without it, and without an active discount), `IdorMatrixTest` (dues routes: foreign provider id 403, foreign course, record or student 404, STAFF reads and anonymous 401), `MigrationsTest` (33 migrations).

`DuesGapsTest` (2026-12-10): a course that became free (list without and with a period, old monthly and yearly snapshots, cancelled record, new records still 400 `DUES_COURSE_FREE`, access), the skip reason enum and its stable JSON value, `periodLabels` (labels follow their periods when the periods are not in order, trimmed, null entries, length and 60 character checks, ignored for a monthly course, old request still works), the totals per course (sorted, cancelled out, one course, empty range, sums add up) and the paid-until view (monthly paid / last month only / never / cancelled / first period ahead / paid in advance, yearly, per term `null`, one-time, ended / passive / free courses not listed, sorting, `courseId`, `overdueOnly`, paging, access). `DuesPlanGateTest` and `IdorMatrixTest` cover the new route; `DuesApiTest` expects 200 with `courseFree` for the list of a free course.

## 17. Payment reminders (monthly)

> Added 2026-12-12 (`feat/aidat-reminders`, V36, owner request 2026-12-12). Kursbul still only records: a reminder is a message, never a charge or a debt, and nothing is stored about a student except that the reminder went out.

**What the kurum sets.** For a **MONTHLY** course (not free) the kurum sets a payment period as days of the month, for example "her ayın 1–5'i arası": `startDay` 1 to 31 and `endDay` 1 to 31, start not after end. A day past the last day of a month means that month's last day (30 in February is the 28th, or the 29th in a leap year). Never for YEARLY, PER_TERM, PER_SESSION, ONE_TIME or free courses.

**Routes** (same access as the rest of the dues: OWNER and STAFF of the provider, an admin gets 403; `GET` is a read and never gated, `PUT` and `DELETE` need `DUES`, 403 `PLAN_FEATURE_NOT_INCLUDED`):

| Route | Answer |
|---|---|
| `GET /api/v1/providers/{providerId}/courses/{courseId}/dues/reminder` | 200 `{"enabled": true, "startDay": 1, "endDay": 5}`, or `{"enabled": false, "startDay": null, "endDay": null}` when off |
| `PUT .../dues/reminder` `{"startDay": 1, "endDay": 5}` | 200 the same shape. 400 `DUES_REMINDER_MONTHLY_ONLY` when the course is free or its billing period is not MONTHLY; 400 `VALIDATION_FAILED` for a missing day, a day outside 1 to 31 or start after end; 400 `INVALID_REQUEST` for an unknown field |
| `DELETE .../dues/reminder` | 204 (turns it off; also 204 when it was already off) |

`GET .../dues` (the list of the course) also has `reminder: {enabled, startDay, endDay}` (section 2). Setting or turning off does **not** change the course `version` (a course edit that is open in the web does not turn stale). When a course update changes the billing period away from MONTHLY or makes the course free, **the two days are cleared** (they do not come back when it is switched back to MONTHLY). A course that is archived keeps its days but never sends. Activity log (target `COURSE`): `DUES_REMINDER_SET {startDay, endDay}`, `DUES_REMINDER_CLEARED {reason}` (`TURNED_OFF` or `BILLING_CHANGED`, the latter written by the course update).

**The daily job.** `DuesReminderJob` (only with `kursbul.stats.jobs-enabled=true`, like the other jobs) runs at 09:00 Europe/Istanbul (`kursbul.dues.reminder-cron`, default `0 0 9 * * *`) with the injected clock (Turkish calendar day). `DuesReminderRunService.run(day)` is what it calls; tests call it with a fixed day. For every course with reminder days that is MONTHLY, not free, not ARCHIVED, of an active provider whose plan has `DUES` (while `kursbul.membership.enforce` is off everything is allowed):

- Both days are clamped to the current month. **Today is the start day** (and start differs from end): reminder kind `FIRST`. **Today is the end day**: kind `LAST`. With start equal to end (also after clamping, e.g. 30 to 31 in February) there is **one** reminder, `LAST`. Any other day: nothing.
- **Candidates:** students with status `ACTIVE` and an enrolment of the course that is **open today**, whose first aidat period is this month or earlier (section 4, rule 2) and that have **no RECORDED record** (a cancelled one does not count) for this month (a record made with the MONTHLY billing period, as in section 4). One enrolment per student (the one that started last).
- **Idempotency:** table `dues_reminder_sent (enrolment_id, period_start, kind, sent_at)`, primary key (enrolment, first day of the month, kind). The job inserts the row (ignoring a conflict) in the same transaction that writes the in-app row, and sends the email after the commit; a second run on the same day, a rerun or a second instance sends nothing new. A student nobody can reach (no account, no email) is skipped **without** a row, so an address added later in the month still gets the last reminder. A mail that cannot be handed over is logged (kind and account id only) and not retried: the row stays (at most once).
- **Batched and isolated:** courses are read 200 at a time, every reminder is its own transaction, one failure never stops the rest. The log has counts only (courses, students without a record, sent, skipped, failed), never a name or an address.

**Who is reached and how.**

| The student | Reached by |
|---|---|
| has a **linked account** (`student.linked_account_id`, active) | an in-app notification (type `DUES_REMINDER`, always written) **plus** an email to the account's own address when its `EMAIL` switch for `DUES_REMINDER` is on (default on), in the account's language (TR or EN) |
| no account, **under 18** (by `birthDate`) | email only: `guardianEmail`, else `studentEmail` |
| no account, 18 or older | email only: `studentEmail`, else `guardianEmail` |
| no account and no address, or a linked account that is disabled | skipped |

**The in-app notification** (`GET /accounts/{accountId}/notifications`, doc 20): `type: "DUES_REMINDER"`, `payload`: `{kind: "FIRST" | "LAST", courseId, courseName, providerId, providerName, periodStart (first day of the month, ISO), startDay, endDay (as the kurum set them), dueDay (the last day of the period in this month, the end day clamped)}`. No student name or id. The inbox builds its own text. Preferences: type `DUES_REMINDER`, channels `PUSH` (stored, waits for the push step) and `EMAIL`, both on by default (doc 20).

**The email** (plain text, subject `Aidat hatırlatması: <Kurs>`, English `Dues reminder: <Course>`; no student name):

- `FIRST`: "\"<Kurs>\" için bu ayın aidatı her ayın <start>. ile <end>. günü arasında ödenir." (English: "The dues for this month for \"<Course>\" are payable between the 1st and the 5th of each month.") The numbers are written as "1. ile 5. günü" on purpose: the Turkish suffix of a number (5'i, 3'ü, 6'sı ...) depends on the last number and is easy to get wrong.
- `LAST`: "\"<Kurs>\" için bu ayın aidatının son ödeme günü bugün (ayın <dueDay>. günü)." (English: "Today (the 5th) is the last day to pay this month's dues for \"<Course>\".")
- Then the kurum name and, for an account holder, that a reminder can be ignored when the payment was made and that the reminders can be switched off in the notification settings. For an address **without an account** the mail is **Turkish only**, says it is sent "because the kurum <name> keeps the student's aidat on Kursbul" and that the kurum must be contacted to stop it.

**Decisions (owner, 2026-12-12).** A student added by the kurum without an account is reached by the email the kurum entered. A reminder that reaches someone who paid in cash but was not marked is accepted: it is the kurum's job to keep the records right. Not built: push (waits for the push step), an unsubscribe link for the no-account mails (the kurum is the contact), a reminder for any billing period but MONTHLY, a per-student switch.

**Tests.** `DuesReminderApiTest` (get, set, change, off, validation, monthly-only, cleared on a billing change, the list answer, access, the log, no version change), `DuesReminderJobTest` (FIRST and LAST days, other days nothing, idempotent reruns, paid and cancelled records, clamping in February and a leap year, start equal to end, minor and adult addresses with fallbacks, no address, linked accounts with in-app and email in TR and EN and a switched-off preference, the payload, a failing mail, passive / ended / not yet started / first period ahead, not monthly or free or archived or inactive provider), `DuesReminderPlanGateTest` (enforcement on: free period and PRO send, STARTER reads only and the job sends nothing), `DuesReminderRulesTest`.

## 18. Payment dates of a one-time course (2026-12-27)

> V40, owner request 2026-12-27. Nothing is charged and no message is sent; the dates only say when the fee is expected.

For a **ONE_TIME** course with a fee the kurum can set the days in which the fee is expected, for example 1 to 15 December. Access and gating as in section 17 (`GET` never gated, `PUT` and `DELETE` need `DUES`).

| Route | Answer |
|---|---|
| `GET /api/v1/providers/{providerId}/courses/{courseId}/dues/payment-window` | 200 `{"enabled": true, "startDate": "2026-12-01", "endDate": "2026-12-15"}`, or `enabled: false` with nulls |
| `PUT .../dues/payment-window` `{"startDate": "2026-12-01", "endDate": "2026-12-15"}` | 200 the same shape. 400 `DUES_WINDOW_ONE_TIME_ONLY` for a free or not one-time course; 400 `VALIDATION_FAILED` for a missing date, start after end, a date before 2000 or more than two years ahead |
| `DELETE .../dues/payment-window` | 204 (also when none were set) |

`GET .../dues/students` (section 8c) has the same object as `paymentWindow`. Before the first day the student is not `overdue`; from the first day to the last one `overdue`; after the last day also `late` (section 8a), and a payment made after it is `paidLate` (section 8b). Without dates a student is unpaid from the start of the enrolment and never late. The dates are those of the **course**: a student who joins after the last day is late at once. Setting them does not change the course `version`; a change of the billing period or a free course clears them. Activity log: `DUES_WINDOW_SET` (the dates), `DUES_WINDOW_CLEARED` (`TURNED_OFF` or `BILLING_CHANGED`).
