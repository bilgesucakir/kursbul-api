# 10: Provider Stats and Reports

Providers pay for Kursbul (doc 01), so they should **see what they get**. The stats are built from data the platform already has.

> **Status: provider side built (API step 9a, [doc 22](22-api-stats-and-activity.md)): overview, funnel, applications, who-applies and demand stats, the anonymous tracking behind them and the nightly aggregation. Exports built in step 9c ([doc 24](24-api-exports.md)): applicant list (Excel), raw stats (Excel), summary report (PDF). The admin views are built ([doc 23](23-api-admin.md)). The emailed monthly report is built too (V18, [doc 24](24-api-exports.md) section 7). Still open: plan gating (a no-op check point exists), hours of peak demand, grade demand for Egitim.** The tables are specified in [doc 12](12-data-model.md) section 13. Written for sports and mostly type-neutral. Where a metric only makes sense for sports (tryouts, gender) it is marked. Stats can be broken down by **course type** and **lesson format** (birebir / grup), because a provider (e.g. a school `SCHOOL`) can run courses of several types.

**Stats are about courses, not people** (decided 2026-11-28). They answer the questions a club asks itself, never "who is this person":
- Are our courses full? (accepted students vs capacity, per course)
- How many applications did we get, per course and per month?
- (Sports courses with tryouts) How many joined the tryouts, and how many were accepted after them?
- How many did we reject, and why? (by rejection reason)
- Which course is the most popular? (applications, page views, contact taps per course, compared side by side)
- How many students left or were removed?

All the metrics below were confirmed by the owner (2026-11-28).

## 1. Dashboard (in the provider web app, simpler on mobile)

### Course overview (operational)
A table with one row per course:

| Course | Capacity | Accepted (via app) | Applications (month / season) | In review | Waiting for tryout | Rejected | Left / removed | Page views | Popularity rank |
|---|---|---|---|---|---|---|---|---|---|

- "Accepted (via app)" is shown next to capacity, e.g. "14 / 20". Students who joined outside the app aren't counted, and the label says so.
- The table can be filtered or grouped by course type and lesson format. The "Waiting for tryout" column only shows for sports courses with tryouts.
- Rejections are broken down by reason (didn't attend the tryout, age doesn't fit, tryout result, course full, other, none given). "Age doesn't fit" reads "age / grade doesn't fit" for Eğitim.

### Visibility funnel, per course and in total
How families find the provider, step by step:

| Step | Metric |
|---|---|
| Seen in search results | impressions |
| Opened the course / provider page | page views |
| Tapped "Call" / "Email" / "Website" | contact taps |
| Tapped "Apply" | apply starts |
| Submitted an application | applications |

Each step shows its **conversion rate** (e.g. "3% of page views become applications"), over time (week / month / season), with a comparison to the previous period.

### Applications and students
- Applications by status per course: submitted, in review, waiting for tryout, accepted, rejected, withdrawn
- **Acceptance rate** and rejection reasons (from the optional reasons)
- **Response time:** average time from application to the first status change. This nudges providers to answer quickly, which also helps families.
- Tryout stats (**sports only**): invited, attended vs didn't attend (from rejection reasons), accepted after the tryout
- **Retention:** students who left (`LEFT`) or were removed (`REMOVED`), per course and per month
- Active students on the platform, per course

### Who applies (aggregate only, see privacy below)
- Age distribution of applicants (e.g. 8–10: 12, 11–13: 20…). For Eğitim courses, a grade distribution instead (how the grade is collected is open, doc 09)
- Gender split (**sports only**; the other types are always mixed)
- Share of applicants who said they have support needs (a count only, never details), shown only above the minimum group size

### Demand insights (the most valuable part)
Built from **anonymous search data** across the platform, not tied to any user:
- "**What families near you search for**": top course types / branches / ages (or grades) / days searched in the provider's districts
- **Unmet demand:** e.g. *"Last month 140 searches for volleyball, ages 8–12, in Kadıköy, and only 2 courses matched."* or *"60 searches for LGS maths, 8. sınıf, in Çankaya, 1 course matched."* This helps a provider decide which course to open next.
- Peak search days and hours
- Accessibility demand: how often disability filters are used in the area. This encourages providers to offer inclusive courses.
- Price context: their price compared with the **average for the same branch in the district** (aggregate, no competitor names)

