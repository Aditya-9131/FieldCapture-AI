// FieldCapture Web Client & Simulator
document.addEventListener('DOMContentLoaded', () => {
  // Elements
  const canvas = document.getElementById('viewfinderCanvas');
  const ctx = canvas.getContext('2d');
  const video = document.getElementById('webcamVideo');
  const feedSelector = document.getElementById('feedSourceSelect');

  const hudBlur = document.getElementById('hudBlur');
  const hudLum = document.getElementById('hudLum');
  const hudPrompt = document.getElementById('hudPrompt');
  const promptText = document.getElementById('promptText');

  const blurVal = document.getElementById('blurVal');
  const blurBar = document.getElementById('blurBar');
  const lumVal = document.getElementById('lumVal');
  const lumBar = document.getElementById('lumBar');

  const btnMic = document.getElementById('btnMicToggle');
  const liveTranscript = document.getElementById('liveTranscript');
  const manualCmdInput = document.getElementById('manualCommandInput');
  const btnSendManual = document.getElementById('btnSendManualCmd');

  const btnPauseResume = document.getElementById('btnPauseResume');
  const btnDropSignal = document.getElementById('btnDropSignal');
  const btnToggleNetwork = document.getElementById('btnToggleNetwork');
  const btnExportJson = document.getElementById('btnExportJson');

  const capturesList = document.getElementById('capturesList');
  const capCount = document.getElementById('capCount');
  const lineItemCount = document.getElementById('lineItemCount');
  const totalEstimatePrice = document.getElementById('totalEstimatePrice');
  const lineItemsTableBody = document.getElementById('lineItemsTableBody');
  const jsonPreview = document.getElementById('jsonPreview');

  const sessionStateText = document.getElementById('sessionStateText');
  const sessionPill = document.getElementById('sessionPill');
  const networkText = document.getElementById('networkText');
  const networkPill = document.getElementById('networkPill');
  const offlineNotice = document.getElementById('offlineNotice');
  const recoveryModal = document.getElementById('recoveryModal');

  // Application State
  let currentFeed = 'test_nameplate';
  let isListening = false;
  let recognition = null;
  let isPaused = false;
  let isOnline = true;
  let currentMetrics = { blur: 384.2, lum: 124.5, framing: 0.85 };
  let synthAnimId = null;

  // 1. Initialize Canvas & Test Scenes
  initFeed();

  feedSelector.addEventListener('change', (e) => {
    currentFeed = e.target.value;
    initFeed();
  });

  function initFeed() {
    if (synthAnimId) cancelAnimationFrame(synthAnimId);
    if (currentFeed === 'webcam') {
      startWebcam();
    } else {
      stopWebcam();
      renderSyntheticFeed();
    }
  }

  function startWebcam() {
    if (navigator.mediaDevices && navigator.mediaDevices.getUserMedia) {
      navigator.mediaDevices.getUserMedia({ video: { width: 640, height: 480 } })
        .then(stream => {
          video.srcObject = stream;
          video.play();
          requestAnimationFrame(renderWebcamLoop);
        })
        .catch(err => {
          console.warn('Webcam not accessible, reverting to sample feed:', err);
          currentFeed = 'test_nameplate';
          feedSelector.value = 'test_nameplate';
          renderSyntheticFeed();
        });
    }
  }

  function stopWebcam() {
    if (video.srcObject) {
      video.srcObject.getTracks().forEach(track => track.stop());
      video.srcObject = null;
    }
  }

  function renderWebcamLoop() {
    if (currentFeed !== 'webcam') return;
    if (video.readyState === video.HAVE_ENOUGH_DATA) {
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
      evaluateCanvasQuality();
    }
    requestAnimationFrame(renderWebcamLoop);
  }

  // Draw realistic POV frames representing field conditions
  function renderSyntheticFeed() {
    ctx.clearRect(0, 0, canvas.width, canvas.height);

    if (currentFeed === 'test_nameplate') {
      // Sharp, well-lit water heater nameplate
      drawNameplateScene(false, false);
      currentMetrics = { blur: 412.5, lum: 135.2, framing: 0.88 };
    } else if (currentFeed === 'test_damage') {
      // Stained kitchen wall with baseboard
      drawDamageScene();
      currentMetrics = { blur: 285.0, lum: 110.4, framing: 0.79 };
    } else if (currentFeed === 'test_subfloor') {
      // Soft subfloor by cabinet
      drawSubfloorScene();
      currentMetrics = { blur: 245.8, lum: 98.2, framing: 0.82 };
    } else if (currentFeed === 'test_blur') {
      // Blurry walking frame (Laplacian < 120)
      drawNameplateScene(true, false);
      currentMetrics = { blur: 68.4, lum: 115.0, framing: 0.80 };
    } else if (currentFeed === 'test_dark') {
      // Dark cupboard without light (Lum < 38)
      drawDarkCupboardScene();
      currentMetrics = { blur: 140.2, lum: 24.1, framing: 0.70 };
    }

    updateHudAndMeters(currentMetrics);
    synthAnimId = requestAnimationFrame(renderSyntheticFeed);
  }

  function drawNameplateScene(blurred, dark) {
    // Water heater tank background
    const bgGrad = ctx.createLinearGradient(0, 0, canvas.width, canvas.height);
    bgGrad.addColorStop(0, dark ? '#151515' : '#8a929a');
    bgGrad.addColorStop(1, dark ? '#0a0a0a' : '#5a626a');
    ctx.fillStyle = bgGrad;
    ctx.fillRect(0, 0, canvas.width, canvas.height);

    // Metallic nameplate sticker
    ctx.save();
    if (blurred) {
      ctx.filter = 'blur(6px)';
    }

    ctx.fillStyle = dark ? '#222' : '#e6e8eb';
    ctx.strokeStyle = '#222';
    ctx.lineWidth = 3;
    ctx.fillRect(140, 100, 360, 260);
    ctx.strokeRect(140, 100, 360, 260);

    // Rheem Header
    ctx.fillStyle = dark ? '#444' : '#b22222';
    ctx.fillRect(150, 110, 340, 36);
    ctx.fillStyle = '#fff';
    ctx.font = 'bold 20px Arial';
    ctx.fillText('Rheem® WATER HEATER', 180, 136);

    // Specifications text
    ctx.fillStyle = dark ? '#555' : '#111';
    ctx.font = 'bold 14px monospace';
    ctx.fillText('MODEL NO: PROG50-38N RH67', 160, 175);
    ctx.fillText('SERIAL NO: RH1119A45892', 160, 205);
    ctx.fillText('MFG DATE: 11/2019', 160, 235);
    ctx.fillText('CAPACITY: 50 US GALLONS', 160, 265);
    ctx.fillText('PRESSURE: 150 PSI | ELEC: 240V', 160, 295);

    // Barcode
    ctx.fillStyle = '#111';
    for (let i = 0; i < 40; i++) {
      ctx.fillRect(170 + i * 7, 315, (i % 3 === 0 ? 4 : 2), 25);
    }

    ctx.restore();
  }

  function drawDamageScene() {
    // Wall and floor
    ctx.fillStyle = '#cfc6b8'; // drywall
    ctx.fillRect(0, 0, canvas.width, 360);

    // Baseboard
    ctx.fillStyle = '#eee';
    ctx.fillRect(0, 335, canvas.width, 25);
    ctx.fillStyle = '#7a5230'; // water damaged dark wood floor
    ctx.fillRect(0, 360, canvas.width, 120);

    // Large water stain expanding up drywall
    ctx.save();
    const stainGrad = ctx.createRadialGradient(280, 240, 20, 280, 240, 180);
    stainGrad.addColorStop(0, 'rgba(110, 85, 55, 0.85)');
    stainGrad.addColorStop(0.6, 'rgba(150, 125, 90, 0.65)');
    stainGrad.addColorStop(1, 'rgba(207, 198, 184, 0)');
    ctx.fillStyle = stainGrad;
    ctx.beginPath();
    ctx.ellipse(320, 260, 220, 90, 0, 0, Math.PI * 2);
    ctx.fill();

    // Peeling drywall tape / blister
    ctx.strokeStyle = '#5a4225';
    ctx.lineWidth = 3;
    ctx.beginPath();
    ctx.moveTo(180, 330);
    ctx.lineTo(440, 328);
    ctx.stroke();

    ctx.fillStyle = '#fff';
    ctx.font = '14px Arial';
    ctx.fillText('Kitchen - North Wall (Water Stain & Flood Line)', 20, 30);
    ctx.restore();
  }

  function drawSubfloorScene() {
    // Subfloor framing cutaway near cabinet
    ctx.fillStyle = '#4a3b2c';
    ctx.fillRect(0, 0, canvas.width, canvas.height);

    // Cabinet base kick
    ctx.fillStyle = '#222';
    ctx.fillRect(0, 0, canvas.width, 140);
    ctx.fillStyle = '#888';
    ctx.font = 'bold 15px Arial';
    ctx.fillText('Sink Base Cabinet Front', 20, 40);

    // Soft, water-rotted OSB subfloor
    ctx.fillStyle = '#2d2218';
    ctx.fillRect(80, 180, 480, 240);
    ctx.strokeStyle = '#150f0a';
    ctx.lineWidth = 4;
    ctx.strokeRect(80, 180, 480, 240);

    ctx.fillStyle = '#9e8555';
    ctx.font = '13px monospace';
    ctx.fillText('[Soft Subfloor Area - Structural Deflection]', 120, 280);
    ctx.fillText('Moisture Meter Reading: 34.8% WME (Saturated)', 120, 310);
  }

  function drawDarkCupboardScene() {
    ctx.fillStyle = '#080808';
    ctx.fillRect(0, 0, canvas.width, canvas.height);

    // Very faint outlines barely visible
    ctx.fillStyle = '#141414';
    ctx.fillRect(100, 100, 440, 280);
    ctx.fillStyle = '#1e1e1e';
    ctx.font = '14px Arial';
    ctx.fillText('Dark Under-Sink Enclosure (No light source)', 120, 220);
  }

  function evaluateCanvasQuality() {
    // Calculate Laplacian variance and luminance from real image data
    const imgData = ctx.getImageData(0, 0, canvas.width, canvas.height);
    const data = imgData.data;
    const len = data.length;

    let totalLum = 0;
    const lumArr = [];
    const step = 4; // Sample every 4th pixel for speed

    for (let i = 0; i < len; i += 4 * step) {
      const r = data[i];
      const g = data[i + 1];
      const b = data[i + 2];
      const lum = 0.299 * r + 0.587 * g + 0.114 * b;
      totalLum += lum;
      lumArr.push(lum);
    }

    const count = lumArr.length;
    const meanLum = totalLum / count;

    // Quick variance estimate
    let sumSq = 0;
    for (let i = 1; i < count - 1; i++) {
      const diff = lumArr[i] - lumArr[i - 1];
      sumSq += diff * diff;
    }
    const lapVar = (sumSq / count) * 4.0;

    currentMetrics = {
      blur: parseFloat(lapVar.toFixed(1)),
      lum: parseFloat(meanLum.toFixed(1)),
      framing: 0.85
    };

    updateHudAndMeters(currentMetrics);
  }

  function updateHudAndMeters(m) {
    const isBlur = m.blur < 120.0;
    const isDark = m.lum < 38.0;
    const isGlare = m.lum > 225.0;

    // Update numbers
    blurVal.textContent = m.blur;
    lumVal.textContent = m.lum;
    hudBlur.textContent = `Laplacian: ${m.blur} (${isBlur ? 'BLURRED' : 'Sharp'})`;
    hudLum.textContent = `Luminance: ${m.lum} (${isDark ? 'DARK' : isGlare ? 'GLARE' : 'Optimal'})`;

    // Update bars
    const blurPct = Math.min(100, (m.blur / 400) * 100);
    blurBar.style.width = blurPct + '%';
    blurBar.className = 'progress-fill ' + (isBlur ? 'red' : 'green');
    blurVal.className = 'val ' + (isBlur ? 'red' : 'green');

    const lumPct = Math.min(100, (m.lum / 255) * 100);
    lumBar.style.width = lumPct + '%';
    const lumOk = !isDark && !isGlare;
    lumBar.className = 'progress-fill ' + (lumOk ? 'green' : 'red');
    lumVal.className = 'val ' + (lumOk ? 'green' : 'red');

    // Retake prompt in HUD
    if (isBlur) {
      showPrompt('Blurry - hold still for one second');
    } else if (isDark) {
      showPrompt('Too dark - turn on your headlamp or step back');
    } else if (isGlare) {
      showPrompt('Glare on tag - angle away from direct light');
    } else {
      hudPrompt.classList.add('hidden');
    }
  }

  function showPrompt(msg) {
    promptText.textContent = msg;
    hudPrompt.classList.remove('hidden');
  }

  // 2. Voice Recognition (Web Speech API + Fallback)
  setupSpeechRecognition();

  function setupSpeechRecognition() {
    const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (SpeechRecognition) {
      recognition = new SpeechRecognition();
      recognition.continuous = true;
      recognition.interimResults = false;
      recognition.lang = 'en-US';

      recognition.onstart = () => {
        isListening = true;
        btnMic.classList.add('listening');
        liveTranscript.textContent = 'Listening for technician commands...';
      };

      recognition.onresult = (event) => {
        const last = event.results.length - 1;
        const text = event.results[last][0].transcript.trim();
        liveTranscript.textContent = `"${text}"`;
        handleVoiceCommand(text);
      };

      recognition.onerror = (event) => {
        console.warn('Speech recognition error:', event.error);
      };

      recognition.onend = () => {
        if (isListening) {
          try { recognition.start(); } catch (e) {}
        }
      };

      try {
        recognition.start();
      } catch (e) {
        console.warn('Auto speech start prevented by browser autoplay policy.');
      }
    } else {
      liveTranscript.textContent = 'Web Speech not supported in this browser. Use buttons or text input.';
    }

    btnMic.addEventListener('click', () => {
      if (!recognition) return;
      if (isListening) {
        isListening = false;
        recognition.stop();
        btnMic.classList.remove('listening');
        liveTranscript.textContent = 'Mic paused. Click icon to resume.';
      } else {
        isListening = true;
        recognition.start();
      }
    });

    // Voice shortcut chips
    document.querySelectorAll('.voice-chip').forEach(btn => {
      btn.addEventListener('click', () => {
        const cmd = btn.getAttribute('data-cmd');
        liveTranscript.textContent = `"${cmd}"`;
        handleVoiceCommand(cmd);
      });
    });

    btnSendManual.addEventListener('click', () => {
      const cmd = manualCmdInput.value.trim();
      if (cmd) {
        liveTranscript.textContent = `"${cmd}"`;
        handleVoiceCommand(cmd);
        manualCmdInput.value = '';
      }
    });

    manualCmdInput.addEventListener('keypress', (e) => {
      if (e.key === 'Enter') btnSendManual.click();
    });
  }

  // 3. Command Processing & Capture Quality Gate
  async function handleVoiceCommand(transcript) {
    if (isPaused) {
      speakAudio('Walk is currently paused. Please resume walk.');
      return;
    }

    // Capture quality parameters from current live frame
    const payload = {
      voice_transcript: transcript,
      blur_variance: currentMetrics.blur,
      mean_luminance: currentMetrics.lum,
      framing_score: currentMetrics.framing,
      ocr_text: currentFeed === 'test_nameplate' ? 'RHEEM WATER HEATER MODEL: PROG50-38N RH67 SERIAL: RH1119A45892 MFG DATE: 11/2019' : ''
    };

    try {
      const res = await fetch('/api/capture', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
      const data = await res.json();

      if (!data.quality_passed) {
        // Voice alert to technician
        speakAudio(data.retake_prompt);
        showPrompt(data.retake_prompt);
        return;
      }

      // Success
      if (data.queued_offline) {
        speakAudio('Saved to device offline queue');
      } else {
        speakAudio('Captured');
      }

      // Refresh data
      refreshStatus();
    } catch (err) {
      console.error('Capture request failed:', err);
    }
  }

  function speakAudio(text) {
    if ('speechSynthesis' in window) {
      window.speechSynthesis.cancel();
      const utter = new SpeechSynthesisUtterance(text);
      utter.rate = 1.1; // Fast, concise field technician pacing
      window.speechSynthesis.speak(utter);
    }
  }

  // 4. Session Actions (Pause, Drop Signal, Toggle Network)
  btnPauseResume.addEventListener('click', async () => {
    const action = isPaused ? 'resume' : 'pause';
    await fetch('/api/session/action', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ action })
    });
    isPaused = !isPaused;
    btnPauseResume.textContent = isPaused ? '▶️ Resume Walk' : '⏸️ Pause Walk';
    sessionStateText.textContent = isPaused ? 'PAUSED' : 'STARTED';
    sessionPill.querySelector('.dot').className = 'dot ' + (isPaused ? 'amber' : 'green');
  });

  btnDropSignal.addEventListener('click', async () => {
    // Show recovery modal
    recoveryModal.classList.remove('hidden');
    sessionStateText.textContent = 'DISCONNECTED';
    sessionPill.querySelector('.dot').className = 'dot red';

    await fetch('/api/session/action', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ action: 'drop_off', reason: 'Simulated RF signal drop in basement crawlspace' })
    });

    // Simulate exponential backoff recovery
    setTimeout(async () => {
      await fetch('/api/session/action', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ action: 'recover' })
      });
      recoveryModal.classList.add('hidden');
      sessionStateText.textContent = 'STARTED';
      sessionPill.querySelector('.dot').className = 'dot green';
      speakAudio('Glasses reconnected. Session continuity preserved.');
      refreshStatus();
    }, 2800);
  });

  btnToggleNetwork.addEventListener('click', async () => {
    const res = await fetch('/api/network/toggle', { method: 'POST' });
    const data = await res.json();
    isOnline = data.isOnline;

    networkText.textContent = isOnline ? 'ONLINE' : `OFFLINE (${data.queueCount})`;
    networkPill.querySelector('.dot').className = 'dot ' + (isOnline ? 'green' : 'red');
    btnToggleNetwork.textContent = isOnline ? '📶 Toggle Attic Dead-Zone (Offline)' : '📶 Restore Cellular 5G (Sync)';
    btnToggleNetwork.className = 'btn ' + (isOnline ? 'btn-warning' : 'btn-primary');

    if (isOnline) {
      offlineNotice.classList.add('hidden');
      speakAudio('Connection restored. Flushed queued captures to back office.');
    } else {
      offlineNotice.classList.remove('hidden');
      speakAudio('Signal lost. Entering offline queue mode.');
    }

    refreshStatus();
  });

  // 5. Data Refresh & Rendering
  async function refreshStatus() {
    try {
      const res = await fetch('/api/status');
      const data = await res.json();
      const state = data.state;

      capCount.textContent = state.captures.length + (state.offlineQueue.length > 0 ? ` (+${state.offlineQueue.length} queued)` : '');
      lineItemCount.textContent = state.draftLineItems.length;

      // Render Captures
      renderCaptures(state.captures, state.offlineQueue);

      // Render Line Items
      renderLineItems(state.draftLineItems);

      // Refresh JSON preview
      loadJsonRecord();
    } catch (e) {
      console.warn('Status poll error:', e);
    }
  }

  function renderCaptures(captures, queue) {
    if (captures.length === 0 && queue.length === 0) {
      capturesList.innerHTML = `
        <div class="empty-state">
          <div class="icon">📋</div>
          <h3>No Captures Yet</h3>
          <p>Say <strong>"capture nameplate"</strong>, <strong>"capture damage [room] [surface]"</strong>, or <strong>"note: [text]"</strong> to begin.</p>
        </div>
      `;
      return;
    }

    let html = '';

    // Render queued items first
    queue.forEach(item => {
      html += renderCaptureCard(item, true);
    });

    // Render synced items
    captures.slice().reverse().forEach(item => {
      html += renderCaptureCard(item, false);
    });

    capturesList.innerHTML = html;
  }

  function renderCaptureCard(item, isQueued) {
    const isNameplate = !!item.extracted_data.nameplate;
    const isDamage = !!item.extracted_data.damage;
    const isNote = !!item.extracted_data.note;

    let title = 'Field Observation';
    if (isNameplate) title = '🏷️ Appliance Nameplate';
    if (isDamage) title = '💧 Damage Area';
    if (isNote) title = '📝 Technician Voice Note';

    let fieldsHtml = '';
    if (isNameplate) {
      const np = item.extracted_data.nameplate;
      fieldsHtml = `
        <div class="field-item"><span class="field-name">Make:</span><span class="field-val">${np.make.value} <span class="field-conf">(${(np.make.confidence * 100).toFixed(0)}%)</span></span></div>
        <div class="field-item"><span class="field-name">Model:</span><span class="field-val">${np.model.value} <span class="field-conf">(${(np.model.confidence * 100).toFixed(0)}%)</span></span></div>
        <div class="field-item"><span class="field-name">Serial:</span><span class="field-val">${np.serial_number.value} <span class="field-conf">(${(np.serial_number.confidence * 100).toFixed(0)}%)</span></span></div>
        <div class="field-item"><span class="field-name">Date:</span><span class="field-val">${np.manufacture_date.value} <span class="field-conf">(${(np.manufacture_date.confidence * 100).toFixed(0)}%)</span></span></div>
      `;
    } else if (isDamage) {
      const dmg = item.extracted_data.damage;
      fieldsHtml = `
        <div class="field-item"><span class="field-name">Room:</span><span class="field-val">${dmg.room.value}</span></div>
        <div class="field-item"><span class="field-name">Surface:</span><span class="field-val">${dmg.surface.value}</span></div>
        <div class="field-item"><span class="field-name">Type:</span><span class="field-val">${dmg.damage_type.value}</span></div>
        <div class="field-item"><span class="field-name">Size:</span><span class="field-val">${dmg.rough_size.value} <span class="field-conf">(${(dmg.rough_size.confidence * 100).toFixed(0)}%)</span></span></div>
      `;
    } else if (isNote) {
      const note = item.extracted_data.note;
      fieldsHtml = `
        <div class="field-item"><span class="field-name">Observation:</span><span class="field-val">${note.observation_type}</span></div>
        <div class="field-item"><span class="field-name">Material:</span><span class="field-val">${note.affected_material}</span></div>
        <div class="field-item"><span class="field-name">Severity:</span><span class="field-val">${note.severity}</span></div>
        <div class="field-item"><span class="field-name">Action:</span><span class="field-val">${note.recommended_action}</span></div>
      `;
    }

    return `
      <div class="capture-item">
        <div class="capture-header">
          <span class="capture-type">${title}</span>
          <div>
            <span class="badge ${isQueued ? 'queued' : 'synced'}">${isQueued ? 'QUEUED (OFFLINE)' : 'SYNCED'}</span>
            <span class="badge pass">QUALITY PASS</span>
          </div>
        </div>
        <div style="font-size: 11px; color: #8b949e; font-style: italic;">"${item.voice_transcript}"</div>
        <div class="field-grid">${fieldsHtml}</div>
      </div>
    `;
  }

  function renderLineItems(items) {
    if (!items || items.length === 0) {
      lineItemsTableBody.innerHTML = `<tr><td colspan="6" class="text-center">No line items generated yet.</td></tr>`;
      totalEstimatePrice.textContent = '$0.00';
      return;
    }

    let total = 0;
    let html = '';
    items.forEach(item => {
      total += item.total_price_usd;
      html += `
        <tr>
          <td><strong style="color: #79c0ff;">${item.code}</strong></td>
          <td>${item.description}</td>
          <td>${item.quantity.toFixed(1)}</td>
          <td>${item.unit}</td>
          <td>$${item.unit_price_usd.toFixed(2)}</td>
          <td><strong>$${item.total_price_usd.toFixed(2)}</strong></td>
        </tr>
      `;
    });

    lineItemsTableBody.innerHTML = html;
    totalEstimatePrice.textContent = `$${total.toFixed(2)}`;
  }

  // 6. Tabs & JSON Viewer
  document.querySelectorAll('.tab-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.tab-btn').forEach(b => b.classList.remove('active'));
      document.querySelectorAll('.tab-content').forEach(c => c.classList.remove('active'));

      btn.classList.add('active');
      const target = document.getElementById(btn.getAttribute('data-tab'));
      if (target) target.classList.add('active');
    });
  });

  async function loadJsonRecord() {
    try {
      const res = await fetch('/api/job-record');
      const data = await res.json();
      jsonPreview.textContent = JSON.stringify(data, null, 2);
    } catch (e) {
      jsonPreview.textContent = '// Failed to fetch job record';
    }
  }

  document.getElementById('btnRefreshJson').addEventListener('click', loadJsonRecord);
  document.getElementById('btnCopyJson').addEventListener('click', () => {
    navigator.clipboard.writeText(jsonPreview.textContent);
    alert('Job Record JSON copied to clipboard!');
  });

  btnExportJson.addEventListener('click', async () => {
    const res = await fetch('/api/job-record');
    const data = await res.json();
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
    const u = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = u;
    a.download = `${data.job_id || 'fieldcapture_job'}.json`;
    a.click();
    URL.revokeObjectURL(u);
  });

  // Initial load
  refreshStatus();
});
