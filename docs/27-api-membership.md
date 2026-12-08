# 27. API: provider membership (üyelik)

Status: built (2026-12-06), step 10. Migration: `V25__membership.sql`. Rules: [08-tech-stack-and-roadmap.md](08-tech-stack-and-roadmap.md), decisions Q50-Q59 in [09-open-questions.md](09-open-questions.md), tables in [12-data-model.md](12-data-model.md) section 12. Code: `MembershipProperties`, `StoreProperties`, `AppleStoreConfig` (`config/`), `AppleSignedDataVerifier` and `AppleTrustedRoot` (`client/`), `MembershipService`, `EntitlementService`, `AppleStoreService` + impls (area `membership`), `PublicVisibilitySql` (`service/search/support`), `ProviderMembershipController`, `StoreNotificationController`. Tests: `membership/*Test`, `client/AppleSignedDataVerifierTest`, routes in `security/IdorMatrixTest`.

## The switch: `kursbul.membership.enforce` (env `MEMBERSHIP_ENFORCE`, default `false`)

- **off (default, until launch):** every provider reads as PRO and every gate is open. Nothing is hidden, nothing is limited. The membership endpoint still tells the truth about the state (`enforce: false` is in the answer).
- **on:** the gates below apply.

The switch stays off until the owner decides to launch the paid model.

## States

| State | Meaning |
|---|---|
| `FREE_PERIOD` | `provider.created_at + kursbul.membership.free-period` (default `P1M`, env `MEMBERSHIP_FREE_PERIOD`) is in the future and there is no paid membership. **Not a row**: it is computed. |
| `ACTIVE` | a `provider_membership` row with status ACTIVE and `expires_at` in the future (time-based: a row that ran out counts as over even before the store says so) |
| `GRACE` | the renewal payment failed, the store gives a grace period: access until `grace_expires_at` |
| `NONE` | nothing of the above. Drafts and data are kept; publishing and public visibility stop (when enforce is on) |

A paid membership wins over the free period.

**What each state gets (entitlements):**

| State | Entitlements |
|---|---|
| `FREE_PERIOD` | the `FREE_PERIOD` plan, which has the same entitlements as `PRO` (everything on, unlimited courses and locations, `MAX_MANAGERS` 10) |
| `ACTIVE`, `GRACE` | the plan of the membership (`STARTER` or `PRO`) |
| `NONE` | the `STARTER` entitlements, so an owner can still prepare drafts within the smallest limits; publishing and public visibility are closed (enforce on) |
| enforce off | `PRO` for everyone, every gate open |

## Plans and entitlements (Q54 partly decided 2026-12-06)

Plans are named by their features (doc 09 Q59), never "for organisations": **`STARTER`** (TR "Başlangıç", EN "Starter") and **`PRO`** (TR "Profesyonel", EN "Pro"), plus `FREE_PERIOD`. **Any provider type can buy either plan; the provider type plays no role in membership.** Seeded by V25, changed by data only (`update plan_entitlement ...`).

