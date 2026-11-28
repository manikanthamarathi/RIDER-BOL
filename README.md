# Rider Bol — Hands-Free Multilingual Voice Co-Pilot (Android)

**Rider Bol** is a native Android (**Kotlin + Jetpack Compose, Material 3, `minSdk = 26`**) hands-free voice co-pilot designed for Indian delivery riders (Zomato, Swiggy, Zepto, Swish, Rapido) and cab/auto drivers (Ola, Uber). Riders speak in their own language to hear order briefs, net pay after fuel, competition scores, and pre-ride plans, confirm order actions by voice, and message customers without touching the screen while riding.

---

## What Is Real Today

- **Multilingual Voice Engine (`SpeechRecognizer` + `TextToSpeech`)**: Supports **12 Indian languages** (priority Kannada, Tamil, Telugu, Malayalam, Hindi; plus English, Marathi, Bengali, Gujarati, Punjabi, Odia, Assamese) plus **Hinglish**.
  - Spoken greeting previews automatically skip gracefully if a language's TTS voice pack is not installed and link straight to Android's TTS voice installer.
  - Spoken plain-language recovery messages for `"no speech"` and `"network needed"` errors, plus an offline speech pack installation hint.
- **Bike-Safe Hands-Free Controls**:
  - Dedicated microphone **Foreground Service** (`VoiceForegroundService`, `foregroundServiceType="microphone"`) with an ongoing notification and Stop button so voice sessions stay resilient with the screen off.
  - Start listening by tapping the audio-reactive orb, pressing a **headset/media button**, or pressing a **volume key** (`MainActivity.dispatchKeyEvent`).
  - Mandatory **voice confirmation** (`"Say yes or no"`) before executing **Accept**, **Decline**, **Delivered**, or sending a translated customer chat message.
  - **Auto-Accept** is **OFF by default**; when turned on and an order matches the rider's minimum net pay & max distance rules, Rider Bol announces the accept and opens a **10-second "Undo by voice"** countdown.
- **Editable JSON Intent Phrase Banks (`app/src/main/assets/intents/*.json`)**: One JSON file per language (12 languages + `hinglish.json`) so native speakers can review and refine voice commands without modifying Kotlin code.
- **Deterministic Offline Competition Scorer (`CompetitionScorer`)**: Computes an objective 0–100 score and verdict (`Accept Fast`, `Borderline`, `Skip & Wait`) offline from net pay/km, pickup distance, ETA, traffic, and competing riders. Gemini is called only afterwards for a natural spoken explanation, with an immediate offline fallback summary.
- **Firebase AI Logic (Gemini)**: Powers spoken order briefs, open-ended order Q&A, competition explanations, two-way rider↔customer chat translation, and end-of-day summaries via Firebase AI Logic + App Check (no client-side API key committed). Every AI call provides a clean offline fallback if the rider has no network.
- **On-Device Room Database**: Stores rider profile, vehicle/fuel rules, monitored & custom apps, order history, and sanitized Inspector logs locally on the phone. Customer names, phone numbers, OTPs, street/flat addresses, and pincodes are masked automatically and never persisted or uploaded.
- **Pre-Ride Readiness & Live Telemetry**: Real Android battery level/temperature/charging status, coarse-location city fuel-rate matching (with manual override and `"Approximate price, as of Nov 2026"` labels), live weather via Open-Meteo with heat/rain alerts, and remaining fuel range from tank capacity and mileage.
- **Rule-Driven Connector & Inspector**: Live `NotificationListenerService` and `AccessibilityService` gated behind an explicit plain-language consent dialog (including platform automation terms disclosure). Includes an installed-apps picker (Play-compliant `<queries>` — no `QUERY_ALL_PACKAGES`), manual package entry, PII-masked Share Log, and **Export Adapter Rules Draft (JSON)**.

---

## What Is Test / Demo Mode

