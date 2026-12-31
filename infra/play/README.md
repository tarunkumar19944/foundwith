# WhoHas for Google Play: everything on one page

Version 1.0.260 · package com.foundinn.paladres · 31 December 2026

### [Download the app file: whohas-unsigned.aab](https://github.com/tarunkumar19944/foundwith/releases/download/play-build/whohas-unsigned.aab)

### [Download everything as one zip: WhoHas-for-Google-Play.zip](https://github.com/tarunkumar19944/foundwith/releases/download/play-build/WhoHas-for-Google-Play.zip)

It doesn't ask for the call log, so there is no call log form and no video. On 23 December 2026 Google rejected the version that reads the call log. The mapping file is already inside the app file.

You don't need to send anything back to us. Sign the app file, fill the forms from this page, upload the file and send it for review. The live server is ready for Google's reviewer.

## Sign the app file first

The app file is ready, so you don't need to build anything. Play Console takes only your own upload key for this listing, so this file has no signature. Sign it with the key you used for the last upload. Its SHA1 starts with `93:09:D3`.

```sh
jarsigner -keystore YOUR-KEY.jks whohas-unsigned.aab YOUR-ALIAS
```

This signs the file itself. Upload that same file. To check it before the upload:

```sh
keytool -printcert -jarfile whohas-unsigned.aab
```

The SHA1 must be the one that Play Console calls "Expected". Both tools come with the JDK, and with Android Studio in its `jbr/bin` folder.

Don't use the older file `whohas-caller-id.aab`. It has our signature, and Play Console refuses it.

## Order of work

