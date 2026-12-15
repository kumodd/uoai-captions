This High-Level System Design (HLD) defines the end-to-end architecture for the **Android AI-Powered Video Captioning Application** built on the **Universal Offline AI Provider (UOAI)** ecosystem (`com.uoai.provider`, `[http://127.0.0.1:8765/v1](http://127.0.0.1:8765/v1)`).

All architectural choices separate **confirmed UOAI constraints**, **proposed product/performance targets**, and **unresolved dependencies** (primarily `AUDIO_API_DOCUMENTATION.md`), isolating unverified audio contracts behind clean interfaces so P0 development proceeds without schema assumptions.

---

## 1. Architectural Tenets & System Boundaries

* **Zero-Weight AI Delegation:** The APK contains zero bundled model weights (`.task`, `.litertlm`, `.bin`) and zero standalone ASR/LLM native runtimes. All inference routes exclusively over Android loopback (`127.0.0.1:8765/v1`) to `com.uoai.provider`.
* **Zero External Network Footprint:** `android.permission.INTERNET` is restricted via `network_security_config.xml` to loopback cleartext (`127.0.0.1`, `localhost`). No analytics, crash reporters, ads, or cloud APIs exist in the app.
* **Single-Flight Inference Serialization:** Because UOAI executes `concurrent_generations = 1` with a global queue of 16 and a per-client queue of 4, all ASR and LLM calls pass through an in-process single-flight mutex to eliminate contention and HTTP 429 thrashing.
* **Immutable ASR Baseline:** Raw ASR transcripts are persisted in Room/SQLite immediately after transcription. Gemma 4 refinement operates strictly as a non-destructive layer that falls back cleanly to raw ASR on validation failure or timeout.
* **Single-Source Rendering Parity:** A deterministic `CaptionLayoutEngine` computes line breaks, font scaling, safe-area bounds, and box geometry once—feeding both the Media3 ExoPlayer preview overlay and the Media3 Transformer export pipeline to stay within the proposed ±2% parity target.
* **Bounded-Memory Streaming:** Media extraction, chunking, and export operate on bounded streaming buffers inside `context.cacheDir`, avoiding full-file heap allocation to prevent Android Low Memory Killer (LMK) termination of either the captioning app or `com.uoai.provider`.

| Classification | Specification Items |
| --- | --- |
| **Confirmed Constraints** | Package `com.uoai.provider`; loopback `[http://127.0.0.1:8765/v1](http://127.0.0.1:8765/v1)`; `sdk-release.aar` (~90 KB) + OkHttp hybrid client; `max_request_bytes = 2,097,152` (2 MiB); `max_tokens_limit = 32,768`; `request_timeout = 300,000 ms`; `connect_timeout = 3 s`; `concurrent_generations = 1`; global/per-client queue = 16/4; `ProviderService` uses `START_NOT_STICKY`; OS-verified `REGISTER` intent without `FLAG_ACTIVITY_NEW_TASK`; Android Keystore token storage. |
| **Proposed Targets (Pending Benchmark)** | Min SDK API 29 (Target API 35/36); 30-min video benchmark (≥95% completion); ≥30% proper-noun WER reduction; ≤15 s extraction for 10-min 1080p video; ≤256 MB heap (extraction/API) and ≤384 MB (4K export); ±250 ms chunk boundary drift; ±300 ms final sync; ±2% preview/export parity; ≤100 ms seek caption refresh; ≤2 s cancellation; 25% provisional LLM word-drift cap (pending 25% vs. 35% decision). |
| **Unresolved Dependencies** | `AUDIO_API_DOCUMENTATION.md` (payload encoding, 2 MiB applicability to audio, per-engine audio format, timestamp granularity, audio registration permission flags, exact `/v1/audio/*` DTO schemas); baseline RAM (8 GB vs. 12 GB+); MVP duration benchmark (15 vs. 30 min); final SDK vs. native client confirmation. |

---

## 2. Modular Android Architecture

The codebase follows **Clean Architecture + Unidirectional Data Flow (UDF / MVI)** across strictly decoupled Gradle modules using Kotlin Coroutines, Flow, Hilt (DI), Jetpack Compose, Room, and AndroidX Media3.

