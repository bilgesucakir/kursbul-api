# Legal texts (drafts for owner review)

Drafted 2026-12-06 (owner order 2026-12-05, step "consents and legal texts"). **These are drafts written from what the API actually does, not legal advice.** A lawyer has to check them before launch (doc 07). **Turkish is the main version** (owner decision 2026-12-06); the English translations are in [en/](en/) and each says that the Turkish text prevails if they differ. Proofread 2026-12-06: defined terms take an apostrophe before suffixes (Kurs Veren'e, Platform'da, Kursbul'un), and the same terms are used in every text. Change the Turkish text first, then the English one.

| File (TR, main) | English | What | Shown where | Consent record (`consent_type`) |
|---|---|---|---|---|
| [kvkk-aydinlatma-metni.md](kvkk-aydinlatma-metni.md) | [en/privacy-notice.md](en/privacy-notice.md) | KVKK privacy notice (Aydınlatma Metni) | link at sign-up, on the application form, in settings and the site footer | `PRIVACY_NOTICE` (read, not consent) |
| [kullanim-kosullari.md](kullanim-kosullari.md) | [en/terms-of-use.md](en/terms-of-use.md) | Terms of use (Kullanım Koşulları) | checkbox at sign-up, site footer | `TERMS` |
| [acik-riza-saglik-verisi.md](acik-riza-saglik-verisi.md) | [en/health-data-consent.md](en/health-data-consent.md) | Explicit consent for health data (height, weight, support needs) | separate, unticked checkbox on the application form | `HEALTH_DATA` |
| [veli-beyani.md](veli-beyani.md) | [en/guardian-declaration.md](en/guardian-declaration.md) | Guardian declaration for under-18 applicants | separate, unticked checkbox on the application form | `GUARDIAN_FOR_MINOR` |
| [cerez-politikasi.md](cerez-politikasi.md) | [en/cookie-policy.md](en/cookie-policy.md) | Cookie policy of the web site | site footer | none (only necessary cookies) |

Every text has the version `2026-12-06-taslak` until it is published; the published version will be its publish date (`2027-01-15` style), which is what the apps send.

## The owner has to fill in (placeholders `[...]`)

1. **Data controller (decided 2026-12-06):** the owner, Bilgesu Çakır, as a real person (no company), named with the brand: `Bilgesu Çakır ("Kursbul")`. No tax number in the texts: for a person it is the T.C. kimlik number, which is never published.
   - **Address: il / ilçe only for now (owner decision 2026-12-06, test phase).** ⚠️ **Before launch a full postal address is needed** (KVKK written applications must reach it; e-commerce rules ask for a reachable address). Options to ask about later: a virtual office (sanal ofis), the mali müşavir's office address, or the home address. Tax: the owner plans the GVK mükerrer 20/B exemption for app developers (doc 09 Q55), which covers app store earnings; it needs a separate bank account for them (the account given to Apple / Google) and 15% withholding. Confirm with the mali müşavir.
2. ~~Contact addresses~~ **Decided 2026-12-06:** `support@kursbul.app` for KVKK requests and support. ✅ Set up 2026-12-06: Cloudflare Email Routing forwards it to the owner's inbox; replies go out as "Kursbul Destek" through Brevo SMTP (own SMTP key). One SPF record covers both Cloudflare and Brevo.
3. ~~City for disputes~~ **Done:** İstanbul (Kullanım Koşulları, section 11).
4. **VERBİS:** check whether registration is needed (exemptions depend on employees / balance sheet, but processing special-category data is a reason to check with the lawyer).

## How the texts are shown (not part of the published texts)

- The texts themselves hold only what the user reads. Placeholders left: the publication date (the address is Maltepe / İstanbul only; a full address before launch).
- **Health data consent** and the **guardian declaration** are **separate, unticked** checkboxes on the application form, right below the health section / guardian block, never bundled with the privacy notice. The consent checkbox is only shown when health data is entered; the guardian checkbox only for under-18 participants.
- The English texts are translations; each says the Turkish text prevails.
- **Web app rules (cookie policy):** the web app sets no cookies of its own and uses only `kursbul.rt` (sessionStorage, exists), `kursbul.returnTo` (sessionStorage), `kursbul.lang` and `kursbul.theme` (localStorage); a new entry goes into the cookie policy first. Fonts are self-hosted (no Google Fonts), the map uses OpenFreeMap, no analytics or advertising tools; adding one needs a consent banner first and a new version of the cookie policy.
- **Terms of use:** fee, refund and app store sections are added when paid membership arrives.
- **Before launch (owner):** sign the KVKK standard contract with each service provider abroad (Render, Neon, Cloudflare, Brevo, Google, Apple, OpenFreeMap) and notify the Authority within 5 business days, as the privacy notice says; create the support@kursbul.app mailbox.

## Changed 2026-12-07

- **Admin reads conversations (web admin-panel.md A5):** the privacy notice (section 3 table and section 4 "Mesajlaşmalar") and the terms of use (section 7) now say that, besides the two sides, Kursbul's authorised administrator may open conversations per course or per provider, also without a report, for support, complaints, rule breaches and safety; every viewing is logged; the administrator never sees health data (A6). English texts match. **The admin route may be built only after this version is published on the site.**
- **Cloudflare as web host:** the privacy notice (TR section 4, EN) now says kursbul.app runs on Cloudflare Workers (connection, IP address and browser details pass through Cloudflare; bot protection), that Cloudflare forwards mail to support@kursbul.app, and keeps R2 for photos. Cloudflare Web Analytics must stay **off** (the cookie policy says no analytics; the owner turns off its automatic setup, 2026-12-07).

## Decided 2026-12-06 (owner)

- **Height and weight are optional** for sports courses too (no health data is required anywhere). Code and docs 03, 07, 09, 19 changed with this branch.
- **Providers can never export health data:** the applicant export has no health columns any more (doc 24).
- **Cookies:** the web app sets no cookies of its own; only `kursbul.rt` (sessionStorage, exists), `kursbul.returnTo` (sessionStorage), `kursbul.lang` and `kursbul.theme` (localStorage) are allowed, plus Cloudflare's security cookie. Fonts are self-hosted, the map uses OpenFreeMap (no cookies, no key). No analytics. Rules for the web app are in the note at the top of [cerez-politikasi.md](cerez-politikasi.md).
- Password wording: "tek yönlü bir hash algoritmasıyla dönüştürülerek saklanır" (the API uses Argon2).

## For the lawyer (open points)

- **Transfer abroad (KVKK m. 9, rules since 2024-06-01):** Render and Neon are in Frankfurt, R2 is Cloudflare, mail is Brevo. Explicit consent is no longer the main route; standard contracts with each provider and notifying the Authority within 5 business days are. Which providers have usable standard contracts?
- **Height and weight:** health data or not (now optional and only for sports courses; doc 07 ⚠️).
- **Providers as separate data controllers** for the applications they receive (the texts say so); is a data-sharing clause in the provider terms enough?
- **Children:** is the guardian declaration (sözleşmenin ifası + beyan) enough; does a 15–17 year old need their own notice?
- **6563 E-Ticaret:** Kursbul as an aracı hizmet sağlayıcı; ETBİS registration once paid membership exists.
- **İYS:** only needed if marketing messages are ever sent; none are planned.

## API changes these texts need (built 2026-12-06, docs/26-api-legal.md)

1. ✅ **Built.** **One place for the current versions:** settings `kursbul.legal.terms-version`, `privacy-version`, `health-consent-version`, `guardian-version`, and a public `GET /api/v1/legal/versions` → `{terms, privacy, healthConsent, guardian, cookies}` (each `{version, url}`), so the web and mobile apps show the right link and send the right version.
2. ✅ **Built.** **Reject old versions:** sign-up, social sign-up and applications accept only the current version (400 `LEGAL_VERSION_OUTDATED`); today any string is accepted. The application stores the health and guardian text versions too (today only the privacy notice version is sent and stored on every row).
3. ✅ **Built (the API does not block, the apps show an accept screen).** **New terms after launch:** the account answer gets `legalUpdateRequired: true` when the accepted terms / privacy version is older than the current one, and `POST /accounts/{accountId}/consents {termsVersion, privacyVersion}` records the new acceptance. Owner decision: block the app until accepted, or only show a banner.
4. ✅ **Built.** **Withdrawing health consent:** the texts promise it. `DELETE /accounts/{accountId}/applications/{applicationId}/health-consent` sets `withdrawn_at` on the `HEALTH_DATA` row and deletes the health row (height, weight, support needs); the provider is told the data was withdrawn. The application always stays (health data is optional since 2026-12-06).
5. ✅ The texts themselves live on the web site (`kursbul.app/yasal/...`), copied from this folder; the API only knows versions and URLs.
