# 28. Promotions (Kampanyalar): planned structure

> **Status: planned, not built, not certain (owner, 2026-12-06, clarified the same day).** Kursbul may make deals with **sponsors or partner brands** that give Kursbul users a benefit, usually a discount code for the brand's own shop. Example from the owner: a sports brand gives Kursbul users 10% off for one week with a code they copy and use on the brand's website. This page fixes the **structure** so the API and the apps are ready; nothing is built. Web side: `kursbul-vue-ui/docs/tabs/promotions.md` and `docs/admin-panel.md` section 3.11.

## 1. What a promotion is, and what it is not

- **Made only by the Kursbul admin**, after a deal with a sponsor (the deal itself is kept outside the system).
- **Not the same as course discounts.** A kurum's own discount on its course price is "İndirim" (doc 16, planned); a promotion is a sponsor's offer.
- **Not tied to providers or courses.** Providers can't create promotions and courses don't carry them. Kursbul does not sell anything here: the user copies a code and uses it at the sponsor.
- **Shown to signed-in users** on their own page, **Kampanyalar** (suggestion: signed-in users only, because the code is a perk of having an account).

## 2. Data (future migration, next free V number)

Table `promotion`:

| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| sponsor_name | varchar(100) NOT NULL | "Örnek Spor" |
| title_tr, title_en | varchar(100) NOT NULL | "Örnek Spor'da %10 indirim" |
| body_tr, body_en | varchar(1000) NULL | conditions: what it covers, minimum basket, one use per person... |
| code | varchar(40) NULL | the code to copy; null when the offer has no code (a link only) |
| url | varchar(300) NULL | the sponsor's page, `https` only, shown as a link that opens in a new tab with `rel="noopener noreferrer"` |
| logo_image_id | uuid NULL FK image | optional sponsor logo through the existing image flow (doc 25) |
| starts_at, ends_at | timestamptz NOT NULL | `ends_at > starts_at` (CHECK) |
| status | varchar(20) NOT NULL | `DRAFT`, `ACTIVE`, `ENDED` (CHECK). Shown only when `ACTIVE` and now is between the dates |
| sort_order | int NOT NULL default 0 | order on the page |
| created_by | uuid NULL FK account ON DELETE SET NULL | the admin |
| created_at, updated_at, version | | as every table |

No personal data in the table. **No tracking of who copied a code** (nothing to store; the sponsor counts uses on their side).

## 3. API (future)

- **Users:** `GET /api/v1/promotions` (signed in, any account type): active, in-date promotions in the account's language, `{id, sponsorName, title, body, code, url, logo, endsAt}`, ordered by `sort_order`. Rate-limited like other reads.
- **Admin** (`/api/v1/admin/promotions`, `AdminAccessMatrixTest`, each change logged): `GET` list (`?status=&page=`), `GET /{id}`, `POST` create, `PUT /{id}` with `version`, `POST /{id}/end`, `DELETE /{id}` (drafts only). Activity actions `ADMIN_PROMOTION_CREATED`, `ADMIN_PROMOTION_CHANGED`, `ADMIN_PROMOTION_ENDED`.
- No change to course, provider or search answers.

## 4. Open before building

- Whether promotions happen at all (owner: "not certain").
- Signed-in users only, or also guests? (suggestion above: signed-in only).
- A push notification or email when a new promotion starts? It would need its own consent for commercial messages under Turkish law (İYS registration and ETK consent), separate from service emails. Suggestion: no, the page only.
- Advertising rules (Ticari Reklam ve Haksız Ticari Uygulamalar Yönetmeliği): conditions and end date must be clear; `body` is for that, and the page labels the offer as the sponsor's.
