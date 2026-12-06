# Project Status
Kursbul is a platform that connects families and students with course providers: sports, art, music, crafts & hobbies, and education/tutoring.

> The Neon test DB was reset on 2026-12-03 for the schema rename and rebuilt from V1–V10.

**Read this first if you're new to the project.** It says what's done, what's in progress, what's next, and how to start contributing. Updated in the same change as the work it describes.

_Last updated: 2026-12-03_

---

## 1. Where we are

| Phase | Status | Output |
|---|---|---|
| 1. Requirements | ✅ Done | `docs/01`–`docs/11`, `docs/checklists/`, `docs/research/` |
| 2. Data model | ✅ Done | `docs/12-data-model.md` + JPA entities in `src/main/java/com/kursbul/api/entity/` |
| 4a. Skeleton | ✅ Done | Spring Boot 4.1.3 app, config, profiles |
| 4b. Database migrations | ✅ Done | Flyway 12.4.0 + `V1__initial_schema.sql` applied to the Neon test DB; Hibernate `validate` passes |
| 4c. Reference data | ✅ Done: geography (81 il, 973 ilçe, 32,354 mahalle in V2) · branches (V3–V5 sports; V7 adds 4 more course types; V24 adds squash, ayak tenisi, Akıl ve Zeka Oyunları: now 23 categories, 155 branches, 121 sub-branches, 95 search aliases) · district centre points (V6, GeoNames, all 973) | `V2__geography_neighborhood_and_seed.sql` (generator in `tools/geo-seed/`), `V3__branch_categories_aliases_and_seed.sql`, `V4__more_branches.sql`, `V5__remove_beyzbol5.sql`, `V6__district_centroids.sql`, `V7__course_types_and_new_branches.sql`, `V24__more_branches_and_mind_games.sql` (generator in `tools/district-centres/`), `docs/research/branch-list.md`, `docs/research/course-types.md` |
| 4d. Repositories + DB tests | ✅ Done: repositories (46, minimal; methods added per feature) · DB tests (10, Testcontainers + PostGIS, all pass; skip without Docker) | `src/main/java/com/kursbul/api/repository/` |
| 4e. Auth | ✅ Done (PR #7, merged 2026-12-02): email + password, Google + Apple sign-in, our JWTs, refresh rotation, roles from DB, email codes, password reset, account deletion (Apple token revoked), linking, Apple notifications, rate limits; 76 tests | `docs/13-auth.md`, branch `feature/auth` |
| 4e-web. Web skeleton | ✅ `kursbul-vue-ui` (live at https://kursbul.app since 2026-12-03): login, sign-up, email code, forgot password, Google + Apple buttons; email login tested end to end | separate repo |
| 5. First deploy | ✅ Live 2026-12-03 (Google + Apple sign-in tested on prod; email code still to test) | API on Render (Frankfurt, Starter, Docker, Blueprint `render.yaml`) at https://api.kursbul.app: health UP, 401 without login, Swagger off, TLS issued. Web on Cloudflare Workers at https://kursbul.app. Guide `docs/setup/render.md` |
| 3. API design | ✅ Per step | Done step by step instead of one spec up front: one doc per step (`docs/13`–`docs/17`) + Swagger (local) |
| API step 1. Reference data endpoints | ✅ Done (#9, branch `feature/reference-data`) | provinces → districts → neighbourhoods, types → categories → branches, disability types, lesson formats; + OpenAPI docs (springdoc 3.2.0, approved) |
| API step 2. Providers | ✅ Done (#10, branch `feature/providers`) | provider page, managers (owner / staff), locations, service areas |
| API step 3. Courses | ✅ Done (#11, branch `feature/courses`) | all course fields, type rules (Eğitim grades, V9), schedule, fees, equipment |
| API step 4. Users | ✅ Done (#12, branch `feature/users`) | profile (names, phone, home il / ilçe / mahalle), branch interests; no saved applicant profiles (doc 03). **IDOR matrix test** over every route with an id. `docs/17-api-users.md` |
| API step 5. Search and discovery | ✅ Done (#13, branch `feature/search`) | public course search (every doc 04 filter, near me with PostGIS, il / ilçe / mahalle, Turkish-insensitive text + aliases, monthly price), public course page, provider search and page; per-IP rate limits; privacy test. `docs/18-api-search.md` |
| API step 6. Applications | ✅ Done (#14, branch `feature/applications`) | apply (guardian under 18, height / weight sports only, Sınıf for Eğitim, consents), Başvurularım / Kurslarım, withdraw / leave, provider review / tryout / accept / reject / remove, emails + in-app notices. **Later:** push, tryout reminder, notification preferences, 2-year deletion job, COURSE_DELETED path. `docs/19-api-applications.md` |
| API step 7. Course space, events, notifications | ✅ Done (#15, branch `feature/course-space`) | announcements (pinned) and events per course, members = accepted applicants (read-only), combined upcoming events, in-app notification inbox, notification preferences (application emails respect them). **Later:** push + device tokens, new-course-match notifications, 90-day notification cleanup. `docs/20-api-course-space.md` |
| API step 8. Chat, reports | ✅ Done (#16, branch `feature/chat`) | one thread per user + provider (user starts any time; provider only from an active application), polling, unread, block, limits; reports on messages / courses / providers (admin queue in step 9). **Reviews postponed** (doc 09 Q63); `application.accepted_at` stored for the future "accepted ≥ 30/60 days" rule. `docs/21-api-chat-and-reports.md` |
| API step 9. Stats, activity log, admin | ✅ Done (#17, branch `feature/admin`) | anonymous tracking (impressions, page views, contact taps, apply starts, search log → nightly demand), provider stats (overview, funnel, applications, who applies with groups < 5 hidden, demand, price context), provider activity history; admin: report queue, provider active switch, account suspension, course takedown with admin hold, message removal, full activity log, account lookup. **Later:** Excel / PDF exports (libraries pending owner decision), plan gating, 2-year log cleanup. `docs/22-api-stats-and-activity.md`, `docs/23-api-admin.md` |
| API step 10. Provider membership | ⏳ Open (new card) | Bireysel / Kurum plans and limits, free period, publish needs a membership, App Store / Google Play purchase checks (doc 09 Q50–Q59). Before the mobile apps launch |

Phase numbers follow `docs/08-tech-stack-and-roadmap.md`. Money spent and running costs: `docs/COSTS.md`. Work happens in small steps, each one a card on the board.

## 2. Done so far

| Date | What | Commit |
|---|---|---|
| 2026-11-28 | Requirements docs, rules (CLAUDE.md), checklists | `4794d4e` |
| 2026-11-28 | Spring Boot skeleton + 42 JPA entities, data model doc | `1343241` |
| 2026-11-29 | Database switched to Neon, Neon setup guide, data model gaps closed | `ade88f8` |
| 2026-11-29 | Flyway + V1 migration: 43 tables in the database schema, 68 CHECK rules, partial unique indexes, 130 indexes; app reads `.env`; Hibernate `validate`; verified on Neon test (app starts, health UP) | `ab15106` |
| 2026-11-29 | Geography seed (V2): 81 provinces with plate codes, 973 districts, 32,354 mahalle, `neighborhood` table + optional mahalle on location / user home; generator + NOTICE | `2b093a8` |
| 2026-11-29 | Branch seed (V3): `branch_category` (9 browsing groups), `branch.featured`, `branch_alias` search words, 64 branches / 88 sub-branches; applied to Neon test | `d744cde` |
| 2026-11-30 | More branches (V4) from the owner's federation list: Beyzbol, Softbol, Korfbol, Kriket, Pickleball, Geleneksel Güreşler, Bilek Güreşi, Halter + aliases; Beyzbol5 removed again in V5 (owner decision); applied to Neon test | `8f5e8a6` |
| 2026-11-30 | District centre points (V6): one point per district for all 973 from GeoNames (CC BY 4.0), matched by name and checked against V2 slugs; NOTICE updated. Q25c decided (2-year deletion of rejected / withdrawn applications) | `89cc9d8` |
| 2026-11-30 | Spring Data repositories: one per entity (46), minimal (slug / email lookups only); app starts against Neon test | `2f2e89b` |
| 2026-12-02 | Product renamed (repo, package and schema names changed; see the 2026-12-03 row for the final names); new Neon project rebuilt from V1–V7. Five course types (`CourseType`: Spor, Sanat, Müzik, El İşi & Hobi, Eğitim) on `branch_category` and `course`, `course.lesson_format` (birebir / grup), V7 seeds 13 categories / 80 branches for the new types. Database tests (Testcontainers, 8+ tests); email lookups made case-insensitive (citext cast) | `f1edd5c` |
| 2026-12-02 | Authentication (PR #7): email, Google, Apple, roles, codes, deletion; web skeleton in `kursbul-vue-ui`; costs doc | `2065430` |
| 2026-12-02 | API step 1: reference data endpoints (`docs/14-api-reference-data.md`), OpenAPI / Swagger docs (springdoc 3.2.0, local only); API and UI steps on the board | `a473b32` (PR #18) |
| 2026-12-03 | API step 2: providers, managers (owner / staff, email invitations), locations (accessibility, transit stops), service areas, completeness check, activity log; V9 (default plan, invitations); Bruno collection with curl examples (`bruno/`) | `5a2cbac` (PR #19) |
| 2026-12-03 | API step 3: courses (type rules, Eğitim grades, schedule, price, equipment, fees, publish / unpublish / archive / duplicate, accepting applications); V10; location-in-use check; open questions: organizations, product name | `abff275` (PR #20) |
| 2026-12-03 | Deploy files: Dockerfile (Temurin 21, non-root), `render.yaml`, prod profile (`X-Forwarded-For` via Tomcat remoteip), SecretsValidator (prod refuses to start with missing / equal secrets, missing mail settings or CORS `*`) | `711b8e2` (PR #21) |
| 2026-12-03 | Rename of the product, package, schema and repos to **Kursbul** (package `com.kursbul.api`, schema `kursbul`, config prefix `kursbul.*`, JWT issuer `kursbul-api`, repo `kursbul-api`, domain `kursbul.app`, Apple IDs `com.kursbul.app` / `com.kursbul.web`); Flyway V1–V10 edited in place (schema name only) and the Neon test DB reset by the owner | `1b60f4d` (PR #22) |
| 2026-12-03 | Auth input rules tightened: names must start with a letter and hold only letters, spaces, `'` `-` `.` (no empty, spaces-only, digits, symbols, invisible characters; repeated spaces collapsed); email needs a dot in the domain; Apple's optional name is dropped, not refused, when it breaks the rule. Rules listed in `docs/13-auth.md` ("Input rules"); tests added | branch `feature/auth-validation` |
| 2026-12-04 | Provider exports: `GET /providers/{id}/courses/{id}/exports/applicants.xlsx` (needs `acknowledgeKvkk=true`; health / support-needs columns only with `includeHealth=true`; formula injection blocked), `/exports/stats.xlsx` (same numbers and "<5" hiding as the stats), `/exports/summary.pdf` (no personal data; Turkish via built-in Helvetica Cp1254). OWNER and STAFF; 30 exports / hour; every export logged with counts only. New dependencies (owner approved): **Apache POI 6.0.0**, **OpenPDF 3.0.7**; all 14 new or moved libraries checked on OSV.dev on 2026-12-04, none with known vulnerabilities. Monthly emailed summary not built | branch `feature/exports` |
| 2026-12-04 | Monthly summary email: on the 1st at 06:00 (Europe/Istanbul) every active provider with a published or archived course gets last month's summary PDF by email. Sent to OWNER accounts that are active and verified only, never staff or the public contact email. On by default; owners turn it off with `monthlySummaryEmail` on the provider update. Never sent twice (V18 `monthly_summary_sent`, one row per provider and month); if no owner could be mailed, the next run retries. Logged as `MONTHLY_SUMMARY_SENT` with counts only. Free period decided: 1 month for every new provider (Q56) | branch `feature/monthly-summary` |
| 2026-12-05 | KVKK and settings: nightly clean-up (rejected / withdrawn applications and chat threads after 2 years, notifications 90 days, activity log 2 years, expired codes 1 day; batched), `GET /accounts/{id}/data-export` (JSON, 5 / day), open reports deleted with the account (closed ones kept without reporter or text), `account.language` TR / EN (each email in the recipient's language), change email (code to the new address, masked notice to the old, other sessions ended), sessions list / end one, blocked providers list. V19 | branch `feature/kvkk-settings` |
| 2026-12-05 | Courses map + read counts: public `GET /courses/map` (same filters as search; near a point, in an il / ilçe, or a map box; only venues that show their exact address and have real coordinates (owner decision: the rest appear in the list only); courses at one point grouped; online / client-home / outdoor left out; max 300 pins / 1000 courses; 60 / min per IP; no search log). "x people read this": opening an announcement / event detail or `POST .../read` marks it read once per member; providers (OWNER, STAFF) see `readCount` and `audienceCount`, never who; members see no counts. Read marks in "download my data". V20 | branch `feature/map-reads` |
| 2026-12-05 | Restructure to layer-first packages (owner decision): `controller/<area>`, `service/<area>` interfaces + `service/<area>/impl` (59 services, each interface + Impl), `repository`, `entity`, `dto`, `mapper`, `exception`, `config`, `security`, `job`, `listener`, `mail`, `client`, `util`; `common/` removed. Pure move, no behaviour change. `LayeredStructureTest` keeps classes in their layer. 480 tests; the API starts locally and answers | branch `refactor/layered-packages` |
| 2026-12-05 | Reference data public: `GET /api/v1/reference/**` (cities, districts, neighborhoods, branches, enums) needs no token, so the public search can show its filters before login. 300 / min per IP, `Cache-Control: public` for an hour. API docs now mark all public routes as public | branch `feature/public-reference` |
| 2026-12-05 | Saved courses (Kaydettiklerim): `PUT/DELETE /accounts/{id}/saved-courses/{courseId}`, `GET /accounts/{id}/saved-courses` (course cards, newest first) and `/ids` (for the hearts). Only public courses can be saved; a course that stops being public is hidden from the list but its save is kept and returns when it is public again; a deleted course removes its saves. Max 500 per account, 120 changes / min. Providers see `saveCount` in the stats overview, never who. Saves in "download my data". Logged-out visitors (doc 04): see everything public, actions ask to log in or sign up and finish after login. V21 | branch `feature/public-reference` |
| 2026-12-05 | Venue location: `POST /providers/{id}/locations/geocode` (address + mahalle → up to 5 pin suggestions from OpenStreetMap Nominatim, only inside the chosen il, within 60 km of the ilçe centre; the UI drags the pin), `showExactAddress` needs coordinates (`COORDINATES_REQUIRED`, `COORDINATES_OUTSIDE_DISTRICT`), V22 `location.has_coordinates` (the map uses it). `GET .../locations/{id}/transit-stops/suggestions` (Overpass, stops within 800 m with line numbers; the provider ticks which to keep). Public course and provider pages show the saved stops, and the venue point only with a real pin, only for venues that show their address. OSM rules: 1 lookup / s, identifying User-Agent, cache, attribution; tests never call OSM | branch `feature/venue-location` |
| 2026-12-05 | Images ([doc 25](25-api-images.md), V23): provider logo and cover, up to 8 ordered photos per course and per venue, stored in Cloudflare R2 (`kursbul-images`, served from images.kursbul.app; setup in [setup/r2.md](setup/r2.md)). Only JPEG / PNG by content, 10 MB, 40 MP, EXIF orientation applied, every picture re-encoded so EXIF / GPS and other metadata are gone, 3 sizes, random keys, 60 uploads / account / hour. Deleted rows queue their files (`image_deletion`, filled by a trigger, emptied by a job). Admin can remove any picture; pictures can be reported (`IMAGE`). Venue photos are public only for venues that show their exact address. AWS SDK v2 S3 client (OSV-checked) | branch `feature/images` |
| 2026-12-06 | Branch updates (V24, owner decisions 2026-12-05): Squash (Raket Sporları), Ayak Tenisi (Takım Sporları), new category **Akıl ve Zeka Oyunları** (CRAFTS_HOBBIES, so no height / weight / tryout questions) with Satranç moved there from Spor > Diğer (existing chess courses become CRAFTS_HOBBIES and drop the sports-only fields) and Zeka Oyunları (Mangala, Go, Sudoku ve Mantık Bulmacaları, Zeka Küpü, Tangram). Klinik Pilates is now "Sağlık için Pilates" (same slug; fıtık, skolyoz and similar searches find it). Search aliases for parkur (parkour, freerunning), futnet, akıl / strateji oyunları. Now 23 categories, 155 branches, 121 sub-branches, 95 aliases | branch `feature/branch-updates` |
| 2026-12-06 | Legal texts and health data (owner decisions 2026-12-06): Turkish legal texts (KVKK Aydınlatma Metni, Kullanım Koşulları, sağlık verisi açık rıza metni, veli / vasi beyanı, çerez politikası) with English translations (the Turkish text prevails) in [docs/legal](legal/README.md); contact support@kursbul.app only; the web app sets no cookies of its own. **Height and weight are optional** for SPORTS too (`HEALTH_REQUIRED` removed; new 400 `BODY_MEASURES_BOTH_OR_NONE`, height and weight both or neither). **Providers can never export health data** (the `includeHealth` export option and the health columns are gone; the user's own data download keeps their health data). Data controller: Bilgesu Çakır ("Kursbul"), a person, no company, no tax number in the texts; address Maltepe / İstanbul only for now; disputes: İstanbul Anadolu courts. Open: publication date; API changes for text versions and withdrawing health consent are proposed in docs/legal/README.md | branch `feature/legal-texts` |
| 2026-12-04 | API step 9. **9a:** anonymous tracking (no user, IP, location or search text stored; beacons `POST /courses/{id}/events/contact-tap|apply-start`, 60 / min per IP), nightly `search_log` → `demand_daily` job (prod only, 30-day log retention), provider stats `/providers/{id}/stats/overview|funnel|applications|who-applies|demand` (groups < 5 hidden), provider activity history `/providers/{id}/activity` (staff see less). **9b:** `/admin/**` (ADMIN only, 120 / min): report queue with message context, resolve / dismiss, provider activate / deactivate, account suspend / reactivate (sessions revoked, admins protected), course unpublish with **admin hold** (provider can't republish until released), message removal, full activity log, account lookup by exact email (POST body, never in the URL). Every admin action and view logged. Admin accounts are created by SQL only (`docs/setup/admin-account.md`). V16 report note, V17 course admin hold | branch `feature/admin` |
| 2026-12-03 | API step 8: chat + reports, no reviews (postponed: attendance not provable, Q63). User routes `/accounts/{id}/conversations` (start from a public provider / course with a first message, list, read, messages with `before` / `after` cursors, mark read, block / unblock) and `/reports`; provider routes `/providers/{id}/conversations` and `POST /providers/{id}/applications/{id}/conversation` (only while the application is active; existing threads stay after it ends). The provider sees only the user's name; the user sees only the provider name. Limits 30 / min and 500 / day messages, 20 new threads and 20 reports a day. One email per unread thread notice (EMAIL preference), no message text in emails, logs or notices. V15: `application.accepted_at` (+ backfill), report / chat indexes. All new id routes in `IdorMatrixTest` | branch `feature/chat` |
| 2026-12-03 | API step 7: course space. Provider routes `/providers/{id}/courses/{id}/announcements|events|members` (archived course = read-only, 409 `COURSE_ARCHIVED`; 60 posts / account / hour); member routes `/accounts/{id}/courses/{id}/announcements|events` (only while ACCEPTED; former members and strangers get the same 404), `/accounts/{id}/events` (combined upcoming). In-app inbox `/accounts/{id}/notifications` (list, unread count, read, read all) and `/notification-preferences` (defaults all on except new-course match; security emails never affected). Students read-only (decision, can change). All new id routes in `IdorMatrixTest` | branch `feature/course-space` |
| 2026-12-03 | Support needs on applications of **every** course type (optional outside SPORTS; encrypted, health-data consent); height / weight stay SPORTS only (400 `BODY_MEASURES_SPORTS_ONLY`). V14 makes height / weight nullable (both or neither). Tests 249, all pass | branch `feature/support-needs` |
| 2026-12-03 | API step 6: applications. Applicant routes under `/accounts/{id}` (apply, list, detail, withdraw, leave, Kurslarım), provider routes under `/providers/{id}` (list, per course, detail, review, tryout invitation, accept, reject, remove; every action needs `version`). Rules: course must be public and accepting; age / Sınıf (Eğitim) / gender (sports) must fit; guardian block required under 18; one active application per applicant (Turkish-folded names, V13); re-apply after an ended one; 20 new applications per account per 24 h. Health support text encrypted; emails after commit with no health data. All new id routes in `IdorMatrixTest`. Decisions Q45–Q49, Q57–Q59 recorded (doc 09) | branch `feature/applications` |
| 2026-12-03 | API step 5: public search and discovery (no token): `GET /courses/search`, `/courses/{id}/public`, `/providers/search`, `/providers/{id}/public`. Only PUBLISHED courses of providers with an active manager; hidden = same 404 as missing. Public: the provider's own contact phone / email (separate from managers' accounts) and social links; exact address + map pin only when the venue has `showExactAddress` on. Never returned: account emails / phones / ids, members, hidden addresses or coordinates (distance rounded to 0.1 km). Online / to-be-agreed courses only with `includeOnline`. Price compared as a monthly figure. Rate limits 120 / min search, 300 / min pages per IP. V11 search indexes + `fold_tr()`. V12: venue address optional with `show_exact_address` (il / ilçe / mahalle required; no pin = ilçe centre), `provider.active` (admin switch, step 9). Decisions Q60–Q62 (doc 09). Bruno folder `08 Search` | branch `feature/search` |
| 2026-12-03 | API step 4: profile view / edit (`PUT /accounts/{id}/profile`: names with the sign-up rules, Turkish mobile phone normalised to `+905…`, home location consistency checks), branch interests (users only, max 20, active branches); activity log entries without values. **IDOR audit:** every endpoint guarded with `@access`, every child record loaded with its parent id, body ids checked against the same provider; new `IdorMatrixTest` tries every route with other people's ids (403 / 404, data unchanged, no leaks, 401 without token). No hole found. Bruno folder `07 Users` | branch `feature/users` |
| 2026-12-03 | **Deployed.** Render service `kursbul-api` (secrets set in Render, never in the repo); DNS at Cloudflare: CNAME `api` → `kursbul-api.onrender.com`, DNS only (grey cloud); Render default `onrender.com` subdomain disabled; custom domain verified. Web Worker `kursbul-vue-ui` on `kursbul.app`. `render.md`: secret command replaced with one that works on Windows PowerShell 5.1 (the old `Fill` one printed all zeros) | (this change) |

## 3. In progress

- **Kursbul now has five course types.** Sport rules (doc 01–11) apply to SPORTS; rules for the other four types are decided (2026-12-02, `docs/research/course-types.md`): height / weight, tryout and gender are sports only; health warnings optional for all; Eğitim uses grade ranges (1.–12. sınıf, university, all levels) instead of age; online allowed for all. Grade range migration + enforcement are **built** (V10, doc 16). Search must filter by type (step 5). Open questions for the non-sport types: doc 09, Q45–Q49. Database tests: 10, all pass (2026-12-02).

### Notes from the auth step
- Decisions (2026-12-02): Argon2id passwords (BouncyCastle 1.87), our own HS256 JWTs (15 min) + rotating refresh tokens (30 days, stored hashed), roles from the database on every request. Unverified accounts can log in but are blocked until they enter the 6-digit email code. A provider's only owner can't delete their account until ownership is handed over. Sign-up answers 202 without tokens (doesn't reveal whether the email exists); the app logs in right after.
- Email provider: **Brevo SMTP** (decided and set up 2026-12-03): domain `kursbul.app` verified, sender `no-reply@kursbul.app`, free plan 300 emails a day; `info@kursbul.app` forwards through Cloudflare Email Routing. The local profile still prints codes to the console (account id only, no email address).
- Owner setup (done 2026-12-03): Google Cloud project with consent screen (testing mode) and the **web** OAuth client (`GOOGLE_CLIENT_IDS` in `.env`; add `https://kursbul.app` as JavaScript origin and rename the consent screen app to "Kursbul"). Apple: App ID `com.kursbul.app` (primary, Sign in with Apple, notification URL `https://api.kursbul.app/api/v1/auth/apple/notifications`), Services ID `com.kursbul.web` (domain `kursbul.app`, return URL `https://kursbul.app/auth/apple/callback`; no localhost), Sign in with Apple key (.p8, outside the repo). Domain `kursbul.app` (Cloudflare), Email Routing `info@kursbul.app`, Brevo sender `no-reply@kursbul.app`.

### Notes from the district centre step
- GeoNames gives a representative point (usually the district seat), not a geometric centroid. Good enough for "near me" service areas.
- 49 "Merkez" districts match the GeoNames row named like the province; 19 Mayıs = "Ondokuzmayıs"; Şemdinli = "Şemdinni" (manual rule in the tool). 5 points are > 150 km from their province median (Gazipaşa, Konya Ereğli / Halkapınar / Kulu, Anamur): checked, they are correct (large provinces).

### Notes from the branch step
- Decisions are in `docs/research/branch-list.md` (section 5). No Zumba anywhere; "crossfit" is only a search alias. EMS is left out (undecided). Motosiklet and Otomobil Sporları are excluded.
- Aliases are stored lowercase. The search code will also fold Turkish characters (ı/i, ş/s…), so "kisisel" finds "kişisel".
- The database doesn't check that an alias's sub-branch belongs to the same branch: the admin code must.

### Notes from the geography step
- Names were cleaned with a fixed rule (the source had lowercased Turkish capitals wrongly) and all 81 provinces / 973 districts match the official list exactly. Villages (*köy*, mevkii, mezra, yayla) are excluded.
- **Never edit an applied migration** (V1, V2…): Flyway checks the checksum. Data fixes go in a new migration (V3…). Exception so far: the rename (2026-12-02 and 2026-12-03, V1–V10) changed the schema name inside the migrations; each time the Neon test DB was rebuilt from scratch.
- Source data credit is in `NOTICE` (MIT). The raw source JSON isn't committed; `tools/geo-seed/README.md` explains how to rebuild V2.

### Notes from the migration step
- Rules that can't be database constraints are left to the service code (when it's written): 18+ at sign-up, guardian for minors, application status transitions, every accessibility question answered, at least one owner per provider, disability types required when approach ≠ STANDARD, "Other" text required when OTHER is picked, review eligibility, `http(s)`-only links, delete order on provider deletion.
- `course.location_id` has no ON DELETE action: deleting a location that a course uses fails until the service handles it.
- The Neon test DB runs **PostgreSQL 19**; Flyway 12.4.0 has verified up to 18 and logs a warning. It works. Pick 17 or 18 for prod unless Flyway supports 19 by then.
- Adding a value to an enum (e.g. a new consent type) needs a migration too, because the database checks the allowed values.

## 4. Next steps (in order)

1. **Owner, next session: email sign-up test on https://kursbul.app** (Brevo delivers the code; check spam). Google and Apple sign-up + login work on prod (2026-12-03; Apple needed `APPLE_CLIENT_IDS=com.kursbul.app,com.kursbul.web` in Render and `VITE_APPLE_CLIENT_ID` as a Cloudflare build variable). Optional: register `kursbul.app` / `no-reply@kursbul.app` under Apple's "Sign in with Apple for Email Communication" so hidden (privaterelay) Apple addresses receive our emails.
   Leftovers: Google client must have origin `https://kursbul.app` (rename "Kursbul Web" / consent app "Kursbul" optional); Apple: revoke the old key and remove `com.courseman.*` identifiers if still there; `docs/COSTS.md`: fill in the kursbul.app and Render Starter prices, remove the deleted courseman.app renewal row (refunded?); board: cards for the rename and deploy, close UI 11 after the tests.
   Idea (not done): SecretsValidator could also refuse an all-zero secret.
   **Later (owner decision 2026-12-03):** the real terms of use (Kullanım Koşulları) and privacy notice (KVKK Aydınlatma Metni) texts, linked from the sign-up forms, with their version numbers. Until then the web sends placeholder versions (`2026-12-01`) and the checkboxes have no link. Part of UI step 2; the KVKK legal check comes first.
   **Google Play developer account** (paid 2026-12-03, $25, see `docs/COSTS.md`), setup not finished: (1) identity check by Google is running (documents uploaded 2026-12-03, takes a few days, Google emails when done); (2) **owner to do:** prove access to a real Android phone by signing in to the Play Console mobile app on it; (3) **owner to do:** verify the phone number(s), possible only after the identity check. Needed before the Android app can be published, not urgent.
2. **Remaining API work before membership** (owner decisions 2026-12-04). **Built 2026-12-05 on `feature/kvkk-settings`:** KVKK clean-up jobs, "download my data", user reports deleted with the account, account language (TR / EN) for emails, settings (change email, active sessions, blocked providers). Built 2026-12-05 on `feature/map-reads`: courses map and read counts. Built 2026-12-05: transit stop suggestions, address-to-pin suggestion and the exact-address-needs-a-pin rule. Built 2026-12-05: images on Cloudflare R2 (doc 25). Built 2026-12-06: new branches and the Akıl ve Zeka Oyunları category (V24). Drafted 2026-12-06: the legal texts (docs/legal), waiting for the data controller details. Next: the API side of the texts (current text versions, withdrawing health consent). Push notification and store keys wait until the mobile apps start.
   **Membership is the last API step:** provider membership (plans, free period, App Store / Google Play purchase checks; doc 09 Q50–Q59; open: Q54; Q56 decided: 1 month free). Every new endpoint with an id goes into `IdorMatrixTest`; every public endpoint into `PublicSearchPrivacyTest`; every admin endpoint into `AdminAccessMatrixTest`.
3. Then the web and mobile UIs. Owner: test Google sign-in on the web (localhost) when convenient.
4. Open product questions for the non-sport types (Q45–Q49) in `docs/09-open-questions.md` before the steps that touch them (search, applications, course space).

## 5. Decisions that are still open

See `docs/09-open-questions.md` ("Still open"). Main ones:
- **Full postal address in the legal texts before launch** (il / ilçe only for now; options: virtual office, mali müşavir's office, home; docs/legal/README.md). Ask the mali müşavir whether the vergi muafiyeti belgesi covers paid memberships.
- Prod database: Neon Launch (or Render) and the **KVKK legal check** before launch (data stored abroad, minors' data, height / weight).
- A limited `kursbul_app` database role for the running API (after the first migrations).
- Spring Boot 4.2 upgrade: later, once it has had a few patch releases.

## 6. Key decisions (short version)

| Topic | Decision | Where |
|---|---|---|
| Backend | Java 21, Spring Boot 4.1.3, Maven | doc 08 |
| Database | PostgreSQL + PostGIS on **Neon** (Free for test, Launch for prod) | doc 08, `docs/setup/neon.md` |
| Images | Cloudflare R2, separate Kursbul buckets | doc 08 |
| Hosting | Render, Frankfurt (Docker; one environment for now: `api.kursbul.app`, web `kursbul.app`) | doc 08, `docs/setup/render.md` |
| Email | Brevo SMTP, `no-reply@kursbul.app` | doc 08 |
| Course types | 5 types (Spor, Sanat, Müzik, El İşi & Hobi, Eğitim), type → category → branch → sub-branch; rules for the non-sport types | `docs/research/course-types.md` |
| Auth | Spring Security + JWT; email + password, Google, Apple | doc 08 |
| Clients | Vue web (providers first), Swift iOS, Kotlin + Jetpack Compose Android (never Flutter) | doc 08 |
| Code layout | `com.kursbul.api.entity.<area>` with `…Entity` classes, enums in `entity/<area>/enums` | CLAUDE.md |
| API style | No `/me` endpoints; explicit ids + ownership checks | CLAUDE.md |

---

## 7. How to start contributing

### Accounts you need
- **GitHub:** access to the repo `bilgesucakir/kursbul-api` and the project board (ask the owner for both invites).
- **Neon:** ask the owner to give you access to the `kursbul-test` project, or to create a **Neon branch** of it for you, so your experiments don't affect hers. Never share database passwords in chat or commits.

### Your machine
1. Install **JDK 21** and an IDE (IntelliJ IDEA recommended). Maven isn't needed; the repo has the Maven wrapper (`mvnw`).
2. Clone the repo **outside OneDrive / cloud-synced folders** (sync can lock files during git operations):
   ```
   git clone https://github.com/bilgesucakir/kursbul-api.git
   ```
3. **Set your own git identity for this repo**, so your commits show as you:
   ```
   git config --local user.name "<your GitHub username>"
   git config --local user.email "<your email>"
   ```
4. Create a **`.env`** file in the repo root (it's git-ignored), using `.env.example` as the template and your Neon connection details. See `docs/setup/neon.md` for the format.
5. Build: `./mvnw -DskipTests package` (Windows: `mvnw.cmd -DskipTests package`). Run: `./mvnw spring-boot:run`, then open `http://localhost:8080/actuator/health`.
6. Tests: start Docker Desktop (`docker desktop start`), then `./mvnw test` (Windows: `mvnw.cmd test`). The database tests start a throwaway PostGIS container; without Docker they are skipped.

### How we work
- **Read `CLAUDE.md`** first: rules for git, security, privacy, dependencies, docs and the code layout. They apply to people and AI assistants alike.
- **Branches:** one feature branch per task, then a pull request. Don't push straight to `main` unless the owner says so.
- **Board:** every task is a card on the GitHub project board (prefixes `[BE]`, `[FE]`, `[Owner]`, `[All]`, `[Later]`). Move your card as you work.
- **New libraries:** check for known vulnerabilities first, and ask the owner (see `docs/checklists/dependency-vulnerability-check.md`).
- **Docs move with the code:** when you change behaviour, update the relevant doc (and this file) in the same change.
- **Product decisions** (anything marked "decided" in `docs/`) go through the owner.
- **Using Claude Code:** it reads `CLAUDE.md` automatically. Keep personal notes in `CLAUDE.local.md` (git-ignored).
