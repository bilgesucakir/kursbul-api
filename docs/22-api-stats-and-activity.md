# 22. API: tracking, provider stats and activity history

Status: built (branch `feature/admin`, API step 9a). Requirements: [10-provider-stats-and-reports.md](10-provider-stats-and-reports.md), [11-activity-log.md](11-activity-log.md). Data: [12-data-model.md](12-data-model.md) section 13 (`course_daily_counter`, `search_log`, `demand_daily`, `activity_log`). **No migration was needed**, the tables existed since V1. The admin tools are step 9b ([doc 23](23-api-admin.md)); exports are built in step 9c ([doc 24](24-api-exports.md)); real plan gating is still open.

Provider routes need a logged-in account that is **OWNER or STAFF of the provider** in the path (`@access.isProviderMember`). A manager of another provider gets 403, an admin gets 403 (no admin access in this step), no token 401. JSON only, no `/me`.

## 1. Anonymous tracking

Nothing personal is stored: no account id, no IP, no coordinates, no search text.

| What | How |
|---|---|
| **Impressions** | Every course card of a successful search adds 1 to `course_daily_counter.impressions` of that course and day (one batched `INSERT ... ON CONFLICT DO UPDATE` per search). |
| **Page views** | `GET /courses/{courseId}/public` adds 1 to `page_views`. |
| **Contact taps** | `POST /api/v1/courses/{courseId}/events/contact-tap` `{kind: PHONE\|EMAIL\|WEBSITE\|SOCIAL}` adds 1 to `contact_taps`. **204**, no body. The `kind` is validated (400 if missing or unknown) but **not stored**. |
| **Apply starts** | `POST /api/v1/courses/{courseId}/events/apply-start` (no body) adds 1 to `apply_starts`. **204**. The web calls it when the application form opens for a signed-in user (not on the course page button), so an application always has a start. Older data can still give rates above 1. |
| **search_log** | One row per search, **page 0 only**, successful answers only: city and district (resolved to ids; for a near-me search the nearest district centre within 30 km, else null), `branch_ids`, `age`, `gender`, `result_count` and `filters` (jsonb: `hadText`, `nearMe`, and only the filters that were set; the disability filters as one boolean). **Never** stored: the `q` text (only `hadText`), latitude, longitude, neighbourhood, page, size, account, IP. |

Beacons: public (no token, POST only; GET, PUT, DELETE, PATCH on the same path are 401 as for the rest of the API), on the `SecurityConfig` public list. They work **only for a publicly visible course** (`PublicVisibility`); anything else is a 404 `COURSE_NOT_FOUND` with the same body as an id that does not exist, and no counter row is created. **Rate limit: 60 per minute per IP** (`kursbul.rate-limit.beacon-per-ip`, window `beacon-window`, bucket `beacon-ip`; checked before the visibility check). The test profile raises the limit (`beacon-per-ip: 100000`); `BeaconRateLimitTest` uses its own limit of 3.

The counting runs after the answer is built, in its own transaction (the search itself is read only), and **a failure is logged (exception class only) and never changes the answer**. Search and page counts are therefore best effort.

### Nightly aggregation and retention

`NightlyStatsJob` (cron `kursbul.stats.aggregation-cron`, default `0 30 3 * * *`, Istanbul time) runs only when `kursbul.stats.jobs-enabled=true` (default **false**, **true** in `application-prod.yml`, off in tests). It:

1. re-aggregates the last **3 finished days** (`catch-up-days`) from `search_log` into `demand_daily`: per day delete that day's summary rows, then insert them again, so a rerun gives the same result (**idempotent**). A day without raw rows is left untouched (its old summary stays);
2. deletes `search_log` rows older than **30 days** (`search-log-retention-days`, doc 12 said 90, now configurable with default 30).

Grouping key: day, city, district, branch, age band, gender (`ALL` when unset) and "used a disability filter". A search with several branches counts **once per branch**; a search without a branch counts once with a null branch. Searches without a city are skipped. `avg_result_count` is capped at 9999.99. A "day" is a local day in **Europe/Istanbul** everywhere (`StatsDays`).

## 2. Provider stats

`GET /api/v1/providers/{providerId}/stats/{overview|funnel|applications|who-applies|demand}`

Common query parameters:

