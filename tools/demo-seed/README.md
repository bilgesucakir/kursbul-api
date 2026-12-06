# Demo seed (TEST database only)

Three clearly marked demo providers (Kadıköy Voleybol Kulübü, Çankaya Sanat ve Müzik Atölyesi, Karşıyaka Matematik Özel Ders),
each with one location and published courses, so the web app and the public API have something to show.

- This is **not** a Flyway migration. It lives outside `src/main/resources/db/migration` and never runs automatically.
- Run it **by hand against the TEST (Neon) database only. Never against the launch database.**
- **Delete before launch: run `cleanup.sql`.**

## Files

| File | What it does |
| --- | --- |
| `seed.sql` | One transaction. Deletes any earlier demo rows, then inserts 3 no-login demo manager accounts, 3 providers, 3 locations, 5 published courses (schedule, price, sub-branches). Idempotent, but a rerun also drops the owner links (run `link-owners.sql` again). |
| `link-owners.sql` | Makes three real, registered, email-verified accounts the OWNER of the three demo providers (`--owner1/2/3`), then removes the no-login demo managers from those providers. Refuses (error, nothing changed) if an account is missing, unverified, not ACTIVE, an ADMIN, or already manages another provider. A USER account is switched to PROVIDER_MANAGER. |
| `cleanup.sql` | One transaction. Deletes all demo data, including anything users created against the demo courses, the owner links and the demo manager accounts. Real owner accounts are never deleted or changed (they stay PROVIDER_MANAGER). Other providers are not touched. |
| `RunSql.java` | The runner (see below). |

Markers: fixed ids (`md5('kursbul-demo:...')::uuid`), provider names start with `Demo · `, emails end with `@demo.kursbul.app`.
`provider` and `course` have no slug column, so there are no `demo-` slugs. The files are UTF-8.

The demo manager accounts have no password row, so nobody can log in as them. Because a provider is public only while it has an
ACTIVE manager, they are what makes the providers visible until the real owners are linked. Visibility needs no membership row
while `MEMBERSHIP_ENFORCE` is false; with enforcement on, the providers would hide after the free period (1 month after seeding).

## How to run

From the repo root (it reads `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` from `.env` and never prints them; no psql needed, the
Postgres driver comes from the local Maven cache after one `./mvnw compile`). PowerShell:

```powershell
$jar = (Get-ChildItem "$HOME.m2epositoryorgpostgresqlpostgresql" -Recurse -Filter "postgresql-*.jar" | Select-Object -First 1).FullName
java -cp $jar tools/demo-seed/RunSql.java tools/demo-seed/seed.sql
java -cp $jar tools/demo-seed/RunSql.java tools/demo-seed/link-owners.sql --owner1 <kurum1 email> --owner2 <kurum2 email> --owner3 <kurum3 email>
java -cp $jar tools/demo-seed/RunSql.java --query "select count(*) from kursbul.course"
java -cp $jar tools/demo-seed/RunSql.java tools/demo-seed/cleanup.sql
```

Run on 2026-12-06 against the Neon test DB: 3 providers, 3 locations, 5 published courses; all 5 returned by the live
`GET /api/v1/courses/search`; a second run of seed.sql gave the same counts. Owner emails are passed on the command line,
never committed.

Order: `seed.sql`, then `link-owners.sql` (needs the three owner accounts registered and verified first). Before launch:
`cleanup.sql`.
