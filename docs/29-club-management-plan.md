# 29: Club management (plan; M1, M3, M4, M6 API parts built)

> **Status: M1 (students and enrolments) built 2026-12-07, see [doc 30](30-api-students.md); M4 (Aidat takibi, API part) built 2026-12-07, see [doc 33](33-api-dues.md); M3 (Yoklama, API part) built 2026-12-07, see [doc 32](32-api-attendance.md); M5 + M2 (Malzeme takibi and the Excel / CSV upload, API part) built 2026-12-08, see [doc 34](34-api-equipment.md); M6 (course join codes, API part) built 2026-12-07, see [doc 31](31-api-course-joins.md); the other steps are plans (2026-12-07). All open questions answered (Q-A to Q-S, Q-D on 2026-12-08; section 10). Nothing open. PRO plan features (section 9).** A new requirement from outside the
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
| Birth date | ✅ (full date, Q-A) | Age is computed. Needed for age bands and the 18 rule. |
| Gender | sports only, as on the application | |
| School grade | Eğitim only | |
| **Applied through the app** (`appliedViaApp`) | set by the system | `true`: created from an accepted application (keeps a link to it). `false`: added by the kurum. **Cannot be changed by hand.** |
| Veli first / last name, phone, email, relationship | ✅ if under 18 (phone **or** email) | For an app student: copied from the application. |
| Student's own phone / email | optional, 18+ only | |
| Notes | optional | Free text for the kurum. **No health data** here (Q-F). |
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
- **Capacity**: added students count against the course capacity like accepted applications (Q-B).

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

### 4.1 Model (owner decisions 2026-12-07, Q-C, Q-H, Q-K)

**No difficult logic: a period is "paid" when the kurum records a payment for it. Nothing else.** Kursbul creates no
records by itself (not on acceptance, not at the start of a month, Q-K), computes no debts, no partial payments, no
pro-rata.

- **The period follows the course's billing period** (doc 02 "Price") and is said in words: **aylık** (one period per
  month, e.g. "Ekim 2026"), **yıllık** (per year), **dönemlik** (per term), **ders başı** (per lesson: the period is the
  lesson date), **tek seferlik** (once). Free courses have no aidat.
- **Start period per student:** on the enrolment the kurum may set the **first aidat period** (e.g. joined in the middle of
  September, first aidat October). Default: the period of the enrolment start date. Used only to list "not recorded yet".
- **`dues_payment`** (one per student, course and period): student, course, **period**, **amount**, **`differentAmountEntered`**
  flag, paid on (date, default today), note (optional), recorded by, recorded at.
  - The amount field is **pre-filled with the student's aidat amount** (Q-R, decided 2026-12-07): the enrolment's
    **personal price** if the kurum set one, otherwise the course's **regular price** (no İndirim). The kurum can choose
    **"Farklı tutar gir"** and type another value (decimal, e.g. 1250.50). When a value other than the pre-filled one is
    saved, `differentAmountEntered = true`.
- **Personal price** (Q-R): an optional decimal on the enrolment, `personalAmount` (null = follow the course price).
  For a sibling discount, a scholarship, or an İndirim the student keeps. Set and removed by the kurum (owner and staff)
  on the student's page. When a student is added by hand or a join is accepted while the course has an active İndirim,
  the form offers **"İndirimli fiyat bu öğrenciye kalsın"** (unticked by default), which stores the discounted price as
  the personal price. A course price change changes the pre-fill for everyone without a personal price; an İndirim never
  changes the pre-fill for students already in the course. Changes to the personal price go to the activity log.
- **Not recorded** = an enrolled student, from their start period on, with no payment for the period. That is the
  "ödenmedi" list; it is computed, never stored.
- **Who:** kurum yöneticisi **and** kurum çalışanı can record and correct (Q-H).

### 4.2 Screens

