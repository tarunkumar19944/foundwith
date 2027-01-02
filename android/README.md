# WhoHas for Android

Kotlin and Jetpack Compose. Runs on Android 8 and later, on phones, small phones, tablets and foldables, light and dark, with any font size. It follows the final design (90 screens, project doc `claude/found-with-design.md`).

| Part | What it does |
|---|---|
| Sign-in | Android's own sheet offers the phone's numbers (both SIMs). The SMS code is read by itself, and Home opens. Typing the number, a wrong number or code, a code that didn't come, too many tries and no internet each have their own screen. |
| Home | "Whose number is this?" at the top. First time: your number's count and the Allow contacts card. After that, also when contacts are refused: **Updates**, **Calls** and **Contacts** as tabs at the bottom. Banners for offline, notifications off and the phone-settings fix. |
| A number's card | The same everywhere: who it is (your name for it, else "Their own name: …", else "5 people know it as …"), "12 people have this number · You know 3 of them", the label, "+3 today", one main action (Ask Priya who this is / Invite Ravi on WhatsApp), Call back, the people you know (contacts first), and ⋮ Share number / Save to contacts / Block / Report. "What does this mean?" explains it. |
| After a call | A notification: who knows the caller. Sound only for missed calls from unsaved numbers that someone has; silent for the rest; nothing for calls you made, hidden numbers, blocked people and numbers nobody has. Silent 9 pm to 9 am. |
| Invite friends, Settings | Your link and your contacts, favourites first; permissions, notifications, your name, your data (download, blocked people, sign out, delete), Help and How it works. |
| Phone fix | For Xiaomi, Vivo, Oppo, Realme, OnePlus, Tecno, Infinix, Huawei and Asus: a one-tap link to the brand's Autostart or battery screen, offered only after calls keep being reached late. |

There are three builds of the same app (`Features.kt` says what each can do):

- **callerId** (24 Dec 2026) is the one for **Google Play**. It never asks for the call log. WhoHas is the phone's caller ID app: Android hands it each call's number as the call starts (`WhoHasScreeningService`), the phone's state tells when it is picked up and ends (`CallEndedReceiver`), and WhoHas keeps its own list (`core/OwnCalls.kt`, `call/CallRecorder.kt`). So it has the Calls tab, the notes after a call and the card while it rings, from the moment the person turns caller ID on. Needs Android 10; on Android 8 and 9 it is like contactsOnly.
- **full** reads Android's call log instead: also the calls from before, and whether a dialled call was answered. Google Play has to approve that permission (see below). Since 2 Jan 2027 it also has the new page of a number, with the Circle (`Features.circle`, `ui/NumberPage.kt`); the other two keep the page they had. It has no caller ID (Y, 2 Jan 2027): it tells about a call as it starts, coming in or dialled, with a notification that stays (`Features.tellsAtStart`, `core/CallStart.kt`, `call/CallStart.kt`), and about every change in the call log and the contacts. And calls count for other people like contacts do, from the moment the call log is allowed until that is turned off in Settings (`Features.callsCanCount`, `DeviceBook.callsCount`, 2 Jan 2027). Google's rules for the call log don't allow that, so this version can't go to Google Play as it is; its privacy page is `/privacy/full`.
- **contactsOnly** has no calls at all: two tabs, no caller ID and no after-call notifications.

In the first two, WhoHas also asks for Phone, so Android says at once when a call starts and ends; callerId also offers a small card over the ringing screen ("display over other apps"). Each is the person's choice, asked when it is first useful.

## 1. Try it on the emulator with your laptop's backend

No Firebase needed. Sign-in uses `dev:` tokens instead of SMS.

1. Start the API on your laptop as in the main README, section "Run the API on your laptop" (it uses `AUTH_MODE=dev`).
2. In `android/gradle.properties`, set `foundwith.devSignIn=true`. Leave `foundwith.apiUrl=http://10.0.2.2:8080`: that address is your laptop as seen from the emulator.
3. Open the `android` folder in Android Studio (Meerkat or newer; the build uses Android Gradle plugin 8.9.1), pick the **callerIdDebug** build variant, and run it on an emulator with Android 10 or newer. Make a call to or from the emulator (the Extended controls, Phone) to see an after-call notification.
4. Enter any mobile number. No SMS is sent; you're signed in as that number.

To get cards, sign in as two or three numbers that have each other saved. The emulator's Contacts app is the quickest way to add them. Use different emulators, or sign out in Settings between accounts.

**On a real phone over USB:** run `adb reverse tcp:8080 tcp:8080` and set `foundwith.apiUrl=http://localhost:8080`. Plain `http` is only allowed to `10.0.2.2` and `localhost`, and only in debug builds.

