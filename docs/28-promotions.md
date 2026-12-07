# 28. Promotions (Kampanyalar)

> **Status: built (branch `feature/promotions`, 2026-12-07, migration `V27__promotions.sql`).** Owner decisions of 2026-12-06 (clarified the same day, section 4 settled 2026-12-07): Kursbul makes deals with **sponsors or partner brands** that give Kursbul users a benefit, usually a discount code for the brand's own shop. Example from the owner: a sports brand gives Kursbul users 10% off for one week with a code they copy and use on the brand's website. Web side: `kursbul-vue-ui/docs/tabs/promotions.md` and `docs/admin-panel.md` section 3.11.
>
> **Vocabulary:** a *promotion* (`promotion`, Kampanya) is a sponsor's offer. It is **not** a course discount (İndirim, doc 16): no promotion field exists on a course, a provider or a search answer, and no discount field exists here. Code: area `promotion` (`PromotionController`, `AdminPromotionController`, `PromotionService` / `AdminPromotionService` + `impl`, `PromotionEntity`, `PromotionRepository`, `PromotionViews`, `PromotionRules`).

## 1. What a promotion is, and what it is not

- **Made only by the Kursbul admin**, after a deal with a sponsor (the deal itself is kept outside the system).
- **Not the same as course discounts.** A kurum's own discount on its course price is "İndirim" (doc 16, planned); a promotion is a sponsor's offer.
- **Not tied to providers or courses.** Providers can't create promotions and courses don't carry them. Kursbul does not sell anything here: the user copies a code and uses it at the sponsor.
- **Shown to signed-in users only** on their own page, **Kampanyalar** (decided 2026-12-07): the code is a perk of having an account. A guest gets 401.
- **Page only, no messages** (decided 2026-12-07): no push notification and no email about promotions. A commercial message would need its own consent under Turkish law (İYS registration and ETK consent), separate from service emails. If that is ever wanted it is a new decision and a new step.

## 2. Data (V27)

Table `promotion` (schema in doc 12, section 8c):

| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| sponsor_name | varchar(100) NOT NULL | "Örnek Spor". Always present: the page labels the offer as the sponsor's |
| title_tr, title_en | varchar(100) NOT NULL | "Örnek Spor'da %10 indirim" |
| body_tr, body_en | varchar(1000) NULL | the conditions: what it covers, minimum basket, one use per person, the end date in words |
| code | varchar(40) NULL | the code to copy; null when the offer has no code (a link only). Letters, digits, `.`, `-`, `_` |
| url | varchar(300) NULL | the sponsor's page, **`https` only** (CHECK `like 'https://%'`), shown as a link that opens in a new tab with `rel="noopener noreferrer"` |
| logo_image_id | uuid NULL FK image, ON DELETE SET NULL | **column only, see section 5** |
| starts_at, ends_at | timestamptz NOT NULL | `ends_at > starts_at` (CHECK) |
| status | varchar(20) NOT NULL default `DRAFT` | `DRAFT`, `ACTIVE`, `ENDED` (CHECK). Shown only when `ACTIVE` and `starts_at <= now < ends_at` |
| sort_order | int NOT NULL default 0 | 0 to 9999 (CHECK); order on the page, then the earlier start, then the id |
| created_by | uuid NULL FK account ON DELETE SET NULL | the admin |
| created_at, updated_at, version | | `version` is the optimistic lock |

No personal data in the table. **No tracking of who copied a code or opened a link** (nothing to store; the sponsor counts uses on their side). Deleting an admin account keeps the promotion (`created_by` becomes null).

## 3. API

All routes need a token. Errors have the usual shape `{code, message, ...}` (doc 13).

### Users

`GET /api/v1/promotions` (any signed-in account, also an admin) answers 200 with an array, in the page order (`sort_order`, then `starts_at`, then `id`), only the promotions shown now, in the **account's language** (`account.language`, doc 13: `TR` or `EN`; the other language is not sent):

