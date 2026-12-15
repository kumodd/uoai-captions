# MASTER PROMPT: Build an Android AI-Powered Video Captioning Application Using Universal Offline AI Provider (UOAI)

## 1. ROLE AND OBJECTIVE

Act as a Senior Android Solution Architect, Product Manager, Kotlin Engineer, AI/ML Integration Engineer, UI/UX Designer, and QA Engineer.

Your task is to architect and develop a production-quality, privacy-first Android AI Video Captioning Application that allows users to select videos from their devices, automatically transcribe spoken dialogue, correct transcription errors using context-aware AI, generate accurately synchronized subtitles, edit captions, customize their appearance, and export captioned videos.

The application must integrate with the existing **Universal Offline AI Provider (UOAI)** ecosystem rather than bundling its own speech recognition engines, large language models, model weights, or inference runtimes.

Treat this prompt as the consolidated product and technical specification. Preserve all requirements, distinguish confirmed implementation constraints from proposed targets, and explicitly identify unresolved dependencies. Never invent undocumented UOAI API request/response schemas.

The final application must be stable, responsive, maintainable, resource-efficient, secure, and usable on supported Android devices.

---

# 2. PRODUCT OVERVIEW

**Product:** Android AI Video Captioning App  
**Platform:** Android  
**Minimum Android Version:** Proposed API 29 (Android 10), pending confirmation  
**Target SDK:** API 35/36  
**AI Inference Provider:** Universal Offline AI Provider  
**Provider Package:** `com.uoai.provider`  
**Provider API Base URL:** `http://127.0.0.1:8765/v1`

### Primary AI Models

Use models already installed and managed by UOAI.

Supported Gemma 4 model identifiers include:

- `gemma-4-e2b`
- `gemma-4-e4b`
- `gemma-4-12b`
- `gemma-4-26b-a4b`
- `gemma-4-31b`

Supported or anticipated speech-recognition engines include:

- Gemma 4 direct multimodal audio.
- Whisper.
- AksharSTT v4.
- Shruti.
- Cactus Hinglish.

Only offer models and capabilities that UOAI actually reports as available.

### Product Vision

Create a fast, accurate, privacy-first mobile video captioning application that transforms raw spoken content into polished, contextually accurate, synchronized subtitles using local AI inference.

The product must eliminate redundant model downloads, minimize APK size, preserve user privacy, and provide a simple workflow suitable for everyday users, educators, professionals, and content creators.

### Core User Workflow

Register/Connect UOAI → Verify Provider Readiness → Select Video → Extract Audio → Generate Transcript → Correct Transcript With Gemma 4 → Synchronize Captions → Preview and Edit → Customize Caption Style → Export Captioned MP4.

---

# 3. BUSINESS PROBLEM AND EXPECTED VALUE

Design the application to address the following problems:

1. **Privacy:** Traditional captioning services often upload personal or confidential video recordings to cloud services. The application must prioritize local processing and transparently detect external audio routing.

2. **Transcription Accuracy:** Raw speech recognition can incorrectly recognize people, businesses, brands, technical terms, regional accents, Indian English, and Hinglish. Use Gemma 4 context-aware correction to improve transcription quality.

3. **Timestamp Preservation:** Conventional AI rewriting may modify sentence structure or change segment lengths, causing subtitles to become unsynchronized. Preserve the original ASR timing information throughout transcript correction.

4. **APK Size:** Avoid bundling multi-gigabyte AI models and native inference runtimes. Delegate inference to the shared UOAI installation.

5. **Mobile Resource Constraints:** Prevent memory exhaustion, Android Low Memory Killer interference, unnecessary model duplication, excessive video buffering, and long-running background failures.

6. **Editing Experience:** Provide a simple, intuitive caption editor rather than requiring users to operate a complex professional video timeline.

### Business Objectives

Design toward the following success metrics:

- At least 80% of first-time users complete registration, video selection, caption generation, and export without external documentation.
- Target at least 30% reduction in Word Error Rate for proper nouns and domain terminology compared with raw ASR. This requires benchmarking.
- Zero external network transmissions initiated by the captioning application.
- Target at least 95% successful job completion on videos up to 30 minutes, subject to hardware and performance benchmarking.
- Exported captions must satisfy timestamp validity, non-overlap, readable line-length requirements, and preview/export consistency.

Do not represent proposed targets as already validated performance.

---

# 4. TARGET USERS

Design for three primary user categories.

### Persona A: Independent Content Creators

Users creating YouTube videos, Instagram Reels, Shorts, tutorials, reviews, vlogs, and talking-head videos.

Requirements:
- Accurate transcription of product names and technical terms.
- English and Hinglish recognition where supported.
- Attractive, high-contrast captions.
- Vertical and landscape video support.
- Original-resolution export where supported.
- No mandatory watermark.
- No cloud upload by the captioning application.

### Persona B: Privacy-Conscious Professionals and Educators

Executives, founders, consultants, journalists, trainers, interviewers, and educators.

Requirements:
- Verified local processing.
- Confidential video handling.
- Accurate transcription of names, organizations, and technical vocabulary.
- Reliable subtitle synchronization.
- Standalone subtitle export.
- Recoverable long-running jobs.

### Persona C: Everyday and Accessibility-Focused Users

Users creating subtitles for accessibility or muted video viewing.

Requirements:
- Straightforward onboarding.
- Minimal setup.
- Automatic caption generation.
- Easy correction of transcription mistakes.
- Readable captions.
- Predictable operation.
- Clear error messages and recovery instructions.

---

# 5. PRODUCT SCOPE AND EXCLUSIONS

## In Scope

Implement the following capabilities:

