# StayAccountable

StayAccountable is accountability software for two people. It reads the text on your screen, records when a word from a list appears, and shows that record to a partner you chose. If monitoring stops for any reason (paused, permission removed, signed out, app removed, phone gone quiet), the partner gets a notification on their phone.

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

For each match: the word, its severity, the app and the time. Screen text is never sent. In beta (debug) builds the phone also keeps a tuning log of screen text in the app's private storage; see `docs/development.md`. The partner sees severity, app and time, and taps to show the word.

## Getting started

See [docs/development.md](docs/development.md). The same document explains how to deploy the backend.
