'use strict';

const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = Number(process.env.PORT) || 3000;
const HOST = '0.0.0.0';
const PUBLIC_DIR = path.join(__dirname, 'public');
const ASSETS_DIR = path.join(__dirname, '..', 'app', 'src', 'main', 'assets');

const RAW_GEMINI_KEY = (process.env.GEMINI_API_KEY || '').trim();
const AI_KEY_CONFIGURED =
  RAW_GEMINI_KEY.length > 10 &&
  !RAW_GEMINI_KEY.toUpperCase().includes('YOUR_') &&
  !RAW_GEMINI_KEY.toUpperCase().includes('PLACEHOLDER');

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon'
};

// ---------------------------------------------------------------------------
// Load real Android asset phrase banks (12 Indian languages + Hinglish)
// and delivery platform adapters (Blinkit, Zomato, Swiggy, Zepto, etc.)
// ---------------------------------------------------------------------------
function loadJsonDirectory(subDir) {
  const dirPath = path.join(ASSETS_DIR, subDir);
  const items = [];
  try {
    if (!fs.existsSync(dirPath)) return items;
    const files = fs.readdirSync(dirPath).filter((f) => f.endsWith('.json')).sort();
    for (const file of files) {
      try {
        const raw = fs.readFileSync(path.join(dirPath, file), 'utf8');
        items.push({ file, data: JSON.parse(raw) });
      } catch (_) {
        // Ignore malformed single asset file
      }
    }
  } catch (_) {
    // Graceful empty fallback if assets are unavailable
  }
  return items;
}

const LOADED_INTENTS = loadJsonDirectory('intents');
const LOADED_ADAPTERS = loadJsonDirectory('adapters');

// ---------------------------------------------------------------------------
// Wake-word matcher (mirrors Kotlin WakeWordMatcher.kt phonetic tolerance)
// ---------------------------------------------------------------------------
const WAKE_ALIASES = [
  'rider bol', 'rider bolo', 'rider ball', 'rider bowl', 'rider bold',
  'rider goal', 'rider poll', 'rider pole', 'rider call', 'rider bro',
  'rider bo', 'ride a ball', 'raider bol', 'radar bol', 'writer bol',
  'hey rider', 'ok rider', 'okay rider', 'hello rider', 'suno rider',
  'ರೈಡರ್ ಬೋಲ್', 'ರೈಡರ್ ಬಾಲ್', 'राइडर बोल', 'राइडर बॉल',
  'ரைடர் போல்', 'రైడర్ బోల్', 'റൈഡർ ബോൾ'
].sort((a, b) => b.length - a.length);

const GREETING_PREFIXES = ['hey', 'ok', 'okay', 'hi', 'hello', 'oye', 'suno', 'bro', 'bhai'];

