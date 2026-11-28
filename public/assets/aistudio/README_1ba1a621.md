# Rider Bol (Android)

A hands-free voice assistant for delivery riders that works directly with the rider apps: Zomato, Swiggy, Zepto, Swish and Rapido. Native Android, Kotlin, Jetpack Compose. One folder per module.

## Modules

| Folder | Status | What it is |
|---|---|---|
| `app` | built | Thin shell that hosts the modules (tabs: Profile, Connector) |
| `profile` | built | Rider profile: language, apps ridden, mileage, tank, petrol price, auto-accept rule. Saved on the phone |
| `connector` | step 1 built | Inspector: records what the chosen apps show (notifications and screens) so the real adapters can be written. Adapters for the five apps come next |
| `voice-engine`, `intents`, `order-brief`, `order-asking`, `competition`, `ride-plan`, `vehicle-health`, `safety-and-noise`, `earnings` | not built | Folder with a README saying what each does and which part of the web prototype to port |

The web prototype (the Docker version for the hackathon) already has working logic for every not-built module. It is the reference to port from.

## Open it

1. Install Android Studio (Koala or newer) and let it install the Android SDK (API 34).
2. File > Open > choose this folder (`rider-bol-android`). Wait for Gradle sync.
3. If Android Studio says the Gradle wrapper is missing, accept its offer to use Gradle 8.7, or run `gradle wrapper --gradle-version 8.7` once in this folder.
4. Plug in an Android phone with USB debugging on and press Run.

## Use the Inspector (this unlocks the real adapters)

1. Open the Connector tab. Tap **Notification access** and turn on Rider Bol. Tap **Accessibility** and turn on Rider Bol connector.
2. Tick only the delivery apps you want to inspect. Nothing is recorded for any other app.
3. Open those apps and go through a normal order as a real rider with a real account.
4. Return to Rider Bol, tap **Share log**, and send it. It lists the notification texts, button names, screen ids and layout of each app. The adapters (read the order, press Accept) are written from it.

Everything stays on the phone until you choose to share it. Tap **Clear** to delete it. Check the log for personal details (customer names, phone numbers, addresses) before you share it, and remove them.

## Not verified yet

This code was written without an Android SDK, so it **has not been compiled or run**. Expect to fix small build errors on the first Gradle sync. Send me the exact errors and I will correct them.

## Real-world limits

- Rider apps are only usable with an onboarded rider account, so a rider has to run the Inspector.
- Reading and pressing buttons in other apps may break a platform's terms and can get a rider's account blocked. Check each platform's terms first, and prefer a partnership or an official API.
- Google Play restricts how accessibility services may be used. The app may need a declaration to be published, or may have to be shared outside the Play Store.
- Apps change their screens, so each adapter needs maintenance.
