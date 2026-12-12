# 13. Authentication and accounts (part 1: email + password, part 2: Google and Apple)

Status: built (branch `feature/auth`). Part 2 (Google and Apple sign-in) has its own section below. Schema: [12-data-model.md](12-data-model.md) section 2 and migration `V8__auth.sql`. Security rules: [checklists/login-security-checklist.md](checklists/login-security-checklist.md).

## Tokens

| Token | Format | Lifetime | Stored |
|---|---|---|---|
| Access token | JWT, HS256. Claims: `sub` = account id, `tv` = token version, `iat`, `exp`, `iss` = `kursbul-api`, `jti`, `use` = `access`. **No roles, no email.** | 15 minutes | not stored |
| Refresh token | 32 random bytes, Base64url | 30 days | only `HMAC-SHA256(TOKEN_PEPPER)` as hex in `refresh_token.token_hash` |

- On **every request** the account is loaded from the database by `sub`. The request gets 401 if the account is gone, `DISABLED`, or `tv` differs from `account.token_version`. Roles (`ROLE_USER`, `ROLE_PROVIDER_MANAGER`, `ROLE_ADMIN`) come from `account_type`; the `EMAIL_VERIFIED` authority from `email_verified_at`.
- **Rotation:** each refresh marks the old token `used_at` and creates a new one in the same `family_id`. Presenting a used or revoked token again **revokes the whole family** (theft detection) and answers 401 `INVALID_REFRESH_TOKEN`. Two parallel refreshes with the same token are serialised by a row lock; the second counts as reuse.
- **Revoked** on: logout (that family), "log out everywhere", password change, password reset (all tokens + `token_version + 1`), account deletion (rows are deleted). Logout does not kill the access token that is already out (max 15 minutes); "log out everywhere", password change and reset do (through `tv`).
- A client may send a stale `Authorization` header to the public endpoints (typical for `/auth/refresh`): it is ignored there.

## Passwords

