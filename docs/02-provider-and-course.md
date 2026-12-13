# 02: Provider and Course

A **provider** has one public page. Under it sit several **course** pages. In Turkish "kurs" can mean either one, so the two are always kept separate in this project.

```
Provider (club / school / individual / municipality)
 ├── Location(s)
 ├── Course A: Volleyball (Spor), ages 8–12, girls, Mon/Wed 17:00–18:30
 ├── Course B: Piyano (Müzik), ages 7–12, one-to-one, Sat 10:00–10:45
 ├── Course C: Matematik (Eğitim), 9.–12. sınıf, group, Tue/Thu 18:00–19:30
 └── Course D: Summer camp (Spor), mixed, 2 weeks in July
```

> These are **requirements** (what has to be captured), not a database schema (that is [12-data-model.md](12-data-model.md)).
> **Required** = enforced by the API. Everything else is optional.
> **Built:** the provider side (provider, managers, locations, service areas) in API step 2, see [doc 15](15-api-providers.md); courses in API step 3, see [doc 16](16-api-courses.md). Images (logo, course and venue photos) are built; the cover photo was removed on 2026-12-13, see [doc 25](25-api-images.md).
> **Five course types** (Spor, Sanat, Müzik, El İşi & Hobi, Eğitim): see [01-product-overview.md](01-product-overview.md) and [research/course-types.md](research/course-types.md). Fields that apply to **sports only** are marked below.

### One course per age band / time slot (decided 2026-11-28)

The same activity for a different **age band (or grade range), gender, time slot, price or fee** is a **separate course**. A "course + groups" model was considered and dropped: groups would end up carrying almost every course field (schedule, price, fees…), so a separate entity adds complexity for little gain.

To avoid retyping, the provider UI offers **"Duplicate course"**: copy an existing course, then change the age range, schedule and so on. (Suggestion.)

---

## Provider

| Field | Required | Notes |
|---|---|---|
| Name | ✅ | |
| Provider type | ✅ | **Club / school / individual instructor or teacher / municipality (*belediye*) or public centre** (`CLUB`, `SCHOOL`, `INDIVIDUAL`, `MUNICIPALITY`). "School" (`SCHOOL`) covers sports schools **and** music and art schools, course centres and *dershane*s (decided 2026-12-02: one type, not a new one per kind). The type decides some validation rules (see "Rules per provider type"). Built, doc 15. |
| Description / about | | Free text |
| Logo | optional | One logo, uploaded through the API after sign-up (PNG keeps transparency). Not enforced ([doc 25](25-api-images.md)). There is **no cover photo** (removed 2026-12-13, owner decision: it was never shown) |
| Photos | optional | **Up to 8 photos per course** and **up to 8 photos per venue**, in an order the provider sets (built 2026-12-05, [doc 25](25-api-images.md)). Venue photos are public only when the venue shows its exact address. No profile photos of users or children |
| Branches offered | | Can be several. Could also be derived from its courses (not exposed yet, doc 16). |
| Primary location | depends on type | Required for clubs, schools and municipalities. Optional for individuals. |
| Other locations | | A provider can have **several locations / venues** |
| Service area | depends on type | **Required for individuals without a venue:** city + one or more districts, so they still appear in location search (decided 2026-11-28) |
| Phone | ⚠️ **phone OR email required** | At least one has to be given. Both are allowed. |
| Email | ⚠️ **phone OR email required** | |
| Website | | |
| Social media links | | (suggestion) |
| Founders / key people | | Names and contact details, **optional**, only if they want to share them |
| General working hours | | **Structured since 2026-12-07 (V32):** one entry for each of the 7 days (open or closed, one time range: opens at, closes at) and one flag for public holidays (open or closed), plus an optional free note ("Ek not", `workingHoursText`, e.g. "Arife günleri 13:00'e kadar"). Separate from each course's own schedule. |
| Age range served | | General range for the provider, e.g. 6–18, or 18–90 for a PT. Each course has its own range (or grade range for *Eğitim*) as well. |
| Activities organised | | Free text or a list: camps, tournaments, concerts, exhibitions, trips… |
| Number of active students | | Self-reported number ("120 active athletes / students"). Stored as `activeAthleteCount` in the API (a name from the sports-only time). |
| Works with people with disabilities | optional | See "Disability and accessibility" below |

