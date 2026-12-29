# 24. API: provider exports (Excel and PDF)

Status: built (branch `feature/exports`, API step 9c). Requirements: [10-provider-stats-and-reports.md](10-provider-stats-and-reports.md) sections 2 and 3, [07-privacy-kvkk.md](07-privacy-kvkk.md), [11-activity-log.md](11-activity-log.md). The numbers come from the stats services of [doc 22](22-api-stats-and-activity.md); the application fields are in [doc 19](19-api-applications.md). **The downloads need no migration** (all exports are synchronous, so the `export_job` table is not used). The monthly emailed summary (section 7) adds **V18**.

All routes need a logged-in account that is **OWNER or STAFF of the provider** in the path (`@access.isProviderMember`). Another provider's manager and an admin get 403, no token 401. No `/me`. The answer is the file itself (synchronous download), not JSON:

- `Content-Type`: `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` or `application/pdf`.
- `Content-Disposition: attachment; filename="..."`, an **ASCII-only** name (Turkish letters folded, anything else dropped, at most 40 characters of the course name). CORS exposes `Content-Disposition`, so the web app can read the name.
- `Cache-Control: no-store`.
- Errors are the usual JSON bodies (`{code, message}`).

## Endpoints

| Endpoint | File name | Logged as |
|---|---|---|
| `GET /api/v1/providers/{providerId}/courses/{courseId}/exports/applicants.xlsx?statuses=&acknowledgeKvkk=true` | `basvurular-<course-slug>-<day>.xlsx` | `EXPORT_APPLICANTS`, target COURSE |
| `GET /api/v1/providers/{providerId}/courses/{courseId}/attendance/export?from=&to=&acknowledgeKvkk=true` | `yoklama-<course-slug>-<day>.xlsx` | `EXPORT_ATTENDANCE`, target COURSE (see section 10, [doc 32](32-api-attendance.md)) |
| `GET /api/v1/providers/{providerId}/attendance/export?courseId=&from=&to=&acknowledgeKvkk=true` | `yoklama-<day>.xlsx` (with `courseId`: `yoklama-<course-slug>-<day>.xlsx`) | `EXPORT_ATTENDANCE`, target PROVIDER (COURSE with `courseId`) (see section 10, [doc 32](32-api-attendance.md)) |
| `GET /api/v1/providers/{providerId}/dues/export?from=&to=&acknowledgeKvkk=true` and `GET /api/v1/providers/{providerId}/courses/{courseId}/dues/export?...` | `aidat-<day>.xlsx`, `aidat-<course-slug>-<day>.xlsx` | `EXPORT_DUES`, target provider or COURSE (see section 11, [doc 33](33-api-dues.md)) |
| `GET /api/v1/providers/{providerId}/equipment/export?acknowledgeKvkk=true` | `malzeme-<day>.xlsx` | `EXPORT_EQUIPMENT`, target provider (see section 12) |
| `GET /api/v1/providers/{providerId}/exports/stats.xlsx?from=&to=` | `istatistikler-<day>.xlsx` | `EXPORT_STATS`, target PROVIDER |
| `GET /api/v1/providers/{providerId}/exports/summary.pdf?from=&to=` | `kursbul-ozet-rapor-<from>-<to>.pdf` | `EXPORT_SUMMARY`, target PROVIDER |

`<day>` is the day of the download as day-month-year (`26-12-2026`), so a kurum sees which file was downloaded when (owner 2026-12-26). The range of the data is in the file, under the title.

`from` / `to` are the same as for the stats (inclusive local days, default the last 30 days, at most 400 days; 400 `INVALID_PERIOD` / `PERIOD_TOO_LONG`). A course that is not the provider's (or does not exist) is **404 `COURSE_NOT_FOUND`**, with the same body for both.

## 1. Applicant list (Excel)