| Parameter | Meaning |
|---|---|
| `from`, `to` | ISO dates, inclusive local days. Default: the last 30 days up to today. **Max 400 days** (400 `PERIOD_TOO_LONG`); `to` before `from` or an unparsable date is 400 `INVALID_PERIOD`. |
| `type`, `lessonFormat` | Filter the provider's courses by course type and lesson format (not on `demand`). |
| `courseId` | One course. It must be a course of this provider, otherwise **404 `COURSE_NOT_FOUND`** (same for a foreign and an unknown id). Not on `demand`. |

The courses in the stats are the provider's **PUBLISHED and ARCHIVED** courses (drafts have no numbers). Every answer has `period {from, to}`.

**Plan gating (built in step 10, [doc 27](27-api-membership.md)):** `StatsEntitlements.requireStats(providerId, StatsFeature)` is called by every endpoint and asks `EntitlementService`. `funnel` needs `STATS_FUNNEL`, `demand` needs `STATS_DEMAND_INSIGHTS`; `overview`, `applications` and `who-applies` are not gated. A missing feature is 403 `PLAN_FEATURE_NOT_INCLUDED`. While `kursbul.membership.enforce` is off (default) everything is allowed. STARTER has neither funnel nor demand (owner decision 2026-12-06).

### overview

