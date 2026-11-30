(() => {
  'use strict';

  const VEHICLES = {
    petrol: { label: 'Petrol Bike', fuelPricePerUnit: 103, mileageKmPerUnit: 45 },
    ev: { label: 'Electric Scooter', fuelPricePerUnit: 9, mileageKmPerUnit: 75 },
    cng: { label: 'CNG Auto', fuelPricePerUnit: 86, mileageKmPerUnit: 32 }
  };

  const LANG_TO_BCP47 = {
    en: 'en-IN',
    hinglish: 'en-IN',
    hi: 'hi-IN',
    kn: 'kn-IN',
    ta: 'ta-IN',
    te: 'te-IN',
    ml: 'ml-IN',
    mr: 'mr-IN',
    bn: 'bn-IN',
    gu: 'gu-IN',
    pa: 'pa-IN',
    or: 'or-IN',
    as: 'as-IN'
  };

  const state = {
    bootstrap: null,
    screens: {},
    currentScreenId: 'blinkit_offer',
    language: 'en',
    fuelKey: 'petrol',
    pendingAction: null,
    isListening: false,
    recognition: null,
    completedCount: 4,
    netEarningsInr: 312,
    ledger: [
      {
        orderId: 'BLK-9388',
        platform: 'Blinkit',
        status: 'DELIVERED',
        netInr: 74,
        summary: 'Indiranagar Dark Store -> Ulsoor · 2.6 km · Customer R*** ([PHONE MASKED])',
        time: '10:18 AM'
      },
      {
        orderId: 'ZMT-4972',
        platform: 'Zomato',
        status: 'DELIVERED',
        netInr: 86,
        summary: 'Truffles Koramangala -> BTM 2nd Stage · 3.8 km · Customer A*** ([PHONE MASKED])',
        time: '11:02 AM'
      }
    ]
  };

  // DOM References
  const el = {
    aiStatusPill: document.getElementById('ai-status-pill'),
    aiStatusText: document.getElementById('ai-status-text'),
    keyNoticeMessage: document.getElementById('key-notice-message'),
    languageSelect: document.getElementById('language-select'),
    fuelSelect: document.getElementById('fuel-select'),
    wakeModeToggle: document.getElementById('wake-mode-toggle'),
    ttsToggle: document.getElementById('tts-toggle'),
    micOrbBtn: document.getElementById('mic-orb-btn'),
    micStateLabel: document.getElementById('mic-state-label'),
    liveTranscript: document.getElementById('live-transcript'),
    confirmBox: document.getElementById('confirmation-box'),
    confirmPrompt: document.getElementById('confirmation-prompt'),
    confirmYesBtn: document.getElementById('confirm-yes-btn'),
    confirmNoBtn: document.getElementById('confirm-no-btn'),
    commandForm: document.getElementById('command-form'),
    commandInput: document.getElementById('command-input'),
    quickChips: document.getElementById('quick-chips'),
    chatFeed: document.getElementById('chat-feed'),
    screenTabs: document.getElementById('screen-tabs'),
    onlineBadge: document.getElementById('online-badge'),
    phoneScreenView: document.getElementById('phone-screen-view'),
    scoreVerdict: document.getElementById('score-verdict'),
    scoreNumber: document.getElementById('score-number'),
    scoreMetrics: document.getElementById('score-metrics'),
    scoreExplanation: document.getElementById('score-explanation'),
    phraseSelect: document.getElementById('phrase-select'),
    customerLangSelect: document.getElementById('customer-lang-select'),
    translateBtn: document.getElementById('translate-btn'),
    translatedOutput: document.getElementById('translated-output'),
    kpiCompleted: document.getElementById('kpi-completed'),
    kpiNet: document.getElementById('kpi-net'),
    ledgerList: document.getElementById('ledger-list'),
    assetSummary: document.getElementById('asset-summary')
  };

  function getCurrentScreen() {
    return state.screens[state.currentScreenId];
  }

  function speakText(text, langCode) {
    if (!el.ttsToggle.checked || !('speechSynthesis' in window) || !text) return;
    try {
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = LANG_TO_BCP47[langCode] || 'en-IN';
      utterance.rate = 1.03;
      window.speechSynthesis.speak(utterance);
    } catch (_) {
      // Ignore browser TTS restriction if blocked before user gesture
    }
  }

  function appendChat(role, meta, text) {
    const div = document.createElement('div');
    div.className = `msg ${role === 'rider' ? 'msg-rider' : 'msg-copilot'}`;
    const metaEl = document.createElement('div');
    metaEl.className = 'msg-meta';
    metaEl.textContent = meta;
    const bodyEl = document.createElement('div');
    bodyEl.textContent = text;
    div.appendChild(metaEl);
    div.appendChild(bodyEl);
    el.chatFeed.appendChild(div);
    el.chatFeed.scrollTop = el.chatFeed.scrollHeight;
  }

  function renderLedger() {
    el.kpiCompleted.textContent = String(state.completedCount);
    el.kpiNet.textContent = `₹${Math.round(state.netEarningsInr)}`;
    el.ledgerList.innerHTML = '';
    for (const item of state.ledger) {
      const card = document.createElement('div');
      card.className = 'ledger-item';
      card.innerHTML = `
        <div class="ledger-item-head">
          <span>${item.platform} · #${item.orderId} (${item.status})</span>
          <span class="green-text">+₹${item.netInr}</span>
        </div>
        <div class="muted">${item.summary}</div>
        <div class="muted" style="margin-top:4px;">Logged offline · ${item.time}</div>
      `;
      el.ledgerList.appendChild(card);
    }
  }

  function renderPhoneScreen() {
    const screen = getCurrentScreen();
    if (!screen) return;

    el.onlineBadge.textContent = screen.online ? 'ONLINE' : 'OFFLINE';
    el.onlineBadge.className = `badge ${screen.online ? 'badge-green' : 'badge-red'}`;

    document.querySelectorAll('.tab-btn').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.screen === state.currentScreenId);
    });

    const storesHtml = (screen.nearbyStores || [])
      .map(
        (s) => `
          <div class="store-row">
            <div>
              <strong>${s.name}</strong>
              <div class="store-demand">${s.demand}</div>
            </div>
            <strong>${s.distanceKm} km</strong>
          </div>
        `
      )
      .join('');

    const orderHtml = screen.activeOrder
      ? `
        <div class="order-box">
          <div style="display:flex;justify-content:space-between;align-items:center;">
            <strong>${screen.activeOrder.platform} Offer · #${screen.activeOrder.orderId}</strong>
            <span class="badge badge-green">${screen.activeOrder.paymentMode}</span>
          </div>
          <div class="order-payout">₹${screen.activeOrder.grossPayoutInr}</div>
          <div class="order-meta"><strong>Pickup:</strong> ${screen.activeOrder.storeName} (${screen.activeOrder.pickupDistanceKm} km)</div>
          <div class="order-meta"><strong>Drop:</strong> ${screen.activeOrder.dropArea} (${screen.activeOrder.dropDistanceKm} km) · ETA ${screen.activeOrder.etaMinutes} min</div>
          <div class="order-pii">Privacy-Masked Customer: ${screen.activeOrder.customerAlias}</div>
        </div>
      `
      : `<div class="muted">${screen.online ? 'Scanning for profitable orders near high-demand dark stores...' : 'Slide right or say "Rider Bol go online" to start your shift.'}</div>`;

    el.phoneScreenView.innerHTML = `
      <div class="phone-topbar">
        <span class="phone-app-name">${screen.appName}</span>
        <span class="phone-subscreen">${screen.subScreen}</span>
      </div>
      <div class="muted"><strong>Detected Screen:</strong> ${screen.screenLabel}</div>
      ${orderHtml}
      ${storesHtml}
    `;

    refreshOrderScore();
  }

  async function refreshOrderScore() {
    const screen = getCurrentScreen();
    if (!screen || !screen.activeOrder) {
      el.scoreVerdict.textContent = 'No Active Offer';
      el.scoreVerdict.className = 'score-verdict';
      el.scoreNumber.textContent = '--';
      el.scoreMetrics.innerHTML = '';
      el.scoreExplanation.textContent = 'Switch to Blinkit Offer or Zomato Offer to see live net-pay and competition scoring.';
      return;
    }

    const res = await fetch('/api/orders/score', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        order: screen.activeOrder,
        vehicle: VEHICLES[state.fuelKey]
      })
    });
    const score = await res.json();

    el.scoreVerdict.textContent = score.verdict;
    el.scoreVerdict.className = `score-verdict ${score.verdictTone}`;
    el.scoreNumber.textContent = String(score.score);
    el.scoreMetrics.innerHTML = `
      <div class="metric-chip"><small>Net Pay</small><strong>₹${score.netProfitInr}</strong></div>
      <div class="metric-chip"><small>Fuel Cost</small><strong>₹${score.fuelCostInr}</strong></div>
      <div class="metric-chip"><small>Net / km</small><strong>₹${score.netPerKm}</strong></div>
      <div class="metric-chip"><small>Est / hr</small><strong>₹${score.netPerHour}</strong></div>
    `;
    el.scoreExplanation.textContent = score.explanation;
  }

  function showPendingConfirmation(action, promptText) {
    state.pendingAction = action;
    el.confirmPrompt.textContent = promptText;
    el.confirmBox.classList.remove('hidden');
  }

  function clearPendingConfirmation() {
    state.pendingAction = null;
    el.confirmBox.classList.add('hidden');
  }

  function executeConfirmedAction(action) {
    const screen = getCurrentScreen();
    const order = screen?.activeOrder;
    clearPendingConfirmation();

    if (action === 'ACCEPT' && order) {
      state.currentScreenId = 'blinkit_pickup';
      renderPhoneScreen();
      const reply = `Confirmed! Accepted ${order.platform} order #${order.orderId} and saved to offline Room ledger. Navigating to ${order.storeName}.`;
      appendChat('copilot', 'Action Executed · Accepted', reply);
      speakText(reply, state.language);
    } else if (action === 'DECLINE' && order) {
      state.currentScreenId = 'blinkit_stores';
      renderPhoneScreen();
      const reply = `Declined order #${order.orderId}. Staying online near Indiranagar 100ft Dark Store for higher net-pay offers.`;
      appendChat('copilot', 'Action Executed · Declined', reply);
      speakText(reply, state.language);
    } else if (action === 'DELIVERED') {
      const earned = order ? Math.max(20, Math.round(order.grossPayoutInr - 7)) : 71;
      state.completedCount += 1;
      state.netEarningsInr += earned;
      state.ledger.unshift({
        orderId: order?.orderId || `ORD-${Math.floor(1000 + Math.random() * 9000)}`,
        platform: order?.platform || 'Blinkit',
        status: 'DELIVERED',
        netInr: earned,
        summary: `${order?.storeName || 'Dark Store'} -> ${order?.dropArea || 'Drop Zone'} · Customer PII Masked`,
        time: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
      });
      renderLedger();
      state.currentScreenId = 'blinkit_stores';
      renderPhoneScreen();
      const reply = `Delivery completed! Added ₹${earned} net profit to your offline ledger. Today's net total is ₹${Math.round(state.netEarningsInr)}.`;
      appendChat('copilot', 'Action Executed · Delivered', reply);
      speakText(reply, state.language);
    }
  }

  async function processCommand(transcript, fromMic = false) {
    const clean = String(transcript || '').trim();
    if (!clean) return;

    // Handle active YES/NO voice confirmation immediately
    if (state.pendingAction) {
      const lower = clean.toLowerCase();
      if (/\b(yes|yeah|haan|ha|houdu|confirm|ok|okay|do it)\b/.test(lower)) {
        appendChat('rider', fromMic ? 'Rider (Mic)' : 'Rider', clean);
        executeConfirmedAction(state.pendingAction);
        return;
      }
      if (/\b(no|nahi|beda|cancel|stop|abort)\b/.test(lower)) {
        appendChat('rider', fromMic ? 'Rider (Mic)' : 'Rider', clean);
        clearPendingConfirmation();
        const msg = 'Cancelled. No action taken on your delivery app.';
        appendChat('copilot', 'Safety Confirmation Cancelled', msg);
        speakText(msg, state.language);
        return;
      }
    }

    appendChat('rider', fromMic ? 'Rider (Mic)' : 'Rider', clean);

    const res = await fetch('/api/voice-command', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        transcript: clean,
        language: state.language,
        requireWakeWord: el.wakeModeToggle.checked && fromMic,
        screen: getCurrentScreen(),
        vehicle: VEHICLES[state.fuelKey],
        ledgerStats: {
          completedCount: state.completedCount,
          netEarningsInr: Math.round(state.netEarningsInr)
        }
      })
    });

    const data = await res.json();
    if (data.ignored) {
      el.liveTranscript.textContent = `Standby ignored: "${clean}" (say "Rider Bol" first)`;
      return;
    }

    if (data.screenAction === 'GO_ONLINE') {
      state.currentScreenId = 'blinkit_stores';
      renderPhoneScreen();
    } else if (data.screenAction === 'GO_OFFLINE') {
      state.currentScreenId = 'blinkit_offline';
      renderPhoneScreen();
    } else if (data.screenAction === 'SHOW_STORES') {
      state.currentScreenId = 'blinkit_stores';
      renderPhoneScreen();
    } else if (data.screenAction === 'PICKED_UP') {
      state.currentScreenId = 'blinkit_pickup';
      renderPhoneScreen();
    }

    if (data.requiresConfirmation && data.pendingAction) {
      showPendingConfirmation(data.pendingAction, data.spokenReply);
    }

    appendChat('copilot', `Rider Bol · ${data.intent} (${data.aiMode})`, data.spokenReply);
    speakText(data.spokenReply, state.language);
  }

  // Real Browser Microphone Speech-to-Text (Web Speech API)
  function toggleMicrophone() {
    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) {
      el.micStateLabel.textContent = 'Browser Mic STT unsupported here — use chips or command bar';
      return;
    }

    if (state.isListening && state.recognition) {
      state.isListening = false;
      state.recognition.stop();
      el.micOrbBtn.classList.remove('listening');
      el.micStateLabel.textContent = 'Mic Paused — Tap Orb to Resume';
      return;
    }

    const rec = new SpeechRec();
    rec.lang = LANG_TO_BCP47[state.language] || 'en-IN';
    rec.continuous = true;
    rec.interimResults = true;

    rec.onstart = () => {
      state.isListening = true;
      el.micOrbBtn.classList.add('listening');
      el.micStateLabel.textContent = el.wakeModeToggle.checked
        ? 'Hands-Free Standby — Say "Rider Bol" + command'
        : 'Listening Live — Speak any Rider Bol command';
    };

    rec.onresult = (event) => {
      let interim = '';
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const text = event.results[i][0].transcript;
        if (event.results[i].isFinal) {
          el.liveTranscript.textContent = `Heard: "${text.trim()}"`;
          processCommand(text, true);
        } else {
          interim += text;
        }
      }
      if (interim.trim()) {
        el.liveTranscript.textContent = `Hearing: "${interim.trim()}"...`;
      }
    };

    rec.onerror = (event) => {
      el.micStateLabel.textContent = `Mic note: ${event.error} (you can also tap any demo phrase below)`;
    };

    rec.onend = () => {
      if (state.isListening) {
        try {
          rec.start();
        } catch (_) {
          state.isListening = false;
          el.micOrbBtn.classList.remove('listening');
        }
      }
    };

    state.recognition = rec;
    rec.start();
  }

  // Event Listeners
  el.micOrbBtn.addEventListener('click', toggleMicrophone);

  el.commandForm.addEventListener('submit', (e) => {
    e.preventDefault();
    const value = el.commandInput.value.trim();
    if (!value) return;
    el.commandInput.value = '';
    processCommand(value, false);
  });

  el.quickChips.addEventListener('click', (e) => {
    const btn = e.target.closest('.chip');
    if (!btn) return;
    processCommand(btn.dataset.cmd, false);
  });

  el.screenTabs.addEventListener('click', (e) => {
    const btn = e.target.closest('.tab-btn');
    if (!btn) return;
    state.currentScreenId = btn.dataset.screen;
    clearPendingConfirmation();
    renderPhoneScreen();
  });

  el.confirmYesBtn.addEventListener('click', () => {
    if (state.pendingAction) executeConfirmedAction(state.pendingAction);
  });

  el.confirmNoBtn.addEventListener('click', () => {
    clearPendingConfirmation();
    appendChat('copilot', 'Safety Confirmation', 'Cancelled — no change made.');
  });

  el.languageSelect.addEventListener('change', () => {
    state.language = el.languageSelect.value;
    if (state.recognition) {
      state.recognition.lang = LANG_TO_BCP47[state.language] || 'en-IN';
    }
  });

  el.fuelSelect.addEventListener('change', () => {
    state.fuelKey = el.fuelSelect.value;
    refreshOrderScore();
  });

  el.translateBtn.addEventListener('click', async () => {
    const res = await fetch('/api/translate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        phraseKey: el.phraseSelect.value,
        targetLang: el.customerLangSelect.value
      })
    });
    const data = await res.json();
    el.translatedOutput.textContent = data.translated;
    speakText(data.translated, data.targetLang);
  });

  // Bootstrap Application
  async function init() {
    const res = await fetch('/api/bootstrap');
    const data = await res.json();
    state.bootstrap = data;
    state.screens = data.screens || {};

    el.aiStatusPill.className = `status-pill ${data.aiKeyConfigured ? 'status-online' : 'status-offline'}`;
    el.aiStatusText.textContent = data.aiKeyConfigured ? 'Hybrid Gemini + Offline' : 'Offline Engine (No Key Needed)';
    el.keyNoticeMessage.textContent = data.aiNotice;

    el.languageSelect.innerHTML = (data.languages || [])
      .map((l) => `<option value="${l.code}">${l.name}</option>`)
      .join('');
    el.languageSelect.value = 'en';

    const adapterNames = (data.adapters || []).map((a) => a.displayName).join(', ');
    el.assetSummary.innerHTML = `
      <div><strong>${(data.languages || []).length} Language Intent Banks</strong> loaded directly from <code>app/src/main/assets/intents/*.json</code></div>
      <div style="margin-top:6px;"><strong>${(data.adapters || []).length} Delivery Adapters</strong> loaded from <code>app/src/main/assets/adapters/*.json</code> (${adapterNames})</div>
    `;

    renderPhoneScreen();
    renderLedger();
    appendChat(
      'copilot',
      'Rider Bol Ready',
      'Namaste boss! Rider Bol is online. Tap the mic orb and say "Rider Bol, tell me about the order", or tap any quick voice demo chip.'
    );
  }

  init().catch(() => {
    el.keyNoticeMessage.textContent = 'Could not reach local Rider Bol API server.';
  });
})();
