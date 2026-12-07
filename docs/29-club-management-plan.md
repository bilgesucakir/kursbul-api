# 29: Club management (plan, not built)

> **Status: plan for discussion (2026-12-07). Nothing here is built. Decided so far: these are PRO plan features (section 9).** A new requirement from outside the
> owner: kurums should be able to run their day-to-day student work in Kursbul, not only find students. Four features:
> **Öğrenci listesi** (all students, also those who did not apply through Kursbul), **Aidat takibi** (who paid this
> month), **Yoklama** (attendance) and **Malzeme takibi** (equipment given out and taken back). Plus: telling the veli
> (guardian) about payments and attendance. Open points are in section 10; nothing is built before they are answered.

Words used here (product words, same in every client): **Öğrenci** (student, the person who takes the course; may be a
child or an adult), **Veli** (guardian), **Aidat** (the regular course fee, usually monthly), **Yoklama** (attendance),
**Malzeme** (equipment). English: student, guardian, dues, attendance, equipment. "Kurum" stays Turkish-only (doc 01).

---

## 1. What the requirement says (owner's words, summarised)

1. **Aidat takibi.** Kursbul takes **no payment**. The kurum only records it: "student X paid this month", "student Y has
   not paid yet". Kursbul keeps that record.
2. **Students who did not apply through Kursbul.** Most clubs already have students. The kurum must be able to add them:
   **one by one by hand**, or **by uploading an Excel file** (students: dropped, Q-P; joining with the course code is used instead). The upload page must say clearly which columns are needed.
3. **Every student is kept in one list**, with a flag **"applied through the app"**: `true` = came from a Kursbul
   application, `false` = added by the kurum.
