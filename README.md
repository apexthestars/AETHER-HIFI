# AETHER Hi-Fi: Phase 1 (Foundation)

Designed for those who truly listen.

## Status

| Item | State |
|---|---|
| Gradle build (`:app:assembleDebug`) | **Passed** on the author's Termux setup, no Kotlin warnings in the filtered log |
| Unit tests (`testDebugUnitTest`) | **Passed** (`core:common`, `core:datastore`) |
| Instrumented tests (`core:design-system`) | Written, **not run** |
| On-device check | Infinix X676C, Android 12 (API 31): onboarding, navigation, Settings persistence across restarts, Room event log all observed working |
| Not yet observed | Sample-rate mode change, Clear log, Replay introduction, Discover screen, rotation, tablets |

## Open and build

1. Open the folder in a current stable Android Studio (JDK 17 or newer). It reads `gradle/wrapper/gradle-wrapper.properties` (Gradle 8.13).
2. For `./gradlew`, run `gradle wrapper --gradle-version 8.13` once (the wrapper JAR is binary and is not included).
3. `./gradlew :app:assembleDebug`
4. `./gradlew testDebugUnitTest`
5. `./gradlew :core:design-system:connectedDebugAndroidTest` (needs a device or emulator)

## Modules

```
app                   Application, MainActivity, startup gate, navigation, Home and planned screens
core:common           Domain types and interfaces (FeatureStatus, Provenance, routing prefs, SettingsRepository, EventLog, DeviceCapabilityReader)
core:design-system    Theme, icons, components, nav bar, PlannedScreen
core:database         Room: app_events table, RoomEventLog
core:datastore        DataStore Preferences: SettingsRepository implementation
feature:onboarding    Three-page introduction
feature:settings      Output preferences, event log, replay introduction, privacy, about
feature:library      Library screen: folder picker, search, quality filters, track detail
audio:playback        Media3 playback service (ExoPlayer + MediaSession), controller bridge, artwork loader, telemetry
feature:player       Now Playing (standard and audiophile views, queue, dynamic backdrop), mini player
library:local-library SAF folder scan, header parsers (FLAC/WAV/AIFF), MediaExtractor fallback, Room tracks table
```

Modules for audio, streaming, library and diagnostics are deliberately not created yet. Each is added in the phase that gives it code.

## What is real in Phase 1

- Home "This device" values come from `PackageManager`, `Build` and `AudioManager.getProperty`. They describe Android's mixer, not a DAC.
- Settings values (route priority, sample rate mode, onboarding flag) persist in DataStore. They are labelled *Partially implemented* because nothing consumes them until Phase 4.
- The event log is a real Room table. The app writes events when it starts, finishes onboarding, and when you change settings.
- Library, Player, Audio Lab, DAC Center, Discover and Profile are **planned screens**. They show status, phase, intended behaviour and known limits. They contain no fake data and no dead buttons.

## Phase 2a (local library): built and observed on device

| Item | State |
|---|---|
| Build (`assembleDebug`) | Passed (app installed and running) |
| Unit tests (27 new: parsers 13, quality 6, formatting 8) | Result not reported yet |
| On-device (Infinix X676C, Android 12) | 57 FLAC files scanned, 0 unreadable. Detail for one 44.1 kHz / 24-bit file: 1492 kbps average, 3:16, 34.9 MB. Size / duration gives about 1493 kbps, which agrees. |
| Not yet observed | Scan time, MP3/AAC/M4A files (the test library was all FLAC), search, Scan again, folder removal |

How it works:
- Folders are chosen with the system folder picker (Storage Access Framework). No storage permission is requested. Access is kept with a persistable read grant.
- FLAC, WAV and AIFF: sample rate, bit depth, channels and length are parsed from the file's own header. Source is shown as "File header".
- MP3, AAC, M4A, OGG, Opus and ALAC: format comes from Android's MediaExtractor. Bit depth is left empty (Not available), never guessed.
- Tags (title, artist, album, genre, year, track number) come from MediaMetadataRetriever.
- Class rule: Hi-Res = lossless AND (more than 16-bit OR above 48 kHz). Lossy is always Standard, whatever the bitrate. Unknown values never promote a file.
- Rescans skip files whose size and modified time are unchanged, and remove entries for files that disappeared.

Known limits of 2a:
- No playback yet (Phase 2b).
- The scan runs while the app is open; closing the app mid-scan cancels it and the next scan resumes.
- DSD (DSF/DFF) and AIFC are not read. Cue sheets are ignored.
- "Hi-Res" is decided from the format in the header. A header that says 24-bit does not prove the music actually uses 24 bits (a 16-bit master can be stored in 24-bit). Checking real bit usage belongs to the Audio Lab phase.
- Genre/artist browsing screens come later; for now the list is searchable and filterable by quality.

## Phase 2b (playback): built and observed on device

