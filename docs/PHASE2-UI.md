# Phase 2 — UI size and programme artwork

Based on local foundation commit `59160c4` / tag `zeno-foundation-v1`.

## Changes

Settings → Display & Playback includes four UI sizes (Regular, Smaller, 1× Smaller, 2× Smaller) and Vertical / Horizontal poster orientation. Both use the existing private preference store and StateFlows, applying immediately and persisting through normal restarts. Unknown stored values fall back to Regular / Vertical.

A shared Compose density provider changes actual layout measurements rather than scaling a rendered screenshot. Text, spacing, logos, focus indicators and applicable screens use the same density. Width-relative preview/header/channel/timeline measurements account for this density so compact modes show more channel rows and more time. Regular uses the original device density and original guide calculations. The guide query window expands only as required by compact timeline visibility; synchronization, source matching, database schema and background work are unchanged.

The existing Activity-owned playback session and native video surface are retained. Fullscreen video continues to fill its available screen in every preset. No new player, decoder, animation, dependency, package identity or app version is introduced.

Horizontal programme artwork is a secondary 160×90 logical-pixel element at Regular size (scaled by density), using a true 16:9 container. Verified TMDB landscape metadata is preferred when available. Portrait/provider fallback is fitted without distortion. Vertical keeps the existing presentation and cropping. Both use the existing bounded image loader and persistent metadata cache. Old cache entries upgrade lazily for horizontal requests; a failed upgrade retains the prior portrait match.

## Verification

Final verification on 2026-10-21: **189 tests discovered; 188 passed, 0 failures, 0 errors, 1 skipped**. The skipped case is the explicit opt-in public XMLTV network test (`ZENO_LIVE_EPG_URL` was not enabled). The full debug build succeeded.

- Four UI sizes × two poster orientations: correct 2:3 / 16:9 geometry, secondary artwork smaller than the preview, artwork below branding, retained channel/time/focus and no unintended Watch action. All eight native component captures were visually inspected.
- The 960×540 host component fixture shows 8 / 11 / 15 / 20 visible channel rows for Regular / Smaller / 1× Smaller / 2× Smaller. Actual counts depend on the screen, surrounding app controls and accessibility font scale. Timeline visibility increases from approximately 105 to 210 minutes.
- Remote OK selects the settings; preferences survive construction of a fresh settings instance. Test state is isolated between cases. Regular preserves the original device density; invalid stored values safely fall back to Regular / Vertical.
- Fifty guide/fullscreen transitions across all presets retain the same native PlayerView, player and media item. Fullscreen bounds remain equal to the available screen at every density. This is host lifecycle evidence, not decoded-video continuity testing.
- Existing guide stress (2,100 channels, 300 Down repeats, 300 Up repeats and direction reversals), layered Back, Settings focus, startup restoration, EPG scope/manual overrides, background sync, migrations, provider parsing and artwork regressions passed.
- Persistent landscape metadata and portrait metadata share the existing cache. Recreation uses cached results; a simulated failure upgrading a Phase 1 cache entry preserves the old portrait match.
- APK signing verifies and its certificate matches `Zeno-performance-debug.apk`. APK identity remains `app.opentv.debug`, version `0.11.8`, version code `20`.
- Git comparison against `zeno-foundation-v1` confirms no changes to playback engine/session/surface source, database/schema, background workers, manifest, build dependencies or version declaration.

Native host captures use synthetic programme data and locally generated fixture artwork, not a private provider account or decoded live video. Regular geometry and unchanged layout/color code were reviewed; a hardware screenshot pixel comparison was not performed.

## Physical TV checks

Physical Google TV validation is required for viewing-distance readability and overscan, real remote-repeat timing, decoder/audio continuity during density changes and guide/fullscreen handoff, and persistence through an actual device reboot. Host tests do not establish those hardware results.

## Local delivery

The debug APK, screenshots, test logs and measurements are generated under `app/build/phase2/` and remain excluded from Git. The source checkpoint is tagged `zeno-phase2-ui-v1`, separate from the unchanged `zeno-foundation-v1` tag. Nothing is pushed to a remote repository.

Delivery: `app/build/phase2/Zeno-phase2-ui-debug.apk`.
Evidence: `app/build/phase2/Test-Results.json`, `APK-Verification.json`, `density-metrics.txt`, `final-verified.log`, and the eight `phase2-<SIZE>-<ORIENTATION>.png` captures.

The APK can update the previous debug install with the same signing identity. No uninstall or data reset is required by these changes. Physical TV installation and reboot persistence have not been performed here.