| Key | STARTER | PRO | FREE_PERIOD | Status |
|---|---|---|---|---|
| price (not in our DB, the stores own it) | 250 TL / month | 500 TL / month | free, 1 month | decided; the nearest Apple TRY price tier applies |
| `MAX_MANAGERS` | 1 (the owner only, no invitations) | 10 | 10 | STARTER decided; PRO number is a **placeholder** (more than one manager is decided) |
| `MAX_COURSES` (published) | 10 | unlimited | unlimited | decided |
| `MAX_LOCATIONS` | 2 | unlimited | unlimited | decided |
| `STATS_FUNNEL` | off | on | on | decided |
| `STATS_DEMAND_INSIGHTS` | off | on | on | decided |
| `REPORT_PDF` (also the monthly summary email) | off | on | on | decided |
| `EXPORT_EXCEL` | on | on | on | decided |
| `COURSE_SPACE_EVENTS` | off | on | on | decided 2026-12-06 (Pro only; announcements stay open to every plan) |
| `FEATURED_PLACEMENT` | off | on | on | **placeholder**, still open; nothing uses it yet |
| `STUDENT_MANAGEMENT` | off | on | on | decided 2026-12-07 (doc 29 section 9, Q-I), built in M1 (V29, [doc 30](30-api-students.md)): student list and enrolments. **Writes** need it (403 `PLAN_FEATURE_NOT_INCLUDED`), **reads stay open** after a downgrade; no student limit. The application hooks (student created on accept) run on every plan |
| `ATTENDANCE` | off | on | on | decided 2026-12-07 (doc 29 section 9, Q-I), built in M3 (V31, [doc 32](32-api-attendance.md)): yoklama. **Create, update and delete** need it (403 `PLAN_FEATURE_NOT_INCLUDED`), **reads stay open** after a downgrade. The Excel export of the yoklama is a read and needs `EXPORT_EXCEL` (like every Excel export), not this key |
| `DUES` | off | on | on | built in M4 (V33, [doc 33](33-api-dues.md)): aidat records. **Record, bulk, multi-period, correct and cancel** need it (403 `PLAN_FEATURE_NOT_INCLUDED`), **reads stay open** after a downgrade (course list, one record, student history, totals). The Excel export is a read and needs `EXPORT_EXCEL`, not this key |
| `EQUIPMENT` | off | on | on | built in M5 + M2 (V34, [doc 34](34-api-equipment.md)): Malzeme takibi. **Create, edit, delete, increase, adjust, give out, take back and the upload (check and confirm)** need it (403 `PLAN_FEATURE_NOT_INCLUDED`), **reads, the template and the Excel export stay open** after a downgrade (the export needs `EXPORT_EXCEL`). The tests run with the switch on (`EquipmentPlanGateTest`) |
| `CHAT` | on | on | on | existing key |

The basic stats (overview, applications, who-applies) are not gated. **Note:** the stats Excel workbook (`exports/stats.xlsx`) contains the funnel numbers, so STARTER (no `STATS_FUNNEL`) gets 403 `PLAN_FEATURE_NOT_INCLUDED` there although `EXPORT_EXCEL` is on; its Excel export is the applicant list. To be confirmed by the owner. Q54 stays open for `FEATURED_PLACEMENT`.

## Switching plans (owner decision 2026-12-06)

Switching between STARTER and PRO is allowed, the Apple way. In App Store Connect both products are in **one subscription group**, with **PRO ranked above STARTER** (set the levels so that Pro is level 1).

- **Upgrade** (STARTER to PRO) is immediate. Apple sends `DID_CHANGE_RENEWAL_PREF` with subtype `UPGRADE`; the signed transaction carries the new `productId` with the same `originalTransactionId`. The API applies the new plan and expiry at once. The owner can also send the upgraded transaction to the attach endpoint (same original transaction, same payer): the plan is updated.
- **Downgrade** (PRO to STARTER) takes effect at the next renewal. `DID_CHANGE_RENEWAL_PREF` with subtype `DOWNGRADE` is noted (result `NOTED_RENEWAL_PREF`) and changes nothing (no pending-plan column; the app can show the renewal product from the store). The `DID_RENEW` that carries the STARTER product then switches the plan.
- Google Play (later): the same idea with two base plans (or two subscriptions with an upgrade/downgrade path), not two unrelated subscriptions.

**After a downgrade what exists stays.** Published courses above `MAX_COURSES`, venues above `MAX_LOCATIONS` and managers above `MAX_MANAGERS` are neither hidden nor deleted; the extra managers keep their access. Only **new actions** are blocked (publish another course, add a location, invite a manager: 403 `PLAN_LIMIT_REACHED`).

## No double payment (owner decision 2026-12-06)

If the provider has an `ACTIVE` or `GRACE` membership from one source (for example `GOOGLE_PLAY`, or `APP_STORE` with another `originalTransactionId`), the attach of another purchase is 409 `MEMBERSHIP_ALREADY_ACTIVE` ("This provider already has an active membership bought elsewhere."). Upgrading inside the same subscription (same `originalTransactionId`) stays allowed. A **notification** for such a second purchase is stored with the result `IGNORED_OTHER_MEMBERSHIP_ACTIVE`, answered 200, and never applied over the running one (no row is created for it; if the first one ends, the second one is picked up at its next renewal notification, or the owner attaches it).

`GET membership` answers `source` (`APP_STORE`, `GOOGLE_PLAY`, `FREE_PERIOD` or null) so the apps can show "managed on Google Play" and hide the buy and cancel buttons.

