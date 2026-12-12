# Zeno Phase 2 — integrated themes and loading screens

This continues the existing application and the local `zeno-foundation-v1`,
`zeno-phase2-ui-v1` and `zeno-phase2-loading-v1` checkpoints. It is one integrated
APK, with the existing application ID and version retained.

## Implementation checklist

- Six shared application palettes: Black/Purple (new default), Black/Red,
  Retro Blue, Glossy Blue, Light Blue/White, Original Midnight Navy.
- Remote-accessible Settings selector, immediate application and persisted choice.
- Guide-specific header, timeline, channel, programme, selection and logo colors;
  shared colors also drive Settings, onboarding, VOD, dialogs and player chrome.
- Retro Blue uses a light-gray programme grid. Glossy Blue uses a black grid.
  Light Blue/White uses a blue grid, dark header lettering and yellow selection.
- Logo-only launch presentation: centered, fully illuminated crescent, no count,
  percentage, bar, additional message or minimum display time.
- Channel presentation: original vector contour and wordmark, continuously clipped
  crescent illumination, one small progress/count line, no bottom indicator.
- Theme-derived gradients, curved accents and static ambient lighting. No bitmap
  mockup, infinite animation, blur pass, additional dependency or forced delay.
- Existing density and poster orientation settings retained. Playback session,
  focus routing, authentication, catalogue storage and EPG mechanisms retained.

## Honest progress

The network response does not reliably expose a total number of channels. During
M3U streaming, the line shows accepted unique channel records as they are parsed
(every 250 records and at completion), without inventing a percentage. Xtream and
Stalker expose their actual record count after their existing API call completes.

Once a catalogue's total is known, the percentage measures channel normalization:
processed records divided by the known total, capped at 99 until the catalogue
and its source metadata have committed. Only then can the repository report 100.
This is a measurable processing stage, not an estimate of remaining wall time or
network download completion. Batch refresh across providers shows cumulative real
counts without inventing a combined percentage. An unknown total may therefore
show `250 Channels`; a measured stage may show `77% · 2110 Channels`.

The first Guide construction similarly reports real processed groups from the
local catalogue. EPG downloads and optional VOD synchronization do not hold the
foreground channel-loading screen open. Success transitions immediately; the
140 ms interpolation does not delay navigation to finish an animation. Failed
imports return to existing error/navigation handling and do not report 100 or
delete the previously saved catalogue. Launch read failures retain Retry/Close.

## Verification

The integrated test matrix renders all six themes through Guide, Settings,
player information, VOD, launch, measured import and unknown-total import:
42 native Android rendering captures. It checks grid colors, logo centering,
absence of a launch footer/progress indicator, and the single channel count line.
Remote key tests select and reload every persisted theme and verify the new
default for absent/unrecognized preferences.

Repository fixtures exercise M3U and Xtream imports with 803 real fixture records,
check incremental counts, and query the database inside the 100% callback to
confirm the catalogue is committed. A failed subsequent import must retain the
saved channels and never report 100. Existing tests cover EPG, source parsing,
Guide focus/navigation, density/orientation, startup restoration and playback.
Playback continuity testing changes themes and density during 50 transitions
while asserting the same video surface, player and media session.
An onboarding regression test also enters provider details, displays the single
import indicator, simulates failure and verifies the entered details and error
are retained without a leftover loading screen.

The initial shared-worker run encountered seven Compose-idling timeouts in the
navigation/startup groups. All seven passed unchanged in fresh test processes.
The final suite uses Gradle's `Test.forkEvery = 1` to isolate test classes; it does
not skip, relax or remove their assertions. The initial logs/results are retained
in the build verification folder alongside the isolated run.

Final host regression result: **199 passed, 0 failed, 0 errors, 1 skipped**
(200 tests total). The skipped test is the opt-in external EPG fixture check.
The final complete isolated run succeeded with unchanged production/test classes
already compiled by the preceding successful targeted run.

Test logs, rendering captures and the final APK are in `app/build/integrated/`.
The final test totals and APK identity are recorded in `verification.txt` there.

No physical Google TV is connected for this run. Decoder playback, real provider
latency, TV frame pacing, and the OS-controlled pre-Activity splash/transition
need device validation. Host Android tests cannot certify those properties. The
optional external EPG-network verification requires its separate fixture input.
No credentials, private playlist, build output or APK are added to source control.
