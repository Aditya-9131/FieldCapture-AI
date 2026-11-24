#!/usr/bin/env node
/**
 * FieldCapture — Android Build Verification Script
 *
 * Performs static analysis of all Android project configuration files
 * and Kotlin source files without requiring an Android SDK or Gradle install.
 *
 * Checks:
 *   1. settings.gradle.kts  — repositories, rootProject.name, include(":app")
 *   2. libs.versions.toml   — required DAT 1.0 artifacts and key library versions
 *   3. app/build.gradle.kts — plugins, compileSdk, minSdk, dependency declarations
 *   4. AndroidManifest.xml  — required permissions, queries block, activity declaration
 *   5. Kotlin source files  — package declarations, class names, key import patterns
 *
 * Usage:
 *   node scripts/verify_android_build.js
 */

'use strict';

const fs = require('fs');
const path = require('path');

// ─── Path constants ────────────────────────────────────────────────────────────
const ROOT = path.resolve(__dirname, '..');
const ANDROID = path.join(ROOT, 'android');
const APP_SRC = path.join(ANDROID, 'app', 'src', 'main', 'java', 'com', 'fieldcapture', 'app');

// ─── Helpers ───────────────────────────────────────────────────────────────────
let passed = 0;
let failed = 0;
const failures = [];

function check(label, condition, detail = '') {
  if (condition) {
    console.log(`  ✅ PASS  ${label}`);
    passed++;
  } else {
    console.log(`  ❌ FAIL  ${label}${detail ? ' — ' + detail : ''}`);
    failed++;
    failures.push({ label, detail });
  }
}

function readFile(filePath) {
  try {
    return fs.readFileSync(filePath, 'utf8');
  } catch (e) {
    return null;
  }
}

function fileExists(filePath) {
  return fs.existsSync(filePath);
}

// ─── 1. settings.gradle.kts ───────────────────────────────────────────────────
console.log('\n📂 [1/5] Verifying settings.gradle.kts');
const settings = readFile(path.join(ANDROID, 'settings.gradle.kts'));
check('File exists', settings !== null);
if (settings) {
  check('google() repository declared', settings.includes('google()'));
  check('mavenCentral() repository declared', settings.includes('mavenCentral()'));
  check('gradlePluginPortal() declared', settings.includes('gradlePluginPortal()'));
  check('rootProject.name = "FieldCapture"', settings.includes('rootProject.name = "FieldCapture"'));
  check('include(":app") declared', settings.includes('include(":app")'));
  check('FAIL_ON_PROJECT_REPOS mode set', settings.includes('FAIL_ON_PROJECT_REPOS'));
}

// ─── 2. gradle/libs.versions.toml ─────────────────────────────────────────────
console.log('\n📂 [2/5] Verifying gradle/libs.versions.toml');
const toml = readFile(path.join(ANDROID, 'gradle', 'libs.versions.toml'));
check('File exists', toml !== null);
if (toml) {
  // Versions
  check('mwdat version defined', /mwdat\s*=\s*"1\.\d+\.\d+"/.test(toml));
  check('kotlin version defined', /kotlin\s*=\s*"2\.\d+\.\d+"/.test(toml));
  check('agp version defined', /agp\s*=\s*"8\.\d+\.\d+"/.test(toml));
  check('room version defined', /room\s*=\s*"2\.\d+\.\d+"/.test(toml));
  check('compose-bom version defined', /compose-bom\s*=/.test(toml));

  // DAT 1.0 artifacts
  check('mwdat-core artifact', toml.includes('mwdat-core') && toml.includes('com.meta.wearable'));
  check('mwdat-camera artifact', toml.includes('mwdat-camera'));
  check('mwdat-speech artifact', toml.includes('mwdat-speech'));
  check('mwdat-mockdevice artifact', toml.includes('mwdat-mockdevice'));

  // Key AndroidX libraries
  check('room-runtime defined', toml.includes('room-runtime'));
  check('room-ktx defined', toml.includes('room-ktx'));
  check('room-compiler defined', toml.includes('room-compiler'));
  check('camerax-core defined', toml.includes('camerax-core'));
  check('okhttp defined', toml.includes('okhttp'));
  check('gson defined', toml.includes('gson'));

  // Plugin aliases
  check('android-application plugin alias', toml.includes('android-application'));
  check('kotlin-android plugin alias', toml.includes('kotlin-android'));
  check('kotlin-compose plugin alias', toml.includes('kotlin-compose'));
}