**Multiplatform note:** the iOS app may unlock a membership bought on Google Play (Apple guideline 3.1.3(b), multiplatform services), but must **never link to or mention buying outside the App Store**.

## Gates (only while enforce is on)

| Gate | Where | Answer |
|---|---|---|
| Publishing | `POST .../courses/{id}/publish` needs FREE_PERIOD, ACTIVE or GRACE | 403 `MEMBERSHIP_REQUIRED` (403 because 402 is unused). Drafts and editing stay allowed. |
| Public visibility | search, map, public course and provider pages, saved lists: courses of providers without membership are hidden | SQL fragment `PublicVisibilitySql` (no N+1), same place as the other public rules (`PublicVisibilityChecker`, `CourseCardQueries`) |
| Applications | applying to such a course | 404 `COURSE_NOT_FOUND` (the course is not public) |
| `MAX_COURSES` | publishing beyond the limit | 403 `PLAN_LIMIT_REACHED` |
| `MAX_MANAGERS` | inviting (members + open invitations count) | 403 `PLAN_LIMIT_REACHED` (STARTER: always, the owner is the one manager) |
| `MAX_LOCATIONS` | creating a location | 403 `PLAN_LIMIT_REACHED` |
| Feature flags | course-space events, stats funnel and demand, Excel exports, PDF report | 403 `PLAN_FEATURE_NOT_INCLUDED` |

**Existing data above a limit stays** after a downgrade or a lost membership: nothing is unpublished or deleted, only new additions are blocked. The monthly summary job skips providers whose plan lacks the PDF.

## Endpoints

### `GET /api/v1/providers/{providerId}/membership`

Any manager of the provider (owner or staff) or a platform admin; others 403.

```json
{ "state": "ACTIVE", "planCode": "PRO", "freePeriodEndsAt": "2026-12-20T09:00:00Z",
  "expiresAt": "2027-01-06T09:00:00Z", "source": "APP_STORE", "autoRenew": true,
  "purchasedByYou": true,
  "entitlements": [ { "key": "MAX_COURSES", "enabled": true, "limit": null, "used": 7 } ],
  "enforce": true, "purchaseHint": "app" }
```

`purchaseHint: "app"` means the purchase is only possible in the mobile app (Q55). **The payer is never shown**; `purchasedByYou` is only about the caller. `used` is filled for the keys that count (`MAX_COURSES` published, `MAX_MANAGERS` members + open invitations, `MAX_LOCATIONS`). The admin provider view (doc 23) shows the same membership summary. There is **no admin grant** (Q57: no special plans).

### `POST /api/v1/providers/{providerId}/membership/apple`

Owner only. Body `{ "signedTransaction": "<JWS from StoreKit 2>" }`. The app calls it after a purchase. Checks: the JWS chain is valid (see below), `bundleId` and `environment` are accepted, `appAccountToken` equals `providerId`, the product maps to a plan, the purchase is not revoked or expired. The payer is the caller. Answers the same body as the GET.

| Status | Code | When |
|---|---|---|
| 400 | `INVALID_SIGNED_DATA`, `BUNDLE_ID_MISMATCH`, `ENVIRONMENT_NOT_ALLOWED`, `APP_ACCOUNT_TOKEN_MISMATCH`, `UNKNOWN_PRODUCT`, `PURCHASE_NOT_ACTIVE` | the matching check failed |
| 403 | | not the owner |
| 409 | `PURCHASE_ALREADY_USED` | the same original transaction belongs to another provider or payer |
| 409 | `MEMBERSHIP_ALREADY_ACTIVE` | the provider already has a running membership from another subscription or store |
| 429 | | rate limit per account (`membershipPurchasesPerAccountPerHour`, default 30) |
| 503 | `STORE_NOT_CONFIGURED` | `APPLE_BUNDLE_ID` is empty |

### `POST /api/v1/store/apple/notifications`

Public (no token; the signature is the proof). App Store Server Notifications V2: body `{ "signedPayload": "<JWS>" }`. Set the same address as production and sandbox server URL in App Store Connect: `https://api.kursbul.app/api/v1/store/apple/notifications`.

