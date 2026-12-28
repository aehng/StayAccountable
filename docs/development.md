# Build, test, deploy

## Needed
- Android Studio (its bundled JDK is enough; set `JAVA_HOME` to its `jbr` folder)
- `app/google-services.json` from the Firebase console (not committed)
- .NET 8 SDK for the Windows app
- Node 22 or newer for the backend

## Tests
```
./gradlew :engine:test
dotnet test windows/Engine.Tests
cd backend && npm install && (cd functions && npm install) && npm test
dotnet test windows/App.Tests    # the two cloud tests run only while the emulators are up
```

## Run against local emulators (no real data)
```
cd backend && npm run emulators
./gradlew :app:assembleDebug -PfirebaseEmulator=true
adb reverse tcp:9099 tcp:9099 && adb reverse tcp:8080 tcp:8080 && adb reverse tcp:5001 tcp:5001
adb install -r app/build/outputs/apk/debug/app-debug.apk
dotnet run --project windows/App -- --emulator
```
`backend/test/partner.js` acts as the second person: `node test/partner.js <invite code>`, then `node test/partner.js show`.

`adb shell uiautomator dump` briefly detaches accessibility services, so avoid it while testing detection.

## Deploy (not done yet)
1. In the Firebase console, move the project to the Blaze (pay as you go) plan. Scheduled functions need it.
2. `cd backend && npx firebase login`
3. `npx firebase deploy --only firestore,functions --project stayaccountable-4830c`
4. Install the "Trigger Email from Firestore" extension, collection `mail`, with an SMTP account to send from.

Step 3 replaces the project's current security rules. Records made by the old app (`users/{uid}/logs`) are not read by the new one.
