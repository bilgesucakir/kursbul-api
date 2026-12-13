# 18. API: search and discovery (public)

Status: built (branch `feature/search`, API step 5). Requirements: [04-search-and-discovery.md](04-search-and-discovery.md). Data: the course and provider fields of [doc 16](16-api-courses.md) and [doc 15](15-api-providers.md). Migration `V11__search_indexes.sql` (one SQL function and indexes, no column changes). Code: the area `search` (`controller/search`, `service/search` + `service/search/impl`, `dto/search`), `Text.fold` in `util`, the public routes in `SecurityConfig`. Tests: `search/SearchTest`, `search/FoldTest`, `search/SearchRateLimitTest`, `security/PublicSearchPrivacyTest`.

These are the **only public endpoints besides auth** (doc 13). They are read only, work **without a token**, and ignore a token when one is sent (a stale token is not a 401). Everything else in the API still needs a verified login. JSON only, errors have the usual `{code, message}` body. No `/me`.

## Endpoints

| Endpoint | Answer |
|---|---|
| `GET /api/v1/courses/search?...` | 200 `{items, page, size, totalElements, totalPages}`; `items` are **course cards** |
| `GET /api/v1/courses/map?...` | 200 `{pins, pinCount, courseCount, truncated}`: the same filters plus one area, see "Courses on a map" |
| `GET /api/v1/courses/map/clusters?zoom=...` | 200 `{clusters, clusterCount, courseCount, venueCount, truncated}`: counts per grid cell for wide views, see "Map clusters" |
| `GET /api/v1/courses/{courseId}/public` | 200 public course page (card fields + details). **404 `COURSE_NOT_FOUND`** for anything that is not public, with the same body as an id that does not exist |
| `GET /api/v1/providers/search?q=&providerTypes=&cityId=&districtId=&page=&size=` | 200 page of **provider cards** (name order) |
| `GET /api/v1/providers/{providerId}/public` | 200 public provider page with its published courses as cards (newest first, at most 50, `publishedCourseCount` is the total). **404 `PROVIDER_NOT_FOUND`** for a provider that is not active, same body as a missing id |

POST / PUT / PATCH / DELETE on these paths: 401 without a token, 405 (or 403 / 400) with one. Nothing public writes.

## Course search parameters

All optional. Lists are repeated (`types=ART&types=MUSIC`) or comma separated (`types=ART,MUSIC`). **Different filters combine with AND, values inside one list with OR** (one exception: `accessibilityFeatures`, see below). Unknown query parameters are **ignored** (they are not JSON bodies), so a client can never pass `status`, `providerId` or similar to widen the search.