- **`acknowledgeKvkk=true` is required.** The web app shows the warning (the provider becomes the data controller of the file under KVKK) and sends the flag. Missing or false: **400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`**, nothing is read, nothing is logged.
- `statuses`: comma separated `ApplicationStatus` values; default every status (except `COURSE_DELETED`, which a live course never has). An unknown value is 400.
- Sheets: `Başvurular`, `Özet`, `Bilgi` (section 4a).
- Rows: the applications of the course, newest first. The sheet "Başvurular" has Turkish headers: `Ad Soyad`, `Yaş` (`Yaş / Sınıf` for Eğitim: the grade as "8. sınıf", "Üniversite" for 13), `Cinsiyet` (**sports courses only**), `Başvuran` (Kendisi / Çocuğu / Diğer), `Veli / vasi adı soyadı`, `Veli / vasi telefonu` (only when the applicant is under 18 and has a guardian), `Başvuranın telefonu`, `Durum`, `Başvuru tarihi`, `Kabul tarihi` (real date cells), `Başvuru ayı`, `Kabule kadar (gün)`. The age is the age today.
- **No account email or account id** is read or written: the rows come from the application only.
- **Health data is never exported** (owner decision 2026-12-06). There are no `Boy (cm)`, `Kilo (kg)`, `Destek ihtiyacı` or `Destek ihtiyacı açıklaması` columns, and the support-needs text is not decrypted here. The old `includeHealth` parameter is gone; a client that still sends it is ignored, with no error.
- The sheet "Bilgi" repeats the KVKK warning in the file, names the course, the date and the row count, and says: "Sağlık bilgileri (boy, kilo, özel destek ihtiyacı) dışa aktarılmaz." (no person is named).
- Limits: the whole list is built in memory (one course only), no row cap yet.

### Spreadsheet (formula) injection

Text from users (names, guardian names, support needs, the course name) is only ever written as a **string cell**, never as or inside a formula. Formulas exist only on `Özet` and the hidden sheet `Hesap`, and `XlsxFormula` builds them from cell addresses and numbers alone. On top of that, a text that starts with `=`, `+`, `-`, `@`, a tab, CR or LF gets a leading apostrophe (`'=HYPERLINK(...)`), so it stays harmless even after "save as CSV". Phone numbers (digits with an optional leading `+`) are the one exception and keep their `+`. Tests check the cell type, the apostrophe, and that every formula in the file matches the short list of our own (`WorkbookAssertions`).

## 2. Stats workbook (Excel)

Calls the same services as `GET .../stats/...` and writes what they return, so the numbers are the same. Sheets:

| Sheet | Content |
|---|---|
| `Özet` | the five totals, the steps from seen to accepted against the previous period, a row per course, a chart (section 4a) |
| `Kurslar` | a row per course (capacity, students, fill rate, the steps, rates, waiting, left / removed, rank) and a `Toplam` row |
| `Aylar` | the steps, the two rates, left and removed per month, with a chart |
| `Red nedenleri` | the rejection reasons |
| `Yanıt ve deneme` | response time and tryouts |
| `Kimler başvuruyor` | age bands, grades (Eğitim), gender (sports), support-needs count: the **same minimum group size 5** as the JSON: a hidden count is the text **`<5`**, small ranges are merged (doc 22 section 3) |

Overview, funnel and application numbers are not suppressed (as in the JSON stats: the provider sees its own applications anyway). No personal data. The demand insights are in the PDF, not in the workbook. `Kabul oranı` is accepted / (accepted + rejected), as on the İstatistikler page. The last sheet is `Bilgi`.

## 3. Summary report (PDF)

Pages: a title page (provider name, period, date) and then: the funnel (this period, the previous period, rate to page views, a bar per step drawn with plain rectangles), applications and acceptance (statuses, acceptance rate, average first response time, a table per course), rejection reasons, retention by month, demand highlights (top branches, unmet demand, searches per weekday, disability-filter searches; hidden counts are `<5`) and the price context (own price against the district average, "yetersiz veri" when fewer than 5 comparable courses).