| Module | Layer | Core Responsibilities |
| --- | --- | --- |
| `:app` | Application | Hilt root graph, NavHost, Application startup (24h stale cache sweep), Manifest (`<queries>`, `network_security_config.xml`), Foreground Service host (P1). |
| `:core:model` | Domain Entities | Pure Kotlin immutable models: `CaptionProject`, `MediaMetadata`, `AsrSegment`, `WordToken`, `CaptionCue`, `CaptionStyle`, `ProviderStatus`, `JobStage`, `AppError`. |
| `:core:uoai` | AI Provider Integration | Hybrid adapter wrapping `sdk-release.aar` + OkHttp `/v1/audio/*` client, Keystore `TokenStore`, `UoaiSingleFlightExecutor`, Preflight checker, `AsrDataSource` interface, `LlmRefinementDataSource`, and `CancellationCoordinator`. |
| `:core:media` | Local Media Engine | Photo Picker / SAF URI resolver, `MediaPreflightInspector`, streaming `AudioExtractor`, configurable `AudioChunker` (VAD/fixed window), `Media3ExportEngine` (Transformer + OpenGL/Bitmap overlay + 4K→1080p fallback), and `CacheManager`. |
| `:core:caption` | Pure Domain Engines | `ChunkStitcher`, `GemmaPromptBuilder` & `RefinementValidator` (JSON/ID/drift guardrails + glossary), `TimestampAligner` (segment-lock + Myers/Levenshtein word alignment), `CaptionSegmenter` (aspect-ratio line wrapping), `CaptionLayoutEngine` (shared geometry), and `SubtitleSerializer` (SRT/VTT, P1). |
| `:core:database` | Persistence | Room database, DAOs, encrypted/private app-storage checkpoint repositories (`ProjectEntity`, `RawAsrCheckpointEntity`, `RefinedCheckpointEntity`, `CueEntity`, `StyleEntity`). |
| `:core:designsystem` | Shared UI | Compose theme (WCAG AA contrast), 48dp minimum touch target controls, TalkBack semantics, shared `CaptionOverlayCanvas`. |
| `:feature:home` | UI Feature | Screen 1: UOAI status card, registration launcher, provider recovery, video picker trigger, recent projects (P1). |
| `:feature:preflight` | UI Feature | Screen 2: Media inspection summary, storage check, external-audio warning gate, ASR/language picker (P1), LLM toggle. |
| `:feature:processing` | UI Feature | Screen 3: 4-stage pipeline tracker, elapsed timer, active request cancellation, structured recovery prompts. |
| `:feature:editor` | UI Feature | Screen 4: Media3 ExoPlayer + live `CaptionOverlayCanvas`, Captions tab (P0), Style tab (P0/P1), Timing tab + Find & Replace (P1). |
| `:feature:export` | UI Feature | Screen 5: MP4 burned-in export (P0), SRT/VTT export (P1), storage validation, progress, 4K fallback, share/open actions. |
| `:feature:diagnostics` | UI Feature | Screen 6 (P1): Registration state, Client ID (never token), token rotation, active LLM/context window, audio routing diagnostics, cache clear. |

---

## 3. UOAI Integration, Security & Authentication Architecture

### 3.1 Hybrid Client Design

All provider communication sits behind two domain interfaces (`UoaiControlClient` and `AsrDataSource`) so future SDK updates or finalized audio schemas never ripple into feature or domain modules.

* **Path A — UOAI SDK (`sdk-release.aar`):** Handles Activity-verified registration, Android Keystore `TokenStore`, `GET /v1/health`, `GET /v1/models`, `GET /v1/capabilities`, `POST /v1/chat/completions`, `POST /v1/cancel`, and Flow cancellation.
* **Path B — Dedicated Loopback OkHttp Client:** Handles `/v1/audio/status`, `/v1/audio/models`, `/v1/audio/transcriptions`, `/v1/audio/stream`, and `/v1/audio/models/{load,unload}`. Configured with:
* Base URL locked strictly to `[http://127.0.0.1:8765/v1](http://127.0.0.1:8765/v1)`.
* `connectTimeout = 3s`, `readTimeout = 300s`, `writeTimeout = 300s`.
* Auth interceptor reading the active Bearer token (`Authorization: Bearer uoai_<token>`) from the exact same Keystore-backed `TokenStore` used by the SDK.
* Logging interceptor **redacting `Authorization` headers completely** (no release HTTP body/header logging).



### 3.2 OS-Verified Registration & Credential Lifecycle

1. **Package Visibility Check:** Query `PackageManager` for `com.uoai.provider` using `<queries><package android:name="com.uoai.provider" /></queries>`. Block inference if absent.
2. **Verified Activity Launch:** Launch `Intent("com.uoai.provider.action.REGISTER").setPackage("com.uoai.provider")` via `ActivityResultContracts.StartActivityForResult`. **Never set `FLAG_ACTIVITY_NEW_TASK**` so Android preserves caller identity and APK SHA-256 certificate verification.
3. **Error Mapping:** Explicitly handle `no_caller`, `identity`, `certificate_mismatch`, `disabled`, `rejected`, and `cancelled` with actionable remediation UI.
4. **401 Self-Healing:** On any HTTP `401 invalid_token`, atomically clear Keystore credentials, emit an authentication-required state, re-run the verified Activity flow, store the new `(token, client_id)`, and permit user-initiated or state-resumed retry.