### Course space engagement (later)
- Announcement / event views (needs read tracking, decide later)

## 2. Reports and exports

| Format | Pros | Cons | Use for |
|---|---|---|---|
| **Excel (.xlsx)** | Filter, sort, pivot and chart; what clubs already use | Not a finished "report" look | **Data exports**: applicant list, monthly numbers |
| **CSV** | Simplest, opens anywhere, easy to build | No formatting, Turkish characters need UTF-8 (BOM) for Excel | Alternative to xlsx |
| **PDF** | Fixed, nice-looking, easy to share with a club board, sponsor or municipality | Not editable, more work to design | **Summary report** (monthly / season) |
| **Word (.docx)** | Editable | Poor for numbers and tables; nobody analyses data in Word | ❌ not recommended |

✅ **Decided (2026-11-28): Excel for data, PDF for the summary report. No Word.** **Built (2026-12-04, [doc 24](24-api-exports.md)):** report types 1 to 3 below, as synchronous downloads. The emailed report (4) is built too (2026-12-04, V18): see [doc 24](24-api-exports.md) section 7 (opt-out setting per provider, default on; sent to the owner accounts on the 1st of each month). Libraries: Apache POI 6.0.0 and OpenPDF 3.0.7, checked on OSV.

### Report types (draft)
1. **Applicant / student list per course** (Excel): name, age (or grade), guardian contact, status, date. Like a class roster.
2. **Monthly or season summary** (PDF): the funnel, applications, acceptance, retention, demand insights, with charts.
3. **Raw stats export** (Excel): the dashboard numbers per course and month.
4. Optional: the summary report **emailed automatically** each month. **Built:** to the provider's OWNER accounts, default on, switched off with `monthlySummaryEmail` (doc 15, doc 24).

## 3. Privacy and security (KVKK)

- **Stats are aggregate.** No individual is identifiable. Groups smaller than a **minimum size (e.g. 5)** are hidden or merged ("fewer than 5"), so a provider can't work out who a single person is.
- **Search / view tracking is anonymous:** counts per course, district and filter. No user id, no IP stored. Recorded as an event and aggregated nightly.
- **Applicant list exports contain personal data, including minors'.**
  - Only owner / staff of that provider, only for their own courses (ownership checks as always).
  - Before exporting, a warning: the provider becomes responsible (data controller) for the exported file under KVKK.
  - **Health-related fields** (height and weight for sports courses, support needs) are **never exported** (owner decision 2026-12-06; before that they were off by default with an opt-in).
  - Every export is **logged** in the activity log (doc 11). **Built:** `acknowledgeKvkk=true` is required (400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`), no health fields at all (an `includeHealth` parameter is ignored), 30 exports an hour per account, log entries `EXPORT_APPLICANTS` / `EXPORT_STATS` / `EXPORT_SUMMARY` with counts and flags only, text that looks like a formula is stored as plain text (doc 24).
- Deleted users' data disappears from future stats and exports. Past aggregates without personal data can stay.
- Store privacy answers must mention usage analytics (Apple "usage data") once we track views.

## 4. Business model link

Every provider pays, and users never pay. Which stats and exports each plan includes is decided later with pricing. The structure must allow switching features on or off per plan (doc 08, "Plans and feature gating").

## 5. Technical notes (for phase 2–3)

- An `events` / `metrics` table (or a separate analytics store) for impressions, views and taps. Nightly aggregation into summary tables, so dashboards don't scan raw events.
- Excel: Apache POI (**poi-ooxml 6.0.0 in use**). PDF: OpenPDF (**3.0.7 in use**, Cp1254 built-in Helvetica for Turkish). **Check the licence and vulnerabilities before adding them** (dependency rule in CLAUDE.md). iText is AGPL, so avoid it unless licensed.
- Large exports run as background jobs, then the file is downloaded or emailed.
- Charts in the web app (Vue chart library, decide later).

## Phasing

| When | What |
|---|---|
| First release | **Everything above** (decided 2026-11-28, no MVP split): course overview, funnel, response time, retention, demand insights, price context, Excel exports, PDF summary report, emailed monthly report |
| Deferred | Which stats each paid plan includes (with pricing) |
