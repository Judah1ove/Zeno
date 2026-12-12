# Zeno Phase 2 — Guide and launcher refinements

Continues source checkpoint `599f28832767b4bcb5e2fd71820c17ce021299b9` (`zeno-phase2-consolidated-v1`). Package, version, signing configuration, existing source/EPG database schema, and approved theme palettes are retained.

## Completed implementation checklist

- Actual phone and TV launcher switching: four predeclared aliases target the same enabled singleTask MainActivity. Purple is the manifest default. Red maps to Black/Red; original blue/cyan to Glossy and Midnight; classic blue/silver to Retro and Light. Only one alias is enabled. Each has its own exact crescent icon and TV banner. Android 13+ changes are atomic; earlier Android enables the replacement before disabling the previous entry, with DONT_KILL_APP. Theme changes and cold start reconcile the selected alias. Legacy launchers receive native raster renders of the same vector at five densities; newer Android receives adaptive icons. No circles, borders or lettering were added.
- Guide Size: saved enum values and six slider labels retained, with actual sizes 100%, 97%, 94%, 91%, 88%, 85%. Settings remain at normal readable density. The Guide fills the viewport and retains its shared timeline/grid measurements. Resizing no longer restarts the EPG subscription. Queued navigation follows the logical channel identity when rows are reordered.
- Sort Channels: six persisted presentation orders in the expanded Channels sidebar. Stable ties retain playlist order. Empty viewing history deterministically falls back to playlist order. Recently/Most Watched use successful READY playback visits stored locally; buffering does not add another visit. Quality variants contribute to their shared Guide row. Sorting never rewrites provider rows, numbering, favourites, categories or source data.
- Settings Back: normal detail controls return to category focus; the next Back leaves Settings for the retained Guide. Embedded channel management and EPG controls defer normal Back to their parent. Direct and source-edit entry points clear extra Settings destinations and return to Settings Home. Dialog windows retain normal dismiss-first behavior.
- Existing collapsed sidebar folders, initial Channels focus, Settings-first order, removed floating gear/Done controls, three-source EPG limit and background updates retained.
- Normal startup shows only a fully lit theme crescent. Channel importing retains the stationary original wordmark, continuously clipped crescent and one measured percentage/channel-count line. No artificial delay or footer indicator.
- All six approved themes and the original logo geometry are retained.

## Verification

- Full regression: **216 checks; 215 passed, zero failures/errors, one optional external publisher XMLTV fixture skipped because no fixture was supplied.**
- Final affected checks after the channel-identity queue change: **35 passed, zero failures/errors/skips.** Includes remote sorting, all six sorts within a filtered category, exclusion of another category, stored history statistics, unchanged provider order/numbers, focus retention, Guide navigation/return, repeated remote input, six sizes, both artwork orientations, and the 50-transition shared player test.
- Android 34 PackageManager tests confirm the correct enabled alias, icon and TV banner for every theme, one phone entry and one TV entry, an enabled MainActivity target and a resolvable reopening intent. The legacy sequential switch path was exercised on the same host by selecting that code path; this does not claim an Android 28 device test.
- The real MainActivity restoration test switched to the red alias without replacing its player, then reopened through that alias and restored successful channel 205 without EPG. The fixture has no host decoder: this verifies session/restoration state, not decoded video.
- Native renders cover six themes across Guide, Settings, player, VOD, startup and import. Startup has no lettering/percentage/progress semantics. Import has one measured count/percentage line, with intermediate crescent and percentage updates synchronized. All 20 legacy raster assets match native renders of the original gradient vector.
- Every visible Settings category was checked for Detail -> Home -> exit on the next Back. Sidebar focus/collapse, source-removal dialog Back, responsive background EPG management and the enabled-source limit passed.

| Guide Size label | Actual size | Visible fixture channel rows |
|---|---|---|
| 100% | 100% | 8 |
| 90% | 97% | 8 |
| 80% | 94% | 9 |
| 70% | 91% | 9 |
| 60% | 88% | 10 |
| 50% | 85% | 10 |

The Guide stays full-screen; Settings controls retain their normal height. New live viewing history begins accumulating on successful playback in this update; previous visits are not invented or inferred from a saved channel id.

Local evidence: `app/build/refinements/full-regression.log`, `full-test-results/`, `final-guide-regression.log`, `final-guide-test-results/`, `density-metrics.txt`, and native PNG captures. Tests used existing local JDK/SDK/caches and one isolated worker per test class to avoid host clock leakage. No dependencies or signing settings were changed. No intermediate APK was assembled.

## Device limitations

No TV or phone was connected when checked with ADB. Package resolution, alias state/resources, UI layout/focus, data flow and playback-session ownership were verified locally. Real launcher cache timing, physical remote/frame pacing and hardware decoder output remain unverified.

Launchers control cached icons, banners and pinned favourites. Theme changes request the supported update without killing Zeno. Some launchers refresh later or after returning Home/restarting their launcher. A pinned entry retained from the earlier MainActivity launcher may need to be removed and Zeno re-added once. This does not require clearing application data, signing in again or installing a second app.

Android references: [activity aliases](https://developer.android.com/guide/topics/manifest/activity-alias-element), [component enabled states](https://developer.android.com/reference/android/content/pm/PackageManager#setComponentEnabledSettings(java.util.List)), and [Android alias parser, including banners](https://android.googlesource.com/platform/frameworks/base/+/41cf9d5d613e273de5e5aecd999fc41ac4d66b3b/core/java/com/android/internal/pm/pkg/component/ParsedActivityUtils.java).

## Delivery

- APK: `app/build/refinements/Zeno-Phase2-refinements-debug.apk` (32,563,191 bytes).
- SHA256: `F82AA12529B129CD112C273A0E8574F60E1FF67C0E8712D9E65281366AE17788`.
- Identity: `app.opentv.debug`, version `0.11.8`, code `20`; unchanged.
- Verified signing certificate SHA256: `0a32635c4991269f655252969d35c6f32ec6d58f5ef2de278a3fb65bce39d998`; identical to the previous consolidated APK.
- One final `assembleDebug` invocation succeeded. The packaged Guide class matches the final tested class. Packaged DEX and manifest checks confirm the new sorting/launcher code, all six theme presets and four launcher aliases. Verification metadata is in `app/build/refinements/verification.txt`.
- Source checkpoint: `zeno-phase2-refinements-v1`. All work remains local; nothing was pushed. The original `zeno-foundation-v1` checkpoint remains unchanged.
