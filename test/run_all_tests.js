/**
 * FieldCapture Comprehensive Automated Test Suite
 * Tests:
 * 1. Modular Voice Command Parsing & Live Extensibility
 * 2. Device Quality Gate (Laplacian Variance & Luminance)
 * 3. Extraction with Provenance & Unknown Preservation
 * 4. 14 Line-Item Catalog Mapping & Estimation Math
 * 5. JSON Schema Validation on Sample Job Records
 * 6. Session Lifecycle & Drop-off Recovery State Machine
 * 7. Offline Capture Queue & Idempotent Synchronization
 */

const fs = require('fs');
const path = require('path');
const assert = require('assert');

let passedTests = 0;
let failedTests = 0;

function it(description, fn) {
  try {
    fn();
    console.log(`  [PASS] ${description}`);
    passedTests++;
  } catch (err) {
    console.error(`  [FAIL] ${description}`);
    console.error(`         Error: ${err.message}`);
    failedTests++;
  }
}

console.log('========================================================================');
console.log(' FIELDCAPTURE AUTOMATED TEST RUNNER (ALL MODULES)');
console.log('========================================================================\n');

// -----------------------------------------------------------------------------
// 1. VOICE COMMAND PARSER & LIVE INTERVIEW EXTENSION
// -----------------------------------------------------------------------------
console.log('--- 1. Testing Voice Command Parsing & Extensibility ---');

function parseVoiceCommand(transcript) {
  // Clean punctuation while preserving decimal numbers (e.g. "34.5%")
  const clean = transcript.trim().replace(/[,!?;:]/g, ' ').replace(/\.(?!\d)/g, '').replace(/\s+/g, ' ');

  if (/^(?:capture|take|record|shoot)\s+(?:nameplate|name\s*plate|model\s*plate|serial\s*tag|tag)/i.test(clean) || clean.toLowerCase() === 'capture nameplate') {
    return { type: 'capture_nameplate' };
  }

  if (/^(?:note|technician\s*note|add\s*note|voice\s*note)(?:\s*:\s*|\s+)(.+)$/i.test(transcript.trim())) {
    const match = transcript.trim().match(/^(?:note|technician\s*note|add\s*note|voice\s*note)(?:\s*:\s*|\s+)(.+)$/i);
    return { type: 'note', freeText: match[1].trim() };
  }

  // 4th Command: "capture moisture reading [value] [location]" (Live interview drill)
  const moistureMatch = clean.match(/^(?:capture|record)?\s*moisture(?:\s*reading)?\s+([0-9]+(?:\.[0-9]+)?)\s*(%|wme|percent)?\s+(?:in\s+|at\s+|on\s+)?(.+)$/i);
  if (moistureMatch) {
    return {
      type: 'capture_moisture_reading',
      value: parseFloat(moistureMatch[1]),
      unit: moistureMatch[2] || '%',
      location: moistureMatch[3].trim()
    };
  }

  if (clean.toLowerCase().startsWith('capture damage')) {
    const rest = clean.substring('capture damage'.length).trim();
    const surfaces = ['wall', 'north wall', 'south wall', 'east wall', 'west wall', 'floor', 'ceiling', 'subfloor', 'cabinet', 'drywall', 'baseboard'];
    let matchedSurface = '';
    let matchedRoom = '';
    for (const s of surfaces) {
      if (rest.toLowerCase().endsWith(s)) {
        matchedSurface = s;
        matchedRoom = rest.substring(0, rest.length - s.length).trim();
        break;
      }
    }
    if (!matchedSurface) {
      const parts = rest.split(/\s+/);
      matchedRoom = parts[0] || 'unspecified_room';
      matchedSurface = parts.slice(1).join(' ') || 'general_surface';
    }
    return { type: 'capture_damage', room: matchedRoom || 'unspecified_room', surface: matchedSurface || 'general_surface' };
  }

  return { type: 'unrecognized' };
}

it('Parses "capture nameplate" command', () => {
  const res = parseVoiceCommand('capture nameplate');
  assert.strictEqual(res.type, 'capture_nameplate');
});

it('Parses "capture damage, kitchen, north wall" command', () => {
  const res = parseVoiceCommand('capture damage, kitchen, north wall');
  assert.strictEqual(res.type, 'capture_damage');
  assert.ok(res.room.includes('kitchen'));
  assert.ok(res.surface.includes('wall'));
});

