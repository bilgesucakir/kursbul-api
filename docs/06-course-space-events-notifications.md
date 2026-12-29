# 06: Course Space, Events, Notifications, Messaging

## Course space

> **Status: course space, events and in-app notifications are built (API step 7): see [doc 20](20-api-course-space.md). Chat and reports are built (API step 8): see [doc 21](21-api-chat-and-reports.md).** Written for sports; nothing in it is sport-specific, so it applies to all five types and to group and one-to-one courses (Q48, decided 2026-12-03). **Decided for v1 (can change): students and guardians are read only in the course space, no replies or comments** (chat comes in step 8). Push is not built yet, so the "push" rows below are in-app notifications for now.

A private area for each course. The provider can open it, and once an application is **accepted** the student (their user account) can see it.

**Members**
- **Provider staff** (managers): admin role. They post, edit and delete, and manage members.
- **Students / their guardians**: read announcements. Can they reply or comment? Open.

**Tabs** (decided 2026-11-28)
- **Announcements**, e.g. "Today's session is cancelled", "New hours from next week", "Bring your equipment on Saturday". Maybe pinned info too (rules, what to bring, dress code).
- **Events**: see below.

**Admin controls for provider staff (draft)**
- Post / edit / delete announcements and events
- See the member list
- Remove a member from the course (`REMOVED`, doc 05)
- Close / archive the space when the course ends

**Student / guardian actions**
- Read announcements and events
- **Leave the course** from inside the course space (same as "leave course" in Kurslarım, status `LEFT`, doc 05). Access to the space ends right away.

Every new announcement or event sends a notification to members.

**"x people read this"** (decided 2026-12-05, built, [doc 20](20-api-course-space.md) "Read marks"): when a member reads an announcement or event it is marked read, once per account (opening the detail marks it; list-only clients mark with an explicit call). The provider staff see **how many** members read each item and how many members there are (`readCount`, `audienceCount`), **never who**. Members see no counts. The marks are the member's own data: deleted with the account, included in "download my data".

## Events: a tab inside the course space (decided 2026-11-28)

Events are **not a separate public page**. They live as a tab in each course space, so only that course's members and its provider staff see them.

