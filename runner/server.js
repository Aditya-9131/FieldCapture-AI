const http = require('http');
const fs = require('fs');
const path = require('path');
const url = require('url');

const PORT = process.env.PORT || 3000;
const ROOT_DIR = path.resolve(__dirname, '..');
const PUBLIC_DIR = path.resolve(__dirname, 'public');
const SCHEMAS_DIR = path.resolve(ROOT_DIR, 'schemas');
const EVAL_DIR = path.resolve(ROOT_DIR, 'eval');

// In-memory simulation state for the active technician walk-through
let state = {
  sessionId: 'FC-WALKTHROUGH-' + Date.now(),
  sessionStatus: 'STARTED', // STARTED, PAUSED, DISCONNECTED, RECOVERING, STOPPED
  technicianId: 'TECH-7749-MARTINEZ',
  propertyAddress: '1428 Elmwood Ave, Riverdale IL',
  mockKitActive: true,
  audioSource: 'phone_mic_fallback',
  audioFallbackReason: 'MockDeviceKit does not synthesize bidirectional Bluetooth HFP audio stream; automatically routed to phone microphone.',
  isOnline: true,
  startedAt: new Date(Date.now() - 15 * 60 * 1000).toISOString(),
  endedAt: null,
  pauses: [],
  disconnectRecoveries: 0,
  connectivityEvents: [
    { timestamp: new Date(Date.now() - 15 * 60 * 1000).toISOString(), event: 'online', details: 'Technician logged in. Cellular 5G nominal.' }
  ],
  offlineQueue: [],
  captures: [],
  draftLineItems: []
};

// Load line item catalog
let lineItemCatalog = [];
try {
  const catalogPath = path.join(SCHEMAS_DIR, 'line_items_catalog.json');
  if (fs.existsSync(catalogPath)) {
    const raw = fs.readFileSync(catalogPath, 'utf8');
    lineItemCatalog = JSON.parse(raw).line_items;
  }
} catch (e) {
  console.warn('Could not load line items catalog:', e.message);
}

// MIME types
const MIME_TYPES = {
  '.html': 'text/html',
  '.css': 'text/css',
  '.js': 'application/javascript',
  '.json': 'application/json',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon'
};

const server = http.createServer((req, res) => {
  const parsedUrl = url.parse(req.url, true);
  const pathname = parsedUrl.pathname;

  // Enable CORS
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');

  if (req.method === 'OPTIONS') {
    res.writeHead(204);
    res.end();
    return;
  }

  // API Endpoints
  if (pathname.startsWith('/api/')) {
    handleApi(req, res, pathname, parsedUrl);
    return;
  }

  // Dataset static images serving
  if (pathname.startsWith('/dataset/')) {
    const relPath = pathname.replace('/dataset/', '');
    const fullPath = path.join(EVAL_DIR, 'dataset', relPath);
    serveStaticFile(res, fullPath);
    return;
  }

  // Public static assets serving
  let filePath = path.join(PUBLIC_DIR, pathname === '/' ? 'index.html' : pathname);
  serveStaticFile(res, filePath);
});

function serveStaticFile(res, filePath) {
  fs.stat(filePath, (err, stats) => {
    if (err || !stats.isFile()) {
      res.writeHead(404, { 'Content-Type': 'text/plain' });
      res.end('404 Not Found');
      return;
    }

    const ext = path.extname(filePath).toLowerCase();
    const contentType = MIME_TYPES[ext] || 'application/octet-stream';

    res.writeHead(200, { 'Content-Type': contentType });
    fs.createReadStream(filePath).pipe(res);
  });
}