**Contact is always the provider's** (decided 2026-11-28). Courses don't have their own contact details. The course page shows the provider's phone / email.

### Managers and permissions (decided 2026-11-28)

A provider can have several managers, with **two levels** (confirmed 2026-11-28; built in API step 2, [doc 15](15-api-providers.md)):
- **Owner:** can edit **everything**: the provider page, locations, all courses, managers (add / remove / change level), and delete the provider.
- **Staff:** can **add, edit and delete courses**, and work with those courses' applications, course spaces and chats. Staff can't edit the provider page or locations, manage managers, or delete the provider.

### Disability and accessibility (provider level)

A **focus area** of the product: families of children with disabilities have an even harder time finding suitable courses. Everything at provider level is **optional**, but the UI should encourage filling it in.

| Field | Notes |
|---|---|
| Works with people with disabilities | Yes / no |
| Approach | **Inclusive**, **disability-specific**, or **both** (a provider can run both kinds of course) |
| Disability types supported | Multi-select from the fixed list (see "Disability types") |
| Staff experience | Free text, e.g. "Two coaches trained in adapted physical activity" |
| Notes | Free text |

### Rules per provider type (decided 2026-11-28)

Kept as a small, explicit **rule set per type**, so adding a type later only means adding a column.

| Rule | Club | School (sports, music, art, course centre, *dershane*) | Municipality / public | Individual |
|---|---|---|---|---|
| Primary location (venue address) | ✅ required | ✅ required | ✅ required | optional |
| "Where it happens" options without an address | | | | ✅ allowed: **at the client's home / chosen place**, **outdoors (park, beach…)**, **online**, **to be agreed** |
| Service area (city + districts) | | | | ✅ required if no venue address |
| Phone or email (at least one) | ✅ | ✅ | ✅ | ✅ |
| Founders / key people | optional | optional | n/a | n/a (the provider *is* the person) |
| Active student count | optional | optional | optional | optional |

Built in API step 2 (including the "where it happens" modes per provider type in doc 16). Founders / key people are accepted only for `CLUB` and `SCHOOL` ([doc 15](15-api-providers.md)).

---

## Location

A provider can have several. Each course takes place at one of them (or, for individuals, at one of the "no address" options).

| Field | Required | Notes |
|---|---|---|
| Name / label | | e.g. "Kadıköy branch", "X Sports Hall", "Y Music School" |
| Address | ✅ | |
| City / district | ✅ | Needed for search without GPS |
| Coordinates (lat/lng) | ✅ to show the exact address | **Never typed by the provider**: suggested from the address (OpenStreetMap Nominatim, through our server) and dragged on a map. Without them only the ilçe centre is stored (`has_coordinates` false). See "Venue form flow" below |
| Is primary | | One location can be marked primary |
| **Accessibility features** | ✅ **answering is required** | See "Venue accessibility" below |
| **Nearby public transport** | | e.g. "M4 Kozyatağı (350 m) · 500T bus (120 m) · Vapur Kadıköy pier (800 m)", with a wheelchair flag per stop where known. Suggested by the client from map data around the pin (web: OpenFreeMap tiles, iOS: MapKit; the API has no Overpass lookup since 2026-12-12; city transit feeds later), then ticked and kept by the provider. See [research/public-transport-data.md](research/public-transport-data.md). Approved for the first release. **Built:** locations, accessibility answers and manual transit stops (doc 15). **Suggestions are made by the clients (doc 15)**: only what the provider ticks is saved. |


### Venue form flow (decided 2026-12-05, `feature/venue-location`, docs 15 and 18)

Providers never type coordinates or look up transit stops by hand.