`{period, courses[], totals}`. A row per course: `courseId, name, type, capacity, acceptedViaApp` (accepted ever, whole life), `applications` (submitted in the period), the **current status** of that cohort (`submitted, inReview, waitingForTryout` (only courses with tryouts, else null)`, rejected {total, byReason}` with the reasons `DID_NOT_ATTEND_TRYOUT, AGE_NOT_SUITABLE, TRYOUT_RESULT, COURSE_FULL, OTHER, NONE`), `leftOrRemoved` (by `final_status_at` in the period), `pageViews` (**null** in the rows and the totals when the plan lacks `STATS_FUNNEL`, so Başlangıç never receives views; the rank then ignores them too), `saveCount` (**now**: how many accounts have the course saved, "Kaydettiklerim", doc 17; a count of the `saved_course` rows of the provider's own course (hidden saves included), never who, and not limited to the period; the totals add it up), `popularityRank`. Rank: competition rank (ties share) by applications, then page views, **among the rows shown**.

### funnel

`{period, previousPeriod, granularity, courses[], total, previousTotal, series[]}`. Steps: `impressions, pageViews, contactTaps, applyStarts, applications`, plus `rates` (`viewRate, contactRate, applyStartRate, applicationRate, submitRate`, 4 decimals, **null when the denominator is 0**; a rate can be above 1 because the steps are counted independently). Each course row has `current` and `previous` (the previous period has the same length, right before). `granularity` is `WEEK` (default, buckets start on Monday) or `MONTH`; another value is 400.

### applications

By status for the cohort, `acceptedEver`, `acceptanceRate = acceptedEver / (acceptedEver + rejected)`, rejection reasons, per course `activeStudents` / `capacity` / `left` / `removed`, `retention` by month (left and removed by `final_status_at`), `responseTime` (average hours from submission to the first response, applications waiting; plus the provider-wide **chat** numbers: conversations, replied, average hours to the first reply), and `tryout` (invited, waiting now, did not attend, accepted and rejected after a tryout) which is **null** unless the filter only covers sports courses with tryouts.

### who-applies

Age distribution (all courses except Egitim), gender split (only where gender is meaningful, sports), support-needs count (from the health block, **counts only**), grade distribution for Egitim courses (grades, no ages). No name, birth date, id or account appears anywhere.

### demand

What families **near this provider** search for: the provider's districts (venues and service areas) over `demand_daily`. `{period, districts[], topBranches[], ageBands[], unmetDemand[], peakDays[], accessibility, priceContext[]}`. `peakDays` has 7 entries (Monday first). `accessibility` is the number and share of searches that used a disability filter. `priceContext` compares each of the provider's priced courses with the **other providers'** courses of the same branch in the same districts (average monthly price and the number of comparable courses; `hidden: true` and nulls when fewer than 5 others). Other providers are never named. **There are no grand totals** (below).

## 3. Privacy method: minimum group size 5

Counts that describe **people** are never shown when they are 1 to 4 (doc 10). The method (`StatsPrivacy`) also makes sure a hidden count cannot be worked out from the others:

- **Ordered ranges** (age bands, grades): small buckets are **merged with their neighbour** until each has at least 5, so the buckets always add up to the total (which is shown). If the whole group is under 5 it becomes **one hidden bucket** `{count: null, suppressed: true}`.
- **Separate categories** (gender, support needs): a count of 1 to 4 is hidden (`{count: null, suppressed: true}`); 0 is shown as 0. If exactly one category is hidden, the **smallest other non-empty category is hidden too** (complementary suppression), so it cannot be subtracted from the total.
- **Demand** counts are all `PrivateCount` (`{count, suppressed}`), and there are no grand totals, so nothing can be subtracted.
- **Overview and applications counts are not suppressed.** The provider already sees every application in its inbox (names included), so a count of its own applications reveals nothing new. This is on purpose; the people-describing numbers (who-applies, demand) are the suppressed ones.

## 4. Activity history

`GET /api/v1/providers/{providerId}/activity` (OWNER and STAFF).

| Parameter | Meaning |
|---|---|
| `targetType` | `PROVIDER, LOCATION, COURSE, INVITATION, MEMBER, APPLICATION, ANNOUNCEMENT, COURSE_EVENT` (case insensitive); another value is 400 `INVALID_TARGET_TYPE`. |
| `targetId` | An id that belongs to the provider: its own course, application, location, the provider itself, or an id its log already mentions (so a deleted course still works). Anything else, **foreign or unknown, is 404 `TARGET_NOT_FOUND`**. |
| `actorKind` | `MANAGER`, `USER`, `ADMIN`, `SYSTEM` (anything else 400). |
| `from`, `to` | Inclusive local days (Istanbul). |
| `page`, `size` | Default 0 and 20; size 1 to 100. |

Answer: the usual `{items, page, size, totalElements, totalPages}`, newest first. An item: `occurredAt, actor {kind, role, name}, action, targetType, targetId, details`. Managers show `role` (OWNER or STAFF) and their **name** (null if the account is gone); users, admins and the system show **only the kind**. Account ids, the account an entry is about and the internal row id are never returned.

Who sees what (doc 11): **OWNER** sees every entry of the provider except chat and report entries (targets CONVERSATION, MESSAGE, REPORT, ACCOUNT: a message thread is not team history). **STAFF** sees course and application history only (COURSE, APPLICATION, ANNOUNCEMENT, COURSE_EVENT). **Users see nothing** (doc 11), so there is **no user-side history endpoint**. The admin view of the whole log is built in step 9b ([doc 23](23-api-admin.md)).

"Stats viewed" is **not** recorded: doc 11 does not ask for it.

## 5. Settings

| Setting | Default |
|---|---|
| `kursbul.stats.jobs-enabled` | false (true in prod) |
| `kursbul.stats.search-log-retention-days` | 30 |
| `kursbul.stats.catch-up-days` | 3 |
| `kursbul.stats.aggregation-cron` | `0 30 3 * * *` |
| `kursbul.dues.reminder-cron` | `0 0 9 * * *` (the daily aidat payment reminders, [doc 33](33-api-dues.md) section 17; 09:00 Europe/Istanbul; runs only when `jobs-enabled` is true) |
| `kursbul.stats.monthly-summary-cron` | `0 0 6 1 * *` (the monthly summary email, [doc 24](24-api-exports.md) section 7; runs only when `jobs-enabled` is true) |
| `kursbul.rate-limit.beacon-per-ip` / `beacon-window` | 60 / 1 minute |

## 6. Decisions made where the docs were silent

- Public **provider** page views are not counted (only course pages).
- The beacon `kind` is validated, not stored.
- `search_log`: page 0 only, successful searches only; unknown places give null city and district; rows without a city are not aggregated.
- Funnel rates may exceed 1.
- Chat first-reply time is provider-wide (not per course).
- Acceptance rate is `acceptedEver / (acceptedEver + rejected)`.
- Statuses in overview and applications are the **current** status of the applications submitted in the period; left, removed and rejected counts use `final_status_at`.

## 7. Not built (and why)

- Hours of peak demand: `demand_daily` has no hourly data (days only).
- Demand by grade for Egitim: `demand_daily` has no grade column; needs a schema change.
- Exports are built in [doc 24](24-api-exports.md). Admin stats and real plan gating (still open). The admin views, report handling and moderation actions are built: [doc 23](23-api-admin.md).
- The 2-year `activity_log` cleanup job.
- User-side history (doc 11: users see nothing).

## 8. Tests

`TrackingTest` (counters, search_log content, privacy, aggregation, retention), `BeaconRateLimitTest`, `StatsPrivacyTest` (pure), `ProviderStatsTest` (seeded numbers, scoping, periods, access), `ActivityHistoryTest`, and the new routes in `IdorMatrixTest` (foreign provider 403, own provider with a foreign course or target id 404, no token 401) and `PublicSearchPrivacyTest` (beacons).