```json
[
  {
    "id": "0198…",
    "sponsorName": "Örnek Spor",
    "title": "Örnek Spor'da %10 indirim",
    "body": "Tüm ürünlerde geçerli, kişi başı bir kullanım.",
    "code": "KURSBUL10",
    "url": "https://ornek-spor.example/kampanya",
    "endsAt": "2026-12-14T20:59:59Z"
  }
]
```

`code`, `url` and `body` are `null` when the promotion has none. There is no page parameter: the list is short by nature. Not paged, not rate limited by a bucket of its own (like the other signed-in reads; the web app calls it when the page opens). 401 without a token. No status, version, other-language text or admin field is in this answer.

### Admin

Under `/api/v1/admin/promotions`, class-level `@PreAuthorize("@access.isAdmin()")` (the role is read from the database on every request, doc 23); a user or a provider manager gets 403 `FORBIDDEN`, also for the id of an existing promotion. The admin rate limit applies (doc 23 section 5). Every change writes an `activity_log` entry in the same transaction (section 6).

| Route | Answer |
|---|---|
| `GET /admin/promotions?status=&page=&size=` | 200 page (`size` 1 to 100, default 20) of the admin view, `sort_order` then newest start. `status` is `DRAFT`, `ACTIVE` or `ENDED`; another value is 400 `INVALID_REQUEST` |
| `GET /admin/promotions/{promotionId}` | 200 the admin view. 404 `PROMOTION_NOT_FOUND` |
| `POST /admin/promotions` | **201** the admin view. Status is `DRAFT` unless the body says `ACTIVE` |
| `PUT /admin/promotions/{promotionId}` | 200 the admin view. Full replace; **`version` is required** (400 `VERSION_REQUIRED`, 409 `STALE_VERSION`). `status` left out keeps the current one; `DRAFT` and `ACTIVE` are both allowed (withdraw or publish). 409 `PROMOTION_ENDED` for an ended promotion |
| `POST /admin/promotions/{promotionId}/end` | 200 the admin view with `status: ENDED`. Only an `ACTIVE` one: else 409 `PROMOTION_NOT_ACTIVE`. The promotion is hidden at once and can not be changed again |
| `DELETE /admin/promotions/{promotionId}` | **204**. Drafts only: else 409 `PROMOTION_NOT_DRAFT` (an active one is ended instead, so the history stays) |

Request body of `POST` and `PUT`:

```json
{
  "sponsorName": "Örnek Spor",
  "titleTr": "Örnek Spor'da %10 indirim",
  "titleEn": "10% off at Örnek Spor",
  "bodyTr": "Tüm ürünlerde geçerli, kişi başı bir kullanım.",
  "bodyEn": "Valid on all products, one use per person.",
  "code": "KURSBUL10",
  "url": "https://ornek-spor.example/kampanya",
  "startsAt": "2026-12-08T00:00:00Z",
  "endsAt": "2026-12-14T20:59:59Z",
  "status": "ACTIVE",
  "sortOrder": 1,
  "version": 0
}
```

Admin view (answer): `{id, version, sponsorName, titleTr, titleEn, bodyTr, bodyEn, code, url, startsAt, endsAt, status, sortOrder, shownNow, createdBy, createdAt, updatedAt}`; `shownNow` is true when the users see it right now.

**Validation** (all in the server, 400 unless said otherwise):

- `sponsorName`, `titleTr`, `titleEn`: required, not blank, up to 100 characters; trimmed. `bodyTr`, `bodyEn`: optional, up to 1000; blank becomes null. `code`: optional, up to 40, only letters, digits, `.`, `-`, `_` (`VALIDATION_FAILED`); blank becomes null.
- `url`: optional, up to 300 characters, an absolute **`https`** address with a host, no spaces and no `user:password@` (`INVALID_URL`; `http`, `javascript:`, `ftp:` and relative links are refused). This is the API's other URL rule (doc 15, `ProviderRules.httpUrl`) with `http` removed.
- `startsAt`, `endsAt`: required; `endsAt` must be after `startsAt` (`INVALID_PROMOTION_PERIOD`). Dates in the past are allowed (an `ACTIVE` promotion that already ended simply is not shown).
- `sortOrder`: 0 to 9999, default 0. `status`: `DRAFT` or `ACTIVE`; `ENDED` is `PROMOTION_STATUS_INVALID` (use the end route). An unknown word is `INVALID_REQUEST`.

