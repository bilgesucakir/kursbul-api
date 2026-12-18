# Costs

What Kursbul costs to build and run. Update this file whenever something is bought, a plan changes, or a free tier is outgrown. Prices in US dollars unless noted.

_Last updated: 2026-12-18_

## Paid so far

| Date | What | Paid | Renews | Notes |
|---|---|---|---|---|
| 2026-12-02 | Domain `courseman.app` (Cloudflare Registrar), the earlier product name | $8.20 | $14.20 / year | History: bought before the rename to Kursbul. First-year discount. |
| 2026-12-03 | Domain `kursbul.app` (Cloudflare Registrar) | $8.20 | $14.20 / year | Current domain. Same price as courseman.app (first-year discount). |
| 2026-12-03 | Google Play developer account | $25 | – (one-time) | Needed to publish the Android app. Account setup still open (identity check, Android device, phone number), see `docs/STATUS.md`. |

**Total paid so far: $41.40**

## Running costs (per month / year)

| Service | Plan | Cost now | Notes |
|---|---|---|---|
| Domain `kursbul.app` | Cloudflare Registrar | $14.20 / year from 2027-12 | Current domain. |
| Domain `courseman.app` | Cloudflare Registrar | $14.20 / year from 2027-12 | Old name, kept or dropped at the owner's choice. |
| Apple Developer Program | Existing membership | 600 TL / year | Türkiye pricing (not the $99 list price). Already held by the owner (shared with other apps), so not an extra cost for Kursbul. Needed for Sign in with Apple and the iOS app. |
| Neon (PostgreSQL + PostGIS) | Launch (paid, usage-based) | ~$16 / month (Neon's estimate) | Upgraded 2026-12-18: the Free plan's 100 compute-hour monthly allowance was used up and the database was at risk of suspension. Billed by use (compute-hours, storage), so the real bill can differ. See doc 08. |
| Cloudflare DNS + Email Routing | Free | $0 | info@kursbul.app forwards to the owner. |
| Google Cloud (Sign in with Google) | Free | $0 | OAuth sign-in has no charge. |
| GitHub (repos, project board) | Free | $0 | |
| Docker Desktop | Personal (free) | $0 | Free for personal use and small businesses. |
| Render (API hosting) | Paid | $7–8 / month | Live at api.kursbul.app since 2026-12-03, redeploys from main. |
| Email sending (Brevo, SMTP) | Free | $0 | Own account for Kursbul, domain kursbul.app verified, 300 emails / day on the free plan. Paid plans from about $9 / month. |
| Claude subscription | Paid (owner's) | $24 / month | Used to build Kursbul (Claude Code); not only for this project. |
| Cloudflare R2 (images) | Code built 2026-12-05; bucket to be created ([setup/r2.md](setup/r2.md)) | – | Free tier: 10 GB storage, no egress fees. |

## Expected next costs

- Render: a separate prod service later if test and prod are split.
- Brevo (email): likely paid once Kursbul sends more than 300 emails a day (codes, application and chat notices, monthly summaries); paid plans from about $9 / month.
- Expected monthly total at launch, roughly: Render $7–8 + Neon ~$16 + Brevo ~$9 + Claude $24 = **about $57 / month**, plus the domains and the Apple membership yearly.
