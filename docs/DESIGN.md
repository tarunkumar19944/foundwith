# WhoHas: the final design (v0.4, 16 Nov 2026)

> **Renamed WhoHas on 17 Nov 2026.** The words on every screen are now in [WHOHAS_COPY.md](WHOHAS_COPY.md), which replaces the wording below ("Found with …", "popular number", "name they gave"). The screens are on the WhoHas screens design canvas.

What the Android app shows and says, screen by screen. Agreed with Y over the design rounds and built as written. Rules that need numbers live in code and are unit-tested (`android/app/src/main/java/app/foundwith/core/`); the server's side is `docs/SPEC.md`.

## What it is

For any phone number, WhoHas shows who on WhoHas has it in their contacts. People you know are named; everyone else is a count. English only. Android only for now.

WhoHas tells you about a call **the moment it starts**, coming in or dialled, with one notification that stays (since 2 Jan 2027, the full version; no caller ID there any more). What can't be told then is told right after the call. Phone is asked only so Android says at once when a call starts and ends. Your calls are only for you: they never count or show for anyone else (23 Dec 2026), except in the full version, where they count like contacts, and people in your call log are people you know, unless you turn **Your calls count too** off in Settings (2 Jan 2027; never on Google Play).

**In the version for Google Play (24 Dec 2026)** WhoHas never reads the call log. It is the caller ID app, with a small card over the ringing screen and a notification after the call, and keeps its own list of calls from the moment you turn that on.

## One rule for every number

Every number looks the same wherever it appears (Home tabs, search, after a call, a notification):

| Part | Rule |
|---|---|
| Name | Your own contact name first. If you haven't saved it: the name its owner gave, tagged **name they gave**. Then the **popular name** (what at least 3 established people saved), tagged **popular name**. Otherwise the number itself. |
| Line | "Found with Ravi Kumar, Priya Sharma and 3 others": people you know by name, the rest as a count. Counts never include you. |
| Empty | "Only you have this number" for a contact nobody else has. "Found with no one yet" for anything else. |
| Label | **Popular number** at 10–49 people, **Highly popular number** at 50+. Nothing under 10. Worked out on the phone. |
| Today | A green line when the count went up today: "Today: 3 more people · now a Popular number". |
| What it means | Tapping the line opens a sheet explaining the count and the label. |

## Screens

**Sign-in.** Welcome ("Never messages or calls your contacts.", an example card), then Android's own number picker (both SIMs). If the picker shows the wrong number or none: "Type your number". The SMS code fills in by itself. Separate screens for a wrong code, a code that didn't arrive (resend timer), too many tries and no internet. A person who came from an invite sees "X invited you". Sign-in creates the account with no name; the name is asked for later, on Home, and can be skipped.

**Home.** "Whose number is this?" search at the top. The first time: your own number's card and the **Allow contacts** card, shown before Android's question. Then three tabs at the bottom, also when contacts are refused; the first tab has its own card for calls (**Turn on caller ID** in the version for Google Play, **Allow call log** in full):

- **Updates**: your number, calls from numbers you haven't saved, and contacts whose count went up ("Now found with 12 · 3 more"). Green dots clear by themselves once seen.
- **Calls** (not in the contacts-only build): recent calls, each with its line.
- **Contacts**: your contacts A–Z with their lines.

Banners: offline, notifications off, and the phone fix (only after calls keep being reached late). A "Your name on WhoHas" card asks once, with Not now.

**Search.** Typing a name filters contacts; a full mobile number shows its card; an incomplete or non-mobile number says so.

**A number's card.** The name, line, label and today's line. Then the people you know who have it, in this order: favourites, then contacts A–Z. Never by how often you talk (23 Dec 2026), and never someone who only called you (24 Dec 2026): they are counted. Buttons, each only when it applies:

- **Ask** next to a person: only on numbers you haven't saved. Opens WhatsApp with a photo of the number and the message typed in (23 Dec 2026; see [WHOHAS_COPY.md](WHOHAS_COPY.md), "Messages people send").
- **Invite**: only on saved mobiles whose owner isn't on WhoHas.
- **Call back**: only after a call from a number you haven't saved.
- **⋮ menu**: Share this number; Save to contacts (if not saved); Block (only for people on WhoHas; blocks the person, and their number never shows them to you again); Report (beside Block, 23 Dec 2026: one question, four reasons).

Blocked and taken-out numbers have their own states.

**The same page with the Circle** (Y, 2 Jan 2027, so far only in the full version: `Features.circle`). The number stands in the middle, the people you know who have it on a ring around it, people you don't know as small grey figures further out; under it how many, **Ask** and **Call back** side by side, and your calls. Where everyone stands is in `core/Circle.kt` (tested for every number of people, so nobody overlaps), the drawing in `ui/NumberCircle.kt`, the page in `ui/NumberPage.kt`. The words: [WHOHAS_COPY.md](WHOHAS_COPY.md), "A number's page with the Circle".

**Invite friends.** Share your link, then your contacts who aren't on WhoHas, favourites first and then A to Z, each with Tell. Never sorted by calls (23 Dec 2026). No reward.

**Settings.** Permissions, Notifications (the evening note on or off, Android's channel settings), Your name, Your data (download, blocked people, sign out, delete account), Help (email), How it works, Phone fix.

**Phone fix.** For Xiaomi, Vivo, Oppo, Realme, OnePlus, Tecno, Infinix, Huawei, Samsung and Asus: one tap to the brand's Autostart or battery page, then Battery settings, then Done.

**Gates.** "Update WhoHas" when the server says the app is too old. "Your account is suspended" with sign out and delete.

**Removed during design**: the visibility switch, Leave out, Take out (in the app), Report name, the incoming-call panel, the caller ID role, the invite reward, Hindi and other languages.

## Messages

They speak to the person who receives them, never greet by name (names are saved as "Dr. Anand", "Plumber Raju"), put the number on its own line, and never say who has a number.

- **Ask**: "Hi, do you know whose number this is?\n+91 98450 31207" (+ "It shows as Raju Plumber." when there's a popular name). When the owner is known: "Hi, do you know Raju?\n+91 …".
- **Invite**: "Hi, I'm using WhoHas. 3 other people on WhoHas have your number too. See which of them you know:\n<link>". The count only when someone besides the sender has the number.
- **Share this number**: the name, the number, "N other people on WhoHas have this number too", the link.

## After a call

| What happened | Notification |
|---|---|
| Missed call from a number you haven't saved that someone has, or that has a name | **With sound** |
| Answered call from such a number; a call from a saved contact whose count went up | Silent |
| Calls you made, hidden numbers, blocked people, saved contacts with no change, unsaved numbers nobody has | None |
| Anything between 9 pm and 9 am | Never a sound |

Repeat calls update one notification ("2 missed calls: …"). Calls found more than an hour late aren't notified; they show in Calls and count as late for the phone fix and the brand health report.

## From the server

- **Evening note** at 7:30 pm, "Today on WhoHas", counts only: "3 numbers on your phone are found with more people today. Your number: 1 more person." Sent only when something changed; switchable in Settings.
- **Wake-ups** three times a day, so phones that stop apps in the background still catch up on calls.
- **Opt-out page** (`/out`): anyone can take their number out without the app; if it has an account, it is deleted too, after a warning.
- **Invite page** (`/i/<code>`): on Android straight to Google Play, no page (1 Jan 2027). On a computer "X invited you" and a Google Play button; on iPhone, "Android for now".

## Release order

The **callerId** build goes to Google Play (24 Dec 2026): caller ID, the Calls tab and after-call notifications, without the call log permission. The **full** build reads the call log and needs Google's approval for that; Google refused it on 23 Dec 2026. The **contactsOnly** build has no calls at all.