### Error codes

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST`, `INVALID_URL`, `INVALID_PROMOTION_PERIOD`, `PROMOTION_STATUS_INVALID`, `VERSION_REQUIRED` |
| 401 | no or invalid token |
| 403 | `FORBIDDEN` (not an admin) |
| 404 | `PROMOTION_NOT_FOUND` |
| 409 | `STALE_VERSION`, `PROMOTION_ENDED`, `PROMOTION_NOT_ACTIVE`, `PROMOTION_NOT_DRAFT` |

No change to course, provider or search answers.

## 4. Decisions (owner, 2026-12-06 and 2026-12-07)

- Promotions do happen; only the Kursbul admin creates them; they are not tied to providers or courses.
- **Signed-in users only**, any account type (also provider managers and admins). Guests get 401.
- **No push notification and no email** about a new promotion; the page only (İYS / ETK reasons, section 1).
- **Advertising rules** (Ticari Reklam ve Haksız Ticari Uygulamalar Yönetmeliği): the sponsor name is required and always sent; the conditions belong in `body` (what it covers, minimum basket, one use per person) and the end date is always sent as `endsAt`; the page labels the offer as the sponsor's. The API cannot check that the conditions are written: this is the admin's duty when creating the promotion.
- No count of copies or clicks.

## 5. Not built

- **The sponsor logo.** `promotion.logo_image_id` exists (nullable, foreign key to `image`) but **no route sets it and no answer has a logo field**. The image flow (doc 25) is bound to a provider today: `image.provider_id` is NOT NULL and the kinds (`ck_image_kind`, `ck_image_parent`), the upload routes, the quota and the access checks all follow the provider, the course or the venue. A sponsor logo needs a new image kind with no provider, an admin upload route and a change to the image table, which is a separate step in the image area and would touch code that other branches also change. Until then the apps show the sponsor name only.
- Notifications and emails about promotions (decided no, section 4), statistics on copies or clicks (decided no), scheduling of the status by a job (not needed: users are filtered by the dates, `ACTIVE` stays `ACTIVE`), an automatic switch of an expired promotion to `ENDED` (the admin list shows `shownNow: false`; the admin ends or leaves it).

## 6. Activity log

Every admin change is written in the same transaction (actor role `ADMIN`, no provider scope, no subject account, target type `PROMOTION`, target id = the promotion):

| Action | When | Details |
|---|---|---|
| `ADMIN_PROMOTION_CREATED` | `POST` | `{status}` |
| `ADMIN_PROMOTION_CHANGED` | `PUT` | `{fields [names of the changed fields, "status" included], status, version}` |
| `ADMIN_PROMOTION_ENDED` | `POST …/end` | `{}` |
| `ADMIN_PROMOTION_DELETED` | `DELETE` | `{}` (the target id stays in the log, the row is gone) |

Never a sponsor name, a title, a code or a link in the details. Reads are not logged (a promotion holds no personal data and users see the same list). A refused call (validation, 404, 409, 403) writes nothing.

## 7. Tests

`PromotionsTest` (guest 401; users see only active, in-date promotions in order, with expired, future, draft and ended hidden; language TR / EN; no code or link; admin create, read, list with the status filter, replace with the version, end, delete rules; every validation rule; 403 for a user, an owner and a staff member with nothing changed; the activity-log entries and that they hold no values), `AdminAccessMatrixTest` (the six admin routes: 401 without a token, 403 for users and managers, 404 for an admin on an unknown id; the test compares its route list with the registered routes), `IdorMatrixTest` (the admin routes with an id are refused for every user and manager, also for the owners of providers; nothing changes) and `MigrationsTest` (V1–V25 and V27).