Argon2id (Spring `Argon2PasswordEncoder`, Bouncy Castle 1.87): 19 MiB memory, 2 iterations, 1 lane, 16-byte salt (OWASP minimum, a little above Spring's defaults). Rules (server side): 10 to 128 characters, at least one letter and one digit; the maximum is checked **before** hashing. For an unknown email (or an account without a password) a dummy Argon2 check runs, so timing is the same. A semaphore (`hash-concurrency`, default 3) limits parallel hashing; when full, the request waits at most 300 ms, then gets **503 `SERVER_BUSY`**.

## One-time codes

6 digits (SecureRandom), stored as `HMAC-SHA256(pepper)` bound to account + purpose, valid 15 minutes, single use, **5 wrong tries kill the code**, 60 seconds between two codes of the same purpose (429 `CODE_COOLDOWN`; for password reset the cooldown is silent). A new code kills older unused codes of the same purpose (they get `used_at`). Purposes: `VERIFY_EMAIL`, `RESET_PASSWORD`, `DELETE_ACCOUNT`, `DELETE_PROVIDER` (see doc 15), `EMAIL_CHANGE_OLD` and `EMAIL_CHANGE_NEW` (see "Settings" below). Every failure (wrong, expired, used, none) gives the same `INVALID_OR_EXPIRED_CODE`.

## Encryption of fields

`FieldEncryptor` (`util`): AES-256-GCM, random 12-byte IV, stored as `v1:<base64url(iv+ciphertext+tag)>`. The key version is part of the authenticated data, so key rotation is possible (add `v2`, new values use it, `v1` values still decrypt). Tampering throws `FieldDecryptionException`. Used for the Apple refresh token (also inside the signup token) (`auth_identity.provider_refresh_token_enc`).

## Email verification gate

An account with an unverified email **can log in**, but every endpoint is refused with **403 `EMAIL_NOT_VERIFIED`** except: the public auth endpoints, `POST /auth/logout`, the two email-verification endpoints, `GET /accounts/{id}`, `POST /accounts/{id}/deletion-code` and `DELETE /accounts/{id}`. The allow-list lives in `SecurityConfig`; new endpoints are "verified only" by default.

## Endpoints

JSON only (`application/json`), unknown fields are rejected (400). No `/me` URLs: the id is in the path and checked with `@access` (`AccessService`: `isSelf`, `isSelfOrAdmin`, `isAdmin`, `isProviderMember`, `isProviderOwner`).

| Endpoint | Who | Answer |
|---|---|---|
| `POST /api/v1/auth/register` | public | **202** always (see decision below) |
| `POST /api/v1/auth/login` `{email, password, deviceLabel?}` | public | 200 `{result: "SESSION", accessToken, refreshToken, accessTokenExpiresIn, accountId, emailVerified}`, or for an admin with two-factor on `{result: "TWO_FACTOR_REQUIRED", challengeToken, challengeExpiresIn}` (below) |
| `POST /api/v1/auth/2fa/verify` `{challengeToken, code, deviceLabel?}` | public | 200 the token pair (as login), 401 `INVALID_TWO_FACTOR_CODE` |
| `POST /api/v1/auth/refresh` `{refreshToken, deviceLabel?}` | public | 200, same shape |
| `POST /api/v1/auth/password-reset/request` `{email}` | public | **202** the same for known and unknown emails |
| `POST /api/v1/auth/password-reset/confirm` `{email, code, newPassword}` | public | 204, revokes all sessions; also marks the email verified |
| `POST /api/v1/auth/logout` `{refreshToken}` | logged in | 204, revokes that token's family |
| `GET /api/v1/accounts/{accountId}` | self or admin | 200 (no secrets; `hasPassword` says whether a password exists) |
| `POST /api/v1/accounts/{accountId}/email-verification/confirm` `{code}` | self | 204 |
| `POST /api/v1/accounts/{accountId}/email-verification/resend` | self | 202 |
| `POST /api/v1/accounts/{accountId}/deletion-code` | self | 202, only for accounts **without** a password (else 409 `PASSWORD_REAUTH_REQUIRED`) |
| `DELETE /api/v1/accounts/{accountId}` `{password?, code?, googleIdToken?, appleIdentityToken? + rawNonce?}` | self | 204 |
| Part 2: `POST /auth/google`, `/auth/apple`, `/auth/social/complete`, `/auth/apple/notifications`, `/auth/apple/android-callback`, `/auth/apple/handoff`; `GET, POST, DELETE /accounts/{accountId}/identities...` | see part 2 | see part 2 |
| `POST /api/v1/accounts/{accountId}/sessions/revoke-all` | self, verified | 204 |
| `PUT /api/v1/accounts/{accountId}/password` `{currentPassword, newPassword}` | self, verified | 204, revokes all sessions (log in again) |
| `GET /api/v1/accounts/{accountId}/sessions`, `DELETE .../sessions/{sessionId}` | self, verified | list / 204, see "Settings" |
| `POST /api/v1/accounts/{accountId}/email-change/code`, `POST .../email-change`, `POST .../email-change/confirm` | self, verified | 202 / 202 / 204, see "Settings" |

Sign-up body: `email, password, firstName, lastName, birthDate (yyyy-MM-dd), accountType (USER | PROVIDER_MANAGER), acceptedTermsVersion, acceptedPrivacyVersion`. `ADMIN`, `role` or any other field gives 400. 18+ is checked against today's date in **Europe/Istanbul**. Email is trimmed and lower-cased. Two `consent_record` rows (`TERMS`, `PRIVACY_NOTICE`) are written with the given versions. **Only the current versions are accepted** (400 `LEGAL_VERSION_OUTDATED`, same for social sign-up completion): get them from the public `GET /api/v1/legal/versions` ([doc 26](26-api-legal.md)). An `ADMIN` account is created by hand in the database, never through the API: [setup/admin-account.md](setup/admin-account.md), [doc 23](23-api-admin.md). A sign-in of an admin writes an `ADMIN_LOGIN` activity entry (any method).

### Decisions beyond the owner brief
- **Sign-up answers 202 with no tokens, for new and existing emails alike.** The owner asked both "don't reveal duplicates" and "return the token pair"; they conflict (tokens only for new accounts would reveal who is new). The client logs in right after sign-up (unverified accounts may log in). For an existing email nothing is sent and nothing changes; the password is still hashed so timing is similar. Residual leak: sending the mail for a new account takes time (SMTP); making mail sending asynchronous would close it.
- **Deletion:** an admin cannot delete another account through this endpoint (self only). An unknown listener failure (`AccountDeletionListener`) rolls the deletion back.
- Account deletion deletes the `activity_log` rows where the account is actor or subject, plus rows with `target_type = 'APPLICATION'` of its applications (no foreign key there); everything else goes through `ON DELETE CASCADE`.
- Disabled account with the **correct** password: 403 `ACCOUNT_DISABLED` (wrong password stays 401 `INVALID_CREDENTIALS`).
- The password-reset code is only sent for accounts that have an email-password identity.

## Input rules (all auth requests)

Every request body is checked (`@Valid`); a broken rule gives **400 `VALIDATION_FAILED`** and the error body never repeats the input.

| Field | Rule |
|---|---|
| `firstName`, `lastName` (sign-up, social complete) | Required. Trimmed, and runs of spaces (also no-break spaces) become one space. Then 1–100 characters, **starts with a letter**, and only letters (any language, with accents), spaces, `'`, `’`, `-` and `.` (`Text.PERSON_NAME`). So empty, only spaces, digits (`Ali3`), symbols, HTML and invisible characters are refused. |
| `firstName`, `lastName` (`POST /auth/apple`) | Optional hints from Apple: cleaned the same way, and **dropped (null), not refused**, when they break the rule, so the sign-in never fails over a name. The person types the name on the sign-up form. |
| `email` (sign-up, login, password reset) | Required, max 254, `@Email` plus one `@`, no spaces and a dot in the domain (`Text.EMAIL`; `a@b` is refused). Trimmed and lower-cased. |
| `password` / `newPassword` | 10–128 characters, at least one letter and one digit (`WEAK_PASSWORD`); over 128 is `VALIDATION_FAILED`. |
| `birthDate` | `yyyy-MM-dd` and a real date (`1990-02-30` or `17.05.1990` give 400 `INVALID_REQUEST`), in the past, not before 1900-01-01, and 18+ in Europe/Istanbul (`UNDERAGE`). |
| `code` | Exactly 6 digits. |
| `acceptedTermsVersion`, `acceptedPrivacyVersion` | Required, max 20, letters, digits, `.`, `_`, `-`, and equal to the current version (400 `LEGAL_VERSION_OUTDATED`, doc 26). |
| `accountType` | `USER` or `PROVIDER_MANAGER` only. |
| Tokens (`refreshToken`, `idToken`, `identityToken`, `signupToken`, `rawNonce`) | Required where used, with a length cap; then checked cryptographically. |
| `deviceLabel` | Optional, max 100, no control characters. |
| Any extra field (`role`, `id`…) | 400 `INVALID_REQUEST`. |

The web client (`kursbul-vue-ui/src/validation.ts`) runs the same rules before sending, so people see the message under the field.

**IDOR protection** (every id guarded with `@access`, children looked up by their parent id, body ids checked, matrix test): [doc 17](17-api-users.md#idor-protection).

## Error body and codes

Always `{ "code": "...", "message": "..." }`; messages are fixed texts and never echo input, passwords, tokens or codes.

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST` (unreadable JSON, unknown field, bad enum), `WEAK_PASSWORD`, `UNDERAGE`, `LEGAL_VERSION_OUTDATED` (doc 26), `INVALID_OR_EXPIRED_CODE`, `REAUTHENTICATION_REQUIRED` |
| 401 | `UNAUTHENTICATED`, `INVALID_CREDENTIALS`, `INVALID_REFRESH_TOKEN` |
| 403 | `FORBIDDEN`, `EMAIL_NOT_VERIFIED`, `ACCOUNT_DISABLED`, `REAUTHENTICATION_FAILED` |
| 404 | `NOT_FOUND` |
| 405 / 415 | `METHOD_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE` |
| 409 | `SOLE_PROVIDER_OWNER`, `NO_PASSWORD_IDENTITY`, `PASSWORD_REAUTH_REQUIRED` |
| 429 | `TOO_MANY_REQUESTS`, `CODE_COOLDOWN` (with `Retry-After`) |
| 500 / 503 | `INTERNAL_ERROR`, `SERVER_BUSY` |

## Rate limits

In memory, fixed windows, **one instance only** (counters reset on restart and are not shared). Keys are hashed; expired entries are swept once a minute; at most 100 000 keys are tracked (a full table answers 429 for new keys). The client address is `request.getRemoteAddr()` only. On prod (Render) Tomcat rewrites it from `X-Forwarded-For` only when the TCP peer is an internal proxy (`application-prod.yml`); the API DNS record must stay DNS only at Cloudflare (a Cloudflare proxy would need `CF-Connecting-IP` handling first, see `docs/setup/render.md`).

| Rule (settings `kursbul.rate-limit.*`) | Default |
|---|---|
| login: per IP / per email | 20 / 10 per 15 min |
| code checks (verify, reset confirm, delete): per IP / per account | 30 / 10 per 15 min |
| resend and deletion-code: per IP / per account | 10 / 5 per hour |
| Google / Apple sign-in, complete, link (own counters `social-*`): per IP (and per account for link) | same numbers as login |
| Apple notifications: per IP | same as refresh |
| Apple Android callback (`apple-android-callback-ip`): per IP, `kursbul.rate-limit.apple-callback-per-ip` / `apple-callback-window` | 30 per 10 min (429 plain text) |
| Apple Android handoff: per IP, the same `social-ip` counter as `/auth/apple` | same numbers as login |
| password reset request: per IP / per email | 10 / 5 per hour |
| sign-up: per IP | 10 per hour |
| refresh: per IP | 120 per minute |
| public search (course and provider search): per IP | 120 per minute (`search-per-ip`); public course / provider pages 300 per minute (`public-read-per-ip`), see [doc 18](18-api-search.md) |
| email change request and `/code` (buckets `email-change-ip` / `email-change-account`): per IP / per account | the resend numbers (10 / 5 per hour); wrong passwords and wrong codes also count in the code-check limit (30 / 10 per 15 min) |
| data export (`data-exports-per-account-per-day`) | 5 per 24 h per account (429 with `Retry-After`) |
| saving and removing saved courses (`saved-courses-per-account-per-minute`, bucket `saved-courses-account`) | 120 per minute per account, both routes share it (429 with `Retry-After`); the two reads are not limited |
| course join code lookups and joins (`join-code-per-ip` 60, `join-code-per-account` 20 per `join-code-window` 15 min; buckets `join-code-ip` / `join-code-account`); wrong codes count too | 429 `TOO_MANY_REQUESTS` with `Retry-After`, see [doc 31](31-api-course-joins.md) |
| new joins (`course-joins-per-account-per-day`, counted in the database) | 20 per 24 h per account (429 `JOIN_LIMIT_REACHED`) |
| password hashing concurrency | 3, wait 300 ms, then 503 |

Password change counts against the login limits. Accounts are never locked: the limit only slows down.

## Settings (environment variables, placeholders in `.env.example`)

| Variable | Meaning |
|---|---|
| `JWT_SECRET` | Base64, at least 32 bytes after decoding |
| `TOKEN_PEPPER` | Base64, at least 32 bytes (HMAC key for refresh tokens and codes) |
| `ENCRYPTION_KEY` | Base64, exactly 32 bytes (AES-256) |
| `CORS_ALLOWED_ORIGINS` | comma separated exact origins; empty (default) = no cross-origin access; no `*` on prod |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` | SMTP (provider chosen at deploy). With `MAIL_HOST` empty, `local` / `test` log the code instead: `verification code for account <uuid>: 123456` (never the address) |

The app **refuses to start** when a secret is missing, is not Base64, is too short, equals another secret, or is a known development value. On profile `prod` it also needs `MAIL_HOST` and `MAIL_FROM`. Development values live in `application-local.yml` / `application-test.yml` and are accepted only when `local` or `test` is active and `prod` is not. Generate real ones with `openssl rand -base64 32`. Check: `SecretsValidator` / `AppSecrets` (unit tests in `SecretsValidatorTest`).

Other: CSRF is off (bearer tokens only, no cookies, no sessions); default deny; security headers (CSP `default-src 'none'`, no-referrer, frame deny); Jackson fails on unknown properties.

## Sign in with Google and Apple (part 2)

Code: `client/` (verifiers, Apple client), `service/auth/` (`SocialAuthService`, `SocialAccountStore`, `SignupTokenService`; implementations in `service/auth/impl`), `service/account/IdentityService`. No schema change (V8 already has the columns).

### Verifying the provider token
- Signature: `NimbusJwtDecoder.withJwkSetUri(...)`, **RS256 only**, key set cached by Nimbus, fetched with 3 s connect / 5 s read timeouts. Google: `https://www.googleapis.com/oauth2/v3/certs`, Apple: `https://appleid.apple.com/auth/keys`. The decoders live in one bean (`SocialJwtDecoders`) so tests can swap in their own RSA key.
- **Google:** `iss` is `accounts.google.com` or `https://accounts.google.com`; `aud` is one of `GOOGLE_CLIENT_IDS`; `exp` / `iat` checked with 60 s skew; `email_verified` must be `true` and `email` present; subject = `sub`.
- **Apple:** `iss` = `https://appleid.apple.com`; `aud` is one of `APPLE_CLIENT_IDS`; **`nonce` claim must equal the lowercase hex SHA-256 of the `rawNonce` the client sends** (iOS convention), compared in constant time. `email` can be missing on later sign-ins; Apple emails count as verified (`is_private_email` is read but not stored).
- Provider without client IDs: **503 `PROVIDER_NOT_CONFIGURED`**. Any other failure (bad signature, wrong `iss` / `aud`, expired, unverified email, nonce mismatch, key set unreachable): **401 `INVALID_SOCIAL_TOKEN`**, no details.

### Endpoints
All of these are public and rate limited per IP (like login, own counter `social-ip`; Apple notifications use the refresh limit).

| Endpoint | Body | Answer |
|---|---|---|
| `POST /api/v1/auth/google` | `{idToken, deviceLabel?}` | `SocialSignInResponse` |
| `POST /api/v1/auth/apple` | `{identityToken, rawNonce, authorizationCode?, firstName?, lastName?, deviceLabel?}` | same |
| `POST /api/v1/auth/social/complete` | `{signupToken, birthDate, accountType (USER \| PROVIDER_MANAGER), acceptedTermsVersion, acceptedPrivacyVersion, firstName, lastName, deviceLabel?}` | same, always `SESSION` |
| `POST /api/v1/auth/apple/notifications` | `{payload}` (Apple's signed JWT) | 200, or 400 `INVALID_NOTIFICATION` |
| `POST /api/v1/auth/apple/android-callback` | form post from Apple, see "Apple sign-in on Android" | 303 to the return page, or plain 400 / 413 / 429 |
| `POST /api/v1/auth/apple/handoff` | `{handoff, rawNonce, deviceLabel?}` | same as `/auth/apple`, or 401 `INVALID_APPLE_HANDOFF` |

`SocialSignInResponse` is one of:
- `{"result":"SESSION", "accessToken", "refreshToken", "accessTokenExpiresIn", "accountId", "emailVerified"}` (same fields as login), or
- `{"result":"SIGNUP_REQUIRED", "signupToken", "email", "firstName", "lastName"}`: the data to prefill the sign-up form (names come from Google's token, or from the Apple request body; may be null).

### Sign-in logic
1. **Identity `(GOOGLE|APPLE, sub)` exists:** the account must be `ACTIVE` (else 403 `ACCOUNT_DISABLED`); `last_used_at` is set, `provider_email` updated if it changed; session started.
2. **No identity, but an account has the provider email:** linked automatically **only if that account's email is verified** (the provider email is verified by definition); identity created, session started. If the account's email is **not verified: 409 `ACCOUNT_EXISTS_UNVERIFIED`**. Reason (account takeover): someone could have registered the victim's email with their own password; linking Google to that account would leave the attacker's password working. The person must log in with the password and verify first, then link from inside the app.
3. **Otherwise** `SIGNUP_REQUIRED`. Nothing is stored yet. Apple without an email and without an identity cannot sign up: 400 `SOCIAL_EMAIL_MISSING` (tell the person to remove the app in their Apple ID settings and try again).
4. `POST /auth/social/complete` creates the account with the same rules as email sign-up (18+ in Europe/Istanbul, two consent records, no role field, `ADMIN` impossible) with **`email_verified_at = now`**, the identity and the consents, then returns `SESSION`. The email comes from the signup token, not from the body. A reused token (identity exists now) gives 409 `IDENTITY_IN_USE`; if an account with that email appeared in between, 409 `ACCOUNT_EXISTS`.

### Signup token
Our own JWT (HS256, same key as access tokens, **10 minutes**): `use = "social_signup"`, `method`, `provider_sub`, `email`, and `apple_rt_enc` (the Apple refresh token, **encrypted with `FieldEncryptor`**, only if Apple gave one). Because the key is shared, **every access token now carries `use = "access"`** and the access path (`AccountJwtAuthenticationConverter`) rejects any token whose `use` is not `access`; the signup parser requires `use == social_signup`. So neither can be used in place of the other. (Access tokens issued before this change have no `use` claim and stop working: users log in again.)

### Calls for each client
- **iOS:** make a random `rawNonce`; give Apple `SHA256(rawNonce)` as hex lowercase in the request; send `identityToken`, `rawNonce`, `authorizationCode` (and the name, which Apple only gives the first time) to `POST /auth/apple`. On `SIGNUP_REQUIRED` show the form (birth date, account type, consents), then `POST /auth/social/complete`.
- **Android:** Google: Credential Manager / Google Sign-In gives an ID token for the Android or web client id (both must be in `GOOGLE_CLIENT_IDS`) → `POST /auth/google` → same as above. Apple: no Android SDK, so the app opens Apple's web sign-in with the Services ID `com.kursbul.web`, Apple posts to `/auth/apple/android-callback`, the browser returns to the app with a one-time handoff code, and the app calls `POST /auth/apple/handoff` (next section) → same answers as `/auth/apple`.
- **Web:** Google Identity Services gives the ID token → `POST /auth/google`. Apple JS (Services ID in `APPLE_CLIENT_IDS`) with `nonce` = SHA-256 hex of a raw nonce you keep → `POST /auth/apple`.
- Keep `signupToken` in memory only; it expires after 10 minutes (then sign in again).

### Apple sign-in on Android (2026-12-12)
Apple has no Android SDK, so the Android app uses Apple's web sign-in with the existing Services ID `com.kursbul.web` (already in `APPLE_CLIENT_IDS`). Code: `AppleAndroidController`, `AppleAndroidService` (+ `impl`), `service/auth/support/AppleHandoffStore`, `config/AppleAndroidProperties`, `security/RequestSizeLimitFilter`. No schema change.

1. The app makes a random `rawNonce` and a random `state`, and opens `https://appleid.apple.com/auth/authorize?client_id=com.kursbul.web&redirect_uri=https://api.kursbul.app/api/v1/auth/apple/android-callback&response_type=code%20id_token&response_mode=form_post&scope=name%20email&nonce=<SHA-256 hex of rawNonce>&state=<state>` in a browser tab.
2. Apple posts `application/x-www-form-urlencoded` to **`POST /api/v1/auth/apple/android-callback`** (public, no token): `code`, `id_token`, `state`, and on the first sign-in `user` (JSON `{"name":{"firstName","lastName"},"email"}`); on cancel or failure `error` and `state`. The route:
   - rate limit per IP first (30 per 10 minutes, then 429 plain text with `Retry-After`);
   - `state` is required, 8 to 200 characters of `[A-Za-z0-9._~-]`; otherwise **400 plain text, no redirect**;
   - `error` present: **303** to `<returnPage>?error=cancelled&state=<state>` (`user_cancelled_authorize`) or `?error=failed&state=<state>` (any other error, or no usable `id_token`);
   - otherwise it does **not** verify or decode the token. It keeps `{idToken, code, firstName, lastName}` (names from the `user` JSON, read leniently, trimmed, at most 100 characters, the email in `user` is ignored; `id_token` at most 4096 and `code` at most 2048 characters) in an **in-memory store** under a fresh handoff code (32 random bytes, Base64url) and answers **303** to `<returnPage>?handoff=<code>&state=<state>`. The app checks that `state` is its own.
   - Every answer has `Cache-Control: no-store` and `Referrer-Policy: no-referrer`. The body is limited to 16 KB (413 plain text above that; `RequestSizeLimitFilter`). The route needs no CSRF token (CSRF is off, there are no cookies) and is exempt from our CORS list, because Apple's form post carries `Origin: https://appleid.apple.com`.
3. The app calls **`POST /api/v1/auth/apple/handoff`** (public, JSON) `{handoff, rawNonce, deviceLabel?}`. The entry is **taken and removed** (unknown, expired and used all give the same **401 `INVALID_APPLE_HANDOFF`**), then the **same code as `POST /auth/apple`** runs (one private method in `SocialAuthServiceImpl`): audience in `APPLE_CLIENT_IDS`, `nonce` = SHA-256 hex of `rawNonce`, and the same answers (`SESSION`, `SIGNUP_REQUIRED` with the signup token and the names, `TWO_FACTOR_REQUIRED` for admins), limits and activity log. The per IP limit is checked **before** the entry is taken, so a rate limited request does not burn the code. A failed verification does use the code up: the app starts again.
4. **Authorization code exchange:** a code from a web authorize request must be exchanged with the same `redirect_uri`. The handoff passes `kursbul.apple.android-callback-url` as `redirect_uri` to `POST https://appleid.apple.com/auth/token`; the iOS path (`/auth/apple`, link, web) sends **no** `redirect_uri`, as before.

The store: `AppleHandoffStore`, a bounded in-memory `TtlCache`. Valid **3 minutes**, single use, at most **10 000** entries (the oldest goes first), keys are HMAC hashes (`TokenHasher`, purpose `apple-android-handoff`), values never logged or printed. **In memory is fine because the API runs as one instance** (like the rate limiter, see above); a restart or a second instance only makes a person sign in again. If the API ever runs on more than one instance, the handoff needs a shared store first.

Settings (no environment variable; defaults are the real addresses, override only for another environment): `kursbul.apple.android-return-url` (default `https://kursbul.app/auth/apple/android`, the web page that opens the app), `kursbul.apple.android-callback-url` (default `https://api.kursbul.app/api/v1/auth/apple/android-callback`), `kursbul.apple.handoff-ttl` (3m), `kursbul.apple.max-handoffs` (10000), `kursbul.rate-limit.apple-callback-per-ip` (30) and `apple-callback-window` (10m).

**Apple developer setup (owner, once):** Certificates, Identifiers & Profiles → Identifiers → Services ID `com.kursbul.web` → Sign in with Apple → Configure: Domains and Subdomains `api.kursbul.app`; Return URLs add `https://api.kursbul.app/api/v1/auth/apple/android-callback` (next to the web page return URL that already exists). Apple only accepts a real HTTPS domain, so this cannot be tried on localhost.

**Later (not built):** linking Apple to a signed-in account from Android, and Apple re-authentication for account deletion from Android (the same web flow would give the identity token for `POST /accounts/{accountId}/identities/apple` and for `DELETE /accounts/{accountId}`).

### Linking for a signed-in account (self only, verified email required)
| Endpoint | Answer |
|---|---|
| `GET /api/v1/accounts/{accountId}/identities` | 200 list of `{id, method, providerEmail, createdAt, lastUsedAt}` (never subject, hash or token) |
| `POST /api/v1/accounts/{accountId}/identities/google` `{idToken}` | 201 |
| `POST /api/v1/accounts/{accountId}/identities/apple` `{identityToken, rawNonce, authorizationCode?}` | 201 |
| `DELETE /api/v1/accounts/{accountId}/identities/{identityId}` | 204 |

Rules: the provider email does not have to match the account email. Subject owned by another account: 409 `IDENTITY_IN_USE`. The account already has an identity of that provider (a different subject): 409 `METHOD_ALREADY_LINKED` (one Google and one Apple per account). Unlink: unknown id or another account's identity gives 404; the only identity gives 409 `LAST_LOGIN_METHOD`; the password identity cannot be unlinked here (409 `PASSWORD_NOT_UNLINKABLE`). Unlinking Apple revokes the Apple token (failure is logged, unlink still happens).

### Apple token exchange and revocation
- Settings: `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY` (PEM text of the `.p8`, for Render; literal `\n` is accepted) or `APPLE_PRIVATE_KEY_PATH` (local file). **None set:** one startup WARN, exchange and revoke are skipped, everything else works. **Set but incomplete or malformed: the app refuses to start** (message names the setting, never the key).
- Client secret: ES256 JWT, header `kid` = key id, `iss` = team id, `iat`, `exp` = +5 min, `aud` = `https://appleid.apple.com`, `sub` = the client id the token was issued for (the identity token's `aud`).
- With an `authorizationCode` (sign-in, signup, link): `POST https://appleid.apple.com/auth/token` → `refresh_token`, stored in `auth_identity.provider_refresh_token_enc` as `FieldEncryptor(clientId + "\n" + refreshToken)` (the client id is kept because revoke needs it). For a new person the encrypted value rides in the signup token until `complete`. A failed exchange is logged (WARN, exception type only) and never blocks sign-in.
- Revoke: `POST https://appleid.apple.com/auth/revoke` (`client_id`, `client_secret`, `token`, `token_type_hint=refresh_token`) when the Apple identity is unlinked and, through an `AccountDeletionListener`, **before an account is deleted**. A revoke failure is logged and **never stops the deletion** (KVKK).
- Both calls go through the `AppleAuthClient` interface (`HttpAppleAuthClient` with Spring `RestClient`, 3 s / 5 s timeouts); tests use a fake.

### Apple server-to-server notifications
`POST /api/v1/auth/apple/notifications` with `{"payload": "<JWT>"}`. Register the URL in the Apple developer console: notification URL `https://api.kursbul.app/api/v1/auth/apple/notifications`, return URL `https://kursbul.app/auth/apple/callback`; App ID `com.kursbul.app`, Services ID `com.kursbul.web`. The JWT is verified like an identity token (Apple JWKS, `iss`, `aud` in `APPLE_CLIENT_IDS`, `exp`); its `events` claim is a JSON string with `type` and `sub`.
- `consent-revoked` and `account-delete`: that APPLE identity is **deleted** and **all sessions of the account end** (refresh tokens revoked, `token_version + 1`). **The account is not deleted automatically.** If it was the only login method the person can still get back in by signing in with Google or Apple again with the same (verified) email, which links automatically; for a password-less account with no other method that is the only way. Deleting the whole account stays the person's own action.
- `email-disabled` / `email-enabled`: no action (we store no Apple relay settings).
- Valid payload: always 200 (also for unknown subjects and unknown types: idempotent). Invalid signature / `iss` / `aud` / expired / unreadable `events`: 400 `INVALID_NOTIFICATION`.

### Re-authentication for deletion
`DELETE /api/v1/accounts/{accountId}` also accepts `googleIdToken`, or `appleIdentityToken` + `rawNonce`. The token must be valid, its subject must be an identity of **this** account and its `iat` must be **within the last 5 minutes** (the client signs in with the provider again right before). Failure: 403 `REAUTHENTICATION_FAILED`. Password and email code options stay as before. A social-only account may use the provider token instead of the email code.

### Part 2 error codes
401 `INVALID_SOCIAL_TOKEN`, `INVALID_SIGNUP_TOKEN`, `INVALID_APPLE_HANDOFF` · 400 `SOCIAL_EMAIL_MISSING`, `INVALID_NOTIFICATION` · 403 `ACCOUNT_DISABLED` · 409 `ACCOUNT_EXISTS_UNVERIFIED`, `ACCOUNT_EXISTS`, `IDENTITY_IN_USE`, `METHOD_ALREADY_LINKED`, `LAST_LOGIN_METHOD`, `PASSWORD_NOT_UNLINKABLE` · 503 `PROVIDER_NOT_CONFIGURED`.

### Part 2 settings
| Variable | Meaning |
|---|---|
| `GOOGLE_CLIENT_IDS` | comma separated Google OAuth client ids (web, iOS, Android) |
| `APPLE_CLIENT_IDS` | comma separated Apple app ids (bundle id) and / or Services IDs |
| `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY` or `APPLE_PRIVATE_KEY_PATH` | for token exchange and revocation; all or none |

All optional. Tests ignore these settings (they are blanked in `PostgisTestBase`).

## Two-factor sign-in for admins

Added 2026-12-07 (owner decision A4, migration V28). The full design is in [doc 23 section 9](23-api-admin.md); short version: TOTP (RFC 6238, SHA-1, 6 digits, 30 s, `javax.crypto` only), secret made on the server and stored encrypted with `FieldEncryptor` (shown once as otpauth address and Base32), ten one-time recovery codes stored only as `HMAC(TOKEN_PEPPER)` hashes. An account of type ADMIN with 2FA on gets, from **every** sign-in method (password, Google, Apple), a short-lived challenge (`use = two_factor` JWT, 5 minutes) instead of tokens; `POST /auth/2fa/verify` turns challenge plus code into the normal token response. A code works once (`last_used_step`). Every failure is the same 401 `INVALID_TWO_FACTOR_CODE`. Enrolment: `GET / POST /accounts/{accountId}/two-factor[/enrolment|/confirm]` (the admin's own account only). `/api/v1/admin/**` answers 403 `ADMIN_2FA_REQUIRED` for an admin without 2FA (setting `kursbul.admin.require-2fa`, env `ADMIN_REQUIRE_2FA`, default true). Turning 2FA off is SQL by the database owner only. Rate limit: the login numbers, buckets `2fa-ip` and `2fa-account`. The access-token path rejects the challenge token (`use` must be `access`). New error codes: 401 `INVALID_TWO_FACTOR_CODE`, 400 `INVALID_TWO_FACTOR_CODE` (confirm), 403 `ADMIN_2FA_REQUIRED`, 409 `TWO_FACTOR_ALREADY_ENABLED`, `TWO_FACTOR_NOT_STARTED`. `SocialSignInResponse.result` has a third value `TWO_FACTOR_REQUIRED` (with `challengeToken`, `challengeExpiresIn`).

## Settings: email change, sessions, language (2026-12-05)

**Email change** (self, verified; no `/me`):
1. `POST /accounts/{id}/email-change/code` (only for accounts **without** a password, else 409 `PASSWORD_REAUTH_REQUIRED`): an `EMAIL_CHANGE_OLD` code goes to the CURRENT address.
2. `POST /accounts/{id}/email-change` `{newEmail, currentPassword?, code?}`: re-authentication with the password, or for a password-less account (Google / Apple only) with the `EMAIL_CHANGE_OLD` code (400 `REAUTHENTICATION_REQUIRED`, 403 `REAUTHENTICATION_FAILED`). A 6-digit `EMAIL_CHANGE_NEW` code goes to the **new** address. **202 with the same text whether or not the new address is already in use** (also for the account's own address): the code row is made the same way (same 60 s cooldown, same attempt counter), only the mail is not sent for a taken address, so nobody can know that code. The one thing that still differs is mail delivery time, as at sign-up.
3. `POST /accounts/{id}/email-change/confirm` `{code}` (204): if the code is right and the address is still free the email changes and is marked **verified** (the code reached it); the `EMAIL_PASSWORD` identity's subject follows the new email (so the old address can register again); **every other session is revoked**; the token version is bumped; the OLD address gets a notice with the new address masked (`a***@e***.com`) and a pointer to info@kursbul.app. A taken address, a wrong, expired or used code all answer the same 400 `INVALID_OR_EXPIRED_CODE`. The access token of the calling session stops working too (token version), so the client's next call answers 401 once and refreshes as usual; the confirm does not return a new token.
- **Linked Google / Apple identities stay linked**: they are found by the provider's own subject, not by email, so they keep working even when their provider email differs from the new address. Their `provider_email` is not changed.
- Unverified accounts cannot change their email (all these routes need a verified email). A typo at sign-up therefore needs support or a new sign-up (open question).

**Sessions**: the access token has a `sid` claim (the refresh token family). `GET /accounts/{id}/sessions` returns `[{id, createdAt, lastUsedAt, deviceLabel, current}]`, one row per active family, newest first. `deviceLabel` is what the client sent at login / refresh (max 100 characters); **clients should send a coarse label** ("iOS app", "Web"), no user agent is parsed, **no IP is stored**. `DELETE /accounts/{id}/sessions/{sessionId}` ends that session's refresh tokens (its access token still works until it expires, at most 15 minutes) and answers 204; an id of another account or an unknown or ended one is the same 404 `SESSION_NOT_FOUND`. Logout, revoke-all and password change end sessions as before. Activity entries: `ACCOUNT_SESSION_REVOKED`, `ACCOUNT_EMAIL_CHANGED` (ids only).

**Language**: `account.language` is `TR` (default) or `EN`, set through the profile update (doc 17). Every email to an account (codes except sign-up, invitations to an existing account, application and chat notices, the monthly summary text) is written in that one language. Where no account exists yet, the text stays **bilingual** (Turkish, a separator, English): the sign-up verification code, and an invitation to an address without an account. The monthly summary mail is per owner; the PDF itself stays Turkish.

## Not done / open
- Old expired **refresh tokens** are not purged yet. Expired one-time codes are purged by the nightly clean-up job (doc 07).
- No check of passwords against leaked-password lists.
- Mail sending is synchronous and untested against a real SMTP server (tests never do).
- Terms / privacy versions are stored as given (up to 20 characters); there is no list of valid versions yet.

## API docs (Swagger)

OpenAPI document and Swagger UI come from springdoc 3.2.0 (checked on OSV 2026-12-02).
- **Local only:** `application-local.yml` sets `springdoc.api-docs.enabled` and `springdoc.swagger-ui.enabled` to `true`. UI: http://localhost:8080/swagger-ui/index.html, JSON: http://localhost:8080/v3/api-docs. Log in through `POST /api/v1/auth/login`, then press "Authorize" and paste the access token (`bearerAuth`).
- **Off everywhere else:** `application.yml` sets both to `false`; `application-prod.yml` must never enable them. When off, the security chain for these paths does not exist (default deny, 401) and springdoc itself answers 404.
- When on, `/v3/api-docs/**`, `/swagger-ui/**` and `/swagger-ui.html` (GET) need no login; they use a separate security chain (`ApiDocsSecurityConfig`), so the email-verified filter does not apply, with a relaxed Content-Security-Policy for the UI only.
- The shared error body `ApiError {code, message}` is a schema; 401, 403 (protected endpoints) and 429 are added to every operation by `OpenApiConfig`. Public auth endpoints have an empty security requirement.
