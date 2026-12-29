# 16. API: courses (provider side)

Status: built (branch `feature/courses`, API step 3). Schema: [12-data-model.md](12-data-model.md) section 6, migration `V10__courses.sql`. Requirements: [02-provider-and-course.md](02-provider-and-course.md), type rules in [research/course-types.md](research/course-types.md). Code: the area `course` (`controller/course`, `service/course` with `CourseService`, the pure rules in `util/course/CourseRules`, `dto/course`), plus `ProviderService.completeness` and `ActivityLogService`.

Every endpoint needs a logged-in account with a **verified email** (doc 13). JSON only, unknown fields are 400 `INVALID_REQUEST`. No `/me`: the provider id and the course id are in the path. Request bodies are explicit DTOs: the provider, status, publish time, "accepting applications" and ids can never be set through the course body.

## Permissions

| Action | OWNER | STAFF | Manager of another provider / USER | ADMIN |
|---|---|---|---|---|
| List, read | yes | yes | 403 `FORBIDDEN` | yes |
| Create, edit, delete, publish, unpublish, archive, duplicate, switch "accepting applications" | yes | yes | 403 `FORBIDDEN` | yes |

- OWNER and STAFF can do exactly the same here (doc 02: staff add, edit and delete courses).
- A random or foreign provider id answers **403 for everyone but an admin** (as in doc 15), so provider ids cannot be probed. A **course id of another provider used under my own provider id is 404 `COURSE_NOT_FOUND`**: a course is always looked up together with the provider id of the path.
- Courses are **not public yet**: guests and plain users cannot see them. Reading for users and search come in step 5.

## Endpoints

| Endpoint | Answer |
|---|---|
| `GET /api/v1/providers/{providerId}/courses?status=&type=&q=&sort=&page=0&size=20` | 200 `{items, page, size, totalElements, totalPages}`, newest change first (`updatedAt` desc) unless `sort` says otherwise: `NEWEST` (the default, `updatedAt` desc), `OLDEST`, `NAME_ASC`, `NAME_DESC` (Turkish order: ç sorts with c, ı and İ with i, ş with s; ties by the raw name, then the id). Any other value is 400 `INVALID_REQUEST`. `q` (up to 100 characters, 2026-12-27) keeps the courses whose name contains it, Turkish letters folded. `status` is `DRAFT`, `PUBLISHED` or `ARCHIVED`, `type` one of the five course types; without a filter **all** courses are listed (archived ones too). `size` 1 to 100, else 400 `VALIDATION_FAILED`. Items are summaries (`CourseSummaryResponse`): the list fields plus `onAdminHold` and `adminHoldNote` (the admin hold of [doc 23](23-api-admin.md), the same values as on the course page), `newApplicationCount` (applications to the course that no manager has opened yet, any status: the same rule as `unseen=true` in [doc 19](19-api-applications.md), the "new" badge) and `pendingJoinCount` (pending course joins that have not run out, [doc 31](31-api-course-joins.md)). Both counts come from one grouped query for the whole page, no query per course |
| `GET /api/v1/providers/{providerId}/courses/counts?type=` | 200 `{total, byStatus: {DRAFT, PUBLISHED, ARCHIVED}}`, every status present (0 when none), `total` their sum, the numbers of the list tabs. The optional `type` (one of the five course types, else 400) applies to all numbers. Same access as the list (OWNER, STAFF, admin); another provider's id is 403 |
| `POST /api/v1/providers/{providerId}/courses` | **201** course, always a `DRAFT` |
| `GET /api/v1/providers/{providerId}/courses/{courseId}` | 200 course |
| `PUT /api/v1/providers/{providerId}/courses/{courseId}` | 200 course. **Full replace**, needs `version`. Not for archived courses |
| `DELETE /api/v1/providers/{providerId}/courses/{courseId}` | 204 |
| `POST .../courses/{courseId}/publish` | 200 course (`DRAFT` to `PUBLISHED`) |
| `POST .../courses/{courseId}/unpublish` | 200 course (`PUBLISHED` back to `DRAFT`) |
| `POST .../courses/{courseId}/archive` | 200 course (`DRAFT` or `PUBLISHED` to `ARCHIVED`) |
| `POST .../courses/{courseId}/duplicate` | **201** new draft |
| `PUT .../courses/{courseId}/accepting-applications` `{accepting, version}` | 200 course |