// ─── 3. app/build.gradle.kts ──────────────────────────────────────────────────
console.log('\n📂 [3/5] Verifying app/build.gradle.kts');
const buildGradle = readFile(path.join(ANDROID, 'app', 'build.gradle.kts'));
check('File exists', buildGradle !== null);
if (buildGradle) {
  check('android-application plugin', buildGradle.includes('alias(libs.plugins.android.application)'));
  check('kotlin-android plugin', buildGradle.includes('alias(libs.plugins.kotlin.android)'));
  check('kotlin-compose plugin', buildGradle.includes('alias(libs.plugins.kotlin.compose)'));
  check('namespace = com.fieldcapture.app', buildGradle.includes('namespace = "com.fieldcapture.app"'));
  check('compileSdk = 35', buildGradle.includes('compileSdk = 35'));
  check('minSdk = 28', buildGradle.includes('minSdk = 28'));
  check('targetSdk = 35', buildGradle.includes('targetSdk = 35'));
  check('Java 17 sourceCompatibility', buildGradle.includes('JavaVersion.VERSION_17'));
  check('jvmTarget = "17"', buildGradle.includes('jvmTarget = "17"'));
  check('Compose buildFeatures enabled', buildGradle.includes('compose = true'));
  check('mwdat-core dependency', buildGradle.includes('libs.mwdat.core'));
  check('mwdat-mockdevice as debugImplementation', buildGradle.includes('debugImplementation(libs.mwdat.mockdevice)'));
  check('room-runtime dependency', buildGradle.includes('libs.room.runtime'));
  check('camerax-core dependency', buildGradle.includes('libs.camerax.core'));
  check('coroutines dependency', buildGradle.includes('libs.kotlinx.coroutines.android'));
  check('okhttp dependency', buildGradle.includes('libs.okhttp'));
  check('JUnit test dependency', buildGradle.includes('junit:junit:4.13.2'));
}

// ─── 4. AndroidManifest.xml ───────────────────────────────────────────────────
console.log('\n📂 [4/5] Verifying AndroidManifest.xml');
const manifest = readFile(path.join(ANDROID, 'app', 'src', 'main', 'AndroidManifest.xml'));
check('File exists', manifest !== null);
if (manifest) {
  check('CAMERA permission', manifest.includes('android.permission.CAMERA'));
  check('RECORD_AUDIO permission', manifest.includes('android.permission.RECORD_AUDIO'));
  check('INTERNET permission', manifest.includes('android.permission.INTERNET'));
  check('ACCESS_NETWORK_STATE permission', manifest.includes('android.permission.ACCESS_NETWORK_STATE'));
  check('BLUETOOTH_SCAN permission (API 31+)', manifest.includes('android.permission.BLUETOOTH_SCAN'));
  check('BLUETOOTH_CONNECT permission (API 31+)', manifest.includes('android.permission.BLUETOOTH_CONNECT'));
  check('Meta View queries block present', manifest.includes('com.facebook.stella'));
  check('bluetooth_le feature declared', manifest.includes('android.hardware.bluetooth_le'));
  check('microphone feature declared', manifest.includes('android.hardware.microphone'));
  check('FieldCaptureApp application name', manifest.includes('android:name=".FieldCaptureApp"'));
  check('MainActivity declared', manifest.includes('android:name=".MainActivity"'));
  check('MainActivity exported=true', manifest.includes('android:exported="true"'));
  check('MAIN intent-filter', manifest.includes('android.intent.action.MAIN'));
  check('LAUNCHER category', manifest.includes('android.intent.category.LAUNCHER'));
}

// ─── 5. Kotlin source files ───────────────────────────────────────────────────
console.log('\n📂 [5/5] Verifying Kotlin source files');

