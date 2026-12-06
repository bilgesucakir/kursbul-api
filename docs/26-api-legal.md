# 26. API: legal text versions, accepting new versions, withdrawing health consent

Status: built (2026-12-06). No migration (no new consent type, no new notification type). Texts: [legal/README.md](legal/README.md). Rules: [07-privacy-kvkk.md](07-privacy-kvkk.md). Code: `LegalProperties` (`config/`), `LegalController`, `LegalService` + `LegalServiceImpl` (area `legal`), `AccountConsentController`, `ConsentService` + `ConsentServiceImpl` (area `account`), `ApplicationService.withdrawHealthConsent`. Tests: `legal/LegalVersionsTest`, `legal/LegalChangedVersionsTest`, and the routes in `security/IdorMatrixTest`.

The API only knows the **version** of each legal text and the **address** of its page. The texts themselves live on the web site.

## Current versions: `GET /api/v1/legal/versions`

Public (no token), per-IP rate limit (`legal-ip`, same limit as the reference data), `Cache-Control: public, max-age=3600`.

```json
{ "terms":         { "version": "2026-12-01", "urlTr": "https://kursbul.app/yasal/kullanim-kosullari", "urlEn": "https://kursbul.app/en/legal/terms-of-use" },
  "privacy":       { "version": "2026-12-01", "urlTr": "https://kursbul.app/yasal/aydinlatma-metni",   "urlEn": "https://kursbul.app/en/legal/privacy-notice" },
  "healthConsent": { "version": "2026-12-01", "urlTr": "https://kursbul.app/yasal/acik-riza",          "urlEn": "https://kursbul.app/en/legal/health-data-consent" },
  "guardian":      { "version": "2026-12-01", "urlTr": "https://kursbul.app/yasal/veli-beyani",        "urlEn": "https://kursbul.app/en/legal/guardian-declaration" },
  "cookies":       { "version": "2026-12-01", "urlTr": "https://kursbul.app/yasal/cerez-politikasi",   "urlEn": "https://kursbul.app/en/legal/cookie-policy" } }
```

Apps show the link, and send the `version` of each text the person accepted. The cookie policy has a version and an address but no endpoint takes it (the web app keeps the cookie choice itself).

## Only current versions are accepted

| Where | Fields | Must be current |
|---|---|---|
| `POST /auth/register` | `acceptedTermsVersion`, `acceptedPrivacyVersion` | terms, privacy |
| `POST /auth/social/complete` | the same two | terms, privacy |
| `POST /accounts/{accountId}/applications` | `consents.privacyNoticeVersion` (always); `consents.healthConsentVersion` (when a health block is sent, else 400 `VERSION_REQUIRED`); `consents.guardianVersion` (when the applicant is under 18, else 400 `VERSION_REQUIRED`) | privacy, health consent, guardian |
| `POST /accounts/{accountId}/consents` | `termsVersion`, `privacyVersion` | terms, privacy |

A version that is not current is 400 `LEGAL_VERSION_OUTDATED`; the message names the text ("terms of use", "privacy notice", "health data consent", "guardian declaration"). The client should load `GET /legal/versions` again, show the new text and ask again. A version field for a block that is not sent (a guardian version for an adult) is ignored. Each application consent row stores **the version of its own text**: `PRIVACY_NOTICE` the privacy version, `HEALTH_DATA` the health consent version, `GUARDIAN_FOR_MINOR` the guardian version (doc 19).

## A new version after launch

`GET /accounts/{accountId}` ([doc 17](17-api-users.md)) answers `acceptedTermsVersion`, `acceptedPrivacyVersion` and `legalUpdateRequired`. `legalUpdateRequired` is `true` when the newest account-level (`application_id` null) `TERMS` row **or** the newest `PRIVACY_NOTICE` row has a version different from the current one, or when a row is missing.

Flow: the app reads the account after sign-in, sees `legalUpdateRequired: true`, shows the new texts, and sends `POST /api/v1/accounts/{accountId}/consents` with `{termsVersion, privacyVersion}` (both required, both current). The API writes two new consent rows (`given_at` now; the old rows stay as history), writes the activity entry `ACCOUNT_LEGAL_ACCEPTED` (the two versions only) and answers 204. Self only (an admin gets 403). There is no extra rate limit.

**The API does not block anything while `legalUpdateRequired` is true** (owner decision 2026-12-06 was to show a screen, not to block at the server). The web and mobile apps show the accept screen before other screens. Old applications keep their consent rows: a new text version does not change what was accepted before.

## Withdrawing the health data consent

`DELETE /api/v1/accounts/{accountId}/applications/{applicationId}/health-consent`: self only, 204, no body, any application status. In one transaction:

1. `withdrawn_at = now` on the active `HEALTH_DATA` consent row (kept as proof; the data export shows `withdrawnAt`).
2. The `application_health` row is deleted (height, weight, support needs, the encrypted text).
3. Activity entry `APPLICATION_HEALTH_CONSENT_WITHDRAWN` (target the application, no health value).
4. Each member of the provider gets an in-app note: type `APPLICATION_STATUS`, payload `{applicationId, courseId, providerId, status: "HEALTH_CONSENT_WITHDRAWN"}`. No email, no health detail. (The existing type is reused, like `COURSE_UNAVAILABLE`, so no migration was needed.)

The application stays. The provider's detail view and the applicant's own view show `health: null` afterwards. A person who wants to give health data again applies again.

## Error codes

| Status | Code | When |
|---|---|---|
| 400 | `LEGAL_VERSION_OUTDATED` | a text version is not the current one (sign-up, social completion, application, accept again) |
| 400 | `VERSION_REQUIRED` | an application with a health block has no `healthConsentVersion`, or an under-18 applicant has no `guardianVersion` |
| 403 | `FORBIDDEN` | `/consents` or the withdrawal under another account id (also for an admin) |
| 404 | `APPLICATION_NOT_FOUND` | withdrawal: unknown application, or one of another account |
| 404 | `HEALTH_CONSENT_NOT_FOUND` | withdrawal: the application has no active health consent (never sent, or already withdrawn) |

## Changing the versions (go-live and later)

The versions are settings, not code. Set them to the publish date of each text (any value that matches `^[A-Za-z0-9._-]{1,20}$`; the server does not start with another value) and restart the service. On Render: Environment, then edit the variables.

| Setting | Env var | Default |
|---|---|---|
| `kursbul.legal.terms-version` | `LEGAL_TERMS_VERSION` | `2026-12-01` |
| `kursbul.legal.privacy-version` | `LEGAL_PRIVACY_VERSION` | `2026-12-01` |
| `kursbul.legal.health-consent-version` | `LEGAL_HEALTH_CONSENT_VERSION` | `2026-12-01` |
| `kursbul.legal.guardian-version` | `LEGAL_GUARDIAN_VERSION` | `2026-12-01` |
| `kursbul.legal.cookies-version` | `LEGAL_COOKIES_VERSION` | `2026-12-01` |
| `kursbul.legal.base-url` | `LEGAL_BASE_URL` | `https://kursbul.app` |
| `kursbul.legal.terms-path-tr`, `privacy-path-tr`, `health-consent-path-tr`, `guardian-path-tr`, `cookies-path-tr` and the same with `-en` | (none, defaults in `LegalProperties`) | the paths in the example above |

When the **terms** or the **privacy** version changes, every existing account gets `legalUpdateRequired: true` until it accepts. A changed health consent or guardian version only affects new applications. The web app must send the same versions: it should read them from `GET /legal/versions` instead of hard-coding them. The values are not secrets, so they are not in `render.yaml` (the defaults in `application.yml` apply until someone sets them in the dashboard).