- **Turkish text**: the built-in Helvetica with the `Cp1254` (Windows-1254, Turkish) encoding, not embedded. No font file is downloaded or shipped. The test extracts the text and finds ş ğ ı İ ç ö ü.
- **No personal data**: the generator only receives the aggregate stats responses (funnel, applications, demand); it has no repository, entity or encryption bean (a test checks the fields of `SummaryReportService`). The text and the bytes of the PDF are searched for seeded names, emails and phones in the test. It is therefore safe to share with a board, a sponsor or a municipality, and would be safe to email.
- No chart library: only tables and bars.

## 4. Rules shared by all three

- **Rate limit**: one budget for all exports of an account, **30 an hour** (`kursbul.rate-limit.exports-per-account-per-hour`, in memory like the other limits; the test profile raises it). The 429 body is the usual `TOO_MANY_REQUESTS` with `Retry-After`. Refused requests (403, 404, 400 before the limiter: missing KVKK flag, bad period) do not use the budget.
- **Activity log** (doc 11): `EXPORT_APPLICANTS` (target COURSE, details `rowCount`, `statuses`), `EXPORT_STATS` and `EXPORT_SUMMARY` (target PROVIDER, details `from`, `to`). Written in the same transaction, only after the file was built; **never a value from the file**. Owners see all of them in the history (doc 22); STAFF see the COURSE entry (staff history is course and application targets only), not the provider ones.
- **Plan gating**: `StatsEntitlements.requireStats(providerId, StatsFeature.EXPORTS)` is called first by each export (always allows now, like the stats). One place to plug the plan check in.
- Deleted accounts: their applications are gone from the database, so they are gone from later exports (doc 07).

## 4a. The look of the Excel files (owner 2026-12-26)

All five files share one design (`util/export`: `XlsxBook`, `XlsxSummary`, `XlsxSheet`, `XlsxStyles`, `XlsxChart`, `XlsxCalc`, `XlsxFormula`).

- **The lists come first** and the file opens on them (owner, 2026-12-27; `XlsxBook.tablesFirst()`). Every column of a list has a filter button (`XlsxSheet.finish()`: a sheet AutoFilter). A list is **not** an Excel table and has no conditional formatting: on the owner's test the one sheet that had them (`Stok`) opened blank, while the plain ones did not (2026-12-29). The thin lines are cell borders. A list without rows says "Kayıt yok." under its headings.
- **Charts and bars only in the İstatistikler file**, where `Özet` stays first.
- **`Özet`** follows the lists: a navy title band (kurum, course, range), a row of totals and small tables.
- **Yellow boxes** choose a course or a month; the totals and tables of the sheet follow. They read the hidden sheet `Hesap`, which holds sums per course and month and never a person. A box with fewer than two choices is left out. The values are also stored in the file, so a phone preview shows them without calculating.
- **List sheets**: a navy heading row that stays in place, real dates and amounts, a total row where one makes sense. Red marks what needs a look (attendance under 70 %, a month without an aidat record, a late return).
- **`Bilgi` comes last**: the range, the row count and the KVKK warning.

| File | Sheets |
|---|---|
| Yoklama | `Öğrenciler` (rate per student), `Çizelge` (student by day, to print), `Yoklama`, `Özet`, `Bilgi` |
| Aidat | `Aidat` (one row per payment, with `Ödeme durumu` (`Zamanında` / `Geç`, empty when not known)), `Öğrenci ve ay` (who paid which month; monthly courses only), `Özet`, `Bilgi` |
| Malzeme | `Kimde ne var`, `Stok`, `Geciken iadeler`, `Özet`, `Bilgi`; `Stok` comes first while no student holds anything |
| Başvurular | `Başvurular`, `Özet`, `Bilgi` |
| İstatistikler | section 2 |

## 5. Dependencies

