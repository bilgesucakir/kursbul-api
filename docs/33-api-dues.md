# 33: Dues, Aidat takibi (club management step M4)

> Built 2026-12-07 on `feature/aidat-m4` (V33). Plan and owner decisions: [doc 29](29-club-management-plan.md) (section 4, Q-C, Q-H, Q-K, Q-R, Q-S). Data: [doc 12](12-data-model.md) (`dues_payment`, `course_enrolment.personal_amount`). Students and enrolments: [doc 30](30-api-students.md). Join accept: [doc 31](31-api-course-joins.md). Excel exports in general: [doc 24](24-api-exports.md). Code: `controller/dues`, `service/dues` (+ `impl`), `dto/dues`, `entity/dues`, `repository/dues`, `mapper/dues`, `util/dues/DuesRules`.

**Kursbul only records.** An **aidat record** says "this student paid this period of this course, this amount, on this day". Nothing is charged, nothing is a debt, there are no automatic records, no part payments and no pro-rata, and there are no payment links. A period counts as paid when a record that is not cancelled exists. Wording in the API and the files is **kayıt** (record); never "makbuz", "fatura" or "receipt".

## 1. Period key (how a period is identified)

The period follows the **billing period of the course** (`course.billing_period`, doc 02). A **free course has no aidat**: every dues route that needs a period answers 400 `DUES_COURSE_FREE`. The record keeps a **snapshot** of the billing period it was made with (`billing_period`), so a later change of the course does not touch old records.

| Billing period | `period` in the request | Stored `period_start` | `periodEnd` in answers | Unique per student and course |
|---|---|---|---|---|
| `MONTHLY` | any date of the month (required) | first day of that month | last day of the month | the month |
| `YEARLY` | any date of the first month of the 12 months (optional, see below) | first day of that month | start + 12 months - 1 day | the 12 months (overlapping years are refused) |
| `PER_TERM` | the start date the kurum picks (required), plus an optional `periodLabel` (at most 60 characters, for example "Güz dönemi") | that date | same date | that date |
| `PER_SESSION` | the lesson date (required) | that date | same date | that date |
| `ONE_TIME` | none (a given value is ignored) | fixed `2000-01-01` in the database, **null in the API** | null | the student and course |

- **YEARLY default:** without `period` the month of the enrolment's **first aidat period** is used, else the month of the **enrolment start**. After that the year follows every 12 months from that month (a student that started in March has March to February).
- `period` before 2000 or more than **24 months** after today is 400 `DUES_PERIOD_INVALID`; a missing required period is 400 `DUES_PERIOD_REQUIRED`. `periodLabel` is only kept for `PER_TERM` and is trimmed.
- The database has a unique partial index `(student_id, course_id, billing_period, period_start) where status = 'RECORDED'`: a **cancelled** record leaves the index, so its period can be recorded again. For `YEARLY` the service also refuses an overlap with another recorded year (a row lock on the course makes two parallel requests safe).

## 2. Endpoints

Course routes are under `/api/v1/providers/{providerId}/courses/{courseId}/dues`; there is no `/me` URL anywhere. Who: **OWNER and STAFF of that provider** (`@access.isProviderMember`); an admin and every other account get 403 `FORBIDDEN`, also for ids that do not exist. A course that is not the provider's is 404 `COURSE_NOT_FOUND`; a record of another course or provider is 404 `DUES_NOT_FOUND`; a student of another kurum is 404 `STUDENT_NOT_FOUND` on the history route.

| Route | Answer |
|---|---|
| `GET /?period=` | 200 `{courseId, billingPeriod, priceAmount, currency, reference, records[], notRecorded[], recordedCount, recordedTotal}`: the records of the course for the period that holds `period` (default today; `reference` is the period start) and the students with no record (section 4). A `ONE_TIME` course ignores `period`. `recordedCount` and `recordedTotal` leave cancelled records out |
| `POST /` `{studentId, period?, periodLabel?, amount?, paidOn?, note?}` | 201 one record (below) |
| `POST /bulk` `{studentIds[1..200], period?, periodLabel?, paidOn?, note?}` | 200 `{records[], skipped[{studentId, firstName, lastName, reason}]}` (section 5) |
| `POST /multi-period` `{studentId, periods[1..36], amount?, paidOn?, note?}` | 201 an array of records, oldest period first (section 6) |
| `GET /{duesId}` | 200 one record, also a cancelled one |
| `PUT /{duesId}` `{version, amount, paidOn, note?}` | 200 the corrected record (section 7) |
| `POST /{duesId}/cancel` `{version, reason}` | 200 the cancelled record (section 7) |
| `GET /export?from=&to=&acknowledgeKvkk=true` | 200 `.xlsx` of the course (section 9) |
| `GET /api/v1/providers/{providerId}/students/{studentId}/dues?page=&size=` | 200 page `{items[], page, size, totalElements, ...}`: the student's records across all courses of the kurum, cancelled ones too, newest period first |
| `GET /api/v1/providers/{providerId}/dues/totals?from=&to=&courseId=` | 200 `{from, to, currency, rows[{billingPeriod, periodStart, count, total}], totalCount, totalAmount}` (section 8) |
| `GET /api/v1/providers/{providerId}/dues/export?from=&to=&acknowledgeKvkk=true` | 200 `.xlsx`, all courses (section 9) |