- Answers **200** once the notification is verified and stored (also for types we ignore and repeated ones), **400** for a bad signature or a wrong bundle/environment (Apple retries), 503 `STORE_NOT_CONFIGURED`, 429 per IP (`storeNotificationsPerIp`, default 120 a minute).
- **After the claim row is written the answer is always 200.** Anything unexpected becomes a result value (`IGNORED_*`, `NOTED_RENEWAL_PREF`, `ERROR_NOT_APPLIED` with a warning in the log, no payload), never an error that would make Apple retry for days. The claim is committed first, then the change is applied in its own transaction. Errors before the claim (signature, bundle id, environment) stay 400.
- **Idempotent** by `notificationUUID` (table `store_notification`). Only id, type, subtype and result are stored, never the payload. Logs hold the type and the result only.
- Handled: `SUBSCRIBED`, `DID_RENEW`, `DID_CHANGE_RENEWAL_STATUS`, `DID_CHANGE_RENEWAL_PREF` (UPGRADE applies at once, DOWNGRADE is noted), `DID_FAIL_TO_RENEW` (with subtype `GRACE_PERIOD` the row becomes GRACE, without it EXPIRED), `EXPIRED`, `GRACE_PERIOD_EXPIRED`, `REFUND`, `REVOKE` (REVOKED). Other types: 200, ignored.
- Out-of-order events are ignored by `last_signed_at`. A REVOKED row is lifted only by the owner's attach call, never by a notification.
- A notification for an unknown transaction creates the row only for `SUBSCRIBED` / `DID_RENEW` / an `UPGRADE` and only when `appAccountToken` is an existing provider id (the payer is set later by the attach call).

### Verifying the signature

`AppleSignedDataVerifier` checks, in this order: ES256 algorithm; `x5c` has the leaf and the intermediate (a third certificate must be the root); the chain is validated (PKIX, no revocation checks) against the **bundled Apple Root CA G3** (`src/main/resources/apple/AppleRootCA-G3.cer`) at the `signedDate` of the payload (rejected if more than 10 minutes in the future); Apple's marker OIDs are present (leaf `1.2.840.113635.100.6.11.1`, intermediate `1.2.840.113635.100.6.2.1`); the JWS signature is valid for the leaf key; the nested `signedTransactionInfo` and `signedRenewalInfo` are verified the same way. Input is capped at 60,000 characters. At startup the SHA-256 fingerprint of the bundled root is asserted (`63:34:3A:BF:...:91:79`); a different file stops the app. Tests replace the trusted root with their own test PKI.

## Settings

| Setting | Env | Default |
|---|---|---|
| `kursbul.membership.enforce` | `MEMBERSHIP_ENFORCE` | `false` |
| `kursbul.membership.free-period` | `MEMBERSHIP_FREE_PERIOD` | `P1M` |
| `kursbul.store.apple.bundle-id` | `APPLE_BUNDLE_ID` | empty (then store endpoints are 503) |
| `kursbul.store.apple.environments` | `APPLE_ENVIRONMENTS` | `Production` (add `Sandbox` for tests) |
| `kursbul.store.apple.products.STARTER` / `.PRO` | `APPLE_PRODUCTS_STARTER` / `APPLE_PRODUCTS_PRO` | empty; comma-separated product ids |

The `APPLE_IAP_*` keys (App Store Server API credentials) are for a later step (asking Apple for the current state); this step needs none of them.

## Q58 working rule (revisit before launch)

A paid membership is **ended (REVOKED)** when its payer stops being an owner of the provider: the payer leaves, is removed, is changed to STAFF (ownership handed over), or the payer's account is deleted. The new owner buys their own membership. This is a working rule (Q58) to think through again before launch. Account suspension by an admin does not end it. The activity log gets `MEMBERSHIP_REVOKED` entries.

## Privacy

Stored per membership: provider, plan, original transaction id, product id, dates, auto-renew, payer account id. **No card or payment data ever reaches us**, the stores handle payment. The payer id is deleted (set null) with the account and is never returned by an endpoint. See [07-privacy-kvkk.md](07-privacy-kvkk.md).

## Not built

- **Google Play**: TODO. The table has `source = GOOGLE_PLAY` ready; needs Real-time developer notifications and the Play Developer API (a later step, with Android).
- Asking Apple for the current state (App Store Server API); renewals come by notification only.
- Admin list/filter of providers by membership (no admin provider list endpoint exists yet).