1. Open the existing listing (com.foundinn.paladres). Set the category, and replace the store texts and pictures.
2. Fill App access, Data safety and the other forms from this page.
3. Make a Production release with the signed `whohas-unsigned.aab`.
4. Look at every testing track. An older WhoHas version there must be replaced with this one or deactivated, or Google blocks all changes ([Google's page](https://support.google.com/googleplay/android-developer/answer/9214102)).
5. Send it for review.

During the review only Google's reviewer signs in with the test number.

If you no longer have that upload key, request an upload key reset in Play Console ([Google's page](https://support.google.com/googleplay/android-developer/answer/9842756)).

## App access

Choose "All or some functionality is restricted" and add this sign-in.

| Field | Answer |
|---|---|
| Name | Test sign-in (no SMS is sent) |
| Phone number | 90000 00001 |
| Password or code | The 6-digit code that is already in this form. It is not written here |
| Other instructions | The text below (486 characters) |

```text
Tap Get started. If "Choose a phone number" opens, close it. Enter 90000 00001, tap Send code, type the code above. No SMS comes.
1. Tap Allow contacts (on the Contacts tab, if not shown first). Either answer works.
2. Calls tab: tap Turn on caller ID, choose WhoHas, tap Set as default. New calls then show who has the number.
No SIM? Search 90000 00050: 4 people have it. Block and Report: menu at the top right.
People named Sample are test data.
Delete account: Settings, Your data.
```

## Store listing

Grow users › Store presence › Main store listing.

App name (30 max):

```text
WhoHas – who knows this number
```

Short description (80 max):

```text
Caller ID: see who you know has an unknown caller's number, and ask them.
```

Full description (4000 max):

```text
Unknown number calling? WhoHas is a caller ID app. It shows who you know has the caller's number, so you can ask them who it is.

WHILE THE PHONE RINGS
Set WhoHas as your caller ID app. A small card over the ringing screen shows how many people on WhoHas have the number, and which of them you know.

AFTER THE CALL
A notification tells you the same once the call is over. The Calls tab keeps the numbers WhoHas looked up as your caller ID app, with who has each one. Copy a number or call back in one tap.

MORE
• Search any number: see how many people have it, and ask someone you know on WhatsApp.
• Updates: see when more people have a number on your phone, or when a friend joins.
• Your own number: see how many people have it.

People you know are shown by name. Everyone else is only a count.

WHAT WHOHAS USES, AND WHO SEES IT
• Contacts: WhoHas sends the phone numbers in your contacts to its server to match them, also when the app is closed. The names you saved stay on your phone. If someone who knows you looks up a number you have, they see your name.
• Caller ID: WhoHas sends the number of each call to its server to show who has it, also when the app is closed. Only you see this. Your calls never count for other people.
• Both are your choice. Without them you can still search any number.
• WhoHas never hears or records calls, never blocks them, and never messages or calls anyone on its own.
• Numbers from your phone are stored only as one-way codes.
• Download your data or delete your account in the app at any time.

WhoHas works best when your friends and family use it too: the more of you on it, the more callers you can recognise.

Sign in with an Indian mobile number. WhoHas checks mobiles, landlines, toll-free and service numbers, and numbers from abroad. For people aged 18 and over.
```

| Field | Answer |
|---|---|
| Privacy policy | https://whohas-app.web.app/privacy |
| Website | https://whohas-app.web.app |
| Category | Communication, in Store settings › App category. The listing is in Social now, and there Google also asks for a child safety declaration ([Google's page](https://support.google.com/googleplay/android-developer/answer/14747720)) |

### Pictures

Delete all old screenshots first, then upload the new ones in this order. Tap a name to open the picture, then save it.

| | File |
|---|---|
| Icon | [icon-512.png](graphics/icon-512.png?raw=true) |
| Feature graphic | [feature-graphic-1024x500.png](graphics/feature-graphic-1024x500.png?raw=true) |
| Screenshot 1 | [screenshot-1-ringing.png](graphics/screenshot-1-ringing.png?raw=true) |
| Screenshot 2 | [screenshot-2-name.png](graphics/screenshot-2-name.png?raw=true) |
| Screenshot 3 | [screenshot-3-ask.png](graphics/screenshot-3-ask.png?raw=true) |
| Screenshot 4 | [screenshot-4-private.png](graphics/screenshot-4-private.png?raw=true) |
| Screenshot 5 | [screenshot-5-your-number.png](graphics/screenshot-5-your-number.png?raw=true) |

<img src="graphics/screenshot-1-ringing.png" width="150" alt="Screenshot 1"> <img src="graphics/screenshot-2-name.png" width="150" alt="Screenshot 2"> <img src="graphics/screenshot-3-ask.png" width="150" alt="Screenshot 3"> <img src="graphics/screenshot-4-private.png" width="150" alt="Screenshot 4"> <img src="graphics/screenshot-5-your-number.png" width="150" alt="Screenshot 5">

## Data safety

WhoHas collects the data below, shares none of it, encrypts it on the way, and lets people delete it. Google counts call history under Contacts ([Google's page](https://support.google.com/googleplay/android-developer/answer/10787469)).

| Data type | What exactly | Required? | Purposes |
|---|---|---|---|
| Phone number (Personal info) | The user's own mobile number, checked by SMS | Required | App functionality, Account management, Fraud prevention and security |
| Name (Personal info) | The name the user types into WhoHas | Optional | App functionality |
| Contacts (Contacts) | Phone numbers in the contacts, and the numbers of calls. Names saved in contacts stay on the phone | Optional | App functionality |
| In-app search history (App activity) | Numbers the user searches, and numbers checked when a call comes or ends | Required | App functionality, Fraud prevention and security |
| Other actions (App activity) | People the user blocks or reports, and numbers they tap Tell for | Optional | App functionality |
| Diagnostics (App info and performance) | Android version, phone brand, how many calls could be checked | Required | Analytics |
| Device or other IDs | Firebase installation ID and notification token | Required | App functionality |

- Is all user data encrypted in transit? **Yes.**
- Can users ask for deletion? **Yes.** In the app (Settings › Your data › Delete my account) and at https://whohas-app.web.app/delete
- Is data shared with third parties? **No.** Google Cloud and Firebase run the service for us. Other users see a name or a count only after the clear notice on the Allow contacts card, which Google doesn't count as sharing.
- Is data processed ephemerally? **No.**

## Other forms

| Form | Answer |
|---|---|
| Ads | No, the app has no ads |
| Content rating | Category: Utility, Productivity, Communication, or Other. Violence, sexual content, language, drugs, gambling: No. Shares location: No. Digital purchases: No |
| Target audience | 18 and over only. Appeals to children: No |
| News, Health, Financial, Government | No |
| Advertising ID | No, the app doesn't use it |

### Contacts declaration

Play Console may ask why the app needs READ_CONTACTS ([Google's page](https://support.google.com/googleplay/android-developer/answer/16935362)). Google makes this mandatory from 27 January 2027 for apps that target Android 17 (API 37). WhoHas targets API 36, so fill it only if Play Console shows it.

Which features need it: **Friend matching/search**. If more than one can be chosen, also **Call screening**.

Why the Contact Picker is not enough:

```text
WhoHas matches every number in the user's contacts with people who use WhoHas, to show who has each number and which of them the user knows. It keeps this up to date when contacts change, and it recognises a contact's number when a call comes in. The Contact Picker returns only the contacts a person picks by hand, once, and exists only on Android 17 and later. WhoHas supports Android 8 and later.
```

## Build it yourself

Only if you would rather build the file than sign the ready one. Take commit `5b2f022` of this repository, and put `google-services.json` from our earlier package in `android/app/`. Without that file the app still builds, but nobody can sign in, and Google's reviewer can't either. You need JDK 17 or newer and the Android SDK with API 36.

```sh
cd android
./gradlew bundleCallerIdRelease \
  -Pfoundwith.versionCode=<higher than 260> \
  -Pfoundwith.versionName=1.0.<same number> \
  -Pfoundwith.apiUrl=https://found-with-api-lg62ek6lma-el.a.run.app \
  -Pfoundwith.publicUrl=https://whohas-app.web.app \
  -Pwhohas.uploadKeystore=/path/to/your-upload.jks \
  -Pwhohas.uploadPassword='<store password>'
```

The result is in `app/build/outputs/bundle/callerIdRelease/`. The key's alias must be "upload" with the same password as the store. If yours differ, change `signingConfigs` in `android/app/build.gradle.kts`. Don't upload the "full" version: it reads the call log.