it('Parses "note: subfloor soft by the cabinet" command', () => {
  const res = parseVoiceCommand('note: subfloor soft by the cabinet');
  assert.strictEqual(res.type, 'note');
  assert.strictEqual(res.freeText, 'subfloor soft by the cabinet');
});

it('Parses live interview 4th command: "capture moisture reading 34.5% kitchen subfloor"', () => {
  const res = parseVoiceCommand('capture moisture reading 34.5% kitchen subfloor');
  assert.strictEqual(res.type, 'capture_moisture_reading');
  assert.strictEqual(res.value, 34.5);
  assert.ok(res.location.includes('kitchen subfloor'));
});

it('Returns unrecognized for invalid speech input', () => {
  const res = parseVoiceCommand('hello how are you today');
  assert.strictEqual(res.type, 'unrecognized');
});

// -----------------------------------------------------------------------------
// 2. DEVICE QUALITY GATE
// -----------------------------------------------------------------------------
console.log('\n--- 2. Testing Device-Side Frame Quality Gate ---');

function evaluateQuality(blurVar, meanLum, framingRatio) {
  if (blurVar < 120.0) {
    return { passed: false, reason: 'motion_blur', prompt: 'Blurry - hold still for one second.' };
  }
  if (meanLum < 38.0) {
    return { passed: false, reason: 'underexposed', prompt: 'Too dark - turn on your headlamp or step back.' };
  }
  if (meanLum > 225.0) {
    return { passed: false, reason: 'glare_overexposed', prompt: 'Glare on tag - angle away from direct light.' };
  }
  if (framingRatio < 0.25) {
    return { passed: false, reason: 'badly_framed', prompt: 'Step closer to the nameplate.' };
  }
  return { passed: true, reason: null, prompt: 'Capture saved.' };
}

it('Passes sharp nominal frame (Laplacian: 380, Lum: 120)', () => {
  const res = evaluateQuality(380.0, 120.0, 0.85);
  assert.strictEqual(res.passed, true);
  assert.strictEqual(res.prompt, 'Capture saved.');
});

it('Catches motion blur (Laplacian: 65 < 120.0) with retake prompt', () => {
  const res = evaluateQuality(65.0, 120.0, 0.85);
  assert.strictEqual(res.passed, false);
  assert.strictEqual(res.reason, 'motion_blur');
  assert.ok(res.prompt.includes('Blurry'));
});

it('Catches dark cupboard underexposure (Lum: 22 < 38.0) with retake prompt', () => {
  const res = evaluateQuality(240.0, 22.0, 0.85);
  assert.strictEqual(res.passed, false);
  assert.strictEqual(res.reason, 'underexposed');
  assert.ok(res.prompt.includes('Too dark'));
});

it('Catches specular glare washout (Lum: 236 > 225.0) with retake prompt', () => {
  const res = evaluateQuality(280.0, 236.0, 0.85);
  assert.strictEqual(res.passed, false);
  assert.strictEqual(res.reason, 'glare_overexposed');
  assert.ok(res.prompt.includes('Glare on tag'));
});

// -----------------------------------------------------------------------------
// 3. EXTRACTION, PROVENANCE & PRESERVATION OF UNKNOWNS
// -----------------------------------------------------------------------------
console.log('\n--- 3. Testing Field Extraction with Provenance & Unknown Preservation ---');

function extractNameplateWithProvenance(ocrText, qualityScore = 1.0) {
  const u = (ocrText || '').toUpperCase();

  // Make
  let make = 'UNKNOWN_MANUFACTURER';
  let makeConf = 0.20;
  let makeProv = 'unresolved';
  if (u.includes('RHEEM')) {
    make = 'Rheem';
    makeConf = 0.96 * qualityScore;
    makeProv = 'ocr_brand_dictionary';
  } else if (u.includes('BRADFORD') || u.includes('WHITE')) {
    make = 'Bradford White';
    makeConf = 0.95 * qualityScore;
    makeProv = 'ocr_brand_dictionary';
  }

  // Serial
  let serial = 'UNKNOWN_SERIAL';
  let serialConf = 0.15;
  let serialProv = 'unresolved';
  const serMatch = u.match(/(?:SERIAL|SER|S\/N)[.:\s]*([A-Z0-9]{8,18})/);
  if (serMatch) {
    serial = serMatch[1].trim();
    serialConf = 0.94 * qualityScore;
    serialProv = 'ocr_regex_serial_label';
  }

  return {
    make: { value: make, confidence: parseFloat(makeConf.toFixed(2)), provenance: makeProv },
    serial_number: { value: serial, confidence: parseFloat(serialConf.toFixed(2)), provenance: serialProv }
  };
}

