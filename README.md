# Kursbul API

Kursbul is a platform that connects families and students with course providers (sports, art, music, crafts & hobbies, and education/tutoring): users (students and their families) search, compare and apply, and providers (clubs, schools, individual coaches) publish their courses. This repository is the backend API that serves the iOS, Android and web clients. It is a Spring Boot application on PostgreSQL + PostGIS.

**New here? Start with [docs/STATUS.md](docs/STATUS.md)**: project status and how to get set up.

## Requirements

- Java 21
- Maven (use the included wrapper: `./mvnw`, or `mvnw.cmd` on Windows)
- A PostgreSQL database with PostGIS and citext (we use Neon, see docs/setup/neon.md)

## Build

```
./mvnw -DskipTests package
```

## Settings (environment variables)

Copy `.env.example` to `.env` for local use. The `.env` file is git-ignored.

| Variable | Meaning |
|---|---|
| `DB_URL` | JDBC URL of the database, e.g. `jdbc:postgresql://localhost:5432/kursbul` |
| `DB_USERNAME` | Database user |
| `DB_PASSWORD` | Database password |

Legal text versions (docs/26-api-legal.md): `LEGAL_TERMS_VERSION`, `LEGAL_PRIVACY_VERSION`, `LEGAL_HEALTH_CONSENT_VERSION`, `LEGAL_GUARDIAN_VERSION`, `LEGAL_COOKIES_VERSION` (all default `2026-12-01`, the only versions accepted at sign-up and on an application; set them to the publish date at go-live) and `LEGAL_BASE_URL` (default `https://kursbul.app`).

Optional settings (not environment variables by default; Spring relaxed binding also accepts them as `KURSBUL_OSM_ENABLED` and so on): `kursbul.osm.enabled` (default true; the test profile sets false), `kursbul.osm.nominatim-url`, `kursbul.osm.overpass-url`, `kursbul.osm.nominatim-min-interval` (1s), `kursbul.osm.overpass-min-interval` (2s), `kursbul.osm.max-wait` (2s), `kursbul.osm.geocode-cache-ttl` (24h), `kursbul.osm.transit-cache-ttl` (7d), `kursbul.osm.cache-max-entries` (2000), `kursbul.osm.transit-radius-m` (800); rate limits `kursbul.rate-limit.geocode-per-account-per-hour` (30), `transit-suggestions-per-account-per-hour` (60) and `equipment-uploads-per-provider-per-hour` (30, the Malzeme upload check of one kurum, see docs/34-api-equipment.md). See docs/15-api-providers.md.

Admin two-factor (docs/13-auth.md, docs/23-api-admin.md section 9): `ADMIN_REQUIRE_2FA` (`kursbul.admin.require-2fa`, default `true`; the admin routes answer 403 `ADMIN_2FA_REQUIRED` for an admin without 2FA; keep it on, only tests turn it off) and `kursbul.admin.two-factor-challenge-ttl` (default 5m). Sign-in codes are limited like login (buckets `2fa-ip` / `2fa-account`).

## Documentation

Product and design docs live in [docs/](docs/). The data model is in [docs/12-data-model.md](docs/12-data-model.md).

## API docs (Swagger)

With the `local` profile the app serves Swagger UI at http://localhost:8080/swagger-ui/index.html (OpenAPI JSON at `/v3/api-docs`). It is switched off in every other profile, prod included. Details: [docs/13-auth.md](docs/13-auth.md#api-docs-swagger).