1. **Type the address** (`addressLine`) and pick il, ilçe and mahalle (mandatory).
2. **Suggested pin:** the UI calls `POST /providers/{id}/locations/geocode` (address text + mahalle) and shows the first candidate as a pin on a map (OpenStreetMap data, "© OpenStreetMap contributors" shown). Up to 5 candidates, only inside the chosen il. Nothing is saved yet. If the search finds nothing or is unavailable (502 / 503), the map is centred on the ilçe and the provider places the pin by hand.
3. **Drag to correct:** the provider drags the pin to the real entrance. The final latitude and longitude are sent with the normal location create or update (`has_coordinates` becomes true).
4. **"Show exact address" needs a pin.** The switch can only be saved on when the venue has coordinates (400 `COORDINATES_REQUIRED` otherwise, 400 `COORDINATES_OUTSIDE_DISTRICT` if the pin is more than 60 km from the ilçe). Only venues that show the exact address are on the public map.
5. **Suggested stops:** once the venue has a pin, the client reads nearby stops from map data (web: OpenFreeMap tiles in the browser; iOS: MapKit) and lists them, nearest first. The API is not called for this.
6. **Tick to keep:** the provider ticks the stops to keep; each one is saved through the add-transit-stop route with `source = OSM` (confirmed by the provider). Nothing is saved automatically; the public course page shows saved stops only. On the public course page and the provider page the saved stops are shown only for venues that show their exact address (a hidden venue shows no stops, they would reveal its place); the point of a pin is shown only for a real pin.

Old venues that show their address but have no pin keep working but are not on the map until their next update brings coordinates.

### Venue accessibility (decided 2026-11-28)

**Having** a feature is not required. **Answering** about every feature is required, so families never see "unknown". This applies to every physical location. It doesn't apply to "at your home / outdoors / online / to be agreed".

| Question (each: **Yes / No**, required) | Notes |
|---|---|
| Step-free entrance / wheelchair access | Ramp or level entrance |
| Lift (or "everything on one floor") | Training area reachable without stairs |
| Accessible toilet | |
| Accessible changing room / shower | |
| Accessible parking | Reserved spaces near the entrance |
| Other accessibility measures | Optional free text, e.g. "tactile paths", "hearing loop", "quiet room" |

The list can grow. Each new item follows the same rule: answering is required, having it is not.

---

## Branches

- **The hierarchy is type → category → branch → sub-branch** (e.g. Spor → Dövüş Sporları → Eskrim → Kılıç; Müzik → Batı Çalgıları → Gitar → Klasik Gitar; Eğitim → Yabancı Dil → İngilizce). The list is seeded (22 categories, 152 branches, 116 sub-branches, 83 search aliases) and served read-only: see [research/course-types.md](research/course-types.md), [research/branch-list.md](research/branch-list.md) and [doc 14](14-api-reference-data.md).
- **Mainly a fixed list** managed by us (branch → sub-branches, e.g. Fencing → sabre, foil, épée), so filtering stays reliable. **Exceptions (decided 2026-11-28):** if a branch is missing, the provider picks **"Other"** and **types the branch name by hand**. It's used straight away (no approval, consistent with no moderation). Hand-entered branches are found by **text search**. The admin can later add a frequently used one to the fixed list.
- **Para sports use a "para / adapted" flag** on the course, not separate branches (decided 2026-11-28). Wheelchair basketball = branch *Basketball* + para flag. This keeps the branch list short and lets search show "Basketball" courses with or without para. **Sports only:** the flag is always false for the other four types (doc 16).

## Disability types

A fixed list (**enum**), fine-tuned later (decided 2026-11-28). Draft:
- Physical / mobility (incl. wheelchair users)
- Visual
- Hearing
- Intellectual
- Autism spectrum
- Other (free text)

---

## Course

One concrete offering (see "One course per age band" above). Built in API step 3: every field below is in [doc 16](16-api-courses.md) with its rules and error codes.

### Basic info

| Field | Required | Notes |
|---|---|---|
| Name / title | ✅ | |
| Course type | ✅ | `SPORTS`, `ART`, `MUSIC`, `CRAFTS_HOBBIES`, `EDUCATION`. Must equal the type of the branch's category (a course with a typed-in branch still has a type, so it can be filtered). |
| Lesson format | ✅ | `ONE_TO_ONE` (*birebir*, "özel ders") or `GROUP` (*grup*). All types. |
| Description | | |
| Branch | ✅ | From the branch list, or "Other" typed by hand |
| Sub-branch(es) | | Can be several |
| Para / adapted sport | **sports only** (yes/no) | The para flag. Yes e.g. for wheelchair basketball, sitting volleyball, goalball. Always no for the other types. |
| Location | ✅ | One of the provider's locations, or a "no address" option (individuals) |
| Number of instructors / teachers | | |
| Instructor names | | (suggestion) |