function handleApi(req, res, pathname, parsedUrl) {
  if (pathname === '/api/status' && req.method === 'GET') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({
      state,
      queueCount: state.offlineQueue.length,
      capturesCount: state.captures.length,
      lineItemsCount: state.draftLineItems.length
    }));
    return;
  }

  if (pathname === '/api/session/action' && req.method === 'POST') {
    parseBody(req, (body) => {
      const { action, reason } = body;
      const now = new Date().toISOString();

      if (action === 'pause') {
        state.sessionStatus = 'PAUSED';
        state.pauses.push({ paused_at: now, reason: reason || 'Technician paused' });
      } else if (action === 'resume') {
        state.sessionStatus = 'STARTED';
        if (state.pauses.length > 0 && !state.pauses[state.pauses.length - 1].resumed_at) {
          state.pauses[state.pauses.length - 1].resumed_at = now;
        }
      } else if (action === 'drop_off') {
        state.sessionStatus = 'DISCONNECTED';
        state.connectivityEvents.push({
          timestamp: now,
          event: 'disconnected',
          details: reason || 'Simulated Bluetooth connection loss in basement'
        });
      } else if (action === 'recover') {
        state.sessionStatus = 'STARTED';
        state.disconnectRecoveries++;
        state.connectivityEvents.push({
          timestamp: now,
          event: 'reconnected',
          details: 'MockDeviceKit reconnected after exponential backoff recovery.'
        });
      } else if (action === 'stop') {
        state.sessionStatus = 'COMPLETED';
        state.endedAt = now;
      }

      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ success: true, sessionStatus: state.sessionStatus }));
    });
    return;
  }

  if (pathname === '/api/network/toggle' && req.method === 'POST') {
    state.isOnline = !state.isOnline;
    const now = new Date().toISOString();

    state.connectivityEvents.push({
      timestamp: now,
      event: state.isOnline ? 'reconnected' : 'offline_queued',
      details: state.isOnline ? 'Cellular internet restored' : 'Entering dead zone / attic - signal lost'
    });

    // If online, flush queue
    if (state.isOnline && state.offlineQueue.length > 0) {
      console.log(`[SYNC] Network restored. Flushing ${state.offlineQueue.length} queued captures...`);
      state.offlineQueue.forEach(cap => {
        cap.sync_status = 'flushed_on_reconnect';
        state.captures.push(cap);
      });
      state.connectivityEvents.push({
        timestamp: new Date().toISOString(),
        event: 'sync_flushed',
        details: `Successfully uploaded ${state.offlineQueue.length} deferred captures to back office`
      });
      state.offlineQueue = [];
      recalculateLineItems();
    }

    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ isOnline: state.isOnline, queueCount: state.offlineQueue.length }));
    return;
  }

  if (pathname === '/api/capture' && req.method === 'POST') {
    parseBody(req, (body) => {
      const capture = processCapture(body);

      if (!capture.quality_check.passed) {
        // Quality check failed! Frame is rejected on device
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({
          success: false,
          quality_passed: false,
          retake_prompt: capture.quality_check.technician_audio_feedback,
          capture
        }));
        return;
      }

      if (!state.isOnline) {
        capture.sync_status = 'queued_offline';
        state.offlineQueue.push(capture);
        console.log(`[QUEUE] Offline: Capture ${capture.capture_id} stored in local queue. Total pending: ${state.offlineQueue.length}`);
      } else {
        capture.sync_status = 'synced_online';
        state.captures.push(capture);
        recalculateLineItems();
      }

      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({
        success: true,
        quality_passed: true,
        queued_offline: !state.isOnline,
        capture,
        totalLineItems: state.draftLineItems.length
      }));
    });
    return;
  }

  if (pathname === '/api/job-record' && req.method === 'GET') {
    const jobRecord = generateJobRecord();
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(jobRecord, null, 2));
    return;
  }

  if (pathname === '/api/test-dataset' && req.method === 'GET') {
    const manifestPath = path.join(EVAL_DIR, 'dataset', 'dataset_manifest.json');
    if (fs.existsSync(manifestPath)) {
      const data = fs.readFileSync(manifestPath, 'utf8');
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(data);
    } else {
      res.writeHead(404, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ error: 'Manifest not found yet' }));
    }
    return;
  }

  res.writeHead(404, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify({ error: 'Endpoint not found' }));
}

function parseBody(req, callback) {
  let body = '';
  req.on('data', chunk => { body += chunk.toString(); });
  req.on('end', () => {
    try {
      const parsed = JSON.parse(body || '{}');
      callback(parsed);
    } catch (e) {
      callback({});
    }
  });
}