## Lifecycle

```
DRAFT --publish--> PUBLISHED --unpublish--> DRAFT
  |                    |
  +------archive-------+--> ARCHIVED (end state; duplicate it to start again)
```

- **Create** makes a draft (`version` 0, `acceptingApplications` true). Drafts are not visible to anyone but the provider's managers.
- **Publish** needs a complete provider (`ProviderService.completeness`, doc 15): otherwise **409 `PROVIDER_INCOMPLETE`**, the message names what is missing (`PRIMARY_LOCATION` or `PRIMARY_LOCATION_OR_SERVICE_AREA`). A course is validated in full when it is saved, so publish re-checks only what can change afterwards: the provider's completeness and that the location mode is still allowed for the provider type (400 `LOCATION_MODE_NOT_ALLOWED`, for example after an individual became a club). Sets `publishedAt`. Publishing a course that is not a draft: 409 `INVALID_COURSE_STATE`.
- **Unpublish** goes back to `DRAFT` and clears `publishedAt`. Only for published courses (else 409 `INVALID_COURSE_STATE`). Applications already made stay (step 6). **Admin hold (V17, doc 23):** an admin takedown (`POST /admin/courses/{id}/unpublish`) also sets `admin_hold_at`; while it is set `publish` is **409 `COURSE_ON_ADMIN_HOLD`**, until an admin releases it. `CourseResponse` shows `onAdminHold` and `adminHoldNote` (the admin's reason, for the provider's team only; never public).
- **Archive** is for an ended course that has applications or history: it stays, can no longer be edited or switched on (409 `COURSE_ARCHIVED`), and `acceptingApplications` becomes false. Archiving twice: 409 `INVALID_COURSE_STATE`. An archived course can still be **duplicated**.
- **Edit** (`PUT`): a published course stays published. Every successful update bumps `version`, also when only the schedule, fees, sub-branches or disability types changed. "Accepting applications" is not part of the body and is kept as it is.
- **Duplicate**: a new `DRAFT` with the same content (schedule, fees, sub-branches, disability types, location included) and the name `"<name> (kopya)"` (the name is cut so that it still fits 150 characters). It is not published, has `version` 0 and accepts applications. Works for any status.
- **Delete**: a course without applications is deleted with its schedule, fees, sub-branches and disability types. **Any application (any status) gives 409 `COURSE_HAS_APPLICATIONS`**: archive it instead. (The requirement in doc 12 Q-DM3, "delete and keep applications as `COURSE_DELETED`", is therefore **not** used yet; it needs a product decision before step 6.)
- **Accepting applications** is switched by hand with `{accepting, version}`; it also works on drafts and does not touch the other fields.
- The `DEFAULT` plan has no course limit. `MAX_COURSES` is not checked yet (like `MAX_MANAGERS`): `EntitlementService` comes with the first limited plan.

### Optimistic locking
`PUT` and `accepting-applications` must send the version they read: a different one is **409 `STALE_VERSION`** and changes nothing, a missing one **400 `VERSION_REQUIRED`**. A race caught by the database gives the same 409. The state-change calls (publish, unpublish, archive, duplicate, delete) take no version: they check the current status instead.

## Fields (`CourseRequest`, create and update)

