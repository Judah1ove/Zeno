# Phase 2 — Dynamic startup loading screen

Continues from local UI checkpoint `c4f0d0b` / `zeno-phase2-ui-v1`; the Phase 1 tag remains `zeno-foundation-v1`.

## Appearance and scope

The prior temporary ZENO startup wordmark is replaced by a reusable native Compose loading screen. It follows the updated loading mockup using a dark gradient, restrained curved accents and a stationary soft glow beneath the centered logo. Every background/light color derives from the same Guide MaterialTheme background/accent values. Lettering and percentage use its foreground colors. Midnight Navy is the only implemented Guide palette; no new selectable themes are introduced.

The crescent uses the exact original vector path, now shared with the existing Guide/player logo renderers. Existing Guide/player colors, dimensions and wordmark typography remain unchanged. The loading screen scales the existing crescent/wordmark proportions together. Angular clipping illuminates the crescent continuously for arbitrary 0–100 values. The lettering stays stationary. There is no raster mockup, frame sequence, spinner or progress bar. The ambient glow is static and does not indicate progress.

## Real readiness milestones

Percentages denote completed initialization milestones, **not estimated elapsed time or download bytes**:

| Percentage | Completed work |
|---|---|
| 0 | Initial state before saved preference readiness |
| 33 | Existing saved preferences are available |
| 66 | Existing saved-source database subscription is prepared |
| 100 | Its first real saved-source snapshot has arrived and startup can choose the existing route |

The existing source observation is retained as a single subscription. EPG downloads, sync, artwork, network authentication and decoded-video readiness are not awaited. An empty successful snapshot still opens the existing first-run setup; a returning user follows the existing last-successfully-watched-channel restoration path.

A short finite tween eases the crescent toward each actual milestone while work is pending. There is no minimum display duration and no wait to show 100% or complete an animation. Fast startup may bypass intermediate rendered states and transitions directly when saved state is ready.

The first source snapshot has a 15-second failure deadline. A failed or stalled read offers remote-accessible Retry / Close instead of an indefinite loading screen or a false 100%. Retrying cancels the old subscription and reads existing saved data again. Later idle subscription periods are not timed out. Activity recreation/warm resume does not reset already-loaded ViewModel state. Error diagnostics do not include private source URLs or credentials.

## Verification

Final local verification: **196 tests discovered, 195 passed, 0 failures, 0 errors, 1 skipped**. The skipped case is the existing opt-in live XMLTV network test. Debug APK assembly succeeded.

- Startup milestones are exercised against controlled real flow emissions, including delayed snapshots, an empty successful snapshot, empty-flow failure, connection failure, cancellation, a stalled-first-snapshot deadline and retry. Tests verify no premature READY and no artificial elapsed delay. The healthy subscription continues receiving changes after initial readiness and has no later idle timeout.
- Native crescent renders at 0, 25, 37, 50, 66, 75 and 100 percent show increasing illuminated coverage with stationary lettering. The shared path is compared with the existing vector asset using exact contour difference. Normal loading has no focusable controls; error recovery's Retry and Close are exercised with remote OK input.
- Theme changes are exercised in a test-only light/dark Material palette without moving the logo. Black lettering and theme background inheritance are checked by raster assertions; the changed accent, percentage color and ambient lighting are also visually reviewed. These palettes are not exposed as app themes.
- The existing full-Activity startup-restoration test passes: successful channel 205 wins over later failed channel 1, launches without EPG, survives Activity recreation/fresh launch and supports Channel Up before opening the Guide.
- Existing four-size/two-orientation UI, guide stress/navigation, layered Back, player overlay/surface reuse, EPG, persistence and provider regression checks pass.
- Signing verification succeeds and the certificate matches the previous Phase 2 APK. Package remains `app.opentv.debug`, version `0.11.8`, code `20`. The packaged DEX contains the new loading component and milestone tracker.
- Comparison with `zeno-phase2-ui-v1` confirms no changes to player engine/session, video surface source, database/data repositories/workers, AppSettings, manifest or build dependencies/version. Existing guide/player logo drawing is routed through identical shared geometry and original colors.

Host renders use controlled progress states; they do not represent measured real startup durations. The inspected native preview is `app/build/loading/loading-66.png`. Test summary and build evidence are `Test-Results.json`, `final.log` and `APK-Verification.json` in that folder.

## Preserved behavior and physical checks

No changes are intended to playback/session/surface ownership, provider parsing, database/schema, EPG/background workers, display-density preferences, poster orientation, package identity or version. Navigation routes and last-channel selection logic remain intact. The source snapshot gate is the existing startup gate with readiness reporting and failure recovery added.

Physical Google TV startup latency, decoder/audio continuity, absence of device-specific black flashes and viewing-distance appearance still require testing on hardware. Native host tests cannot establish those results.

## Local delivery

APK, screenshots and verification records are stored under the ignored `app/build/loading/` folder. The installable debug APK is `app/build/loading/Zeno-loading-debug.apk`. Source and this report are checkpointed under local tag `zeno-phase2-loading-v1`, separate from the previous UI and foundation tags. No remote push is performed. The working app does not ship the mockup images or test-only palette controls.