Both are pinned and were checked on OSV.dev on 2026-12-04 (no known advisories for these versions).

| Library | Version | Use |
|---|---|---|
| `org.apache.poi:poi-ooxml` | 6.0.0 | writing `.xlsx` only; the API never parses an uploaded spreadsheet |
| `com.github.librepdf:openpdf` | 3.0.7 | writing the PDF only; no signing, no HTML / XML parsing, no BouncyCastle needed. Packages are `org.openpdf.*` (3.x renamed `com.lowagie.*`) |

New transitive artifacts (all from POI): `org.apache.poi:poi`, `poi-ooxml-lite` (6.0.0), `org.apache.xmlbeans:xmlbeans` 5.4.1, `org.apache.commons:commons-math3` 3.6.1, `commons-collections4` 4.6.0, `commons-io` 2.22.0 (was a test-only 2.20.0), `com.zaxxer:SparseBitSet` 1.3, `com.github.virtuald:curvesapi` 1.08; `commons-compress` 1.28.0, `commons-codec` 1.21.0 and `commons-lang3` 3.20.0 move from test to compile scope (same versions); `log4j-api` 2.25.5 was already there. OpenPDF 3.0.7 has no dependencies.

## 6. Decisions made where the docs were silent

- Synchronous downloads only; the `export_job` table is unused (no background exports). The emailed summary has its own small table (section 7).
- The applicant list default is every status; `statuses` narrows it.
- Gender is a column for sports only (doc 10: gender is meaningful for sports).
- The age is "now", not the age at application.
- One shared rate limit for the three exports, 30 an hour.
- The workbook is built with POI's in-memory `XSSFWorkbook`, not the streaming `SXSSFWorkbook`: the streaming one writes temporary files with personal data to disk.
- Column widths are computed from the text, because POI's auto-size needs AWT fonts that a server may not have.

## 7. Monthly emailed summary (built, V18)

The summary PDF of the **previous calendar month** is emailed to each provider's owners on the 1st of the month (doc 10 section 2, item 4). Code: `MonthlySummaryJob` (schedule), `MonthlySummaryService` (who is due), `MonthlySummarySender` (one provider, one transaction), and `SummaryReportService.summaryForJob` (the same PDF as the download, without a caller, rate limit or `EXPORT_SUMMARY` entry).