function matchWakeWord(transcript) {
  const normalized = String(transcript || '')
    .toLowerCase()
    .replace(/[,!?.:;।]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();

  if (!normalized) {
    return { matched: false, wakeOnly: false, command: '' };
  }

  for (const alias of WAKE_ALIASES) {
    const escaped = alias.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const regex = new RegExp(`(?:^|\\s)(?:(?:${GREETING_PREFIXES.join('|')})\\s+)?${escaped}(?:\\s|$)`);
    const found = regex.exec(normalized);
    if (found) {
      const after = normalized.slice(found.index + found[0].length).trim();
      const before = normalized.slice(0, found.index).trim();
      const command = after || (before && !GREETING_PREFIXES.includes(before) ? before : '');
      return {
        matched: true,
        wakeOnly: !command,
        command
      };
    }
  }

  return { matched: false, wakeOnly: false, command: normalized };
}

// ---------------------------------------------------------------------------
// PII Sanitizer (mirrors Kotlin RiderRepository.sanitizePersonalInfo)
// ---------------------------------------------------------------------------
function sanitizePii(text) {
  return String(text || '')
    .replace(/(?:\+91[\s-]?)?[6-9]\d{9}\b/g, '[PHONE MASKED]')
    .replace(/\b(?:otp|pin|code)\s*[:#-]?\s*\d{4,6}\b/gi, '[OTP MASKED]')
    .replace(/\b\d{6}\b/g, '[PINCODE MASKED]')
    .replace(/\b(?:flat|apt|house|door|floor)\s*(?:no\.?|#)?\s*[a-z0-9/-]+/gi, '[ADDRESS MASKED]');
}

// ---------------------------------------------------------------------------
// Deterministic Offline Net-Pay & Competition Scorer (mirrors CompetitionScorer.kt)
// ---------------------------------------------------------------------------
function scoreOrderOffline(order, vehicle) {
  const grossPayout = Math.max(0, Number(order.grossPayoutInr) || 0);
  const pickupKm = Math.max(0, Number(order.pickupDistanceKm) || 0);
  const dropKm = Math.max(0, Number(order.dropDistanceKm) || 0);
  const totalKm = Math.max(0.2, pickupKm + dropKm);
  const etaMinutes = Math.max(1, Number(order.etaMinutes) || 12);
  const competingRiders = Math.max(0, Number(order.competingRiders) || 3);

  const fuelPrice = Number(vehicle.fuelPricePerUnit) || 103;
  const mileage = Math.max(5, Number(vehicle.mileageKmPerUnit) || 45);
  const fuelCostInr = Number(((totalKm / mileage) * fuelPrice).toFixed(1));
  const netProfitInr = Number((grossPayout - fuelCostInr).toFixed(1));
  const netPerKm = Number((netProfitInr / totalKm).toFixed(1));
  const netPerHour = Math.round((netProfitInr / etaMinutes) * 60);

  let score = 50;
  if (netPerKm >= 18) score += 28;
  else if (netPerKm >= 13) score += 18;
  else if (netPerKm >= 9) score += 8;
  else score -= 18;

  if (pickupKm <= 1.0) score += 12;
  else if (pickupKm <= 2.0) score += 5;
  else score -= 10;

  if (etaMinutes <= 18) score += 8;
  else if (etaMinutes >= 32) score -= 10;

  if (competingRiders >= 6) score += 6; // High competition -> accept faster if profitable
  score = Math.max(5, Math.min(99, Math.round(score)));

  let verdict = 'Borderline';
  let verdictTone = 'amber';
  if (score >= 72) {
    verdict = 'Accept Fast';
    verdictTone = 'green';
  } else if (score < 48) {
    verdict = 'Skip & Wait';
    verdictTone = 'red';
  }

  return {
    grossPayoutInr: grossPayout,
    fuelCostInr,
    netProfitInr,
    totalKm: Number(totalKm.toFixed(1)),
    netPerKm,
    netPerHour,
    score,
    verdict,
    verdictTone,
    explanation:
      `${verdict} (${score}/100): Net Rs ${netProfitInr} after Rs ${fuelCostInr} fuel ` +
      `for ${totalKm.toFixed(1)} km (Rs ${netPerKm}/km, ~Rs ${netPerHour}/hr).`
  };
}

// ---------------------------------------------------------------------------
// Multilingual Intent Classifier (powered by actual assets/intents/*.json)
// ---------------------------------------------------------------------------
function classifyIntent(commandText, languageCode) {
  const lower = String(commandText || '').toLowerCase().trim();
  if (!lower) return 'wake_only';

  // Live screen inspection & Blinkit/delivery partner actions
  if (/(which screen|what screen|screen is this|kaun sa screen|kaunsa screen|yava screen|current screen)/.test(lower)) {
    return 'describe_screen';
  }
  if (/(which store|nearby store|nearest store|store is near|dark store|paas.*store|hattira.*store|high demand)/.test(lower)) {
    return 'nearby_stores';
  }
  if (/(go online|start shift|start duty|online ho ja|online aagu|duty chalu|come online)/.test(lower)) {
    return 'go_online';
  }
  if (/(go offline|end shift|stop duty|offline ho ja|offline aagu|duty band)/.test(lower)) {
    return 'go_offline';
  }

  // Search loaded language JSONs (selected language first, then en + hinglish + all)
  const prioritized = [
    ...LOADED_INTENTS.filter((x) => x.data.language === languageCode),
    ...LOADED_INTENTS.filter((x) => x.data.language === 'en' || x.data.language === 'hinglish'),
    ...LOADED_INTENTS
  ];

  const intentKeys = [
    'confirm_yes',
    'confirm_no',
    'undo',
    'accept',
    'decline',
    'picked_up',
    'delivered',
    'read_brief',
    'competition',
    'earnings',
    'pre_ride_plan',
    'navigate',
    'chat_customer',
    'call_customer',
    'sos'
  ];

  const seen = new Set();
  for (const bank of prioritized) {
    if (seen.has(bank.file)) continue;
    seen.add(bank.file);
    for (const key of intentKeys) {
      const phrases = bank.data[key];
      if (!Array.isArray(phrases)) continue;
      for (const phrase of phrases) {
        const clean = String(phrase || '').toLowerCase().trim();
        if (clean.length >= 2 && lower.includes(clean)) {
          return key;
        }
      }
    }
  }

  if (/(order|payout|profit|kitna|details|explain|brief)/.test(lower)) return 'read_brief';
  if (/(earn|today|shift|summary|total|ledger)/.test(lower)) return 'earnings';
  return 'general_copilot';
}

// ---------------------------------------------------------------------------
// Offline Multilingual Quick Replies & Human-like Speech Formatter
// ---------------------------------------------------------------------------
const QUICK_TRANSLATIONS = {
  at_gate: {
    en: 'I have reached your gate with your delivery.',
    hi: 'Main aapke gate par order lekar pahunch gaya hoon.',
    kn: 'Naanu nimma gate hattira order jote bandiddene.',
    ta: 'Naan ungal gate kitta order-udan vandhuvitten.',
    te: 'Nenu mee gate daggara order tho vachanu.',
    ml: 'Njan ningalude gate-il order-umaayi ethiyittundu.'
  },
  two_mins: {
    en: 'I am 2 minutes away from your location.',
    hi: 'Main 2 minute mein aapki location par pahunch raha hoon.',
    kn: 'Naanu 2 nimishadalli nimma location-ge bartiddene.',
    ta: 'Naan 2 nimidathil ungal idathukku varugiren.',
    te: 'Nenu 2 nimishallo mee location ki vastunnanu.',
    ml: 'Njan 2 minittinullil ningalude sthalathu ethum.'
  },
  cant_find: {
    en: 'Could you please share a landmark near your building?',
    hi: 'Kripya apni building ke paas ka koi landmark bata dijiye.',
    kn: 'Dayavittu nimma building hattira landmark heli.',
    ta: 'Thayavuseidhu ungal building pakkathu landmark sollungal.',
    te: 'Dayachesi mee building daggara landmark cheppandi.',
    ml: 'Dayavaayi ningalude building-inaduthulla landmark parayamo?'
  },
  traffic: {
    en: 'Slight traffic delay on the main road, reaching shortly.',
    hi: 'Main road par thoda traffic hai, jaldi pahunch raha hoon.',
    kn: 'Main road-nalli swalpa traffic ide, bega bartiddene.',
    ta: 'Main road-il konjam traffic ulladhu, seekiram varugiren.',
    te: 'Main road lo konchem traffic undi, tvaralo vastunnanu.',
    ml: 'Main road-il alpam traffic undu, udane etham.'
  }
};

const WAKE_GREETINGS = {
  en: 'Yes boss, Rider Bol is listening. Tell me what you need.',
  hi: 'Haan bhai, Rider Bol sun raha hai. Boliye kya karna hai?',
  hinglish: 'Haan boss, Rider Bol sun raha hai. Bolo kya check karna hai?',
  kn: 'Haan anna, Rider Bol kelta ide. Enu beku heli?',
  ta: 'Sollunga anna, Rider Bol kekkudhu. Enna pannanum?',
  te: 'Cheppandi anna, Rider Bol vintondi. Emi cheyyali?',
  ml: 'Parayu chetta, Rider Bol kelkkunnundu. Enthu venam?'
};

// ---------------------------------------------------------------------------
// Optional Gemini Call (ONLY if GEMINI_API_KEY is explicitly configured)
// ---------------------------------------------------------------------------
async function askOptionalGemini(promptText) {
  if (!AI_KEY_CONFIGURED || typeof fetch !== 'function') {
    return null;
  }
  try {
    const endpoint =
      `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${encodeURIComponent(RAW_GEMINI_KEY)}`;
    const response = await fetch(endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        contents: [{ parts: [{ text: promptText }] }],
        generationConfig: { maxOutputTokens: 140, temperature: 0.4 }
      })
    });
    if (!response.ok) return null;
    const json = await response.json();
    const text = json?.candidates?.[0]?.content?.parts?.[0]?.text;
    return text ? String(text).trim() : null;
  } catch (_) {
    return null;
  }
}

// ---------------------------------------------------------------------------
// Sample Live Screens (Blinkit, Zomato, Swiggy, Zepto)
// ---------------------------------------------------------------------------
const SAMPLE_SCREENS = {
  blinkit_offline: {
    id: 'blinkit_offline',
    appName: 'Blinkit Delivery Partner',
    appId: 'blinkit',
    subScreen: 'OFFLINE_HOME',
    online: false,
    screenLabel: 'Offline Home — Ready to Go Online',
    nearbyStores: [
      { name: 'Indiranagar 100ft Dark Store', distanceKm: 0.6, demand: 'High Demand · +Rs 15 surge' },
      { name: 'Domlur Express Hub', distanceKm: 1.2, demand: 'Medium Demand · Active' },
      { name: 'Koramangala 4th Block Store', distanceKm: 1.9, demand: 'Steady Orders' }
    ],
    activeOrder: null
  },
  blinkit_stores: {
    id: 'blinkit_stores',
    appName: 'Blinkit Delivery Partner',
    appId: 'blinkit',
    subScreen: 'NEARBY_STORES',
    online: true,
    screenLabel: 'Online — Nearby Dark Stores Radar',
    nearbyStores: [
      { name: 'Indiranagar 100ft Dark Store', distanceKm: 0.6, demand: 'High Demand · +Rs 15 surge' },
      { name: 'Domlur Express Hub', distanceKm: 1.2, demand: 'Medium Demand · Active' },
      { name: 'Koramangala 4th Block Store', distanceKm: 1.9, demand: 'Steady Orders' }
    ],
    activeOrder: null
  },
  blinkit_offer: {
    id: 'blinkit_offer',
    appName: 'Blinkit Delivery Partner',
    appId: 'blinkit',
    subScreen: 'INCOMING_OFFER',
    online: true,
    screenLabel: 'Incoming Order Offer — Blinkit',
    nearbyStores: [
      { name: 'Indiranagar 100ft Dark Store', distanceKm: 0.6, demand: 'High Demand · +Rs 15 surge' }
    ],
    activeOrder: {
      orderId: 'BLK-9412',
      platform: 'Blinkit',
      storeName: 'Indiranagar 100ft Dark Store',
      pickupArea: 'Indiranagar 100ft Rd',
      dropArea: 'HAL 2nd Stage',
      grossPayoutInr: 78,
      pickupDistanceKm: 0.6,
      dropDistanceKm: 2.8,
      etaMinutes: 14,
      itemCount: 12,
      paymentMode: 'Prepaid UPI',
      competingRiders: 4,
      customerAlias: sanitizePii('Rahul K. +91 9845012345 Flat 402 OTP 4829')
    }
  },
  zomato_offer: {
    id: 'zomato_offer',
    appName: 'Zomato Delivery',
    appId: 'zomato',
    subScreen: 'INCOMING_OFFER',
    online: true,
    screenLabel: 'Incoming Order Offer — Zomato',
    nearbyStores: [
      { name: 'Meghana Foods, Koramangala', distanceKm: 1.1, demand: 'Dinner Peak · +Rs 20' }
    ],
    activeOrder: {
      orderId: 'ZMT-5081',
      platform: 'Zomato',
      storeName: 'Meghana Foods',
      pickupArea: 'Koramangala 5th Block',
      dropArea: 'HSR Layout Sector 2',
      grossPayoutInr: 64,
      pickupDistanceKm: 1.1,
      dropDistanceKm: 4.5,
      etaMinutes: 26,
      itemCount: 3,
      paymentMode: 'Cash on Delivery (Rs 420)',
      competingRiders: 7,
      customerAlias: sanitizePii('Sneha M. 9900112233 House 18')
    }
  },
  blinkit_pickup: {
    id: 'blinkit_pickup',
    appName: 'Blinkit Delivery Partner',
    appId: 'blinkit',
    subScreen: 'ACTIVE_PICKUP',
    online: true,
    screenLabel: 'At Store Pickup — Order #BLK-9412',
    nearbyStores: [
      { name: 'Indiranagar 100ft Dark Store', distanceKm: 0.1, demand: 'Order Packed · Bay 3' }
    ],
    activeOrder: {
      orderId: 'BLK-9412',
      platform: 'Blinkit',
      storeName: 'Indiranagar 100ft Dark Store',
      pickupArea: 'Indiranagar 100ft Rd',
      dropArea: 'HAL 2nd Stage',
      grossPayoutInr: 78,
      pickupDistanceKm: 0.1,
      dropDistanceKm: 2.8,
      etaMinutes: 11,
      itemCount: 12,
      paymentMode: 'Prepaid UPI',
      competingRiders: 4,
      customerAlias: 'R**** K. ([PHONE MASKED])'
    }
  }
};

// ---------------------------------------------------------------------------
// HTTP Helpers
// ---------------------------------------------------------------------------
function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store'
  });
  res.end(body);
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    let body = '';
    req.on('data', (chunk) => {
      body += chunk;
      if (body.length > 256 * 1024) {
        reject(new Error('Payload too large'));
      }
    });
    req.on('end', () => {
      if (!body.trim()) return resolve({});
      try {
        resolve(JSON.parse(body));
      } catch (err) {
        reject(err);
      }
    });
    req.on('error', reject);
  });
}

