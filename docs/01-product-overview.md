# 01: Product Overview

## What Kursbul is

**Kursbul** is a platform where families and students find and apply to courses, and where providers publish their courses and manage the applications. No payments or bookings happen in the app (see "Out of scope"). It started as a sports-only idea and now covers **five course types** (decided 2026-12-02, details in [research/course-types.md](research/course-types.md)):

| Enum `CourseType` | Turkish | Examples |
|---|---|---|
| `SPORTS` | Spor | volleyball, fencing, swimming, para sports |
| `ART` | Sanat | resim, seramik, hat, ebru, tiyatro, fotoğrafçılık |
| `MUSIC` | Müzik | piyano, gitar, bağlama, şan, koro |
| `CRAFTS_HOBBIES` | El İşi & Hobi | örgü, dikiş, makrome, takı tasarımı, yemek ve pastacılık |
| `EDUCATION` | Eğitim | school lessons (matematik, fen…), exam prep (YKS, LGS, KPSS), languages, computing (kodlama, robotik) |

**Hierarchy:** type → category → branch → sub-branch (e.g. Spor → Dövüş Sporları → Eskrim → Kılıç). Built as reference data, see [doc 14](14-api-reference-data.md).

**Lesson format** (every type): `ONE_TO_ONE` (*birebir*, "özel ders") or `GROUP` (*grup*). A course has exactly one of them.

Some rules differ by type. **Height / weight, tryouts, gender groups, the para flag and the health report are for sports only.** *Eğitim* courses give a **grade range** (1.–12. sınıf, university, all levels) instead of an age range. The full table is in [research/course-types.md](research/course-types.md) ("Rules for the non-sport types", decided 2026-12-02) and is repeated where it matters in docs 02, 03, 04 and 05. Built in API step 3, see [doc 16](16-api-courses.md).

## Problem

Families and students who want to start a course (a sport, an instrument, an art, a hobby, extra lessons or exam prep) have trouble finding one. They don't know:
- which courses exist near them (or online)
- which branches and sub-branches are offered where
- which courses fit the learner's age (or school grade for *Eğitim*) and, in sports, gender
- the schedule, duration and price
- how to contact the provider and apply

Providers (clubs, schools, course centres, individual instructors and teachers) in turn have no central place to be found and to gather students.

## Solution

A single platform with two sides:

| Side | Who | Main jobs |
|---|---|---|
| **User side** | Parents, students, adults looking for a course | Search and filter courses, view provider and course pages, contact the provider, apply, follow application status, see the course space once accepted |
| **Provider side** | Clubs, schools (sports, music, art, course centres, *dershane*s), municipalities, individual instructors / teachers / PTs | Create a provider page and course pages, review applications, accept or reject them, run each course's space (announcements), get notified of new applications |

Kursbul is a **middleman**. Providers own their information and are responsible for whether it's correct. That has to be stated in the terms of use and in the UI.

## Core principles

1. **Free and effortless for users.** The goal is to get families and children excited about starting something new, whether a sport, an instrument or an extra lesson. Users never pay: no application fee, no subscription.
2. **Providers pay.** They gain students and visibility (effectively advertising). Direction (2026-12-03): a free period first, then a membership (üyelik) in two plans, **Starter** (Başlangıç) and **Pro** (Profesyonel), bought in the App Store / Google Play. Plans differ by features and limits, not by platform: every provider can use both the web and the app. Prices and details: doc 09 (Q50–Q59).
3. **Filtering is central.** Search with many combined filters is the heart of the user side.
4. **Contact outside the app is always possible.** Every provider must give at least a phone number or an email. **In-app chat is in the first version** (decided 2026-11-28), but it doesn't replace direct contact.
5. **Disability inclusion is a focus.** Families of children with disabilities have the hardest time finding suitable courses. Providers can say whether they work with learners with disabilities, which disability types, and whether courses are inclusive or disability-specific (e.g. wheelchair basketball). Users can filter by all of it. The disability fields are on every course today (doc 16); whether they fit *Eğitim* the same way is open (doc 09). The apps and web app themselves must also be accessible: screen readers (VoiceOver / TalkBack), Dynamic Type / large text, sufficient contrast, WCAG 2.1 AA on the web.
6. **Health warnings are visible.** Courses of any type can state exclusions ("not suitable for heart conditions"), which are shown before applying (optional, filled by the provider).
7. **Not only clubs.** The provider model has to fit a large club or school with many locations as well as a single PT or private teacher.