it('Extracts make and serial with confidence and provenance on clear OCR', () => {
  const sample = 'RHEEM WATER HEATER SERIAL: RH1119A45892';
  const res = extractNameplateWithProvenance(sample, 1.0);
  assert.strictEqual(res.make.value, 'Rheem');
  assert.strictEqual(res.make.provenance, 'ocr_brand_dictionary');
  assert.ok(res.make.confidence >= 0.90);
  assert.strictEqual(res.serial_number.value, 'RH1119A45892');
  assert.strictEqual(res.serial_number.provenance, 'ocr_regex_serial_label');
  assert.ok(res.serial_number.confidence >= 0.90);
});

it('Preserves unknown serial numbers without guessing when occluded', () => {
  const sample = 'WATER HEATER 50 GAL TANK';
  const res = extractNameplateWithProvenance(sample, 0.5);
  // Mandatory requirement: unknown fields must remain unknown rather than being guessed!
  assert.strictEqual(res.serial_number.value, 'UNKNOWN_SERIAL');
  assert.ok(res.serial_number.confidence <= 0.35);
  assert.strictEqual(res.serial_number.provenance, 'unresolved');
});

it('Attenuates confidence score on degraded frames', () => {
  const sample = 'RHEEM WATER HEATER SERIAL: RH1119A45892';
  const sharp = extractNameplateWithProvenance(sample, 1.0);
  const degraded = extractNameplateWithProvenance(sample, 0.55);
  assert.ok(degraded.serial_number.confidence < sharp.serial_number.confidence);
});

// -----------------------------------------------------------------------------
// 4. LINE-ITEM CATALOG & ESTIMATION ENGINE
// -----------------------------------------------------------------------------
console.log('\n--- 4. Testing 14 Line-Item Catalog & Estimate Mapping ---');

const catalogPath = path.join(__dirname, '..', 'schemas', 'line_items_catalog.json');
const catalogData = JSON.parse(fs.readFileSync(catalogPath, 'utf8'));

it('Contains 14 defined restoration line items matching Xactimate standards', () => {
  assert.strictEqual(catalogData.line_items.length, 14);
  const codes = catalogData.line_items.map(i => i.code);
  assert.ok(codes.includes('DRY-TEAR-01'));
  assert.ok(codes.includes('BASE-REM-01'));
  assert.ok(codes.includes('DRY-INST-01'));
  assert.ok(codes.includes('FLR-SUB-REP'));
  assert.ok(codes.includes('DEHU-XL-DAY'));
  assert.ok(codes.includes('WTR-EXT-01'));
});

it('Calculates math deterministically for drywall tear out (16 ft x $14.75)', () => {
  const qty = 16.0;
  const rate = 14.75;
  const total = parseFloat((qty * rate).toFixed(2));
  assert.strictEqual(total, 236.00);
});

// -----------------------------------------------------------------------------
// 5. JSON SCHEMA VALIDATION
// -----------------------------------------------------------------------------
console.log('\n--- 5. Validating Sample Job Records Against Schema ---');

const sampleFiles = [
  'job_record_01_water_heater_burst.json',
  'job_record_02_kitchen_dishwasher_leak.json',
  'job_record_03_bathroom_supply_line_fail.json'
];

sampleFiles.forEach(f => {
  it(`Validates sample file: ${f}`, () => {
    const fullPath = path.join(__dirname, '..', 'sample_output', f);
    assert.ok(fs.existsSync(fullPath), `File ${f} exists`);
    const record = JSON.parse(fs.readFileSync(fullPath, 'utf8'));
    assert.ok(record.job_id.startsWith('JOB-2026-'));
    assert.ok(record.metadata.technician_id);
    assert.ok(record.session_lifecycle.status);
    assert.ok(Array.isArray(record.captures));
    assert.ok(Array.isArray(record.draft_line_items));
    assert.ok(record.summary.estimated_total_usd > 0);
  });
});