### 3.3 Mandatory 4-Step Preflight Gate

Executed before every captioning job (target ≤3 seconds):

1. **Liveness (`GET /v1/health`, unauthenticated):** Catches `ConnectException` / `ProviderNotRunningException` (expected when `START_NOT_STICKY` `ProviderService` is reclaimed by Android) → offers **Open UOAI** (`getLaunchIntentForPackage("com.uoai.provider")`) + **Retry**.
2. **Model State Cross-Check (`GET /v1/models`):** Resolves the confirmed edge case where `/v1/health` reports `model_state: "NOT_INSTALLED"` and `model_loaded: false` even though weights exist on disk. Cross-referencing `/v1/models` accurately distinguishes **Model Not Installed** vs. **Model Installed but Unloaded** (`ready: false`) vs. **Loading / Generating / Ready**.
3. **Dynamic Limits (`GET /v1/capabilities`):** Fetches live `context_window_tokens`, `max_tokens_limit`, `default_max_tokens`, `max_request_bytes`, `features`, and client permissions. Effective token budget is computed dynamically as `min(request.max_tokens, client_permission.maxTokens, 32768)`.
4. **Audio Readiness & Privacy Gate (`GET /v1/audio/status`):** Verifies local ASR readiness and detects external audio routing. If an external provider is active, the pipeline hard-pauses behind an explicit consent dialog displaying the mandatory privacy warning before processing any audio.

### 3.4 Single-Flight Governor

`UoaiSingleFlightExecutor` wraps every inference call in a Kotlin `Mutex` paired with a bounded retry policy:

* Guarantees at most **1 in-flight request** to `127.0.0.1:8765` at any time (sequential audio chunks → sequential LLM windows).
* Tracks the current `X-Request-Id` in an `AtomicReference<String?>` for immediate cancellation.
* Applies controlled backoff (2 s → 3.5 s → 5 s, max 3 retries) exclusively on HTTP `429` (queue full) or transient `503` (model loading), never entering infinite retry loops.

### 3.5 Network Security Configuration

```xml
<!-- res/xml/network_security_config.xml -->
<network-security-config>
    <base-config cleartextTrafficPermitted="false" />
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
        <domain includeSubdomains="false">localhost</domain>
    </domain-config>
</network-security-config>

```

---

## 4. End-to-End Data & Media Processing Pipeline

The processing workflow executes as a deterministic, checkpointed sequential pipeline.

### Stage 1: Video Selection & Media Preflight

* **Input:** Android Photo Picker (`PickVisualMedia`) with SAF (`ACTION_OPEN_DOCUMENT`) fallback; read-only `content://` URI (zero broad storage permissions).
* **Inspection (Target ≤2 s):** `MediaExtractor` + `MediaMetadataRetriever` validate non-zero size, supported container (`MP4`, `MOV`, `MKV`, `WebM`), video codec (`H.264/AVC`, `H.265/HEVC`), audio track presence and codec (`AAC`, `MP3`, `Opus`, `PCM`), resolution (`720p`/`1080p`/`4K`), rotation metadata, FPS, and duration.
* **Hard Gates:** Reject videos without an audio track immediately. Verify available internal/export storage is at least `max(2 × input_video_bytes, 500 MB)`.

### Stage 2: Bounded Audio Extraction & Sequential Chunking

* **Extraction:** `AudioExtractor` demuxes and decodes the audio track using streaming `MediaExtractor` + `MediaCodec` byte buffers directly to temporary files in `context.cacheDir`—never buffering full-length PCM in RAM. Preserves duration within ±200 ms.
* **Configurable Format Adapter:** Encoding parameters (container, codec, sample rate, channel count, bit depth, max payload bytes, chunk duration) are injected via an `AudioFormatSpec` configuration object so exact per-engine requirements (Gemma 4 multimodal, Whisper, AksharSTT v4, Shruti, Cactus Hinglish) plug in cleanly once `AUDIO_API_DOCUMENTATION.md` is confirmed.
* **Payload-Safe Chunking:** `AudioChunker` splits long audio sequentially before submission:
* Prefers silence/VAD boundary splits to avoid mid-word cuts; falls back to fixed time windows with short configurable overlap (e.g., 1.0–1.5 s).
* Enforces payload headroom below `min(capabilities.max_request_bytes, 2 MiB)` minus framing/encoding overhead (e.g., at 16 kHz 16-bit mono WAV ≈ 32 KB/s, chunks cap near ~50–55 seconds to stay safely below 2 MiB).
* Each `AudioChunkDescriptor` records `{chunkIndex, filePath, offsetMs, durationMs, overlapPrefixMs}` for deterministic timestamp rebasing.



