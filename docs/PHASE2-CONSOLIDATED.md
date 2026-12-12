# Zeno — consolidated Phase 2 update

Continues local checkpoint `zeno-phase2-integrated-v1` in the same application.
The package, version, signing configuration, playback controller, source storage
and existing theme layout definitions remain in place. One final integrated APK
is built after verification; test compilation does not produce delivery APKs.

## Requested implementation

- Display & Playback uses one six-position slider: 100, 90, 80, 70, 60, 50 percent
  from left to right. D-pad changes save and apply immediately; Reset restores
  100. Guide/sidebar use the existing layout-density mechanism. Settings restore
  device density so their text and controls stay readable at every Guide scale.
  Existing saved 100/80/50 choices survive. The former 65% `COMPACT` preference
  now maps to 70%, its nearest supported ten-percent step; an unknown choice
  continues to fall back to 100%.
  Rapid D-pad repeats read current saved state rather than a stale frame value.
  The scale control keeps left-to-right placement even in a right-to-left locale.
- Guide sidebar starts with Settings, Channels, Library & Tools. Both folders
  start collapsed on each opening; Channels receives initial focus and one Up
  reaches Settings. Channel filters and provider selection remain under Channels.
  Existing Search/Refresh/VOD/Recordings/TV Guide destinations are under Tools.
  Closing the popup restores the previous Guide leaf and time anchor. Held Back
  opens it on key release, avoiding a key-up immediately dismissing the popup.
  The popup explicitly restores the selected Guide density because Android popup
  windows otherwise install their own device density.
- The floating Settings gear and its drawing code are removed. The video preview
  and Guide layout remain intact. Settings opens through the sidebar and uses
  the existing retained-playback path.
- Navigation-only Done buttons are removed from Settings and channel management.
  Back keeps its existing navigation behavior. Recording's real Save operation
  remains available, as do Apply/Confirm and other meaningful actions.
- TV Guide Settings is labeled TV Guide/EPG. Source management remains enabled
  during background updates; only conflicting update/retry requests are disabled.
  The existing application-owned WorkManager job, unique-work deduplication,
  persisted status, matching statistics, priorities and cache handling remain.
- At most three EPG sources can be enabled. An atomic database update enforces
  this even for concurrent requests. The screen displays the enabled count and
  explains a blocked fourth enable. Additional custom sources are saved disabled
  with an explanation. On upgrade, an installation with more than three enabled
  feeds retains the three highest-priority feeds, disables the excess with a
  visible explanation, and preserves every source and its cached listings.
- Source deletion/URL edits and cache writes share only short critical sections;
  network downloads never hold that management lock. Data arriving from an old
  URL is rejected after the source is edited or removed. Other sources remain
  manageable, and cached listings survive failed downloads. Newly changed URLs
  can be retried after the current unique update finishes.
  The URL editor retains its fields/actions in an explicitly bounded native
  dialog; this resolves a layout-settling failure exposed by the UI tests.
- M3U accounting includes accepted, duplicate, unlabelled and unfinished entries.
  While streaming with an unknown total, only observed channel counts are shown.
  Once the total is known, processing uses all entries, including skips. Xtream
  reports processed raw array entries, including records rejected by its existing
  parser. `2000/4000` processed entries produces 50%; 100 is reserved for successful
  catalogue commit. No artificial delay, invented total or hardcoded sample values
  are used. The small percentage follows the same finite animation as the crescent.
  Duplicate Xtream stream IDs count once as channels, retain the same last-record-
  wins stored values, and still count toward processed entries.
- Launch stays logo-only and fully illuminated. Channel import shows one small
  progress/count line, with no duplicate bars or bottom indicators.
- Four shared logo gradients serve the six themes: purple/lavender (default), red,
  original blue/cyan (Midnight and Glossy), classic blue/silver (Retro and Light).
  Every in-app crescent uses the exact existing path. Original blue/cyan color
  stops retain their original 0/0.6/1 positions. The wordmark is unchanged.
  The original launcher vector and TV banner are recolored purple; no launcher
  aliases or dynamic icon switching are introduced, avoiding launcher-cache and
  installation compatibility problems. No mockup or generated bitmap is used.

## Verification and delivery

Focused tests cover all six slider values, persistence/reset, unchanged Settings
control height, sidebar focus/expansion/reset across six scales/themes, gear
absence, source controls during update, a blocked fourth source, concurrent enable
requests, legacy-limit migration without data loss, and edits during a blocked
download. Import tests cover invalid/skipped records, proportional progress,
database commit before 100, failure recovery and animated percentage alignment.
Existing Guide navigation/return tests now exercise Settings through the sidebar.
The complete regression suite also checks themes, density/orientation, matching,
source parsing, startup restoration and retained playback/session behavior.

Build/test logs, screenshots, the final APK identity/hash and final test totals
are recorded under `app/build/consolidated/`. The earlier reports are historical;
this file describes the consolidated changes.

Final regression: **207 passed, 0 failed, 0 errors, 1 skipped** (208 total).
The skipped check is the opt-in external EPG fixture test. Each test class runs
in an isolated host process, retaining the complete assertions. Native captures
cover all six themes, all six density values, both poster orientations, collapsed
sidebar placement/focus and the bounded source editor. The playback continuity
fixture keeps one player/view/media item through 50 transitions; it does not
claim host decoder playback.

Physical Google TV decoder playback, provider latency, frame pacing and launcher
cache refresh require device validation. Android's OS-controlled pre-Activity
splash and launcher selection highlight are separate from the in-app logo and
are not replaced with a timed screen or an imitation circular logo outline.
  Some launchers may retain an old cached icon until the launcher refreshes or the
  device restarts; no launcher data or app identity is cleared to force a refresh.
