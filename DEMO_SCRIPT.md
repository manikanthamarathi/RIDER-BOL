# Rider Bol — 2 Min 45 Sec YouTube Demo Script (Under 3-Min Limit)

- **Target Length:** 2 minutes 40 seconds
- **Format:** Screen recording (Docker prototype at `http://localhost:3000` + Android phone/emulator clip if available) with clear voiceover.

---

## [0:00 – 0:25] Hook & The Real-World Problem
- **Visual:** Show Rider Bol main cockpit (`http://localhost:3000`) running cleanly via `docker compose up` with the green **"NO SECRET KEYS REQUIRED — Offline Engine Active"** banner visible.
- **Voiceover:**
  "Over 10 million Indian delivery riders on Blinkit, Zomato, Swiggy, and Zepto check incoming orders while riding a two-wheeler in traffic. They have 20 seconds to calculate fuel cost, read an English screen, and swipe Accept safely. Meet **Rider Bol** — a hands-free, multilingual voice co-pilot built as a native Android app with a one-command Docker live prototype that runs with zero API keys."

## [0:25 – 1:05] Zero-Touch "Rider Bol" Wake-Up & Live Blinkit Screen Inspection
- **Visual:**
  1. Switch the live delivery screen panel to **Blinkit Offline**.
  2. Click the Voice Orb (or tap the quick demo chip) and say: **"Rider Bol, which screen is this?"**
  3. Hear Rider Bol reply aloud that you are on Blinkit Offline Home.
  4. Say: **"Rider Bol, go online"** -> Watch the Blinkit partner screen flip from **OFFLINE** to **ONLINE — Nearby Dark Stores Radar**.
  5. Say: **"Rider Bol, which store is near?"** -> Hear it announce *Indiranagar 100ft Dark Store (0.6 km, High Demand +₹15 surge)*.
- **Voiceover:**
  "Without touching the screen, a rider says 'Rider Bol' to inspect their live Blinkit screen, slide Go Online, and hear which dark store has surge demand right now."

## [1:05 – 1:50] Deterministic Offline Profit Scorer & Bike-Safe Confirmation
- **Visual:**
  1. Switch to **Blinkit Offer (#BLK-9412 · ₹78)** and toggle Fuel between **Petrol Bike** and **Electric Scooter** to show instant net-pay & ₹/km recalculation.
  2. Say: **"Rider Bol, tell me about the order"** -> Hear the 0–100 Competition Score (`Accept Fast`), fuel cost, and net profit spoken aloud.
  3. Say: **"Accept"** -> Show the **Mandatory Bike-Safe Confirmation** (*"Say YES to confirm or NO to cancel"*).
  4. Say **"YES"** -> Screen moves to **At Pickup**, and then say **"Delivered"** -> **"YES"** -> Watch the **Offline Shift Ledger** immediately increment completed orders and net profit, with customer phone/OTP/flat automatically masked (`[PHONE MASKED]`).
- **Voiceover:**
  "Rider Bol computes real net profit after fuel and an objective 0–100 score 100% offline. Every order action requires spoken YES/NO confirmation so road noise never triggers an accidental accept, and every customer phone number and OTP is automatically scrubbed before saving to our offline Room database."

## [1:50 – 2:20] 12 Indian Languages + Two-Way Customer Translator
- **Visual:**
  1. Open the Language selector (showing all 13 loaded Android JSON banks: Kannada, Hindi, Hinglish, Tamil, Telugu, Malayalam, Bengali, Marathi, Gujarati, Punjabi, Odia, Assamese, English).
  2. Use the **Two-Way Customer Translator** (e.g., *"I am at your gate"* -> Kannada or Hindi) and click **Translate & Speak**.
- **Voiceover:**
  "Rider Bol loads our 12 Indian language + Hinglish intent phrase banks directly from the Android project assets, and translates quick customer updates aloud in seconds."

## [2:20 – 2:40] Wrap-Up & Architecture
- **Visual:** Briefly pan over the GitHub repo structure (`docker-compose.yml`, `app/src/main/java/com/example/...`, `PITCH_DECK.md`).
- **Voiceover:**
  "One `docker compose up` starts the full interactive prototype on port 3000 with zero secret keys, backed by our complete Kotlin + Jetpack Compose Android codebase. Safer rides, higher net earnings — that's **Rider Bol**."