### Stage 3: Abstracted ASR Transcription & Immediate Checkpointing

```kotlin
// Pending AUDIO_API_DOCUMENTATION.md: concrete DTOs & multipart/JSON encoder
// live strictly inside :core:uoai internal implementations.
interface AsrDataSource {
    suspend fun getAudioStatus(): Result<AudioStatus>
    suspend fun getInstalledModels(): Result<List<AsrModelInfo>>
    suspend fun transcribeChunk(
        chunk: AudioChunkDescriptor,
        requestConfig: AsrRequestConfig,
        onRequestIdAssigned: (String) -> Unit
    ): Result<RawAsrChunkResult>
}

```

* Submits chunks **strictly sequentially** through `UoaiSingleFlightExecutor` to `POST /v1/audio/transcriptions` (or `/v1/audio/stream` if verified).
* Captures `X-Request-Id` on every chunk for `POST /v1/cancel`.
* **Chunk Stitching (`ChunkStitcher`):** Offsets every returned timestamp by `chunk.offsetMs`, deduplicates overlap regions using fuzzy token-window matching + midpoint cutoffs, and validates monotonic progression (`±250 ms` boundary drift target).
* **Checkpoint Commit:** Persists the complete `RawAsrTranscript` (including timestamp granularity mode: `WORD`, `SEGMENT`, or `TEXT_ONLY`) to Room immediately. Handles empty/no-speech results gracefully by transitioning to the editor with manual cue creation enabled.

### Stage 4: Gemma 4 Context-Aware Transcript Correction

* **Endpoint & Params:** `POST /v1/chat/completions` via UOAI SDK, `model = "auto"` (or active `gemma-4-*`), `temperature = 0.1`, `stream = false`, `max_tokens` dynamically bounded by `/v1/capabilities`.
* **Dynamic Token Budgeting:** Partitions the active `context_window_tokens` using the proposed **40% input (system prompt + glossary + segments) / 50% output / 10% safety buffer** ratio.
* **Sliding-Window Processing with Glossary Carryover:**
* Splits long transcripts into windows sized to the 40% input budget with a proposed **5-segment read-only context overlap** across boundaries.
* Maintains a compact **Entity Glossary** (proper nouns, brands, acronyms, domain terms established in prior windows) appended to subsequent window prompts to preserve cross-video spelling consistency.


* **Indexed Contract:**
* Input: `[{"id": 0, "text": "..."}, {"id": 1, "text": "..."}]`
* Output: Strict JSON array matching identical IDs; preserves original spoken language including Hinglish (no translation, no paraphrasing, no invented/deleted phrases).


* **Anti-Hallucination Validation Gate (`RefinementValidator`):**
1. Valid JSON schema parse.
2. Exact segment count and 1:1 ID set match (zero missing/duplicate IDs).
3. Non-blank text invariant for non-blank source segments.
4. **Word-Count Drift Check:** Provisional threshold set to **≤25%** per-segment word-count delta (configurable to 35% once product owner resolves the BRD discrepancy).


* **Per-Window / Per-Segment Fallback:** Any failed segment or window automatically reverts to the immutable persisted `RawAsrTranscript`, flags the project with a non-blocking banner, and exposes **Retry Refinement** without ever losing user work.



### Stage 5: Timestamp Preservation & Alignment Engine

`TimestampAligner` treats original ASR timestamps as the single source of truth; Gemma 4 never emits or modifies timestamps.

* **Segment-Level Mode:** Directly binds corrected segment text to `[rawSegment.startMs, rawSegment.endMs]`.
* **Word-Level Mode (when confirmed by ASR engine):** Runs deterministic **Myers Diff / Levenshtein token alignment** between raw ASR tokens and Gemma 4 corrected tokens inside each segment's immutable `[startMs, endMs]` bounds:
* 1:1 token substitution → inherits exact original `[wordStartMs, wordEndMs]`.
* 1:N token split (e.g., compound brand split) → distributes original token duration proportionally by character weight.
* N:1 token merge → spans `[firstToken.startMs, lastToken.endMs]`.


* **Global Invariant Verifier:** Enforces `0 ≤ startMs < endMs ≤ videoDurationMs` and `cue[i].endMs ≤ cue[i+1].startMs` across the entire timeline before committing to Room.

### Stage 6: Automatic Caption Segmentation

`CaptionSegmenter` converts aligned segments into readable subtitle cues:

* **Orientation-Aware Wrapping:** 16:9 Landscape (`38–42 chars/line`), 9:16 Portrait (`24–30 chars/line`), 1:1 Square (dynamically interpolated from width and font scale), strictly capped at **2 lines per cue**.
* **Linguistic Break Heuristics:** Prioritizes sentence punctuation → clause punctuation → conjunctions while penalizing splits inside capitalized proper nouns or short prepositional phrases.
* **Reading Constraints (Configurable Proposed Targets):** 15–20 characters/second, min duration `0.8 s`, max duration `6.0 s`, zero overlaps.

### Stage 7: Synchronized Preview, Editing & Export

* User reviews and edits text (P0), basic/advanced styling (P0/P1), and fine timing (P1) against live Media3 ExoPlayer playback, then exports burned-in MP4 (P0) or standalone `.srt`/`.vtt` (P1).

---

## 5. Core Domain Data Models & Local Persistence

Persisted in **Room (SQLite)** inside app-private internal storage. **Credentials are never stored in Room** (Android Keystore only).

| Table / Entity | Key Columns | Purpose |
| --- | --- | --- |
| `projects` | `projectId (UUID)`, `sourceUri`, `fileName`, `durationMs`, `width`, `height`, `rotation`, `fps`, `audioCodec`, `jobStage`, `asrEngineId`, `llmModelId`, `externalAudioConsent`, `createdAt`, `updatedAt` | Master project metadata and checkpoint cursor for crash/process-death recovery. |
| `asr_checkpoints` | `projectId (FK)`, `chunkIndex`, `offsetMs`, `timestampGranularity`, `rawSegmentsJson`, `completedAt` | Immutable raw ASR output persisted chunk-by-chunk so interrupted long jobs never repeat finished ASR work. |
| `refinement_checkpoints` | `projectId (FK)`, `windowIndex`, `refinedSegmentsJson`, `glossarySnapshotJson`, `validationStatus`, `fallbackUsed` | Stores Gemma 4 refined text and cross-window glossary state separately from raw ASR. |
| `caption_cues` | `cueId`, `projectId (FK)`, `orderIndex`, `startMs`, `endMs`, `text`, `isUserEdited`, `wordTimingsJson (nullable)` | Active editable subtitle timeline driving preview, editor list, and export. User edits always supersede automated passes. |
| `caption_styles` | `projectId (FK)`, `fontSizeScale`, `textColor`, `bgMode`, `verticalPosition`, `horizontalAlign`, `fontFamily (P1)`, `strokeColor/Width (P1)`, `shadowEnabled (P1)` | Single style model serialized for both ExoPlayer overlay and Media3 Transformer export. |

**Temporary File & Cache Lifecycle (`CacheManager`):**

* All extracted audio, chunk files, and partial render outputs live strictly under `context.cacheDir/jobs/<projectId>/`.
* Cleaned immediately upon: (1) job completion, (2) user cancellation, (3) unrecoverable job failure, and (4) `Application.onCreate()` sweep deleting any cache directory older than **24 hours**.

---

## 6. Job Orchestration State Machine & Cancellation Architecture

### 6.1 Deterministic Pipeline State Machine

Every job transitions strictly through persisted states so UI rendering and process-death recovery stay deterministic:

1. `IDLE` → `PREFLIGHT_CHECKING` (UOAI health/models/capabilities/audio status + media/storage check)
2. `PREFLIGHT_CHECKING` → `AWAITING_EXTERNAL_AUDIO_CONSENT` *(branch if external audio provider detected)* → `EXTRACTING_AUDIO`
3. `EXTRACTING_AUDIO` → `CHUNKING_AND_TRANSCRIBING` (sequential chunk loop; commits `asr_checkpoints` per chunk)
4. `CHUNKING_AND_TRANSCRIBING` → `REFINING_WITH_LLM` (skipped if user disabled LLM or no speech detected; commits `refinement_checkpoints` per window)
5. `REFINING_WITH_LLM` → `ALIGNING_AND_SEGMENTING` (fallback to raw ASR on LLM error)
6. `ALIGNING_AND_SEGMENTING` → `READY_FOR_EDITING` (user interacts on Screen 4)
7. `READY_FOR_EDITING` → `EXPORTING_VIDEO` → `EXPORT_COMPLETED` (or `EXPORT_FAILED_4K_OFFER_1080P`)
8. *Any active processing/export state* → `CANCELLING` → `CANCELLED` (or `FAILED_RECOVERABLE` preserving last completed checkpoint)

### 6.2 Two-Plane Real Cancellation (P0 — Target ≤2 s)

When the user taps **Cancel**:

1. **Local Plane:** `JobOrchestrator` cancels the structured Coroutine scope, signals `AudioExtractor` or `Media3Transformer.cancel()` to halt codec loops immediately, and releases hardware decoders/encoders.
2. **Provider Plane:** `CancellationCoordinator` reads the active `X-Request-Id` (for both executing and queued UOAI requests), invokes `POST /v1/cancel` with `{"request_id": "..."}`, and cancels the SDK Flow collector.
3. **Expected Fault Suppression:** HTTP `409 request_cancelled` and `RequestCancelledException` are mapped to `JobState.CANCELLED`—never surfaced as crash or error dialogs.
4. **Resource Hygiene:** `CacheManager` deletes temporary job files and resets UI cleanly to Preflight or Editor.

### 6.3 Background Execution & Checkpoint Recovery (P1)

* Long-running transcription and video export run inside a dedicated **Android Foreground Service** (`foregroundServiceType="mediaProcessing"` / `"dataSync"` aligned with API 35/36 requirements) displaying a persistent progress notification with an inline Cancel action.
* On process death (e.g., LMK pressure during heavy local inference), restarting the app inspects `projects.jobStage`, restores the last valid `asr_checkpoints` or `caption_cues`, and resumes from the next uncompleted chunk or stage without repeating completed ASR.

---

## 7. Unified Rendering Architecture (Preview–Export Parity)

To guarantee the proposed **±2% dimensional parity** between preview and burned-in MP4 output across 16:9, 9:16, and 1:1 videos, both rendering paths consume one pure deterministic layout engine:

### Shared `CaptionLayoutEngine`

* **Inputs:** `(videoWidthPx, videoHeightPx, rotation, safeZoneInsets, CaptionStyle, activeCue.text)`.
* **Resolution-Independent Math:** Font size, padding, corner radius, stroke width, and safe-zone margins are calculated as normalized fractions of `videoHeightPx` (and constrained by `videoWidthPx` minus horizontal safe margins). Social-media safe zones (9:16 Reels/Shorts overlays, P1) are represented as explicit normalized inset rectangles.
* **Output:** Immutable `RenderedCaptionFrame` (wrapped line layout via `StaticLayout`, bounding box coordinates, background geometry, text paint metrics).

### Dual Consumers

1. **Live Preview (`Media3 ExoPlayer`):** A Compose/AndroidView `CaptionOverlayCanvas` overlays the exact video viewport rectangle (accounting for `AspectRatioFrameLayout` letterbox/pillarbox scaling) and renders `RenderedCaptionFrame` synced to `Player.currentPosition` via binary search over sorted `caption_cues` (updating within ≤100 ms on seek/scrub).
2. **Burned-In MP4 Export (`Media3 Transformer`):**
* Uses a custom `BitmapOverlay` (or OpenGL ES `GlEffect` texture renderer) driven by the identical `CaptionLayoutEngine` at native export resolution, drawing `RenderedCaptionFrame` per presentation timestamp (`presentationTimeUs`) with bitmap caching across identical cue intervals to minimize GPU/CPU overhead.
* **Non-Destructive Output:** Writes to `<original_name>_captioned.mp4` via `MediaStore.Video` (`IS_PENDING = 1` until finalized). Original media is never modified.
* **Audio Passthrough:** Preserves original audio track without re-encoding whenever the input codec is MP4-compatible; transcodes audio only when remuxing incompatible containers (e.g., WebM Opus → AAC).
* **4K Hardware Fallback:** Catches `ExportException` / `MediaCodec.CodecException` during 4K encoding, deletes the incomplete MediaStore entry, notifies the user, and offers a one-tap **1080p Fallback Export**.


3. **Standalone Subtitle Export (P1):** `SubtitleSerializer` streams UTF-8 `.srt` (`HH:MM:SS,mmm`, 1-based sequential indices) and `.vtt` (`WEBVTT` header, `HH:MM:SS.mmm`) via SAF or Android Share Sheet after running the global timestamp invariant validator.

---

## 8. Screen Architecture & Navigation Flow

Designed to keep the primary post-registration workflow (**Select → Generate → Export**) within **4 primary taps**, enforcing ≥48dp touch targets, WCAG AA contrast, and TalkBack labels.