| Field | Rule |
|---|---|
| `version` | required on update, ignored on create |
| `type` | required: `SPORTS`, `ART`, `MUSIC`, `CRAFTS_HOBBIES`, `EDUCATION`. Always sent, also with a custom branch name |
| `lessonFormat` | required: `ONE_TO_ONE` or `GROUP` |
| `name` | required, at most 150 |
| `description` | at most 5000 |
| `branchId` / `customBranchName` | **exactly one** (400 `INVALID_BRANCH`). The branch must exist and be active (400 `UNKNOWN_BRANCH`) and **its category type must equal `type`** (400 `TYPE_BRANCH_MISMATCH`). A custom name (at most 80, trimmed) is "Other" typed by hand |
| `subBranchIds` | at most 10, **only with a `branchId`**, every one must exist, be active and belong to that branch (400 `SUB_BRANCH_MISMATCH`) |
| `para` | optional, default false. Sports only |
| `locationMode` | required: `VENUE`, `CLIENT_HOME`, `OUTDOORS`, `ONLINE`, `TO_BE_AGREED` |
| `locationId` | **required for `VENUE`** (400 `LOCATION_REQUIRED`), and must be a location **of this provider** (400 `UNKNOWN_LOCATION`, also for another provider's id); not allowed with another mode (400 `LOCATION_MODE_MISMATCH`) |
| `gender` | required: `ALL`, `MALE`, `FEMALE`. Only `SPORTS` may use `MALE` / `FEMALE` |
| `ageMin`, `ageMax` | 0 to 120. `ageMin` required for every type except `EDUCATION` (400 `AGE_REQUIRED`); `ageMax` empty = open ("18+"); `ageMin <= ageMax` (400 `INVALID_AGE_RANGE`). Not allowed for `EDUCATION` (400 `AGE_NOT_FOR_EDUCATION`) |
| `gradeMin`, `gradeMax`, `allGradeLevels` | `EDUCATION` only (400 `GRADES_EDUCATION_ONLY` otherwise). 1 to 12 = school grades (1. to 12. sinif), **13 = university**. Either `allGradeLevels: true` with both grades empty (400 `GRADES_INCONSISTENT`), or both grades given (400 `GRADES_REQUIRED`) with `gradeMin <= gradeMax` (400 `INVALID_GRADE_RANGE`) |
| `level` | optional: `BEGINNER`, `INTERMEDIATE`, `ADVANCED` |
| `tryoutRequired` | optional, default false. Sports only |
| `freeTrial` | optional, default false |
| `disabilityApproach` | required: `STANDARD`, `INCLUSIVE`, `DISABILITY_SPECIFIC` |
| `disabilityTypes` | at most 10. **At least one unless `STANDARD`** (400 `DISABILITY_TYPES_REQUIRED`); with `STANDARD` they must be empty (400 `DISABILITY_INFO_INCONSISTENT`) |
| `disabilityOtherText` | at most 200. **Required when `OTHER` is selected** (400 `DISABILITY_OTHER_TEXT_REQUIRED`), not allowed otherwise (400 `DISABILITY_INFO_INCONSISTENT`) |
| `adaptationsText` 1000, `companionAllowed`, `healthWarnings` 1000 | optional. **Health warnings are allowed for every type** |
| `healthReportRequired` | optional, default false. Information only. **Sports only** (owner: "to confirm") |
| `periodType` | required: `ALL_YEAR`, `SEASONAL`, `FIXED_DURATION` |
| `startDate`, `endDate` | required for `SEASONAL` / `FIXED_DURATION` (400 `PERIOD_DATES_REQUIRED`), `endDate >= startDate` (400 `INVALID_DATE_RANGE`); not allowed for `ALL_YEAR` (400 `PERIOD_DATES_NOT_ALLOWED`) |
| `scheduleSlots` | required, **1 to 21** `{dayOfWeek 1..7 (Monday = 1), startTime "HH:mm", endTime "HH:mm"}`. End after start (400 `INVALID_SCHEDULE`); no two slots on the same day may overlap (400 `SCHEDULE_OVERLAP`, back to back is fine). Returned sorted by day and start time |
| `free` | required |
| `priceAmount` | free: must be empty. Not free: **above 0** (400 `PRICE_REQUIRED`), at most 1 000 000 and 2 decimals (400 `VALIDATION_FAILED`; since 2026-12-29, 99 999 999.99 before) |
| `billingPeriod` | free: must be empty (400 `PRICE_INCONSISTENT`). Not free: **required** (400 `BILLING_PERIOD_REQUIRED`): `ONE_TIME`, `MONTHLY`, `PER_TERM`, `YEARLY`, `PER_SESSION` |
| `currency` | optional, default and only value `TRY` (400 `UNSUPPORTED_CURRENCY`) |
| `priceNotes` | at most 300 |
| `discountType`, `discountValue`, `discountEndsAt` | **Built (owner decision 2026-12-06, V26).** The kurum's own discount (**İndirim**) on this course's price, for display only (Kursbul takes no payment). `discountType`: `PERCENT` or `AMOUNT`, or empty for no discount (any other value is 400 `INVALID_REQUEST`). `discountValue`: `PERCENT` 1 to 99; `AMOUNT` above 0 and **below `priceAmount`** (TRY); at most 2 decimals; anything else is 400 `INVALID_DISCOUNT`. Type and value come together or both stay empty (400 `DISCOUNT_INCONSISTENT`; an end date without a discount is the same error). Not allowed on a free course (400 `DISCOUNT_ON_FREE_COURSE`, checked first). `discountEndsAt` is an optional date (`yyyy-MM-dd`, Europe/Istanbul): the discount is active **through that day**, after it it stops showing by itself and the full price is shown again (the fields stay stored; a past date is accepted when saving). Changing any of the three writes the activity `COURSE_DISCOUNT_CHANGED` with the field names only. The response adds the read-only `discountedPriceAmount` (2 decimals, rounded half up, same billing period; `null` without an active discount) and `hasActiveDiscount`. The word is **İndirim**; it is not the sponsor deals of doc 28 |
| `equipmentNeeded` | **required answer** |
| `equipmentProvided`, `equipmentBuy`, `equipmentRent` | when needed: **at least one true** (400 `EQUIPMENT_METHOD_REQUIRED`); more than one is allowed. When not needed, all must be empty or false and the text fields empty (400 `EQUIPMENT_INCONSISTENT`) |
| `equipmentDescription` | at most 500, **required when buy or rent** (400 `EQUIPMENT_DESCRIPTION_REQUIRED`) |
| `equipmentCostNote` | at most 200, optional ("about 3000 TRY to buy") |
| `hasOtherFees` | **required answer** |
| `otherFees` | at most 20 names (each at most 80), **names only, no amounts**. **At least one when `hasOtherFees`** (400 `OTHER_FEES_REQUIRED`); must be empty when not (400 `OTHER_FEES_INCONSISTENT`). Blank names are 400 `VALIDATION_FAILED` |
| `capacity` | optional, 1 to 100000 (total places; no "remaining" number) |
| `instructorCount` 1 to 200 (0 is refused since 2026-12-29; empty when not known), `instructorNames` 300 | optional |

Fields that are not allowed by a rule above are errors, **not silently ignored**, so a client bug cannot hide behind a default.

## Type-rule matrix (research/course-types.md)

| Field | SPORTS | ART, MUSIC, CRAFTS_HOBBIES | EDUCATION |
|---|---|---|---|
| Height / weight | **applications only (step 6)**: nothing on the course | | |
| `healthWarnings` | optional | optional | optional |
| `tryoutRequired` | yes | always false (400 `TRYOUT_SPORTS_ONLY`) | always false |
| `gender` | `ALL` / `MALE` / `FEMALE` | `ALL` only (400 `GENDER_SPORTS_ONLY`) | `ALL` only |
| `para` | yes | always false (400 `PARA_SPORTS_ONLY`) | always false |
| `healthReportRequired` | yes | always false (400 `HEALTH_REPORT_SPORTS_ONLY`) | always false |
| Who it is for | age range (`ageMin` required) | age range | **grades** (`gradeMin` + `gradeMax`, or `allGradeLevels`), no age |
| `locationMode = ONLINE` | yes | yes | yes |

Every row except height / weight is **also a CHECK constraint** in V10 (`ck_course_sports_only`, `ck_course_age_by_type`, `ck_course_grades`), so a bug in the service cannot store a wrong row.

### Where it happens, per provider type (doc 02)
| Mode | CLUB, SCHOOL, MUNICIPALITY | INDIVIDUAL |
|---|---|---|
| `VENUE` (a location of this provider) | yes | yes |
| `ONLINE` | yes | yes |
| `CLIENT_HOME`, `OUTDOORS`, `TO_BE_AGREED` | no (400 `LOCATION_MODE_NOT_ALLOWED`) | yes |

## Response (`CourseResponse`)
All request fields plus: `id`, `version`, `providerId`, `status`, `branch {id, slug, nameTr, nameEn}`, `subBranches [..]`, `scheduleSlots`, **`sessionsPerWeek`** (number of slots) and **`hoursPerWeek`** (sum of the slot lengths, 2 decimals), `discountedPriceAmount` and `hasActiveDiscount` (see the discount row above), `acceptingApplications`, `publishedAt`, `createdAt`, `updatedAt`. Empty values are returned as `null`. The list returns `CourseSummaryResponse` (id, version, status, type, lessonFormat, name, branch, custom branch name, location mode, age or grade range, price fields (with `discountedPriceAmount` and `hasActiveDiscount`), accepting flag, publish and update times).

## Location deletion (doc 15 rule, built here)
Deleting a location that a course uses is **409 `LOCATION_IN_USE`** while any course that is not archived (draft or published) uses it. Archived courses are history and do not block: they are **detached** (`location_id` null, `locationMode` becomes `TO_BE_AGREED`) in the same transaction, because `course.location_id` has no cascade. Duplicating or editing such a course later may therefore need a new location (a club must pick a venue).

## Activity log (doc 11)
Written in the same transaction, by `ActivityLogService`: `COURSE_CREATED` (`{"type": ..}`), `COURSE_UPDATED` (**names of the changed fields only**, `{"fields": ["name", "ageMax"]}`; also used for the accepting switch with `["acceptingApplications"]`), `COURSE_PUBLISHED`, `COURSE_UNPUBLISHED`, `COURSE_ARCHIVED`, `COURSE_DELETED`, `COURSE_DUPLICATED` (`{"sourceCourseId": ..}`), `COURSE_DISCOUNT_CHANGED` (**field names only**, `{"fields": ["discountType", "discountValue"]}`; written in addition to `COURSE_UPDATED` when an update changes a discount field, which then lists only the other fields). Target type `COURSE`, actor role `OWNER`, `STAFF` or `ADMIN`. No course names, descriptions, prices or other values.

## Error codes (new in this step)

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST`, `VERSION_REQUIRED`, `INVALID_BRANCH`, `UNKNOWN_BRANCH`, `TYPE_BRANCH_MISMATCH`, `SUB_BRANCH_MISMATCH`, `LOCATION_REQUIRED`, `UNKNOWN_LOCATION`, `LOCATION_MODE_MISMATCH`, `LOCATION_MODE_NOT_ALLOWED`, `TRYOUT_SPORTS_ONLY`, `GENDER_SPORTS_ONLY`, `PARA_SPORTS_ONLY`, `HEALTH_REPORT_SPORTS_ONLY`, `GRADES_EDUCATION_ONLY`, `GRADES_REQUIRED`, `GRADES_INCONSISTENT`, `INVALID_GRADE_RANGE`, `AGE_REQUIRED`, `AGE_NOT_FOR_EDUCATION`, `INVALID_AGE_RANGE`, `DISABILITY_TYPES_REQUIRED`, `DISABILITY_OTHER_TEXT_REQUIRED`, `DISABILITY_INFO_INCONSISTENT`, `PERIOD_DATES_REQUIRED`, `PERIOD_DATES_NOT_ALLOWED`, `INVALID_DATE_RANGE`, `INVALID_SCHEDULE`, `SCHEDULE_OVERLAP`, `PRICE_REQUIRED`, `PRICE_INCONSISTENT`, `BILLING_PERIOD_REQUIRED`, `UNSUPPORTED_CURRENCY`, `EQUIPMENT_INCONSISTENT`, `EQUIPMENT_METHOD_REQUIRED`, `EQUIPMENT_DESCRIPTION_REQUIRED`, `OTHER_FEES_REQUIRED`, `OTHER_FEES_INCONSISTENT`, `INVALID_DISCOUNT`, `DISCOUNT_INCONSISTENT`, `DISCOUNT_ON_FREE_COURSE` |
| 403 | `FORBIDDEN`, `EMAIL_NOT_VERIFIED` |
| 404 | `COURSE_NOT_FOUND`, `PROVIDER_NOT_FOUND` (admin only) |
| 409 | `STALE_VERSION`, `PROVIDER_INCOMPLETE`, `COURSE_ON_ADMIN_HOLD`, `INVALID_COURSE_STATE`, `COURSE_ARCHIVED`, `COURSE_HAS_APPLICATIONS`, `COURSE_HAS_STUDENTS` (V29, doc 30), `LOCATION_IN_USE` |

## Security notes
- **IDOR:** see Permissions. Tests cover STAFF, another provider's owner, a plain user, an admin, random provider and course ids, and a course id of another provider under my own provider id.
- **Mass assignment:** explicit request record; `status`, `providerId`, `publishedAt`, `acceptingApplications` are unknown fields (400).
- **Injection / XSS:** parameterised queries only (Spring Data, Criteria for the list filters); text fields are plain text, the API returns JSON only. The list `sort` is an enum (`NEWEST`, `OLDEST`, `NAME_ASC`, `NAME_DESC`) mapped to fixed orders in the service; a client never names a column.
- Logs and the activity log never hold course text.

## Deferred
- **Public / user reading** (a published course page, search, "near me", filters): step 5.
- **Applications** (step 6, built: [doc 19](19-api-applications.md)): `acceptingApplications`, `tryoutRequired` and `healthWarnings` are read there, height and weight are asked there. `COURSE_HAS_APPLICATIONS` and, since M1, `COURSE_HAS_STUDENTS` ([doc 30](30-api-students.md): any enrolment, open or ended) block deletion.
- **Plan limit** `MAX_COURSES` (and the other feature keys): with the first limited plan.
- **Course images**: built in the images step (V23): up to 8 ordered photos per course, `POST/DELETE /providers/{p}/courses/{c}/photos[/{imageId}]` and `PUT .../photos/order`, owner and STAFF. `CourseResponse.photos`. See [doc 25](25-api-images.md). Duplicating a course does not copy its photos.
- Provider pages show "branches offered" derived from the courses (doc 12 section 3): not exposed yet.

## Tests
`course/CourseApiTest` (Testcontainers PostGIS, MockMvc, helpers in `support/ProviderTestBase`): a full sports draft, EDUCATION with grades, MUSIC online, custom branch, every type-rule violation, branch / sub-branch / location checks, no-address modes, schedule, period, price, equipment, fees and disability rules, publish blocked then allowed, unpublish, archive, duplicate, accepting switch, optimistic locking, listing and paging, permissions (STAFF, strangers, admin, id probing), delete with and without applications, location in use, activity log rows.

## Membership (step 10, [doc 27](27-api-membership.md))

While `kursbul.membership.enforce` is on, `POST .../courses/{id}/publish` needs an active membership (paid or in its free month) or a grace period (else 403 `MEMBERSHIP_REQUIRED`) and stops at `MAX_COURSES` published courses (403 `PLAN_LIMIT_REACHED`; STARTER 10, PRO unlimited). Drafts and editing are always allowed. Courses above a limit stay published after a downgrade.
