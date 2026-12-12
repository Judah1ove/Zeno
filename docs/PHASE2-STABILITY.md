# Zeno Phase 2 — Stability and final UI polish

Continues the local `zeno-phase2-refinements-v1` source checkpoint (`3ae8334`). This update preserves the existing package, version, signing configuration, database, six theme palettes, Guide design, launcher aliases and startup/import screens.

## Scope and evidence

The reported TCL Google TV exit has **not been reproduced or diagnosed**. There is no crash report, known crash time or connected Android device. The following changes address specific code-level lifecycle gaps; they are not evidence that the original TCL crash is resolved.

- Live tuning now owns a cancellable child operation. A new channel selection cancels the previous operation even when calls originate from different screens. Stopping preview, suspending the Guide, backgrounding and clearing the session invalidate unfinished tunes and delayed playback/retry jobs. A stale operation cannot subsequently attach a stream. An initial tune interrupted by backgrounding can resume once on foreground; a newer selection replaces it. Existing Guide debounce, player ownership and surface handoff are retained.
- Player release is idempotent. Playback, callbacks and track/seek controls ignore work after release. Delayed switches and automatic retries check their request generation. Provider error reporting, retry limits and buffer durations are retained.
- Guide navigation retains its conflated logical channel queue and viewport-only composition. A focus request whose lazy target has detached is skipped and recorded rather than terminating navigation with an attachment exception. This is defensive handling, not a confirmed TCL stack trace.
- Guide Size now changes density inside the Home/Guide content, rather than above the entire application. Settings, navigation and the persistent video container keep their outer density. The slider retains its drag position until release instead of feeding each rounded preference value straight back into the thumb. All six saved labels and their 3% density steps remain unchanged.
- **Show Program Poster**, in Display settings, defaults to On. Off removes the artwork component and its description-space reservation, and cancels the Guide's neighbour-artwork prefetch. Program information and the video preview remain. The saved preference applies to every theme and Guide size; On retains the original layout.
- Channel buffering uses the existing complete launcher crescent vector, tinted semi-transparent neutral gray with a gentle opacity pulse. No central channel title, wordmark, spinner, percentage, glow or extra message. READY removes it immediately. Actual playback errors and retry controls remain visible.

## Diagnostics and resources

Private diagnostics record at most 96 recent event identifiers with numeric channel ids, request generations and player state/error codes. Reports include Java/native heap measurements. A bounded previous-session snapshot is retained alongside the current event and latest exception reports. An uncaught-exception report omits exception messages and retains only exception types and bounded stack frames; Android's existing fatal-exception handler remains responsible for normal termination. No playlist URLs, credentials, tokens, channel names or provider error messages are recorded by this diagnostic component.

On Android 11/API 30 and later, the next launch also reads available OS process exit reasons and sampled memory information. These can help distinguish Java/native crashes, ANRs and memory/process kills. They are OS-reported evidence, not a guarantee of a complete cause. Older Android devices retain the exception/event diagnostics without this API.

Application image memory can be released on memory-pressure/background callbacks without deleting source data, cached EPG, artwork metadata or disk caches. Existing decoder buffering is not speculatively reduced in the absence of TV bitrate/heap evidence. Guide cells remain lazily composed, artwork requests remain bounded and one Activity-owned live player is retained.

Diagnostics are stored under the app's private `files/zeno-diagnostics/` directory. They are local only and are not uploaded. With the TV connected later, the debug package supports reading these files through Android debugging alongside Logcat and `dumpsys activity exit-info app.opentv.debug`. A hard process kill may leave no Java exception report; exit reasons and device logs are then needed.

