# Rider Bol — Hands-Free Multilingual Delivery Co-Pilot

**Rider Bol** is a hands-free multilingual voice co-pilot for Indian delivery riders (Blinkit, Zomato, Swiggy, Zepto, Rapido, Ola, Uber). It includes both:
1. **One-Command Docker Interactive Prototype (`http://localhost:3000`)** — launches immediately with **zero `.env` file and zero secret keys**, sharing the exact multilingual intent phrase banks (`app/src/main/assets/intents/*.json`) and delivery adapters (`app/src/main/assets/adapters/*.json`) from the Android app.
2. **Native Android Application (Kotlin + Jetpack Compose + Room v4 + Accessibility/Notification Services + Firebase AI Logic)** in `/app`.

---

## Quick Start (One Command — No API Keys Required)

```bash
docker compose up --build
```

Then open **`http://localhost:3000`** in your browser.

- **No `.env` file needed:** The app starts and displays its full interactive Rider Bol cockpit without any secret keys or `.env` file.
- **Optional environment variables:** See `.env.example` for placeholder values (`PORT`, optional `GEMINI_API_KEY`, optional `MAPS_API_KEY`). When `GEMINI_API_KEY` is not set, Rider Bol clearly displays an offline status notice and runs its complete deterministic voice, wake-word, live screen inspector, net-pay competition scorer, translator, and PII-masked shift ledger offline.
- **Health check:** `GET http://localhost:3000/health`

---

## Key Features Working Today

- **Hands-Free "Rider Bol" Wake-Word & Speech-to-Text**:
  - **Android:** Zero-clip direct continuous `SpeechRecognizer` foreground service (`VoiceForegroundService.kt`) with instant partial-result wake commit, Android 13+ on-device speech failover, recognizer watchdog, partial WakeLock, and phonetic/Levenshtein Indian-accent tolerance (`WakeWordMatcher.kt`).
  - **Docker Web Prototype:** Live browser Web Speech API microphone + spoken TTS replies, optional `"Rider Bol"` wake-word gate, one-tap voice demo chips, and typed command bar fallback.
- **12 Indian Languages + Hinglish (`app/src/main/assets/intents/*.json`)**: Kannada, Hindi, Tamil, Telugu, Malayalam, Marathi, Bengali, Gujarati, Punjabi, Odia, Assamese, English (India), and Hinglish.
- **Blinkit & Multi-App Live Screen Inspector (`LiveScreenInspector.kt`)**: Detects offline/online status, nearby dark stores with distance & surge badges, incoming offers, pickup, and drop screens — answering *"Which screen is this?"*, *"Which store is near?"*, *"Tell me about the order"*, and executing *"Go online"* / *"Go offline"* / *"Accept"* / *"Decline"*.
- **Deterministic Offline Net-Pay & Competition Scorer (`CompetitionScorer.kt`)**: Computes fuel cost (Petrol/CNG/EV), real net profit, ₹/km, hourly earnings pace, and a 0–100 score (`Accept Fast`, `Borderline`, `Skip & Wait`) with zero API calls.
- **Offline Room v4 Delivery Database & Automatic PII Masking (`RiderDatabase.kt`, `RiderEntities.kt`)**: Normalized tables for `delivery_order_details`, masked `delivery_customer_info`, and `delivery_status_history`. Phone numbers, OTPs, flat numbers, and pincodes are scrubbed automatically.
- **Bike-Safe Mandatory Confirmation**: Voice confirmation (`"Say YES or NO"`) before executing Accept, Decline, or Delivered.

---

## Hackathon Submission Docs

- **Pitch Deck (Text-First, ready for PDF export):** [`PITCH_DECK.md`](./PITCH_DECK.md)
- **Under-3-Minute Demo Video Script:** [`DEMO_SCRIPT.md`](./DEMO_SCRIPT.md)
- **Environment Variable Placeholders:** [`.env.example`](./.env.example)

---

## Native Android Build & Unit Tests

```bash
gradle assembleDebug
gradle :app:testDebugUnitTest --tests com.example.RiderBolEngineUnitTests
```

---

## Permissions Summary (Android)

| Permission / Service | Purpose |
| --- | --- |
| `RECORD_AUDIO` | Hands-free Speech-to-Text via Android `SpeechRecognizer` |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MICROPHONE` + `WAKE_LOCK` | Keeps hands-free voice listening reliable over delivery apps |
| `POST_NOTIFICATIONS` | Persistent hands-free status & Stop button on Android 13+ |
| `ACCESS_COARSE_LOCATION` | Optional city detection for fuel rate & weather |
| `INTERNET` + `ACCESS_NETWORK_STATE` | Optional Firebase AI Logic (Gemini) & Open-Meteo weather |
| `NotificationListenerService` & `AccessibilityService` | Opt-in live delivery screen scanning & hands-free actions |
