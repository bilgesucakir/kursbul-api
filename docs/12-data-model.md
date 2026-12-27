# 12: Data Model (Phase 2)

The entities, fields and relations behind docs 01–11. **PostgreSQL + PostGIS on Neon**, accessed from Spring Boot (JPA / JDBC), with Flyway migrations.

> Status: **all Phase 2 questions answered (2026-11-28)**, pending a final review. Not a migration yet. Names are indicative. Types are Postgres types.

---

## 0. Conventions

| Topic | Decision (proposed) | Why |
|---|---|---|
| Primary keys | `uuid`, **UUIDv7 generated in the app**. Exceptions: reference tables (`city`, `district`, `branch_category`, `branch`, `sub_branch`, `branch_alias`) use `int` identity ids (small, seeded, public, and `search_log.branch_ids` is `int[]`); `activity_log` and `search_log` use `bigint` identity | Non-guessable in URLs (a second layer behind ownership checks); v7 is time-ordered, so index inserts stay fast |
| Timestamps | `timestamptz`, stored in UTC. Every table has `created_at`, and mutable tables `updated_at` | One time zone in the DB; the client shows Europe/Istanbul |
| Optimistic locking | `version int` on entities edited by several people (provider, course, location, application) | Two managers editing the same course don't silently overwrite each other |
| Enums | `varchar` + `CHECK`, mapped to Java enums | Adding a value is a simple migration (Postgres `ENUM` types are awkward to change) |
| Money | `numeric(10,2)` + `currency char(3)` (default `TRY`) | No floating point for money |
| Text limits | Every text column has a max length (`varchar(n)` or a `CHECK`) | Matches the validation rule in the attack checklist |
| Deletion | **Hard delete** with `ON DELETE CASCADE` where data belongs to a parent. No general soft delete. | KVKK expects real deletion (doc 07). Exceptions are named explicitly. |
| Age | Never stored. Computed from `birth_date` | Doc 03 |
| Geo | `geography(Point, 4326)` + GiST index | "Near me" with `ST_DWithin` in metres |
| Names | Tables `snake_case` singular (`course`), FK columns `<table>_id` | |

---

## 1. Overview diagram

```mermaid
erDiagram
    ACCOUNT ||--o{ AUTH_IDENTITY : "signs in with"
    ACCOUNT ||--o{ REFRESH_TOKEN : has
    ACCOUNT ||--o{ DEVICE_TOKEN : has
    ACCOUNT ||--o{ PROVIDER_MEMBER : "is manager via"
    PROVIDER ||--o{ PROVIDER_MEMBER : "has managers"
    PROVIDER }o--|| PLAN : "is on"
    PLAN ||--o{ PLAN_ENTITLEMENT : grants
    PROVIDER ||--o{ LOCATION : has
    PROVIDER ||--o{ COURSE : offers
    PROVIDER ||--o{ IMAGE : has
    LOCATION ||--o{ LOCATION_ACCESSIBILITY : answers
    LOCATION ||--o{ LOCATION_TRANSIT_STOP : near
    LOCATION }o--|| DISTRICT : in
    DISTRICT }o--|| CITY : in
    COURSE }o--o| LOCATION : "takes place at"
    COURSE }o--o| BRANCH : "is a"
    COURSE ||--o{ COURSE_SCHEDULE_SLOT : "meets at"
    COURSE ||--o{ COURSE_OTHER_FEE : lists
    COURSE ||--o{ APPLICATION : receives
    ACCOUNT ||--o{ APPLICATION : submits
    APPLICATION ||--o| APPLICATION_HEALTH : "sensitive part"
    COURSE ||--o{ ANNOUNCEMENT : "space has"
    COURSE ||--o{ COURSE_EVENT : "space has"
    COURSE ||--o{ REVIEW : "is reviewed in"
    PROVIDER ||--o{ CONVERSATION : chats
    ACCOUNT ||--o{ CONVERSATION : chats
    CONVERSATION ||--o{ MESSAGE : contains
    PROVIDER ||--o{ ACTIVITY_LOG : "history of"
```

---

## 2. Accounts and authentication

### `account`
One row per person. **One account = one type** (doc 01).

| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| account_type | varchar | `USER` \| `PROVIDER_MANAGER` \| `ADMIN`. Set at sign-up, never changeable through the API |
| email | citext UNIQUE NOT NULL | Login + notifications |
| email_verified_at | timestamptz | Must be set before applying / creating a provider (attack checklist §11d) |
| first_name, last_name | varchar(100) NOT NULL | |
| phone | varchar(20) | E.164 format |
| birth_date | date NOT NULL | 18+ check at sign-up (`CHECK` can't do "today", so it's validated in the service) |
| status | varchar | `ACTIVE` \| `DISABLED` (admin) |
| language | varchar(2) NOT NULL default `TR` | **V19.** `TR` \| `EN` (`ck_account_language`). The language of every email to this account, one language only. Set through the profile update (doc 17) |
| token_version | int NOT NULL default 0 | Bumped on password change / "log out everywhere", which invalidates old access tokens |
| home_city_id, home_district_id, home_neighborhood_id | FK, nullable | Users: location preference (search default + "course near you" notifications). Mahalle optional |
| created_at, updated_at | | |

### `auth_identity`
How the account signs in. One account can have several (email + Google, doc 08).

| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| account_id | FK → account, cascade | |
| method | varchar | `EMAIL_PASSWORD` \| `GOOGLE` \| `APPLE` |
| subject | varchar | Google / Apple user id (`sub`); for email it's the email |
| password_hash | varchar | Only for `EMAIL_PASSWORD`: Argon2id (doc 13) |
| provider_email | citext | V8. Email reported by Google / Apple. Null for `EMAIL_PASSWORD` |
| provider_refresh_token_enc | varchar(1024) | V8. Apple refresh token, AES-256-GCM encrypted (`FieldEncryptor`, key version prefix) |
| last_used_at | timestamptz | V8. Last sign-in with this identity |
| UNIQUE (method, subject) | | |

### `refresh_token`
| id, account_id (cascade), **token_hash** (never the token itself; HMAC-SHA256 of the token with a server pepper), family_id (for rotation / reuse detection), expires_at, revoked_at, created_at, **used_at** (set when rotated; V8), **device_label** varchar(100) (optional, client supplied; V8) |

### `one_time_code`
Email verification, password reset, deletions and email change (login checklist §6).
| id, account_id (cascade), purpose (`VERIFY_EMAIL` \| `RESET_PASSWORD` \| `DELETE_ACCOUNT` \| `DELETE_PROVIDER`; added in V8 and V9; `EMAIL_CHANGE_OLD` \| `EMAIL_CHANGE_NEW` in V19), code_hash, expires_at, used_at, failed_attempts, **new_email** citext (V19, only for `EMAIL_CHANGE_NEW`: the address the code was made for; cleared when the code is used) |

**V19 (KVKK and settings step, 2026-12-05)** also adds the indexes `ix_one_time_code_expires_at (expires_at)` and `ix_conversation_last_message_at (last_message_at)` for the clean-up job. **Sessions are not a table:** a session is a `refresh_token` family (`family_id`); it is active while its newest token is unused, not revoked and not expired. No IP is stored anywhere.

### `device_token`
Push notification targets.
| id, account_id (cascade), platform (`IOS` \| `ANDROID` \| `WEB`), token (unique), last_seen_at |