4. **Yoklama.** From the student list the kurum marks, for a course and a lesson day (this week's lesson), which students
   were there. Reports later.
5. **Notifying the veli** when a payment is recorded or attendance is taken. Push needs the app, so the veli of a student
   added by the kurum must somehow be **connected to the app**.
6. **Malzeme takibi.** The kurum enters its stock by hand or Excel ("50 bags, 100 pairs of shoes"), records "this bag was
   given to this student", and "it came back". The available count changes with each give-out and return.
7. **Joining with a course code** (added 2026-12-07): every user enters the course space with a code the kurum gives;
   the join stays **pending** ("Onay bekleniyor" in Kurslarım) until a kurum yöneticisi or kurum çalışanı accepts it (section 7.2).

## 2. How this fits what exists

| Today | Effect of this plan |
|---|---|
| A student exists only as an **application** (doc 03, doc 05). No saved applicant profiles (Q21). | A new **student** record per kurum. An accepted application **creates** it (`appliedViaApp = true`); the kurum creates the others (`false`). The application itself does not change. |
| **Course members are not stored**: member = an `ACCEPTED` application (doc 12, "Members aren't stored separately"). | A new **enrolment** (student in a course). App students get one on acceptance and lose it on `LEFT` / `REMOVED`; added students get one from the kurum. Course space access (doc 20) can later follow enrolments, so a linked veli of an added student also sees announcements (section 7). |
| Course price and billing period are on the course (doc 02 "Price"), İndirim too. | Aidat uses them as the **default amount**; the kurum can set a different amount per student (sibling discount, scholarship). |
| Schedule slots on the course (1–21 day + time). | Yoklama offers the lesson days from the slots; extra days can be added. |
| Excel **export** exists (doc 24, Apache POI, write only: "the API never parses an uploaded spreadsheet"). | **Import** is new, for the Malzeme listesi only (no personal data): the API would read uploaded files. New attack surface, see section 6. |
| Push is **not built** (doc 06; device tokens are on the later list). Email works (Brevo). In-app notifications are built. | Notifications to the veli need push first (section 7). |
| Membership plans (doc 27): STARTER / PRO entitlements. | Each feature can be an entitlement (section 9, open). |

## 3. Öğrenci listesi (students)

**Where:** panel menu, new top-level item **Öğrenciler** (`/panel/students`), next to Kurslar and Başvurular.

### 3.1 The student record (one per person per kurum)

| Field | Required | Notes |
|---|---|---|
| First name, last name | ✅ | |
| Birth date | ✅ (or birth year, open Q-A) | Age is computed. Needed for age bands and the 18 rule. |
| Gender | sports only, as on the application | |
| School grade | Eğitim only | |
| **Applied through the app** (`appliedViaApp`) | set by the system | `true`: created from an accepted application (keeps a link to it). `false`: added by the kurum. **Cannot be changed by hand.** |
| Veli first / last name, phone, email, relationship | ✅ if under 18 (phone **or** email) | For an app student: copied from the application. |
| Student's own phone / email | optional, 18+ only | |
| Notes | optional | Free text for the kurum. **No health data** here (open Q-F). |
| Status | | `ACTIVE`, `PASSIVE` (left the kurum; kept for history) |
| Linked account | system | The Kursbul account that sees this student in the app (the applicant's account for app students; the veli's after linking, section 7). |

- **One student, many courses.** The same child in Voleybol and Yüzme of the same kurum is **one** student with **two
  enrolments**. When an application is accepted, the API looks for an existing student of that kurum with the same
  account + first name + last name + birth date and reuses it.
- **Kurum-scoped.** A student record belongs to one kurum. The same child at two kurums = two records; kurums never see
  each other's lists.
- **App students:** name, birth date and veli are copied from the application at acceptance. Corrections by the kurum stay
  on the student (the application is not changed).

### 3.2 Enrolment (student in a course)

`course_enrolment`: course, student, start date, end date (null = still enrolled), source (`APPLICATION` / `MANUAL`),
the application id for app students, a monthly aidat amount override (section 4).

- App student: created when the application becomes `ACCEPTED`, ended at `LEFT` / `REMOVED`.
- Added student: the kurum adds the student to one or more courses, and ends it ("Kurstan çıkar").
- **Capacity**: added students count against the course capacity like accepted applications (open Q-B).

### 3.3 The list page

```
Öğrenciler                                          [Öğrenci ekle]              
Kurs: [Tümü ▾]   Durum: [Aktif ▾]   Kaynak: [Tümü ▾ / Uygulamadan / Kurumun eklediği]   Ara: [        ]
──────────────────────────────────────────────────────────────────────────────────────────
Ad Soyad          Yaş   Kurslar                     Kaynak          Bu ayın aidatı   Uygulamada
Ece Yılmaz        11    Kız Voleybol Okulu          Uygulamadan     ■ Ödendi         ✓
Mert Kaya         9     Yüzme (Başlangıç)           Kurumun eklediği ■ Ödenmedi       –
──────────────────────────────────────────────────────────────────────────────────────────
```

A student's page: details, courses, aidat months, attendance summary, equipment held, and (for added students) the app
invitation state.

## 4. Aidat takibi (dues)

Kursbul **only records**. No card form, no payment link, no "pay now". Display and bookkeeping for the kurum.

### 4.1 Model

- **Dues plan per course**: taken from the course price and billing period (per month / term / year / session / one-time).
  Aidat takibi is mainly for **per-month** courses; for other periods one record per period (open Q-C).
- **Amount per student**: the course price, or an override on the enrolment (sibling discount, scholarship = 0, "muaf").
- **`dues_record`**: student, course, **period** (e.g. `2026-12`), amount due, status, amount paid, paid on (date),
  method (Nakit / Havale-EFT / Kart / Diğer, information only), note, recorded by, recorded at.
- **Statuses:** `UNPAID` (Ödenmedi), `PAID` (Ödendi), `PARTIAL` (Kısmen ödendi), `EXEMPT` (Muaf).
- Records for a month are **created when the month opens** (the 1st, or when the kurum first opens that month) for every
  active enrolment; a student who joins mid-month gets the record from the joining month (pro-rata: open Q-C).

### 4.2 Screens

- **Aidat** tab per course and an **Aidat** page over all courses: month picker, list of students with status, quick
  "Ödendi" button per row, **bulk** "mark selected as paid", filter "only unpaid".
- Student page: month-by-month history.
- **Reports**: unpaid list for a month, totals per month (expected / recorded / missing), export to Excel (doc 24 style,
  formula-injection safe).

### 4.3 Rules and risks

- **Changes are logged** (activity log, doc 11): who marked what, when. A paid record can be corrected but not silently
  deleted (money disputes).
- **App Store / Google Play:** recording payments for an in-person service made outside the app is not an in-app
  purchase. The app must still never link to or invite paying outside (iOS CLAUDE.md "Payments"); the veli only sees
  "Aralık aidatı: ödendi".
- Kursbul issues **no invoice or receipt** and the texts must not look like one (wording: "kayıt", not "makbuz").

## 5. Yoklama (attendance)

Owner decisions 2026-12-07: a simple ticked list per date, a note for absent students, and an Excel export.

### 5.1 Model

- **`attendance_session`** (one yoklama): course, **date**, created by, created at. One yoklama per course and date
  (open: a course with two lessons on the same day, Q-Q).
- **`attendance_entry`**: yoklama, student, **present** (yes / no), **note** (optional, mainly for absent students,
  e.g. "hasta", "ailesi haber verdi"), up to 500 characters.
- The list holds the students **enrolled in the course on that date** (section 3.2).

### 5.2 Screens

```
Kız Voleybol Okulu › Yoklama                                       [Yoklama oluştur] [Excel'e aktar]

Yoklama oluştur
Tarih [ 07.12.2026 ]
──────────────────────────────────────────────────────────────────
[✓] Ece Yılmaz
[ ] Mert Kaya          Not: [ hasta, annesi aradı            ]
[✓] Zeynep Demir
──────────────────────────────────────────────────────────────────
Gelen 2 · Gelmeyen 1                                        [Kaydet]
```

1. **Yoklama oluştur** → **pick the date** (today by default; the course's lesson days are suggested).
2. The course's students are listed. The kurum **ticks the students who came** and leaves the missing ones unticked.
   Unticked = absent.
3. For an absent student a **note** can be written (optional).
4. **Kaydet.** Afterwards the yoklama can be opened and corrected (logged, doc 11).
- Works well on a phone too (the coach takes it on the field): the main use of the kurum side of the iOS / Android app.
- The Yoklama tab lists past yoklamas by date with "Gelen x · Gelmeyen y".

### 5.3 Excel export

**Excel'e aktar** → choose a **date range** (or one date) → an `.xlsx` file (doc 24 style, formula-injection safe):

| Tarih | Öğrenci | Durum | Not |
|---|---|---|---|
| 07.12.2026 | Ece Yılmaz | Geldi | |
| 07.12.2026 | Mert Kaya | Gelmedi | hasta, annesi aradı |

One row per student per yoklama, sorted by date and name. Later maybe a second sheet with the grid (students × dates)
and attendance rates.

## 6. Malzeme listesi from Excel (equipment only)

> **Owner decisions 2026-12-07:** **no Excel upload for students** (Q-P: students join with the course code, section 7.2;
> hand entry "Öğrenci ekle" stays for single cases). **The Malzeme listesi needs both: hand entry and Excel upload.**

1. **Download the template** (`.xlsx`, also `.csv`) from the Malzeme page. Row 1 = the column headings (Turkish, or
   English in the English template), row 2 = an example row, a second sheet "Açıklama" explaining the columns.
2. The upload page shows the **column list before upload**:

| Sütun | Zorunlu | Biçim | Örnek |
|---|---|---|---|
| Malzeme tipi | ✅ | metin, en çok 100 karakter | Antrenman çantası |
| Adet | ✅ | tam sayı, 0 veya üstü | 50 |
| Not | | metin | Siyah, logolu |

3. **Upload → check → preview.** The API reads the file and answers row by row: ✅ ready (new type), ⚠️ the type already
   exists (choose: **add to its quantity** or skip), ❌ error with the reason ("Satır 7: adet bir sayı değil"). Nothing is
   saved yet.
4. The kurum fixes the file or unticks rows and presses **İçe aktar**. All ready rows are saved in one transaction (each
   new type or added quantity is a stock change with the reason "Excel'den yüklendi", section 8).
- **Hand entry**: "Malzeme ekle" with the same fields and checks.
- **Limits:** e.g. 500 rows and 1 MB per file, a rate limit per kurum.
- **Security (new attack surface):** parsing uploaded `.xlsx` with Apache POI (already a dependency, doc 24, but only for
  writing): streaming reader, POI's zip-bomb limits (`ZipSecureFile`), no formulas evaluated (cached values only), no
  external links, a size cap before parsing, files never stored (parsed in memory, then dropped). `.csv` needs no
  library. OSV check again before building. No personal data in this file, which keeps the risk lower.

## 7. Notifying the veli and bringing added students into the app

### 7.1 What would be sent

| Event | To | Channel |
|---|---|---|
| Aidat recorded as paid / month opened unpaid / reminder | the student's linked account | push, in-app (email: open Q-E) |
| Attendance: absent (or every lesson, per veli setting) | linked account | push, in-app |
| Equipment given / not returned by the due date | linked account | push, in-app |

The veli of an **app student** already has an account (the one that applied): it only needs push to be built.

### 7.2 Joining a course with a code (owner requirement 2026-12-07)

**Every user** who is not already in the course through an accepted application joins the course space with a
**course code**, and **a kurum yöneticisi or kurum çalışanı must accept** them. This is the main way added students
(section 3) get into the app; it also works for a student the kurum has not entered yet.

**Kurum side**
- **One katılım kodu per course** (decided 2026-12-07, Q-O), on the course page in the panel: shown, copied, shared
  however the kurum likes (WhatsApp group, printed note, said in the lesson). **The code has an end date** set by the kurum
  (e.g. the end of the registration week; decided 2026-12-07); after it the code stops working. The kurum can also
  **turn it off** and **renew** it (the old code stops working). Suggested: 8 characters, letters and digits without
  look-alikes (no 0/O, 1/I).
- New panel list **Onay bekleyen katılımlar** (pending joins) per course and over all courses, with a count in the menu
  like new applications.
- For each pending join: who asked (the account's name), the student's details they entered, and the **suggested
  match** from the student list (same name and birth date, or the same veli phone / email).
  - **Kabul et → mevcut öğrenciyle eşleştir**: the join is linked to an existing added student; that student's
    `appliedViaApp` stays `false`; the account becomes the student's linked account; the student is enrolled in the
    course if not already.
  - **Kabul et → yeni öğrenci olarak ekle**: a new student is created from the join (`appliedViaApp = false`, Q-L)
    and enrolled.
  - **Reddet** (optional reason, shown to the user).
- Accepting counts toward course capacity (Q-B) and the plan limits (Q-I).

**User side (app, later the web)**
There is **no application or request screen** for this: the user simply joins with the code (owner decision
2026-12-07, Q-M).

1. In **Kurslarım** there is **"Kodla kursa katıl"** → enter the code. The app shows which course and kurum the code belongs to ("Kadıköy Voleybol Kulübü
   · Kız Voleybol Okulu") so the user can check before going on.
2. Short form: **who is the student** (first name, last name, birth date; veli fields pre-filled from the account,
   as on the application form, doc 03; under 18 needs the veli block and the veli's KVKK consent). No health data, no
   notes required.
3. The course appears **in Kurslarım at once, marked "Onay bekleniyor"** (pending) until a kurum member accepts. The
   user can cancel it there. Nothing of the course space is visible yet.
4. Accepted → the mark goes away; the veli sees the student's aidat, yoklama and malzeme, gets the
   course space and the notifications (7.1). Rejected → a notice with the reason, if any.

**States:** `PENDING` (Onay bekleniyor) → `ACCEPTED` (Kabul edildi) / `REJECTED` (Reddedildi) / `WITHDRAWN` (Geri
çekildi) / `EXPIRED` (not answered within 30 days: it disappears from Kurslarım with a notice; decided 2026-12-07, Q-M).
One open join per student per course; after acceptance, leaving and removal work the same way.

**Rules**
- **The code alone gives nothing**: no student data and no course space before a kurum member accepts. So a leaked code
  only produces pending joins the kurum can reject.
- Rate limits per account and per code (wrong codes too), so codes cannot be guessed.
- **Never automatic matching**: the API only *suggests* a match; a person at the kurum decides.
- **One student, one account** (decided 2026-12-07, Q-N): a student can be linked to only one Kursbul account. A join
  that would match a student already linked to another account cannot be matched to it (the kurum adds a new student or
  rejects).
- Notifications: new pending join → kurum (in-app, push for the kurum app later); accepted / rejected → the user.
- A student who applied through the app does not need a code: acceptance of the application already enrols them.
- The user can **leave** the course later and unlink themselves from the student (the record stays with the kurum).

**Optional extra: email invitation.** The kurum may also send the code by email to a veli whose address it has
("Uygulamaya davet et" on a student). The email only carries the course code and the app links; the flow is the same
(pending join, then acceptance, here pre-matched to that student). Open Q-E.

### 7.3 Needed first

Push notifications (APNs, FCM): device-token endpoints in the API, the iOS app (iOS 1 on a Mac) and the Android app.
Until then: in-app notifications and email only.

## 8. Malzeme takibi (equipment)

### 8.1 Model

Kursbul does not know what a kurum's equipment is, so there is **no fixed list or category**: the kurum types it
(owner decision 2026-12-07).

- **`equipment_item`** (kurum level): **malzeme tipi** (free text typed by a kurum yöneticisi or kurum çalışanı, e.g.
  "Antrenman çantası", "Krampon 38 numara"; unique within the kurum, case-insensitive), **adet** (total quantity), note.
  Sizes or colours, if needed, are simply part of the type text.
- **`equipment_loan`**: item, **student** (from the student list), quantity, given on, expected back on (optional),
  returned on, returned quantity, condition on return (Sağlam / Hasarlı / Kayıp), note, recorded by.
- **`equipment_adjustment`**: item, +/- quantity, reason (Satın alındı / Excel'den yüklendi / Kayboldu / Hasarlı,
  kullanılamaz / Sayım düzeltmesi), date, by. So the stock is always explained.
- **Available = adet − items out on loan.** Giving out lowers the available count; taking back raises it again. A loan
  closed as "Kayıp" lowers the total with an automatic adjustment.
- Some equipment is **given for good** (a jersey the student keeps): a loan type "Teslim edildi, geri alınmayacak"
  lowers the total (open Q-G).

### 8.2 Screens

```
Malzeme                                                    [Malzeme ekle] [Excel'den yükle]
──────────────────────────────────────────────────────────────────────────────────────────
Malzeme tipi            Toplam   Öğrencilerde   Depoda
Antrenman çantası          50          32          18      [Ver] [Geri al]
Krampon 38 numara          12           4           8      [Ver] [Geri al]
──────────────────────────────────────────────────────────────────────────────────────────
```

- **Ver** (give): pick one or more students (or a whole course) and the quantity each. Recorded as "verildi: Ece Yılmaz,
  1 adet, 7 Aralık 2026".
- **Geri al** (take back): from the item or from the student's page, with the condition.
- The student's page lists what the student holds now and before.
- Reports: who holds what, overdue returns, lost / damaged in a period. Export to Excel.

## 9. Cross-cutting

- **Permissions** (doc 15 roles): suggested OWNER and STAFF both take yoklama and give equipment; **aidat OWNER only**
  or a per-member right (open Q-H).
- **Membership plan (owner decision 2026-12-07): PRO only.** Öğrenci listesi, Aidat takibi, Yoklama and Malzeme takibi are **PRO** features (and so open in `FREE_PERIOD`, which has the PRO entitlements, doc 27). New entitlements in doc 27, e.g. `STUDENT_MANAGEMENT`, `DUES`, `ATTENDANCE`, `EQUIPMENT`, on for PRO and off for STARTER; whether PRO has a
  `MAX_STUDENTS` limit is open (Q-I). After a downgrade the records stay readable (doc 27 "what exists stays"); only new entries are blocked (open Q-I).
- **KVKK (doc 07, needs the lawyer):**
  - For data the kurum enters about its own students, the **kurum is the veri sorumlusu** (data controller) and
    **Kursbul is the veri işleyen** (processor). This needs a **veri işleme** section in the Kullanım Koşulları (or a
    separate agreement the kurum accepts), and an update to the Aydınlatma Metni.
  - Data about **children** entered without the veli's own action: keep it minimal (the fields in 3.1), no health data,
    for students the kurum adds by hand, the kurum confirms it informed the veli (a tick on the form); students who join with the code give their own consent in the app.
  - Retention: what happens to a passive student's records (aidat, yoklama) and after the kurum deletes itself; the veli's
    rights (access, deletion) go through the kurum, and through Kursbul for a linked account.
  - "Download my data" of a linked veli includes the student's aidat, attendance and equipment records.
  - VERBİS registration may change with this (more categories of data).
- **Activity log** (doc 11): every aidat change, attendance edit and equipment move.
- **Clients:** web panel first (desk work: lists, Excel, reports); yoklama is the phone use case (iOS / Android kurum
  side). Veli side only in the apps (and later the web).
- **Deleting a course or kurum**: records go with it (as today), after the retention decision.

## 10. Open questions (for the owner)

| # | Question | Suggestion |
|---|---|---|
| Q-A | Birth date or only birth year for added students? | Full date (age bands, the 18 rule). A row with only a year is shown as an error in the preview, never guessed |
| Q-B | Do added students count toward course capacity? | Yes |
| Q-C | Aidat for non-monthly courses, mid-month joiners, pro-rata? | Monthly first; others later; no pro-rata (kurum edits the amount) |
| Q-D | Malzeme Excel upload: `.xlsx` and `.csv`, or CSV first? | Both; `.xlsx` is what kurums use |
| Q-E | Notify a veli who has not installed the app: email? SMS (cost, İYS rules)? | Email invitation only; notifications only to linked accounts |
| Q-F | May the kurum note health information (allergy, asthma) on an added student? | No in the first version (special-category data, separate consent) |
| Q-G | Items given for good (a jersey the student keeps): needed? (Types are free text, so sizes need no extra field: decided 2026-12-07.) | Yes, a "given for good" loan type |
| Q-H | Who may record aidat: owner only, or staff too? | Owner, plus a per-member "aidat" right later |
| Q-I | ✅ **Decided 2026-12-07: PRO only** (all four features). Still open: a student limit in PRO? After a downgrade to STARTER: records read-only? | No limit at first; read-only after downgrade |
| Q-J | Where does the requirement come from (a pilot club?) and is there a deadline? | Affects the order in section 11 |
| Q-K | Should an app student's acceptance create a dues record automatically from the course price? | Yes, from the month of acceptance |
| Q-L | ✅ **Decided 2026-12-07:** `appliedViaApp` is `true` **only** for a student who came from an accepted application. A student added by hand or Excel, or created by accepting a join request, is `false`, also after the veli installs the app and joins with the code. | – |
| Q-M | ✅ **Decided 2026-12-07:** no request screen; in Kurslarım "Kodla kursa katıl", the course shows "Onay bekleniyor" until accepted; unanswered joins expire (30 days suggested); **codes have an end date** set by the kurum | – |
| Q-N | ✅ **Decided 2026-12-07:** one student is linked to **one** account only | – |
| Q-O | ✅ **Decided 2026-12-07:** one code per course | – |
| Q-P | ✅ **Decided 2026-12-07:** no Excel upload for students. Students join with the course code; **the kurum is responsible for getting every veli into the app** (Kursbul cannot do it for them). Hand entry stays for single cases. | – |
| Q-Q | A course with two lessons on the same day: two yoklamas that day? | Yes, with the lesson time added to the date |


## 11. Suggested order (after the answers)

Each step = API (migration, endpoints, tests, doc) then web panel, as before. Today's plan continues first (UI 4 check,
then UI 5–7); these fit **after UI 7 (applications)** because app students come from accepted applications.

| Step | What | Depends on |
|---|---|---|
| M1 | Student + enrolment model; app students from acceptance; the student list; hand entry | UI 7 |
| M2 | Malzeme listesi Excel / CSV import with preview, templates (no Excel for students, Q-P) | M5 |
| M3 | Yoklama (create by date, tick who came, notes for absents, corrections, Excel export by date range) | M1 |
| M4 | Aidat takibi (records, bulk marking, reports, export) | M1 |
| M5 | Malzeme takibi (types typed by the kurum, quantities, give / take back to students, stock changes, hand entry) | M1 |
| M6 | Course join codes, pending joins (accepted by a kurum member, matched to a student), "Çocuklarım" area, course space by enrolment | M1; the user side needs the iOS / Android apps (or the web) |
| M7 | Push notifications for aidat, yoklama, equipment | M6, push (device tokens) |
| M8 | KVKK texts (processor terms, Aydınlatma Metni), plan entitlements | lawyer; before M1 goes live |

Docs to change when building: 02, 03, 05, 06, 07, 09 (the questions above as Q64+), 12 (tables), 15/16 (endpoints), 24
(import, exports), 27 (entitlements), the web `docs/tabs` (new tabs: Öğrenciler, Aidat, Yoklama, Malzeme) and the iOS
`docs/platform-notes.md`.