A **record** answer: `id, courseId, courseName, studentId, firstName, lastName, version, billingPeriod, periodStart, periodEnd, periodLabel, amount, prefillAmount, differentAmountEntered, paidOn, note, status (RECORDED | CANCELLED), cancelReason, cancelledAt, cancelledByName, recordedByName, updatedByName, createdAt, updatedAt`. The `*ByName` fields are the manager's first and last name, or null when that account has been deleted. A **not recorded** row: `studentId, firstName, lastName, passive, enrolmentId, periodStart, periodEnd, prefillAmount, personalAmount`.

## 3. Amount, pre-fill and the flag

- **Pre-fill (Q-R)** = the enrolment's `personalAmount`, else the course's **regular price** (`priceAmount`). **Never the İndirim** (the discounted price): a discount is a marketing price, it is only kept for a student through `keepDiscountedPrice` (section 10).
- `amount` is optional on record and multi-period (default = the pre-fill). Above 0, at most 1 000 000, at most 2 decimals (400 `VALIDATION_FAILED`). The record stores both `amount` and the `prefillAmount` that was in force when it was made.
- **`differentAmountEntered` is computed by the server** (`amount` differs from `prefillAmount` by value, `80.0` equals `80.00`). The client cannot send it, nor `status`, `prefillAmount`, `billingPeriod` or any other unknown field (400 `INVALID_REQUEST`). A correction recomputes it against the stored pre-fill.
- `paidOn` defaults to today (Turkish day); not before 2000 and not after today (400 `DUES_PAID_ON_INVALID`). `note`: optional, trimmed, at most 500 characters, a blank note is none. The note is the kurum's own text (the UI should say no health details, doc 29 Q-F).
- **Who may be recorded:** the student must have an enrolment in the course **that covers the period** (start date on or before the end of the period, end date empty or on or after the start of the period). Otherwise 400 `STUDENT_NOT_ENROLLED`, with the same answer for a student of another kurum or an unknown id. A passive student may be recorded.
- A record that exists for the student, course and period is 409 `DUES_ALREADY_RECORDED` (also a yearly overlap).

## 4. "Not recorded" (computed, never stored)

`GET /` returns, for the chosen period, every student for whom all of these hold, sorted by name (first name, then last name, Turkish letters folded):

1. an enrolment of the course **covers** the period (the same rule as in section 3; for `PER_SESSION` the lesson date, for `ONE_TIME` an enrolment that is open now);
2. the period is **on or after the enrolment's first aidat period** (`first_dues_period_start`, doc 30; empty = the month of the enrolment start);
3. there is **no record that is not cancelled** for it (a cancelled one does not count).

A `YEARLY` course has a per-student window: it starts at the student's own first month and repeats every 12 months, so students that started in different months are asked for their own year. Nothing is written for "not recorded"; no debt, no reminder and no automatic record exists (Q-C).

## 5. Bulk: "seçilenler ödedi"

