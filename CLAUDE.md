# Kursbul — API

> Name: **Kursbul** (decided 2026-12-03, one name everywhere). Domain `kursbul.app` (Cloudflare).

## What this project is

Kursbul is a platform where **families and students find and apply to courses**, and **providers publish their courses and manage the applications**. No payments or bookings happen in the app. There are **five course types**: Spor (`SPORTS`), Sanat (`ART`), Müzik (`MUSIC`), El İşi & Hobi (`CRAFTS_HOBBIES`) and Eğitim (`EDUCATION`: school lessons, YKS / LGS / KPSS prep, languages, computing). Hierarchy: **type → category → branch → sub-branch**. A course is either one-to-one (*birebir*, `ONE_TO_ONE`) or group (`GROUP`).

- **Users** are students and their families looking for a course. They don't know what is offered where, for which branch, for which age or grade, or at what price.
- **Providers** offer the courses. A provider can be a club, a school (`SCHOOL`: sports school, music or art school, course centre, *dershane*), a municipality, or one person (an instructor, teacher, PT, coach) working alone.

The first docs (01–11) were written when the product was sports-only. Where a rule is **sports only** (height / weight, which are optional since 2026-12-06 and never exported by providers; tryouts, gender groups, para flag, health report) the docs say so. The decided rules for the other types are in [docs/research/course-types.md](docs/research/course-types.md).

Kursbul is a **middleman**. Providers publish their information and are responsible for whether it's correct. Users search, compare, contact providers and apply. Kursbul does not verify or guarantee listings.

This repository (`kursbul-api`) holds the **backend API**. One API serves three clients: an iOS app, an Android app and a web app. The web client is written in Vue and lives in a separate repo, `kursbul-vue-ui`. Setup (one environment for now): API `api.kursbul.app` on Render, web `kursbul.app` on Cloudflare, database on Neon, email through Brevo.

## Current status

**See [docs/STATUS.md](docs/STATUS.md)**: what's done, what's in progress, what's next, and how a new contributor gets started. Keep it updated in the same change as the work.

Short version (2026-12-03): requirements ✅, data model ✅, migrations V1–V34 ✅, auth ✅, reference data ✅, providers ✅, courses ✅, users ✅, search ✅, applications ✅, course space + notifications ✅, chat + reports ✅ (reviews postponed), deployed on Render + Cloudflare. Step 9 (stats, activity log, admin tools) is built on `feature/admin` (9a doc 22, 9b doc 23); the exports (9c, doc 24) are on `feature/exports`. The map reads (`feature/map-reads`, 2026-12-05): `GET /courses/map` (pins on a map, only venues with a shown exact address are pins, doc 18) and "x people read this" on announcements and events (read marks for members, counts for staff, V20, doc 20). Saved courses ("Kaydettiklerim", 2026-12-05, V21, doc 17): a user saves courses to apply later, a separate list, hearts on cards, only counts for providers (`saveCount`, doc 22). Venue location (`feature/venue-location`, 2026-12-05, V22, docs 15, 02, 18): address to suggested pin (Nominatim) and suggested transit stops (Overpass), a venue that shows its exact address needs a real pin (`has_coordinates`). Step 10 (provider membership, `feature/membership`, V25, doc 27): states, free period computed from `provider.created_at`, entitlements and gates behind the switch `MEMBERSHIP_ENFORCE` (default off until launch), App Store notifications and purchase attach (Google Play is a TODO). Q54 is partly decided.

**Rules:**
- Work in small steps, one task per card on the board. Don't start a phase the owner hasn't agreed to.
- `docs/12-data-model.md` is the schema spec; entities and migrations must match it.
- When something is unclear, add it to `docs/09-open-questions.md` instead of guessing.

## How we work (agent roles)

Responsibilities are split clearly:

| Role | Model | Responsibility |
|---|---|---|
| **Lead / orchestrator** | Opus (main session) | Talks with the user, plans, breaks work into tasks, reviews what subagents produce, keeps the docs and the board up to date. **Does not write production code itself.** |
| **Advisor** | Fable | Consulted (as a subagent with `model: fable`) for hard decisions: architecture, data model trade-offs, security, KVKK questions. Gives advice only, writes no code. Fable needs usage credits on the owner's account; if it's unavailable, say so and offer an Opus advisor instead. |
| **Implementers** | Sonnet subagents | Write the code, tests and migrations for one well-scoped task at a time, from a brief the lead writes. |

- The lead writes each implementer brief: the task, the files or area, acceptance criteria, and the relevant docs to read.
- The lead reviews every subagent's output before it counts as done.
- Planning and design docs (`docs/`, this file) stay with the lead.

