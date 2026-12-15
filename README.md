# UOAI Captions

Privacy-first Android video captioning, translation, and subtitle export studio built around the **Universal Offline AI Provider (`com.uoai.provider`)** ecosystem.

Instead of bundling multi-gigabyte speech or LLM weights inside the app APK, **UOAI Captions** streams audio extraction, chunked speech recognition, context refinement, and subtitle translation on-device over a strictly loopback connection (`http://127.0.0.1:8765/v1`) — keeping the release APK compact (`6.27 MB` / `~3.8 MB` Play AAB delivery estimate) while supporting everything from quick vertical Reels to 1-hour+ long-form videos completely offline with zero subscriptions or paywalls.

---

## Key Features

- **Unlimited Offline Captioning (Short Reels to 1-Hour+ Videos):** Supported containers include `MP4`, `MOV`, `MKV`, and `WebM`. Audio is decoded lazily (`StreamingAudioExtractor`) and segmented into ~`50s` / ≤`1.85 MiB` mono 16 kHz PCM WAV chunks (`AudioChunker`) with `1.2s` overlap stitching (`ChunkStitcher`) and crash-safe Room checkpoint recovery (`CaptionPipelineOrchestrator`).
- **Context-Aware LLM Refinement:** Cleans up casing, punctuation, names, and terminology (`GemmaRefinementEngine` + `RefinementValidator` drift guard) using models loaded inside the companion UOAI Provider.
- **Offline Multilingual Translation (14 Languages):** Translate cues locally via `CaptionTranslatorEngine` in **Replace** or **Bilingual Stacked (Original + Translation)** mode, with instant mid-batch cancellation:
  - English (`en`), Spanish (`es`), Hindi (`hi`), Hinglish (`hi-Latn`), French (`fr`), German (`de`), Portuguese (`pt`), Italian (`it`), Japanese (`ja`), Korean (`ko`), Arabic (`ar`), Indonesian (`id`), Turkish (`tr`), and Russian (`ru`).
- **10 Studio Caption Templates:** `Classic Studio`, `Creator Bold`, `Viral Impact`, `Cinema Poster`, `Reels Pill`, `High Contrast`, `Minimal`, `Editorial`, `Light Pill`, and `Dev Mono` (`CaptionTemplate`).
- **Word-by-Word Highlighting & Typography:** Interactive word chips (and smart Auto highlight) for emphasis color, bold styling, scale pop (`1.04x–1.10x`), stroke outline, drop shadow, rounded pills/boxes, placement, and vertical social safe-zone guides.
- **10 Bundled Creator Fonts (+ System Fonts):** `Montserrat`, `Poppins`, `Inter`, `Bebas Neue`, `Anton`, `Playfair Display`, `Space Grotesk`, `Oswald`, `JetBrains Mono`, and `Bangers`, plus system Bold/Sans/Serif/Mono/Condensed styles (`CaptionFontFamily`).
- **Precision Cue Editor & Multi-Format Export:** Edit cue text inline, adjust/split/merge/nudge timestamps with undo history (`CaptionTimelineEditor`), and export non-destructively via:
  - Hardware-accelerated burned-in MP4 (`Media3ExportEngine` + OpenGL `OverlayEffect`, original resolution or `1080p` fallback) saved cleanly through `MediaStore.Video` (`IS_PENDING`).
  - Standards-compliant UTF-8 **`.SRT`** and **`.VTT`** subtitle files (`SubtitleSerializer`).

---

## Architecture & Privacy Model

