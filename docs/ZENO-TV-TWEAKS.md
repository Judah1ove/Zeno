# Zeno TV Tweaks

These changes extend the existing Android TV app. Package names, provider protocols, playlists, recordings and stored user data remain in the existing project.

## Remote Controls

- A short OK on a programme opens fullscreen playback; held OK opens the existing programme actions.
- Left/Right browse programme times. Left at the first programme opens categories directly; channel identities are display-only.
- Up from the first programme row reaches the small Settings gear. Right reaches the preview; Down returns to the guide.
- Returning from Settings restores programme focus. Returning from fullscreen restores the actual playing channel, including a selected quality variant. If that channel is outside the active filter, the guide widens the filter.
- Fullscreen short OK shows the information bar; held OK shows expanded options. Back dismisses one layer at a time, then returns to the guide from clean fullscreen.
- The guide footer and More Options hints are absent. Existing row dimensions and horizontal programme browsing are retained.

The live player is owned by an activity ViewModel, allowing guide/fullscreen surface handoff without replacing the active media item. Focus changes never tune a stream. Only an explicit Watch/OK selection starts playback, including the first tune. Browsing retains the selected channel and fullscreen audio; an actual preview-sound preference change still applies. Leaving the guide suspends network loading and resumes the retained media item on return. Changing Live Pause rebuilds the configuration at the next intentional tune. Saved captions remain supported.

## Native Text Entry

All active text-entry screens use standard editable Compose fields and the installed Android input method. On TV, focus a field and press OK to show the device keyboard. Direct hardware typing is supported. Done/Search hides the keyboard and keeps field focus; Back dismisses editing before leaving the screen. Outside editing, the D-pad navigates controls; Tab and Shift+Tab move between them. Input validation and masked credentials are retained. No fixed Zeno keyboard is opened.

## TMDB Artwork

Open Settings → TMDB Integration. Enter your own API key or read access token using the TV keyboard, save it, then use Test Connection. No credential is bundled.

Visible guide programmes and VOD poster cards request artwork in the background. The guide also prefetches at most two nearby programmes. Matching corroborates IDs with exact normalized titles, release years and media type. Ambiguous results keep provider artwork. XMLTV season/episode metadata helps identify series; an episode's broadcast year is not treated as the series premiere year. News, sports and weather retain provider artwork rather than receiving speculative film posters.

Portrait artwork uses a 2:3 frame and Fit scaling. Verified TMDB portraits take precedence, with provider portraits and landscape fallbacks when needed. Matching is serialized and rate limited, with bounded queued requests, temporary-error backoff and persistent hit/miss caching. Images use a separate 16 MB memory and 64 MB disk cache. Clear Artwork Cache removes this feature's cache.

New credentials are encrypted with an AndroidKeyStore key in private preferences. Existing plaintext TMDB settings migrate when secure storage is available; failed writes preserve the existing value. Credential preferences and the legacy settings preferences are excluded from Android backup/device transfer, so settings stay on the device during normal APK updates but are not restored through Android backup. There is no guarantee of secrecy from someone controlling the device.

About includes the approved TMDB logo, required attribution and API terms. This product uses the TMDB API but is not endorsed or certified by TMDB.

## Deferred Work

Smart Logo Manager is deferred at the user's request. Existing provider logos are preserved; unfinished logo-management changes are not included.

## EPG

Smart EPG Sync remains in Settings → TV Guide. Valid sources update independently, failed sources retain previously valid data, and manual guide assignments are preserved. Plain M3U playlists use their declared XMLTV URLs; Zeno does not assume an arbitrary playlist server has an xmltv.php endpoint. Sources returning HTTP 404 must be corrected or replaced through the guide-source URL controls. Artwork failures never block EPG import or display.

Schema 11 → 12 adds programme production years through an additive migration. Destructive migration fallback is disabled.

## Reproducing Checks

Use the project's JDK 17/Android SDK configuration and run `gradlew.bat :app:testDebugUnitTest :app:assembleDebug`. Optional network tests read `ZENO_LIVE_EPG_URL` and `ZENO_LIVE_LOGOS=1`; native Compose captures use an existing directory specified by `ZENO_SCREENSHOT_DIR`.

The accompanying release report distinguishes real public network checks, mock TMDB responses, native Robolectric rendering and unverified physical-TV behavior. Native test captures contain metadata fixtures and are not evidence that a private IPTV account or hardware decoder was tested.