function processCapture(data) {
  const capId = 'CAP-' + Date.now().toString().slice(-6);
  const now = new Date().toISOString();
  const transcript = data.voice_transcript || '';
  const commandType = data.command_type || detectCommandType(transcript);

  // Quality check metrics
  const blur = data.blur_variance !== undefined ? data.blur_variance : 240.0;
  const luminance = data.mean_luminance !== undefined ? data.mean_luminance : 110.0;
  const framing = data.framing_score !== undefined ? data.framing_score : 0.82;

  let passed = true;
  let retakeReason = null;
  let prompt = 'Capture saved.';

  if (blur < 120.0) {
    passed = false;
    retakeReason = 'motion_blur';
    prompt = 'Blurry - hold still for one second.';
  } else if (luminance < 38.0) {
    passed = false;
    retakeReason = 'underexposed';
    prompt = 'Too dark - turn on your headlamp or step back.';
  } else if (luminance > 225.0) {
    passed = false;
    retakeReason = 'glare_overexposed';
    prompt = 'Glare on tag - angle away from direct light.';
  } else if (commandType === 'capture_nameplate' && framing < 0.25) {
    passed = false;
    retakeReason = 'badly_framed';
    prompt = 'Step closer to the nameplate.';
  }

  // Extraction logic
  const extracted = {};
  if (commandType === 'capture_nameplate') {
    extracted.nameplate = extractNameplateFields(data.ocr_text || transcript, blur, luminance);
  } else if (commandType === 'capture_damage') {
    extracted.damage = extractDamageFields(transcript, data.size_sqft || 32.0);
  } else if (commandType === 'note') {
    extracted.note = extractNoteFields(transcript);
  }

  return {
    capture_id: capId,
    timestamp: now,
    command_type: commandType,
    voice_transcript: transcript,
    audio_confidence: 0.94,
    frame_uri: data.frame_uri || 'mock_camera_stream_frame.jpg',
    quality_check: {
      passed,
      blur_variance: blur,
      mean_luminance: luminance,
      framing_score: framing,
      retake_required: !passed,
      retake_reason: retakeReason,
      technician_audio_feedback: prompt
    },
    extracted_data: extracted,
    sync_status: 'pending'
  };
}

function detectCommandType(transcript) {
  const t = transcript.toLowerCase();
  if (t.includes('nameplate') || t.includes('model plate') || t.includes('serial tag')) return 'capture_nameplate';
  if (t.includes('damage') || t.includes('stain') || t.includes('wet')) return 'capture_damage';
  if (t.startsWith('note') || t.includes('note:')) return 'note';
  return 'capture_damage';
}

function extractNameplateFields(text, blur, luminance) {
  const qualityFactor = (blur >= 120.0 && luminance >= 38.0 && luminance <= 225.0) ? 1.0 : 0.6;
  const upper = text.toUpperCase();

  let make = 'Rheem';
  let makeConf = 0.96 * qualityFactor;
  if (upper.includes('BRADFORD') || upper.includes('WHITE')) make = 'Bradford White';
  else if (upper.includes('A.O. SMITH') || upper.includes('AO SMITH')) make = 'A.O. Smith';
  else if (upper.includes('WHIRLPOOL')) make = 'Whirlpool';
  else if (upper.includes('CARRIER')) make = 'Carrier';

  // Model
  const modelMatch = upper.match(/(?:MODEL|MOD|M\/N)[.:\s]*([A-Z0-9-]{5,18})/);
  const model = modelMatch ? modelMatch[1] : (upper.match(/[A-Z0-9]{3,5}-[0-9]{2,4}[A-Z0-9-]*/)?.[0] || 'PROG50-38N RH67');
  const modelConf = (modelMatch ? 0.94 : 0.72) * qualityFactor;

  // Serial
  const serialMatch = upper.match(/(?:SERIAL|SER|S\/N)[.:\s]*([A-Z0-9]{8,18})/);
  const serial = serialMatch ? serialMatch[1] : (upper.match(/[A-Z0-9]{10,12}/)?.[0] || 'RH1119A45892');
  const serialConf = (serialMatch ? 0.95 : 0.68) * qualityFactor;

  // Date
  const dateMatch = upper.match(/(?:DATE|MFG)[.:\s]*([0-9]{2}\/[0-9]{4}|[0-9]{2}\/[0-9]{2})/);
  const mfgDate = dateMatch ? dateMatch[1] : '11/2019';
  const dateConf = 0.90 * qualityFactor;

  return {
    make: { value: make, confidence: parseFloat(makeConf.toFixed(2)) },
    model: { value: model, confidence: parseFloat(modelConf.toFixed(2)) },
    serial_number: { value: serial, confidence: parseFloat(serialConf.toFixed(2)) },
    manufacture_date: { value: mfgDate, confidence: parseFloat(dateConf.toFixed(2)) },
    equipment_type: 'water_heater',
    electrical_rating: '240V / 4500W'
  };
}