Android references: [ApplicationExitInfo](https://developer.android.com/reference/android/app/ApplicationExitInfo) and [memory callbacks](https://developer.android.com/reference/android/content/ComponentCallbacks2). Exit memory values are sampled, not exact measurements at the instant of death, and not every device reports low-memory kills distinctly.

## Verification and delivery

The full Android 34/Robolectric run executed **226 checks: 223 passed, two UI test failures, one optional external publisher XMLTV fixture skipped**. The two failures were in test setup/synchronization: the new whole-Activity resize test had not selected Display after opening Settings' default Guide category; the existing EPG editor test advanced its paused Compose clock without explicitly draining the separate Android main queue for the asynchronous URL lookup. The corrected tests retain their original behavioral assertions. The six-check Consolidated UI rerun passed. The whole-Activity test then passed after its touch gesture was started inside the interactive track rather than at the outer padding boundary. Application EPG/navigation code was not changed to accommodate these fixtures.

Across the full run and final UI reruns, **225 distinct checks passed, zero runtime checks remain failed, and one optional external EPG fixture was skipped**. The resize test verified 100 remote steps with retained focus, exactly unchanged slider/header/control bounds and the same player, then touch-dragged to DENSE and confirmed poster persistence and player identity after Activity recreation. The measured slider bounds were `(316,444)-(922,488)` before and after touch scrubbing. Initial failures and subsequent passing evidence are retained; this is not described as a clean first-pass full run.

All nine new focused stability checks passed in the full run: 200 overlapping selections, cancellation on preview/Guide/background suspension, one-time foreground recovery with a newer selection taking priority, idempotent release and late commands, poster persistence across all 36 theme/size combinations, the actual player buffering/error branches, neutral animated pixels, bounded/redacted reports, previous-session preservation and delegation to the existing fatal-error handler.

The large Guide fixture has 2,100 channels and 100,800 programmes, with **35 programme cells composed** at the measured viewport. It passed 300 downward repeats, 300 upward repeats, 100 reversals and 20 concurrent listing replacements with zero fixture stalls or unintended tunes and the time anchor retained. A separate 50-transition fixture retained one player, one PlayerView and the same media item through Guide/fullscreen/density changes. These are host state/resource tests; no decoded video or TV frame-rate claim is made.

The full suite also exercised six themes and launcher aliases, remote controls, settings Back behavior, sorting, background EPG updates and the enabled-source limit, source/data migrations, startup milestones, measured import counts and last-successful-channel restoration. Native renders were inspected for the complete neutral buffering crescent and poster-free Guide header; automated tests checked all theme/size combinations.

**Android lint did not pass:** 48 errors, 276 warnings and four informational findings. The errors comprise 43 missing translations, two notification-permission checks, two `produceState` checks and one API-level theme attribute. All five files containing these errors were compared with the preceding Git checkpoint and are unchanged. No error was suppressed, lint baseline added or unrelated resource/EPG/recording code rewritten. The original lint output and the file comparison assessment are retained in `app/build/stability/`.

Physical TCL decoder output, remote frame pacing, launcher refresh timing and the original crash remain device verification items. No Android device was connected. The APK was assembled once, after the runtime checks, using the existing debug build/signing configuration. It contains the new diagnostics, playback cancellation, poster preference and buffering component in its packaged DEX. No dependency or build-configuration changes were required.


## Delivery

- APK: `app/build/stability/Zeno-Phase2-stability-debug.apk` — 32,563,191 bytes.
- SHA256: `4181D913553E35A4D556554A70A913D373AF21D9D3BB088FE4D853CFB0E0DA70`.
- Package: `app.opentv.debug`; version `0.11.8`, code `20`; min SDK 23, target SDK 35. All unchanged.
- Verified v1/v2 signing certificate SHA256: `0a32635c4991269f655252969d35c6f32ec6d58f5ef2de278a3fb65bce39d998`; identical to the previous refinements APK. This supports updating that installation without uninstalling or clearing data; an actual device installation was not performed.
- One integrated APK was assembled. No remote push, device install, source-data migration or signing-configuration change was performed.
- Local evidence: `full-regression.log`, `full-test-results/`, `final-ui-regression.log`, `corrected-ui-results/`, `final-resize-regression.log`, `final-resize-passed-results/`, `runtime-verification.json`, `settings-resize.txt`, `guide-stress.json`, `surface-transitions.json`, `lint-results-debug.xml`, `lint-assessment.json`, `apk-build.log`, `compiled-manifest.txt` and `verification.json`, all under `app/build/stability/`.
