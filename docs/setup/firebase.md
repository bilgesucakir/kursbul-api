# Setup: Firebase (push notifications)

Owner steps, done once. The API side is [doc 35](../35-api-push.md).

**Current state (2026-12-23):**

| What | Where | State |
|---|---|---|
| Firebase project | `kursbul-25686` (project number 220163080564), Google Analytics off | ✅ created |
| Android app | `com.kursbul.app`, nickname "Kursbul Android", no SHA fingerprint | ✅ registered |
| `google-services.json` | `kursbul-android/app/google-services.json` on the owner's machine (git-ignored; a new clone needs it downloaded again from Project settings › Your apps) | ✅ in place |
| Service account key | `firebase-adminsdk-fbsvc@kursbul-25686.iam.gserviceaccount.com`, key generated | ✅ |
| Render `FIREBASE_SERVICE_ACCOUNT_JSON` | API service › Environment (production) | ✅ set; read once the push branch is deployed |
| Cloud Messaging API (V1) | Project settings › Cloud Messaging | ✅ enabled (checked 2026-12-23) |
| Local `.env` | `kursbul-api/.env` | not set (local runs send no push) |
| iOS app + APNs key | | later (iOS step) |

The key is not stored anywhere else; to replace it, generate a new key, update Render, then delete the old key under Google Cloud › IAM › Service accounts › Keys.

1. console.firebase.google.com › **Create a new Firebase project**, name **Kursbul**; pick the existing Google Cloud project Kursbul when it is suggested. Google Analytics **off** (not needed, and not in the privacy notice).
2. Add the **Android** app: package `com.kursbul.app`, nickname "Kursbul Android", no SHA fingerprint (push does not need one). Download **`google-services.json`** to `kursbul-android/app/google-services.json` (git-ignored, never committed). Skip the wizard's SDK steps; the code does them.
3. Project settings › **Cloud Messaging**: "Firebase Cloud Messaging API (V1)" must be **Enabled** (else ⋮ › Manage API in Google Cloud Console › Enable). The legacy API stays off.
4. Project settings › **Service accounts** › **Generate new private key**. Treat the JSON like a password.
5. Render › API service › Environment: **`FIREBASE_SERVICE_ACCOUNT_JSON`** = the full contents of that file. Delete the downloaded file afterwards (or keep it in the password manager).
6. Optional, local: the same line in `kursbul-api/.env` to send real pushes from a local run.
7. iOS later: add the iOS app to the same project and upload the APNs key under Cloud Messaging; the API needs no change (FCM delivers to both).