| Item | State |
|---|---|
| Build + unit tests (17 new) | Passed (BUILD SUCCESSFUL with `testDebugUnitTest`) |
| On-device (Infinix X676C, Android 12) | Playback, Now Playing, dynamic backdrop and Audiophile view observed working. A 96 kHz / 24-bit FLAC reported decoder `c2.android.flac.decoder`, output 96 kHz, PCM 16-bit, mixer 48000 Hz, 0 underruns, and the check said "Output format changed" |
| Not yet observed | Notification and lock-screen controls, headphone unplug, closing the app while playing, event log entries from playback |
| Media3 | 1.10.1 |

What it does:
- Tap a track in Library to play it. The queue is a window of up to 50 tracks before and 250 after the tapped one (long lists would not fit in one transfer to the service).
- `PlaybackService` owns ExoPlayer and a MediaSession, which gives the notification, lock-screen and Bluetooth controls. The Media3 `Player` interface is where a native engine can replace ExoPlayer in Phase 4.
- Now Playing has a Standard view and an Audiophile view. The background is a dark tint taken from the cover with Palette; lightness is clamped (14% to 24%) so text stays readable, and greys stay grey.
- Audiophile view shows source values (from the file), the decoder name, the output sample rate / format / channels reported by the AudioTrack that ExoPlayer opened, the system mixer rate, and a buffer underrun count. All come from player callbacks; nothing is estimated.
- Bit-perfect check: never "verified" on this path. It reports "Resampling detected" or "Output format changed" when the output differs from the file, otherwise "not verified" with the reason.
- Queue dialog: jump to a track, remove a track. "Add to queue" is in the track detail dialog.
- Events (now playing, output opened, underruns) are written to the app event log.

Known limits of 2b:
- Notification artwork exists only for the current and next two tracks, and only for embedded artwork. Folder images (cover.jpg) are not read.
- Default ExoPlayer settings. Many devices decode 24-bit FLAC to 16-bit PCM, and the Audiophile view will show that if it happens. Fixing it (float output or a native engine) belongs to Phase 4.
- Gapless playback is not verified.
- No ReplayGain, no DSP, no sleep timer, no saved queue across process death.
- On Android 13+ the notification permission is asked once when playback first starts (this path cannot be tested on an Android 12 phone).

## Phase 2c (browse, favorites, playlists): built and observed on device

| Item | State |
|---|---|
| Build + unit tests (62 total) | Passed |
| On-device | Albums tab (sorted, quality chips), creating a playlist, adding 3 tracks, playing it, empty playlist state, delete button and the mini player were observed |
| Not yet observed | Artists and Genres tabs, Favorites, Recently/Most played, restart persistence, playlist deletion |

What it adds:
- Library tabs: Tracks, Albums, Artists, Genres, Playlists. Search applies to Tracks, Albums, Artists and Genres.
- Albums are keyed by album title plus album artist (track artist when there is no album artist). Artists use the same name. A genre tag with several genres separated by `;` files the track under each.
- Detail pages for an album, artist, genre or playlist, each with Play and Shuffle.
- Favorites, Recently played and Most played appear at the top of the Playlists tab. User playlists can be created, filled, emptied and deleted.
- Track options (the info button on a row): add to queue, favorite, add to playlist, remove from this playlist, plus the technical details.
- A heart on Now Playing toggles the favorite for the current track.
- Plays are counted when a track starts (a repeat counts again). There is no minimum listening time yet.

Where the data lives: favorites, playlists and play counts are in their own database (`user.db`), separate from the scan database (`library.db`). Rescanning never touches them. Tracks are referenced by file URI, so moving a file out of a scanned folder drops it from playlists until it returns.

Known limits of 2c:
- No playlist rename or reordering yet. No export/import.
- Artist detail is one flat list (sorted by album), not a page of albums.
- The queue is still limited to a window of 50 before and 250 after the tapped track.

## Phase 2d (polish from device feedback): written, NOT yet built or tested

Requested after trying 2c on the phone:
- Library tabs are swipeable pages (Tracks, Albums, Artists, Genres, Playlists), and the pill row follows the page.
- Covers in every list row (tracks, albums, artists, genres) and a larger cover on each detail page. Covers are read from artwork embedded in the file, cached on disk under the app cache, and shared by all tracks of one album. Files without embedded artwork show the brand motif, not a made-up image.
- Adding to a playlist from Now Playing (playlist button next to the heart). The option in the track dialog stays.
- "1 track" instead of "1 tracks".
- Song position: see "UI revision" below.

## UI revision (items 1 to 8 from the user): built; the user reports the app works well

