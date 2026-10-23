# ORA

Own your time. An Android app that shows where your screen time actually goes, lets you set goals
for the things you want to make time for, and nudges you gently when a session runs long.

It doesn't block apps, doesn't score you, and doesn't send anything anywhere. The app has no
internet permission.

## Status

MVP — phases 1 and 2 of the plan below, a first cut of Growth (goals, timer, reflection), and an
experimental short-video counter (phase 5). Runs on Android 8.0 (API 26) and later.
Tested on a Pixel emulator image running API 37.

## Building

Requirements: Android Studio (or any JDK 17+), Android SDK 36.

```
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug
./gradlew testDebugUnitTest    # core logic tests
./gradlew lintDebug
```

If the project lives in OneDrive/Dropbox, add a line like this to `local.properties` so
build output goes elsewhere — synced folders lock files mid-build:

```
ora.buildRoot=C\:/Users/you/.ora-build
```

## How it's put together

```
app/src/main/java/app/ora/
  core/       plain Kotlin, no Android imports — session building, periods, comparisons,
              goal maths, insight rules. This is where the unit tests point.
  data/       UsageStatsManager reader, Room database, DataStore settings, JSON export
  tracking/   the live notification service, notification actions, boot/update receiver,
              periodic worker that copies finished days into Room
  ui/         Compose screens: onboarding, Today, Analytics (+ per-app detail), Growth, Profile
```

Dependencies are wired by hand in `AppGraph` (OraApp.kt). There's no DI framework; it would
be more code than it saves at this size.

**Where the numbers come from.** `UsageSource` reads raw `ACTIVITY_RESUMED` / `ACTIVITY_PAUSED` /
screen-off events and `SessionBuilder` turns them into sessions. Android only keeps detailed
events for a few days, so `UsageRepository` copies each finished day into Room once it's
settled. Today is always read live.

**The "Dynamic Island"** comes in two layers, so it works on every phone:

1. *Live Update chip (Android 16+, automatic).* The live notification asks to be promoted, and the
   system shows the session time as a chip next to the clock. Verified on the emulator: with YouTube
   open the status bar shows `◌ 2m`.
2. *Floating island (opt-in).* A small black pill drawn around the front camera, sized from the
   phone's real display cutout (`core/IslandGeometry.kt`, unit-tested):
   - **Camera in the middle** (punch-hole, notch, Dynamic-Island-style): the pill wraps it, with a
     status dot on the left and the session time on the right.
   - **Camera in a corner**: a tiny dot-only pill on the camera's open side, so it never covers the
     clock or status icons. Padding is clamped so it never leaves the screen.
   - **No cutout**: a small pill at the top centre of the status bar.
   - **Style**: Dot only / Time / Time + reels (Profile). The dot turns amber once a session passes
     your check-in time. It expands by itself for check-ins and every 10th reel.
   - **Tap opens ORA; long-press hides it for 30 minutes.** For taps to work it is drawn as an
     accessibility overlay by a tiny `IslandService` that subscribes to no events and cannot read
     the screen (`res/xml/island_service.xml`) — Android layers those above the status bar. Without
     that switch it falls back to "Display over other apps", which is display-only because the
     status bar window sits above ordinary overlays (checked with `dumpsys window`).
   - Re-measures if the display changes (foldables) and rebuilds itself if Android removes its window.
   - Onboarding has a dedicated step that shows the island on *this* phone's cutout and explains
     both modes before sending anyone to Settings; Profile has the same preview.
   - Hidden on the home screen, in ORA and in landscape.

**The live indicator** is an ongoing, silent notification from a `specialUse` foreground service.
On Android 16+ it requests a promoted ("Live Update") notification, which the system can show as a
chip in the status bar — the closest Android equivalent to a Dynamic Island. Older versions show a
normal ongoing notification. It doesn't draw over other apps, so it behaves the same on any phone
regardless of notch, punch-hole or cutout. The service only does work while the screen is on and
re-reads the event log every 30 seconds.