- **Zero Bundled AI Models / Runtimes:** No `.tflite`, `.onnx`, `.gguf`, `.task`, `.litertlm`, or `.bin` weights and no Whisper/Llama/LiteRT native `.so` runtimes are shipped inside `:app`. Enforced in CI/Gradle via `verifyApkPrivacyAndNoModels` and `verifyBundlePrivacyAndNoModels`.
- **Loopback-Only Network Policy:** [AndroidManifest.xml](app/src/main/AndroidManifest.xml) locks `allowBackup="false"`, declares `<queries>` only for `com.uoai.provider`, and references [network_security_config.xml](app/src/main/res/xml/network_security_config.xml), which sets `cleartextTrafficPermitted="false"` globally and allows HTTP only on `127.0.0.1` and `localhost`.
- **External Audio Consent Gate:** If `com.uoai.provider` is configured by the user to route audio to an external backend (`EXTERNAL_AUDIO_PROVIDER_ACTIVE`), preflight halts in `AWAITING_EXTERNAL_AUDIO_CONSENT` until the user explicitly chooses to proceed or switches back to local audio.
- **Hardware-Backed Credentials:** Companion UOAI registration tokens are encrypted with a non-exportable **AES-256-GCM** key in Android Keystore (`AndroidKeystoreCredentialStore`) and scrubbed from strings/errors via `TokenRedactor`.
- **Scoped Read-Only Media Access:** Uses the Android system Photo Picker / Storage Access Framework (`content://`) rather than broad `READ_MEDIA_VIDEO` or `MANAGE_EXTERNAL_STORAGE` permissions.

---

## Module Structure

Defined in [settings.gradle.kts](settings.gradle.kts):

| Module | Responsibility |
| --- | --- |
| `:app` | Application entry point (`MainActivity`), navigation graph, Hilt setup, `CaptionJobForegroundService`, release/signing config, and privacy audit tasks |
| `:uoai-sdk` | Companion SDK (`sdk-release.aar`) for discovery & client registration with `com.uoai.provider` |
| `:core:model` | Domain models (`CaptionProject`, `CaptionCue`, `CaptionStyle`, `CaptionTemplate`, `CaptionFontFamily`, `TranslationLanguage`, `ProviderModels`) |
| `:core:uoai` | Loopback OkHttp ASR/LLM clients (`OkHttpAsrDataSource`, `OkHttpLlmChatClient`), preflight checks, single-flight executor, Keystore credential store |
| `:core:media` | Preflight inspection (`MediaPreflightInspector`), streaming PCM extraction, chunking, `Media3ExportEngine`, `CaptionBitmapOverlay`, cache cleanup |
| `:core:caption` | Timestamp alignment (`TimestampAligner`), segmentation, chunk stitching, Gemma 4 refinement, offline translation, layout math, frame renderer, `.srt`/`.vtt` serializer |
| `:core:database` | Room persistence (`ProjectDao`, `CaptionCueDao`, `CaptionStyleDao`, `CheckpointDao`) for resumable long-video pipelines |
| `:core:designsystem` | Studio dark theme tokens (`UoaiCaptionsTheme.kt`) and reusable UI primitives |
| `:feature:home` | Provider readiness dashboard, Photo Picker/SAF entry, and local recent project history |
| `:feature:preflight` | Media metadata verification, storage budget check, provider audio/LLM inspection, external-audio consent prompt |
| `:feature:processing` | Foreground pipeline execution UI with live chunk progress and safe cancellation (`CaptionPipelineOrchestrator`) |
| `:feature:editor` | Live video preview, cue editor, word highlight chips, template/font selector, offline translation sheet, and timeline timing controls |
| `:feature:export` | Non-destructive burned-in MP4 and UTF-8 `.srt`/`.vtt` export orchestrator & system share sheet |
| `:feature:diagnostics` | Loopback diagnostics, provider logs inspection, token reset, and temporary audio/export cache management |

---

## Tech Stack

- **Language & Build:** Kotlin `2.3.21`, Android Gradle Plugin `8.13.2`, KSP `2.3.14`, JVM Target `17`, `minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`
- **UI:** Jetpack Compose (`composeBom = 2025.04.01`), Material 3, Navigation Compose `2.8.9`
- **DI & Persistence:** Hilt `2.58`, Room `2.8.5`, Android Keystore AES-256-GCM
- **Media & Networking:** AndroidX Media3 (`1.6.1`: `ExoPlayer`, `Transformer`, `Effect`), OkHttp `4.12.0` (+ SSE), `kotlinx.serialization` `1.8.1`, Coroutines `1.11.0`

