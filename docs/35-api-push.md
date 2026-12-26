# 35: Push notifications (Firebase Cloud Messaging)

> Built 2026-12-23 on `feat/android-push` (no migration: `device_token` exists since V1). Which events notify whom: [doc 06](06-course-space-events-notifications.md). The in-app list and the switches: [doc 20](20-api-course-space.md). Owner setup: [setup/firebase.md](setup/firebase.md).

**Every in-app notification also goes out as a push** to the phones of its account. Nothing new decides *who* is notified: the notifiers that already write the in-app rows (applications, course joins, course space, chat, aidat reminders) stay the only source. A JPA listener on `NotificationEntity` (`PushOnCreate`) hands each new row to `PushDispatcher`, which sends **after the transaction committed**, on a small background pool (`push-*` threads), so a slow or failing FCM never holds up or fails a request, and a rolled back request sends nothing.

## 1. Devices

All routes under `/api/v1/accounts/{accountId}`, self only (`@access.isSelf`), like the rest of the account (no `/me`).

| Method | Path | Body | Answer |
|---|---|---|---|
| POST | `/devices` | `{ "platform": "ANDROID" \| "IOS", "token": "<FCM token>" }` | 200 `{ id, platform, lastSeenAt, createdAt }` |
| DELETE | `/devices/{deviceId}` | none | 204; 404 `DEVICE_NOT_FOUND` |

- **Idempotent:** the same token again refreshes `lastSeenAt` and keeps the id. The app registers after every sign-in, at start when signed in, and when FCM gives it a new token.
- **A token belongs to one account.** If another account registers a token that is already known, it moves there (the phone changed hands, or a second account signed in on it).
- **At most 10 phones per account** (`kursbul.push.max-devices-per-account`); registering one more drops the least recently seen.
- **Sign-out:** the app calls DELETE with the id it kept, before the session ends. Account deletion removes the rows (cascade).
- `WEB` is refused with 400 `UNSUPPORTED_PLATFORM`: browser push is not offered (owner 2026-12-23: not needed for now). The token is never echoed back.
- Token: 1-512 characters of `A-Z a-z 0-9 _ : - .`, else 400 `VALIDATION_FAILED`.

## 2. What is sent

- **When:** for every new `notification` row, if the account is `ACTIVE`, has at least one ANDROID or IOS device, and its switch for the type on channel `PUSH` is on (`notification_preference`; the defaults are those of the in-app list: on, except `NEW_COURSE_MATCH`).
- **Title:** the same sentence as the web's Bildirimler list, in the account's language (`PushTexts`, mirrors `notificationText` in kursbul-vue-ui `src/space/display.ts`), worded for the side that reads it: **manager** when the account is a member of the payload's `providerId`, else **user**.
- **Body:** the course name when the payload has a `courseId`; for the user side without a course the kurum name; for aidat reminders the kurum name. **Never the text of a message or an announcement** (the lock screen can be seen by others).
- **Data** (all strings): `notificationId`, `type`, `side` (`user` / `manager`) and every payload field (`applicationId`, `courseId`, `providerId`, `conversationId`, `status`, `kind`, ...). The app opens the same page as the web's `notificationLink`.
- **Weekly course match digest** (`NEW_COURSE_MATCH`, `kind` `WEEKLY_DIGEST`, 2026-12-24, [doc 20](20-api-course-space.md)): title "Bu hafta ilgilendiğiniz branşlarda N yeni kurs açıldı", no body; data adds `courseCount`, `weekStart`, `branchIds` ("3,7"), `districtId` / `cityId` when set and `searchQuery` (`branchIds=3,7&districtId=12`): a tap opens the course search with those filters.
- **Android channel** (`android.notification.channel_id`; the app creates these channels so people can mute one kind):

| Channel id | Types |
|---|---|
| `applications` | APPLICATION_STATUS, NEW_APPLICATION, TRYOUT_INVITE, course joins (`kind` COURSE_JOIN) |
| `messages` | NEW_MESSAGE (`tag` = conversationId, so a newer one replaces the older) |
| `course_space` | NEW_ANNOUNCEMENT, NEW_EVENT |
| `dues` | DUES_REMINDER |
| `courses` | NEW_COURSE_MATCH |

