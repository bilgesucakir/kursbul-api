# 28. Promotions (Kampanyalar): planned structure

> **Status: planned, not built, not certain (owner, 2026-12-06).** Kursbul may arrange discounts or other offers for people who use the app. If it does, they are shown on the course page and on search rows. This page fixes the **structure** so the API, the web and the apps are ready for it; nothing here is built yet. Web side: `kursbul-vue-ui/docs/tabs/course-search.md` section 5 and `docs/admin-panel.md` section 3.11.

## 1. What a promotion is

An offer that **Kursbul arranges with a provider**, for people who come through Kursbul. Examples: "Kursbul kullanıcılarına ilk ay %10 indirim", "Kayıt ücreti yok", "Ücretsiz deneme dersi".

- **Made by the Kursbul admin only**, with the provider's agreement (kept outside the system: email or contract). Providers do not create promotions in v1; they see their own read only.
- Kursbul does **not** take payments for courses: the discount is applied by the provider when the person registers, usually by a code or by saying they came from Kursbul.
- Applies to **one course** or to **all courses of one provider**.

## 2. Data (future migration, next free V number)

Table `promotion`:

| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| provider_id | uuid NOT NULL FK provider ON DELETE CASCADE | |
| course_id | uuid NULL FK course ON DELETE CASCADE | null = every course of the provider |
| kind | varchar(20) NOT NULL | `PERCENT`, `AMOUNT`, `OTHER` (CHECK) |
| value | numeric(10,2) NULL | percent 1–100 for `PERCENT`, TRY for `AMOUNT`, null for `OTHER` (CHECK) |
| title_tr, title_en | varchar(80) NOT NULL | short line for search rows ("Kursbul'a özel %10") |
| body_tr, body_en | varchar(500) NULL | the course page box: conditions and how to use it |
| code | varchar(40) NULL | optional code the person tells the provider |
| starts_at, ends_at | timestamptz NOT NULL | `ends_at > starts_at` (CHECK) |
| status | varchar(20) NOT NULL | `DRAFT`, `ACTIVE`, `ENDED` (CHECK). Shown only when `ACTIVE` and now is between the dates |
| created_by | uuid NULL FK account ON DELETE SET NULL | the admin |
| created_at, updated_at, version | | as every table |

Indexes: `(course_id)`, `(provider_id)`, partial `(ends_at) WHERE status = 'ACTIVE'`. No personal data in the table.

## 3. API (future)

**Public (no token), added to existing answers:**
- `GET /courses/{courseId}/public` and search / map cards: a `promotions` array, **empty when there are none**: `{id, kind, value, title, body, code, endsAt}` in the account's or the request's language. The course's own promotions and its provider's provider-wide ones, active and in date only.
- Adding the field to the answers **now**, always empty, is the cheapest way to be ready: the apps then read it from their first version. **Suggested to do with the next API step that touches the course answers.**

**Provider (manager):** `GET /providers/{providerId}/promotions` read only (their own, all states).

**Admin** (`/api/v1/admin/promotions`, `AdminAccessMatrixTest`, each change logged): `GET` list (`?providerId=&courseId=&status=&page=`), `GET /{id}`, `POST` create, `PUT /{id}` with `version`, `POST /{id}/end`, `DELETE /{id}` (drafts only). New activity actions `ADMIN_PROMOTION_CREATED`, `ADMIN_PROMOTION_CHANGED`, `ADMIN_PROMOTION_ENDED`; the provider's team sees them in their history.

**Rules:** the course must belong to the provider (400 `PROMOTION_COURSE_MISMATCH`); a promotion on a course that is not public is stored but not shown; a provider that becomes hidden hides its promotions with it (doc 18 visibility rules).

## 4. Open before building

- Whether promotions happen at all (owner: "not certain").
- Is a provider allowed to propose one from the panel (a request the admin approves)?
- Is "how many people used it" needed? It would need the provider to mark use, or a code check; not in v1.
- Wording rules for ads under Turkish consumer law (Ticari Reklam ve Haksız Ticari Uygulamalar Yönetmeliği: the conditions and the end date must be clear). The `body` field is there for that.