## 2. Connect it to your GCP deployment

Terraform has already turned on phone sign-in and limited SMS to India. The app also needs the Firebase side of the same project.

1. Go to [console.firebase.google.com](https://console.firebase.google.com), choose **Add project**, and pick your existing GCP project (the `project_id` in `terraform.tfvars`). Don't create a new one.
2. Add an Android app with package name `app.foundwith`.
3. Add your signing key's **SHA-1 and SHA-256** under Project settings, Your apps. For the debug key:
   ```bash
   cd android && ./gradlew signingReport      # look for "Variant: fullDebug"
   ```
   Firebase needs SHA-256 to check the app with Play Integrity, and SHA-1 for the reCAPTCHA check it falls back to.
4. Download `google-services.json` and put it in `android/app/`. It's in `.gitignore`.
5. In `android/gradle.properties`, set:
   ```properties
   foundwith.apiUrl=https://found-with-api-xxxxx-el.a.run.app   # terraform output -raw api_url
   foundwith.devSignIn=false
   ```
6. Build and run. Sign in with a real number, or with one of the `test_phone_numbers` from `terraform.tfvars` and its fixed code (no SMS is sent for those).

`google-services.json` also turns on push messages (Firebase Cloud Messaging) for the server's wake-ups, refreshes and the evening note; there's nothing else to set up for them in Firebase. Terraform turns on the FCM API on the server side.

Without `google-services.json` the app still builds, but SMS sign-in and push are off; the sign-in screen tells you when you try to send a code, and after-call notifications still work from the call-log trigger and when the app opens.

## 3. Build on GitHub instead

`.github/workflows/android.yml` runs on every push that touches `android/`. It runs the unit tests, builds the debug APKs, and keeps them for 14 days: open the run in the **Actions** tab and download **found-with-debug-apks**.

Optional settings, under the repository's Settings, Secrets and variables, Actions:

| Name | Kind | What it's for |
|---|---|---|
| `FOUNDWITH_API_URL` | Variable | Your Cloud Run URL. Without it the APK expects a backend on the emulator's host. |
| `GOOGLE_SERVICES_JSON` | Secret | The whole contents of `google-services.json`, for SMS sign-in. |
| `DEBUG_KEYSTORE_BASE64` | Secret | `base64 -w0 ~/.android/debug.keystore`. Every CI build is then signed with the same key, whose SHA-1 and SHA-256 you added to Firebase. Without it, each run makes a new key and SMS sign-in falls back to reCAPTCHA. |

## 4. Release to Google Play

**For the listing com.foundinn.paladres, follow [this page](../infra/play/README.md) instead.** The app file is ready there, so you don't need to build anything, and that listing already has its own upload key. The steps below are for a new listing.

The app targets Android 16 (API 36), which Google Play requires for new apps and updates from 31 August 2026.

1. In `android/gradle.properties`, set the three release settings. A release build refuses to build without the first two.
   ```properties
   foundwith.apiUrl=https://found-with-api-xxxxx-el.a.run.app
   foundwith.privacyUrl=https://your-site.example/privacy
   foundwith.versionCode=1        # raise by 1 for every upload; Play rejects a repeat
   foundwith.versionName=1.0.0
   ```
2. In Android Studio, choose Build, **Generate Signed App Bundle**, variant **callerIdRelease**, and create an upload key. Keep the key and its passwords out of the repository.
3. Upload the bundle in Play Console. Turn on Play App Signing, then copy Play's **app signing key** SHA-1 and SHA-256 (on Play Console's App integrity page) into Firebase. Play re-signs the app, so without this SMS sign-in fails for people who install from Play.
4. Fill in the Play Console forms:
   - **Data safety:** collected, not shared: phone number, name (optional), contacts (numbers only; the names they're saved under stay on the phone) and the numbers of calls (Google's form has no line of its own for that: Contacts covers "call history"). Searches and numbers checked after a call are kept with their time (In-app search history). People blocked or reported, and numbers told about WhoHas, are kept too (Other actions). A push token (Device or other IDs) is kept for wake-ups, and the phone's brand and Android version are sent with daily counts of calls checked (Diagnostics; no numbers). Data is encrypted in transit and users can delete it. The privacy policy (`/privacy` on the API) says the same.
   - **Privacy policy:** the same address as `foundwith.privacyUrl`.
   - **Account deletion:** Play asks for a web page where people can delete their account without the app: `https://<api>/delete`.
   - **App access:** give Play's reviewers the test number in `REVIEW_NUMBER` and its code, so they can sign in without an SMS. The server gives that account sample people to find; sign in with it once before you send the app to review.
   - **Category:** Communication. In the Social category Google also wants the child safety standards declaration.