1. **Seek bar.** A straight, thin, plain track (gold for played, hairline for unplayed). The position is a sharp four-point star with long thin tips, followed by a trail of five smaller stars that shrink and fade, then vanish. No wave. Tap or drag to seek.
2. **Shuffle.** Shuffle now reorders the queue itself: the current track first, every other track once in random order. The queue list therefore shows the real play order. Turning shuffle off restores the original order around the track that is playing. ExoPlayer's own shuffle is kept off. Cause of the old behaviour: ExoPlayer shuffles with one fixed permutation and the track you start can sit in the middle of it, so tracks before it only play after the queue wraps round (Repeat all).
3. **Bottom bar.** Home, Library, Audio Lab, DAC Center. The player is no longer a tab; the mini player opens it, and a down arrow or the back button leaves it.
4. **Mini player** shows the cover of the current track on the left.
5. **Playlist covers.** "Choose cover" on a playlist page copies a picked image into app storage (scaled to 768 px, the original is untouched). Without one, the cover of the first track is used. Deleting a playlist deletes its cover.
6. **Library tabs** are plain text (Albums, Artists, Playlists, Tracks, Genres), bold and bright when active, and swipeable.
7. **Albums, Artists, Genres, Playlists** are two-column grids of square cards (cover, name, track count). Only Tracks is a list. Playlists also holds Favorites, Recently played and Most played, plus a "New playlist" card.
8. **Player.** The Standard/Audiophile buttons are gone. The quality and format line is a button with a small arrow. Tapping it shrinks the cover and shows, in order: a new **Audio output** card (Audio source, AETHER engine, EQ and DSP, Signal output), then the existing Source, Decoder and output, and Bit-perfect check cards. Back closes the details first.

Limits and decisions:
- The EQ and DSP stage says "Not implemented yet" rather than "Disabled", because there is no DSP to disable.
- No "Composers" tab: composer tags are not read yet.
- Repeat all replays the same order; it does not reshuffle on each pass.
- Library opens on the Albums page.

## Phase 2e (easy backlog items): written, NOT yet built or tested