- **Setting**: `provider.monthly_summary_email boolean not null default true` (V18). **On by default** (the owner wants it). It is `monthlySummaryEmail` in `ProviderResponse` (members and admins see it) and an **optional** boolean in `ProviderRequest`: left out (null) on update it keeps the current value (the update is otherwise a full replace, but old clients must not switch the report back on by accident); on create it defaults to true. Edited with the normal provider update, so **OWNER or ADMIN only** (STAFF get 403 `OWNER_ONLY`, like every provider setting). The change is logged as the field name `monthlySummaryEmail` in `PROVIDER_UPDATED`.
- **Recipients: the OWNER accounts** of the provider whose account is `ACTIVE` (not suspended) and whose email is **verified**. Staff do not get it. **Not the provider's public contact email** (`provider.email`): that address is public, may be a shared inbox or belong to someone who is not a manager, and is not tied to an account that can switch the mail off or be suspended; the owner accounts are verified people who can read the provider's stats anyway. Each owner gets one mail (an individual provider has one).
- **Who is due**: `provider.active`, the setting on, at least one course that is `PUBLISHED` or `ARCHIVED`, no row yet in `monthly_summary_sent` for the month, and at least one recipient. Inactive providers (admin switch, Q62) are skipped.
- **Schedule**: `kursbul.stats.monthly-summary-cron`, default `0 0 6 1 * *` (06:00 on the 1st, Europe/Istanbul). Runs only when `kursbul.stats.jobs-enabled=true` (the same switch as the nightly job: off by default and in tests, on in prod). Tests call `MonthlySummaryService.run(month)` directly.
- **Period**: the whole previous calendar month, `from` the 1st `to` the last day, in Istanbul time (`StatsDays`), so the report of November is sent on 1 December.
- **Idempotent**: table `monthly_summary_sent(provider_id, month, sent_at)`, primary key `(provider_id, month)`, `month` is the first day of the reported month, cascade on provider delete. (`export_job` was not reused: it describes a file a person requested, with a requester and a storage key.) The row is claimed with `insert ... on conflict do nothing` in the provider's transaction, so a rerun, or a second instance, sends nothing twice; if no owner could be mailed the exception rolls the claim back and the next run tries again. If a provider has two owners and only one mail fails, the provider counts as sent (the failed owner does not get a retry, so the other owner is never mailed twice).
- **Failures**: one provider per transaction; an exception is caught per provider and logged with **the provider id and the exception class only** (never the address, the message or the PDF). The other providers are still sent.
- **Email** (`EmailSender.sendMonthlySummary(MonthlySummaryEmail)`, added to the interface; the other methods are unchanged): subject `Kursbul aylık özetiniz: Kasım 2026`, a short Turkish text with English below (like the other templates), the PDF attached (`kursbul-ozet-rapor-<from>-<to>.pdf`, `application/pdf`), and a line on how to switch it off (provider settings, "Aylık özet e-postası"). The text holds no provider name, number or person. `SmtpEmailSender` builds a multipart `MimeMessage` with `MimeMessageHelper` (no new library: `spring-boot-starter-mail` is already used); `LoggingEmailSender` logs `summary report for provider <id>: <n> bytes`, never content.
- **Plan gating**: the job goes through `StatsEntitlements.requireStats(providerId, StatsFeature.EXPORTS)` (always allows now). When plans are enforced, a provider without the right is skipped by the job like a 403 download.
- **Activity log**: one `MONTHLY_SUMMARY_SENT` per provider and month, actor role `SYSTEM` (no actor account), target PROVIDER, details `{month: "2026-11", recipients: 2}`. Owners see it in the provider history (doc 22); STAFF do not (provider target).
- **Privacy**: the PDF has aggregate numbers only (section 3). The mail never carries an applicant, guardian or account value; the activity entry has no address.

## 8. Not built (and why)

- Background (async) exports through `export_job` for very large lists.
- CSV (decided against in doc 10; Excel only).
- Demand insights as a sheet in the stats workbook (they are in the PDF).

## 9. Tests