## Task tracking: GitHub Kanban board

- Work is tracked on a **GitHub Projects (Kanban) board** so the user can see what's done and what's left.
- **Nothing goes on the board until the user says so.** The roadmap is agreed in the docs first.
- Conventions (from `everything-mds/workflow/board-and-cards.md`):
  - Title prefixes: `[BE]` API, `[FE]` web / iOS / Android, `[Owner]` something the user must do or decide, `[All]` spans several parts, `[Later]` kept but not now. Titles name the result, not the activity.
  - Status: Backlog → Ready → In progress → In review → Done. Priority: P0 / P1 / P2. Size: XS–XL.
  - A card holds: the goal, decisions made (with dates), points to build or check, open questions and who decides them, constraints, related cards.
  - Code work is an **issue** in the repo (linkable to PRs). Owner tasks and early ideas can be **draft cards**.
- The lead creates and moves cards as work progresses, and links commits / PRs to issues.
- The board covers the **API first**. Client work gets cards later.
- Board URL: https://github.com/users/bilgesucakir/projects/5/views/1 (user project #5)
- Repo: https://github.com/bilgesucakir/kursbul-api
- Each contributor commits under their **own** GitHub identity. Set it per repo (`git config --local user.name` / `user.email`) and check it before the first commit, because a machine's global git identity may belong to someone else.
- Board access is through the `gh` CLI (`gh project …`), which needs the `project` scope.

## Rules

Adapted from the user's [everything-mds](https://github.com/bilgesucakir/everything-mds) repo (`claude/global-rules.md`, `claude/project-claude-md-guide.md` backend template). Read that repo for details. These rules apply to the lead and to every subagent.

### Git
- **Never commit or push without asking first.** Make the edits, show them, stop and ask.
- Feature branch + pull request. Never merge a PR, delete a branch or rewrite history unless asked.
- Don't touch files outside the task. Report problems you notice instead of fixing them.
- **This repo is public.** No emails, phone numbers, secrets or private notes in any committed file. Personal or machine-specific notes go in `CLAUDE.local.md` (git-ignored).

### Security (see [docs/checklists/login-security-checklist.md](docs/checklists/login-security-checklist.md))
- Default deny: every endpoint needs a login unless it is on a short public list. **Guests can't search or view pages** (decided 2026-11-28), so the public list is only auth endpoints (sign-up, login, token refresh, password reset, email verification) and health.
- Every endpoint that takes an id checks the object belongs to the caller, or the caller is an admin. Example: a provider manager sees only applications to their own provider's courses.
- Roles come **from the database on each request**, not from the JWT. Sign-up can never set a role.
- JWT: a long secret from the environment, and the server **refuses to start** with a dev secret on a real host. Short-lived access tokens. Refresh tokens are random, stored hashed, rotated on use, and revoked on logout, password change and account deletion.
- Login: the same message and timing for "unknown email" and "wrong password". Rate limits per account and per IP. Don't trust forwarded-IP headers unless our own proxy sets them.
- No secrets in the repo. Every new setting goes into the example env file with a placeholder.
- **Attack protections** (SQL injection, XSS, CSRF, CORS, mass assignment, uploads, SSRF, open redirect, bots, DoS…): follow [docs/checklists/api-attack-protections.md](docs/checklists/api-attack-protections.md), with the general [attack-defense-checklist.md](docs/checklists/attack-defense-checklist.md) behind it. Short version: parameterised queries only, an allow-list for sort fields, request/response DTOs (never entities), validate every input with max lengths, JSON only, and `http(s)` only for user URLs.

### API conventions
- **Never use `/me` endpoints** (e.g. `/me/applications`). The owner explicitly dislikes them. Name resources properly in the URL, with explicit ids, e.g. `/users/{userId}/applications` and `/providers/{providerId}/courses`. The server still checks that `{userId}` is the caller (or the caller is an admin); see the ownership rule above.
- Plural nouns for collections, ids in the path, no verbs in URLs except for clear state transitions (decided in phase 3).
- **Feature gating by plan:** provider features are switched on / off per plan through data (entitlements), checked on the server. Never hard-code plan or provider-type checks for paid features. User features are never gated (doc 08).
- **Activity log:** every state-changing action writes an append-only activity log entry in the same transaction (doc 11). No sensitive values in it.