### Audience

| Field | Required | Notes |
|---|---|---|
| Gender | ✅ | All / male / female. Many sports have separate leagues by gender. **Only sports** can use male / female; the other four types are always "all" (decided 2026-12-02). |
| Age range | ✅ for every type except Eğitim | **Min and max**, e.g. 8–12 and 13–17. The max can be left open ("18+"). Age bands matter: an 8-year-old and a 15-year-old can't train at the same level, and many branches have age-based leagues. |
| Grade range | ✅ for Eğitim (instead of age) | **1.–12. sınıf, university, or "all levels"**, given as a range (e.g. 9.–12. sınıf). In the API: 1–12 = school grade, 13 = university, or `allGradeLevels` (decided 2026-12-02, [research/course-types.md](research/course-types.md); built, doc 16). Age and grade are never both given. |
| Level | | (suggestion) beginner / intermediate / advanced |
| Tryout / selection required | ✅ **sports only** | Yes / no. For the other types it is always no. Tryout courses show a "Tryouts required" badge and use the `TRYOUT_PENDING` status (doc 05). **Tryout details (date, time, place) are entered per application**, not on the course, and only the applicant sees them while waiting for the tryout. |
| Free trial session | | Yes / no (decided 2026-11-28), all types. Shows a "Free trial" badge. Especially helpful for families of children with disabilities who want to visit first. |

### Disability, health and suitability

| Field | Required | Notes |
|---|---|---|
| **Disability approach** | ✅ **pick one of 3** | **Standard** (not adapted) / **Inclusive** (mixed groups) / **Disability-specific** (only for learners with disabilities). Required on every course today, also for the non-sport types (not decided for *Eğitim*: see doc 09, "Still open"). |
| Disability types supported | ✅ **if Inclusive or Disability-specific** | **Multiple choice** from the disability types list. At least one. |
| Adaptations / equipment | | Free text, e.g. "Sports wheelchairs available", "Sign language instructor" |
| Companion allowed | | Can a parent or carer attend the sessions? |
| **Health warnings / exclusions** | optional, **shown prominently** | e.g. "Not suitable for people with heart conditions". **Optional for every type**, filled by the provider (decided 2026-12-02). Shown on the course page **and on the application form**. |
| Health report required | **sports only** | Yes / no. **Information only:** Kursbul never asks for, uploads or stores the report. The provider and the family handle it outside the app. Sports only (owner decision "to confirm" in [research/course-types.md](research/course-types.md); the API already enforces it). Always no for the other types. |

Health warnings are **informational**. Kursbul doesn't verify them or check the applicant's health.

### Time and schedule

| Field | Required | Notes |
|---|---|---|
| Period type | ✅ | All year / seasonal (e.g. summer) / fixed duration (e.g. 2 weeks) |
| Start / end dates | | Needed for seasonal and fixed-duration courses |
| Weekly schedule | ✅ | **Schedule table**: day of week + start time + end time, one row per session (lesson) |
| Sessions per week | | Derived from the schedule |
| Hours per week | | Derived from the schedule |

The provider's working hours and the course's hours are **separate**.

### Price

| Field | Required | Notes |
|---|---|---|
| Free? | ✅ | |
| Amount | if not free | |
| Currency | | Default TRY |
| Billing period | if not free | One-time / per month / per term / per year / per session |
| Price notes | | e.g. "Sibling discount" |
| Discount (İndirim) | | **Built (owner decision 2026-12-06, V26):** the kurum may set a discount on the course price, **percent or amount**, with an optional end date. Shown on the course page and search cards as the old price struck through and the new price; users can search "İndirimli kurslar" (`discounted=true`). Display only: Kursbul takes no payment. Not the sponsor deals of doc 28. Fields and errors: doc 16 |

### Equipment (all required)