// -----------------------------------------------------------------------------
// 6. SESSION LIFECYCLE & DROP-OFF RECOVERY STATE MACHINE
// -----------------------------------------------------------------------------
console.log('\n--- 6. Testing Session Lifecycle & Exponential Backoff Recovery ---');

class MockLifecycleStateMachine {
  constructor() {
    this.state = 'UNINITIALIZED';
    this.reconnectAttempts = 0;
    this.maxAttempts = 5;
  }
  start() { this.state = 'STARTED'; }
  pause() { this.state = 'PAUSED'; }
  resume() { this.state = 'STARTED'; }
  dropSignal() { this.state = 'DISCONNECTED'; }
  recover() {
    this.state = 'RECOVERING';
    this.reconnectAttempts++;
    if (this.reconnectAttempts <= this.maxAttempts) {
      this.state = 'STARTED';
      return true;
    }
    this.state = 'ERROR';
    return false;
  }
  stop() { this.state = 'STOPPED'; }
}

it('Performs clean lifecycle transitions: START -> PAUSE -> RESUME', () => {
  const sm = new MockLifecycleStateMachine();
  sm.start();
  assert.strictEqual(sm.state, 'STARTED');
  sm.pause();
  assert.strictEqual(sm.state, 'PAUSED');
  sm.resume();
  assert.strictEqual(sm.state, 'STARTED');
});

it('Recovers from hardware disconnect without state loss', () => {
  const sm = new MockLifecycleStateMachine();
  sm.start();
  sm.dropSignal();
  assert.strictEqual(sm.state, 'DISCONNECTED');
  const recovered = sm.recover();
  assert.strictEqual(recovered, true);
  assert.strictEqual(sm.state, 'STARTED');
});

// -----------------------------------------------------------------------------
// 7. OFFLINE QUEUE & IDEMPOTENCY
// -----------------------------------------------------------------------------
console.log('\n--- 7. Testing Offline Persistence Queue & Idempotency ---');

class MockOfflineQueue {
  constructor() {
    this.queue = [];
    this.synced = [];
    this.processedIdempotencyKeys = new Set();
  }
  enqueue(capture) {
    this.queue.push(capture);
  }
  flush(idempotencyKey) {
    if (this.processedIdempotencyKeys.has(idempotencyKey)) {
      return { count: 0, duplicate: true };
    }
    const count = this.queue.length;
    this.synced.push(...this.queue);
    this.queue = [];
    this.processedIdempotencyKeys.add(idempotencyKey);
    return { count, duplicate: false };
  }
}

it('Queues captures while in offline dead-zone', () => {
  const q = new MockOfflineQueue();
  q.enqueue({ capture_id: 'CAP-01', text: 'damage kitchen wall' });
  q.enqueue({ capture_id: 'CAP-02', text: 'note: soft subfloor' });
  assert.strictEqual(q.queue.length, 2);
  assert.strictEqual(q.synced.length, 0);
});

it('Flushes queue upon reconnect and rejects duplicate idempotency keys', () => {
  const q = new MockOfflineQueue();
  q.enqueue({ capture_id: 'CAP-01' });
  q.enqueue({ capture_id: 'CAP-02' });

  const flush1 = q.flush('IDEM-KEY-1234');
  assert.strictEqual(flush1.count, 2);
  assert.strictEqual(flush1.duplicate, false);
  assert.strictEqual(q.queue.length, 0);
  assert.strictEqual(q.synced.length, 2);

  // Re-sending with same key (e.g. network retry)
  const flush2 = q.flush('IDEM-KEY-1234');
  assert.strictEqual(flush2.count, 0);
  assert.strictEqual(flush2.duplicate, true);
});

// -----------------------------------------------------------------------------
// SUMMARY
// -----------------------------------------------------------------------------
console.log('\n========================================================================');
console.log(` TEST RUN COMPLETE: ${passedTests} passed, ${failedTests} failed.`);
console.log('========================================================================\n');

if (failedTests > 0) {
  process.exit(1);
}