`ExportsTest` (headers, rows, Turkish text, dates, health columns off and on, KVKK flag, statuses, formula injection incl. the sheet XML, access matrix incl. STAFF, foreign course 404, activity log without data, stats workbook against the JSON stats incl. `<5`, summary PDF validity, Turkish text and no personal data, the generator's fields), `ExportRateLimitTest` (limit of 3, refused requests not counted, per account), `ExportHelpersTest` (formula guard, file names) $1

`MonthlySummaryTest` (owners only: not staff, suspended, unverified or the public contact email; skips setting off, no course, draft-only and inactive providers; an archived course counts; PDF valid and for the previous month; rerun sends nothing, next month does; one failing provider does not block the others and is retried; the setting is on by default, visible, owner-only to edit, kept when left out; no applicant, guardian or address in mail, PDF or log) and `SmtpMonthlySummaryTest` (multipart message with the PDF attachment, mocked mail sender).

## Membership (step 10, [doc 27](27-api-membership.md))

- The Excel exports need `EXPORT_EXCEL` (STARTER has it, owner decision 2026-12-06) and the summary report (PDF) needs `REPORT_PDF` (STARTER has not). A missing feature is 403 `PLAN_FEATURE_NOT_INCLUDED`, only while `kursbul.membership.enforce` is on.
- The monthly summary email (section 7) skips a provider whose plan has no `REPORT_PDF`.

## 10. Attendance export (club management M3, [doc 32](32-api-attendance.md))

`GET /api/v1/providers/{providerId}/courses/{courseId}/attendance/export?from=&to=&acknowledgeKvkk=true`: the yoklama of one course for a date range (`from` required, `to` default `from`, at most 366 days, 400 `EXPORT_RANGE_INVALID`) as `.xlsx`, the sheets of section 4a; sheet `Yoklama` with `Tarih`, `Saat`, `Öğrenci`, `Durum` (`Geldi` / `Gelmedi`), `Not`, `Ay`, `Gün`, one row per student per yoklama, sorted by date-time then name, and a `Bilgi` sheet. Same rules as the applicant list: OWNER or STAFF, `acknowledgeKvkk=true` required (the file has the names of children and the kurum's notes), string cells and the apostrophe guard against formulas, ASCII file name, `no-store`, the shared 30 exports an hour, plan `EXPORT_EXCEL` (not `ATTENDANCE`: it is a read), an `EXPORT_ATTENDANCE` entry with dates and counts. Turkish only, like the other exports; at most 50 000 rows (400 `EXPORT_TOO_LARGE`).

**Provider-wide (2026-12-10):** `GET /api/v1/providers/{providerId}/attendance/export?courseId=&from=&to=&acknowledgeKvkk=true` is the same file for all courses of the kurum (optional `courseId` narrows it, 404 `COURSE_NOT_FOUND` for a foreign one) with one more column `Kurs` (`Tarih`, `Saat`, `Kurs`, `Öğrenci`, `Durum`, `Not`, `Ay`, `Gün`), sorted by date-time, course, name. Same rules and limits as the course export; the log entry has target PROVIDER.

## 11. Dues export (club management M4, [doc 33](33-api-dues.md))

`GET /api/v1/providers/{providerId}/dues/export?from=&to=&acknowledgeKvkk=true` (all courses) and `GET /api/v1/providers/{providerId}/courses/{courseId}/dues/export?...` (one course): the aidat records **paid in the date range** (`from` required, `to` default `from`, at most 366 days, 400 `EXPORT_RANGE_INVALID`, more than 50 000 rows 400 `EXPORT_TOO_LARGE`) as `.xlsx`, the sheets of section 4a. Sheet `Aidat`: `Dönem`, `Öğrenci`, `Kurs`, `Tutar` (number), `Farklı tutar` (`Evet` / `Hayır`), `Ödeme tarihi`, `Not`, `Durum` (`Kayıtlı` / `İptal edildi`), `İptal nedeni`; cancelled records are marked and not counted in the total of sheet `Bilgi`. `acknowledgeKvkk=true` is required (400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`), the same formula guard (leading apostrophe) and rate limit as the other exports, plan `EXPORT_EXCEL` (not `DUES`). Log: `EXPORT_DUES` with `{from, to, rowCount}`, no names.

## 12. Equipment export and the upload (club management M5 + M2, [doc 34](34-api-equipment.md))

`GET /api/v1/providers/{providerId}/equipment/export?acknowledgeKvkk=true` (`EXPORT_EXCEL`, `ExportLimiter`, KVKK flag required, log `EXPORT_EQUIPMENT`): `malzeme-<day>.xlsx` with sheets `Geciken iadeler`, `Özet`, `Kimde ne var` (who holds what, one row per open returnable loan, at most 50 000 rows), `Stok` (total, out, in store and `Kullanım oranı` per type) and `Bilgi` (the KVKK warning). Text cells go through the formula guard.

**This is the first place where the API reads an uploaded spreadsheet** (it was write only before). Only the Malzeme upload: `POST /equipment/import/check` (multipart, `.xlsx` or `.csv`, at most 1 MB and 500 rows, `.xlsx` is read with a streaming SAX parser under the POI `ZipSecureFile` limits, formulas are never evaluated, the file is never stored). Details: [doc 34](34-api-equipment.md) section 4.