### `consent_record`
KVKK consents with the version of the text the person agreed to (docs 07, 11).
| id, account_id (cascade), application_id (nullable, cascade), consent_type (`PRIVACY_NOTICE` \| `TERMS` \| `HEALTH_DATA` \| `GUARDIAN_FOR_MINOR` …), text_version, given_at, withdrawn_at |
Each row stores the version of **its own text** (since 2026-12-06: privacy notice, health consent and guardian declaration have their own versions, doc 26). Account-level rows (`application_id` null, `TERMS` and `PRIVACY_NOTICE`) are added again, never changed, when the account accepts a new version. `withdrawn_at` is set when the health data consent is withdrawn; the row is kept as proof. No migration.

### User preferences
- `account_branch_interest` (account_id, branch_id), PK both. Interested branches (doc 03).
- `notification_preference` (account_id, notification_type, channel `PUSH`\|`EMAIL`, enabled), PK (account_id, notification_type, channel). Missing row = default.
- `saved_course` (account_id, course_id, saved_at), PK (account_id, course_id). The courses an account saved to apply later (V21, section 8b).

---

## 3. Providers

### `provider`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| provider_type | varchar NOT NULL | `CLUB` \| `SCHOOL` \| `MUNICIPALITY` \| `INDIVIDUAL`. Drives the per-type rules (doc 02) |
| name | varchar(150) NOT NULL | |
| description | varchar(5000) | |
| phone, email | varchar | **`CHECK (phone IS NOT NULL OR email IS NOT NULL)`** |
| website | varchar(300) | `http(s)` only (validated) |
| social_links | jsonb | `{ "instagram": "…", … }`, validated URLs |
| working_hours_text | varchar(300) | **The note ("Ek not")**, optional free text, e.g. "Arife günleri 13:00'e kadar". The structured hours are in `provider_working_day` and `public_holidays_closed` (V32); older providers keep their former free text here |
| public_holidays_closed | boolean | (V32) Public holidays (resmi tatiller): true = closed, false = open, null = no structured hours set. Set together with the seven `provider_working_day` rows |
| age_min, age_max | smallint | General range (optional) |
| activities_text | varchar(2000) | Camps, tournaments… |
| active_athlete_count | int | Self-reported |
| works_with_disabilities | boolean | Optional (null = not answered) |
| disability_approach | varchar | `INCLUSIVE` \| `DISABILITY_SPECIFIC` \| `BOTH` (provider level) |
| staff_experience_text, disability_notes | varchar(2000) | |
| disability_other_text | varchar(200) | The text for "Other" in the disability types. Required if `OTHER` is selected (service rule) |
| plan_id | FK → plan NOT NULL | Default plan in the first release |
| active | boolean NOT NULL default true | Q62: admin switch, ANDed into public visibility; read-only for providers (V12) |
| monthly_summary_email | boolean NOT NULL default true | **V18.** The provider's owners get the PDF summary report by email each month ([doc 24](24-api-exports.md) section 7). Default on; editable by OWNER or admin with the provider update |
| created_at, updated_at, version | | |

**Branches offered** are **derived** from the provider's courses (not stored), so they can't drift.

### `provider_member`
Managers of a provider and their level (doc 02).
| provider_id (cascade), account_id (cascade), role (`OWNER` \| `STAFF`), created_at. PK (provider_id, account_id) |