## What works

- Onboarding: five short steps, explains each permission before asking, everything skippable
- Usage tracking from Android's usage access, sessions, per-app and per-category totals
- Today: screen time so far, comparison with yesterday *at the same time of day*, categories,
  sessions, longest session, data-backed insights (max two), most used apps, goal progress
- Analytics: day / week / month, step back through past periods, like-for-like comparisons,
  daily average over days that have data, patterns (quick checks, late night, busiest hour)
- Per-app detail: totals, sessions list, first/last use, change category for that app
- Live session notification (+ status bar chip on Android 16+), restored after reboot/update
- Check-ins after N minutes in watched categories; quiet hours; silent or pop-up; never blocks
- Growth: daily/weekly goals, a timer that survives the app being closed, manual logging,
  "reached on X of the last N days", daily reflection, Time Reclaimed projection
- Profile: permissions, indicator, check-ins, pause, light/dark/system, export to JSON,
  delete everything
- Privacy: no INTERNET permission, data excluded from cloud backup and device transfer
- Requests the display's highest refresh rate (90/120 Hz where the panel supports it); icon
  decoding and app-label lookups run off the main thread so scrolling doesn't drop frames

## Short-video counter (experimental)

Android has no public "user moved to the next reel" event, so this uses an **Accessibility
Service** — the same approach the "I counted my reels" demos use. It's off by default, behind a
disclosure screen, and scoped tightly:

- Android only delivers events from Instagram, YouTube, TikTok, Facebook, Snapchat, Moj and Josh
  (`res/xml/swipe_service.xml`). ORA receives nothing from any other app.
- It reads geometry only: which list scrolled, the index of the first visible item, and how tall
  the visible item is. No text, captions, comments or anything typed.
- A swipe counts when a list whose visible item fills ≥70 % of the screen moves to an index it
  hasn't shown before. Normal feeds (small items) don't count; swiping back to rewatch doesn't
  count twice; scroll-settle events within 300 ms are merged. Logic: `core/SwipeCounter.kt`, tests
  in `SwipeCounterTest`.

Counts show in the live notification ("YouTube · 3m · 12 shorts"), the floating island, Today and
the app detail screen — always labelled as an estimate.

**How it was measured.** On the emulator, YouTube Shorts wouldn't accept injected swipes (its pager
reports `scrollable=false` without a signed-in account) and Instagram isn't installed. So
`pagerlab/` is a tiny debug-only app with a vertical `ViewPager2` of full-screen pages — the same
component pattern those apps use — that pages itself at irregular 0.5–2.5 s intervals, with about
one in six moves going *back*. It logs its ground truth; debug builds of ORA also watch it.

| Trial (emulator, API 37) | Ground truth | ORA counted |
|---|---|---|
| Pager, 100 moves incl. ~1 in 6 swipe-backs | 76 new videos | 75 (98.7 %) |
| Pager, 10 moves | 8 | 8 |
| Pager, 8 moves | 6 | 6 |
| Normal feed, 50 scrolls | 0 | 0 (no false positives) |

The one miss wasn't pinned down — the logs had rolled over. The emulator was heavily overloaded
during that run, so a dropped accessibility event is the likely cause, but that's a guess.

**What this doesn't prove.** That Instagram/TikTok/YouTube expose their pagers the same way on a
real phone today. They're closed apps that change layouts often; a team could also render Reels in
a way that emits no scroll events at all. Before trusting this outside "experimental", run the same
comparison by hand on real devices: swipe through 50 reels counting aloud, compare with ORA.

Play Store note: non-accessibility use of the Accessibility API needs the in-app disclosure (done)
and a declaration in the Play Console; Google may still reject it. Ship time tracking regardless.

## Not built

- Optional productivity score — deliberately left out. Goal progress is shown instead,
  and logged time is always labelled as logged.
- Planned "15-minute session" mode with a stop/continue prompt — check-ins cover most of it.