---

## Setup & Prerequisites

1. **Android Studio / SDK:** Android SDK Platform `36`, Build-Tools `36.0.0`, JDK `17`+ (tested with OpenJDK 24 / Gradle JVM target 17).
2. **Companion Provider App:** Install **Universal Offline AI Provider (`com.uoai.provider`)** on Android 10+ (`API 29+`) with at least one local ASR engine (e.g. Whisper / Gemma 4 audio) and LLM model ready.
3. **Clone & Build:**

```bash
git clone https://github.com/kumodd/uoai-captions.git
cd uoai-captions
./gradlew testDebugUnitTest
```

---

## Release Build, Optimizations & Privacy Verification

The release configuration ([app/build.gradle.kts](app/build.gradle.kts), [gradle.properties](gradle.properties), [app/proguard-rules.pro](app/proguard-rules.pro)) enables:

- **R8 Full Mode & Resource Shrinking:** `android.enableR8.fullMode=true`, `isMinifyEnabled = true`, `isShrinkResources = true`, `isCrunchPngs = true`, `android.enableResourceOptimizations=true`, `-repackageclasses 'o'`, compact `SourceFile`/`LineNumberTable` mapping, and release `Log.v/d/i` stripping.
- **Play Bundle Splits:** Language, screen density, and ABI delivery splits under `android.bundle`, plus Baseline ART Profile (`baseline.prof`).
- **Metadata & Symbols:** Disables `dependenciesInfo` and `vcsInfo`, configures `ndk { debugSymbolLevel = "SYMBOL_TABLE" }` plus `packageReleaseNativeDebugSymbols` (`app/build/outputs/native-debug-symbols/release/native-debug-symbols.zip`), and strips `/META-INF/*.version`, `LICENSE*`, `NOTICE*`, `INDEX.LIST`, `DEPENDENCIES`, `DebugProbesKt.bin`, and `kotlin-tooling-metadata.json`.

### Production Signing (Ignored from Git)

Release builds read signing credentials in order from:
1. `keystore/keystore.properties`
2. `keystore.properties` at repository root
3. Environment variables: `UOAI_KEYSTORE_PATH`, `UOAI_KEYSTORE_PASS`, `UOAI_KEYSTORE_ALIAS`, `UOAI_KEY_PASS`

(If no upload keystore config is present, local builds fall back to `debug` signing for local testing.)

```properties
# Example keystore/keystore.properties (excluded via .gitignore)
storeFile=keystore/uoai-captions-upload.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=uoai_upload
keyPassword=YOUR_KEY_PASSWORD
```

### Build & Audit Commands

```bash
# Run all unit tests (47 tests across core, app & feature modules)
./gradlew testDebugUnitTest

# Build optimized release Android App Bundle (.aab) and run privacy/no-model gate
./gradlew :app:bundleRelease :app:verifyBundlePrivacyAndNoModels

# Build release APK and run APK privacy/no-model gate
./gradlew :app:assembleRelease :app:verifyApkPrivacyAndNoModels
```

Artifacts are generated under:
- `app/build/outputs/bundle/release/app-release.aab`
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/mapping/release/mapping.txt`
- `app/build/outputs/native-debug-symbols/release/native-debug-symbols.zip`

---

## Excluded Local Artifacts (`.gitignore`)

For security and repository size hygiene, [.gitignore](.gitignore) excludes:
- Signing keys & credential docs: `keystore/`, `keystore.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pk8`, `*.pem`, `*KEYSTORE_DETAILS*`
- Play Store graphics & promo media: `play_store_assets/`, `*.mp4`, `*.mp3`, `*.wav`
- Build & IDE files: `.gradle/`, `.kotlin/`, `build/`, `*/build/`, `local.properties`, `.idea/`