- **Aidat** tab per course and an **Aidat** page over all courses: period picker (month, year, term or lesson date, as the
  course's billing period says), students with "Ödendi (tutar, tarih)" or "Kaydı yok", a quick **Ödendi** button per row
  (amount pre-filled, "Farklı tutar gir" opens the field), **bulk** "seçilenler ödedi" with the course amount, filter
  "kaydı olmayanlar".
- Student page: period-by-period history.
- **Reports**: who has no record for a period, totals per period, export to Excel (doc 24 style, formula-injection safe).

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

- **`attendance_session`** (one yoklama): course, **date and time** (picked by the kurum, kept to the second), created
  by, created at. **Unique per course and date-time**, so two lessons on the same day are two yoklamas (Q-Q).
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

1. **Yoklama oluştur** → **pick the date and time** (now by default; the course's lesson days and times are suggested).
2. The course's students are listed. The kurum **ticks the students who came** and leaves the missing ones unticked.
   Unticked = absent.
3. For an absent student a **note** can be written (optional).
4. **Kaydet.** Afterwards the yoklama can be opened and corrected (logged, doc 11).
- Works well on a phone too (the coach takes it on the field): the main use of the kurum side of the iOS / Android app.
- The Yoklama tab lists past yoklamas by date with "Gelen x · Gelmeyen y".

### 5.3 Excel export

> Built 2026-12-07 ([doc 32](32-api-attendance.md)): columns Tarih, Saat, Öğrenci, Durum, Not.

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
> **Q-D decided 2026-12-08:** the upload accepts **`.xlsx` and `.csv`** with the same columns; a row
> whose Malzeme tipi already exists is pre-set to **add its Adet to the stock** (the kurum can switch the row to skip).

1. **Download the template** (`.xlsx`, also `.csv`) from the Malzeme page. Row 1 = the column headings (Turkish, or
   English in the English template), row 2 = an example row, a second sheet "Açıklama" explaining the columns.
2. The upload page shows the **column list before upload**:

| Sütun | Zorunlu | Biçim | Örnek |
|---|---|---|---|
| Malzeme tipi | ✅ | metin, en çok 100 karakter | Antrenman çantası |
| Adet | ✅ | tam sayı, 0 veya üstü | 50 |
| Not | | metin | Siyah, logolu |

3. **Upload → check → preview.** The API reads the file and answers row by row: ✅ ready (new type), ⚠️ the type already
   exists (pre-set to **add to its quantity**, e.g. 50 + 20 = 70; the kurum can switch it to skip; types match only
   when the name is the same, ignoring upper and lower case only, Turkish-aware: "Çanta" = "çanta", "İp" = "ip";
   spaces at the start and end of a cell are dropped, nothing else is changed, so "Antrenman çantası" and "Antrenman
   çantaları" are two types), ❌ error with the reason ("Satır 7: adet bir sayı değil"). Nothing is
   saved yet.
4. **Confirm with a summary** (owner decision 2026-12-08). Before anything is saved, the page states in plain words
   what will happen, then asks:

   ```
   Dosyada 12 satır bulundu.

   3 yeni malzeme tipi eklenecek:
     Antrenman çantası (50), Kaval çorap (100), Su matarası (40)
   2 malzemenin adedi artacak:
     Forma: 30 → 50
     Top: 12 → 20
   1 satır atlanacak (siz atladınız): Krampon
   1 satırda hata var, içe aktarılmayacak:
     Satır 7: Adet bir sayı değil.

   Bu değişiklikleri onaylıyor musunuz?
   [Evet, içe aktar]   [Hayır, vazgeç]

   Malzemeleri elle girmeyi mi tercih edersiniz? Elle ekleyin
   ```

   - **Evet, içe aktar** saves all ready rows in one transaction (each new type or added quantity is a stock change with
     the reason "Excel'den yüklendi", section 8) and shows the same summary as done ("3 malzeme tipi eklendi, 2 malzemenin
     adedi artırıldı").
   - **Hayır, vazgeç** saves nothing and goes back to the upload page.
   - **Elle ekleyin** is a link to the hand-entry form ("Malzeme ekle"). It is shown on the upload page and on this
     summary, so a kurum that prefers typing never has to use a file.
   - Rows with errors never block the others; the summary lists them so the kurum can fix the file and upload it again.
     If every row has an error, there is no "Evet" button, only the error list, "Dosyayı düzeltip yeniden yükleyin" and the
     hand-entry link.
   - The summary is computed from the stock at the moment of the check. If the stock changed before "Evet" (someone
     gave out or added equipment meanwhile), the API recalculates and asks again rather than saving numbers the kurum
     did not see.
- **Hand entry** (owner decision 2026-12-08), two cases with the same fields and checks:
  1. **Malzeme ekle** (new type): Malzeme tipi, Adet, Not. If the typed name already exists (same matching as the upload),
     the form says "Bu malzeme zaten var (Forma, 30 adet). Adedini artırmak ister misiniz?" and switches to case 2
     instead of creating a second type.
  2. **Adet artır** (existing type): on each row of the Malzeme list. The form shows the current count and asks how many
     to add: "Forma: 30 adet. Kaç adet eklensin? [20] → Yeni toplam: 50". Optional note; saved as a stock change with the
     reason "Satın alındı" (section 8.1), so the history explains every increase.
- **Limits:** e.g. 500 rows and 1 MB per file, a rate limit per kurum.
- **Security (new attack surface):** parsing uploaded `.xlsx` with Apache POI (already a dependency, doc 24, but only for
  writing): streaming reader, POI's zip-bomb limits (`ZipSecureFile`), no formulas evaluated (cached values only), no
  external links, a size cap before parsing, files never stored (parsed in memory, then dropped). `.csv` needs no
  library. OSV check again before building. No personal data in this file, which keeps the risk lower.

## 7. Notifying the veli and bringing added students into the app

### 7.1 What would be sent

| Event | To | Channel |
|---|---|---|
| Aidat recorded as paid | the student's linked account | push, in-app |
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

**How the code reaches the veli is the kurum's business** (Q-E, decided 2026-12-07): Kursbul sends no invitations by
email or SMS. The kurum hands the code out (WhatsApp group, printed note, in the lesson). Notifications (7.1) go only to
linked accounts, through the app.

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
- **Every give-out says whether it comes back** (Q-G, decided 2026-12-07): **"Geri alınacak"** (a loan: available goes
  down, comes back up on return) or **"Geri alınmayacak"** (given for good, e.g. a jersey the student keeps: the total
  goes down with an automatic adjustment).

### 8.2 Screens

```
Malzeme                                                    [Malzeme ekle] [Excel'den yükle]
──────────────────────────────────────────────────────────────────────────────────────────
Malzeme tipi            Toplam   Öğrencilerde   Depoda
Antrenman çantası          50          32          18      [Ver] [Geri al] [Adet artır]
Krampon 38 numara          12           4           8      [Ver] [Geri al] [Adet artır]
──────────────────────────────────────────────────────────────────────────────────────────
```

- **Adet artır**: add to an existing type by hand (section 6 "Hand entry", case 2), e.g. new bags bought: 50 → 70.

- **Ver** (give): pick one or more students (or a whole course) and the quantity each. Recorded as "verildi: Ece Yılmaz,
  1 adet, 7 Aralık 2026".
- **Geri al** (take back): from the item or from the student's page, with the condition.
- The student's page lists what the student holds now and before.
- Reports: who holds what, overdue returns, lost / damaged in a period. Export to Excel.

## 9. Cross-cutting

- **Permissions** (doc 15 roles, decided 2026-12-07): kurum yöneticisi (OWNER) and kurum çalışanı (STAFF) both manage
  students, take yoklama, record aidat (Q-H) and give out equipment.
- **Membership plan (owner decision 2026-12-07): PRO only.** Öğrenci listesi, Aidat takibi, Yoklama and Malzeme takibi are **PRO** features (and so open in `FREE_PERIOD`, which has the PRO entitlements, doc 27). New entitlements in doc 27, e.g. `STUDENT_MANAGEMENT`, `DUES`, `ATTENDANCE`, `EQUIPMENT`, on for PRO and off for STARTER; PRO has **no**
  `MAX_STUDENTS` limit (Q-I). After a downgrade to STARTER the records stay readable (doc 27 "what exists stays"); only new entries are blocked (Q-I).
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
| Q-A | ✅ **Decided 2026-12-07:** full birth date required | – |
| Q-B | ✅ **Decided 2026-12-07:** hand-entered and code-joined students count toward course capacity | – |
| Q-C | ✅ **Decided 2026-12-07:** period follows the course billing period (aylık / yıllık / dönemlik / ders başı / tek seferlik); "paid" only when recorded; optional first aidat period per student; amount pre-filled with the course amount, "Farklı tutar gir" (decimal) sets `differentAmountEntered` (section 4.1) | – |
| Q-D | ✅ **Decided 2026-12-08:** the Malzeme upload accepts `.xlsx` and `.csv` (same template and columns); an existing Malzeme tipi is pre-set to add the Adet to the stock, the kurum can switch the row to skip (section 6) | – |
| Q-E | ✅ **Decided 2026-12-07:** giving the code to the veli is the kurum's job; Kursbul sends no email or SMS invitations; notifications only to linked accounts | – |
| Q-F | ✅ **Decided 2026-12-07:** no health information on students | – |
| Q-G | ✅ **Decided 2026-12-07:** each give-out is "Geri alınacak" or "Geri alınmayacak" | – |
| Q-H | ✅ **Decided 2026-12-07:** kurum yöneticisi and kurum çalışanı both record aidat | – |
| Q-I | ✅ **Decided 2026-12-07:** PRO only; no student limit; after a downgrade to STARTER the records stay readable, new entries are blocked | – |
| Q-J | ✅ 2026-12-07: no deadline given | – |
| Q-K | ✅ **Decided 2026-12-07:** no automatic aidat records; a payment exists only when the kurum enters it (an accepted student may not have paid yet) | – |
| Q-L | ✅ **Decided 2026-12-07:** `appliedViaApp` is `true` **only** for a student who came from an accepted application. A student added by hand or Excel, or created by accepting a join request, is `false`, also after the veli installs the app and joins with the code. | – |
| Q-M | ✅ **Decided 2026-12-07:** no request screen; in Kurslarım "Kodla kursa katıl", the course shows "Onay bekleniyor" until accepted; unanswered joins expire (30 days suggested); **codes have an end date** set by the kurum | – |
| Q-N | ✅ **Decided 2026-12-07:** one student is linked to **one** account only | – |
| Q-O | ✅ **Decided 2026-12-07:** one code per course | – |
| Q-P | ✅ **Decided 2026-12-07:** no Excel upload for students. Students join with the course code; **the kurum is responsible for getting every veli into the app** (Kursbul cannot do it for them). Hand entry stays for single cases. | – |
| Q-Q | ✅ **Decided 2026-12-07:** yes; the yoklama has a date **and time** (kept to the second), unique per course | – |
| Q-R | ✅ **Decided 2026-12-07:** the aidat pre-fill is the student's **personal price** if set, otherwise the course's **regular price** (option C of three; rejected: A "always the course's current price, İndirim included" and B "a price fixed per student at joining"). The kurum may set a personal price per enrolment (sibling discount, scholarship, or "İndirimli fiyat bu öğrenciye kalsın" when a student joins during an İndirim). An İndirim is a sign-up offer: it does not lower aidat for students already in the course. A course price change applies to everyone without a personal price (section 4.1) | – |
| Q-S | ✅ **Decided 2026-12-07:** a course has **one** way of paying, its billing period (aylık, yıllık, dönemlik, ders başı, tek seferlik). No "monthly or all upfront" choice per student. A veli who pays several months at once is recorded as paid for each of those periods (suggestion for M4: "Birden fazla dönemi ödendi say" picks the periods and records them in one step, with a note such as "peşin ödendi") | – |


## 11. Suggested order (after the answers)

Each step = API (migration, endpoints, tests, doc) then web panel, as before. Today's plan continues first (UI 4 check,
then UI 5–7); these fit **after UI 7 (applications)** because app students come from accepted applications.

| Step | What | Depends on |
|---|---|---|
| M1 | ✅ **Built 2026-12-07** ([doc 30](30-api-students.md), V29): student + enrolment model; app students from acceptance; the student list; hand entry | UI 7 |
| M2 | ✅ **API part built 2026-12-08** ([doc 34](34-api-equipment.md), V34; the screens are not): Malzeme listesi Excel / CSV import: template (xlsx with sheet Açıklama, csv, Turkish or English), check (saves nothing, per row NEW / EXISTS / ERROR, summary, check token, duplicate names merged), confirm (one transaction, 409 `EQUIPMENT_STOCK_CHANGED` with a fresh summary when the stock moved), 1 MB, 500 rows, SAX reading, per-kurum rate limit | M5 |
| M3 | ✅ **API part built 2026-12-07** ([doc 32](32-api-attendance.md), V31; the screens are not): Yoklama (create by date and time, tick who came, notes for absents, corrections, delete, Excel export by date range, entitlement `ATTENDANCE`). Not built: the veli side, a provider-wide export | M1 |
| M4 | ✅ **API part built 2026-12-07** ([doc 33](33-api-dues.md), V33; the screens are not): Aidat takibi (records per billing period, personal amount, keepDiscountedPrice, bulk "seçilenler ödedi", several periods, correct and cancel, history, totals, Excel export, entitlement `DUES`). Not built: the veli side, push | M1 |
| M5 | ✅ **API part built 2026-12-08** ([doc 34](34-api-equipment.md), V34; the screens are not): Malzeme takibi (types matched by a Turkish lower-case key, quantities, increase, adjustments with reasons, give out to students and to a whole course, returnable or not (Q-G), partial and lost returns, history, overdue list, a student's equipment, Excel export, entitlement `EQUIPMENT`) | M1 |
| M6 | ✅ **API part built 2026-12-07** ([doc 31](31-api-course-joins.md), V30; the "Çocuklarım" screens and the apps / web are not). Course join codes, pending joins (accepted by a kurum member, matched to a student), "Çocuklarım" area, course space by enrolment | M1; the user side needs the iOS / Android apps (or the web) |
| M7 | Push notifications for aidat, yoklama, equipment | M6, push (device tokens) |
| M8 | KVKK texts (processor terms, Aydınlatma Metni), plan entitlements | lawyer; before M1 goes live |

Docs to change when building: 02, 03, 05, 06, 07, 09 (the questions above as Q64+), 12 (tables), 15/16 (endpoints), 24
(import, exports), 27 (entitlements), the web `docs/tabs` (new tabs: Öğrenciler, Aidat, Yoklama, Malzeme) and the iOS
`docs/platform-notes.md`.