function serveStatic(res, filePath) {
  const safePath = path.normalize(filePath).replace(/^(\.\.[/\\])+/, '');
  const fullPath = path.join(PUBLIC_DIR, safePath);
  if (!fullPath.startsWith(PUBLIC_DIR)) {
    res.writeHead(403);
    res.end('Forbidden');
    return;
  }
  fs.readFile(fullPath, (err, content) => {
    if (err) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Not found');
      return;
    }
    const ext = path.extname(fullPath).toLowerCase();
    res.writeHead(200, {
      'Content-Type': MIME_TYPES[ext] || 'application/octet-stream',
      'Cache-Control': 'no-cache'
    });
    res.end(content);
  });
}

// ---------------------------------------------------------------------------
// Main Request Router
// ---------------------------------------------------------------------------
const server = http.createServer(async (req, res) => {
  const parsedUrl = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
  const pathname = parsedUrl.pathname;

  if (req.method === 'GET' && pathname === '/health') {
    return sendJson(res, 200, {
      status: 'ok',
      app: 'Rider Bol',
      aiKeyConfigured: AI_KEY_CONFIGURED,
      loadedLanguages: LOADED_INTENTS.length,
      loadedAdapters: LOADED_ADAPTERS.length
    });
  }

  if (req.method === 'GET' && pathname === '/api/bootstrap') {
    return sendJson(res, 200, {
      appName: 'Rider Bol',
      aiKeyConfigured: AI_KEY_CONFIGURED,
      aiNotice: AI_KEY_CONFIGURED
        ? 'Gemini API key detected — hybrid online + offline voice copilot active.'
        : 'GEMINI_API_KEY not set — running full Rider Bol Offline Voice, Intent, Screen Inspector & Net-Pay Engine.',
      languages: LOADED_INTENTS.map((item) => ({
        code: item.data.language || item.file.replace('.json', ''),
        name: item.data.name || item.file.replace('.json', '')
      })),
      adapters: LOADED_ADAPTERS.map((item) => ({
        appId: item.data.appId || item.file.replace('.json', ''),
        displayName: item.data.displayName || item.file.replace('.json', ''),
        status: item.data.status || 'active',
        verified: Boolean(item.data.verified),
        actions: Object.keys(item.data.actions || {})
      })),
      screens: SAMPLE_SCREENS
    });
  }

  if (req.method === 'POST' && pathname === '/api/orders/score') {
    try {
      const body = await readJsonBody(req);
      const result = scoreOrderOffline(body.order || {}, body.vehicle || {});
      return sendJson(res, 200, result);
    } catch (err) {
      return sendJson(res, 400, { error: 'Invalid order payload' });
    }
  }

  if (req.method === 'POST' && pathname === '/api/translate') {
    try {
      const body = await readJsonBody(req);
      const phraseKey = body.phraseKey || 'at_gate';
      const targetLang = body.targetLang || 'en';
      const table = QUICK_TRANSLATIONS[phraseKey] || QUICK_TRANSLATIONS.at_gate;
      const translated = table[targetLang] || table.en;
      return sendJson(res, 200, {
        phraseKey,
        targetLang,
        translated,
        mode: AI_KEY_CONFIGURED ? 'hybrid' : 'offline'
      });
    } catch (err) {
      return sendJson(res, 400, { error: 'Invalid translation request' });
    }
  }

  if (req.method === 'POST' && pathname === '/api/voice-command') {
    try {
      const body = await readJsonBody(req);
      const rawTranscript = String(body.transcript || '').trim();
      const language = String(body.language || 'en');
      const requireWakeWord = Boolean(body.requireWakeWord);
      const screen = body.screen || SAMPLE_SCREENS.blinkit_offer;
      const vehicle = body.vehicle || { fuelPricePerUnit: 103, mileageKmPerUnit: 45 };
      const ledgerStats = body.ledgerStats || { completedCount: 4, netEarningsInr: 312 };

      const wake = matchWakeWord(rawTranscript);
      if (requireWakeWord && !wake.matched) {
        return sendJson(res, 200, {
          ignored: true,
          reason: 'Wake word "Rider Bol" not heard in standby mode.',
          wakeMatched: false
        });
      }

      if (wake.matched && wake.wakeOnly) {
        return sendJson(res, 200, {
          ignored: false,
          wakeMatched: true,
          intent: 'wake_only',
          spokenReply: WAKE_GREETINGS[language] || WAKE_GREETINGS.en,
          requiresConfirmation: false,
          screenAction: null,
          aiMode: AI_KEY_CONFIGURED ? 'gemini-ready' : 'offline-deterministic'
        });
      }

      const commandText = wake.matched ? wake.command : rawTranscript;
      const intent = classifyIntent(commandText, language);
      const activeOrder = screen.activeOrder || null;
      const score = activeOrder ? scoreOrderOffline(activeOrder, vehicle) : null;

      let spokenReply = '';
      let requiresConfirmation = false;
      let pendingAction = null;
      let screenAction = null;

      switch (intent) {
        case 'describe_screen':
          spokenReply =
            `You are on ${screen.appName} — ${screen.screenLabel}. ` +
            (activeOrder
              ? `Active offer ${activeOrder.orderId} pays Rs ${activeOrder.grossPayoutInr} (${score.verdict}, ${score.score}/100).`
              : screen.online
              ? `You are online and ${screen.nearbyStores?.[0]?.name || 'nearby store'} is ${screen.nearbyStores?.[0]?.distanceKm || 0.6} km away.`
              : 'You are currently offline. Say "Go online" to start receiving orders.');
          break;

        case 'nearby_stores': {
          const stores = screen.nearbyStores || SAMPLE_SCREENS.blinkit_stores.nearbyStores;
          const top = stores[0];
          const second = stores[1];
          spokenReply =
            `Nearest dark store is ${top.name} (${top.distanceKm} km, ${top.demand}).` +
            (second ? ` Next closest is ${second.name} at ${second.distanceKm} km.` : '');
          screenAction = 'SHOW_STORES';
          break;
        }

        case 'go_online':
          spokenReply = `Sliding Go Online on ${screen.appName}. You are now live and scanning nearby high-demand stores.`;
          screenAction = 'GO_ONLINE';
          break;

        case 'go_offline':
          spokenReply = `Setting ${screen.appName} to Offline. Safe rest, boss!`;
          screenAction = 'GO_OFFLINE';
          break;

        case 'read_brief':
        case 'competition':
          if (activeOrder && score) {
            spokenReply =
              `${activeOrder.platform} order ${activeOrder.orderId}: pickup from ${activeOrder.storeName} (${activeOrder.pickupDistanceKm} km), ` +
              `drop at ${activeOrder.dropArea} (${activeOrder.dropDistanceKm} km). ${score.explanation} Say Accept or Decline.`;
          } else {
            spokenReply = 'No active order offer on screen right now. Switch to an incoming Blinkit or Zomato offer to hear the profit brief.';
          }
          break;

        case 'accept':
          if (!activeOrder) {
            spokenReply = 'There is no incoming order on screen to accept right now.';
          } else {
            requiresConfirmation = true;
            pendingAction = 'ACCEPT';
            spokenReply = `Confirm Accept for ${activeOrder.platform} order ${activeOrder.orderId} (Net Rs ${score.netProfitInr})? Say YES to confirm or NO to cancel.`;
          }
          break;

        case 'decline':
          if (!activeOrder) {
            spokenReply = 'No active offer to decline right now.';
          } else {
            requiresConfirmation = true;
            pendingAction = 'DECLINE';
            spokenReply = `Confirm Decline for ${activeOrder.platform} order ${activeOrder.orderId}? Say YES to skip or NO to keep.`;
          }
          break;

        case 'picked_up':
          screenAction = 'PICKED_UP';
          spokenReply = 'Marked Picked Up in your offline ledger and delivery app. Starting route guidance to customer drop.';
          break;

        case 'delivered':
          requiresConfirmation = true;
          pendingAction = 'DELIVERED';
          spokenReply = 'Confirm Mark Delivered and add net payout to today\'s shift ledger? Say YES or NO.';
          break;

        case 'earnings':
          spokenReply = `Today so far: ${ledgerStats.completedCount} completed deliveries with Rs ${ledgerStats.netEarningsInr} net profit after fuel.`;
          break;

        case 'pre_ride_plan':
          spokenReply = 'Pre-ride check: Phone battery healthy, mild clear weather, ~140 km fuel range remaining. Indiranagar 100ft Blinkit Hub has +Rs 15 surge right now.';
          break;

        case 'sos':
          spokenReply = 'Emergency SOS shortcut ready — tap or confirm to dial 112 with your live GPS coordinates.';
          screenAction = 'SOS_ALERT';
          break;

        default: {
          const aiReply = await askOptionalGemini(
            `You are Rider Bol, a friendly, ultra-brief hands-free voice copilot for Indian delivery riders. ` +
            `Current screen: ${screen.appName} (${screen.screenLabel}). ` +
            `Active order: ${activeOrder ? JSON.stringify(activeOrder) : 'None'}. ` +
            `Answer in 2 short spoken sentences max. Rider asked: "${sanitizePii(commandText)}"`
          );
          if (aiReply) {
            spokenReply = aiReply;
          } else {
            spokenReply =
              `Offline Copilot ready (GEMINI_API_KEY not set): You are on ${screen.appName} — ${screen.screenLabel}. ` +
              `Try saying "Which store is near?", "Tell me about the order", "Go online", or "Accept".`;
          }
          break;
        }
      }

      return sendJson(res, 200, {
        ignored: false,
        wakeMatched: wake.matched,
        intent,
        commandText: sanitizePii(commandText),
        spokenReply,
        requiresConfirmation,
        pendingAction,
        screenAction,
        score,
        aiMode: AI_KEY_CONFIGURED ? 'gemini-online' : 'offline-no-key'
      });
    } catch (err) {
      return sendJson(res, 400, { error: 'Invalid voice command request' });
    }
  }

  // Static frontend routes
  if (req.method === 'GET') {
    const target = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
    return serveStatic(res, target);
  }

  res.writeHead(405, { 'Content-Type': 'text/plain; charset=utf-8' });
  res.end('Method Not Allowed');
});

server.listen(PORT, HOST, () => {
  console.log(`Rider Bol interactive prototype running on http://localhost:${PORT}`);
  console.log(`Loaded ${LOADED_INTENTS.length} language intent banks & ${LOADED_ADAPTERS.length} delivery adapters.`);
  console.log(`AI status: ${AI_KEY_CONFIGURED ? 'GEMINI_API_KEY configured' : 'No API key set (running 100% offline engine)'}`);
});