## Actors and roles

| Role | Description |
|---|---|
| Guest | Not logged in. **Can't search or view pages** (decided 2026-11-28). Only sign-up / login. |
| User | Has an account (**18+ only**). Applies for themself or for people they act for, such as their children. |
| Provider manager | Manages a provider: its pages, courses, applications and course spaces. Has admin rights there. Built in API step 2 (owner / staff), see [doc 15](15-api-providers.md). Account type `PROVIDER_MANAGER`, shown in the apps as "Kurum hesabı" (EN "Provider account"); inside a provider the role `OWNER` is "Kurum yöneticisi" (EN "Provider manager") and `STAFF` is "Kurum çalışanı" (EN "Provider staff"), decided 2026-12-07. |
| Platform admin | The app owner: support, handling reports (chat, wrong info), deletion requests where needed, and seeing the full activity log. **No approval step for new providers or courses:** they publish immediately, because providers pay (decided 2026-11-28). |

**Decided (2026-11-28):**
- **One account = one type.** An account is either a *user* account or a *provider manager* account, never both. Someone who is both a parent and a teacher or coach needs two accounts (e.g. two emails). This keeps roles, data access and KVKK deletion simple. Built, see [doc 13](13-auth.md).
- **A provider can have several managers** (e.g. club staff), with two levels: owner and staff (decided 2026-11-28, doc 02). Built, see [doc 15](15-api-providers.md).

## Main features (scope overview)

Built so far: sign-up and login (doc 13), reference data (doc 14), provider pages with managers and locations (doc 15), course pages (provider side, doc 16). Everything else below is **to be built**.

- Provider page, with course pages under it ✅ provider side built (docs 15, 16); public pages come with search
- Course search with filters and location (by type, branch, lesson format, age or grade, online…), API step 5
- Application forms, kept separate from user accounts
- Application statuses, plus email and push notifications on status changes
- Withdrawing an application
- Notifications to providers about new applications
- Course space for accepted students (announcements, cancellations, updates)
- Contact buttons (phone and email) and **in-app chat** between a user and a provider
- Events as a tab in each course space (matches, tournaments, camps, recitals, exam dates, open days)
- Provider stats and reports: visibility funnel, applications, demand insights, Excel / PDF exports (doc 10)
- Interested branches on the user profile (used for notifications, decided 2026-11-28)
- KVKK-compliant data deletion

## Platforms

One API and three clients:

| Client | Users | Providers |
|---|---|---|
| iOS app | ✅ main channel | ✅ |
| Android app | ✅ main channel | ✅ |
| Web app | optional | ✅ **main channel** (managing many courses is easier on a big screen) |

The web app is written in **Vue** in a separate repo (`kursbul-vue-ui`, skeleton with login and sign-up done). The API lives in `kursbul-api`. Addresses (one environment for now, decided 2026-12-02): API `https://api.kursbul.app`, web `https://kursbul.app`. See [doc 08](08-tech-stack-and-roadmap.md).

**Decided (2026-11-28): one mobile app per platform.** Sign-up asks "I'm looking for a course" or "I offer courses". After login, the app shows the user or the provider experience based on the account type. Provider features on mobile are kept small (new-application notifications, accept / reject, announcements); full management is on the web. If the provider side grows a lot, it can be split into its own app later.

## Out of scope (for now)

- Taking payments for course fees. Providers show prices; users pay providers directly outside the app. **How providers pay Kursbul is decided later.**
- Taking official competition or exam registrations. For national or official events (sports federations, ÖSYM exams…), registration stays with the official bodies. Kursbul only shows such events.
- Verifying provider information.