| Parameter | Meaning |
|---|---|
| `q` | Text. Trimmed, folded (below), at most **100 characters** (400 `VALIDATION_FAILED` above). Blank = no text filter |
| `types` | `SPORTS, ART, MUSIC, CRAFTS_HOBBIES, EDUCATION` (OR) |
| `categoryIds`, `branchIds`, `subBranchIds` | Reference ids (doc 14), OR inside each. Courses with a hand-typed branch name match none of them |
| `lessonFormat` | `ONE_TO_ONE` and / or `GROUP` (several allowed, OR; both = no restriction; the web chips "Birebir" and "Grup") |
| `age` | 0 to 120. Matches courses with an age range containing it (`ageMax` empty = open). **Eğitim courses are not matched by age** |
| `grade` | 1 to 13 (13 = university). Matches **Eğitim** courses whose grade range contains it, or "all levels". Age **or** grade: with both, either may match its own kind of course |
| `gender` | `MALE`, `FEMALE`, `ALL`. **Sports only**: `MALE` returns male and all-gender sports courses, `FEMALE` the same for female. Other types are not filtered by gender at all. `ALL` = no filter |
| `days` | 1 to 7, Monday = 1 (OR) |
| `startAfter`, `endBefore` | `HH:mm`. With `days`, **one and the same slot** must satisfy all of them ("Monday after 18:00") |
| `minSessionsPerWeek`, `maxSessionsPerWeek` | Number of schedule slots per week |
| `minHoursPerWeek`, `maxHoursPerWeek` | Sum of the slot lengths per week |
| `free` | `true` free only, `false` paid only |
| `discounted` | `true` = only courses with `hasActiveDiscount` (a discount is set and its end date is empty or not passed; UI: "İndirimli kurslar"). `false` or left out: no filter. Free courses never have one. Combines with every other filter, also on the map |
| `minPrice`, `maxPrice` | **Monthly equivalent** in TRY, see "Price" |
| `periodTypes` | `ALL_YEAR, SEASONAL, FIXED_DURATION` (OR) |
| `dateFrom`, `dateTo` | `yyyy-MM-dd`. Courses running in that period: all-year courses always; seasonal / fixed ones when their dates overlap |
| `para` | `true`: para / adapted sport (**sports only**: only sports courses can match) |
| `tryoutRequired` | `true` / `false` (**sports only**: only sports courses can match, also for `false`) |
| `freeTrial`, `acceptingApplications` | `true` filters, `false` is the same as not sending it |
| `providerTypes` | `CLUB, SCHOOL, MUNICIPALITY, INDIVIDUAL` (OR) |
| `openToDisabilities` | `true`: courses that are `INCLUSIVE` or `DISABILITY_SPECIFIC` |
| `disabilityTypes` | `PHYSICAL, VISUAL, HEARING, INTELLECTUAL, AUTISM_SPECTRUM, OTHER` (OR): the course lists one of them |
| `disabilityApproach` | `STANDARD, INCLUSIVE, DISABILITY_SPECIFIC` |
| `wheelchairAccessible` | `true`: the venue answered **yes to `STEP_FREE_ACCESS`** (the "step-free entrance / wheelchair access" question, doc 02). Courses without a venue never match |
| `accessibilityFeatures` | `STEP_FREE_ACCESS, LIFT_OR_SINGLE_FLOOR, ACCESSIBLE_TOILET, ACCESSIBLE_CHANGING_ROOM, ACCESSIBLE_PARKING`. **AND**: the venue must have every one chosen (someone who ticks lift and toilet needs both) |
| `equipment` | `NONE_NEEDED`, `PROVIDED` (needed and provided by the course), `RENTAL` (rental available) |
| `noExtraFees` | `true`: courses with no fees besides the price |
| `online` | `true`: **only** online courses. Replaces every place condition below. `false` ("in person", 2026-12-09): online courses are left out, also when `includeOnline=true`; place conditions still apply |
| `deliveryModes` | `IN_PERSON` and / or `ONLINE` (several allowed; the web chips "Yüz yüze" and "Online"; 2026-12-10). `IN_PERSON` = every course that is **not online** (venue, at the client's home, outdoors, to be agreed), the same as `online=false`; `ONLINE` = the same as `online=true`. One mode behaves exactly like the matching `online` value (and **wins over `online`** when both are sent); **both modes** = no online / in-person restriction, and with a place condition online and "to be agreed" courses are added as with `includeOnline=true`. There is no hybrid course mode in the data. On the map, `deliveryModes=ONLINE` alone is 400 `ONLINE_NOT_ON_MAP` like `online=true` |
| `lat`, `lng`, `radiusKm` | Near me (below) |
| `cityId`, `districtId`, `neighborhoodId` | Chosen place (below) |
| `includeOnline` | Default false, see "Location" |
| `sort` | `DISTANCE`, `PRICE` (cheapest first; the discounted monthly price while a discount is active), `PRICE_DESC` (most expensive first), `NEWEST`, `OLDEST`, `NAME_ASC` (A-Z), `NAME_DESC` (Z-A), `RELEVANCE`. Web labels: Ücret artan = `PRICE`, Ücret azalan = `PRICE_DESC`, En yeni = `NEWEST`, En eski = `OLDEST`, A-Z = `NAME_ASC`, Z-A = `NAME_DESC`. Price sorts compare the same `monthlyPrice` as the card (billing periods are converted as in the table below): **free courses count as 0** (first in `PRICE`, after every priced course in `PRICE_DESC`), courses with no comparable price come last in both. Name sorts compare the course name folded like the text search (Turkish letters c/ç, g/ğ, ı/i, o/ö, s/ş, u/ü treated as their ASCII look-alikes, case-insensitive), then the exact name. Every sort has stable tie-breakers (newest first, then id; `OLDEST` oldest first, then id) |
| `page`, `size` | Page from 0, size 1 to 50, default 20 |

### Defaults and limits
- `size` above 50 (or 0, or a negative page) is **rejected: 400 `VALIDATION_FAILED`** (no silent clamp, like the provider course list in doc 16). `page` at most 10000.
- Lists have a length cap (for example 50 ids); `age` 0..120, `grade` 1..13, `lat` -90..90, `lng` -180..180, `radiusKm` 0.1..50 (default **10**), `days` 1..7; a bad value, a bad enum or a bad date is 400 (`VALIDATION_FAILED`).
- `lat` without `lng` (or the reverse): 400 `LOCATION_INCOMPLETE`. `radiusKm` without a point is ignored.
- A maximum smaller than its minimum (price, sessions, hours, dates): 400 `INVALID_RANGE`.
- Default sort: `DISTANCE` with `lat` / `lng`, otherwise `NEWEST`. **`DISTANCE` without a point: 400 `SORT_NEEDS_LOCATION`. `RELEVANCE` without `q`: 400 `SORT_NEEDS_QUERY`** (decided: an error is clearer than a silent fallback).
- Ties are broken by newest publication, then id, so paging is stable. Nothing is paid or featured: there is no placement.

## Location

1. **Near me**: `lat`, `lng`, `radiusKm` (PostGIS `ST_DWithin` on the geography of the venue, GiST index). Only courses with a venue (`locationMode = VENUE`) can match.
2. **Chosen place**: `neighborhoodId`, `districtId`, `cityId` (all given ones must hold). Venue courses match by their venue's place. In addition, **"at the client's home" and "outdoors" courses** (no venue) match by the **service areas** of their provider (district or city; not by `neighborhoodId`, not near me).
3. **Online and "to be agreed"** courses have no place. In a location search (near me or chosen place) they are **left out unless `includeOnline=true`**, which adds `ONLINE` and `TO_BE_AGREED` courses (sorted last by distance, with no distance). Home-visit and outdoors courses are never added this way.
4. `online=true` returns only `ONLINE` courses and ignores all place parameters.
5. Without any place parameter nothing is excluded.

## Text search (`q`)

- Every word (at most 6, split on spaces) must match at least one of: course name, hand-typed branch name, **provider name**, branch name (Turkish and English), sub-branch names of the course, or a **branch alias** (aliases of the course's branch, and of its sub-branches).
- **Turkish-insensitive**: both sides are folded: `İ I ı` to `i`, `Ş ş` to `s`, `Ğ ğ` to `g`, `Ü ü` to `u`, `Ö ö` to `o`, `Ç ç` to `c` (also `â î û`), then lower-cased. So "kisisel", "KİŞİSEL" and "Kişisel" are the same. Java (`Text.fold`) and SQL (`fold_tr`, migration V11) give the same result; `FoldTest` checks this. The replacement runs before lower-casing, so it does not depend on the locale of the server or database.
- Matching is a "contains" match per word. The words are bound parameters; the characters `%`, `_` and the backslash are **escaped, so they are literal** (`%` finds nothing instead of everything). The SQL text is built from fixed fragments only.
- `sort=RELEVANCE`: score of the whole phrase: course name starts with it 4, contains it 3, branch / sub-branch / alias contains it +2, provider name contains it +1; ties newest first.
- Trigram GIN indexes on `fold_tr(...)` serve the "contains" searches.

## Price (monthly equivalent)

The card always shows the **real** price and billing period (`priceAmount`, `billingPeriod`, `currency`). **Discount (built, doc 16):** the card adds `hasActiveDiscount` (always present) and, **only while a discount is active**, `discountType`, `discountValue`, `discountedPriceAmount` (2 decimals, same billing period) and `discountEndsAt` (the fields are null otherwise, so an ended discount never shows). While a discount is active, `monthlyPrice`, `minPrice` / `maxPrice`, `sort=PRICE`, the map pins and the stats use the discounted price; the card still shows the real `priceAmount` so the client can strike it through. Example: price 100 MONTHLY with 20 percent off gives `"hasActiveDiscount": true, "discountType": "PERCENT", "discountValue": 20, "discountedPriceAmount": 80.00, "monthlyPrice": 80.00`. `minPrice`, `maxPrice` and `sort=PRICE` use `monthlyPrice` (also on the card, 2 decimals):

| Billing period | Monthly equivalent |
|---|---|
| free | 0 (`monthlyPrice` is null on the card, but free courses sort first and match `maxPrice`) |
| `MONTHLY` | the price |
| `YEARLY` | price / 12 |
| `PER_SESSION` | price x sessions per week (schedule slots) x 52/12 |
| `PER_TERM`, `ONE_TIME` | price / months between `startDate` and `endDate`, at least 1 month (a month is 365.25/12 days). **Only for seasonal and fixed-duration courses** |

**No conversion is possible** for `PER_TERM` / `ONE_TIME` on an all-year course (no dates): `monthlyPrice` is null, the course **never matches `minPrice` / `maxPrice`** and comes **last** in `sort=PRICE`. It still appears in searches without a price bound.

## Result card (`CourseCardResponse`)

`id, name, type, lessonFormat, provider {id, name, type}, branch {id, slug, nameTr, nameEn}, customBranchName, subBranches [..], locationMode, online, cityName, districtName, neighborhoodName, distanceKm, ageMin, ageMax, gradeMin, gradeMax, allGradeLevels, gender, schedule [{dayOfWeek, startTime, endTime}], sessionsPerWeek, hoursPerWeek, free, priceAmount, currency, billingPeriod, monthlyPrice, hasActiveDiscount, discountType, discountValue, discountedPriceAmount, discountEndsAt, periodType, startDate, endDate, capacity, acceptingApplications, level, badges {tryoutRequired, freeTrial, para, inclusive, disabilityApproach, wheelchairAccessible, healthWarning}, publishedAt`.

- `gender` only for sports courses (null otherwise). `capacity` is the total, there is no "remaining" number. `badges.healthWarning` says that warnings exist; the text is on the course page.
- `distanceKm` is the straight-line distance, **rounded to 0.1 km** (also used for sorting), null without a point or without a venue. Empty values are `null`.
- The course page (`PublicCourseResponse`) adds: `description, adaptationsText, companionAllowed, disabilityTypes, disabilityOtherText, healthWarnings, healthReportRequired, equipment*, hasOtherFees, otherFees (names), priceNotes, instructorCount, instructorNames, venueAccessibility {feature: yes / no}, otherAccessibilityText, providerContact`.
- The provider card: `id, name, providerType, shortDescription (200 characters), places [..up to 5 districts], publishedCourseCount, worksWithDisabilities, disabilityApproach`. The provider page adds the profile fields the provider wrote for the public (`description, website, socialLinks`, `workingHours` = the structured hours {`days` (exactly 7, Monday to Sunday, each `{day, open, opensAt, closesAt}`), `publicHolidaysClosed`} or null when not set (V32, doc 15), `workingHoursText` = the free note ("Ek not"), `age range, activitiesText, activeAthleteCount, disability fields, staffExperienceText`), `contact {phone, email}`, `venues` (place, accessibility answers and `exact` when the venue shows its address) and `serviceAreas`.
- `exactVenue {label, addressLine, latitude, longitude}` is on the card, course page and provider course cards, null unless the venue's `show_exact_address` is on. **`latitude` and `longitude` are null unless the venue also has `has_coordinates` (a real pin, V22)**: an old row shows its address but no point, never the district centre in disguise. The course page also has `providerContact {phone, email}`.

## Visibility and privacy (the important part)

One place defines it: `PublicVisibility`, included in every public query.

- A course is public only while its status is **`PUBLISHED`**. `DRAFT` and `ARCHIVED` are never returned; a deleted course has no row.
- A provider is public only while its **`active` flag is true** (admins switch it, [doc 23](23-api-admin.md); default true) **and** it has **at least one manager whose account is `ACTIVE`**. A provider with all managers `DISABLED`, or without any manager, or with `active = false`, is hidden. Its courses disappear with it, from search, the course page and the provider page, and return when it is visible again. The manager still sees it with `active` in `ProviderResponse`. A deleted provider has no row.
- The 404 for a hidden course / provider is **identical** to the 404 for an id that does not exist.
- **Never returned:** emails and phone numbers of any person (managers, members, users), key people, members, account ids, invitations, internal fields (`status`, `version`, plan). **Public on purpose:** the provider's own contact `phone` / `email` (Q60, see decisions). The **street address, venue label and coordinates** of a venue are returned only when the venue's `show_exact_address` switch is on (Q61); otherwise cards and pages show **neighbourhood, district and city names** and the rounded distance. (Rounding does not stop someone who queries from many chosen points from narrowing a venue down; that is accepted because the venue's district is public anyway, and the rate limit slows it.)
- Every response is checked in `PublicSearchPrivacyTest` by searching the raw JSON for seeded secrets.

## Courses on a map (`GET /api/v1/courses/map`)

Added in the map reads step (branch `feature/map-reads`). Public like the search: no token (a token is ignored), GET only, read only, on the public list in `SecurityConfig`. No migration. Code: `service/search/CourseMapService`; the filters live in `util/search/CourseFilters` (with `SqlWhere`), **one piece used by both the list search and the map**, so a filter can never mean something else on the map; `dto/search/CourseMapResponse`, `MapBoundsRequest`; limits in `config.MapProperties`. Tests: `search/MapTest`, `search/MapLimitsTest` and the map entries of `security/PublicSearchPrivacyTest`.

### Request

- **Filters:** every parameter of the course search table above, with the same meaning (the same request object, `CourseSearchRequest`, and the same code). Ignored on the map: `sort`, `page`, `size` and `includeOnline` (online courses are never on a map). `online=true` is 400 `ONLINE_NOT_ON_MAP`. The checks of the search (`INVALID_RANGE`, a text over 100 characters, bad values) apply too.
- **Area: exactly one of these forms:**

| Form | Parameters | Limits |
|---|---|---|
| Near a point | `lat`, `lng`, `radiusKm` | radius 0.1 to 50 km, default 10 (as in the search); `lat` without `lng` is 400 `LOCATION_INCOMPLETE` |
| A place ("courses in my district") | `districtId`, or `cityId` (`neighborhoodId` is accepted too) | a whole city can reach the cap below |
| A bounding box (the user panned the map) | `minLat`, `minLng`, `maxLat`, `maxLng`, all four | `min` below `max` (else 400 `INVALID_RANGE`); **at most 1.5 degrees high and 2.0 degrees wide** (about 165 x 170 km; else 400 `AREA_TOO_LARGE`); the values are in the world range (else `VALIDATION_FAILED`); only part of the box is 400 `BOUNDS_INCOMPLETE` |

No area is 400 `AREA_REQUIRED`; two forms together (a point and a district, a box and a city) is 400 `AREA_AMBIGUOUS`.

**Wide views use clusters (2026-12-11).** A box over 1.5 x 2.0 degrees stays 400 `AREA_TOO_LARGE` here; the web shows counts for a wide view (for example the whole country) from [`GET /courses/map/clusters`](#map-clusters-get-apiv1coursesmapclusters), and loads the pins from this endpoint once the view is small enough.

### Answer

```json
{ "pins": [ { "lat": 41.0, "lng": 29.0, "courseCount": 3,
              "courses": [ { "id", "name", "providerName", "type", "branch": {id, slug, nameTr, nameEn}, "customBranchName", "free", "monthlyPrice" } ] } ],
  "pinCount": 1, "courseCount": 3, "truncated": false }
```

- A course entry is a list row: `monthlyPrice` is the monthly figure of the search card (doc 18 "Price", null when free or when no conversion is possible); the rest is on the course page. No provider id, no schedule, no address, no contact data.
- **Only precise locations are on the map (owner decision 2026-12-05).** A course is on the map only when its venue has `show_exact_address = true` and `has_coordinates = true` (a real point of its own). A venue that hides its address is **not on the map at all**: no approximate pin, no district centre. Its courses stay in the normal search list (the client shows them there). So the map never shows or computes anything about a hidden address; the point of a pin is the venue's real point, which the provider chose to publish.
- **A venue without a pin of its own is left out too.** `location.geo` is never null; when the provider gave no coordinates it holds the district centre. Since V22 the column `location.has_coordinates` says whether the point was placed by the provider (set on every save: true only when the request carried latitude and longitude). The map reads `show_exact_address and has_coordinates`; there is no guess from the distance to the district centre any more, so a venue whose real pin stands on the centre is on the map. The API refuses `showExactAddress = true` without coordinates (400 `COORDINATES_REQUIRED`, doc 15); **rows from before V22 that show their address but have no pin keep working** (their address is shown on the course page as before) **but are not on the map, and the next update must send coordinates**.
- **Area forms are tested against the real venue point** (only exact venues are candidates): a near-me radius, a box, or a district / city all find only exact venues. A box around a hidden venue or around the district centre finds nothing for them.
- **Grouping.** Courses at the same pin point (same latitude and longitude) become one pin with `courseCount` and the first **10** courses (`courses`); `courseCount` is the true number.
- **What is not on the map:** courses whose venue hides its address, venues without coordinates (see above), and courses without a venue point: `ONLINE`, `TO_BE_AGREED`, `CLIENT_HOME` and `OUTDOORS` (the search can find the last two through service areas, but they have no point). Draft and archived courses and hidden providers are left out by `PublicVisibility`, as everywhere.
- **The cap.** At most **300 pins** and **1000 courses** per answer (`kursbul.map.max-pins`, `kursbul.map.max-courses`). Courses are read nearest first (near a point) or newest first; when more exist, the rest is dropped and **`truncated` is true** (the client says "zoom in or add filters"). The counts in a truncated answer are the counts of the courses that were read. So one call cannot dump the catalogue, and nothing pages (no `page` parameter).

### Rate limit and tracking

- **60 requests per minute per IP**, its own bucket `map-ip` (`kursbul.rate-limit.map-per-ip`, window `public-read-window`; the test profile raises it): panning and zooming send bursts of requests, so the map does not share the search budget (120 per minute), and a map client cannot use up the search of the same IP. 429 `TOO_MANY_REQUESTS` with `Retry-After`.
- **Not counted (decided).** A map answer writes no `search_log` row and no impression. Reasons: a pan or zoom is not a search (the demand data of doc 22 would be filled with one row per finger move), impressions are "a card was shown in a result list" and a pin shows only a count and a short list, and the "stay anonymous and cheap" rule is easiest to keep by writing nothing. The funnel after the map is still counted: opening a course page is a page view, and the contact and apply beacons work as before. A later `map_views` counter per district is possible if the owner wants "x people looked at the map of your district"; it would hold no coordinates and no text, like the other tracking.

## Map clusters (`GET /api/v1/courses/map/clusters`)

Added 2026-12-11 for wide views: the map refuses a box over 1.5 x 2.0 degrees (`AREA_TOO_LARGE`), so a whole-Turkey view could show no pins. This endpoint answers with **counts per grid cell** instead of courses. Public like the map (no token, GET only, read only, on the public list in `SecurityConfig` and `OpenApiConfig`), **same rate-limit bucket `map-ip`**, **writes no `search_log` row and no impression**. No migration. Code: `service/search/CourseMapClusterService` (+ `impl`), `dto/search/CourseMapClustersResponse`, `ClusterZoomRequest`; the filters are the map's (`CourseSearchRequest`, `MapBoundsRequest`, `CourseFilters`), so they cannot drift. Tests: `search/MapClustersTest`, `search/MapClustersLimitsTest`.

- **Filters:** every filter of the map with the same meaning. `sort`, `page`, `size` and `includeOnline` are ignored; `online=true` (or `deliveryModes=ONLINE` alone) is 400 `ONLINE_NOT_ON_MAP`; the range checks (`INVALID_RANGE`, `LOCATION_INCOMPLETE`) apply.
- **`zoom` (required):** an integer 0 to 22, else 400 `VALIDATION_FAILED`. The cell is `80 / 2^zoom` degrees high and wide (zoom 5 = 2.5, zoom 6 = 1.25, zoom 8 = 0.3125). Zooms above 16 are used as 16 (about 0.0012 degrees), so the answer for 17 to 22 equals zoom 16.
- **Area (optional, at most one form):** none = everywhere; a bounding box (all four of `minLat`, `minLng`, `maxLat`, `maxLng`; only some is 400 `BOUNDS_INCOMPLETE`, `min` not below `max` is 400 `INVALID_RANGE`, outside the world range is `VALIDATION_FAILED`) with **no size limit**; or `cityId` / `districtId` / `neighborhoodId`; or `lat`, `lng`, `radiusKm` (same rules as the map). Two forms together is 400 `AREA_AMBIGUOUS`.
- **Visibility: exactly the map's.** Only venues with `show_exact_address = true` and `has_coordinates = true`, public courses (`PublicVisibility`: no draft, archived or hidden provider), no `ONLINE`, `TO_BE_AGREED`, `CLIENT_HOME` or `OUTDOORS` courses.
- **Grouping is done in the database** (one query, nothing is loaded row by row): the distinct venue points (`ST_Y` / `ST_X` of `location.geo`, as the map pins) with their distinct course count are grouped by `floor(lat / cell), floor(lng / cell)`. `lat` / `lng` are the **average of the distinct venue points** in the cell, `minLat`..`maxLng` their bounds, `courseCount` the distinct courses (a course has one venue), `venueCount` the distinct venue points.
- **The cap:** at most **500 clusters** (`kursbul.map.max-clusters`), largest `courseCount` first; when more exist the smallest are dropped and `truncated` is true. The top-level counts are the sums over the clusters of the answer.
- **Privacy:** counts and coordinates only; no course name, id, provider or venue data. The coordinates are those of venues that chose to show their exact address.

```json
{ "clusters": [ { "lat": 41.05, "lng": 28.92, "courseCount": 3, "venueCount": 2,
                  "minLat": 41.0, "minLng": 28.9, "maxLat": 41.1, "maxLng": 28.95 } ],
  "clusterCount": 1, "courseCount": 3, "venueCount": 2, "truncated": false }
```

How the client uses it: wide view (zoom about 10 or less, or when the map answers `AREA_TOO_LARGE`) shows these clusters as numbered circles; a tap zooms to the cluster bounds; once the view fits the map's limit it loads `GET /courses/map` for the pins and courses.

## Rate limits

Per IP (doc 13 mechanism, in memory), settings `kursbul.rate-limit.*`: **search 120 per minute** (`search-per-ip`, course and provider search share it), **map 60 per minute** (`map-per-ip`), **public pages 300 per minute** (`public-read-per-ip`), window `public-read-window` (1 minute). Over the limit: 429 `TOO_MANY_REQUESTS` with `Retry-After`.

## Performance

`V11` adds: the function `fold_tr`, trigram indexes on `fold_tr(name)` of course, provider, branch, sub-branch and alias (and `custom_branch_name`), partial indexes on published courses `(type, branch_id)` and `(published_at desc, id)`, `provider(provider_type)`, `course_disability_type(disability_type, course_id)`. The GiST indexes on `location.geo` and `district.centroid` and the foreign key indexes already exist (V1). A page of results costs **4 queries** (cards, count, sub-branches of the page, schedule slots of the page); the detail page about 5. Native parameterised SQL (`NamedParameterJdbcTemplate`), conditions added only for the filters given. Not benchmarked on a large data set yet.

## Error codes

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED` (a bad number, enum, date, size, text longer than 100 characters), `LOCATION_INCOMPLETE`, `SORT_NEEDS_LOCATION`, `SORT_NEEDS_QUERY`, `INVALID_RANGE`, `INVALID_REQUEST` (bad id in the path). Map only: `AREA_REQUIRED`, `AREA_AMBIGUOUS`, `BOUNDS_INCOMPLETE`, `AREA_TOO_LARGE`, `ONLINE_NOT_ON_MAP` |
| 404 | `COURSE_NOT_FOUND`, `PROVIDER_NOT_FOUND` |
| 429 | `TOO_MANY_REQUESTS` |

## Pictures in the answers (images step, V23, [doc 25](25-api-images.md))\n\n- `CourseCardResponse.thumbnailUrl` (search, map list rows `MapCourse.thumbnailUrl`, saved courses): the **first photo of the course, small size** (320 px wide JPEG), null when the course has no photo. It is read with the card query itself (a scalar sub-select), so there is no extra query per card.\n- The course page has `photos` (all, in order) and `venuePhotos` (the photos of the venue the course is held in, **only when that venue shows its exact address**, else an empty list). The provider page has `logo` (no `cover` since 2026-12-13) and, on each `venues[]` entry, `photos` (again only for a venue with `show_exact_address`; a hidden venue has an empty list).\n- All addresses are `R2_PUBLIC_BASE_URL/img/<uuid>/<size>.jpg`; the storage endpoint never appears. Photos of a draft or archived course, or of an inactive provider, are not reachable (the course page is 404 as before).\n\n## Filters in doc 04 that are not supported

- **None are missing** from the table in doc 04. Notes on how some are read: "Free / paid" and "Price range (+ billing period)": the billing period is not a filter, prices are compared as monthly equivalents; "Venue accessibility" uses AND; "Wheelchair-accessible venue" is the step-free-access answer; "Disability type" is the course's list.
- Not available because the data does not exist: **reviews and ratings** (so no rating sort), applicant height and weight, "remaining places".

## Decisions made where the docs were silent

- Paths: `/courses/search`, `/courses/{id}/public`, `/providers/search`, `/providers/{id}/public` (the `/public` suffix keeps them apart from the provider-scoped routes of doc 16).
- **Provider contact is public (owner decision Q60, 2026-12-03).** The provider's own `phone` and `email` are returned as `contact {phone, email}` on the provider public page and as `providerContact {phone, email}` in the provider block of the course page (never on cards). They are the provider's own public contact, filled in independently of any account: never a manager's or user's account email. The web UI must label them clearly as public contact details, and providers should be told so when they fill them in. Rate limits (public pages 300 per minute per IP) slow scraping.
- **Saved transit stops (decided 2026-12-05).** The course page has `transitStops [{stopName, mode, lineRefs, distanceM, wheelchair}]` and every provider page venue has the same `transitStops`: the stops saved on the venue, all confirmed by the provider (only what the provider keeps is stored). They are returned **only when the venue has `show_exact_address = true`**, otherwise the list is empty: stops would reveal the place of a venue that hides its address. Card lists do not carry stops.
- **Exact venue only on switch (Q61).** `exactVenue {label, addressLine, latitude, longitude}` (course card, course page, provider page course cards) and `venues[].exact` (provider page) appear only when the venue has `show_exact_address = true`; otherwise the field is null and no label, address or coordinates are in the body. Distance stays rounded to 0.1 km in both cases. The point inside `exactVenue` / `exact` is null without `has_coordinates`.
- **`provider.active` (Q62).** A new column (default true, switched by admins since step 9b, doc 23) is ANDed into public visibility; providers see it read-only in `ProviderResponse` and cannot change it (an `active` field in a request is a 400).
- `size` above 50 is a 400, `RELEVANCE` without `q` is a 400, `DISTANCE` without a point is a 400.
- `gender=ALL` means no filter; a sports-only filter (`para`, `tryoutRequired`) restricts results to sports courses.
- Unknown query parameters are ignored.
- Price conversion factors as in the price table (52/12 weeks per month, term length from the course dates).

## Deferred
- Reviews, "featured" placement (not planned), saved searches (a user-visible search history; the anonymous `search_log` is written, see below), `NEW_COURSE_MATCH` notifications, HTTP caching headers, a shared (Redis) rate limiter for several instances. A real provider status (pending / suspended) is still not built; `active` (admin switch, doc 23) is the only switch.

## Anonymous tracking (added in step 9a, doc 22)

Both public reads (search and course page; **not the map**, see "Courses on a map") are counted, without any personal data and without changing the answer (a failure of the counting is logged without data and ignored):

- A search (page 0 only, successful answers only) writes **one `search_log` row**: the place resolved to ids (city, district), the branch ids, the age and gender filters, the filters used (names and flags only) and the result count. The `q` text is **not stored**, only `hadText`. No latitude or longitude, no account, no IP.
- A search adds **one impression** per course card shown (batched upsert into `course_daily_counter`). The public course page adds **one page view**.
- Two public beacons, `POST /courses/{courseId}/events/contact-tap` and `/apply-start`, count the other two steps of the funnel (doc 22). They are public (POST only), 404 for anything not public, and limited per IP (`beacon-per-ip`, 60 per minute).

## Membership (step 10, [doc 27](27-api-membership.md))

While `kursbul.membership.enforce` is on, courses of a provider without a free period or a membership are **not public**: they vanish from search, the map, the public course and provider pages and the saved lists (404 on the pages), and applying to them is 404 `COURSE_NOT_FOUND`. It is one more SQL condition of the visibility rules above (`PublicVisibilitySql`, no extra query per card). Drafts and data are kept; the courses come back with a membership.