1. UOAI package detection, registration, authentication, and credential management.
2. Provider health and model readiness detection.
3. Dynamic model and capability discovery.
4. Local versus external audio-provider detection.
5. Video selection using Android Photo Picker or Storage Access Framework.
6. Video metadata and audio-track inspection.
7. Local audio extraction and preprocessing.
8. Payload-safe sequential audio chunking.
9. UOAI-based speech transcription.
10. ASR model and language selection when supported.
11. Gemma 4 context-aware transcript correction.
12. Timestamp preservation and alignment.
13. Automatic caption segmentation and line wrapping.
14. Synchronized video preview.
15. Manual transcript and caption editing.
16. Basic and advanced caption styling.
17. Burned-in MP4 export.
18. SRT and VTT subtitle export.
19. Processing-stage progress indicators.
20. Actual cancellation of local and UOAI processing.
21. Background processing and checkpoint recovery.
22. Error handling, cache cleanup, and diagnostics.

## Out of Scope for Initial Release

Do not include these in the initial MVP:

- Bundling `.task`, `.litertlm`, `.bin`, or other AI model weights in the APK.
- Independent native ASR or LLM inference runtimes.
- Cloud transcription services.
- Remote user-account systems.
- Remote analytics or advertising SDKs.
- Full non-linear video editing, transitions, filters, and multi-track B-roll.
- Automatic translation between spoken and caption languages.
- Animated word-by-word karaoke captions unless timestamp capabilities are confirmed.

---

# 6. NON-NEGOTIABLE TECHNICAL ARCHITECTURE

## 6.1 UOAI as the Shared AI Backend

The application must use:

**Package:** `com.uoai.provider`

**Base URL:** `http://127.0.0.1:8765/v1`

All application-to-provider requests must use the Android loopback interface.

Never use a remote IP address or `0.0.0.0` as the provider endpoint.

Never independently download or bundle Gemma 4, Whisper, or other inference model weights.

## 6.2 Android Manifest and Network Configuration

Implement:

- `android.permission.INTERNET`
- Package visibility declaration for `com.uoai.provider`.
- Appropriate Android network security configuration.
- Cleartext HTTP access exclusively for `127.0.0.1` and `localhost`.

Required package visibility declaration:

`<queries><package android:name="com.uoai.provider" /></queries>`

Use `network_security_config.xml` to whitelist only the required loopback hosts.

Do not enable unrestricted cleartext HTTP globally through `usesCleartextTraffic="true"`.

## 6.3 Recommended Integration Strategy

Use a hybrid integration architecture:

**UOAI SDK (`sdk-release.aar`, approximately 90 KB):**

Use the SDK for:
- Registration.
- Android Keystore token storage.
- Health checks.
- Model checks.
- Capability discovery.
- LLM chat completions.
- Request cancellation.
- SDK lifecycle integration.

**OkHttp:**

Use OkHttp for `/v1/audio/*` endpoints where the SDK does not expose documented native wrappers.

Both integration paths must use the same securely stored UOAI Bearer token.

Keep the AI-provider integration behind clean interfaces so the application remains maintainable and future SDK updates can be incorporated without redesigning the entire application.

---

# 7. UOAI AUTHENTICATION AND REGISTRATION

Implement OS-verified registration.

### Provider Detection

Check whether `com.uoai.provider` is installed and visible.

If the provider is missing:
- Disable caption-generation operations.
- Explain that UOAI is required.
- Provide an appropriate installation or recovery instruction.

### Registration Flow

Launch:

`Intent("com.uoai.provider.action.REGISTER").setPackage("com.uoai.provider")`

Use:

`ActivityResultContracts.StartActivityForResult`

Do not add `FLAG_ACTIVITY_NEW_TASK`, because this can remove the calling Activity identity required for provider verification.

UOAI verifies:
- Calling application identity.
- Package name.
- APK signing certificate SHA-256 digest.
- Client authorization and requested capabilities.

On successful registration, receive:
- `token` (`uoai_...`)
- `client_id` (UUID)

Save credentials securely in Android Keystore through the SDK TokenStore or an equivalent secure storage mechanism.

Attach:

`Authorization: Bearer uoai_<token>`

to every authenticated UOAI request.

The only unauthenticated endpoint is:

`GET /v1/health`

### Registration Error Handling

Handle:
- `no_caller`
- `identity`
- `certificate_mismatch`
- `disabled`
- `rejected`
- `cancelled`

Display actionable explanations instead of generic failures.

If a token receives HTTP `401 invalid_token`:
1. Immediately clear the invalid cached credential.
2. Re-register through the verified Activity flow.
3. Securely store the newly issued token.
4. Retry only after successful authentication.

Never log tokens or expose them in crash reports, notifications, or external storage.

If registration is requested again while already approved, support seamless token rotation when permitted by UOAI.

---

# 8. UOAI API INTEGRATION CONTRACT

Use the following documented provider endpoints.

| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/v1/health` | Provider health and model readiness |
| GET | `/v1/models` | Installed LLM models |
| GET | `/v1/capabilities` | Feature permissions and technical limits |
| POST | `/v1/chat/completions` | Gemma 4 transcript refinement |
| GET | `/v1/audio/status` | Audio readiness and provider routing |
| GET | `/v1/audio/models` | Installed ASR engines |
| POST | `/v1/audio/transcriptions` | Audio transcription |
| POST | `/v1/audio/stream` | Streaming transcription |
| POST | `/v1/audio/models/load` | Load supported ASR model |
| POST | `/v1/audio/models/unload` | Unload supported ASR model |
| POST | `/v1/cancel` | Cancel an active or queued request |

The endpoint names are documented, but the detailed audio request/response contracts remain pending the separate `AUDIO_API_DOCUMENTATION.md`.

Do not invent JSON fields, multipart field names, streaming event schemas, or permission flags.

Use abstract interfaces and adaptable data-transfer objects until the audio contracts are verified.

## 8.1 Confirmed Provider Limits

Implement around these provider limits:

| Parameter | Limit |
|---|---:|
| `max_request_bytes` | 2,097,152 bytes (2 MiB) |
| `max_tokens_limit` | 32,768 |
| `request_timeout` | 300,000 ms |
| `concurrent_generations` | 1 |
| Global queue capacity | 16 |
| Per-client queue capacity | 4 |
| Connection timeout | 3 seconds |
| Maximum context window | 32,768 tokens |

The effective output-token cap is:

`min(request.max_tokens, client_permission.maxTokens, 32768)`

subject to the provider's default when no request limit is supplied.

Implement a single-flight request strategy. Do not submit concurrent transcription chunks or LLM operations that compete for the provider's single execution worker.

Handle HTTP:
- `401`: Invalid or missing token.
- `403`: Missing capability permission.
- `404`: Model or endpoint not found.
- `409`: Cancellation.
- `413`: Request payload too large.
- `429`: Provider queue full.
- `503`: Model not ready.
- `504`: Request timeout.

---

# 9. PROVIDER READINESS AND PREFLIGHT

Before every caption-generation operation, execute a complete readiness check.

### Step 1: Check Provider Availability

Call:

`GET /v1/health`

If the request fails with `ConnectException` or `ProviderNotRunningException`:
- Inform the user that UOAI is not running.
- Provide an Open UOAI button using `getLaunchIntentForPackage("com.uoai.provider")`.
- Instruct the user to start the API.
- Provide Retry.

Remember that `ProviderService` uses `START_NOT_STICKY`. It may stop after operating-system process termination.

### Step 2: Check Model Availability

Call:

`GET /v1/models`

Distinguish:
- No model installed.
- Model installed but not loaded.
- Model currently loading.
- Model ready.
- Model generating.
- Provider error.

Important edge case:

`GET /v1/health` can return `model_state: "NOT_INSTALLED"` and `model_loaded: false` when a model is installed on disk but has not yet loaded into RAM.

In this case, cross-check `/v1/models`, where the installed entry can exist with `ready: false`.

Do not incorrectly tell the user that a model is missing when it is merely unloaded.

### Step 3: Check Capabilities

Call:

`GET /v1/capabilities`

Dynamically obtain:
- `context_window_tokens`
- `max_tokens_limit`
- `default_max_tokens`
- `max_request_bytes`
- `features`
- Available client permissions.

Do not hardcode the effective model context window.

### Step 4: Check Audio Readiness

Call:

`GET /v1/audio/status`

Determine:
- Whether Gemma 4 audio is ready.
- Whether local ASR engines are ready.
- Current preferred audio provider.
- Queue information.
- Whether an external audio provider is active.

Block inference when required permissions or model readiness are absent.

Complete normal readiness checks within approximately 3 seconds where possible.

Display a clear connection status such as:
- Provider Not Installed.
- Provider Stopped.
- Registration Required.
- Model Not Installed.
- Model Not Loaded.
- Local Audio Not Ready.
- External Audio Provider Active.
- Local AI Ready.

---

# 10. VIDEO SELECTION AND MEDIA PREFLIGHT

Use Android Photo Picker on supported Android versions and Storage Access Framework as the compatibility fallback.

Support read-only video access through content URIs.

Do not request broad storage permissions such as `MANAGE_EXTERNAL_STORAGE` or legacy `READ_EXTERNAL_STORAGE` unnecessarily.

### Supported Media Targets

Containers:
- MP4
- MOV
- MKV
- WebM

Video codecs:
- H.264/AVC
- H.265/HEVC

Audio codecs:
- AAC
- MP3
- Opus
- PCM

Aspect ratios:
- 16:9
- 9:16
- 1:1

Resolutions:
- 720p
- 1080p
- 4K

### Extract Video Metadata

Use `MediaMetadataRetriever`, `MediaExtractor`, or appropriate Media3 utilities to retrieve:

- Video thumbnail.
- File name.
- File size.
- Duration.
- Resolution.
- Aspect ratio.
- Frame rate.
- Video codec.
- Audio-track presence.
- Audio codec and available media characteristics.

Validate:
- File is readable.
- File is not zero bytes.
- Container is supported.
- Audio track exists.
- Sufficient temporary and export storage is available.

Reject no-audio videos before transcription.

Recommended available working storage is at least twice the input video size or 500 MB, whichever is greater, subject to actual pipeline needs.

Target metadata inspection within 2 seconds for supported media.

---

# 11. AUDIO EXTRACTION AND CHUNKING

Extract audio locally using Android `MediaExtractor`, `MediaCodec`, or Media3-compatible processing.

Save temporary extracted audio inside:

`context.cacheDir`

Convert audio into the exact encoding required by the selected UOAI ASR engine.

The following must be configurable based on the verified audio API:
- Audio container.
- Codec.
- Sample rate.
- Number of channels.
- Bit depth.
- Chunk duration.
- Request encoding.
- Maximum payload size.

Audio extraction must:
- Use bounded streaming buffers.
- Avoid loading an entire long-form audio or video file into memory.
- Preserve audio duration within ±200 ms.
- Handle supported source codecs without unhandled OOM failures.
- Clean up intermediate files after processing.

## Sequential Audio Chunking

Implement an abstract audio chunking engine.

Use silence detection/VAD boundaries where available. Otherwise, use fixed time windows with brief overlap.

Respect:
- The applicable 2 MiB payload limit.
- The 300-second provider request timeout.
- The single-worker provider scheduler.
- Sequential request submission.

If the 2 MiB limit applies to audio payloads, chunking becomes mandatory for long recordings.

For example, 16 kHz, 16-bit mono WAV produces approximately 32 KB per second, so a 2 MiB limit would allow only approximately 60 seconds of raw audio before accounting for request overhead.

Offset each returned timestamp using the cumulative start time of its corresponding audio chunk.

Prevent duplicate or missing words at chunk boundaries through controlled overlaps and deterministic stitching.

Target:
- A 30-minute video processed through sequential chunks.
- No `413`, `429`, or `504` failures under expected operating conditions.
- Monotonically increasing final timestamps.
- Maximum chunk-boundary drift of ±250 ms.

The exact chunk duration must remain configurable until the audio API is verified.

---

# 12. ASR TRANSCRIPTION

Transcribe extracted audio through the UOAI audio service.

Preferred endpoint:

`POST /v1/audio/transcriptions`

Alternative:

`POST /v1/audio/stream`

Authenticate using the registered Bearer token.

Support locally available ASR engines, including:
- Gemma 4 direct multimodal.
- Whisper.
- AksharSTT v4.
- Shruti.
- Cactus Hinglish.

Choose the appropriate available engine based on user selection and system readiness.

Persist the original ASR output immediately as a local recovery checkpoint.

Capture the response's `X-Request-Id` or the documented equivalent for cancellation.

Support:
- Successful transcription.
- No speech detected.
- Empty transcription.
- Partial results where documented.
- Network/provider failure.
- Request cancellation.
- Recoverable timeout.

A valid timed segment must satisfy:

`0 <= start_ms < end_ms <= video_duration_ms`

Do not assume that every engine returns word-level timestamps. The API documentation must confirm whether each engine provides word-level timestamps, segment-level timestamps, or plain text.

If no speech is detected:
- Inform the user.
- Preserve the selected video.
- Permit manual caption creation.

---

# 13. ASR ENGINE AND LANGUAGE SELECTION

Implement as a P1 feature.

Query:

`GET /v1/audio/models`

and:

`GET /v1/audio/status`

Display only confirmed installed or available engines and their documented language capabilities.

Where appropriate, allow loading or unloading supported models through:

- `POST /v1/audio/models/load`
- `POST /v1/audio/models/unload`

The UI should provide:
- ASR engine selection.
- Spoken-language selection.
- Default/automatic model option when supported.
- Model readiness indication.
- Loading state.
- Local versus external provider status.

Never expose unsupported languages or model capabilities as guaranteed features.

---

# 14. GEMMA 4 CONTEXT-AWARE TRANSCRIPT CORRECTION

Use UOAI's shared Gemma 4 model to refine raw ASR output.

Endpoint:

`POST /v1/chat/completions`

Recommended configuration:

- `model`: `"auto"` or `"gemma-4"` as supported.
- `temperature`: `0.1`.
- `stream`: `false`.
- `max_tokens`: Dynamically calculated from provider capability and client authorization.

Use low-variance correction rather than creative rewriting.

## 14.1 Correction Objective

Improve:
- Phonetic homophones.
- Misspelled words.
- People and organization names.
- Brand and product names.
- Locations.
- Technical terminology.
- Acronyms.
- Industry-specific vocabulary.
- Grammar.
- Punctuation.
- Context-dependent spoken words.

Maintain the speaker's original meaning and spoken content.

### Strict Anti-Hallucination Rules

The model MUST NOT:
- Invent dialogue.
- Delete spoken phrases.
- Paraphrase sentences.
- Summarize content.
- Add explanatory information.
- Alter the speaker's intended meaning.
- Change original segment IDs.
- Merge or remove segments without an explicitly approved editing process.
- Fabricate names or technical information without sufficient transcript context.

Preserve original language, including Hinglish or other supported spoken-language combinations. Do not translate the transcript.

## 14.2 Structured Input and Output

Submit indexed transcript segments:

`[{"id": 0, "text": "..."}, {"id": 1, "text": "..."}]`

Require corresponding indexed output:

`[{"id": 0, "text": "..."}, {"id": 1, "text": "..."}]`

The final correction must match the submitted segment IDs.

Validate:
- JSON parsing.
- Segment count.
- Segment IDs.
- Text content.
- Excessive word-count changes.
- Missing or duplicated entries.

If any response fails validation, retain the corresponding raw ASR text.

## 14.3 Dynamic Context-Window Management

Read the actual provider context window through:

`GET /v1/capabilities`

Budget input and output against the active context window rather than assuming that every model supports 32K tokens.

The documented proposed budgeting strategy is:
- Approximately 40% for input, prompt rules, and transcript.
- Approximately 50% for output.
- Approximately 10% as a safety buffer.

Always respect:
- `context_window_tokens`.
- `default_max_tokens`.
- Client `maxTokens`.
- Provider `max_tokens_limit`.
- Actual response-token constraints.

For long videos, divide the transcript into overlapping processing windows.

Maintain a compact glossary of previously established names, acronyms, brands, and terminology so that spelling remains consistent across windows.

Use an approximately five-segment overlap as an initial proposed approach, subject to benchmarking.

## 14.4 Failure Recovery

If LLM refinement returns:
- HTTP 500.
- HTTP 503.
- HTTP 504.
- Malformed JSON.
- Missing IDs.
- Excessive transcript drift.

Fall back to the persisted raw ASR transcript.

Keep the editor accessible and inform the user that contextual refinement was unsuccessful.

Provide an optional Retry Refinement action.

Do not lose the original transcript or manually edited user content.

**Specification issue requiring resolution:** The BRD contains both a 25% and a 35% proposed per-segment word-count drift threshold. Preserve this as an explicit engineering decision. Use the stricter 25% threshold as a conservative provisional fallback until the product owner confirms one final value.

---

# 15. TIMESTAMP PRESERVATION AND ALIGNMENT

Timestamp preservation is a mandatory core requirement.

Anchor every corrected transcript segment to its original ASR segment ID and:

- `start_ms`
- `end_ms`

The LLM may correct text but must not independently invent new timing information.

### Segment-Level Alignment

If only segment-level timestamps are supported, preserve the exact start and end boundaries of each original segment.

### Word-Level Alignment

If word timestamps are supported:

- Use deterministic token alignment.
- Apply Myers diff or Levenshtein alignment.
- Preserve original timing for direct token substitutions.
- Distribute durations proportionally for split or merged tokens.
- Keep all adjustments within the original segment boundaries.

### Timestamp Validation

Require:

`start_ms < end_ms`

`cue[i].end_ms <= cue[i+1].start_ms`

`cue.end_ms <= video_duration_ms`

No invalid or negative-duration captions are permitted.

Target synchronization accuracy within ±300 ms of spoken audio anchors.

All edits must preserve valid, monotonically increasing, non-overlapping timestamps.

---

# 16. AUTOMATIC CAPTION SEGMENTATION

Convert aligned transcript segments into readable subtitle cues.

Each cue should:
- Contain a maximum of two lines.
- Break at natural phrases and punctuation.
- Preserve grammatical meaning.
- Avoid splitting names or phrases unnecessarily.
- Maintain synchronization with speech.
- Respect video aspect ratio and safe zones.

### Proposed Line-Length Targets

| Video Orientation | Approximate Characters Per Line |
|---|---:|
| Landscape 16:9 | 38–42 |
| Portrait 9:16 | 24–30 |
| Square 1:1 | Dynamically adjusted |

### Proposed Reading Constraints

- Target reading speed: approximately 15–20 characters/second.
- Proposed minimum cue duration: 0.8 seconds.
- Proposed maximum cue duration: 6 seconds.
- Maximum two caption lines.
- Zero timestamp overlaps.

These reading-duration values are proposed targets and should be configurable and tested with real video samples.

Render captions inside video-safe areas.

Support portrait, square, and landscape video dimensions.

---

# 17. VIDEO PREVIEW AND CAPTION EDITOR

Build an intuitive, synchronized video preview and editing experience.

Use Android Media3 `ExoPlayer`.

The preview must render captions over video frames in real time.

## 17.1 Caption Preview

Provide:
- Video playback.
- Play/pause.
- Timeline scrubber.
- Seeking.
- Current timestamp.
- Synchronized caption overlay.
- Replay.
- Caption visibility control.

When the user scrubs or seeks, update the displayed caption within 100 ms.

Preview and final export must use the same styling and layout calculations.

## 17.2 Caption List

Below the video player, provide a scrollable chronological caption list.

Each cue should show:

- Start timestamp.
- End timestamp.
- Caption text.
- Optional edit/status indication.

Tapping a cue must:
1. Seek the video to that cue.
2. Select the corresponding transcript entry.
3. Open the inline caption editor.
4. Update the preview immediately after saving.

## 17.3 Manual Text Editing — P0

Allow users to:
- Edit any caption.
- Correct spelling.
- Change punctuation.
- Modify capitalization.
- Save changes.
- Undo or restore the last saved state where practical.

Warn when text exceeds two-line display limits.

Prevent accidental blank captions.

Persist all user modifications locally.

## 17.4 Advanced Timing Editing — P1

Provide:
- Start-time adjustment.
- End-time adjustment.
- ±100 ms nudge controls.
- Timeline drag handles.
- Split cue.
- Merge adjacent cues.
- Add cue.
- Delete cue.
- Global Find & Replace.

Automatically constrain adjusted timing against adjacent cues.

Maintain:
- Zero overlapping cues.
- Valid start/end relationships.
- Minimum adjusted cue duration of 300 ms.

Edits must immediately update the synchronized preview.

---

# 18. CAPTION STYLING

Create a dedicated Style section.

All style settings must be reflected immediately in the video preview.

## P0 Basic Styling

Provide:

**Font Size**
- Dynamically scaled relative to video height.

**Text Color Presets**
- White.
- Yellow.
- Black.
- Cyan.

**Caption Background**
- None.
- Semi-transparent dark box.
- Solid box.
- Rounded pill.

**Vertical Position**
- Bottom.
- Center.
- Top.

**Horizontal Alignment**
- Left.
- Center.
- Right.

Apply responsive dimensions and safe-area margins.

Prevent caption clipping at frame boundaries.

## P1 Advanced Styling

Provide:
- Bundled font families.
- Text outline/stroke.
- Outline color.
- Stroke width.
- Drop shadow.
- Social-video safe-zone guides for 9:16 Reels and Shorts.

Maintain a consistent style model between preview rendering and final export.

Target no more than ±2% layout dimensional difference between preview and exported output.

---

# 19. VIDEO AND SUBTITLE EXPORT

## 19.1 Burned-In MP4 Export — P0

This is the primary MVP export format.

Use Android Media3 Transformer and an appropriate hardware-accelerated OpenGL ES or bitmap-overlay rendering pipeline.

Render the customized captions directly onto video frames.

Preserve, where supported:
- Source video resolution.
- Frame rate.
- Orientation metadata.
- Original audio track.
- Audio/video synchronization.
- Original content quality.

Use audio passthrough wherever compatible.

Save through Android `MediaStore.Video`.

Output filename:

`<original_name>_captioned.mp4`

Never overwrite or modify the original video.

Check available storage before starting export.

If 4K hardware encoding fails:
- Clean up the partial file.
- Inform the user.
- Offer a 1080p fallback export.

After successful completion, provide:
- Open Video.
- Share.
- Done.

## 19.2 Standalone Subtitle Export — P1

Support UTF-8:

- `.srt`
- `.vtt`

Use Storage Access Framework or the Android Share Sheet.

SRT timestamps:

`HH:MM:SS,mmm`

VTT timestamps:

`HH:MM:SS.mmm`

Ensure:
- Sequential cue indices where required.
- Valid timestamp formatting.
- No negative durations.
- No overlapping timestamps.
- Proper text encoding.
- Correct cue ordering.

Exported files must import successfully into VLC, YouTube Studio, and common desktop video editors.

---

# 20. JOB PROGRESS, CANCELLATION, AND BACKGROUND EXECUTION

## 20.1 Processing Progress

Display progress across:

1. Extracting Audio.
2. Transcribing Speech.
3. Refining Transcript with Gemma 4.
4. Building and Synchronizing Captions.
5. Exporting Video.

Show:
- Current processing stage.
- Progress indication.
- Elapsed time.
- Job status.
- Cancel action.

Avoid displaying fabricated percentage completion when the underlying operation does not expose reliable progress.

## 20.2 Real Cancellation — P0

When the user taps Cancel:

1. Stop local audio extraction or rendering.
2. Capture the active provider request identifier.
3. Invoke the UOAI cancellation endpoint:

`POST /v1/cancel`

Body:

`{"request_id":"..."}`

4. Cancel the client SDK Flow collector where supported.
5. Delete temporary processing files.
6. Release media and codec resources.
7. Return to a safe application state.

Cancellation must also work for queued UOAI requests.

Treat HTTP `409 request_cancelled` or `RequestCancelledException` as an expected user cancellation, not an application failure.

Target complete cancellation within 2 seconds where the provider and current operation permit it.

## 20.3 Background Processing and Recovery — P1

Use an Android Foreground Service for long-running transcription and video export.

Provide a persistent progress notification.

Persist checkpoints in Room/SQLite, including:
- Job state.
- Source media reference and metadata.
- Raw ASR JSON.
- LLM-corrected JSON.
- Timestamp-aligned cues.
- User edits.
- Styling configuration.
- Export status.

If the application process stops:
- Restore the last completed stage.
- Avoid rerunning completed ASR operations.
- Preserve user changes.
- Resume from the latest valid checkpoint.

Locking the screen or switching applications should not unnecessarily interrupt a supported background job.

---

# 21. REQUIRED APPLICATION SCREENS

Design the application as a polished, consistent Android experience with a simple navigation hierarchy.

### Screen 1: Home and UOAI Connection

Responsibilities:
- Display provider installation and registration status.
- Display model and audio readiness.
- Initiate UOAI registration.
- Select video.
- Resume recent projects where supported.

Key components:
- UOAI status card.
- Connect Local AI button.
- Start Provider recovery action.
- Select Video CTA.
- Recent Projects list (P1).

### Screen 2: Video Preflight

Show:
- Video thumbnail.
- File name.
- Duration.
- Resolution.
- File size.
- Audio-track availability.
- Provider/audio routing status.
- ASR engine selector (P1).
- Language selection (P1).
- LLM refinement option.
- Storage availability.
- Generate Captions CTA.

### Screen 3: Processing

Show:
- Four-stage caption-processing tracker.
- Export stage when applicable.
- Current task.
- Elapsed timer.
- Progress indication.
- Cancel button.
- Clear recovery messages for provider failures.

### Screen 4: Preview and Caption Editor

Top section:
- Media3 video player.
- Caption overlay.
- Play/pause.
- Scrubber.
- Current playback timestamp.

Bottom navigation or tabs:
- Captions.
- Timing (P1).
- Style.

The Captions tab provides timestamped cue editing.

The Timing tab provides cue manipulation and Find & Replace.

The Style tab provides basic and advanced appearance controls.

Header:
- Export action.

### Screen 5: Export Options

Provide:
- Burned-in MP4 (P0).
- SRT export (P1).
- VTT export (P1).
- Storage availability.
- Output filename.
- Progress.
- Cancel.
- Completion actions.

### Screen 6: UOAI Diagnostics and Settings (P1)

Show:
- Registration state.
- Client ID where appropriate.
- Re-register/Rotate Token.
- Active LLM model.
- Context window.
- Audio engine status.
- Audio routing status.
- Provider diagnostics.
- Clear temporary cache.
- Privacy information.

Never display the actual Bearer token.

---

# 22. PRIVACY AND SECURITY REQUIREMENTS

Privacy must be a foundational product characteristic.

### Local Data Processing

The captioning application must make zero external network requests.

Its INTERNET permission must be used exclusively for the UOAI loopback service.

No:
- Cloud transcription.
- Remote inference.
- Third-party analytics.
- Advertising SDKs.
- Remote crash-reporting SDKs.
- Unnecessary external network connections.

### External Audio Routing Warning

UOAI may be configured to use an external audio provider.

Always inspect:

`GET /v1/audio/status`

Before processing confidential media, determine whether the preferred audio route is local or external.

When an external provider is active, display:

"UOAI is currently configured to use an external audio provider. Switch to Local Audio in UOAI for offline processing, or explicitly choose to continue with external processing."

Do not silently process sensitive audio through an external provider.

### Credential Protection

Store the UOAI token in Android Keystore-backed storage.

Never write it to:
- Logcat.
- Crash logs.
- Notifications.
- External storage.
- Plaintext databases.

Clear it immediately when invalidated or revoked.

### Temporary File Management

Store extracted audio and temporary render artifacts in `context.cacheDir`.

Delete intermediate files after:
- Successful processing.
- Cancellation.
- Failed jobs.
- Startup cleanup of stale temporary data.

Remove cache files older than 24 hours during startup cleanup.

Access original videos through scoped content URIs.

The application must not modify original user media.

---

# 23. NON-FUNCTIONAL REQUIREMENTS

Meet the following engineering targets, subject to benchmarking where indicated.

| Category | Requirement |
|---|---|
| Audio extraction | Target ≤15 seconds for 10-minute 1080p video on mid-range Snapdragon 7-series/equivalent hardware |
| UI responsiveness | 60 FPS target, ≤16.6 ms main-thread frame time |
| Client processing overhead | Target ≤5% over UOAI inference latency for serialization, stitching, and alignment |
| Video export | Target approximately 1–2× real-time on modern SoCs for 1080p 30 FPS |
| Crash stability | Target ≥99.5% crash-free sessions |
| Memory stability | No unhandled OOM on supported large-media workflows |
| UI simplicity | Core Select → Generate → Export workflow within four primary taps after registration |
| Accessibility | Minimum 48dp touch targets |
| Accessibility | WCAG AA contrast target in editor UI |
| Accessibility | TalkBack labels/descriptions for interactive controls |
| Compatibility | Minimum SDK API 29 proposed, subject to decision |
| Compatibility | Target SDK API 35/36 |
| Video formats | MP4, MOV, MKV, WebM |
| Video codecs | H.264 and H.265 |
| Audio codecs | AAC, MP3, Opus, PCM |
| Aspect ratios | 16:9, 9:16, 1:1 |
| Resolution | 720p, 1080p, 4K |
| Java/Kotlin heap | Target ≤256 MB during extraction/API operations |
| Java/Kotlin heap | Target ≤384 MB during 4K export |
| Cache management | Automatic temporary-file cleanup |

Release builds must be checked to ensure that they do not contain bundled AI model weights or redundant native inference runtimes.

---

# 24. ERROR HANDLING AND RECOVERY

Implement a centralized and user-friendly error-handling layer.

| Error | Required Application Behavior |
|---|---|
| UOAI not installed | Explain that the provider is required |
| Provider stopped | Open UOAI and provide Retry |
| Invalid/missing token | Clear credential and initiate registration |
| Registration rejected | Show specific rejection reason |
| Certificate mismatch | Explain signing-certificate mismatch |
| Permission denied | Identify the missing capability and guide the user |
| Model not loaded | Instruct user to load the installed model |
| Model not installed | Explain that a model must be installed in UOAI |
| Model ID not found | Query installed models and retry with supported model ID |
| Request too large | Apply sequential audio or transcript chunking |
| Queue full | Enforce serialization and controlled retries |
| Request timeout | Reduce audio chunk size or use raw ASR fallback for LLM errors |
| User cancellation | Stop operations and clean resources without an error crash |
| No audio track | Block processing before transcription |
| No speech detected | Inform the user and offer manual captions |
| Insufficient storage | Block export with a clear explanation |
| 4K encoder failure | Clean partial output and offer 1080p fallback |
| LLM JSON malformed | Preserve raw ASR text and allow retry |

For HTTP `429`, implement controlled backoff, approximately 2–5 seconds initially, with a maximum of three retries where retrying is appropriate.

Serialize all provider calls through a single-flight mechanism.

Do not enter infinite retry loops.

Provide explanations and recovery actions instead of generic technical error dialogs.

---

# 25. MVP PRIORITIES AND RELEASE ROADMAP

## P0 — MVP / Initial Release

Must be included:

1. UOAI provider detection.
2. OS-verified registration.
3. Android Keystore credential management.
4. Provider health and model readiness.
5. Capability discovery.
6. Local versus external audio status checks.
7. Video selection and validation.
8. Audio extraction and preprocessing.
9. Payload-safe sequential audio chunking where required by the verified API contract.
10. UOAI ASR integration.
11. Local transcript checkpoints.
12. Gemma 4 context-aware correction.
13. Strict anti-hallucination validation.
14. Raw ASR fallback.
15. Timestamp preservation.
16. Automatic caption segmentation.
17. Media3 synchronized video preview.
18. Manual caption text editing.
19. Basic caption styling.
20. Burned-in MP4 export.
21. Processing progress.
22. Real UOAI request cancellation.
23. Network security configuration.
24. Temporary cache cleanup.

The MVP must deliver the complete end-to-end captioning workflow.

## P1 — Version 1.1

Implement:
- ASR model selector.
- Language selection.
- Model preload/unload.
- Fine-grained timing editing.
- Cue splitting and merging.
- Add/delete cues.
- Global Find & Replace.
- SRT export.
- VTT export.
- Foreground Service execution.
- Checkpoint recovery.
- Recent projects.
- Advanced caption styling.
- Diagnostics and settings screen.

## P2 — Version 2.0+

Consider:
- Word-by-word active caption highlighting.
- Speaker diarization.
- Custom user glossary.
- Multi-language subtitle translation.
- Batch video captioning.
- Voice-isolation preprocessing.

Word-level animated captions must remain contingent on confirmed word-level timestamp support.

---

# 26. FUTURE ENHANCEMENTS

Keep the architecture extensible for:

1. A user-defined vocabulary and terminology glossary passed to Gemma 4 for contextual correction.
2. Kinetic captions with word highlighting for vertical social videos.
3. Additional subtitle languages generated through a secondary LLM translation pass.
4. Optional lightweight speech enhancement or voice isolation before transcription.
5. Multiple-project management and batch-processing workflows.

Do not let these future capabilities compromise MVP simplicity or stability.

---

# 27. CRITICAL UNRESOLVED DEPENDENCIES

The detailed `AUDIO_API_DOCUMENTATION.md` has not yet been supplied.

This document is a mandatory technical dependency for finalizing the ASR integration.

Do not pretend the following details are confirmed.

### A. Audio Request Encoding

Verify whether `/v1/audio/transcriptions` accepts:
- `multipart/form-data` binary audio.
- JSON/base64 audio.
- A local file URI.
- Another documented mechanism.

Confirm whether the 2 MiB provider request limit applies to audio payloads.

### B. Audio Format Requirements

Verify exact requirements for:
- Container.
- Codec.
- Sample rate.
- Channels.
- Bit depth.

Confirm requirements separately for Gemma 4 multimodal, Whisper, AksharSTT v4, Shruti, and Cactus Hinglish.

### C. Timestamp Granularity

Verify whether the ASR endpoints return:
- Word-level timestamps.
- Segment-level timestamps.
- Plain text without timestamps.

Confirm whether timestamp behavior differs between supported ASR engines.

### D. Audio Registration Permissions

Verify whether audio transcription and ASR model management require additional registration capabilities or flags such as `asr_model_control`.

Do not assume Chat and Streaming permissions automatically authorize every audio endpoint.

### E. Audio API Response Schemas

Obtain the exact documented schemas for:

- `POST /v1/audio/transcriptions`
- `POST /v1/audio/stream`
- `GET /v1/audio/status`
- `GET /v1/audio/models`
- `POST /v1/audio/models/load`
- `POST /v1/audio/models/unload`
- `POST /v1/audio/providers`, if its management capability is needed.

Implement DTOs and streaming parsers only after verifying the actual schemas.

### F. Product and Architecture Decisions

The following decisions require confirmation:

1. SDK integration: use the documented `sdk-release.aar` alongside OkHttp, or implement a unified native OkHttp/Keystore client.
2. Minimum Android API: proposed API 29.
3. Official MVP video-duration benchmark: proposed 15 or 30 minutes.
4. Baseline device RAM: proposed 8 GB or 12 GB+.
5. Final transcript drift validation threshold: 25% or 35%.
6. Final audio processing format and chunk duration.

Until confirmed, keep these values configurable and document assumptions.

---

# 28. RISKS AND MITIGATION STRATEGY

Account for the following known risks.

**Critical — Missing Audio API Documentation**

Mitigation: Implement an abstract `AsrDataSource` interface. Complete UI, media extraction, registration, authentication, persistence, and LLM modules without inventing audio contracts. Finalize concrete ASR DTOs after reviewing the documentation.

**High — Different Timestamp Capabilities Across ASR Engines**

Mitigation: Build a timestamp alignment engine supporting both segment-level and word-level timing. Select a timestamp-capable engine where supported.

**High — Payload and Timeout Constraints**

Mitigation: Use sequential VAD/windowed audio chunking and validate request payload sizes before submission.

**Medium — Single-Worker Scheduler Contention**

Mitigation: Enforce a single-flight provider request mutex and implement controlled backoff.

**Medium — Provider Service Termination**

Mitigation: Keep application memory consumption controlled, release media buffers when possible, and implement provider relaunch/retry recovery.

**Medium — External Audio Routing**

Mitigation: Check provider status before transcription and warn users whenever external routing is active.

---

# 29. CONSOLIDATED ACCEPTANCE CRITERIA

The application is ready for MVP acceptance when the following conditions are met.

### Provider Integration

- Successfully detects `com.uoai.provider`.
- Completes verified registration.
- Stores the token securely.
- Detects stopped provider, invalid token, unloaded model, and missing model.
- Dynamically retrieves context and capability limits.
- Correctly detects external audio routing.

### Media Processing

- Selects supported media through Android-compliant mechanisms.
- Extracts audio without loading entire source files into memory.
- Validates source audio presence.
- Respects verified ASR encoding and payload constraints.
- Processes chunks sequentially.
- Reassembles chunk timestamps correctly.

### Transcription and Correction

- Calls the appropriate documented UOAI transcription endpoint.
- Persists raw transcript checkpoints.
- Corrects contextual transcription errors using Gemma 4.
- Preserves segment identifiers.
- Prevents hallucinated or missing dialogue.
- Falls back to the raw ASR transcript on LLM failure.

### Synchronization

- All captions have valid timestamps.
- No captions overlap.
- Captions remain within video duration.
- Final alignment stays within the ±300 ms target.
- Chunk boundaries remain within the ±250 ms target.

### Editing and Preview

- Video preview plays correctly.
- Captions are synchronized during playback and seeking.
- Text changes immediately update the preview.
- Basic styling works across supported aspect ratios.
- Preview and export layout match within ±2%.

### Export

- Creates a valid burned-in MP4.
- Preserves audio synchronization.
- Preserves source media non-destructively.
- Handles insufficient storage.
- Offers fallback resolution when 4K export fails.
- Provides valid subtitle exports when P1 functionality is included.

### Reliability and Security

- Cancellation stops local work and sends UOAI cancellation requests.
- Temporary files are removed appropriately.
- Checkpoints prevent unnecessary repeated work.
- No Bearer token appears in logs.
- No application-level external network transmission occurs.
- No bundled AI models are included.
- UI remains responsive during processing.

---

# 30. REQUIRED ENGINEERING DELIVERABLES

Approach the implementation as a production software project, not as a demo or prototype.

Produce a cohesive engineering solution containing:

1. Complete Android application architecture.
2. Clearly defined modules and responsibilities.
3. UOAI client integration and secure authentication.
4. Audio extraction and ASR abstraction layer.
5. Context-aware LLM correction service.
6. Timestamp alignment engine.
7. Caption segmentation engine.
8. Media3 preview and caption overlay.
9. Caption editing and styling system.
10. Video and subtitle export implementation.
11. Job orchestration and cancellation.
12. Local persistence and checkpoint recovery.
13. Centralized error-handling strategy.
14. Privacy and network security configuration.
15. UI screen designs and navigation.
16. Unit and integration test coverage.
17. Media processing and performance benchmarks.
18. Release and APK validation checklist.

Use modular, maintainable Kotlin code and appropriate Android Jetpack components.

Separate UI, domain logic, media processing, persistence, and provider integration.

Keep network operations and heavy media processing off the Android main thread.

Use dependency injection and clear interfaces to isolate the UOAI implementation.

Ensure all long-running tasks have defined lifecycle, cancellation, cleanup, and recovery behavior.

Build tests for:
- Registration and token management.
- Provider readiness.
- Audio extraction.
- Audio chunk stitching.
- Transcription response parsing.
- LLM correction validation.
- Timestamp alignment.
- Caption segmentation.
- Export formatting.
- Cancellation.
- Cache cleanup.
- Recovery after interrupted jobs.

Do not mark functionality complete merely because an interface or placeholder has been implemented.

Clearly distinguish working features, mocked integrations, and features blocked by missing API documentation.

---

# 31. FINAL EXECUTION INSTRUCTIONS

Use this specification as the single authoritative product and engineering prompt.

Follow these implementation principles:

1. Prioritize a complete, reliable P0 MVP before implementing P1 or P2 capabilities.
2. Respect every documented UOAI API constraint.
3. Never invent undocumented endpoint schemas or provider capabilities.
4. Never replace local AI inference with a cloud service.
5. Never bundle redundant AI models into the application.
6. Preserve raw ASR output as the immutable recovery baseline.
7. Never allow LLM correction to corrupt transcript meaning or segment alignment.
8. Design all processing operations for bounded memory consumption.
9. Serialize provider inference requests.
10. Provide graceful recovery for provider, model, media, and export failures.
11. Keep all source videos unmodified.
12. Ensure that video preview and exported captions behave consistently.
13. Make unresolved technical requirements explicit rather than silently making assumptions.
14. Build an architecture that can accommodate the pending audio API documentation without rewriting the complete application.

**First, establish the final application architecture, component responsibilities, data models, provider integration interfaces, processing state machine, and screen/navigation structure. Identify every unresolved dependency. Then implement the P0 functionality in independently testable stages, validating each stage against the acceptance criteria before proceeding.**

The final outcome must be a polished, production-ready Android AI Video Captioning Application built around the Universal Offline AI Provider ecosystem, delivering accurate, synchronized, editable, locally processed captions with reliable MP4 and subtitle export.