| Screen | Scope | Primary UI Components & Responsibilities | Transitions |
| --- | --- | --- | --- |
| **1. Home & UOAI Connection** | P0 (Recent Projects P1) | Live UOAI Status Card (8 explicit states), **Connect Local AI** (registration launcher), **Open UOAI / Retry** recovery, **Select Video** CTA, Recent Projects list (P1). | → Screen 2 (on video pick) / Screen 6 (Settings) |
| **2. Video Preflight** | P0 (ASR/Lang Picker P1) | Thumbnail, file metadata, audio-track badge, storage availability badge, local vs. external audio warning gate, LLM refinement toggle, ASR engine/language selectors (P1), **Generate Captions** CTA. | → Screen 3 (on Generate) |
| **3. Processing** | P0 | 4-stage pipeline tracker (Extract → Transcribe → Refine → Synchronize), elapsed timer, honest progress indicator (indeterminate when provider gives no %) + **Cancel** CTA + actionable recovery cards. | → Screen 4 (on completion) / Screen 2 (on cancel) |
| **4. Preview & Caption Editor** | P0 (Timing Tab P1) | Top: ExoPlayer + live `CaptionOverlayCanvas`, play/pause, scrubber, timestamp, visibility toggle. Bottom tabs: **Captions** (tap-to-seek + inline edit + 2-line overflow warning + undo), **Style** (P0 basic + P1 advanced/safe zones), **Timing** (P1 ±100 ms nudge, drag handles, split/merge/add/delete, Find & Replace). Header: **Export**. | → Screen 5 (on Export) |
| **5. Export Options** | P0 (SRT/VTT P1) | Burned-in MP4 (P0), SRT/VTT (P1), storage check, output filename preview, live progress + Cancel, 4K→1080p fallback dialog, completion actions (**Open Video**, **Share**, **Done**). | → Screen 1 or Screen 4 |
| **6. UOAI Diagnostics & Settings** | P1 | Registration state, Client ID (Bearer token strictly masked/never shown), Re-register/Rotate Token, active LLM & context window, ASR model load/unload & routing status, manual cache clear, privacy disclosure. | ← Back to Screen 1 |

---

## 9. Centralized Error Handling & Recovery Matrix

All low-level exceptions (`IOException`, `HttpException`, `ExportException`, `SecurityException`, SDK errors) are normalized by `CentralErrorMapper` into typed `AppError` sealed classes carrying a user-readable cause and concrete recovery action.

| Fault Category | Detection Signal | Required App Behavior & Recovery Action |
| --- | --- | --- |
| **Provider Missing** | `PackageManager` lookup fails | Disable captioning; explain UOAI dependency + install/setup guidance. |
| **Provider Stopped** | `ConnectException` / `ProviderNotRunningException` | Prompt to start API; provide **Open UOAI** button + **Retry**. |
| **Auth / Registration** | HTTP `401`, `no_caller`, `identity`, `certificate_mismatch`, `disabled`, `rejected`, `cancelled` | On `401`: wipe Keystore token immediately and re-run verified Activity registration. On rejection/mismatch: show specific reason and corrective step. |
| **Missing Permission** | HTTP `403` | Identify missing UOAI capability permission and direct user to authorize it in UOAI. |
| **Model State Errors** | `/v1/health` + `/v1/models` mismatch, HTTP `404` / `503` | Distinguish **Not Installed** vs. **Not Loaded**; guide user to load/install in UOAI (or re-query installed model IDs on `404`). |
| **External Audio Route** | `/v1/audio/status` reports external provider | Pause preflight; display exact privacy warning requiring switch to Local Audio or explicit opt-in. |
| **Payload / Queue / Timeout** | HTTP `413`, `429`, `504` | `413`: enforce smaller audio/transcript chunking. `429`: single-flight backoff (2–5 s, max 3 retries). `504`: shrink chunk duration or fall back to raw ASR for LLM timeouts. |
| **LLM Drift / Bad JSON** | `RefinementValidator` fails or HTTP `500`/`503`/`504` | Automatically preserve & display persisted raw ASR transcript; keep editor usable; show non-blocking **Retry Refinement** option. |
| **Media & Storage** | No audio track, empty speech, low storage, 4K `ExportException` | No audio: block preflight. No speech: open editor for manual captions. Low storage: block export with required MB. 4K fail: delete partial MP4 and offer 1080p fallback. |
| **User Cancellation** | HTTP `409` / `RequestCancelledException` | Clean cache, release codecs, transition silently to safe UI state (never log or show as error). |

---

## 10. Non-Functional Targets, Verification Strategy & Unresolved Dependencies

### 10.1 Engineering & Release Verification Gates