- Rule: at least one `OWNER` per provider (checked in the service; the last owner can't be removed or demoted).
- ✅ **Q-DM1 (decided 2026-11-28): one provider per manager account**, enforced with `UNIQUE (account_id)`. Someone working for two clubs uses two accounts.
- ✅ **Q-DM5:** when a provider is deleted, its manager accounts **stay**, as accounts with no provider. The owner can then **open a new provider** (still only one at a time).

### `provider_invitation` (added in V9)
Manager invitations (doc 15). Created because "invite by email" needs somewhere to keep the open invite until the invitee accepts.
| id, provider_id (cascade), email (citext), role (`OWNER` \| `STAFF`), token_hash varchar(128) UNIQUE, invited_by → account (set null), expires_at (7 days), accepted_at, revoked_at, created_at |

- `token_hash` is `HMAC-SHA256(TOKEN_PEPPER)` of the raw 32-byte token (purpose label `provider-invitation`), like refresh tokens. The raw token only goes into the email.
- `CHECK (accepted_at IS NULL OR revoked_at IS NULL)`. **Partial unique index** `(provider_id, email) WHERE accepted_at IS NULL AND revoked_at IS NULL`: one open invitation per provider and address (inviting again revokes the old one first).
- **V9 also** seeds the plan `DEFAULT` ("Varsayılan") with all eight feature keys enabled and no limits, and adds `DELETE_PROVIDER` to the `one_time_code.purpose` CHECK.

### `provider_key_person`
Founders / key people (optional).
| id, provider_id (cascade), name, title, phone, email, sort_order |

### `provider_disability_type`
| provider_id (cascade), disability_type (enum). PK both |

### `provider_service_area`
Individuals without a venue (doc 02).
| provider_id (cascade), district_id. PK both |

### `image`
Logo, course photos and venue photos, stored in R2 ([doc 25](25-api-images.md), **V23**; the first draft of this table from V1 was never used and V23 replaces it, together with `provider.logo_image_id`: the logo is now a row here).
| id, kind (`PROVIDER_LOGO` \| `COURSE_PHOTO` \| `LOCATION_PHOTO`; `PROVIDER_COVER` was removed in **V37**, 2026-12-13), provider_id (cascade), course_id (cascade, nullable), location_id (cascade, nullable), position (0-based, the order within a course or a venue), width, height (of the stored picture), base_key (unique; the random R2 folder `img/<uuid>`), content_type (`image/jpeg` | `image/png`), created_at, created_by (account, set null) |

Rules in the database: `ck_image_parent` ties the kind to its parent (logo: provider only; course photo: a course; venue photo: a location); a provider has at most one logo (`uq_image_provider_single`, partial unique index). The limit of 8 per course or venue is enforced by the service under a row lock on the parent.

### `image_deletion`
The queue of R2 key prefixes to delete (**V23**). A trigger on `image` (after delete, per row) inserts `base_key || '/'` for **every** deleted row, so a delete route, a replaced logo, an admin removal and every cascade (course, location, provider, or the provider's account deletion) are all covered. The upload code also queues the files of an upload whose row could not be saved. `ImageDeletionJob` works the queue off and removes a row only after its files are gone.
| id (identity), key_prefix varchar(120), queued_at, attempts, last_attempt_at |

---

## 4. Locations and reference geography

### `city`, `district`, `neighborhood`
Seeded reference data, **stored in our own database** (no external calls at runtime): Turkish provinces (*il*), districts (*ilçe*) and neighbourhoods (*mahalle*). Villages (*köy*) are not included (decided 2026-11-29).

| Table | Columns | Notes |
|---|---|---|
| `city` | id int, **plate_code** smallint UNIQUE (1–81), name, slug | 81 rows. Plate code is the official province code |
| `district` | id int, city_id, name, slug, centroid geography(Point,4326) nullable | 973 rows. `centroid` = a representative point (usually the district seat) from **GeoNames (CC BY 4.0)**, seeded for all 973 in `V6__…` (2026-11-30, generator `tools/district-centres/`). Used for service-area matching in "near me" |
| `neighborhood` | id int, district_id FK, name, slug, UNIQUE (district_id, slug) | **32,354 rows** (seeded 2026-11-29). `name` is stored **without** the "Mahallesi" suffix (e.g. "Caferağa"); the UI adds "Mah.". Mahalle of a *belde* are included; if a plain name repeats inside a district, the belde is appended: "Cumhuriyet (Kömür)" |

- **Source (2026-11-29):** `ferhat-mousavi/turkiye-il-ilce-mahalle-koy`, file `turkiye-il-ilce-mahalle-koy.json` (MIT), derived from `melihkorkmaz/il-ilce-mahalle-geolocation-rest-api` (MIT). Attribution in `NOTICE`. The other file in that repo was rejected: it lacks İstanbul, and its upstream has no licence.
- **Spelling fix:** the source lowercased Turkish capitals with a non-Turkish rule. A plain `i` was originally `ı` ("Kadiköy" → Kadıköy), and `i` + combining dot (U+0307) was originally `i` ("Beşi̇ktaş" → Beşiktaş). Names are restored with that rule, then province and district names are checked against an official 81 / 973 list.
- Loaded by a Flyway migration (`V2__…`). The generator script is kept in the repo, so the data can be rebuilt or updated.
- `location.neighborhood_id` and `account.home_neighborhood_id`: **optional** FKs (more precise address / home area). Search stays at district + distance level, so a missing neighbourhood never breaks search.

### `location`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| provider_id | FK, cascade | |
| label | varchar(100) | "Kadıköy branch" |
| address_line | varchar(300), nullable | Optional street address. Needed (check constraint) when `show_exact_address` is true |
| district_id | FK NOT NULL | (city via district) |
| neighborhood_id | FK → neighborhood NOT NULL in the API | Mandatory mahalle in the API (the column stays nullable for old rows). Must belong to `district_id` (service rule) |
| geo | geography(Point,4326) NOT NULL | GiST index. Optional in the API: without coordinates the district centroid is stored |
| show_exact_address | boolean NOT NULL default false | Q61: public outputs show label, address and coordinates only when true (V12) |
| has_coordinates | boolean NOT NULL default false | V22: true when `geo` is a point the provider placed (typed, or suggested from the address and dragged on the map), false when `geo` is only the district centre. Set on every save: true only when the request carried latitude and longitude. The API refuses `show_exact_address = true` without it (400 `COORDINATES_REQUIRED`); rows from before V22 may still have `show_exact_address` true and `has_coordinates` false (they keep working but are not on the public map and need coordinates on their next update). Backfill in V22: true where `geo` is not within 1 m of the district centroid. The public map and the transit suggestions use it |
| is_primary | boolean | Partial unique index: one primary per provider |
| created_at, updated_at, version | | |

### `location_accessibility`
**Answering every feature is required, having it is not** (doc 02). It's a table, not columns, because "the list can grow".
| location_id (cascade), feature (`STEP_FREE_ACCESS` \| `LIFT_OR_SINGLE_FLOOR` \| `ACCESSIBLE_TOILET` \| `ACCESSIBLE_CHANGING_ROOM` \| `ACCESSIBLE_PARKING`), available boolean NOT NULL. PK (location_id, feature) |

- The service rejects saving a location unless **every active feature** has a row.
- When a new feature is added later, existing locations show "please answer the new question" to their provider. Search treats a missing answer as "unknown".
- `location.other_accessibility_text varchar(500)` holds the free-text "other measures".

### `location_transit_stop`
Nearby public transport (research doc).
| id, location_id (cascade), stop_name, mode (`METRO` \| `BUS` \| `TRAM` \| `FERRY` \| `TRAIN` \| `OTHER`), line_refs text[] (e.g. `{M4}`, `{500T,19}`), distance_m int, wheelchair (`YES` \| `NO` \| `UNKNOWN`), source (`OSM` \| `GTFS` \| `MANUAL`), confirmed_by_provider boolean, refreshed_at |

`source` is `MANUAL` (typed by the provider), `OSM` (taken over by the client from map data, see doc 15 "Transit stop suggestions (client side)"; `refreshed_at` is the moment the provider confirmed it) or `GTFS` (reserved, not used). Every saved row has `confirmed_by_provider = true`: only what the provider keeps is stored. Nothing is stored about the OSM element itself (no OSM id column), so "already added" is matched by stop name and mode.

---

## 5. Branches

### `branch_category`, `branch`, `sub_branch`
Admin-managed fixed list (doc 02). Seeded in V3 from [research/branch-list.md](research/branch-list.md) (9 categories, 64 branches, 88 sub-branches), extended in V4 and V5 (sports) and V7 (the four new course types: 22 categories, 152 branches, 116 sub-branches, 83 aliases in total) and V24 (squash, ayak tenisi, the new CRAFTS_HOBBIES category Akıl ve Zeka Oyunları with satranç moved into it and zeka oyunları with 5 sub-branches, Klinik Pilates renamed Sağlık için Pilates, 12 aliases: now 23 categories, 155 branches, 121 sub-branches, 95 aliases). The five course types and the full new list are in [research/course-types.md](research/course-types.md).

**Hierarchy: type → category → branch → sub-branch.** The type (`SPORTS`, `ART`, `MUSIC`, `CRAFTS_HOBBIES`, `EDUCATION`; enum `CourseType`) is stored on `branch_category.type`, not on the branch.
| branch_category: id, slug, name_tr, name_en, **type varchar(30) NOT NULL** (CHECK in the five types; index), sort_order, active · branch: id, category_id (FK, not null), slug, name_tr, name_en, featured, active · sub_branch: id, branch_id, slug, name_tr, name_en, active |

- `branch_category` groups branches for browsing in the UI and carries the course `type`. The 9 original categories are `SPORTS`; `sort_order` restarts at 10 for each type. `branch.featured` is the star marker (popular for children's courses).
- Trigram (`pg_trgm`) GIN indexes on `branch.name_tr` and `sub_branch.name_tr` for text search.

### `branch_alias`
Search aliases: everyday words people type that differ from the branch name ("jimnastik" → Cimnastik, "pt" → Kişisel Antrenörlük, "reformer" → Reformer Pilates).
| id, branch_id (FK, cascade), sub_branch_id (FK nullable, cascade; set when the alias is for a sub-branch), alias varchar(100) |

- Unique `(branch_id, sub_branch_id, alias)` with `NULLS NOT DISTINCT`. `alias` is stored **lowercase** (CHECK) and not blank (CHECK). Trigram GIN index on `alias`.
- Aliases are written in lowercase Turkish with the correct characters. The search code will also fold Turkish characters later (ç→c, ğ→g, ı→i, ö→o, ş→s, ü→u), so "kisisel antrenman" matches too.
- No Zumba anywhere (owner decision); "crossfit" exists only as an alias of Fonksiyonel Antrenman.

**"Other" branches** are typed by hand on the course: `course.branch_id` is null and `course.custom_branch_name` is filled (`CHECK` exactly one of the two). The admin can later promote a popular custom name into `branch` and remap the courses.

---

## 6. Courses

### `course`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| provider_id | FK, cascade | |
| type | varchar(30) NOT NULL | `SPORTS` | `ART` | `MUSIC` | `CRAFTS_HOBBIES` | `EDUCATION` (CHECK; index). Repeated here so a course with a custom branch name (no `branch_id`) can still be filtered by type. **The service must keep it equal to the type of the branch's category** |
| lesson_format | varchar(30) NOT NULL | `ONE_TO_ONE` ("özel ders", Birebir) | `GROUP` (Grup) (CHECK). Applies to every type |
| status | varchar | `DRAFT` | `PUBLISHED` | `ARCHIVED` (✅ Q-DM2: providers save a draft, not visible in search, then publish it themselves; `ARCHIVED` added in V10: ended, kept, not editable) |
| name | varchar(150) NOT NULL | |
| description | varchar(5000) | |
| branch_id | FK nullable | ┐ exactly one of these (CHECK) |
| custom_branch_name | varchar(80) | ┘ |
| is_para | boolean NOT NULL | Para / adapted flag |
| location_mode | varchar NOT NULL | `VENUE` \| `CLIENT_HOME` \| `OUTDOORS` \| `ONLINE` \| `TO_BE_AGREED` |
| location_id | FK nullable | Required when `location_mode = VENUE` (CHECK) |
| **Audience** | | |
| gender | varchar NOT NULL | `ALL` \| `MALE` \| `FEMALE` |
| age_min | smallint | **Required for every type except EDUCATION, where it must be null** (V10 `ck_course_age_by_type`) |
| age_max | smallint | null = open ("18+"). CHECK age_max ≥ age_min. Null for EDUCATION |
| grade_min, grade_max | smallint | **EDUCATION only (V10):** 1–12 = school grades, 13 = university; both set, `grade_max ≥ grade_min`. Both null when `all_grade_levels` (`ck_course_grades`) |
| all_grade_levels | boolean NOT NULL default false | **EDUCATION only (V10):** "all levels". A boolean (not a fake range 1–13) so it stays distinguishable and searchable |
| level | varchar | `BEGINNER` \| `INTERMEDIATE` \| `ADVANCED` (optional) |
| tryout_required | boolean NOT NULL | |
| free_trial | boolean NOT NULL default false | |
| **Disability and health** | | |
| disability_approach | varchar NOT NULL | `STANDARD` \| `INCLUSIVE` \| `DISABILITY_SPECIFIC` |
| disability_other_text | varchar(200) | The text for "Other" in the course's disability types. Required if `OTHER` is selected (service rule) |
| adaptations_text | varchar(1000) | |
| companion_allowed | boolean | |
| health_warnings | varchar(1000) | Shown prominently + must be acknowledged |
| health_report_required | boolean NOT NULL | Info only |
| **Time** | | |
| period_type | varchar NOT NULL | `ALL_YEAR` \| `SEASONAL` \| `FIXED_DURATION` |
| start_date, end_date | date | Required for SEASONAL / FIXED_DURATION (CHECK) |
| **Price** | | |
| is_free | boolean NOT NULL | |
| price_amount | numeric(10,2) | Free: null. Not free: above 0 (V10 `ck_course_price_free`, `ck_course_price_paid`) |
| currency | char(3) default 'TRY' | |
| billing_period | varchar | `ONE_TIME` \| `MONTHLY` \| `PER_TERM` \| `YEARLY` \| `PER_SESSION`. Null when free, required when not free (V10) |
| price_notes | varchar(300) | |
| discount_type | varchar(20) | **V26.** `PERCENT` or `AMOUNT`, null = no discount (`ck_course_discount_type`). Display only, doc 16 |
| discount_value | numeric(10,2) | **V26.** Percent 1 to 99 (`ck_course_discount_percent`) or an amount above 0 and below `price_amount` (`ck_course_discount_amount`). Type and value are both set or both null (`ck_course_discount_pair`); never on a free course (`ck_course_discount_not_free`) |
| discount_ends_at | date | **V26.** Optional last day of the discount (Europe/Istanbul); needs a type (`ck_course_discount_ends`) |
| **Equipment** (all required) | | |
| equipment_needed | boolean NOT NULL | |
| equipment_provided, equipment_buy, equipment_rent | boolean | At least one true if needed (CHECK) |
| equipment_description | varchar(500) | Required if buy or rent |
| equipment_cost_note | varchar(200) | Optional |
| has_other_fees | boolean NOT NULL | Names in `course_other_fee` |
| **Capacity** | | |
| capacity | int | Total only (doc 02). At least 1 when given (V10) |
| accepting_applications | boolean NOT NULL default true | Manual switch |
| instructor_count | smallint | |
| instructor_names | varchar(300) | |
| published_at, created_at, updated_at, version | | |
| admin_hold_at, admin_hold_note | timestamptz, varchar(500) | **V17.** Admin takedown hold ([doc 23](23-api-admin.md)): while `admin_hold_at` is set the provider cannot publish the course (409 `COURSE_ON_ADMIN_HOLD`). The note is shown to the provider's team, never to the public |

### Course children
- `course_sub_branch` (course_id cascade, sub_branch_id), PK both
- `course_disability_type` (course_id cascade, disability_type), PK both. **Required ≥ 1 when approach ≠ STANDARD** (service rule)
- `course_schedule_slot` (id, course_id cascade, day_of_week 1–7, start_time time, end_time time, CHECK end > start). Weekly hours are derived from these
- `course_other_fee` (id, course_id cascade, name varchar(80), sort_order). Names only

**V10 (API step 3, doc 16)** changed the course tables like this: `ARCHIVED` status; `age_min` nullable with `ck_course_age_by_type`; new `grade_min`, `grade_max`, `all_grade_levels` with `ck_course_grades`; `ck_course_sports_only` (outside SPORTS: no tryout, no para flag, no health report, gender `ALL`); price and capacity CHECKs above; a non-empty `course_other_fee.name`; index `ix_course_provider_updated (provider_id, updated_at desc)`. The type rules are also enforced in the service, with fixed error codes (doc 16).

### Search (doc 04)
- Filters are combined: different filters with **AND**, values inside one filter with **OR**.
- One SQL query built with JPA Specifications / Criteria (attack checklist §1). It joins `course` → `location` (geo) → `location_accessibility` → `course_schedule_slot` (EXISTS subqueries for day / time).
- "Near me": `ST_DWithin(location.geo, :point, :radius)`. Individuals without a venue match through `provider_service_area` when the searched district is in their area.
- Indexes: GiST on `location.geo`; B-tree on `course (status, branch_id, gender, age_min, age_max)`; trigram (`pg_trgm`) GIN on `course.name`, `custom_branch_name` and `provider.name` for text search.
- If search becomes slow, a **denormalised `course_search` table / materialised view**, refreshed on change. Not in the first step.

---

## 7. Applications

### `application`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| course_id | FK, **nullable, ON DELETE SET NULL** | When the course is deleted, the application stays for the user with status `COURSE_DELETED` (✅ Q-DM3) |
| course_name_snapshot, provider_name_snapshot | varchar | Copied at submission, so Başvurularım can still show "Volleyball 8–12 · X Club (deleted)" after the course is gone |
| account_id | FK → account (the submitter), cascade | Account deletion deletes applications |
| status | varchar NOT NULL | `SUBMITTED` \| `IN_REVIEW` \| `TRYOUT_PENDING` \| `ACCEPTED` \| `REJECTED` \| `WITHDRAWN` \| `LEFT` \| `REMOVED` \| **`COURSE_DELETED`** |
| **Applicant** (a snapshot, filled in fresh each time) | | |
| applicant_first_name, applicant_last_name | varchar(100) NOT NULL | |
| applicant_birth_date | date NOT NULL | |
| applicant_grade | smallint | **V13.** School grade 1 to 12, 13 = university (`ck_application_applicant_grade`). Set only for EDUCATION courses (checked in the service, doc 09 Q46) |
| applicant_gender | varchar NOT NULL | `MALE` \| `FEMALE` only (✅ Q-DM7) |
| applicant_phone | varchar(20) | |
| relationship | varchar NOT NULL | `SELF` \| `CHILD` \| `OTHER` |
| **Guardian** (required if the applicant is under 18 at submission, checked in the service) | | |
| guardian_first_name, guardian_last_name, guardian_phone | varchar | |
| guardian_relationship | varchar | `MOTHER` \| `FATHER` \| `LEGAL_GUARDIAN` |
| notes | varchar(2000) | |
| health_warnings_acknowledged_at | timestamptz | Required if the course has warnings |
| **Tryout** (only while `TRYOUT_PENDING` is shown to the user) | | |
| tryout_at | timestamptz | |
| tryout_place | varchar(200) | |
| tryout_notes | varchar(500) | |
| **Decision** | | |
| rejection_reason | varchar | `DID_NOT_ATTEND_TRYOUT` \| `AGE_NOT_SUITABLE` \| `TRYOUT_RESULT` \| `COURSE_FULL` \| `OTHER` (optional) |
| rejection_note | varchar(500) | Optional free text |
| removal_reason_note | varchar(500) | For `REMOVED` (optional) |
| first_response_at | timestamptz | First status change by the provider, used for the "response time" stat |
| final_status_at | timestamptz | When it reached REJECTED / WITHDRAWN / COURSE_DELETED (2-year retention clock) |
| accepted_at | timestamptz | **V15.** When the application became `ACCEPTED` (set by the accept action; kept when the student leaves or is removed; null for applications never accepted). For the future review rule "accepted at least 30 / 60 days" (doc 09 Q63) and the member list. Backfilled in V15 from `updated_at` for `ACCEPTED` / `LEFT` / `REMOVED` rows (for the last two it is the time they ended, so an upper bound) |
| provider_seen_at | timestamptz | **V26.** The first time any manager of the provider opened the application (one shared state for the whole provider, nobody recorded). Set once, written only by a conditional update; partial index `ix_application_unseen (course_id) WHERE provider_seen_at IS NULL`. Backfilled from `first_response_at` |
| submitted_at, updated_at, version | | |

**No duplicate active applications** (doc 05): a partial unique index on `(course_id, account_id, fold_tr(applicant_first_name), fold_tr(applicant_last_name), applicant_birth_date) WHERE status IN ('SUBMITTED','IN_REVIEW','TRYOUT_PENDING','ACCEPTED')`.

**Status transitions** are enforced in **one place** (a state machine in the service), not by scattered `if`s:

| From | To | By | Extra rule |
|---|---|---|---|
| SUBMITTED | IN_REVIEW | provider | |
| SUBMITTED, IN_REVIEW | REJECTED | provider | |
| IN_REVIEW | TRYOUT_PENDING | provider | only if `course.tryout_required`; requires `tryout_at` + `tryout_place` |
| IN_REVIEW | ACCEPTED | provider | only if **not** `tryout_required` |
| TRYOUT_PENDING | ACCEPTED, REJECTED | provider | |
| SUBMITTED, IN_REVIEW, TRYOUT_PENDING | WITHDRAWN | user | |
| ACCEPTED | LEFT | user | |
| ACCEPTED | REMOVED | provider | |
| any non-final | COURSE_DELETED | system | when the provider deletes the course. The user is notified. The provider no longer sees the application. |

**Provider deleted (✅ Q-DM8):** the provider's applications are deleted outright, with the users notified. The snapshot / `COURSE_DELETED` path is **only** for single-course deletion. Because `course_id` is `SET NULL`, the provider-deletion service deletes the applications **explicitly, before** deleting the courses.

**Course deleted (✅ Q-DM3, decided 2026-11-28):** the course and its children (schedule, fees, announcements, events, reviews) are deleted. Its applications are **kept for the user only**, shown in Başvurularım as "Course deleted", with the course and provider names from the snapshot. They follow the same 2-year retention as rejected / withdrawn ones. Their `application_health` row is **deleted immediately**, since nobody needs it any more.

### `application_health`
**Height, weight and support needs are kept separate** from the rest of the application (doc 07: possibly special-category data).
| application_id PK/FK (cascade), height_cm smallint, weight_kg numeric(5,1) (both set or both null: SPORTS only, optional since 2026-12-06, V14), has_support_needs boolean NOT NULL, support_needs_text **encrypted** (bytea or app-level encrypted text) |

Why a separate table:
- one place for stricter access (loaded only for the provider's application detail view, never in lists or stats)
- left out of exports by default (doc 10)
- field-level encryption of `support_needs_text` stays contained
- easy to drop or change if the legal check says height and weight shouldn't be collected for every course

---

## 8. Course space

**Members of a course space are not stored separately:** a user is a member of a course's space while they have an `ACCEPTED` application to it. Provider managers of the course's provider always have access. (One parent with two accepted children = one member.) Since V29 (doc 30) the provider side also keeps a **student** (`student`, one per person per provider) and an **enrolment** (`course_enrolment`) per course: an accepted application creates them, `LEFT` / `REMOVED` ends the enrolment, and the kurum adds students by hand. Space access still follows the application.

### `announcement`
| id, course_id (cascade), author_account_id (set null), title varchar(150), body varchar(5000), pinned boolean, created_at, updated_at |

### `course_event`
| id, course_id (cascade), author_account_id (set null), title, starts_at timestamptz, ends_at, place varchar(200), description varchar(2000), link_url varchar(300), created_at, updated_at |

The "Upcoming events" list in Kurslarım is a query: events of all courses where the user has an ACCEPTED application, with `starts_at >= now()`, sorted.

### `announcement_read` and `event_read` (added in V20, doc 20 "Read marks")
| announcement_id (cascade) / event_id (cascade), account_id (cascade), read_at timestamptz default now(); primary key (item id, account_id); index on account_id |

One row says "this account read this item" (once per account). Two tables so that both sides are real foreign keys. The provider side gets only counts: read by current members (`readCount`) and current members (`audienceCount`, from `application` with `ACCEPTED`), never the account ids.

### `saved_course` (added in V21, doc 17 "Saved courses")
| account_id (cascade), course_id (cascade), saved_at timestamptz default now(); primary key (account_id, course_id); index (account_id, saved_at desc, course_id) for the list, index on course_id for the count and the cascade |

One row says "this account saved this course" ("Kaydettiklerim", doc 03). It is not an application and not part of Kurslarım. At most 500 rows per account (service rule, `kursbul.saved-courses.max`). A row stays when the course stops being public (the list and the ids leave it out; it shows up again, with its original time, when the course is public again; the 500 limit counts every row, hidden ones included); it goes with the account and with the course. The provider side gets only a count per course (`saveCount`, doc 22), never the account ids. No activity log entry per save.

---

### `promotion` (added in V27, doc 28 "Promotions")
| id uuid, sponsor_name varchar(100), title_tr, title_en varchar(100), body_tr, body_en varchar(1000) null, code varchar(40) null, url varchar(300) null (CHECK https only), logo_image_id uuid null (FK image, set null; no route sets it yet), starts_at, ends_at timestamptz (CHECK ends_at > starts_at), status DRAFT / ACTIVE / ENDED (default DRAFT), sort_order int 0..9999, created_by (FK account, set null), created_at, updated_at, version; index (status, sort_order, starts_at, id) |

A sponsor deal for Kursbul users, made only by the admin, not tied to a provider or a course. Users see it while `status = ACTIVE` and `starts_at <= now < ends_at`. No personal data and no record of who copied a code. Not a course discount (İndirim, doc 16).

---

## 9. Reviews and reports

### `review`
| id, course_id (cascade), author_account_id (cascade), rating smallint CHECK 1–5, comment varchar(2000), provider_reply varchar(1000), provider_reply_at, provider_reply_by (set null), created_at, updated_at. **UNIQUE (course_id, author_account_id)** |

- Allowed only if the author has (or had) an ACCEPTED / LEFT application to the course (service rule).
- Display name "Ayşe K." is built from the account at read time, so it isn't copied.
- The provider page average is a query (or a cached `rating_avg`, `rating_count` on course / provider if needed).

### `report`
Reports of reviews, chat messages, or wrong info. **API step 9b ([doc 23](23-api-admin.md)):** **V16** adds `resolution_note varchar(500)` (the admin's internal note when closing; never shown to the reporter). **API step 8 ([doc 21](21-api-chat-and-reports.md)):** `REVIEW` is refused until reviews exist; **V15** adds the partial unique index `uq_report_open_per_reporter_target (reporter_account_id, target_type, target_id) WHERE status = 'OPEN'` (one open report per reporter and target).
| id, reporter_account_id (set null), target_type (`REVIEW` \| `MESSAGE` \| `COURSE` \| `PROVIDER` \| `IMAGE` (V23)), target_id uuid, reason varchar(500), status (`OPEN` \| `RESOLVED` \| `DISMISSED`), resolved_by, resolved_at, resolution_note varchar(500) (V16), created_at |

---

## 10. Chat

### `conversation`
| id, provider_id (cascade), user_account_id (cascade), started_by (`USER` | `PROVIDER`), course_id (nullable, set null; the course the chat started from), last_message_at, **provider_read_at (V26: the one read mark of the whole provider, moved forward only by a conditional update)**, user_blocked_at, provider_blocked_at, created_at.\| `PROVIDER`), course_id (nullable, set null; the course the chat started from), last_message_at, user_blocked_at, provider_blocked_at, created_at. **UNIQUE (provider_id, user_account_id)** |

- ✅ **Q-DM4: one thread per user–provider pair** (decided 2026-11-28). Each message can optionally be tagged with a course.
- **V15** adds `ix_conversation_provider_activity (provider_id, last_message_at desc)` (the provider's thread list) and `ix_notification_unread_message` (partial index for coalescing `NEW_MESSAGE` notices). Message bodies are **not encrypted** at rest (doc 07 asks for access rules and no logging, not field encryption; see doc 21). `conversation_read_state` is **per account**: each manager of a provider has their own read mark.
- **V26** (provider simplifications): `provider_read_at` on this table (backfilled from the newest per-manager mark, the per-manager rows of `conversation_read_state` deleted), `provider_seen_at` on `application`, the discount columns on `course`, and the sort and filter indexes: `ix_course_provider_name_fold (provider_id, fold_tr(name), id)`, `ix_course_published_discounted (id) WHERE status = 'PUBLISHED' AND discount_type IS NOT NULL`, `ix_application_unseen`, `ix_application_course_name_fold (course_id, fold_tr(applicant_first_name), fold_tr(applicant_last_name))`. The thread list sort reuses `ix_conversation_provider_activity`.
- A provider may create a conversation only if the user has an application to one of its courses (doc 06).

### `message`
| id, conversation_id (cascade), sender_account_id (set null), sender_side (`USER` \| `PROVIDER`), body varchar(2000), course_id (nullable tag), created_at |

### `conversation_read_state`
| conversation_id (cascade), account_id (cascade), last_read_at. PK both. Unread badge = messages after `last_read_at`. **Since V26 only the user side lives here**; the provider side uses `conversation.provider_read_at` (one shared mark) |

---

## 11. Notifications

### `notification`
The in-app notification list (the bell icon).
| id, account_id (cascade), type (`APPLICATION_STATUS` \| `NEW_APPLICATION` \| `TRYOUT_INVITE` \| `NEW_MESSAGE` \| `NEW_ANNOUNCEMENT` \| `NEW_EVENT` \| `NEW_COURSE_MATCH` \| …), payload jsonb (ids for deep links, no sensitive values), read_at, created_at |

Push and email are **sent** from these (an outbox-style job), with retries. Old notifications are deleted after **90 days** (Q-DM6).

---

## 12. Plans and feature gating (doc 08)

| Table | Columns |
|---|---|
| `plan` | id, code (`DEFAULT`, `STARTER`, `PRO`, `FREE_PERIOD`; V25; `FREE_PERIOD` switched off in V38), name, active |
| `plan_entitlement` | plan_id, feature_key (`MAX_COURSES`, `MAX_MANAGERS`, `STATS_FUNNEL`, `STATS_DEMAND_INSIGHTS`, `EXPORT_EXCEL`, `REPORT_PDF`, `MAX_LOCATIONS`, `COURSE_SPACE_EVENTS`, `FEATURED_PLACEMENT`, `CHAT`, `STUDENT_MANAGEMENT`, `ATTENDANCE`, `DUES`, `EQUIPMENT`; V25 added `MAX_LOCATIONS` and `FEATURED_PLACEMENT`, V29 added `STUDENT_MANAGEMENT`, V31 added `ATTENDANCE`, V33 added `DUES`, V34 added `EQUIPMENT`), enabled boolean, limit_value int (null = unlimited). PK (plan_id, feature_key) |

- One `EntitlementService.check(providerId, feature)` used by every gated endpoint.
- V1 seeded one `DEFAULT` plan with everything enabled. V25 seeds `STARTER`, `PRO` and `FREE_PERIOD` (numbers: [27-api-membership.md](27-api-membership.md); open points are placeholders until Q54 is closed).

### `student` (V29, doc 30)

One person of one provider. id, version (optimistic lock), provider_id (FK, cascade), first_name, last_name, birth_date (required), gender (`MALE` / `FEMALE`, nullable), school_grade (1-13, nullable), guardian_first_name, guardian_last_name, guardian_phone, guardian_email, guardian_relationship (`MOTHER` / `FATHER` / `LEGAL_GUARDIAN`), student_phone, student_email (18+ only, checked in the service), note (max 1000, no health data), status (`ACTIVE` / `PASSIVE`), **applied_via_app** (true only for a student created from an accepted application), **source** (`APPLICATION` / `MANUAL` / `JOIN_CODE`; JOIN_CODE reserved for M6), linked_account_id (FK account, ON DELETE SET NULL; one account per student), created_by (FK account, SET NULL), created_at, updated_at. Check `applied_via_app = (source = 'APPLICATION')`. Indexes: (provider_id, created_at desc, id desc), (provider_id, status), (provider_id, fold_tr(last_name), fold_tr(first_name)), linked_account_id partial.

### `course_enrolment` (V29, doc 30)

A student in a course. id, course_id (FK, cascade), student_id (FK, cascade), start_date, end_date (null = enrolled; check end >= start), source (`APPLICATION` / `MANUAL` / `JOIN_CODE`), application_id (FK, SET NULL), first_dues_period_start (nullable, for the dues step M4), created_at. Partial unique index `(course_id, student_id) where end_date is null` = one open enrolment per course and student. The open enrolments are the places taken in a course (capacity). **V33 (doc 33):** `personal_amount` numeric(10,2), null = follow the course's regular price (above 0, at most 1 000 000); it is the pre-fill of the aidat form and is never the İndirim unless the kurum kept it with `keepDiscountedPrice`.

### `course_join_code` (V30, doc 31)
The join code of a course (one per course). id, course_id (FK, cascade, **unique**), code (varchar 8, **unique**, check `^[A-HJKMNP-Z2-9]{8}$`: no 0, O, 1, I, L; kept as plain text on purpose, the kurum sees it again), expires_at (not null; the kurum sets it, at most 180 days ahead), enabled (default true), created_by (FK account, SET NULL), created_at, updated_at. A renewal replaces `code` in the same row.

### `course_join` (V30, doc 31)
A pending join: an account asks to join a course with the code, for one student. id, course_id (FK, cascade), account_id (FK, cascade), status (`PENDING` / `ACCEPTED` / `REJECTED` / `WITHDRAWN` / `EXPIRED`), student_first_name, student_last_name, student_birth_date, student_gender (`MALE` / `FEMALE`, nullable), student_grade (1-13, nullable), guardian_first_name, guardian_last_name, guardian_phone, guardian_relationship (all nullable, only for a student under 18), privacy_notice_version (not null), guardian_version, guardian_consent_at, student_id (FK student, SET NULL; set on accept), reject_reason (max 500), decided_by (FK account, SET NULL), decided_at, created_at, updated_at, version. No health data, no notes. Partial unique index `uq_course_join_pending` on `(course_id, account_id, fold_tr(first), fold_tr(last), birth_date) where status = 'PENDING'`; indexes for the kurum list `(course_id, status, created_at desc, id desc)`, the user list `(account_id, created_at desc, id desc)` and the expiry job (`created_at where status = 'PENDING'`). Deleted with the account or the course.

### `attendance_session` (V31, doc 32)
One yoklama: a course at a date and time. id, course_id (FK, cascade), held_at (timestamptz, kept to the second, set by the kurum), created_by and updated_by (FK account, SET NULL), created_at, updated_at, version (optimistic lock). **Unique (course_id, held_at)** (two lessons on one day = two yoklamas; the index also serves the list of a course, newest first, and the export range). Partial indexes on created_by / updated_by.

### `attendance_entry` (V31, doc 32)
One student of a yoklama. session_id (FK, cascade), student_id (FK, cascade), present (boolean, unticked = false), note (varchar 500, nullable, the kurum's own text, mainly for absent students; no health data). PK (session_id, student_id). Index on student_id. A yoklama holds the whole roster of its day (students not ticked are saved with `present = false`). Deleted with the yoklama, the student, the course or the provider.

### `dues_payment` (V33, doc 33)
One aidat record: "this student paid this period of this course" (Kursbul only records). id, course_id (FK, cascade), student_id (FK, cascade), billing_period (snapshot of the course billing period: `ONE_TIME` / `MONTHLY` / `PER_TERM` / `YEARLY` / `PER_SESSION`), period_start (date; month start, 12 month start, term start or lesson date; `2000-01-01` for `ONE_TIME`, shown as no period), period_end (date, **V41**, terms only: the last day; null = only the start is known; check `>= period_start`), period_label (varchar 60, terms only), amount and prefill_amount (numeric 10,2, above 0, at most 1 000 000), different_amount_entered (computed by the server), paid_on, note (varchar 500, the kurum's own text), status (`RECORDED` / `CANCELLED`), cancel_reason, cancelled_at, cancelled_by, recorded_by, updated_by (FK account, SET NULL), created_at, updated_at, version. Check: cancelled = reason and time set. **Unique partial index (student_id, course_id, billing_period, period_start) where status = 'RECORDED'**. Indexes on (course_id, billing_period, period_start), (course_id, paid_on), (student_id, period_start desc). A record is never deleted by the kurum (cancelled instead); student, course and provider deletes cascade.

**V36 (doc 33 section 17):** `course.dues_reminder_start_day` and `dues_reminder_end_day` (smallint, both null = off; check both null or `1 <= start <= end <= 31`; set only for MONTHLY courses with aidat, cleared by the service when the billing period leaves MONTHLY or the course becomes free; a day past a month's last day means that last day) and the table below.

**V40 (doc 33 section 18):** `course.dues_window_start` and `dues_window_end` (date, both null = not set; check both null or start <= end; only for ONE_TIME courses with a fee, cleared by the service when the billing period leaves ONE_TIME or the course becomes free).

### `dues_reminder_sent` (V36, doc 33 section 17)
Idempotency of the daily payment reminder job. enrolment_id (FK course_enrolment, cascade), period_start (first day of the month), kind (`FIRST` / `LAST`), sent_at (timestamptz). **PK (enrolment_id, period_start, kind)**; the job inserts and ignores a conflict, so a rerun or a second instance never sends the same reminder twice. No name and no address is stored. V36 also adds `DUES_REMINDER` to the check constraints of `notification.type` and `notification_preference.notification_type`.

### `course_match_digest_sent` (V39, doc 20 "Weekly course match digest")
Idempotency of the weekly `NEW_COURSE_MATCH` digest (owner decision 2026-12-24: weekly). account_id (FK account, cascade), week_start (date: the Monday of the week, Turkish calendar), course_count (integer, > 0), sent_at (timestamptz). **PK (account_id, week_start)**; the job inserts and ignores a conflict, so a rerun or a second instance never sends a week twice. No course, branch or place is stored. V39 also adds the partial index `ix_notification_preference_course_match` (the opted-in accounts).

### `equipment_item` (V34, doc 34)
One Malzeme tipi of a kurum. id, provider_id (FK, cascade), name (varchar 100, as typed, trimmed), name_key (varchar 100: trimmed, NFC, Turkish lower-case; the only match rule), total_quantity (int, check 0 to 10 000 000), note (varchar 500, nullable), created_by, updated_by (FK account, SET NULL), created_at, updated_at, version. **Unique index (provider_id, name_key).** Rows are locked (`PESSIMISTIC_WRITE`) while the stock changes.

### `equipment_loan` (V34, doc 34)
Pieces of one item given to one student. id, item_id (FK, cascade), student_id (FK, cascade; the student must belong to the provider of the item, checked by the service), quantity (above 0), returnable (boolean, Q-G), given_on, expected_back_on (null for not-returnable; check not before given_on), returned_quantity, lost_quantity, damaged_quantity (checks: returned between 0 and quantity, lost and damaged not above returned; all 0 for a not-returnable loan), returned_on and return_condition (`SAGLAM` / `HASARLI` / `KAYIP`; the latest return, set together), note (varchar 500), recorded_by, returned_by (FK account, SET NULL), created_at, updated_at, version. Open = returnable and returned_quantity below quantity. Partial indexes for open loans per item and per student and for the overdue list.

### `equipment_adjustment` (V34, doc 34)
Why a total changed. id, item_id (FK, cascade), delta (int, not 0), total_after (int), reason (`PURCHASED`, `EXCEL_IMPORT`, `LOST`, `DAMAGED`, `COUNT_CORRECTION`, `GIVEN_AWAY`, `LOST_ON_RETURN`), adjusted_on, note (varchar 500), loan_id (FK, SET NULL: a deleted student's loan goes, the adjustment stays), created_by (FK account, SET NULL), created_at.

### `admin_two_factor`, `admin_recovery_code` (V28)

`admin_two_factor`: account_id (PK, FK cascade), secret_enc (FieldEncryptor, `v1:...`), confirmed_at (null = enrolment started, 2FA not on yet), last_used_step bigint (the newest accepted 30-second step), created_at. `admin_recovery_code`: id, account_id (FK cascade), code_hash (HMAC-SHA256 with the pepper, purpose `admin-recovery`), used_at, created_at; unique (account_id, code_hash). Turning 2FA off for an admin is SQL only (doc 23 section 9). Both go with the account.

### `provider_membership` (V25)

A membership bought in a store. id, provider_id (FK, cascade), plan_id, source (`APP_STORE`, `GOOGLE_PLAY`), status (`ACTIVE`, `GRACE`, `EXPIRED`, `REVOKED`), free_trial (V38: the current store period is the plan's free month), purchased_by_account_id (the payer, Q58; FK set null; never shown), store_original_transaction_id, store_product_id, starts_at, expires_at, grace_expires_at, auto_renew, last_signed_at, created_at, updated_at. Unique (source, store_original_transaction_id). The **free period is not a row**: it is `provider.created_at + kursbul.membership.free-period`.

### `store_notification` (V25)

Idempotency for store notifications: id, source, notification_uuid, notification_type, subtype, received_at, result. Unique (source, notification_uuid). The signed payload is not stored. No card or payment data is stored (the stores handle payment).

---

## 13. Stats data (doc 10)

Stats about applications are queried from `application` (status, reasons, `first_response_at`, `final_status_at`). Two **anonymous** tables are added for what the app can't otherwise know:

### `course_daily_counter`
Funnel counts with **no user id and no IP**.
| course_id (cascade), day date, impressions int, page_views int, contact_taps int, apply_starts int. PK (course_id, day) |

The API increments these with an `INSERT … ON CONFLICT DO UPDATE` (batched in memory and flushed every few seconds, so a busy search doesn't cause a write per result).

### `search_log`
Anonymous searches, for demand insights.
| id bigserial, occurred_at, city_id, district_id, branch_ids int[], age smallint, gender, filters jsonb (which filters were used, incl. disability filters), result_count int |

- Aggregated nightly into `demand_daily` (below). **Raw rows deleted after 30 days by default** (`kursbul.stats.search-log-retention-days`; built in step 9a, doc 22). The `q` text, the coordinates, the user and the IP are never stored (a `hadText` flag in `filters` only).
- Minimum group size (5) is applied when stats are **shown**, not when stored.

### `demand_daily`
Nightly summary of `search_log`, kept long-term (no personal data). Feeds "what families near you search for" and "unmet demand" (doc 10).
| Column | Type | Notes |
|---|---|---|
| id | bigint identity PK | Surrogate key (JPA needs one); the UNIQUE below is the natural key |
| day | date NOT NULL | |
| district_id | int FK → district | null = search without a district (e.g. city-wide) |
| city_id | int FK → city NOT NULL | |
| branch_id | int FK → branch | null = no branch filter |
| age_band | varchar | `UNDER_6` \| `AGE_6_9` \| `AGE_10_12` \| `AGE_13_15` \| `AGE_16_17` \| `AGE_18_PLUS` \| `ANY` (Java enum names can't start with a digit) |
| gender | varchar | `ALL` \| `MALE` \| `FEMALE` |
| used_disability_filter | boolean NOT NULL | |
| search_count | int NOT NULL | |
| zero_result_count | int NOT NULL | Searches with no matching course (unmet demand) |
| avg_result_count | numeric(6,2) | |
| UNIQUE (day, city_id, district_id, branch_id, age_band, gender, used_disability_filter) | | Postgres 15+ `NULLS NOT DISTINCT`, so null districts / branches don't create duplicates |

Index: `(district_id, day)` and `(branch_id, day)`.

### `monthly_summary_sent` (V18)
| provider_id (cascade), month date, sent_at timestamptz |

Primary key `(provider_id, month)`; `month` is the first day of the reported calendar month (CHECK day = 1). One row means that month's summary email was sent for the provider, so a job rerun sends nothing twice. No personal data, no address. Deleted with the provider.

### `export_job`
| id, provider_id (cascade), requested_by (set null), kind (`APPLICANT_LIST_XLSX` \| `STATS_XLSX` \| `SUMMARY_PDF`), course_id, include_health boolean, status, storage_key, created_at, completed_at, expires_at |

Files are kept for **24 h** in R2 (Q-DM6), then deleted. Every export also writes an activity log entry.

---

## 14. Activity log (doc 11)

### `activity_log`
| Column | Type | Notes |
|---|---|---|
| id | bigserial PK | Internal only, never in URLs |
| occurred_at | timestamptz NOT NULL | |
| actor_account_id | uuid, nullable | null = system |
| actor_role | varchar | `USER` \| `OWNER` \| `STAFF` \| `ADMIN` \| `SYSTEM` |
| provider_id | uuid, nullable | **Scope**: which provider's log this belongs to (what a provider can see) |
| subject_account_id | uuid, nullable | **The user the entry is about**, so account deletion can remove it (doc 11) |
| action | varchar | e.g. `COURSE_CREATED`, `COURSE_UPDATED`, `APPLICATION_STATUS_CHANGED`, `EXPORT_CREATED` … |
| target_type, target_id | varchar, uuid | |
| details | jsonb | e.g. `{ "field": "price_amount", "old": "1500", "new": "1750" }`. **Never** health or personal profile values |

- **No foreign keys** on purpose: entries are append-only and must survive edits to the things they describe. Deletion is explicit:
  - account deleted → `DELETE … WHERE actor_account_id = :id OR subject_account_id = :id`
  - provider deleted → `DELETE … WHERE provider_id = :id`
  - nightly: `DELETE … WHERE occurred_at < now() - interval '2 years'`
- Written in the **same transaction** as the change.
- Indexes: `(provider_id, occurred_at desc)`, `(target_type, target_id)`, `(subject_account_id)`, `(actor_account_id)`.
- The DB user of the app can't `UPDATE` this table (grant `INSERT, SELECT, DELETE` only), so entries can't be edited.

---

## 15. Deletion map (KVKK)

| When this is deleted… | …these go too |
|---|---|
| **User account** | auth identities, tokens, devices, consents, preferences, **applications + application_health**, reviews, conversations + messages, notifications, **course-space read marks (`announcement_read`, `event_read`)**, **saved courses (`saved_course`)**, **activity log entries (actor or subject)** |
| **Provider** | members (the manager accounts stay, as accounts without a provider), locations, courses (+ children), **all applications to its courses** (+ users notified), announcements, events, reviews of its courses, conversations, images (+ R2 objects), counters, export jobs, **its activity log** |
| **Course** | schedule, fees, sub-branches, disability types, announcements, events (+ their read marks), **saved-course rows of every account (the count goes, never a name)**, reviews, counters. **Applications stay for the user** as `COURSE_DELETED` (snapshot names, health row deleted) |
| **Rejected / withdrawn application** | auto-deleted 2 years after `final_status_at` (+ its health row, consents and log entries). Built 2026-12-05 (`RetentionService`, doc 07); `COURSE_DELETED` counts as ended too |
| **Notification / chat thread** | notification after 90 days; chat thread (+ messages) 2 years after its last message (same job) |
| **Reports the account filed** | open ones deleted with the account; closed ones kept without the reporter (reporter null, reason replaced by a fixed text), only the admin's resolution history stays |
| **Activity log entries** | auto-deleted after 2 years |

Anonymous aggregates (counters, demand stats) stay. They contain no personal data.

---

## 16. Open questions for this phase

- ✅ **Q-DM1.** One provider per manager account.
- ✅ **Q-DM2.** Draft courses: yes (`DRAFT` → `PUBLISHED`).
- ✅ **Q-DM3.** Course deleted → its applications stay visible to the user as "Course deleted" (2-year retention).
- ✅ **Q-DM4.** One chat thread per user–provider pair.
- ✅ **Q-DM5.** Manager accounts stay after provider deletion. The owner can open a new provider (one at a time).
- ✅ **Q-DM6. Retention of technical data:** notification list 90 days, raw search log 30 days by default, configurable (summaries kept), export files 24 h.
- ✅ **Q-DM7.** Applicant gender male / female only.
- ✅ **Q-DM8. Provider deleted:** its applications are **deleted** (as in doc 07), and users are notified. This is intentionally different from deleting a single course (Q-DM3), where applications stay as "Course deleted".

## 17. What to revisit as the system grows

- A search read model (denormalised table or OpenSearch) if the combined-filter queries get slow.
- Moving `course_daily_counter` and `search_log` to a separate analytics store if volume grows.
- Partitioning `activity_log` by month once it's large (it makes the 2-year cleanup cheap too).
- Real-time chat (WebSocket) if polling isn't enough.
