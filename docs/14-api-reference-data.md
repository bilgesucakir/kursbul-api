# 14. API: reference data (read-only)

Area `reference` (`controller/reference`, `service/reference` + `service/reference/impl`, `dto/reference`). Code: `ReferenceDataController`, `ReferenceDataService`.

All endpoints are `GET`, return JSON and are **public** (no token needed, owner decision 2026-12-05): the public course search needs the cities, districts, neighborhoods and branches for its filters before anyone logs in. Nothing here is personal data. Per-IP rate limit `kursbul.rate-limit.public-read-per-ip` (300 / minute, the same limit as the public course and provider pages), bucket `reference-ip`; over the limit: 429. They return DTO records, never entities. Inactive branches, sub-branches and categories are left out.

| Endpoint | Response item | Order |
|---|---|---|
| `/api/v1/reference/cities` | `{id, slug, name, plateCode}` | plate code |
| `/api/v1/reference/cities/{cityId}/districts` | `{id, slug, name, centroid: {lat, lon} \| null}` | Turkish name order |
| `/api/v1/reference/districts/{districtId}/neighborhoods` | `{id, slug, name}` | Turkish name order |
| `/api/v1/reference/course-types` | `{type, nameTr, nameEn}` (SPORTS, ART, MUSIC, CRAFTS_HOBBIES, EDUCATION) | enum order |
| `/api/v1/reference/branch-categories?type=` | `{id, slug, type, nameTr, nameEn, sortOrder}` | type (enum order), then `sort_order` |
| `/api/v1/reference/branches?type=&categoryId=&featured=` | `{id, slug, categoryId, type, nameTr, nameEn, featured, subBranches: [{id, slug, nameTr, nameEn}]}` | Turkish `nameTr` order; sub-branches too |
| `/api/v1/reference/branches/{branchId}` | the branch shape plus `aliases: [string]` | n/a |
| `/api/v1/reference/disability-types` | `{type, nameTr, nameEn}` (the `DisabilityType` enum) | enum order |
| `/api/v1/reference/lesson-formats` | `{format, nameTr, nameEn}` (ONE_TO_ONE = Birebir, GROUP = Grup) | enum order |

All filters are optional and combine with AND. `type` is a `CourseType` name.

## Errors (body `{code, message}`)

| Status | Code | When |
|---|---|---|
| 404 | `CITY_NOT_FOUND` | unknown `cityId` |
| 404 | `DISTRICT_NOT_FOUND` | unknown `districtId` |
| 404 | `BRANCH_NOT_FOUND` | unknown `branchId` |
| 400 | `INVALID_COURSE_TYPE` | `type` is not a course type |
| 400 | `INVALID_REQUEST` | other unreadable input, e.g. `categoryId=abc` |

## Caching

Reference data changes through migrations (and, for branches, the admin route below), so it is cached in memory:

- `ReferenceDataService` builds each list on first use and keeps it in a `ConcurrentHashMap` until the app restarts (a deploy with a new migration restarts it). No cache library, no `@EnableCaching`, no expiry logic. Branches (with sub-branches and aliases) are one snapshot built from three queries and grouped in memory (no N+1); filters are applied to that snapshot. Unknown ids throw before anything is stored.
- Lists are sorted with a `java.text.Collator` for `tr-TR`, so Ç, Ğ, İ, Ö, Ş, Ü sort the Turkish way.
- Every response carries `Cache-Control: max-age=3600, public`: the lists are the same for everyone, so browsers and shared caches (Cloudflare) may keep them for an hour.
- Since 2026-12-10 the list also grows at runtime: `POST /api/v1/admin/custom-branches/promote` (doc 23 section 11) creates a branch or sub-branch from a "Diğer" name (Q13b: popular names used to be added by migration, now also by this route). `ReferenceDataService.evictBranches()` drops the `branches` and `branchCategories` snapshots after the commit, so the next read rebuilds them. The cities, districts and other lists never change at runtime. Browsers and Cloudflare may still serve the old list for up to the `max-age` hour.

## Tests

`ReferenceDataApiTest` (Testcontainers, MockMvc): 401 / 403, the counts (81 cities, 39 Istanbul districts, 23 categories, 4 music categories), centroid, Turkish order of Ç, filters, sub-branches, aliases, 404 and 400 codes, and the cache header.