5. **Call log: only for `full`.** `callerId` has no such permission, so Play Console shows no form for it. But every active release counts: replace the old releases with the call log on every track, also testing tracks. Play lets an app read the call log only for approved uses, through the Permissions Declaration form: here "Caller ID, spam detection, and/or spam blocking". The form needs a video that shows Android's call log question, and steps that lead to it; leaving that out got WhoHas rejected on 23 Dec 2026. Play's list of uses that are not allowed includes a social graph, invites and sorting contacts, so the call log is never used for those. It is an exception Google grants only when there is no other way, and Android's own guide says a caller ID app no longer needs the call log since Android 10. So expect a no, and keep **callerId** on Play.
6. Crashes and freezes from Play installs appear in Play Console under **Android vitals**, readable because the bundle carries R8's mapping file. No crash SDK is needed for launch.

## 5. After calls

**callerId** learns about a call from Android itself: the number as it starts, then "picked up" and "ended". Without the Phone permission nobody says when a call ends, so it looks 40 seconds later whether the phone is still in use (`CallEndWorker`), and says "Call from", not whether it was missed.

**full** learns about calls from the call log, the way Truecaller does on phones where it isn't the default app, in three ways; whichever comes first handles a call, once (`call/AfterCall.kt`):

1. **The call-log trigger.** WorkManager wakes the app a few seconds after the call log changes. No extra permission.
2. **When the app opens.** Every time.
3. **The server's wake-up**, three times a day (`"why": "wake"` push). For phones that stop apps in the background.

A call is notified about only within the hour. Later than that it just shows in Calls and counts as **late**: two late calls in a week bring up the phone-settings fix, and every day the app reports calls seen and calls checked in time, by brand only (`POST /v1/me/health`; `admin health` shows the numbers).

The rules (`core/AfterCall.kt`, unit-tested):

- **With sound:** a missed call from a number you haven't saved, when someone has it or it has a name.
- **Silent:** answered calls from such numbers; calls from saved contacts whose count grew since you last looked ("3 more people have Ravi's number · now 12").
- **Nothing:** calls you made, hidden numbers, blocked people, saved contacts with no change, and unsaved numbers nobody has.
- From 9 pm to 9 am nothing makes a sound. Repeat calls update one notification ("2 missed calls").

Three notification channels, so people can quieten any of them in Android's settings: Callers you haven't saved, Calls quietly, Evening note. The evening note is sent by the server (counts only) and shown by Android even when the app isn't running.

**Known limits.** On Xiaomi, Vivo, Oppo, Realme, Tecno and similar phones, the call-log trigger and the wake-ups may not run until the person allows Autostart (or the brand's equivalent); the phone-fix screen links straight to it. Truecaller's own help pages ask for the same steps. WhatsApp calls aren't in the phone's call log, so they never show.

## 6. Invites

- **The link.** Each person has one invite link, `https://<api>/i/<CODE>`. On an Android phone it goes straight to Google Play with `referrer=invite%3D<CODE>`. On a computer it is a page with a Google Play button, on an iPhone one that says "on Android for now".
- **After install.** On first start the app asks Google Play which link it was installed from (the Play Install Referrer library) and, once the person has signed in, sends the code to `POST /v1/me/invite/redeem`. No reward: the inviter just hears that they joined.
- **Invite, Ask and Share** open WhatsApp (WhatsApp Business, then Messages, then the share sheet) with the message typed in; nothing is ever sent by itself. The messages (`core/Messages.kt`) speak to the reader, don't greet by name (names are saved as "Dr. Anand" or "Plumber Raju"), put the number on its own line, and never name who has a number.
- **Ask and Tell go with a photo** for that one person (23 Dec 2026): `core/Photos.kt` has its words, `ui/PersonPhoto.kt` draws it, `ui/SendPhoto.kt` opens WhatsApp with it. WhatsApp opens that person's chat by itself only when the two have chatted before (the `jid` extra, which WhatsApp reads but doesn't document); otherwise it shows its own list. The photo is a file in the cache for a day, and signing out deletes it.
- **Testing it.** The referrer only exists for installs from Google Play: use the internal testing track and open `https://play.google.com/store/apps/details?id=com.foundinn.paladres&referrer=invite%3D<CODE>` on the tester's phone.

## 7. How sync works

- **Full sync**: when the person taps Allow, then once a week. It sends every contact's number, never the name it's saved under, and the numbers of the calls (not in **contactsOnly**), and replaces what the server has. Those are only for the person's own cards.
- **Changes**: seconds after contacts or calls change, and in the daily background run, only what changed is sent. More than 500 changes, or a server request, means a full sync instead.
- The app keeps a private map from the server's references to the phone's numbers and contact names, the cards, the last counts seen (for "3 more" in Updates) and blocked people, so Home opens instantly and works offline.
- When the server answers 429 or 503, background sync waits as long as `Retry-After` says. Every request carries `X-App-Version`; a 426 shows "Update WhoHas".