## Known limitations

- Times come from Android's usage events. Some OEM builds (notably some Xiaomi, Oppo, Vivo,
  Huawei) drop or delay events; numbers can be off there and haven't been tested.
- Aggressive battery managers can kill the live notification. Opening ORA brings it back. Users
  on those phones may need to exempt ORA from battery optimisation.
- If the phone powers off without a shutdown event, the app that was open is counted until the
  next event Android records.
- Split-screen: only the most recently resumed app is counted.
- "Busiest hour" on DST change days is approximate by up to an hour.
- Android 9 and 10 don't give a service the cutout rectangle, so there the island is the top-centre
  pill rather than wrapping the camera. Android 11+ gets the exact shape.
- Apps installed from a file on Android 13+ may find the accessibility switches greyed out until
  "Allow restricted settings" is chosen in ORA's app info; the setup dialog says so and links there.
  Android also shows its standard "full control" warning for any accessibility service; ORA says
  so up front.
- Samsung's Now Bar only shows Live Notifications from apps Samsung has allow-listed; on
  One UI the chip won't appear — use the floating island instead.
- 90/120 Hz: ORA asks for the fastest mode, but the system has the final say (battery saver,
  thermal limits, and 60 Hz panels all cap it).
- The floating island checks for app switches every 5 s, so it can lag a switch by up to 5 s.

## Accuracy checks done so far

On the emulator, ORA's sessions were compared against the raw event log
(`adb shell dumpsys usagestats`) and against a stopwatch:

| Check | Result |
|---|---|
| YouTube held open for a timed 136 s | First build recorded **75 s** — collapsing the notification shade made the launcher blink `RESUMED` over YouTube and ORA ended the session. Fixed (test: `a launcher blink over an app does not end the app's session`). After the fix: 136 s, matching the event log. |
| Sessions vs raw event log, same day | Match to the second |
| Check-in after 10 min in YouTube | Arrived at 10 min: "10 min in YouTube · Still intentional?", silent |
| Live Update chip on Android 16+ | Shown in the status bar while YouTube was open |
| Indicator after reboot / app update | Came back on its own both times |
| ORA vs Android's own daily aggregate | Android's aggregate was *lower* (1h 18m vs 1h 33m for one app) on an emulator that had been suspended — wall-clock event timestamps vs. Android's internal accounting. Worth re-checking on real hardware before trusting either number to the minute. |

Still to do before a release: run the same timed checks on 3–4 real phones from different
manufacturers, over a full day, including reboots and midnight.

## Test plan (what the unit tests cover)

`./gradlew testDebugUnitTest` — 61 tests in `app/src/test`:

- Session building: app switches, screen off, in-app activity hops, sessions already open at
  the window start, still-open sessions, ignored packages, out-of-order events, launcher blinks
- Day windows on DST days, sessions split at midnight
- Periods: week start by locale, unfinished periods compared with the same point in the previous one
- Changes with absolute + percentage (no percentage against zero)
- Goal %, quiet hours across midnight, check-in timing, Time Reclaimed projection
- Insight rules: thresholds, no comparison without data, at most two
- Island geometry: centred hole/notch, corner camera, no cutout, edge clamping, dot side, compact durations
- Swipe counter: full-screen pages only, baseline on open, no double count on rewatch, debounce

## Roadmap

1. ~~Foundation: onboarding, permissions, usage tracking, dashboard, app stats, storage~~
2. ~~Live notification, check-ins, quiet hours~~
3. Deeper analytics: custom date ranges, per-category drill-down over time, weekly summary notification
4. Growth: skills with milestones and proof-of-work notes, goal history
5. ~~Experimental: short-video counter~~ — built; needs real-device verification per app
6. Release: real-device accuracy runs, battery measurement, accessibility pass, Play policy review
   (usage access + `specialUse` foreground service declarations)

## Fonts

Inter and Instrument Serif, both under the SIL Open Font License — see `licenses/`.