### Code layout (decided 2026-11-28)
- Base package `com.kursbul.api`. **Layered by type at the top, by area below:**
  - `entity/<area>/`: JPA entities and their `@Embeddable` id classes. Shared base classes in `entity/common/`.
  - `entity/<area>/enums/`: the enums of that area (e.g. `entity/course/enums/CourseGender.java`). Shared enums in `entity/common/enums/`. The package is `enums`, not `enum`, because `enum` is a reserved Java word.
  - `repository/<area>/`: Spring Data repositories, named `<Name>Repository`, one per entity (`AccountRepository` for `AccountEntity`). Keep them minimal: add query methods only when a feature needs them.
  - **Layer-first packages (decided 2026-12-05, `refactor/layered-packages`): controller / service (interface) / service/impl / repository / entity / dto / mapper / exception / config / security / job / listener / mail / client / util; every `@Service` is an interface + `Impl`.** Below each layer there is one subfolder per area (`account`, `chat`, `search` …). `controller/<area>/`: every `@RestController`. `service/<area>/`: one **interface** per service, named like the service (`AccountService`). `service/<area>/impl/`: the `@Service` implementation `<Name>Impl`, with `@Transactional` and the rest; callers inject the interface, never the `Impl`. `service/<area>/support/`: stateful `@Component` helpers that are not services (notifiers, `ProviderAccess`, `TokenIssuer`, `ExportLimiter` …). `dto/<area>/`: request / response records (shared: `dto/common/PageResponse`). `mapper/<area>/`: plain `@Component` mappers, no interface. `util/`: stateless helpers (`Text`, `StatsDays`, `FieldEncryptor`, `TokenHasher`, `ClientIp`); `util/<area>/`: pure rules and static helpers (`CourseRules`, `ProviderRules`, `ActivityActions`, `…Support`). A static helper that other classes call goes into a `util/<area>` class, never onto a service. `exception/`: `ApiException`, `ApiError`, `GlobalExceptionHandler`. `config/`: every `@Configuration` and `@ConfigurationProperties` (also `SecurityConfig`, `JwtConfig`, `SocialConfig`). `security/`: filters, `AccessService`, principal, rate limiter. `job/`: the `@Scheduled` jobs. `listener/<area>/`: `AccountDeletionListener` and its implementations. `client/`: outbound clients (Apple, Google token verifiers; the OpenStreetMap clients `GeocodingClient` / `NominatimGeocodingClient` and `TransitLookupClient` / `OverpassTransitLookupClient`, interface + `RestClient` implementation, called from the services in `service/location`; tests use stubs in `src/test/java/.../support`, never the network). `mail/`: `EmailSender` + implementations, templates. `LayeredStructureTest` enforces the layout. The feature names below (`auth`, `search` …) are the area subfolders in each layer.
  - **Feature packages (decided 2026-12-02):** code with logic is split by feature area (since 2026-12-05 by layer first, see the bullet above). Areas built so far: `auth` (sign-up, login, tokens, codes), `account` (account endpoints), `reference` (doc 14), `provider` (providers, managers, invitations, service areas, doc 15), `location` (locations, accessibility, transit stops, doc 15), `course` (courses and the pure `CourseRules`, doc 16), `search` (doc 18), `application` (doc 19), `coursespace` and `notification` (doc 20), `chat` and `report` (doc 21) and `activitylog` (`ActivityLogService`, doc 11; the history endpoint, doc 22), `tracking` and `stats` (doc 22), `admin` (platform admin tools, doc 23) and `export` (Excel and PDF exports and the monthly summary email, doc 24) and `membership` (plans, free period, entitlements and gates, App Store purchases, doc 27) and `attendance` (Yoklama, V31, doc 32: `AttendanceController`, `AttendanceExportController`, `AttendanceService`, `AttendanceExportService`, `util/attendance/AttendanceRules`), `dues` (Aidat takibi, V33, doc 33: `DuesController`, `DuesProviderController`, `DuesExportController`, `DuesService`, `DuesExportService`, `util/dues/DuesRules`) and `equipment` (Malzeme takibi and the Excel / CSV upload, V34, doc 34: `EquipmentController`, `EquipmentLoanController`, `EquipmentImportController`, `EquipmentExportController`, `EquipmentService`, `EquipmentLoanService`, `EquipmentImportService`, `EquipmentExportService`, `service/equipment/support/EquipmentStock`, `util/equipment/EquipmentRules`, `CsvReader`, `XlsxSheetReader`) and `student` (students and enrolments of a provider, V29, doc 30: `StudentController`, `StudentService`, `StudentEnrolmentService` = the application hooks, `util/student/StudentRules`). Entities and repositories stay in `entity/` and `repository/`. New features follow the same shape: `controller/<area>`, `service/<area>` + `service/<area>/impl`, `dto/<area>`. Cross-cutting code: `security/` (filters, `AccessService`, rate limiter), `config/` (configuration, properties, secret checks), `exception/` (error handling), `util/` (crypto, small helpers), `mail/` (`EmailSender`, SMTP through Brevo). Other top-level folders: `src/main/resources/db/migration/` (Flyway V1–V34; the downloads need none, V18 is the monthly summary email, V19 is the KVKK and settings step: account language, email change codes, clean-up indexes, V20 is the course-space read marks: `announcement_read`, `event_read`, V21 is the saved courses: `saved_course`, V22 is `location.has_coordinates`, V23 is images (`image`, `image_deletion`), V32 is the structured working hours (`provider_working_day`, `provider.public_holidays_closed`, doc 15), V24 is more branches: squash, ayak tenisi, the Akıl ve Zeka Oyunları category with satranç and zeka oyunları, Klinik Pilates renamed Sağlık için Pilates, V25 is the membership: `provider_membership`, `store_notification`, the three plans STARTER, PRO and FREE_PERIOD with their entitlements), `tools/` (generators for the geography and district-centre seeds), `bruno/` (API collection), and `Dockerfile` + `render.yaml` (deploy). Controllers only map HTTP to services, check ownership with `@PreAuthorize("@access....")`, and use request / response DTO records with Jakarta validation.
  - **KVKK and settings step (2026-12-05, `feature/kvkk-settings`):** `retention` (nightly clean-up job, doc 07), `dataexport` (`GET /accounts/{id}/data-export`, doc 17), `account.language` (TR / EN, doc 13), email change, active sessions (doc 13 "Settings"), blocked providers list (doc 21), reports deleted with the account (doc 21). Settings: `kursbul.retention.*`.
  - **Map reads step (2026-12-05, `feature/map-reads`):** `search` also holds the public map (`GET /courses/map`: `CourseMapService`, the filters shared with the list search in `CourseFilters`, doc 18); `coursespace` also holds the read marks (`CourseSpaceReadService`, `announcement_read` / `event_read`, `POST .../read`, `readCount` and `audienceCount` for staff, doc 20). Settings: `kursbul.map.max-pins` / `max-courses`, `kursbul.rate-limit.map-per-ip`.
  - **Venue location (2026-12-05, `feature/venue-location`, V22):** area `location` also holds `GeocodingService` and `TransitSuggestionService` (+ `impl`), `client/` the two OSM clients, `util/TtlCache`, `util/RequestThrottle`, `util/location/`. Rules: providers never type coordinates (suggested pin, dragged on a map); `showExactAddress` needs `latitude` + `longitude` (400 `COORDINATES_REQUIRED`), a pin must be within 60 km of its district centre (400 `COORDINATES_OUTSIDE_DISTRICT`); `location.has_coordinates` is set on every save and the public map reads `show_exact_address and has_coordinates`. OSM usage policy: one app-wide request a second for Nominatim (one in 2 s for Overpass), identifying User-Agent without personal data, in-memory caches, timeouts, no upstream text in errors (502 `GEOCODER_UNAVAILABLE` / `TRANSIT_LOOKUP_UNAVAILABLE`, 503 `GEOCODER_BUSY` / `TRANSIT_LOOKUP_BUSY`). Only address text, place names and venue coordinates leave the server (doc 07). Settings: `kursbul.osm.*`, `kursbul.rate-limit.geocode-per-account-per-hour` / `transit-suggestions-per-account-per-hour`. **Every UI that shows OSM data or an OSM map must show "© OpenStreetMap contributors".** Tests never call OSM (the test profile sets `kursbul.osm.enabled=false` and stubs replace the clients).
  - **Images (2026-12-05, `feature/images`, V23, doc 25):** area `image` (`ImageService` + `ImageServiceImpl` for uploads, `ImageDeletionService` + `ImageDeletionServiceImpl` for the queue, `service/image/support/ImageViews` = the only place that builds picture addresses, `ImageDeletionJob` in `job/`, three controllers `ProviderImageController` / `CourseImageController` / `LocationImageController`, `util/image/` = `ImageProcessor`, `ExifOrientation`, `ImageFormat`, `ProcessedImage`). **Storage is behind `client/ImageStorage`**: `R2ImageStorage` (AWS SDK v2 S3 client, endpoint override, region `auto`, path style), `LocalImageStorage` (`local` profile only, served at `/local-images/**`), `NotConfiguredImageStorage` (prod without R2: starts, one warning, uploads 503 `IMAGES_NOT_CONFIGURED`); chosen in `config/ImageStorageConfig`, settings in `config/ImageProperties` (`R2_ENDPOINT`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET`, `R2_PUBLIC_BASE_URL`; setup in `docs/setup/r2.md`). Library: `software.amazon.awssdk:s3` and `url-connection-client`, both pinned to 2.60.0 (OSV checked 2026-12-05; the Netty and Apache HTTP clients are excluded). Rules: JPEG and PNG only by magic bytes, 10 MB, 40 megapixels, EXIF orientation applied by hand then **all metadata (GPS) dropped by re-encoding**, three sizes, random keys `img/<uuid>/<size>`; 8 photos per course or venue; venue photos are public only when `show_exact_address`; deleted rows queue their files through a DB trigger (`image_deletion`), the job deletes them. Tests use an in-memory storage and never touch R2.
  - **Saved courses (2026-12-05):** area `savedcourse` (`SavedCourseController`, `SavedCourseService` + `SavedCourseServiceImpl`, `dto/savedcourse`, table `saved_course`, doc 17). The list reuses `CourseCardQueries` of `search`. Settings: `kursbul.saved-courses.max` (500), `kursbul.rate-limit.saved-courses-per-account-per-minute` (120).
  - **Legal versions (2026-12-06, no migration, doc 26):** area `legal` (`LegalController`, `LegalService` + `LegalServiceImpl`, `dto/legal`, `config/LegalProperties` = settings `kursbul.legal.*`, env vars `LEGAL_TERMS_VERSION`, `LEGAL_PRIVACY_VERSION`, `LEGAL_HEALTH_CONSENT_VERSION`, `LEGAL_GUARDIAN_VERSION`, `LEGAL_COOKIES_VERSION`, `LEGAL_BASE_URL`). Public `GET /api/v1/legal/versions`; sign-up, social completion and applications accept **only the current text versions** (400 `LEGAL_VERSION_OUTDATED`); each application consent row stores the version of its own text (`privacyNoticeVersion`, `healthConsentVersion`, `guardianVersion`); the account answer has `legalUpdateRequired` and `POST /accounts/{id}/consents` accepts new versions (the API never blocks, the apps show an accept screen); `DELETE /accounts/{id}/applications/{id}/health-consent` withdraws the health consent and deletes the health data (`ConsentService` in area `account`, `ApplicationService.withdrawHealthConsent`).
  - **Step 9c package:** `export` (applicant list and stats as Excel through Apache POI 6.0.0, summary report as PDF through OpenPDF 3.0.7; both pinned, checked on OSV 2026-12-04; doc 24).
  - **Step 9a packages:** `tracking` (anonymous counters, `search_log`, nightly aggregation, doc 22), `stats` (provider stats, doc 22) and `activitylog` also holds the history read endpoint (doc 22).
  - Areas: account, provider, location, reference, course, application, coursespace, review, chat, notification, plan, stats, activitylog.
  - **Admin 2FA and lists (2026-12-07, `feature/admin-2fa-lists`, V28, docs 13 and 23 sections 8, 9):** admins sign in with TOTP two-factor (`TwoFactorController`, `AdminTwoFactorService`, `TwoFactorSignInService`, `AdminTwoFactorFilter`, `util/auth/Totp`; setting `kursbul.admin.require-2fa`, env `ADMIN_REQUIRE_2FA`); `/api/v1/admin/**` answers 403 `ADMIN_2FA_REQUIRED` without it; no API route turns it off (SQL). Admin reads `AdminCatalogController` (providers, courses, course view, images, memberships). Tests: the shared `admin()` helper enrols its admin.
- **Entity classes end in `Entity`** (`AccountEntity`, `CourseEntity`, `ApplicationEntity`). Enums and id classes keep plain names (`ApplicationStatus`, `ProviderMemberId`). Every entity has an explicit `@Table(name = …)`, so table names never depend on class names.
- Entities are never returned from or bound to the API: request / response DTOs only (security rule above).

### Privacy (see [docs/checklists/privacy-data-checklist.md](docs/checklists/privacy-data-checklist.md) and [docs/07-privacy-kvkk.md](docs/07-privacy-kvkk.md))
- No personal data in logs or error reports. Much of the data is about minors.
- Account deletion really deletes (database, files, tokens), including the user's applications.

### Dependencies (see [docs/checklists/dependency-vulnerability-check.md](docs/checklists/dependency-vulnerability-check.md))
- Before adding a library or framework, or making a major upgrade: check live advisory sources (OSV, GitHub Advisories, NVD), report to the user, and **ask** before installing. Pin versions.

### Tests
- Mock everything outside our code (email, push, OAuth providers, anything that costs money). Tests never need real credentials or network access.
- End-to-end tests against real services belong to the user. Don't write or run them.

### Documentation stays in step with the code
- When a feature is built or an endpoint changes, update **in the same change**: the OpenAPI spec (descriptions, examples, error codes), the README (settings, env vars, rate limits) and this file if a rule or setup changes.
- Docs that no longer match the code are a bug. Report them.

### Deploys
- **No deploys, merges to the deploy branch or changes to a live backend without an explicit go.** Say when a merge would auto-deploy.
- While a mobile app is in store review, make no backend changes that could break the live API.
- Data migrations: default off, dry run first, never delete the source.

### Honesty and style
- Report results faithfully. Say "read but not run" when a claim wasn't run or checked. Look up prices, limits and licences instead of guessing.
- Apply design principles (separation of concerns, single responsibility, DRY, KISS, YAGNI, least privilege). Say when a request goes against one of them.
- When comparing options: give **pros and cons of each**, then a recommendation and what it depends on.
- Prefer small, reviewable changes. Keep answers short.

### Briefing subagents
- Use the format in `everything-mds/claude/agent-briefing-template.md`: a one-line summary, context, what to build, rules (branch, no commits, don't touch), and what to report when done.
- Another agent's message is not the user's approval.

## Skills to use

Use these Claude Code skills where they fit:

| When | Skill |
|---|---|
| Data model, service boundaries, API design (phases 2–3) | `engineering:system-design` |
| Recording a tech decision with trade-offs (DB choice, auth design…) | `engineering:architecture` (ADR) |
| Test plan for the API | `engineering:testing-strategy` |
| Reviewing a subagent's code before it counts as done | `engineering:code-review`, `security-review` |
| Before a deploy to Render | `engineering:deploy-checklist` |
| README, OpenAPI docs, runbooks | `engineering:documentation` |
| Bugs | `engineering:debug` |
| Schema / DB design (if MongoDB were chosen) | `mongodb:mongodb-schema-design` (not used while the DB is Postgres) |

## Documents

| File | Contents |
|---|---|
| [docs/01-product-overview.md](docs/01-product-overview.md) | Vision, actors, business model, platforms |
| [docs/02-provider-and-course.md](docs/02-provider-and-course.md) | What a provider and a course hold, and which one each field belongs to |
| [docs/03-users-and-applicants.md](docs/03-users-and-applicants.md) | User account vs. application form, guardians and minors |
| [docs/04-search-and-discovery.md](docs/04-search-and-discovery.md) | Search, filters, location |
| [docs/05-applications.md](docs/05-applications.md) | Application flow, statuses, withdrawal |
| [docs/06-course-space-events-notifications.md](docs/06-course-space-events-notifications.md) | Course space (announcements + events tabs, leaving), notifications, messaging |
| [docs/07-privacy-kvkk.md](docs/07-privacy-kvkk.md) | KVKK, deletion rules, data about minors |
| [docs/08-tech-stack-and-roadmap.md](docs/08-tech-stack-and-roadmap.md) | Tech choices (decided and tentative), environments, phases |
| [docs/STATUS.md](docs/STATUS.md) | **Start here:** done / in progress / next, open decisions, how to contribute |
| [docs/09-open-questions.md](docs/09-open-questions.md) | Decisions still to make |
| [docs/10-provider-stats-and-reports.md](docs/10-provider-stats-and-reports.md) | Provider dashboard, demand insights, Excel / PDF reports, privacy rules for stats |
| [docs/11-activity-log.md](docs/11-activity-log.md) | Activity log / audit trail of user, provider and admin actions |
| [docs/12-data-model.md](docs/12-data-model.md) | The schema spec: tables, columns, rules, deletion map. Entities and migrations must match it |
| [docs/13-auth.md](docs/13-auth.md) | Auth flows, tokens, hashing and encryption, endpoints, error codes, rate limits, env vars, what Google / Apple sign-in adds |
| [docs/14-api-reference-data.md](docs/14-api-reference-data.md) | Read-only reference-data endpoints (cities, districts, branches, enums), shapes, errors, caching |
| [docs/15-api-providers.md](docs/15-api-providers.md) | Provider, manager, invitation, location and service-area endpoints: rules, permissions matrix, error codes, what is deferred |
| [docs/16-api-courses.md](docs/16-api-courses.md) | Course endpoints (provider side): fields, type-rule matrix, lifecycle, permissions, error codes, what is deferred |
| [docs/17-api-users.md](docs/17-api-users.md) | User endpoints (profile: names, phone, home location; branch interests), and the **IDOR protection rule** with the matrix test |
| [docs/18-api-search.md](docs/18-api-search.md) | Public search and discovery (course search, course page, provider search and page): parameters, price normalisation, visibility and privacy rules, rate limits |
| [docs/19-api-applications.md](docs/19-api-applications.md) | Applications (apply, Başvurularım, withdraw, leave, Kurslarım; the provider inbox and status changes): the form checks, status machine, optimistic locking, notifications, privacy rules, IDOR section |
| [docs/20-api-course-space.md](docs/20-api-course-space.md) | Course space (announcements, events, member list, combined upcoming events), the in-app inbox and notification preferences: endpoints, rules, error codes, privacy, IDOR section |
| [docs/21-api-chat-and-reports.md](docs/21-api-chat-and-reports.md) | Chat (user and provider side, REST + polling, block, limits, notifications) and reports (create, list mine): endpoints, rules, decisions, privacy, deletion, IDOR section |
| [docs/22-api-stats-and-activity.md](docs/22-api-stats-and-activity.md) | Anonymous tracking (impressions, page views, beacons, search_log), nightly aggregation, provider stats (overview, funnel, applications, who-applies, demand), privacy method (minimum group 5), provider activity history: endpoints, rules, decisions |
| [docs/24-api-exports.md](docs/24-api-exports.md) | Provider exports: applicant list (Excel, KVKK acknowledgement, health data never exported, formula-injection guard), raw stats (Excel) and summary report (PDF): endpoints, rate limit, activity log, dependencies, decisions |
| [docs/27-api-membership.md](docs/27-api-membership.md) | Provider membership: states (free period computed, ACTIVE, GRACE, NONE), plans and entitlements (Q54 numbers), the `MEMBERSHIP_ENFORCE` switch and gates (403 codes), App Store notifications and purchase attach (JWS verification, Apple Root CA G3), Q58 payer rule, settings, Google Play TODO |
| [docs/26-api-legal.md](docs/26-api-legal.md) | Legal text versions (`GET /legal/versions`, `kursbul.legal.*`), only current versions accepted, accepting new versions after launch (`legalUpdateRequired`, `POST /accounts/{id}/consents`), withdrawing health data consent, error codes, how to change the versions at go-live |
| [docs/30-api-students.md](docs/30-api-students.md) | Club management M1: students and enrolments of a provider (`/providers/{providerId}/students`), created from accepted applications or by hand, capacity by open enrolments, entitlement `STUDENT_MANAGEMENT` (writes gated, reads open), rules, error codes, backfill (V29); plan in [doc 29](docs/29-club-management-plan.md) |
| [docs/31-api-course-joins.md](docs/31-api-course-joins.md) | Club management M6 (API part): one join code per course (`/providers/{providerId}/courses/{courseId}/join-code`, GET / PUT / renew), user lookup and join with the code in the body (`/accounts/{accountId}/course-joins`), kurum pending list, count, accept (match or new JOIN_CODE student, capacity, row lock) and reject (`/providers/{providerId}/course-joins`), 30 day expiry job, course space by open enrolment, rate limits (wrong codes count), error codes (V30); plan in [doc 29](docs/29-club-management-plan.md) |
| [docs/32-api-attendance.md](docs/32-api-attendance.md) | Club management M3 (API part): Yoklama of a course (`/providers/{providerId}/courses/{courseId}/attendance`: roster by day, create with date and time to the second, list, get, correct with version, delete), unique per course and time, roster students not ticked are absent, Excel export by date range (`/export`, KVKK flag, 366 days), entitlement `ATTENDANCE` (writes gated, reads and export open), error codes, privacy (V31); plan in [doc 29](docs/29-club-management-plan.md) |
| [docs/33-api-dues.md](docs/33-api-dues.md) | Club management M4 (API part): Aidat takibi, Kursbul only records. Records per course billing period (`/providers/{providerId}/courses/{courseId}/dues`: list with records and "not recorded", record, bulk, multi-period, get, correct with version, cancel with a reason), a student's history, provider totals, Excel export (provider-wide and per course, KVKK flag, 366 days), `personalAmount` and `keepDiscountedPrice`, entitlement `DUES` (writes gated, reads and export open), error codes, privacy (V33); plan in [doc 29](docs/29-club-management-plan.md) |
| [docs/34-api-equipment.md](docs/34-api-equipment.md) | Club management M5 + M2 (API part): Malzeme takibi. Item types matched by a trimmed Turkish lower-case key (`/providers/{providerId}/equipment`: list with total / out / available, create with 409 `EQUIPMENT_ALREADY_EXISTS` and the existing item, edit with version, delete only when never given out, increase, adjust with reasons and the loan floor, give out to students and to a course, returnable or not, take back with SAGLAM / HASARLI / KAYIP and partial returns, history, overdue, a student's equipment), Excel export (KVKK flag), the Excel / CSV upload (template, check, confirm with a stock fingerprint, 1 MB, 500 rows, SAX reading), entitlement `EQUIPMENT` (writes gated, reads, template and export open), error codes, privacy (V34); plan in [doc 29](docs/29-club-management-plan.md) |
| [docs/23-api-admin.md](docs/23-api-admin.md) | Platform admin tools under `/api/v1/admin`: report queue and handling, provider switch, account suspension, course takedown, message removal, activity log, account and provider views; how an admin account is created; logging and rate limit |
| [API docs (Swagger)](docs/13-auth.md#api-docs-swagger) | Local URL `http://localhost:8080/swagger-ui/index.html`; off in prod |
| [docs/setup/neon.md](docs/setup/neon.md) | Creating the Neon test DB: region, direct vs pooled URL, `kursbul` schema, extensions, roles |
| [docs/setup/admin-account.md](docs/setup/admin-account.md) | Making a platform admin account (SQL by the database owner, no API route) |
| [docs/setup/render.md](docs/setup/render.md) | Deploying to Render (Docker, env vars, domain `api.kursbul.app`) and Brevo email setup |
| [docs/COSTS.md](docs/COSTS.md) | What the project has cost so far and what it costs to run (update on every purchase or plan change) |
| [docs/research/](docs/research/) | Research notes: [course-types.md](docs/research/course-types.md) (the 5 types, seed list, **rules per type**), [branch-list.md](docs/research/branch-list.md), [public-transport-data.md](docs/research/public-transport-data.md) |
| [docs/checklists/api-attack-protections.md](docs/checklists/api-attack-protections.md) | **This project's** attack defences (Spring / Postgres / Vue) and release tests |
| [docs/checklists/](docs/checklists/) | General checklists copied from everything-mds: attack-defense, login security, privacy, dependency check |
| [bruno/](bruno/) | Bruno API collection (auth, account, social sign-in, reference data, providers; local environment) and curl examples for manual testing |

## Tech stack (summary, see doc 08)

- **API:** Java 21, Spring Boot 4.1, Maven, hosted on Render (Docker, Frankfurt; `api.kursbul.app`)
- **Auth:** Spring Security + JWT
- **Database:** PostgreSQL + PostGIS on **Neon** (Free for test, Launch for prod), decided 2026-11-29
- **Image storage:** Cloudflare R2, with separate Kursbul buckets per environment (built 2026-12-05, upload through the API only, public through `images.kursbul.app`; doc 25, setup in docs/setup/r2.md)
- **Web:** Vue, separate repo `kursbul-vue-ui` (mainly for providers; users can also use it), `kursbul.app`
- **Email:** Brevo SMTP (`no-reply@kursbul.app`); `info@kursbul.app` forwards to the owner through Cloudflare Email Routing
- **iOS:** Swift
- **Android:** Kotlin + Jetpack Compose (native). **Never Flutter**: the owner has firmly ruled it out.
- **Domain:** `kursbul.app`, bought through Cloudflare (DNS, Email Routing)

## Vocabulary

Use these terms the same way in code and docs:

- **Provider**: whoever offers courses (club, school, municipality or individual). Spoken as "club" for short in sports; don't name the code entity `Club`.
- **Course**: one offering from a provider. The same activity for different age groups, grades or time slots is **separate courses**.
- **Course type** (`CourseType`): Spor, Sanat, Müzik, El İşi & Hobi, Eğitim. A **category** (*kategori*) groups branches inside a type.
- **Branch**: a sport, instrument, craft or subject (volleyball, piano, ebru, matematik…). *Branş* in Turkish.
- **Sub-branch**: a discipline within a branch (fencing → sabre, foil, épée).
- **Lesson format** (`LessonFormat`): `ONE_TO_ONE` (*birebir*, "özel ders") or `GROUP` (*grup*).
- **User**: the account holder (often a parent).
- **Applicant** (learner / student / participant): the person who will take the course. It can be the user or someone they act for, such as their child. *Sporcu* in Turkish for sports. Use "applicant" in code and docs, and "athlete" only where a rule is about sports.
- **Application**: an applicant's request to join a course.
- **Course space**: the private area of a course that accepted applicants and provider staff can see (announcements, updates).
- **Provider staff / manager**: a person who manages a provider's pages and applications, with admin rights over its courses.

## Language

Docs and code are in English. The product targets Turkey first, so the UI will be Turkish (and possibly English later). Turkish terms appear in docs where they help.
