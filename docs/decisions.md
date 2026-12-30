# Decisions (2026-12-27)

The owner asked for complete accountability: uninstalling is allowed, but the partner must learn when monitoring stops. These choices were made on the way and can all be changed.

| Choice | Why |
|---|---|
| Firebase for sign-in and data, a Cloudflare Worker for alerts | Both free. Firebase's own scheduled functions need the paid Blaze plan. |
| Push notifications, no email | The owner's choice. The partner needs the Android app signed in to be alerted. |
| Alert after 3 hours of silence | Short enough to matter, long enough for a flat battery or a tunnel. |
| Sleep and shutdown of a PC do not alert | Otherwise every night would. A killed or removed app never says goodbye, so it still alerts. |
| A flagged word pushes the partner, without the word; a burst within 5 minutes is one push | The owner wants the partner told, and nothing shown on the monitored phone. |
| The partner gets a few words around a match, never a screenshot | Enough to judge what happened. Screenshots could hold passwords, bank details or explicit images. Samsung Internet shares its pages with screen readers only, so there a picture is read on the phone (ML Kit), never saved or sent. |
| The context model (DistilBERT, on the phone) labels a match and moves its level | On one sitting of real examples it caught 82% at about 5% false alarms, against 34% for the Google embedder it replaced. It can raise or lower a match, never hide it. |
| A built-in list of password, banking and payment apps is not read; other apps need a partner's approval | Nothing in them can reach the partner or the tuning log. Matched by package name, so a name cannot earn a skip. Banking websites are covered below. |
| No pause, and no switch for the beta text log | The owner asked that text logging only ever stops automatically, on skipped apps and sites. |
| Banking websites are skipped by reading the browser's address bar | Chrome, Samsung Internet, Firefox, Edge and Brave. Other browsers are read in full. The last seen site counts while the bar is scrolled away. |
| While a skip request waits, matches are held where the partner cannot see them | They stay hidden however long it waits, appear if the partner declines or the person withdraws, and are deleted on approval. |
| A flag in a browser names the website (its host, never the full address) | The partner can tell one page from another. Asked for by the owner. |
| An app or site that sounds like a bank gets one suggestion to ask for a skip | Nothing is skipped on a guess. |
| Google sign-in, and a Google account is the one that lasts | An email account can merge into it and keep its password; nothing unlinks Google. Firebase hides whether an email exists, so the app offers to keep the password after Google replaces it (it remembers `hasPassword` on the user). |
| An unanswered request reminds the partner after 4 hours, 1 day and 4 days | Apps and sites only. Then it stops. |
| Explicit context makes a match High; harmless context lowers it one level | Nothing is hidden, and the list's own level is kept on the record. |
| Partners own the alert level and word weights | The monitored person can only suggest, so neither can be used to dodge. |
| Setup offers "accountable to each other" (default) or "I only hold my partner accountable" | The second phone is not read. Switching to it after monitoring tells the partner. When mutual, one code links both ways. |
| Records are deleted 14 days after the partners saw them, or after 90 days unseen; daily counts stay | Storage and privacy. Only the server's settings or a `plans/{uid}` entry can turn it off, so it cannot be used to hide anything. What a waiting request holds stays. Opening a person's page counts as seeing. |
| App name and time are recorded whenever monitoring is on | Including skipped apps, so nothing is invisible. Kept apart from events, in `usage`. |
| Extra words are hand-picked from the CC0 LDNOOBW V2 list | No credit required. The whole list would flood the partner with false alarms. |
| Beta builds log screen text on the phone only, newest 20 MB, password fields skipped | Needed to tune matching. It never leaves the phone by itself, can be turned off under Account, and is erased on sign-out. |
| Breaks are recorded with start and end | So a timeline can show them. Force stop, reinstall and interruption are only known once the app runs again; the worker covers the silence meanwhile. |
| Word hidden until tapped | Reading the record should not repeat the exposure. |
| Nobody can edit or delete events | The person being monitored must not be able to tidy the record. Account deletion and partner removal go through the worker, which tells the partner first. |
| Text only, no images | Smaller and more private. |
| Word list is the 117-row list from the old repository | The list that shipped before held test words. It includes mild entries such as "kiss" that may be noisy. |
| Package stays `com.example.stayaccountable` | It matches the existing Firebase app. A store release needs a real name. |