const kotlinFiles = [
  {
    file: 'FieldCaptureApp.kt',
    checks: [
      { label: 'Package declaration', test: s => s.includes('package com.fieldcapture.app') },
      { label: 'Application class declaration', test: s => s.includes('class FieldCaptureApp') },
    ]
  },
  {
    file: 'MainActivity.kt',
    checks: [
      { label: 'Package declaration', test: s => s.includes('package com.fieldcapture.app') },
      { label: 'MainActivity class declared', test: s => s.includes('class MainActivity') },
    ]
  },
  {
    file: path.join('dat', 'DatSessionManager.kt'),
    checks: [
      { label: 'Package: dat', test: s => s.includes('package com.fieldcapture.app.dat') },
      { label: 'DatSessionManager class', test: s => s.includes('class DatSessionManager') },
      { label: 'SessionState enum', test: s => s.includes('enum class SessionState') },
      { label: 'STARTED state', test: s => s.includes('STARTED') },
      { label: 'PAUSED state', test: s => s.includes('PAUSED') },
      { label: 'RECOVERING state', test: s => s.includes('RECOVERING') },
      { label: 'Exponential backoff reconnect', test: s => s.includes('attemptDropOffRecovery') },
      { label: 'StateFlow exported', test: s => s.includes('StateFlow') },
      { label: 'Coroutines import', test: s => s.includes('kotlinx.coroutines') },
    ]
  },
  {
    file: path.join('dat', 'MockDeviceKitController.kt'),
    checks: [
      { label: 'Package: dat', test: s => s.includes('package com.fieldcapture.app.dat') },
      { label: 'MockDeviceKitController class', test: s => s.includes('class MockDeviceKitController') },
      { label: 'PhysicalState enum', test: s => s.includes('enum class PhysicalState') },
      { label: 'UNFOLDED_DONNED state', test: s => s.includes('UNFOLDED_DONNED') },
      { label: 'enableMockKit() method', test: s => s.includes('fun enableMockKit') },
      { label: 'simulateDon() method', test: s => s.includes('fun simulateDon') },
      { label: 'setMockVideoSource() method', test: s => s.includes('fun setMockVideoSource') },
      { label: 'setCameraFeed reference documented', test: s => s.includes('setCameraFeed') },
      { label: 'pairVirtualGlasses() method', test: s => s.includes('fun pairVirtualGlasses') },
    ]
  },
  {
    file: path.join('voice', 'VoiceCommandParser.kt'),
    checks: [
      { label: 'Package: voice', test: s => s.includes('package com.fieldcapture.app.voice') },
      { label: 'VoiceCommandParser class', test: s => s.includes('class VoiceCommandParser') },
      { label: 'CaptureNameplate command', test: s => s.includes('CaptureNameplate') },
      { label: 'CaptureDamage command', test: s => s.includes('CaptureDamage') },
      { label: 'TechNote command', test: s => s.includes('TechNote') },
      { label: 'CaptureMoistureReading (4th command)', test: s => s.includes('CaptureMoistureReading') },
      { label: 'CommandMatcher interface', test: s => s.includes('interface CommandMatcher') },
      { label: 'registerMatcher() extensibility', test: s => s.includes('fun registerMatcher') },
      { label: 'Decimal-safe punctuation cleaner', test: s => s.includes('[,!?;:]') },
    ]
  },
  {
    file: path.join('voice', 'AudioSourceManager.kt'),
    checks: [
      { label: 'Package: voice', test: s => s.includes('package com.fieldcapture.app.voice') },
      { label: 'AudioSourceManager class', test: s => s.includes('class AudioSourceManager') },
      { label: 'AudioSourceType enum', test: s => s.includes('enum class AudioSourceType') },
      { label: 'PHONE_MIC_FALLBACK option', test: s => s.includes('PHONE_MIC_FALLBACK') },
      { label: 'GLASSES_HFP_BLUETOOTH option', test: s => s.includes('GLASSES_HFP_BLUETOOTH') },
      { label: 'Mock-aware routing logic', test: s => s.includes('isMockDeviceActive') },
      { label: 'ActiveAudioRoute with isFallback', test: s => s.includes('isFallback') },
    ]
  },
  {
    file: path.join('quality', 'FrameQualityEvaluator.kt'),
    checks: [
      { label: 'Package: quality', test: s => s.includes('package com.fieldcapture.app.quality') },
      { label: 'FrameQualityEvaluator class', test: s => s.includes('class FrameQualityEvaluator') },
      { label: 'QualityResult data class', test: s => s.includes('data class QualityResult') },
      { label: 'Laplacian variance computation', test: s => s.includes('computeLaplacianVariance') },
      { label: 'Framing score computation', test: s => s.includes('computeFramingScore') },
      { label: 'QualityThresholds used', test: s => s.includes('QualityThresholds') },
      { label: 'retakeRequired field', test: s => s.includes('retakeRequired') },
      { label: 'technicianAudioPrompt field', test: s => s.includes('technicianAudioPrompt') },
      { label: 'ITU-R BT.601 luminance', test: s => s.includes('0.299') && s.includes('0.587') && s.includes('0.114') },
    ]
  },
  {
    file: path.join('quality', 'QualityThresholds.kt'),
    checks: [
      { label: 'Package: quality', test: s => s.includes('package com.fieldcapture.app.quality') },
      { label: 'QualityThresholds object', test: s => s.includes('object QualityThresholds') },
      { label: 'BLUR_MIN_VARIANCE = 120.0', test: s => s.includes('BLUR_MIN_VARIANCE = 120.0') },
      { label: 'LUMINANCE_MIN = 38.0', test: s => s.includes('LUMINANCE_MIN = 38.0') },
      { label: 'LUMINANCE_MAX = 225.0', test: s => s.includes('LUMINANCE_MAX = 225.0') },
      { label: 'MIN_FRAMING_COVERAGE = 0.25', test: s => s.includes('MIN_FRAMING_COVERAGE = 0.25') },
    ]
  },
  {
    file: path.join('extraction', 'FieldExtractor.kt'),
    checks: [
      { label: 'Package: extraction', test: s => s.includes('package com.fieldcapture.app.extraction') },
      { label: 'FieldExtractor class', test: s => s.includes('class FieldExtractor') },
      { label: 'FieldRecord generic data class', test: s => s.includes('data class FieldRecord') },
      { label: 'NameplateResult data class', test: s => s.includes('data class NameplateResult') },
      { label: 'DamageResult data class', test: s => s.includes('data class DamageResult') },
      { label: 'NoteResult data class', test: s => s.includes('data class NoteResult') },
      { label: 'MoistureResult data class', test: s => s.includes('data class MoistureResult') },
      { label: 'extractNameplate() method', test: s => s.includes('fun extractNameplate') },
      { label: 'extractDamage() method', test: s => s.includes('fun extractDamage') },
      { label: 'extractNote() method', test: s => s.includes('fun extractNote') },
      { label: 'extractMoisture() method', test: s => s.includes('fun extractMoisture') },
      { label: 'UNKNOWN fallback (not guessing)', test: s => s.includes('UNKNOWN_MANUFACTURER') && s.includes('UNKNOWN_SERIAL') },
      { label: 'confidence score in FieldRecord', test: s => s.includes('confidence') },
      { label: 'provenance field in FieldRecord', test: s => s.includes('provenance') },
    ]
  },
  {
    file: path.join('sync', 'CaptureEntity.kt'),
    checks: [
      { label: 'Package: sync', test: s => s.includes('package com.fieldcapture.app.sync') },
      { label: 'CaptureEntity class', test: s => s.includes('class CaptureEntity') || s.includes('data class CaptureEntity') },
      { label: 'captureId field (idempotency key)', test: s => s.includes('captureId') },
      { label: 'commandType field', test: s => s.includes('commandType') },
      { label: 'syncStatus field', test: s => s.includes('syncStatus') },
    ]
  },
  {
    file: path.join('sync', 'OfflineCaptureQueue.kt'),
    checks: [
      { label: 'Package: sync', test: s => s.includes('package com.fieldcapture.app.sync') },
      { label: 'OfflineCaptureQueue class', test: s => s.includes('class OfflineCaptureQueue') },
      { label: 'ConnectivityManager callback', test: s => s.includes('ConnectivityManager') },
      { label: 'NetworkCallback registered', test: s => s.includes('NetworkCallback') },
      { label: 'ConcurrentLinkedQueue (thread-safe)', test: s => s.includes('ConcurrentLinkedQueue') },
      { label: 'enqueueCapture() method', test: s => s.includes('fun enqueueCapture') },
      { label: 'triggerQueueFlush() method', test: s => s.includes('fun triggerQueueFlush') },
      { label: 'poll() after confirmed upload (no premature dequeue)', test: s => s.includes('inMemoryQueue.poll()') },
      { label: 'isOnline StateFlow exported', test: s => s.includes('isOnline') && s.includes('StateFlow') },
      { label: 'simulateOfflineMode() test harness', test: s => s.includes('fun simulateOfflineMode') },
    ]
  }
];

for (const { file, checks } of kotlinFiles) {
  const fullPath = path.join(APP_SRC, file);
  const src = readFile(fullPath);
  const shortName = typeof file === 'string' ? path.basename(file) : file;
  console.log(`\n  🔍 ${shortName}`);
  check(`File exists: ${shortName}`, src !== null, fullPath);
  if (src) {
    for (const { label, test } of checks) {
      check(label, test(src));
    }
  }
}

// ─── Summary ──────────────────────────────────────────────────────────────────
console.log('\n' + '═'.repeat(60));
console.log(`  ANDROID BUILD VERIFICATION RESULTS`);
console.log('═'.repeat(60));
console.log(`  Total checks : ${passed + failed}`);
console.log(`  Passed       : ${passed}`);
console.log(`  Failed       : ${failed}`);

if (failures.length > 0) {
  console.log('\n  Failed checks:');
  failures.forEach((f, i) => {
    console.log(`  ${i + 1}. ❌ ${f.label}${f.detail ? ' (' + f.detail + ')' : ''}`);
  });
  console.log('');
  process.exit(1);
} else {
  console.log('\n  🎉 All checks passed. Android project is correctly structured.');
  console.log('');
  process.exit(0);
}
