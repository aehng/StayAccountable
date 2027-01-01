# Build, test, deploy

## Needed
- Android Studio (its bundled JDK is enough; set `JAVA_HOME` to its `jbr` folder)
- `app/google-services.json` from the Firebase console (not committed)
- .NET 8 SDK for the Windows app
- Node 22 or newer for the backend

The Windows app carries the phone's models, from `app/src/main/assets`. The model library needs a recent Visual C++ runtime; the build copies it from
Visual Studio or the Build Tools when installed, and otherwise the program asks for the redistributable.

## Tests
```
./gradlew :engine:test
dotnet test windows/Engine.Tests
cd backend && npm install && npm test          # rules and alert worker, against the emulators
dotnet test windows/App.Tests    # the two cloud tests run only while the emulators are up
```

## Run against local emulators (no real data)
```
cd backend && npm run emulators
./gradlew :app:assembleDebug -PfirebaseEmulator=true
adb reverse tcp:9099 tcp:9099 && adb reverse tcp:8080 tcp:8080
adb install -r app/build/outputs/apk/debug/app-debug.apk
dotnet run --project windows/App -- --emulator
```
`backend/test/partner.js` acts as the second person: `node test/partner.js <invite code>`, then `node test/partner.js show`.

To run the alert worker against the same emulators (push itself needs a real service account):
```
cd backend/worker && npm install
npx wrangler dev --test-scheduled --var FIRESTORE_EMULATOR_HOST:127.0.0.1:8080 --var FIREBASE_AUTH_EMULATOR_HOST:127.0.0.1:9099
curl http://127.0.0.1:8787/__scheduled      # one pass
```

## Tuning log (debug builds)
One JSON line per changed screen: time, app, node count, read time in ms, matched words and the text. To copy it off a test phone (it contains everything that was on screen, so handle it accordingly and never commit it):
```
adb exec-out run-as com.example.stayaccountable cat files/tuning/previous.jsonl files/tuning/current.jsonl > tuning.jsonl
```

## Google sign-in
The provider is on in Firebase, and each signing certificate's SHA-1 and SHA-256 must be registered with the Android app, then `app/google-services.json` downloaded again. Only the debug certificate of the current build machine is registered.

The Windows program signs in with Google through `backend/web/desktop.html`, so hosting must be deployed. With `--emulator` it expects the hosting emulator on port 5000.

## Web
`backend/web` is the partner's site, served by Firebase Hosting at https://stayaccountable-4830c.web.app (`npx firebase deploy --only hosting`). It reads its settings from `/__/firebase/init.json`, records nothing, and saves a `pushTokens/web-...` entry so the alert worker can push to it. So far it signs in, links with a code, turns on notifications and suggests the home screen; partner screens wait for the mockup.

## Judging context
`spec/eval/context-cases.tsv` holds labelled sentences. On a phone with a debug build:
```
adb shell am broadcast -n com.example.stayaccountable/.debug.ContextEvalReceiver
adb logcat -d -s ContextEval
```
Each line is expected label, model label, score and milliseconds. Detection events carry `snippet`, `where`, `context` and `score`. `context` is `likely`, `unclear` or `harmless` for a word, `picture` for a picture and `site` for a known adult website.

