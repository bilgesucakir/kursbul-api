# Setup: Render (API hosting) and Brevo (email)

Click-by-click guide for the owner. Facts checked 2026-12-02; dashboards change, items marked **(check)** may look different.

> **Never paste a secret into chat, an issue, a commit or a file in this repo.** Secrets go into your password manager and into the Render dashboard only. Never reuse a value from your local `.env`.

**Decided 2026-12-02:** one environment for now. API `https://api.kursbul.app`, web `https://kursbul.app`. (The earlier `test.*` / `api-test.*` names are replaced.) A separate prod setup with its own Neon database comes later, before launch.

**Money facts:** the **Starter** instance is paid and always on (**check** the price at render.com/pricing and note it in `docs/COSTS.md`). Render has **no spending cap**. **Every merge to `main` is a deploy** (autoDeploy).

## 1. Neon connection string

Follow `docs/setup/neon.md`. Use the **direct** host (not `-pooler`), in JDBC form with SSL:

```
DB_URL=jdbc:postgresql://ep-xxxx.eu-central-1.aws.neon.tech/neondb?sslmode=require
```

`DB_USERNAME` / `DB_PASSWORD` are the role's login (the owner role at first).

## 2. Brevo setup (email, SMTP)

Free plan: **300 emails/day**. Enough for sign-up codes while we are small.

**Status: DONE (2026-12-03).** The owner set this up: domain `kursbul.app` verified, sender "Kursbul App <no-reply@kursbul.app>", SMTP key created. The steps below stay as a record (and for prod later).

1. Create an account at brevo.com.
2. **Senders, domains & dedicated IPs → Domains → Add a domain:** `kursbul.app`.
3. Brevo shows DNS records: the **Brevo code** (TXT), **DKIM** (TXT or CNAME) and a **DMARC** TXT. Easiest: the **Cloudflare one-click option** (Brevo asks you to sign in to Cloudflare and adds the records). Otherwise add each record by hand in Cloudflare → `kursbul.app` → DNS (set to **DNS only**). Then click **Authenticate** in Brevo.
4. **Senders:** add `no-reply@kursbul.app` as a sender.
5. **SMTP & API → SMTP:** note the **SMTP login** (shown there) and click **Generate a new SMTP key**. Copy it once into your password manager.
6. Values for Render: `MAIL_HOST=smtp-relay.brevo.com`, `MAIL_PORT=587` (STARTTLS, already required in `application.yml`), `MAIL_USERNAME` = the SMTP login, `MAIL_PASSWORD` = the SMTP key, `MAIL_FROM=no-reply@kursbul.app`.

**DNS note (one SPF only):** Cloudflare Email Routing already adds an SPF record. A domain may have only ONE SPF TXT record, so never add a second one. If Brevo ever asks for SPF, change the existing record to `v=spf1 include:_spf.mx.cloudflare.net include:spf.brevo.com ~all`. Current records: Brevo DKIM CNAMEs, the brevo-code TXT, one DMARC, one shared SPF.

## 3. Generate the three secrets (PowerShell)

Run this **three times**, once per secret (works in Windows PowerShell 5.1 and PowerShell 7). The three values must all differ, and must never be `AAAA…=` (all zero bytes).

```powershell
$b = New-Object byte[] 32; $r = [System.Security.Cryptography.RandomNumberGenerator]::Create(); $r.GetBytes($b); [Convert]::ToBase64String($b)
```

Use one for `JWT_SECRET`, one for `TOKEN_PEPPER`, one for `ENCRYPTION_KEY` (this one must be exactly 32 bytes; the snippet gives that). Store them in your password manager. **Losing `ENCRYPTION_KEY` makes encrypted data unreadable, and changing `JWT_SECRET` logs everyone out.**

## 4. Create the Render service

1. Sign up at render.com (GitHub sign-in is fine) and create a **workspace**. Add a payment card (Starter is paid).
2. **New → Blueprint**, connect the GitHub repo `bilgesucakir/kursbul-api`, branch `main`. Render reads `render.yaml`: service `kursbul-api`, Docker, **Frankfurt**, plan **Starter**.
   - Alternative: **New → Web Service → Docker**, same repo, region Frankfurt, Starter, health check path `/actuator/health`, and add the variables by hand.
3. Render asks for every variable marked `sync: false`. Fill them in:

| Variable | Value |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | From step 1 |
| `JWT_SECRET`, `TOKEN_PEPPER`, `ENCRYPTION_KEY` | From step 3 |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` | From step 2 |
| `CORS_ALLOWED_ORIGINS` | `https://kursbul.app` (exact origins, comma separated, no `*`) |
| `GOOGLE_CLIENT_IDS` | Optional. Comma separated Google client ids (web / iOS / Android). Empty: Google sign-in answers 503 |
| `APPLE_CLIENT_IDS` | Optional. App bundle id and / or web Services ID |
| `APPLE_TEAM_ID`, `APPLE_KEY_ID` | Optional, from the Apple developer account |
| `LEGAL_TERMS_VERSION`, `LEGAL_PRIVACY_VERSION`, `LEGAL_HEALTH_CONSENT_VERSION`, `LEGAL_GUARDIAN_VERSION`, `LEGAL_COOKIES_VERSION`, `LEGAL_BASE_URL` | Optional, not secret. The current versions of the legal texts (default `2026-12-01`) and the site that serves them (default `https://kursbul.app`). Set the versions to the publish date of each text at go-live; only the current versions are accepted at sign-up and on an application ([doc 26](../26-api-legal.md)) |
| `R2_ENDPOINT`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET`, `R2_PUBLIC_BASE_URL` | Optional, **all five or none** (a half-filled set stops the start). Picture storage in Cloudflare R2, see [r2.md](r2.md). None: the app starts, picture uploads answer 503 `IMAGES_NOT_CONFIGURED` |
| `APPLE_PRIVATE_KEY` | Optional. The **full contents** of the `.p8` file including the `-----BEGIN PRIVATE KEY-----` and `-----END PRIVATE KEY-----` lines. Paste it in the multi-line field |
| `APPLE_IAP_KEY_ID`, `APPLE_IAP_ISSUER_ID`, `APPLE_IAP_PRIVATE_KEY` | **Reserved, still not used** (added by the owner 2026-12-06). Step 10 (doc 27) verifies signed App Store data without them; they are for a later step that asks the App Store Server API for the current state. The App Store In-App Purchase key from App Store Connect → Users and Access → Integrations → In-App Purchase: its Key ID, the Issuer ID and the **full contents** of the `.p8` file (with the BEGIN / END lines). Secrets: Render only, never in git or chat. The API ignores them for now |
| `MEMBERSHIP_ENFORCE` | Optional, default `false`. `true` turns the membership rules on (publishing, public visibility, limits, features; doc 27). **Keep `false` until launch** |
| `APPLE_BUNDLE_ID` | The bundle id of the iOS app. Empty (default) = store endpoints answer 503. Not a secret |
| `APPLE_ENVIRONMENTS` | Optional, default `Production`. Add `Sandbox` (`Production,Sandbox`) while testing purchases |
| `APPLE_PRODUCTS_STARTER`, `APPLE_PRODUCTS_PRO` | Comma-separated App Store product ids of each plan (Starter 349,99 TL, Pro 699,99 TL a month; prices are set in App Store Connect). Put both products in **one subscription group** with Pro ranked above Starter (upgrade at once, downgrade at renewal; doc 27). In App Store Connect set the server notification URL (production and sandbox) to `https://api.kursbul.app/api/v1/store/apple/notifications` |
| `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` | Google Play purchases of the membership ([doc 27](../27-api-membership.md)). The **full contents** of the JSON key of the Google Cloud service account `kursbul-play` (Google Play Android Developer API enabled; invited in Play Console with View financial data and Manage orders and subscriptions). Secret: Render only, never in git or chat. Empty: the Google purchase endpoints answer 503 |
| `GOOGLE_PLAY_ALLOW_TEST_PURCHASES` | `false`. Set `true` only while license testers try purchases, then back to `false` |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | **Set on Render 2026-12-23** (Firebase project `kursbul-25686`). Optional. The **full contents** of the Firebase service account JSON key ([setup/firebase.md](firebase.md)). Empty: no push notifications are sent; everything else works ([doc 35](../35-api-push.md)) |

   `SPRING_PROFILES_ACTIVE=prod` and `JAVA_OPTS` are already set by `render.yaml`. Leave the ones you don't have yet empty or skip them (Apple/Google are optional); the five mail and secret settings are **required**, the app refuses to start without them.
4. Click **Apply / Create**. The first build takes a few minutes (Maven downloads dependencies).

## 5. First deploy and logs

- Service page → **Logs** shows the build and then the app output. Flyway runs the migrations on the first start.
- A line like `Refusing to start, invalid security settings: ...` names the missing setting (never its value). Fix it under **Environment** and Render redeploys.
- Healthy: the deploy turns **Live** and `https://<service>.onrender.com/actuator/health` answers `{"status":"UP"}`.

## 6. Custom domain `api.kursbul.app`

1. Render → the service → **Settings → Custom Domains → Add**: `api.kursbul.app`. Render shows the target `<service>.onrender.com`.
2. Cloudflare → `kursbul.app` → DNS → **Add record:** type **CNAME**, name `api`, target `<service>.onrender.com`, proxy status **DNS only (grey cloud)**.
3. Back in Render click **Verify**. Render issues the TLS certificate (a few minutes).
4. Check `https://api.kursbul.app/actuator/health` shows `UP`.

**Keep the record grey (DNS only).** Rate limits use the client IP from Render's `X-Forwarded-For`, trusted only from Render's internal proxy. If the record is ever proxied through Cloudflare (orange), the real client address arrives in `CF-Connecting-IP` instead and **that handling must be added to the API first** (not implemented yet), or all clients would share a few Cloudflare addresses.

## 7. What to update afterwards

- **Web app:** its origin `https://kursbul.app` is already in `CORS_ALLOWED_ORIGINS`. Add any further origin (comma separated) only when needed.
- **Google sign-in:** nothing to change for the API (it only checks the client ids in `GOOGLE_CLIENT_IDS`).
- **Apple sign-in:** nothing for the API itself. In the Apple developer account set the server-to-server notification URL, once that endpoint exists, to the `https://api.kursbul.app/...` address from `docs/13-auth.md`.
- Add the Render and Brevo costs to `docs/COSTS.md`.

## 8. Good to know

- **Memory (2026-12-08):** the Starter instance has 512 MB. `JAVA_OPTS` (render.yaml and Dockerfile) caps the heap at 160 MB and the other JVM areas so the process stays near 410 MB. If Render ever mails "exceeded its memory limits", check Metrics → Memory first; raise `-Xmx` only together with a bigger plan. A value typed for `JAVA_OPTS` in the dashboard overrides render.yaml.
- Rate limits are kept in memory, so run **one instance only** (do not scale out) until they move to a shared store.
- Swagger is off; only `/actuator/health` is exposed (no details).
- To roll back a bad deploy: service → **Events/Deploys** → pick an earlier deploy → **Rollback** **(check)**. Database migrations are not rolled back.