- Provider staff post events for the course: matches, tournaments the team joins, camps, open training days, end-of-season shows, recitals, exhibitions, exam dates…
- Each event: title, date / time, place, description, optional link (e.g. the federation's page for an official competition).
- **No registration for official events through Kursbul.** National or official competitions and exams register through the official body (federation, ÖSYM…). The event only informs and links out.
- Public data sources (federation calendars) are no longer needed for now. Maybe later.
- ✅ **Combined "Upcoming events" list in Kurslarım** (decided 2026-11-28): upcoming events from all the user's accepted courses, sorted by date, with the course name on each. It's a read-only summary. Events are still posted inside each course space.

## Notifications

Both sides get notifications.

| Event | Recipient | Channels |
|---|---|---|
| New application | Provider | push, email, web |
| Application status changed | User | push, email |
| Application withdrawn | Provider | push / in-app |
| New announcement in course space | Course members | push |
| New event in course space | Course members | push |
| Student left the course / was removed | Provider / the user | push (+ email to a removed user) |
| **New course in one of your interested branches** (decided 2026-11-28; **weekly digest since the owner's decision of 2026-12-24**, built: [doc 20](20-api-course-space.md), type `NEW_COURSE_MATCH`): "Bu hafta ilgilendiğiniz branşlarda N yeni kurs açıldı", Monday 10:00 | User (**on by default** since 2026-12-29, can be switched off) | push + in-app |
| **A course opened near you** (in your location preference: city / district, or within X km) (decided 2026-11-28) | User | push |
| New chat message | User / provider managers | push (+ web for providers) |
| **Aidat payment reminder** (decided 2026-12-12, [doc 33](33-api-dues.md) section 17, type `DUES_REMINDER`): on the first and the last day of the kurum's monthly payment period, for students with no aidat record for the month | The account linked to the student (in-app + email, switchable per channel); a student without an account gets an email to the address the kurum entered | in-app, email (push later) |

"New course" notifications are **opt-in** in notification preferences and **rate-limited**, so users aren't spammed when many courses open at once. If a user has both interested branches and a location set, the default is to notify only for courses that match **both**.

**Changed 2026-12-24 (owner decision): a weekly digest, not daily.** This paragraph first said "rate-limited (e.g. a daily digest at most)" (2026-11-28). The owner then chose one push a week: **"Bu hafta ilgilendiğiniz branşlarda N yeni kurs açıldı"**, every Monday 10:00 Turkish time, counting the courses published in the seven days before; nothing when N = 0; at most one per user per week. Tapping it opens the search filtered to those branches (and the user's district / city). Built in the API ([doc 20](20-api-course-space.md), "Weekly course match digest"); the switch is `NEW_COURSE_MATCH` on `PUSH`, **on by default since the owner's decision of 2026-12-29** (it was opt-in before; an account that saved the switch as off stays off). "A course opened near you" without a branch interest is not part of it (not built).

**Push is built (2026-12-23, [doc 35](35-api-push.md)):** every in-app notification of the table also goes to the account's phones through FCM (Android now; iOS through FCM with an APNs key later). **Email already works** through Brevo SMTP (`no-reply@kursbul.app`, used for verification codes and invitations: [doc 13](13-auth.md), [setup/render.md](setup/render.md)). Notifications are **to be built** (API step 7).

## Contact and messaging

- **Always:** contact buttons on provider and course pages: call (phone), email, and maybe website / WhatsApp link.
- **In-app chat: in the first version** (decided 2026-11-28). It doesn't replace direct contact.

### Chat (draft requirements)
- **Built (API step 8, [doc 21](21-api-chat-and-reports.md)); rules and decisions are there.** **One-to-one threads between a user and a provider.** On the provider side, any of its managers (owner / staff) can reply, and the reply shows the provider's name. A thread can be started from a course page ("Message the provider") and is linked to that course.
- Only **logged-in** users. Accounts are 18+, so children never chat directly. The guardian's account does.
- Text messages in v1. Images / files later (they'd go through the same upload checks and R2).
- **Unread badges** and a **push notification** for new messages (both directions), plus a web notification for providers.
- **Block and report:** a user can block a provider and vice versa, and either can report a message to the admin.
- Rate limits on sending (anti-spam), and maximum message length.
- **KVKK:** messages are personal data. Only the two sides and the Kursbul admin can read them. **Owner decision 2026-12-06 (web admin-panel.md A5):** the admin may read conversations per course and per provider, not only through a report; **not built**: needs the admin routes (doc 23), every opened thread logged, and the Aydınlatma Metni (docs/legal) must say that Kursbul staff can read messages for support and safety **before** it is built (the draft says it since 2026-12-07; it must be **published on the site** first). Until then the rule stays: the admin reads messages only through a report. They're deleted when the user deletes their account (or anonymised on the provider side), and kept out of logs. Retention to be decided.
- **Technical (phase 3):** start simple with REST + **polling** (or Server-Sent Events) and push notifications. WebSockets only if needed. Record "message sent" in the activity log without the message text.
- The provider sees **response time** for chats as well (doc 10).

**Who can start a chat (decided 2026-11-28):**
- A **user** can message any provider.
- A **provider** can start a chat **only with users who have applied to one of its courses**. Never with other users, so there's no cold messaging or spam.
- **Before, during and after the application** (decided 2026-12-03): a user can message a provider before applying (from the course page) and at any time after. A provider can start a chat with an applicant while the application is active (`SUBMITTED`, `IN_REVIEW`, `TRYOUT_PENDING`, `ACCEPTED`). Once it has ended (`REJECTED`, `WITHDRAWN`, `LEFT`, `REMOVED`) the **existing thread stays** and both sides can still reply, but the provider can't start a new one unless the user applies again.
- **Block** ends messaging in that thread for both sides; either side can block at any time. Reporting a message to the admin is always possible.