| Question | Required | Answers |
|---|---|---|
| Is equipment needed? | ✅ | **No extra equipment needed** / **Yes** |
| If yes, how is it provided? | ✅ if yes | **Provided by the course** / **Participant must buy it** / **Participant can rent it** (more than one allowed). For non-sport types this covers materials, instruments and books. |
| What equipment | ✅ if buy or rent | e.g. "Fencing mask, glove, foil", "own guitar", "paints and canvas" |
| Approx. cost to buy / rent | optional | e.g. "≈ ₺3,000 to buy" |

### Other fees

| Question | Required | Answers |
|---|---|---|
| Are there fees besides the course price? | ✅ | **No** / **Yes** |
| If yes, list them | ✅ if yes | **Names only, no amounts.** e.g. registration, licence (*lisans*), insurance, uniform / kit, exam / belt fees, tournament / travel fees, materials, books |

The course page shows the price and, under it, "Other fees: registration, licence, insurance".

### Capacity and applications (decided 2026-11-28)

We can't know every enrolment (many students join outside the app), so **places are not counted automatically**.

| Field | Required | Notes |
|---|---|---|
| Capacity | | Total places, shown as **"Capacity: 20"**. No "remaining" number is shown. |
| Accepting applications | ✅ | On / off, set **by hand by the provider**. When the course is full (or the season has started), the provider switches it off and the page shows **"No longer accepting applications"**. Built (doc 16). |

### Course lifecycle (built, doc 16)

A course is a `DRAFT` when created, then `PUBLISHED`, and finally `ARCHIVED`. There is **no approval step** (decided 2026-11-28): the provider publishes straight away, as long as its page is complete (a venue or a service area, doc 15). "Duplicate course" is built. A course with applications can't be deleted, only archived.

### Reviews and ratings (decided 2026-11-28, **postponed 2026-12-03**)

> **Postponed (owner, 2026-12-03):** no reviews in the first version. Being accepted doesn't prove someone attended. When reviews come back, the draft rule is: only users who stayed **accepted for at least 30 days** (or 60, to decide) can review, including those who left afterwards; not users removed within that time. To make this possible, applications store `accepted_at` from API step 8 on. See doc 09 Q63.

**To be built** (API step 8). Written for sports, and nothing in it is sport-specific, so it applies to every type for now. Whether it fits one-to-one lessons the same way is open (doc 09).

Users are asked for reviews.
- **Who can review:** only users whose application to the course was **accepted** (or who left the course afterwards). This stops fake reviews.
- **When:** the app asks after some time in the course (e.g. 1 month after acceptance) and when a user leaves the course.
- **What:** 1–5 stars plus an optional comment. One review per user per course, which they can edit later.
- Shown on the course page and as an average on the provider page.
- **The provider can reply** publicly, once per review (suggestion).
- **Report:** a provider or user can report a review to the admin. There's no approval step before reviews appear, consistent with no moderation for listings.
- KVKK: the reviewer's display name is shown as first name + initial (e.g. "Ayşe K.").

### Course page

- Shows all of the above.
- Has an **Apply** button (disabled when not accepting applications). See doc 05.
- Has **Contact** buttons with the provider's phone / email.
- Links back to the provider page.

---

## Field placement summary

| Information | Provider | Course |
|---|---|---|
| Name, description | ✅ | ✅ |
| Contact (phone/email) | ✅ required (one of them) | (always the provider's) |
| Website, social links | ✅ | |
| Founders / key people | ✅ | |
| Managers (owner / staff) | ✅ | |
| Locations, venue accessibility, transport | ✅ (list) | ✅ (picks one) |
| Service area (individuals without a venue) | ✅ | |
| Branches | ✅ (overall) | ✅ (type + branch + sub-branches; para flag for sports) |
| Lesson format (one-to-one / group) | | ✅ |
| Age range | ✅ (general) | ✅ (specific, required; Eğitim uses a grade range instead) |
| Hours | ✅ working hours | ✅ weekly schedule table |
| Gender | | ✅ (sports only; other types always "all") |
| Price, equipment, other fees | | ✅ |
| Capacity, accepting applications | | ✅ |
| Period (summer / 2 weeks / all year) | | ✅ |
| Tryout required (sports only), free trial | | ✅ |
| Instructor count | | ✅ |
| Disability approach + types | ✅ (general, optional) | ✅ (**required**) |
| Health warnings (all types), health report required (sports only) | | ✅ |
| Activities organised, active student count | ✅ | |