One period for many students of **one course** (at most 200). Each student gets **its own pre-fill** (personal amount or regular price); there is no shared amount. `period` follows section 1 (for `YEARLY` without `period` each student's own first month is used). A student with a record for that period is **skipped and listed** in `skipped` with `reason: "ALREADY_RECORDED"` (decision: skip, not fail, so a second click of the button is harmless). A student that is not enrolled for the period fails the **whole request** (400 `STUDENT_NOT_ENROLLED`) and nothing is saved; a student listed twice is 400 `DUES_DUPLICATE_STUDENT`. Records are in the order of the request.

## 6. Several periods of one student

`POST /multi-period` records the given `periods` (each normalised as in section 1) for one student in one request: **all or nothing**, one record per period, a shared `paidOn` and `note`, and **per period its own pre-fill**; an optional `amount` is used for every period. The same period twice (after normalising, or two overlapping yearly periods) is 400 `DUES_DUPLICATE_PERIOD`; a period that already has a record is 409 `DUES_ALREADY_RECORDED`; a period outside the enrolment is 400 `STUDENT_NOT_ENROLLED`. At most 36 periods. A `ONE_TIME` course has no periods: 400 `DUES_PERIOD_INVALID`.

## 7. Correct and cancel

- **Correct** (`PUT`): `amount`, `paidOn` and `note` can change (a missing note clears it). The period, student and course cannot. Needs the `version` that was read (409 `STALE_VERSION`). Logged. A cancelled record cannot be corrected (409 `DUES_CANCELLED`).
- **Cancel** (`POST .../cancel`): `reason` is **required** (not blank, at most 500 characters), with the `version`. The record stays and stays visible with `status: CANCELLED`, `cancelReason`, `cancelledAt` and `cancelledByName`. It is **not counted as paid** (not in `recordedCount`, `recordedTotal`, the totals or the paid-period logic), the student is "not recorded" again, and the period can be **recorded again** as a new record. A second cancel is 409 `DUES_CANCELLED`.
- A record is never deleted by the kurum. It goes only with its student, course or provider (section 12).

## 8. Totals

`GET /dues/totals?from=&to=&courseId=` counts and sums the records **by the day they were paid** (`paidOn`), both ends included, **cancelled ones excluded**, grouped by billing period and period start (ordered by period, oldest first; `periodStart` is null for `ONE_TIME`). `from` defaults to 1 January of the current year, `to` to today. The range may be at most 1830 days and not before 2000 (400 `INVALID_PERIOD`). `courseId` limits it to one course (404 `COURSE_NOT_FOUND` for a foreign one). `currency` is `TRY`. It is a read: open after a downgrade.

## 9. Excel export (doc 24 style)

`GET /providers/{providerId}/dues/export` (all courses) and `GET /providers/{providerId}/courses/{courseId}/dues/export`, both with `?from=2026-11-01&to=2026-11-30&acknowledgeKvkk=true`. The records **paid in the range** (by `paidOn`), by payment date, then period, then name.

- `from` required, `to` optional (default `from`), **at most 366 days** both ends included, `from` not before 2000: otherwise 400 `EXPORT_RANGE_INVALID`. More than 50 000 rows: 400 `EXPORT_TOO_LARGE`.
- **`acknowledgeKvkk=true` is required** (400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`): the file has names and the kurum's notes. The check runs before anything is read and logged.
- Sheet **`Aidat`**, columns `Dönem` ("Ekim 2026"; yearly "Mart 2026 - Şubat 2027"; a term "Güz dönemi (14.09.2026)"; a lesson date `dd.mm.yyyy`; "Tek seferlik" for `ONE_TIME`), `Öğrenci` (`First Last`), `Kurs`, `Tutar` (a number cell), `Farklı tutar` (`Evet` / `Hayır`), `Ödeme tarihi` (`dd.mm.yyyy`), `Not`, `Durum` (`Kayıtlı` / `İptal edildi`), and a last column `İptal nedeni` for cancelled rows. Cancelled records are in the file, marked, and **not counted** in the `Bilgi` total. Sheet **`Bilgi`**: the KVKK warning, the scope ("Tüm kurslar" or the course name), the range, the date, the record count and the total of the records that are not cancelled.
- File name `kursbul-aidat-<from>[-<to>].xlsx`, or `kursbul-<course-slug>-aidat-<from>[-<to>].xlsx` for one course (ASCII, no student data); `Content-Type` the xlsx type, `Content-Disposition: attachment`, `Cache-Control: no-store`.
- **Formula injection:** every text is a string cell and a text starting with `=`, `+`, `-`, `@`, tab, CR or LF gets a leading apostrophe (same `XlsxSheet` / `SafeText` as doc 24). Rate limit: the shared 30 exports an hour per account. Plan: `EXPORT_EXCEL`, not `DUES`.

## 10. Personal amount and `keepDiscountedPrice`

- **`course_enrolment.personal_amount`**: optional, above 0, at most 1 000 000, 2 decimals (V33 check). `null` = follow the course's regular price. Set or removed through the **existing enrolment edit** `PUT /providers/{providerId}/students/{studentId}/enrolments/{enrolmentId}` (doc 30) with `{startDate, firstDuesPeriodStart?, personalAmount?}`: like the first aidat period it is a **full replace**, so a request without `personalAmount` removes it. OWNER and STAFF. On a **free** course it is 400 `PERSONAL_AMOUNT_ON_FREE_COURSE`. A change is logged in `STUDENT_ENROLMENT_UPDATED` as the field name `personalAmount` (never the value). Enrolment answers carry `personalAmount`.
- **`keepDiscountedPrice: true`** on manual enrol (`POST .../students/{studentId}/enrolments` and `courseIds`-style creation is unchanged) and on **join accept** (`POST /providers/{providerId}/course-joins/{joinId}/accept` with `{studentId?, keepDiscountedPrice?}`, doc 31): the **active discounted price** of the course (percent or amount discount, not ended, doc 02) is stored as the enrolment's `personalAmount` ("this student keeps the İndirim price"). **Decision (docs were silent): with no active discount the request is refused with 409 `NO_ACTIVE_DISCOUNT`** and nothing is saved (a join stays pending), instead of silently storing the regular price. A free course has no discount, so it is the same 409. The log detail is `keptDiscountedPrice: true`. Without the flag a discount is never stored.

## 11. Plan gate and logging

Entitlement **`DUES`** (V33): on for `PRO`, `FREE_PERIOD`, `DEFAULT`; off for `STARTER` ([doc 27](27-api-membership.md)). With `kursbul.membership.enforce` on, **record, bulk, multi-period, correct and cancel** need it: 403 `PLAN_FEATURE_NOT_INCLUDED`. **Reads are never gated** (course list, one record, student history, totals), and the **export is a read** gated by `EXPORT_EXCEL` only, so a downgraded kurum still reads and downloads its records (doc 29 Q-I). Setting `personalAmount` or `keepDiscountedPrice` is part of the enrolment edit and follows the student-management gate (doc 30).

Activity log (doc 11), target `DUES_PAYMENT` (the record id): `DUES_RECORDED {courseId, studentId, billingPeriod, periodStart, differentAmountEntered, via}` (`via` is `SINGLE`, `BULK` or `MULTI`), `DUES_CORRECTED {courseId, studentId, billingPeriod, periodStart, fields[], amountFrom, amountTo, paidOnFrom, paidOnTo, differentAmountEntered}`, `DUES_CANCELLED {courseId, studentId, billingPeriod, periodStart, amount}` and `EXPORT_DUES` (`{from, to, rowCount}`, target `COURSE` or the provider). **Never a name, a note or the cancel reason.**

## 12. Privacy (KVKK, doc 07)

- Deleting a **student**, a **course** or a **provider** deletes the records (database cascades). The student delete log says how many (`duesRecords`). Deleting an **account** sets `recorded_by`, `updated_by` and `cancelled_by` to null.
- **Download my data** ([doc 17](17-api-users.md)): each `linkedStudents` entry has a `dues` list with `id, courseId, courseName, billingPeriod, periodStart (null for ONE_TIME), periodLabel, amount, differentAmountEntered, paidOn, status`. The kurum's **`note` and the cancel reason are not included** (the same rule as the attendance note and the student note).
- No payment data of any kind is held: no card, no account number.

## 13. Error codes

| Status | Code |
|---|---|
| 400 | `DUES_COURSE_FREE`, `DUES_PERIOD_REQUIRED`, `DUES_PERIOD_INVALID`, `DUES_PAID_ON_INVALID`, `DUES_DUPLICATE_STUDENT`, `DUES_DUPLICATE_PERIOD`, `STUDENT_NOT_ENROLLED`, `PERSONAL_AMOUNT_ON_FREE_COURSE`, `INVALID_PERIOD` (totals range), `EXPORT_RANGE_INVALID`, `EXPORT_TOO_LARGE`, `KVKK_ACKNOWLEDGEMENT_REQUIRED`, `VALIDATION_FAILED` (amount, note, reason, list sizes, version), `INVALID_REQUEST` (unknown field) |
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
- Not built: the veli side (a linked account reading its student's dues; the data is only in "download my data" for now), push notifications for dues (M7), payment links, debts and reminders (Q-C), a "paid until" badge on the student list.

## 16. Tests

`DuesApiTest` (pre-fill with and without a personal amount and with an active İndirim, the server-side flag, unknown fields refused, amount and date checks, the period key of every billing period, enrolment cover and foreign students, duplicates, cancel and record again, a billing change, "not recorded" with first period and start and end dates for every billing period, bulk with skipped students, multiple periods, corrections with stale version and the log without notes, free courses, the personal amount edit and its log, keepDiscountedPrice on manual enrol (percent, amount, none, expired), history, totals without cancelled records, STAFF allowed and outsiders and admins 403 and foreign ids 404, cascades of student, course and provider, "download my data", the Excel file: header, rows, apostrophe, number cells, `Evet`/`Hayır`, `Kayıtlı`/`İptal edildi`, total, file names, KVKK flag and range errors), `DuesPlanGateTest` (free period and PRO write; after a downgrade reads and export work and every write is 403), `CourseJoinKeepDiscountTest` (join accept with the flag, without it, and without an active discount), `IdorMatrixTest` (dues routes: foreign provider id 403, foreign course, record or student 404, STAFF reads and anonymous 401), `MigrationsTest` (33 migrations).