| Item | What it does |
|---|---|
| Smart lists | In Playlists, next to Favorites, Recently played and Most played: **Newest files** (by the file's modified date, not by when AETHER first saw it), **Hi-Res** and **24-bit and above** (bit depth read from the header). They are rules over data we already have and update by themselves. |
| Browse by folder | New **Folders** tab: one card per directory, with the cover of its first track. The folder comes from the file's document location. |
| More filters | On Tracks, a **Filters** button opens format, sample rate and bit depth. Only values that exist in the library are offered, and they combine with the quality pills and the search. Unknown values never match a specific filter. |
| Sleep timer | Timer icon on the player: 15, 30, 45 or 60 minutes, or end of the current track. The volume fades out over about 6 seconds, then playback pauses and the volume returns to normal. It lives in the app process, so it stops if Android kills the app. |
| Open source licenses | Settings, About: lists the components that ship in the app with their licenses. |

No database change was needed. Files removed in this release: none.

Not in this release (next): backup and restore of playlists and settings, lyrics, listening statistics.

Test count: 79 JVM unit tests (3 instrumented tests are separate).

## Phase 3a: DAC Center reads the real USB descriptors (written, NOT yet built on a device)

| Item | What it does |
|---|---|
| USB audio detection | New module `audio:usb` lists USB devices that have an Audio Class interface and follows plug and unplug. |
| Permission | "Allow USB access" shows Android's own dialog. Until it is granted nothing beyond the name and ID is read. |
| Descriptor reading | With permission, AETHER reads the device's raw descriptors and shows UAC version, playback formats (bit depth, slot size, channels), sample rates, and clocking mode (async / adaptive / sync). For UAC 2.0 the rates are requested from the device's clock source with a control request. |
| What Android exposes | Separately lists the USB outputs Android's audio system offers (rates, channels, encodings). This is what apps can use today. |

Limits and decisions:
- Read only. AETHER does not claim the interface and sends no audio, so playback is unchanged. Direct USB output is a later phase.
- Values are what the device advertises, not what is playing. Nothing here says "bit-perfect".
- DAC chipset always reads "Not available": the USB Audio descriptors do not contain it and it is never guessed.
- If a DAC does not follow the USB Audio Class it is not listed.
- The descriptor parser is covered by 7 JVM tests built from synthetic UAC 1.0 and 2.0 descriptors (also run once outside Gradle with a stub JUnit). Reading a real device is untested until it runs on the phone.

## Phase 3b-1: UAC 2.0 sample rates and exclusive-access test (written, NOT yet built)

Device test of 3a (Infinix X676C, Android 12): KZ Acoustics M2 (UAC 1.0) reported 44.1/48/88.2/96 kHz, 16 and 24-bit. KT02H20 (UAC 2.0) reported formats but no rates: the GET RANGE request to its clock source returned nothing.

Likely cause (not proven): the Android USB audio driver holds the control interface and usbfs refuses class requests to an interface another driver owns. Changes:
- The control interface is claimed for the duration of the request, then handed back. One full-size read first, then the 2-byte header fallback.
- The answer is cached per DAC until it is unplugged, so playback is not interrupted on every screen entry.
- The card shows a "Rate query trace" with each step and its result, so a failure is visible instead of silent.
- New button **Test exclusive access**: claims the best playback interface (detaching Android's driver), selects that format, releases it. Reports each step. No audio is sent; playback to that DAC pauses for about a second. This is the check that direct output is possible at all on the phone.

Test count: 8 parser tests in `UsbAudioTest` (87 expected in total).

## Phase 3b-0: native build smoke test (written, NOT yet built on the phone)

Device result for 3b-1: JM12 rates read (up to 384 kHz); the exclusive-access test passed on JM12 and KZ M2. Toolchain on the phone: NDK r29, cmake 4.5.1 and ninja from Termux.

New module `audio:usbdirect` with one tiny C++ library and a Kotlin wrapper. It proves Gradle, CMake, the NDK, JNI and `System.loadLibrary` work together, and nothing more. No USB code and no audio code yet.

| Piece | Where |
|---|---|
| NDK version and ABI | `audio/usbdirect/build.gradle.kts`: `ndkVersion = "29.0.14206865"`, only `arm64-v8a` |
| CMake location | `cmake.dir=<folder with bin/cmake and bin/ninja>` in `local.properties` (Termux: `/data/data/com.termux/files/usr`). No `cmake { version }` in Gradle on purpose |
| Native code | `audio/usbdirect/src/main/cpp/` (`CMakeLists.txt`, `aether_native.cpp`) |
| Kotlin side | `NativeProbe.selfTest()`; loading never throws, a failure becomes the text "Not loaded: ..." |
| Where you see it | DAC Center, panel **Native engine**: Loaded / Not loaded plus what the library reports (ABI, C++ standard, clang version) |
| Pre-flight | `bash tools/check-native.sh` checks `local.properties`, cmake, ninja, the NDK, whether its clang runs on the device, and builds the test library once with plain CMake |

Checked outside the phone: the same C++ and Kotlin wrapper were built for Linux x86_64 and called through JNI (result 42, info string returned; the failure path when the library is missing also tested), and `CMakeLists.txt` configured and built with CMake 4.5.1. Not checked: the NDK toolchain itself and the Android packaging, which only your phone can do.

## Phase 3b-2: direct USB test tone (written, NOT yet run on a DAC)

Device result for 3b-0: native toolchain works (Native engine: Loaded, arm64-v8a, API 26, clang 21.0.0), 87 JVM tests built.

The smallest possible direct output: a quiet 440 Hz sine, 16-bit stereo, sent from native code straight to the DAC with usbfs isochronous transfers, bypassing Android's mixer. It tests the transport only. It is not a player.

| Step | What happens |
|---|---|
| Format | `selectToneFormat`: 16-bit stereo, 48 kHz if the DAC lists it, else 44.1 kHz. If the rate list could not be read (UAC 2.0) it tries 48 kHz and says so |
| Take the DAC | Claim the streaming interface (detaching Android's driver), select the playback setting |
| Set the rate | UAC 2.0: SET_CUR on the clock source, then GET_CUR to check what the DAC reports. UAC 1.0: SET_CUR on the endpoint, then GET_CUR. A mismatch stops the test |
| Send | Native thread: 8 queued transfers of 8 ms each, refilled as they complete. Packet size from the real bus speed (read from the kernel, with a stated fallback) and the endpoint's bInterval. 44.1 kHz uses an exact 44/45 samples pattern |
| Safety | Dialog first (earphones out, pause music). Levels -50 or -36 dBFS only (never above -20). 150 ms fade in, 120 ms fade out. Stops by itself after 10 s, on Stop, and if the DAC is unplugged |
| Give back | Back to the zero-bandwidth setting, release interfaces (Android re-attaches its driver) |
| Report | The card lists every step with its result and live counters: transfers, packet errors, late refills, submit failures, bus speed |

Known limits of this step:
- Asynchronous DACs (the KZ M2 lists itself as asynchronous) normally want feedback from the host about their real clock rate. This test sends at the nominal rate and ignores feedback, which is fine for 10 s and not for music. Feedback handling is the next job before any real playback.
- Only 16-bit stereo. The packer already supports 24 and 32-bit slots (tested), but they are not wired up yet.
- While the tone runs, the phone's volume keys do not apply and other audio to that DAC stops.
- usbfs details (bus speed, URB scheduling) are standard Linux, but this is the first time they run on this phone. A failed step is reported in plain text, not hidden.

Checks done outside the phone: 12 JVM parser and format tests (91 expected in total with the earlier ones), pure C++ tests (`bash tools/run-native-tests.sh`: timing, 44.1 kHz exactness, sample packing for 16/24/32-bit, tone level and fade), the C++ sender compiled with warnings on, and the Kotlin repository type-checked against stub Android classes. Not checked: anything that needs the real USB device.

## Hearing-safety fix: the DAC's volume is set to a safe level before any sound (written, NOT yet run on a DAC)

Device result for 3b-4a: queue, seek, pause and verdicts fine. One problem, and a serious one: the DAC's volume was not remembered and came back at full level every time the DAC was plugged in again (the slider itself worked).

| Request | What now happens |
|---|---|
| 1. Remember the level per DAC | Each time the listener moves the slider and the DAC confirms the new level by reading it back, it is saved under the DAC's vendor and product ID, plus its serial number when it reports one (two identical dongles do not share a level) |
| 2. Set it BEFORE the first packet, confirm, or do not play | After the DAC is taken from Android and its playback setting is selected, and before any audio transfer is queued, AETHER writes the start level and reads it back from every channel it wrote to. Up to 3 tries. If the read-back does not match (or a channel does not answer, or the volume range cannot be read, or the control interface cannot be claimed), the session is refused with the reason, the DAC is handed back, and no audio is sent. The same applies to the tone test |
| 3. No saved level: start low | Nothing saved for this DAC: 45 dB below the DAC's maximum, never the maximum |
| 4. Cap the start | A new session starts at the saved level but never above 30 dB below the DAC's maximum. A saved level above that is not restored: the session starts at the limit, says so, and only the slider goes higher (and the slider marks anything above the limit). A session that is only being re-opened for the next file (a different sample rate) keeps the level the listener had chosen |
| 5. Strong warning without a usable control | A DAC with no volume control AETHER can reach, or a read-only one, shows a red warning on its card, in the dialog before playback (the button then reads "I understand: choose FLAC files anyway"), and for as long as the session runs. A DAC whose volume range is under 30 dB wide is warned that even its lowest level may be loud |
| 6. Log | The event log records every start level (safety, level in dB, why, and "confirmed by read-back" or "NOT confirmed"), and every level the listener sets ("confirmed and saved" or "NOT confirmed, not saved") |

Honest limits: a DAC with no volume control cannot be made safe from here (warning only, and the listener must confirm in the dialog); the start numbers (30 and 45 dB) are fixed and conservative, not tuned to a particular DAC or earphone; only direct sessions are covered, not the phone's normal playback through the Android path; the level is set when a session starts, not the moment a DAC is plugged in. The levels the DAC reports can only be trusted as far as the DAC answers truthfully.

Checked outside the phone: rules for the start level (never the maximum for any saved value tried, ceiling, restore, carry-over, shallow range), read-back confirmation (a silent channel or a level not taken counts as unconfirmed), per-DAC keys, and the warning for DACs without usable volume: 6 new JVM tests (38 in `UsbAudioTest`, 119 expected in total); the Kotlin repository type-checked against stub Android classes. Not checked: any real DAC, including whether each one honours volume writes and reports them back.

## Phase 3b-4a: pause, seek, gapless queue, DAC volume (written, NOT yet run on a DAC)

Device result for 3b-3 fix1: FLAC 24/96 (3:27) played to the end on KZ M2 (asynchronous, no feedback endpoint found, rate not confirmed) and JM12 (adaptive, 96 kHz confirmed): MD5 matched, 4874 of 4874 blocks matched, 0 errors, "Bit-perfect to the USB port (verified)". Suggestion applied: when the DAC clock is "not checked" the headline now says "(verified; DAC clock not confirmed)".

This step is the engine and a test bench in the DAC Center. Wiring it into the Player (foreground service, notification, audio focus, automatic fallback to the Android path) is the next step, on purpose: building a service on an engine that has not run on the phone yet would hide where problems come from.

| Feature | How it works |
|---|---|
| Pause / resume | The stream keeps running with silence, so the DAC's clock stays steady; no audio is consumed while paused, so resume continues exactly where it stopped. 12 ms fades in and out |
| Seek | Fades to silence, the decoder jumps to the start of the 4096-frame block at or before the target, the buffer is flushed, then fades back in. Accurate to about 0.1 s. A seek made while the buffer is full used to hang; fixed (see below) |
| Gapless | The next file is opened, decoded ahead and queued while the current one plays. When the current one ends, the next supplies the rest of the very same USB packet: no silence between tracks, sample for sample (tested against `flac -d` output). Needs the same rate and channels, and a file no deeper than the open DAC slot |
| Different format next | `planTransition` says Gapless, Reconfigure (the DAC is set up again, short gap, said on screen) or Refused (with the reason, the track is skipped) |
| Skip next / previous | The target is queued with an 8 ms fade-in and the current track fades out over 40 ms. Previous restarts the track when more than 3 s in |
| Per-track verdicts | Each track is judged on its own statistics; tap a track in the list for its full check. Tracks the DAC cannot carry unchanged show why |
| Fades and the check | Fades are applied AFTER the bytes are hashed, so the byte check still compares the decoder's samples. The verdict shows a "Fades at pause, seek, skip and stop: N ms" line (by design) so nothing is hidden |
| Seek and verification | A seek makes a whole-file MD5 impossible ("skipped"). If the file was checked earlier, the blocks decoded after the seek are compared with the same blocks of that check, so the verdict can still reach Verified |
| DAC volume | The Feature Unit behind the stream's terminal is read from the descriptor (UAC 1.0 and 2.0). During a session: volume range and current level, a slider, mute if the DAC has it. Read-only controls are shown as read-only. Never changed by AETHER on its own. It is the DAC's level after the USB data, so the check stays about the data sent |

What the tests found: a seek requested while the decoder was waiting for buffer space made both sides wait for each other (the decoder waited on a stale request number while the USB side had parked). It showed up as a test that failed about half the time; fixed by comparing with the current request number. A later AddressSanitizer run also found a buffer overrun in the test itself.

Checked outside the phone: native tests for pause and resume (exact continuation), seek (aligned blocks, hashes compared with a checked decode, back to 0, past the end), gapless (two files back to back are byte-identical to the two decodes joined), skip with fade, all passing 30 runs in a row plus AddressSanitizer, UndefinedBehaviorSanitizer and ThreadSanitizer runs (`SANITIZE=address,undefined bash tools/run-native-tests.sh`); 32 JVM tests in `UsbAudioTest` (113 expected in total) covering Feature Unit parsing for UAC 1.0 and 2.0, volume ranges, transitions and the verdict rules; the real native library through JNI; the Kotlin repository type-checked against stub Android classes. Not checked: everything that needs a real DAC, including whether each DAC's volume requests work.

## Phase 3b-3 fixes after the first device test (written, NOT yet run on a DAC)

Device result: JM12 played 24/96 for 2:32 with 3561 of 3561 blocks matching and clock confirmed. KZ M2 stopped with "The DAC disappeared" at 2:29 (3496 of 3496 blocks matched before that); a later start failed with "Selecting the playback setting failed" and recovered only after unplugging.

What the data does and does not say: Android logged a detach 23 s after the "disappeared" event, so the event was probably not a physical unplug. Nothing in the log says which USB error ended the stream, which is why the first change is to record it. One unproven suspect: the KZ M2 reports itself as asynchronous, and if it has no feedback endpoint the host cannot follow its clock, so a long track would drift until its buffer over- or underflows; 2:29 at 96 kHz is about what a 100 ppm clock difference would do to a small buffer. The card now shows whether a feedback endpoint exists.

| Request | Change |
|---|---|
| 1. Exact error at "disappeared" | The native stream records the FIRST cause: where it was seen (collecting transfers, sending one, polling, a transfer's own status), the errno, the time since start, and it asks the kernel whether the device is still attached. That separates a real removal (kernel_removed: ENODEV, or the kernel saying the device is gone), an endpoint shut down on a device that is still attached (shutdown_attached: ESHUTDOWN), a connection the app closed itself (descriptor_closed: EBADF) and other errors. It also counts every packet and transfer status code (for example "EPROTO x12") and the last submit and reap errno. All of it goes into the stats, the log, and the card |
| 2. Retry after handing back | Before taking the DAC again, wait until 1.5 s after the last hand-back. If selecting the playback setting is refused: retry after 0.2 s, retry after 0.5 s, give the interface back and claim it again, and as the last step reset the DAC's USB port (what unplugging does; kernel USBDEVFS_RESET). Each step is written on the card |
| 3. Same label everywhere | One verdict object feeds both the card and the log. The log line is the card's headline plus "failed: ..." and "not checked: ...". A stream that ended on its own is "Interrupted" (with the kernel's reason and the failed check named) instead of "Not bit-perfect"; bytes that matched before the interruption still count. Mismatching bytes or a bad decode remain "Not bit-perfect" |
| 4. Feedback visible | The DAC card and every session show "Feedback: Found: endpoint ... / Not found: ... / Not needed: ...", the clocking mode, and every endpoint the setting lists (address, direction, type, size, bInterval, bRefresh, bSynchAddress). Live and final lines show feedback reports (used, rejected, empty, errors), the last raw report, and the DAC clock it implies |
| 5. MD5 without playing | New panel "Check a FLAC file (no sound)": decodes the whole file at full speed and compares with the MD5 stored in the file. No DAC needed. If it matches, the per-block hashes of that decode are kept (until the app closes); a later direct playback of the same file compares every block it decodes with them. If all match, "Decode matches the file" passes even when playback was stopped early, so the verdict can reach "Verified" without playing to the end. A file whose later decode differs from the checked one fails with the first differing block |

Checked outside the phone: native tests for the disconnect classification (ENODEV, ESHUTDOWN attached or not, closed handle) and status histograms; real FLAC files verified silently (MD5 match, block counts), a damaged file and a truncated file (never match), reference comparison during playback (equal for good files, different for a damaged copy), JNI calls into the real library; 26 JVM tests in `UsbAudioTest` (107 expected in total). Not checked: anything that needs a real DAC, including whether the reset and retry steps cure the failure seen on the KZ M2.

## Seekbar: comet star (added from `AETHER-HIFI-seekbar-star.zip`, NOT yet seen on the phone)

Replaces the old star slider in the Player. Three files changed:
- `core/design-system/.../StarSlider.kt`: thin straight track; the playhead is a small eight-ray star with a soft glow; behind it a triangular "comet" of 40 dust specks and 6 four-point sparkles that twinkle. The tail shrinks when playback is near the start. Tap or drag to seek. Tunable constants are at the top of the file. Twinkling runs only while `animating` is true and stops when the system animation scale is 0 (reduce motion). Accessibility: exposes progress and a set-progress action.
- `core/design-system/src/test/.../StarSliderMathTest.kt`: 7 tests (was 5). The old tail-star tests went away with the old tail.
- `feature/player/.../PlayerRoute.kt`: `ProgressBar` now takes `isPlaying` and passes `animating = isPlaying`; nothing else changed.

Removed with it: `tailStars` and `TailStar` (nothing else used them). The public `StarSlider` parameters are unchanged except the new optional `animating`.

Checked: the particle layout math and its 7 tests, run outside the phone (every particle inside the triangle, no overlaps, deterministic, denser and brighter near the star). Not checked: the Compose drawing code itself and how it looks and feels; that needs a build and your eyes. Total JVM tests expected: 100.

## Phase 3b-3: feedback, bit-exact FLAC, and a bit-perfect check (written, NOT yet run on a DAC)

Device result for 3b-2: the tone passed on KZ M2 and JM12 (shown as KT02H20) with 0 packet errors, late refills and submit failures. KZ M2 does not report its rate back after it is set ("DAC reports nothing"); JM12 confirmed 48 kHz.

| Piece | What it does |
|---|---|
| Generic USB stream | `usb_stream.cpp` replaces the tone-only sender. Any `FrameSource` (tone or FLAC) feeds it. The tone test now goes through the same engine, so retest it |
| Feedback (async DACs) | The parser reads the feedback endpoint (UAC 1.0 via bSynchAddress/bRefresh, UAC 2.0 via a feedback endpoint). The engine queues IN transfers on it, reads 10.14 (full speed, 3 bytes) or 16.16 (high speed, 4 bytes) reports, rejects values more than 25 % off, smooths them, and sets samples per packet from the DAC's own clock. Only used when the DAC says it is asynchronous. Without feedback (adaptive/sync DACs) an exact 44/45-style integer pattern is used |
| FLAC decode | dr_flac (public domain / MIT-0, `third_party/dr_flac`), not Android's decoder, so 24-bit is exact. Decodes on its own thread into a 1.5 s ring buffer, prefilled 300 ms before the DAC starts |
| Format match | `selectPlaybackFormat`: same rate, same channel count, DAC slot at least as deep as the file (extra low bits are zero, lossless). Nothing fits: it says why and plays nothing. No resampling, no bit reduction, no channel mixing |
| Checks | (1) MD5 of the decoded audio against the MD5 stored in the file; (2) the exact bytes handed to the USB transfers, hashed per 4096-frame block, against the same blocks hashed at decode time; (3) zero silence inserted, zero packet errors, zero refused transfers; (4) DAC clock confirmed or reported as unconfirmed. Result: Verified / Partial / Failed with every check listed |
| UI | DAC Center, per DAC: **Play a FLAC file directly** (warning dialog, file picker), progress, **Stop playback**, then the verdict. Stopping early fades out over 40 ms (that part is not bit-perfect, and is excluded from the check) |

What "Verified" means: bit-perfect up to the USB port. It cannot see what the DAC does afterwards (its own volume or filters). The card says so.

Hearing safety: this path has no volume control. The dialog tells you to take the earphones out or turn the DAC down first.

Limits of this step: one file, no seek or pause, no queue, no gapless, not connected to the Player yet. Stereo only (the file's channel count must match a DAC setting). Files must come from a seekable source.

Checked outside the phone:
- 98 JVM tests expected in total (19 in `UsbAudioTest`: descriptors, feedback endpoints, format matching, verdict rules).
- Native tests (`bash tools/run-native-tests.sh`): timing, feedback parsing, a 5-minute simulation of a DAC whose clock runs 300 ppm fast (nominal timing drifts by thousands of samples, feedback keeps within a few dozen), MD5 vectors, hashing, ring buffer, sample packing.
- FLAC pipeline with real files from the reference `flac` 1.4.3 encoder (16-bit/44.1 kHz, 24-bit/96 kHz, 24-bit/192 kHz) into 2-, 3- and 4-byte slots: the payload equals what `flac -d` writes, MD5 matches, all hash blocks match. Also tested: stop with fade, a damaged file (never reported as verified), a file that is not FLAC.
- JNI: the Kotlin wrappers were run against the real native library with a real FLAC file (header read, bad parameters refused cleanly).
- The Kotlin repository was type-checked against stub Android classes.
- A real bug was found and fixed by the simulation: the feedback average used integer division and stalled short of the target (up to about 0.85 Hz off at high speed).

Not checked: anything that needs a real DAC (usbfs behaviour, feedback endpoint polling, the DAC's reaction).

## Fixes after device testing of 2c: written, NOT yet built or tested

Reported on the phone: (1) a noticeable pause before sound after seeking from the start to the middle of a track; (2) playing from a playlist sometimes continues to the next track and sometimes stops; shuffle and repeat-one work only sometimes.

Causes found in the code (not proven to be the only ones):
- `playTracks` only ever switched shuffle on. After using Shuffle once, a later Play stayed shuffled. Now Play turns shuffle off, Shuffle turns it on, and tapping a track keeps the current mode.
- An unplayable track stopped the player. Nothing skipped it, and Next on a stopped player changed the index without restarting playback. Now the service logs the error, skips to the next track (at most 5 in a row) and shows what it did on Now Playing. Play, Next and Previous restart a player that is idle or ended.
- Two quick taps could let the older queue overwrite the newer one. The older load is now cancelled.
- Now Playing shows a line such as "Shuffle on, Repeat one", because the repeat icon cycles Off, All, One and the difference between All and One was easy to miss.
- Seek delay: ExoPlayer waited for 2.5 s of audio (5 s after a stall) before resuming. It now resumes after 0.5 s (1 s). Whether this is the main cause is unknown.

New diagnostics in the app event log (Settings, Recent app events, now 60 entries): why playback paused (you, audio focus taken by another app, headphones or output disconnected, notification or Bluetooth control), when playback is held by audio focus, how long each seek took to produce sound, each track change and why (next in queue, skipped, repeat, queue changed), playback errors with their code, and when the queue ends.

## Backlog (ideas from the user, with an honest feasibility note)

| Idea | Feasibility | Planned |
|---|---|---|
| Smart playlists (all 24-bit, recently added) | Easy, rules on data we already have | Next |
| Browse by folder | Easy, derived from the file URI | Next |
| Format / sample rate / bit depth filters | Easy | Next |
| Sleep timer | Easy | Next |
| Backup and restore of settings and playlists | Easy (JSON through the system file picker) | Next |
| Open source licences screen | Easy | Next |
| Export signal path as an image | Easy | With Signal Trace (Phase 6) |
| Lyrics (embedded tag or .lrc beside the file) | Medium | After Phase 3 |
| Listening statistics | Easy (play counts exist) | After Phase 3 |
| Scrobbling | ListenBrainz (user token) is feasible. Last.fm needs an API secret that cannot be hidden in an APK. Both need network permission, off by default | Later, opt-in |
| Home screen widget, richer notification | Medium | Later |
| Collection quality report (suspected fake hi-res, duplicates, broken tags) | Medium to hard; needs decoding and spectrum analysis, results are indications, not proof | With Audio Lab (Phase 6) |
| Bluetooth: warn that the route is lossy | Feasible: every Bluetooth A2DP route is lossy | Phase 4 |
| Bluetooth: active codec (LDAC, aptX) | Not readable by normal apps on Android 12; shown as Not available unless the platform exposes it | Phase 4 |
| Headphone profile database for DSP | Needs data with a clear licence; no invented curves | Phase 7 |
| Tag editor | Writing into the user's files is risky. Safer first step: edits stored inside AETHER, files untouched | Needs a decision |
| Automatic cover download | Needs network and an outside service; conflicts with "nothing leaves your device" unless opt-in | Needs a decision |
| Network folders (SMB/NAS), DLNA/UPnP, cast to streamers | Large; separate protocol libraries and network permission | After USB and DSP |
| Android Auto | Needs a media library service and a way to test in a car or the desktop head unit | Later |
| Privacy-respecting crash reports | Feasible as a local log the user can export, no automatic upload | Phase 9 |
| Accessibility tests | Feasible | Phase 9 |

## Navigation decision

The bottom bar holds Home, Library, Player, Audio Lab and DAC Center. Discover, Settings and Profile are opened from Home. Eight tabs do not fit one-handed use, and Discover depends on TIDAL access that is not granted yet.

## Dependency versions

Gathered from official Android docs and public repositories on 2026-11-20. **None has been resolved by a real Gradle sync.** If sync complains, adjust in `gradle/libs.versions.toml`.

| Item | Version | Basis |
|---|---|---|
| Android Gradle Plugin | 8.13.2 | Android release notes; supports compileSdk 36, requires Gradle 8.13 |
| Gradle | 8.13 | AGP 8.13 minimum |
| Kotlin | 2.3.0 | R8 in AGP 8.13.2 documents Kotlin 2.3 support; matches a public Android samples update |
| KSP | 2.3.4 | KSP 2.3.x versions are no longer tied to the Kotlin version; same samples update |
| Compose BOM | 2026.06.01 (Compose 1.11.x) | 2026.08/09 (Compose 1.12) require compileSdk 37 and AGP 9.1+, confirmed by a real build failure on 2026-11-20 |
| Navigation Compose | 2.9.8 | Seen as stable in public samples |
| Room / DataStore | 2.8.5 / 1.2.1 | AndroidX stable release list |
| Lifecycle / Activity Compose | 2.10.0 / 1.13.0 | Public samples |
| Core KTX / Splashscreen / Coroutines / JUnit / Test ext | 1.17.0 / 1.0.1 / 1.10.2 / 4.13.2 / 1.3.0 | Not re-checked; verify |

AGP 9.x was not chosen: it enables built-in Kotlin and a new DSL, and public reports show KSP issues with it. Move to it after Phase 1 builds cleanly.

## Dependency injection

Hilt is not used yet. It couples to AGP and KSP versions that could not be verified without a build. `AppContainer` exposes interfaces only, so Hilt can replace it without touching feature modules.

## Known limitations

- UI text is English only; there is no string-resource localisation yet.
- Fonts are system families (serif, sans-serif, monospace). Bundled typefaces come with the polish phase.
- No gradle wrapper JAR or `gradlew` scripts.
- Release build is unsigned and minified; ProGuard rules are minimal.
- Landscape and tablet layouts are untested.