* **APK & Privacy Audit (CI Gate):** Automated release build check verifying: (a) zero `.task`, `.litertlm`, `.bin`, `.onnx`, or bundled native inference `.so` binaries; (b) zero non-loopback network hosts in `network_security_config.xml` and no `usesCleartextTraffic="true"`; (c) runtime packet/socket monitor confirming zero external network transmissions; (d) Logcat scraper verifying zero `uoai_` token leakage.
* **Automated Test Matrix:**
* **Unit Tests:** `ChunkStitcher` overlap deduplication & monotonic offset math, `RefinementValidator` JSON/ID/25%-drift enforcement, `TimestampAligner` Myers/Levenshtein word distribution, `CaptionSegmenter` 16:9/9:16/1:1 wrapping, `SubtitleSerializer` SRT/VTT compliance, `CentralErrorMapper` HTTP status mapping, `TokenStore` invalidation.
* **Instrumented / Integration Tests:** Mock loopback HTTP server simulating `127.0.0.1:8765/v1` (testing 401 token rotation, 429 backoff, 409 cancellation, `/v1/health` vs. `/v1/models` unloaded-model edge case, external-audio gate), MediaExtractor bounded-memory extraction on multi-codec fixtures, Room checkpoint recovery across simulated process death, Media3 Transformer MP4 export + 4K fallback verification, and preview-vs-export frame bounding-box diffing (±2% assertion).



### 10.2 Unresolved Dependencies & Provisional Configuration Register

All pending items are isolated behind compile-time/runtime configuration interfaces so no core module requires rewriting once finalized:

| Dependency / Decision | Blocking Impact | Architectural Mitigation Until Confirmed |
| --- | --- | --- |
| **`AUDIO_API_DOCUMENTATION.md`** (request encoding, 2 MiB applicability, per-engine audio formats, response schemas, audio permission flags) | Concrete `OkHttpAsrDataSource` implementation and `AudioFormatSpec` presets. | Build and test entire app against `AsrDataSource` interface + loopback fake server; plug in exact DTOs, multipart/base64 serializer, and permission flags once doc lands. |
| **ASR Timestamp Granularity per Engine** (Word vs. Segment vs. Text-only) | Word-level alignment & future P2 karaoke captions. | `TimestampAligner` supports both `WORD` and `SEGMENT` modes dynamically based on parsed response metadata; P2 animated word captions remain feature-flagged off until confirmed. |
| **SDK (`sdk-release.aar`) vs. Unified Native OkHttp/Keystore Client** | Internal implementation of `:core:uoai`. | Abstracted behind `UoaiControlClient` and `TokenStore`; P0 defaults to documented hybrid (`sdk-release.aar` + OkHttp `/v1/audio/*`). |
| **LLM Per-Segment Drift Threshold (25% vs. 35%)** | `RefinementValidator` fallback sensitivity. | Provisional default locked to stricter **25%** via single `RefinementPolicy` constant until product sign-off. |
| **Minimum Android API (Proposed API 29)** | Photo Picker fallback & Media3 Transformer codec support. | Target API 35/36 with provisional `minSdk = 29` and SAF fallback below Photo Picker availability. |
| **MVP Duration & RAM Baseline (15 vs. 30 min; 8 GB vs. 12 GB+)** | Benchmark pass/fail bar and memory budget validation. | Streaming architecture targets ≤256 MB/≤384 MB heap and sequential chunking capable of 30-min media; finalize benchmark thresholds during QA profiling on target Snapdragon 7/8-series hardware. |

### 10.3 Staged Execution Order (P0 → P1 → P2)

1. **Milestone 1 (Foundation):** Gradle multi-module setup, Manifest/network security config, `:core:uoai` registration/Keystore/preflight/single-flight governor, `:core:database` Room schema, `:core:media` Photo Picker + preflight inspector + `CacheManager`.
2. **Milestone 2 (Core Media & AI Pipeline):** Streaming `AudioExtractor`, configurable `AudioChunker`, `AsrDataSource` (+ loopback mock until `AUDIO_API_DOCUMENTATION.md` is finalized), `ChunkStitcher`, Gemma 4 `LlmRefinementService` + `RefinementValidator`, `TimestampAligner`, `CaptionSegmenter`, and two-plane cancellation.
3. **Milestone 3 (Editor & Burned-In Export — P0 Complete):** `CaptionLayoutEngine`, Media3 ExoPlayer preview + live `CaptionOverlayCanvas`, inline text editor, basic styling, Media3 Transformer MP4 export + 4K fallback, E2E acceptance & APK privacy audit.
4. **Milestone 4 (P1 Release 1.1):** Foreground Service background execution & checkpoint resume, ASR model/language selector & load/unload, Timing tab (nudge/split/merge/Find & Replace), SRT/VTT export, advanced styling + 9:16 safe-zone guides, Recent Projects, Diagnostics screen.
5. **Milestone 5 (P2 Extensibility Hooks):** User-defined terminology glossary feeding `GemmaPromptBuilder`, kinetic word-highlighted captions (gated on confirmed word timestamps), diarization, secondary LLM translation pass, optional voice isolation, and batch queues.