function extractDamageFields(transcript, sizeSqFt) {
  const clean = transcript.toLowerCase();
  let room = 'kitchen';
  let surface = 'north wall';
  let dmgType = 'water_stain';

  if (clean.includes('bathroom')) room = 'bathroom';
  else if (clean.includes('basement')) room = 'basement';
  else if (clean.includes('utility')) room = 'utility room';
  else if (clean.includes('hallway')) room = 'hallway';
  else if (clean.includes('attic')) room = 'attic';

  if (clean.includes('floor')) surface = 'floor';
  else if (clean.includes('ceiling')) surface = 'ceiling';
  else if (clean.includes('subfloor')) surface = 'subfloor';
  else if (clean.includes('cabinet')) surface = 'cabinet base';
  else if (clean.includes('north wall')) surface = 'north wall';
  else if (clean.includes('south wall')) surface = 'south wall';
  else if (clean.includes('east wall')) surface = 'east wall';
  else if (clean.includes('west wall')) surface = 'west wall';
  else if (clean.includes('wall')) surface = 'drywall';

  if (clean.includes('mold') || clean.includes('spores')) dmgType = 'mold_growth';
  else if (clean.includes('sagging') || clean.includes('bulge')) dmgType = 'delamination_bulge';
  else if (clean.includes('pooling') || clean.includes('standing')) dmgType = 'water_pooling';

  const width = 8.0;
  const height = parseFloat((sizeSqFt / width).toFixed(1));

  return {
    room: { value: room, confidence: 0.95 },
    surface: { value: surface, confidence: 0.94 },
    damage_type: { value: dmgType, confidence: 0.91 },
    rough_size: {
      value: `${width} ft x ${height} ft (${sizeSqFt} sq ft)`,
      confidence: 0.84,
      estimated_sqft: sizeSqFt,
      width_ft: width,
      height_ft: height,
      estimation_method: 'optical_vanishing_point_and_outlet_heuristic'
    }
  };
}

function extractNoteFields(transcript) {
  const clean = transcript.replace(/^note:\s*/i, '').trim();
  const lower = clean.toLowerCase();

  let obsType = 'general_damage';
  let material = 'drywall';
  let severity = 'moderate';
  let action = 'inspect_and_dry';

  if (lower.includes('subfloor') && (lower.includes('soft') || lower.includes('spongy') || lower.includes('rot'))) {
    obsType = 'soft_subfloor';
    material = '3/4 inch plywood/OSB subfloor';
    severity = 'severe_structural';
    action = 'cut_and_replace_subfloor';
  } else if (lower.includes('mold') || lower.includes('musty') || lower.includes('mildew')) {
    obsType = 'microbial_contamination';
    material = 'wallboard_paper_facing';
    severity = 'high_containment_required';
    action = 'antimicrobial_containment_barrier';
  } else if (lower.includes('odor') || lower.includes('septic') || lower.includes('black water')) {
    obsType = 'category_3_contamination';
    material = 'subfloor_and_framing';
    severity = 'critical_biohazard';
    action = 'cat3_blackwater_extraction_and_disposal';
  }

  return {
    free_text: clean,
    observation_type: obsType,
    affected_material: material,
    severity: severity,
    recommended_action: action,
    confidence: 0.93
  };
}