- **Test Order (`TestAdapter`)**: Loads clearly labelled sample orders with a persistent **`TEST MODE`** banner on the Ride tab so riders and reviewers can test voice commands, net-pay calculations, competition scoring, confirmations, auto-accept undo, and Gemini Q&A without needing an active delivery partner account.
- **Demo OTP Login**: The onboarding auth screen validates rider name and a 10-digit Indian mobile number, followed by a clearly labelled **Demo OTP** step that accepts any 6 digits. Rider Bol does **not** request `RECEIVE_SMS`. Production SMS/phone auth is a documented later step.

---

## What Needs Real Rider-Account Logs

Platform adapters live in `app/src/main/java/com/example/connector/adapters/` (one file per app) and are driven by JSON rule files in `app/src/main/assets/adapters/`:

- `zomato.json`, `swiggy.json`, `zepto.json`, `swish.json`, `rapido.json`, `ola.json`, `uber.json` are honestly marked `"status": "needs_inspector_log"` with `"verified": false` and empty package/view IDs.
- No package names, view IDs, or screen strings have been guessed. Attempting to press a button on an unverified platform clearly reports `"not connected yet — needs Inspector log"`.
- **How to connect a real app**:
  1. Open the **Connector** tab, review and accept the disclosure, and enable Notification Access / Accessibility if desired.
  2. Pick the installed partner app from **Pick from Installed Apps** (or enter its package name) and toggle **Record Inspector Logs**.
  3. Receive a real offer screen on your own partner account, then tap **Export Adapter Rules Draft (JSON)** (auto-sanitized of phones, OTPs, names, and addresses) to populate that platform's adapter rule JSON.
  4. *Platform policy note*: Always check each platform's partner terms; official partner APIs are recommended for production scale.

---

## Permissions Summary

| Permission / Service | Why It Is Needed |
| --- | --- |
| `RECORD_AUDIO` | Hands-free voice commands via Android `SpeechRecognizer` |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MICROPHONE` | Keeps hands-free voice session reliable with a visible notification when the screen turns off |
| `POST_NOTIFICATIONS` | Displays the ongoing hands-free service notification on Android 13+ |
| `ACCESS_COARSE_LOCATION` | Optional one-tap city detection for approximate fuel prices & weather |
| `INTERNET` + `ACCESS_NETWORK_STATE` | Firebase AI Logic (Gemini) and Open-Meteo weather |
| `VIBRATE` | Haptic confirmation on every voice action and SOS alert |
| `NotificationListenerService` & `AccessibilityService` | Optional Connector/Inspector features; off by default and gated behind explicit user consent |

Not requested: `RECEIVE_SMS`, `READ_CONTACTS`, `CALL_PHONE`, `QUERY_ALL_PACKAGES`, or broad storage permissions. SOS uses `ACTION_DIAL` and `ACTION_SENDTO` so the rider stays in control.

---

## Build & Test

1. Open the project in Android Studio (AGP / Kotlin / JDK 17+) or build from the command line:
   ```bash
   ./gradlew assembleDebug
   ./gradlew :app:testDebugUnitTest
   ```
   *(No API keys or secrets are committed in this repository. Runtime Gemini calls use Firebase AI Logic configured via `app/google-services.json` + App Check.)*
2. Unit tests in `app/src/test/java/com/example/RiderBolUnitTests.kt` cover:
   - Fuel cost and net pay calculations across Petrol, CNG, and Electric
   - Remaining range calculation from tank capacity, fuel %, and mileage
   - Vehicle-vs-fuel rules and per-fuel valid bounds
   - Intent routing across all 12 Indian language JSON files + `hinglish.json`
   - PII masking (phones, OTPs, names, addresses, pincodes) & unverified adapter status
   - Deterministic offline competition scoring (`Accept Fast`, `Borderline`, `Skip & Wait`)

---

## AI Tools Disclosure

- **Development**: AI-assisted software engineering tools were used to help generate and refine the Android Kotlin/Compose codebase, JSON intent phrase templates, and unit tests.
- **Runtime AI**: Rider Bol uses **Firebase AI Logic (Gemini)** at runtime for spoken order briefs, rider Q&A, competition explanations, two-way rider/customer chat translation, and end-of-day earnings summaries, with deterministic offline logic and template fallbacks when offline.
