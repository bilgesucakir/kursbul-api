# Owner to-do: setup outside the code

Written 2026-12-06. Things only the owner can do in other services, step by step, so they can be done without Claude. Tick them off here, or tell Claude next session and it updates this file and `docs/STATUS.md`.

**Never paste keys, passwords or JSON key files into a chat or a file in this repo.** Secrets go only into Render (or the service that asks for them).

Order: do section 1 first (it may already be done), then the others in any order.

---

## 1. Check that kursbul.app got the new design (5 min)

The design system was merged on 2026-12-06 (web PR #18). Cloudflare should rebuild the site by itself.

1. Cloudflare dashboard → **Workers & Pages** → **kursbul-vue-ui** → **Deployments** (or **Builds**).
2. The newest build should be for commit `0e89f05` "Merge pull request #18".
3. If it says **Success**, open https://kursbul.app/login. The text should be in the new font (Alegreya Sans), the button dark cobalt and the corners almost square.
4. If it says **Failed**, open it and copy the **last 30 lines of the build log** into the next Claude session. Don't retry blindly.
5. If there is **no build** for that commit, check **Settings → Builds**: the production branch must be `main` and builds must be on.

- [ ] Done

---

## 2. Google Play Console (needs the Android phone)

### 2.1 Verify the Android device and the phone number
1. On the Android phone, install **Google Play Console** from the Play Store.
2. Sign in with **the Google account that owns the developer account**, not the phone owner's account. Add it as a second account on the phone if needed; you can remove it afterwards.
3. Open the app. If it shows a task like "Verify that you have access to an Android device", follow it to the end.
4. On a computer: https://play.google.com/console → **Account details** (gear icon / Settings) → **Contact details** → phone number → **Verify**. Enter the SMS code.
5. Both warnings on the Play Console home page should be gone. Google may take a few days to confirm.

- [x] Device verified (owner confirmed 2026-12-09)
- [x] Phone number verified (owner confirmed 2026-12-09)

### 2.2 Payments profile: bank and tax
Needed before anything can be sold.
1. Play Console → **Setup** → **Payments profile**. Create one (Türkiye, **Individual**) or link the existing Google payments profile.
2. **Bank account:** use the **separate account for app store income** (the 20/B exemption needs it; see section 5). Enter the IBAN. Google later sends a small test deposit; you confirm its amount in the same page.
3. **Tax information (US tax form):** same answers as for Apple. Individual, not a US person, form **W-8BEN**, country Türkiye, treaty article as Google suggests. Name exactly as on your ID.

- [x] Payments profile created (2026-12-25)
- [ ] Bank account added (2026-12-25); test deposit still to confirm
- [x] Tax form submitted (Türkiye and W-8BEN accepted, 2026-12-25)

### 2.3 Give the Kursbul server read access (service account)
Lets our API check Google Play purchases later. The key itself is already in Render.
1. Play Console → **Users and permissions** → **Invite new users**.
2. Email: `kursbul-play@kursbul.iam.gserviceaccount.com`
3. **Account permissions** (Turkish console: Hesabı yönetme → Kullanıcılar ve izinler → Yeni kullanıcı davet et): tick **View app information and download bulk reports (read only)** ("Uygulama bilgilerini görüntüleme ve toplu raporları indirme"), **View financial data, orders and cancellation survey responses** ("Finansal verileri ... görüntüleme") and **Manage orders and subscriptions** ("Siparişleri ve abonelikleri yönetme"). Nothing else: not Admin ("Yönetici"), no account-admin switch, no access end date.
4. **Invite user.** Service accounts don't need to accept; it shows as active.

- [x] Service account invited (owner, 2026-12-09)

### 2.4 Create the app entry (optional now)
1. Play Console → **Create app**: name `Kursbul`, default language **Turkish**, **App**, **Free**. Accept the declarations.
2. Stop there. **Subscriptions can't be created yet:** Google only allows them after a first Android build with billing has been uploaded (internal testing). That comes with the Android app.

- [x] App entry created (owner, 2026-12-09): name Kursbul, package **`com.kursbul.app`** (same as the iOS bundle id; permanent), default language Turkish, app, free

### 2.5 Sign-in and testing in the Play version
- [x] First build in internal testing, both subscriptions, license testers (2026-12-25)
- [x] Google Cloud: an Android OAuth client for each of the three Play signing keys (owner, 2026-12-26)
- [x] kursbul.app `assetlinks.json` names the three keys, for Apple sign-in (2026-12-26)
- [ ] Phone test, planned for 2026-12-27; the steps are in kursbul-android `docs/setup.md` section 5a
- [ ] After the phone test: `GOOGLE_PLAY_ALLOW_TEST_PURCHASES` back to `false` in Render

---

## 3. Apple (App Store Connect)

Already done on 2026-12-06: agreements, bank, tax forms, app record, both subscriptions, notification URLs.

1. **Small Business Program:** wait for Apple's email. When it says approved, tell Claude (STATUS gets updated). If it is refused, forward the reason.
2. **Nothing else until the iOS app exists.** Later, with the app: App Privacy, screenshots, sandbox tester, TestFlight, submitting the subscriptions with the first version.

- [ ] Small Business Program approved

---

## 4. Account security (30 min, once)

Every service below can take down or leak Kursbul if someone gets in. For each one:
- turn on **two-factor authentication** (an authenticator app or passkey, not SMS where possible);
- make sure the recovery email or phone is yours and current.

- [ ] GitHub
- [ ] Apple developer account
- [ ] Google account that owns Play Console and the Google Cloud project
- [ ] Cloudflare
- [ ] Render
- [ ] Neon
- [ ] Brevo

---

## 5. Tax: mali müşavir (one meeting)

Bring these questions:
1. **GVK mükerrer 20/B exemption** for app store income: how to apply and when.
2. Is the **separate bank account** set up correctly, and is it the only account Apple and Google pay into?
3. The **15% withholding**: who pays it and how, given that the money comes from Apple / Google abroad.
4. Apple and Google collect Turkish **VAT (KDV)** themselves from buyers. Do you have to declare anything for that?
5. At what point would you need a **şahıs şirketi** or a company instead?

- [ ] Meeting done; answers written into `docs/STATUS.md` (ask Claude)

---

## 6. Legal: lawyer (one meeting)

Bring the texts in `docs/legal/` (Turkish versions) and the list of lawyer points in `docs/legal/README.md`. Also ask:
1. **VERBİS:** does Kursbul need to register? It processes health data (special category) of applicants, but that is not its main business. A person, no company.
2. **Data abroad:** the data is stored and processed by Neon (database), Render (server), Cloudflare (website, photos) and Brevo (email). Which **KVKK standard contracts** must be signed? After signing one, KVKK must be **notified within 5 business days**.
3. **Full postal address** in the texts: is il / ilçe enough until launch, and which address to use (home address is public in the texts)?
4. Is the **guardian declaration** enough for applications made for children?

Then:
- [ ] Meeting done
- [ ] Standard contracts signed and notified
- [ ] Full address decided (give it to Claude for the texts before launch)

---

## 7. Decisions waiting for you

Answer in any Claude session. None blocks your other tasks.

| # | Question | Claude's suggestion |
|---|---|---|
| 1 | ✅ Decided 2026-12-06: Turkish addresses users as **siz** (web texts changed; API emails already used siz) | – |
| 2 | ✅ Decided 2026-12-06: web test tools Vitest 5.1.1, @vue/test-utils 2.6.0 and jsdom 29.1.1 added (31.0.1 needs a newer Node, see section 8) | – |
| 3 | How many managers can a **Pro** provider have? | 10 for now (placeholder) |
| 4 | **Featured placement** (showing higher in search): Pro only, a paid extra, or not at all? | decide when it gets built |
| 5 | Should a provider **suspended by an admin** have its course spaces frozen? | yes, read only |

---

## 8. Update Node.js on this computer (10 min)

The computer has Node **22.14**; the web app asks for **22.18 or newer** (`engines` in `package.json`), and newer test tools need 22.22+.
1. https://nodejs.org → download the **LTS** Windows installer (.msi).
2. Close VS Code / IntelliJ and all terminals, run the installer, keep the defaults.
3. Open a new terminal: `node -v` should show 22.22 or higher (or 24.x).
4. Tell Claude: the web tests can then move to jsdom 31.

- [ ] Node updated

---

## 9. At launch (later, Claude helps)

Not now, listed so nothing is forgotten:
1. Set the legal text versions in Render (`LEGAL_*_VERSION`) to the publication date, and fill in [YAYIN TARİHİ] in the texts.
2. Turn on `MEMBERSHIP_ENFORCE=true` in Render when paid plans start.
3. Publish the legal pages on kursbul.app (the footer links point there).
4. **Delete the demo data** before the launch database is used: run `tools/demo-seed/cleanup.sql` (see its README). The launch database is a new one, so this only matters if the test database becomes the live one. Also delete the test accounts you made for it (bilgesucakir+kurum… / +veli…).