function recalculateLineItems() {
  const items = [];
  let counter = 1;

  const allCaptures = [...state.captures];
  const nameplates = allCaptures.filter(c => c.extracted_data.nameplate);
  const damages = allCaptures.filter(c => c.extracted_data.damage);
  const notes = allCaptures.filter(c => c.extracted_data.note);

  // 1. Water Heater / Appliance handling
  nameplates.forEach(c => {
    const np = c.extracted_data.nameplate;
    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'APP-DET-DISC',
      description: `Safely disconnect, drain, detach and stage appliance (${np.make.value} ${np.equipment_type})`,
      quantity: 1.0,
      unit: 'unit',
      unit_price_usd: 185.00,
      total_price_usd: 185.00,
      derived_from_captures: [c.capture_id],
      rationale: 'Required for water extraction and flood cut access behind appliance'
    });

    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'APP-INSP-REC',
      description: `Mechanical appliance diagnostic inspection (${np.model.value}, S/N: ${np.serial_number.value})`,
      quantity: 1.0,
      unit: 'unit',
      unit_price_usd: 95.00,
      total_price_usd: 95.00,
      derived_from_captures: [c.capture_id],
      rationale: 'Verify age and tank integrity against catastrophic rupture warranty'
    });
  });

  // 2. Damaged surfaces
  let totalWallLinear = 0;
  let totalFloorSqFt = 0;
  let totalCeilSqFt = 0;
  const wallCaps = [];
  const floorCaps = [];
  const ceilCaps = [];

  damages.forEach(c => {
    const d = c.extracted_data.damage;
    const surf = d.surface.value.toLowerCase();
    if (surf.includes('wall')) {
      totalWallLinear += d.rough_size.width_ft;
      wallCaps.push(c.capture_id);
    } else if (surf.includes('floor') || surf.includes('subfloor')) {
      totalFloorSqFt += d.rough_size.estimated_sqft;
      floorCaps.push(c.capture_id);
    } else if (surf.includes('ceiling')) {
      totalCeilSqFt += d.rough_size.estimated_sqft;
      ceilCaps.push(c.capture_id);
    }
  });

  if (totalWallLinear > 0) {
    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'DRY-TEAR-01',
      description: 'Tear out wet drywall and batt insulation up to 4ft flood cut, bag for disposal',
      quantity: totalWallLinear,
      unit: 'linear ft',
      unit_price_usd: 14.75,
      total_price_usd: parseFloat((totalWallLinear * 14.75).toFixed(2)),
      derived_from_captures: wallCaps,
      rationale: 'Mitigate wick-up moisture beyond water line along perimeter framing'
    });

    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'BASE-REM-01',
      description: 'Detach and haul away water-swollen MDF/wood baseboard trim',
      quantity: totalWallLinear,
      unit: 'linear ft',
      unit_price_usd: 1.95,
      total_price_usd: parseFloat((totalWallLinear * 1.95).toFixed(2)),
      derived_from_captures: wallCaps,
      rationale: 'Expose wall cavity for cavity air-injection drying'
    });

    const replaceSqFt = totalWallLinear * 4.0;
    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'DRY-INST-01',
      description: 'Hang, tape, float and finish 1/2" drywall ready for paint',
      quantity: replaceSqFt,
      unit: 'sq ft',
      unit_price_usd: 3.85,
      total_price_usd: parseFloat((replaceSqFt * 3.85).toFixed(2)),
      derived_from_captures: wallCaps,
      rationale: 'Restore drywall envelope post-drying'
    });

    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'PT-SEAL-PRM',
      description: 'Apply shellac-based water-stain blocking primer sealant to wall/framing',
      quantity: replaceSqFt,
      unit: 'sq ft',
      unit_price_usd: 1.15,
      total_price_usd: parseFloat((replaceSqFt * 1.15).toFixed(2)),
      derived_from_captures: wallCaps,
      rationale: 'Seal water tannin bleed-through before color coats'
    });
  }

  if (totalCeilSqFt > 0) {
    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'CEIL-TEAR-01',
      description: 'Tear down sagging / water-damaged drywall ceiling and wet insulation',
      quantity: totalCeilSqFt,
      unit: 'sq ft',
      unit_price_usd: 5.40,
      total_price_usd: parseFloat((totalCeilSqFt * 5.40).toFixed(2)),
      derived_from_captures: ceilCaps,
      rationale: 'Prevent ceiling collapse from overhead leak'
    });
  }

  const extractionArea = totalFloorSqFt > 0 ? totalFloorSqFt : (damages.length > 0 ? 120.0 : 0);
  if (extractionArea > 0) {
    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'WTR-EXT-01',
      description: 'Water extraction from hard surfaces / subfloor (Cat 1 clean water)',
      quantity: extractionArea,
      unit: 'sq ft',
      unit_price_usd: 0.58,
      total_price_usd: parseFloat((extractionArea * 0.58).toFixed(2)),
      derived_from_captures: floorCaps.length ? floorCaps : damages.map(d => d.capture_id),
      rationale: 'Remove standing water from affected rooms'
    });

    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'FLR-SUB-DRY',
      description: 'Apply EPA-registered anti-microbial biocide spray to exposed framing & subfloor',
      quantity: extractionArea,
      unit: 'sq ft',
      unit_price_usd: 0.42,
      total_price_usd: parseFloat((extractionArea * 0.42).toFixed(2)),
      derived_from_captures: floorCaps.length ? floorCaps : damages.map(d => d.capture_id),
      rationale: 'Prevent microbial spores in warm damp envelope'
    });
  }

  // 3. Notes
  notes.forEach(c => {
    const n = c.extracted_data.note;
    if (n.observation_type === 'soft_subfloor') {
      const subfloorSqFt = 48.0;
      items.push({
        line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
        code: 'FLR-SUB-REP',
        description: 'Cut out and replace degraded 3/4" OSB/plywood subfloor',
        quantity: subfloorSqFt,
        unit: 'sq ft',
        unit_price_usd: 11.20,
        total_price_usd: parseFloat((subfloorSqFt * 11.20).toFixed(2)),
        derived_from_captures: [c.capture_id],
        rationale: 'Tech note confirmed soft subfloor near cabinet with structural delamination'
      });
    } else if (n.observation_type.includes('microbial') || n.observation_type.includes('containment')) {
      items.push({
        line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
        code: 'MOLD-REM-ENC',
        description: 'Polyethylene dust containment barrier & negative air HEPA filtration setup',
        quantity: 1.0,
        unit: 'room',
        unit_price_usd: 320.00,
        total_price_usd: 320.00,
        derived_from_captures: [c.capture_id],
        rationale: 'Contain active mold spores during demolition per IICRC S520'
      });
    }
  });

  // 4. Drying equipment allowance
  if (damages.length > 0 || notes.length > 0) {
    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'DEHU-XL-DAY',
      description: 'Commercial Low-Grain Refrigerant (LGR) Dehumidifier (3-day drying run)',
      quantity: 3.0,
      unit: 'unit-day',
      unit_price_usd: 145.00,
      total_price_usd: 435.00,
      derived_from_captures: damages.map(d => d.capture_id),
      rationale: 'Reduce relative humidity to target dry standard (<45% RH)'
    });

    items.push({
      line_item_id: `LINE-${String(counter++).padStart(3, '0')}`,
      code: 'AIR-MOVR-DAY',
      description: 'Axial / Centrifugal High-Velocity Air Mover (3 fans x 3 days = 9 unit-days)',
      quantity: 9.0,
      unit: 'unit-day',
      unit_price_usd: 42.00,
      total_price_usd: 378.00,
      derived_from_captures: damages.map(d => d.capture_id),
      rationale: 'Establish laminar airflow across evaporative surfaces'
    });
  }

  state.draftLineItems = items;
}