## 8. What has been tested

- `app/src/test/.../core` covers every rule the screens use: number parsing (3,020 numbers checked against the server's own parser), the sync diff with names, the card wording and labels, names and tags, the Ask order, every message, the after-call rules (sound, silent, none, quiet hours, repeats, catch-up), brand fixes, search input, change tracking and Updates. Run them with `./gradlew testFullDebugUnitTest`.
- **Every push builds the app on GitHub** (`.github/workflows/android.yml`): all three builds compile, the unit tests run, and lint reports no errors. The run's Summary step prints the test count and every lint warning.
- **Phone tests** (`app/src/androidTest/PhoneJourneyTest.kt`, `.github/workflows/phone-tests.yml`) use the app end to end in Firebase Test Lab: sign in with a test number, allow, the Contacts tab, a number's card and its menu, search by name and by number, the Calls tab, a missed call from someone on WhoHas and its notification, every Settings page, sign out. On every app change they run on emulators for Android 8 to 16, a small phone, a tablet and the contacts-only build; weekly (and with `[phones]` in a commit message) on 14 real phones: Samsung Galaxy A10, A14, A16, Z Flip6 and Tab A9+, Xiaomi 14, OPPO A38, OPPO A79, realme C53, OnePlus Nord CE 3 Lite, Infinix Smart 8, moto g20, moto g30 and Pixel 8a (realme C11 and Tecno Spark Go were swapped out on 24 Nov 2026: Test Lab never had one free). Screenshots from each device are attached to the `test-screens` release; videos are in the Firebase console.
- **Motion** (`CircleMotionTest`, `.github/workflows/motion.yml`, 2 Jan 2027) opens a number's page with the Circle on real phones with a build as fast as the real one (`-Pwhohas.measure`) and prints the time of every frame: as just installed from a file, and with the code listed in `app/src/main/baseline-prof.txt` prepared ahead, as Google Play does (a Galaxy A10 then shows the page in a third of the time).
- **Android's own questions** (`app/src/androidTest/AllowTest.kt`, the end of `.github/scripts/features.sh`): a fresh install with nothing allowed, contacts refused, the call log allowed, contacts turned on in Android's settings. Every other test allows everything first.
- **The version for Google Play with real calls** (`app/src/androidTest/OwnCallsTest.kt`, `.github/scripts/own-calls.sh`): emulators with Android 11, 14 and 16, a fresh install, everything allowed on Android's own questions, then missed, answered and dialled calls and one from a contact, a call with WhoHas closed, one without the Phone permission, and caller ID taken away again.
- **Calls told as they start** (the full version, 2 Jan 2027): only the rules are tested (`CallStartTest`, and the note itself in `NotificationsTest`). Still to do before it goes to other people: real calls on emulators, above all whether each phone says the number of a dialled call as it starts.
- **Not yet tried on real phones**: see SPEC section 9, item 4.

## 9. Where things are

| Path | What's there |
|---|---|
| `core/` | Plain Kotlin, no Android: number parsing, sync diff, wording and labels, names, Ask order, messages, after-call rules, brands, search, changes. Unit-tested. |
| `data/ApiClient.kt` | Every API call. A 401 is retried once with a fresh token. |
| `data/AppModel.kt` | The app's state in one place: profile, cards, contacts, calls, changes, blocks, set-up and gates (update needed, suspended) |
| `data/AuthManager.kt` | SMS sign-in through Firebase, and dev sign-in for debug builds |
| `data/SyncEngine.kt`, `data/DeviceBook.kt` | Reading the phone's contacts (with names, labels, favourites) and call log, full and change syncs |
| `data/LocalStore.kt` | Cards, number labels, the sync snapshot, change log and call state, in the app's private storage (excluded from backups) |
| `data/Invites.kt` | Reading the invite code from the Play install, and redeeming it |
| `call/AfterCall.kt`, `call/Notifier.kt` | The after-call engine and the notifications |
| `call/CallRecorder.kt`, `core/OwnCalls.kt` | WhoHas's own list of calls, in the version without the call log permission |
| `Features.kt` | What each of the three builds can do |
| `push/MessagingService.kt` | Push messages: wake-ups, refreshes, the evening note |
| `work/SyncWork.kt` | Background sync with WorkManager |
| `ui/` | Every screen: Login, Home (tabs and search), CardScreen, Invite, Settings pages, PhoneFix, navigation |
| `app/build.gradle.kts` | Flavours, the API URL, dev sign-in, versions |