## Apps left unread and app use
`users/{uid}/allowed/{id}`: `target` (package or site), `name`, `kind`, `reason`, `requestedAt` from the owner; `approved`, `decidedBy`, `decidedAt` from a partner, once; or `withdrawnAt` from the owner while it waits; `endedAt` from either to end an approval. Requests are never removed. A request also writes a `status` event `allow_requested` with `request`, which the worker turns into `reminders/{uid}_{id}` (server only).
`users/{uid}/held/{id}`: a detection plus `request`. Written instead of an event while that request is waiting. A partner can read it only if the request was declined or withdrawn. The worker deletes it on approval.
`users/{uid}/words/{word}`: `severity` 0 to 10 (0 is off), `by`, `updatedAt`, written by partners. `users/{uid}/suggestions/{word}`: `severity`, `reason`, `createdAt` from the owner.
On a detection, `severity` is after context; `listed` is the list's level when it was lowered. Partners may add `fineAt`, `fineBy`.
A screen with two different health or anatomy words is held at Medium (`Severity.isHealthPage`): anatomy words count 7 at most, unless another word or a picture counts 5 or more. On one website the entry remembers it while scrolling. The Windows app does not use this yet.
`partners/{partnerUid}.preset`: `strict` (shown as High), `balanced` (Medium), `relaxed` (Low, the default) or `off`, set by that partner, says when flags alert them (`worker/src/visits.js`). `partners/{partnerUid}.alerts.breaks`: 0 (right away), 1 (daily summary, collected in `digests/` by the worker) or 2 (never), for Missing spells; the `high`, `medium` and `low` keys are only read to treat an old all-never choice as `off`.
Flags carry `visit`, a random ID shared by screens of one visit, and the worker adds `alerts.{partnerUid}` (`what`, `preset`, `why`). Open visits are in `visits/` (server only).
`returnCode`: an invite the partner made so the link goes both ways.
`users/{uid}.phone`: optional, for partners to call or text. `status` events `help` (with `message`) and `watch_only`.
`users/{uid}/stats/{day}`: `high`, `medium`, `low`, `breaks`, `breakMinutes`, `appMinutes`, in UTC days, written by the worker as it deletes records (`worker/src/retention.js`). `partners/{partnerUid}.seenAt` drives it. `plans/{uid}.keepHistory` (set in the Firebase console) keeps everything.
`users/{uid}/usage`: `app`, `from`, `to`. A long stretch is written every 10 minutes.

## Right or wrong on a flag (off by default)
A partner can answer each flag, change the answer or clear it. It is stored on the event (or held) document as `labels.{partnerUid}`: `right` and `at`. Whoever can read the flag can read it; only that partner writes it. It goes when the flag is deleted. Nothing else uses it yet. The Windows app lists no flags, so it has nothing to turn on.

To turn it on:
1. Deploy the database rules (`npx firebase deploy --only firestore`). Without them the answers are refused.
2. Web: set `FEEDBACK = true` in `backend/web/feedback.js` (one test expects `false`), then deploy hosting.
3. Phone: build with `-PflagFeedback=true`.

## Events a timeline can read
`users/{uid}/events` with `kind: status`. Monitoring is down from `access_lost`, `service_stopped`, `notifications_off` or `signed_out` until the next `monitoring`. `force_stopped`, `interrupted`, `phone_off` and `reinstalled` are recorded afterwards and carry `from` (start) and `at` (end). The worker writes `no_check_in` and `checking_in`, both with `from` = the last check-in.

`adb shell uiautomator dump` briefly detaches accessibility services, so avoid it while testing detection.

## Deploy (first done 2026-12-27)

Everything here fits the free plans: Firebase Spark for sign-in, data and push delivery, and a Cloudflare Worker that checks every minute and sends the alerts.

1. Create a free account at https://dash.cloudflare.com/sign-up.
2. In the Firebase console, open Project settings, then Service accounts, and choose "Generate new private key". This file can read and change everything in the project: keep it out of the repository and delete it after step 4.
3. Deploy the database rules and indexes (this replaces the current rules):
   ```
   cd backend
   npx firebase login
   npx firebase deploy --only firestore --project stayaccountable-4830c
   ```
4. Give the worker the key and deploy it (PowerShell, from `backend/worker`):
   ```
   npm install
   npx wrangler login
   Get-Content -Raw C:\path\to\key.json | npx wrangler secret put FIREBASE_SERVICE_ACCOUNT
   npx wrangler deploy
   ```

`npx wrangler tail` shows what each run does. Records made by the old app (`users/{uid}/logs`) are not read by the new one.

### Free plan limits to know
- One run may make 50 outgoing requests, so a large backlog is sent over several minutes.
- A run gets 10 ms of CPU time (waiting does not count). Check `wrangler tail` or the dashboard if alerts stop.

## Screens

The app's tabs are `MainActivity`; a watched person is `PersonActivity`; this phone's own pages are `PhoneActivity`. The web partner screens are `backend/web/app.js` and follow them. "Missing" is one constant in each (`ui/Style.kt`, `app.js`), and its colours are the `missing_*` values in `colors.xml` and `--missing-*` in `style.css`. The week chart's rules are `engine/.../Timeline.kt` and `backend/web/timeline.js`, with matching tests.

To check the web against local emulators, serve `backend/web` with a copy of `/__/firebase/init.json` and open it on `localhost` with `?emulator` (auth 9199, Firestore 8180).