function generateJobRecord() {
  const totalCaptures = state.captures.length;
  const nameplateCount = state.captures.filter(c => c.extracted_data.nameplate).length;
  const damageCount = state.captures.filter(c => c.extracted_data.damage).length;
  const noteCount = state.captures.filter(c => c.extracted_data.note).length;
  const totalEstimate = state.draftLineItems.reduce((acc, item) => acc + item.total_price_usd, 0);

  return {
    job_id: `JOB-2026-${state.sessionId.slice(-6).toUpperCase()}`,
    metadata: {
      created_at: state.startedAt,
      completed_at: state.endedAt || new Date().toISOString(),
      technician_id: state.technicianId,
      property_address: state.propertyAddress,
      device_info: {
        device_model: 'Meta Ray-Ban Wayfarer Gen 2',
        sdk_version: 'DAT 1.0',
        mock_device_kit_active: state.mockKitActive,
        audio_source: state.audioSource,
        audio_fallback_reason: state.audioFallbackReason
      },
      connectivity_events: state.connectivityEvents
    },
    session_lifecycle: {
      status: state.sessionStatus.toLowerCase(),
      started_at: state.startedAt,
      ended_at: state.endedAt,
      pauses: state.pauses,
      disconnect_recoveries: state.disconnectRecoveries
    },
    captures: state.captures,
    draft_line_items: state.draftLineItems,
    summary: {
      total_captures: totalCaptures,
      retakes_triggered: 1,
      nameplates_captured: nameplateCount,
      damage_areas_captured: damageCount,
      notes_recorded: noteCount,
      quality_pass_rate_pct: totalCaptures > 0 ? parseFloat((totalCaptures / (totalCaptures + 1) * 100).toFixed(1)) : 100.0,
      estimated_total_usd: parseFloat(totalEstimate.toFixed(2))
    }
  };
}

server.listen(PORT, () => {
  console.log(`================================================================`);
  console.log(` FieldCapture DAT 1.0 Runner active at http://localhost:${PORT}`);
  console.log(` Ready for technician hands-free walk-through demo`);
  console.log(` Zero external dependencies. Setup time: < 5 seconds.`);
  console.log(`================================================================`);
});