## Known gaps
- A push sent with the service account reached a phone, but the full path (a stopped phone to the partner's notification) has not been tried on the live project.
- A partner who only uses Windows gets no notifications.
- Android reboot and true offline behaviour have not been tested. Nothing has been tested on a real phone since the rewrite.
- The Windows tray window has not been tried by hand, and it has no installer. Its picture check has not been run on an unlocked screen. It records time in each program, not counting the lock screen or 10 minutes with no key or mouse.
- Desktop sign-in may be refused if the Firebase API key is restricted to Android.
- Anyone signed in as the monitored person can post false "healthy" check-ins with their own tools. Guarding against that needs device attestation.
- No privacy policy yet, and Google Play's rules on partner monitoring are unresolved, so distribute by direct install.

## Checking pictures
Every 10 seconds with the screen on (30 until 2026-12-29), in apps whose text is read, a picture of the screen goes to a 3.4 MB classifier on the phone and is then dropped. A flag holds only the app, time and score, at most once per app and severity in five minutes. A partner chooses the sensitivity. Flags start at 0.2 (most sensitive, the default), 0.3 (middle) or 0.9 (least sensitive), medium below 0.9 and high from 0.9. On 575 adult swimsuit listing photos the three flag 78%, 66% and 3% of worn ones and 16%, 9% and none of unworn ones. On adult catalogue photos of underwear and swimwear, 49% scored 0.2 or more and 10% 0.9 or more; on everyday photos, 2% and none. Skipped apps and sites are never pictured. Protected windows, such as a browser's private mode, give no picture.

Since 2026-12-29 a match under 0.9 counts only when the screen also has a word from the list other than the affection words; six faint matches that day, none real, had no such word. Such a match is still recorded, marked unsupported, and never counts or alerts. Older records are judged by the words in the same entry. Each picture flag keeps one short line of its screen's text (the one the context model ranks highest), cleaned like other excerpts, so a partner has some context. All screen text is not stored.

## Windows judging

The Windows program uses the phone's own models, rules and record format: the words around a match with private-looking text removed, the context label and level, and a picture check of the window in front every 10 seconds at the partner's sensitivity. Models run on the computer. A picture is held in memory, scored and dropped. Password managers, bank websites and our own site are neither read nor pictured. Windows has no skip requests, so only those built-in lists apply. With nobody at the computer for 10 minutes, an unchanged screen is not flagged again.

## Removing a device
Only a partner can remove one (for a wiped or replaced device), so the monitored person cannot hide a device. Removing ends its open Missing spell. If it checks in again it returns. The record of what it saw stays.

## Google sign-in on Windows
The program opens our own page, `desktop.html`, which signs in with Google and posts the token back to the program on the same computer. No separate desktop OAuth client or secret is needed.

## Several devices on one account

Each device has its own Missing spells and its own alert cooldown: activity on one never ends another's spell or swallows its alert. Alerts and the partner's screens name the device once there is more than one.

## One entry per screen (2026-12-28)

What is found on a screen is recorded as one entry: the strongest item, plus half the second and a quarter of the third, up to 10. Repeats add nothing, items judged harmless add nothing unless they are the strongest, and words and pictures are scored together. The entry stays open 30 seconds from the first find, so alerts are that much later.

Not everything found is recorded (2026-12-29, after a day of flags of which only one was real). A screen scoring under 4 is dropped: swimwear and affection words alone, and a medium word the model judged harmless. A word that appears only in a web address path or a random code is ignored, because nothing on the page shows it.

Each entry also keeps a sketch of the screen at the first find, on Android and Windows: up to 100 blocks (64 across, 128 down), each saying what it was (text with its lines, picture, button, field or card) and nothing of what it held, plus where the flagged words sat. At most about 500 bytes, no picture. A screen read from a picture (Samsung Internet) sketches only the text it read, games and video give nothing, and a page still loading is sketched as far as it had got. Muse and Claude chose this over grey boxes and over a blurred screenshot.
