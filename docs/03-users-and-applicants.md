# 03: Users and Applicants

## Key rule: the account and the application form are different things

The person who **owns the account** is not always the person who **takes the course**.

Example: a father creates an account and applies for his 10-year-old daughter (a volleyball course, a piano course or maths lessons). The account is the father's. The application form carries the daughter's name and birth date (and, for a sports course only, her height and weight if the family wants to give them).

> **Status:** the account side is **built** (sign-up, login, email code, Google / Apple, deletion: [doc 13](13-auth.md)). The user profile endpoints (phone, home location, branch interests: [doc 17](17-api-users.md), API step 4) are **built**; the application form (API step 6) is **to be built**. The phone is **optional** on the account for now (doc 03 says "probably" required). The rules below apply to all five course types unless marked **sports only** (decided 2026-12-02, [research/course-types.md](research/course-types.md)).

## Accounts are 18+ only (decided 2026-11-28)

- Every account holder must be **18 or older**. Sign-up checks the birth date and **rejects anyone under 18**.
- The rejection message just says the person can't sign up. It does **not** suggest "ask your guardian to apply".
- Children exist in the system **only as applicants** on a form filled in by their guardian's account.

## User account

| Field | Required | Notes |
|---|---|---|
| First name | ✅ | |
| Last name | ✅ | |
| Email | ✅ | For login and notification emails |
| Phone | ✅ (probably) | |
| Birth date | ✅ | Used to enforce 18+ |
| Password / auth | ✅ | Email + password, Google or Apple sign-in. Social sign-in accounts have no password. |
| Interested branches | optional | **Decided (2026-11-28): used for notifications**, e.g. "New volleyball course opened". Multi-select from the branch list (all five types). |
| Location preference | optional | City / district. Used for searching without GPS **and for "a course near you opened" notifications**. |
| Notification preferences | | Email / push on or off |

## Saved courses ("Kaydettiklerim", decided 2026-12-05)

A user can **save a course to apply later**. It is a plain list, not an application: nothing is sent to the provider and nobody is notified.

- **Where it shows in the UI:** a separate **"Kaydettiklerim"** list in the profile menu (it is **not** part of Kurslarım, which holds the courses the user is accepted to), and a **heart** on course cards (search results, the map) and on the course page. Tapping the heart saves or removes the course.
- **Who:** every logged-in account that is itself (the list is private; an admin cannot read it). The public search stays anonymous and has no "saved" flag: the client asks for the account's saved ids and draws the hearts.
- **Limits:** at most **500** saved courses per account; a rate limit per account on saving and removing.
- **Only public courses can be saved** (published, active provider). When a saved course is unpublished, archived or its provider is hidden, it **disappears from the list** (nothing of it is shown) but the save is kept: it comes back by itself, with its original date, when the course is public again. The 500 limit counts hidden saves too.
- **Providers** see **how many** accounts saved each course (a count in the stats overview), never who.
- Deleted with the account, and with the course. Part of "download my data". No activity log entry.
- API: [doc 17](17-api-users.md) "Saved courses".

## Application form (applicant data)

Filled in fresh each time the user applies. **No saved applicant profiles** (decided 2026-11-28). Guardian fields are pre-filled from the account.

| Field | Required | Notes |
|---|---|---|
| Applicant first name | ✅ | The learner / participant / student |
| Applicant last name | ✅ | |
| Birth date | ✅ | Age is **computed from it**, never typed in |
| Gender | ✅ | Needed to match gender-specific courses (**sports only**: the other types are always mixed) |
| School grade | ✅ **Eğitim courses only** | 1.–12. sınıf or Üniversite. Must fall within the course's grade range, otherwise the application can't be submitted (decided 2026-12-03, doc 09 Q46). |
| Phone | | Applicant's phone. For a child, the guardian's phone is used. |
| Height | ⬜ **optional, on the form for SPORTS courses only** (sports only since 2026-12-02; optional since 2026-12-06, owner decision) | ⚠️ May be health data under KVKK. See doc 07. Not asked for ART, MUSIC, CRAFTS_HOBBIES or EDUCATION. Height and weight come both or neither. Never exported by providers. |
| Weight | ⬜ **optional, SPORTS courses only** (owner decision 2026-12-06) | ⚠️ same |
| Relationship to account holder | ✅ | Self / child / other (guardian) |
| **Guardian info** | ✅ **if the applicant is under 18** | First name, last name, phone, relationship (mother / father / legal guardian). Pre-filled from the account. |
| **Has support needs?** | ✅ (yes/no); **every course type**, optional outside SPORTS (2026-12-03) | Decided 2026-11-28. If **yes**, a **text box** appears for the support needs, e.g. "uses a wheelchair", "hearing aid", "needs a companion". ⚠️ Health data under KVKK: separate consent, shown only to that course's provider. See doc 07. |
| **Notes** | optional | A separate free-text field for anything else: experience, questions… |
| Health warnings acknowledged | ✅ if the course has health warnings (any type) | Checkbox "I have read the course's health warnings", shown right below them |
| Extra fields per course | ❌ | **No custom questions** (decided 2026-11-28). Anything extra goes in the **notes** field. |

### Guardian rule
- The form always takes the **applicant's** first name, last name and birth date. Age is calculated on the day of applying.
- If the applicant is **under 18**, the guardian block is **required**, and the guardian's explicit KVKK consent is collected in the same step (doc 07).
- If the applicant is 18 or over, no guardian info is asked for.

## Age and gender checks (decided 2026-11-28: hard blocks)

Enforced by the API, not only in the app:
- The applicant's age must fall within the course's age range. Otherwise the application **can't be submitted**, with a clear message ("This course is for ages 8–12"). For **Eğitim** the applicant's **school grade** must fall within the course's grade range instead (the exact check is not decided: doc 09, "Still open").
- The applicant's gender must match the course's gender, unless the course is for all genders. Only sports courses can be gender-specific, so this check only ever blocks on SPORTS courses. Otherwise it's blocked the same way.
- Search with an age (or grade) or gender filter already hides courses that don't fit.
