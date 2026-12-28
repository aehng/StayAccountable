# StayAccountable

StayAccountable is accountability software for two people. It reads the text on your screen, records when a word from a list appears, and shows that record to a partner you chose. If monitoring stops for any reason (permission removed, signed out, app removed, phone gone quiet), the partner gets a notification on their phone.

It does not stop you from uninstalling it. The point is that your partner finds out.

## What is here

| Folder | What it is |
|---|---|
| `app/` | Android app (Kotlin) |
| `windows/` | Windows tray app (.NET 8) |
| `engine/` | Matching engine used by Android |
| `spec/` | Matching rules, shared test cases and the word list. Both engines must pass the same cases. |
| `backend/` | Firestore security rules, and the Cloudflare Worker that sends the alerts |
| `docs/` | How to build, test and deploy, and the decisions made |

## What is recorded

For each match: the word, its severity, the app, the time, up to eight words either side (numbers, email addresses, web paths and likely passwords removed), a short outline of where it sat, and an on-phone model's guess at whether the context is explicit. The rest of the screen text is never sent. Password, banking and payment apps, banking websites, and apps or sites a partner approves, are not read. There is no way to pause reading by hand. Which app is in front and for how long is recorded whenever monitoring is on, including for those apps. In beta (debug) builds the phone also keeps a tuning log of screen text in the app's private storage; see `docs/development.md`. The partner sees severity, app, time and the guess, and taps to show the word and the words around it. Every half minute a picture of the screen is also checked on the phone for explicit images (a 3.4 MB model) and thrown away; a hit records only the app, the time and the score. No screenshot is ever saved or sent. Samsung Internet hides its pages from apps, so there a picture of the screen is read on the phone and thrown away at once.

## Getting started

See [docs/development.md](docs/development.md). The same document explains how to deploy the backend.