- **Address:** `message.fid`: the apps send Firebase Installation IDs (firebase-messaging 25.1+), and `fid` replaces the deprecated `token` field (changed 2026-12-23).
- **Tap:** `android.notification.click_action` = `com.kursbul.app.OPEN_NOTIFICATION`. The app has an intent filter for it, so a tap reaches the running app with the data and opens the page (without it a tap only brought the app to the front).
- Priority `HIGH`. The in-app row is still written and marked read in the app as before; a push changes nothing there.

### All texts

The title (`PushTexts`); the language is the account's. The second line is the course name. Exceptions: aidat reminders have the kurum name (the title already names the course), and the weekly digest and "Course gone" have no second line.

**To the kurum**

| When | Turkish | English |
|---|---|---|
| New application | Yeni başvuru | New application |
| The applicant withdrew | Bir başvuran başvurusunu geri çekti | An applicant withdrew the application |
| A student left | Bir öğrenci kurstan ayrıldı | A student left the course |
| Health consent withdrawn | Bir başvuran sağlık bilgisi onayını geri çekti | An applicant withdrew the health consent |
| New join request | Yeni katılım isteği | New join request |
| Join request withdrawn | Bir katılım isteği geri çekildi | A join request was withdrawn |
| Message | Yeni mesaj | New message |

**To the user**

| When | Turkish | English |
|---|---|---|
| Application sent | Başvurunuz alındı | Your application was received |
| In review | Başvurunuz inceleniyor | Your application is in review |
| Tryout | Seçmeye çağrıldınız | You are invited to a tryout |
| Accepted | Başvurunuz kabul edildi | Your application was accepted |
| Not accepted | Başvurunuz kabul edilmedi | Your application was not accepted |
| Removed | Kurstan çıkarıldınız | You were removed from the course |
| Course gone (the kurum was deleted) | Başvurduğunuz kurs artık yayında değil | The course you applied to is no longer published |
| Join request accepted | Katılım isteğiniz kabul edildi | Your join request was accepted |
| Join request not accepted | Katılım isteğiniz kabul edilmedi | Your join request was not accepted |
| Join request expired | Katılım isteğinizin süresi doldu | Your join request expired |
| Message | Yeni mesaj | New message |
| Announcement | Yeni duyuru | New announcement |
| Event | Yeni etkinlik | New event |
| Aidat, first day | \<kurs> için bu ayın aidatı her ayın 1. ile 5. günü arasında ödenir. | This month's dues for \<course> are paid between day 1 and day 5. |
| Aidat, last day | \<kurs> için bu ayın aidatının son ödeme günü bugün (5). | Today (5) is the last day to pay this month's dues for \<course>. |
| Weekly digest (off by default) | Bu hafta ilgilendiğiniz branşlarda 3 yeni kurs açıldı | 3 new courses opened in your interested branches this week |

`PushTexts` also has texts for the user's own withdrawal and leaving ("Başvurunuz geri çekildi", "Kurstan ayrıldınız"); nothing sends them today, only the kurum is told. Not built: browser push, a reminder before a tryout, a push when a membership payment fails.

## 3. FCM and failures

- `FcmPushSender` calls FCM HTTP v1 (`POST https://fcm.googleapis.com/v1/projects/{project_id}/messages:send`). The OAuth token is made from the service account key: a JWT (RS256, scope `https://www.googleapis.com/auth/firebase.messaging`) exchanged at the key's `token_uri`, kept until 2 minutes before it expires. No Google library: nimbus-jose-jwt (already used for Apple) signs it.
- **Key:** env `FIREBASE_SERVICE_ACCOUNT_JSON`, the full JSON key (setup/firebase.md). Empty or unreadable: a warning at start, **no push is sent**, nothing else changes. Its content is never logged.
- **Dead tokens:** FCM 404 / `UNREGISTERED`, or 400 about the registration token: the row is deleted. Other errors (429, 5xx, timeouts 3 s / 5 s) are logged without the token and the push is dropped; the in-app row is there anyway. No retries for now.

## 4. Tests

`FcmPushSenderTest`: the message (fid, click_action, channel, tag, no empty body) and which FCM errors remove a token. `PushTest` (FCM replaced by a fake, `kursbul.push.async=false`): registering only for oneself, never WEB, a token moving to the account that registered it last; the kurum's "Yeni başvuru" (side manager) and the applicant's "Başvurunuz inceleniyor" (side user) with the course name and the data fields; the PUSH switch stopping the pushes of a type; a dead token removed and a signed-out phone getting nothing.
