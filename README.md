# ARC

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
./gradlew assembleRelease      # signed, shrunk APK in app/build/outputs/apk/release (~2.4 MB)
./gradlew testDebugUnitTest    # core logic tests
./gradlew lintDebug
```

**Release signing.** The release build is signed with a key named in `local.properties` (never
committed): `ora.release.store`, `ora.release.alias`, `ora.release.password`. Without them the
release build comes out unsigned. Keep the keystore backed up: every future update must be signed
with the same key, or phones will refuse to install it over the old one.

**Which phones.** Android 8.0 (API 26) and newer — almost every Android phone in use. One APK for
all of them (no native code, so no per-CPU builds). Share `app-release.apk` by any means (Drive,
WhatsApp, Telegram, a website); on the phone, allow "Install unknown apps" for whatever opens it.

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

1. *The phone's own island (Android 16+, recommended).* The live notification is a proper Live Update
   (`Notifications.liveUpdate`): this app's time today as the chip text, the app's icon, and a progress
   bar whose dot moves one step a minute and starts again each hour. The phone draws it, so it has the
   phone's own size, animations and swipes, sits beside music or a call, and never covers notifications.
   OnePlus (OxygenOS 16) shows Live Updates in **Live Alerts** once *Settings → Notifications & Quick
   Settings → Live Alerts → ARC* is on; Pixels show it as a status-bar chip. Verified on the emulator
   (API 37): the notification is `PROMOTED_ONGOING` with title "YouTube · 4m today", progress 4/60 and
   chip "4m". Setup offers this first on Android 16; Profile → *Your phone's island*. Skipped while
   ARC's floating island is on, so there is only ever one island.

   **App switches show in under a second**: the service reads the last few minutes of usage events every
   second (`core/Front.kt`, tested in `FrontReaderTest`), which also notices going home on phones that
   don't log the home screen coming back, and re-counts the day in the background rather than before
   updating. Measured on the emulator: 0.65 s from opening Chrome to the island showing it, 1.3 s from
   pressing Home to the day's total (0.7 s of that is deliberate, so a home-screen blink doesn't count).
2. *Floating island (opt-in).* A small black pill drawn around the front camera, sized from the
   phone's real display cutout (`core/IslandGeometry.kt`, unit-tested):
   - **What it shows**: the app in front (its icon, cross-faded on a switch) and *that app's* time today —
     Instagram's in Instagram — carrying on from where it left off rather than starting over each visit.
     On the home screen and in ARC: ARC's mark and all apps' time today.
   - **The minute dot** travels round the *outside* of the pill, one step a minute, one lap an hour, with
     a lit trail behind it; then it starts again from the top. It glides to each new minute and breathes
     softly every few seconds; nothing animates in between. Maths in `core/ArcMark.kt`.
   - **Camera in the middle** (punch-hole, notch, Dynamic-Island-style): a thin capsule round the lens,
     1.5 dp of black above and below it, icon left of the camera, time on the right. It grows out of the
     camera with a small spring when it first appears, and morphs when its width changes.
   - **Camera in a corner** (or the "Arc only" style on a round hole): a black circle round the lens
     with the dot orbiting it, so nothing covers the clock or status icons beside it.
   - **Sized from the hole, not the box.** Many phones report the camera as a band the full height of
     the status bar (the Pixel 10 emulator: 110×142 px for an 84 px hole), which made the island fat.
     Android 12+ reads the real outline (`DisplayCutout.cutoutPath`); older versions shrink a tall band
     to a round hole.
   - **No cutout**: a small pill at the top centre of the status bar.
   - **Style**: Arc only / Time / Time + reels (Profile). The mark turns amber once a session passes
     your check-in time. It expands by itself for check-ins and every 10th reel.
   - **Sits on the phone's own island.** Measured from a OnePlus Nord 6 screenshot (1272 px wide): the
     system pill is 349 × 105 px centred on the camera, a 4 px grey border, a 60 px picture 28 px in.
     ARC uses the same fractions of the screen width, so the two line up; unit-tested in
     `IslandGeometryTest`. The minute dot rides the grey border; the app's icon is a rounded square.
   - **Swipe sideways** to jump to the app used before this one; swipe again to come back.
   - **Never covers other live islands.** When another app has something live in the phone's own
     island, ARC shrinks to a small circle just right of the system pill, and comes back 5 s after it
     ends (so a track change doesn't make it jump back and forth). With the optional *notification
     access* (`tracking/OtherIslands.kt`) it sees every kind — music, calls, navigation, timers,
     Android 16 Live Updates — from each notification's flags and category only (`core/LiveItems.kt`,
     tested in `LiveItemsTest`); it never reads or keeps their text. Without it, music and calls are
     inferred from the audio state.
   - **Tap or hold opens a card, in any app**: the app's time today, this visit, all apps today, the reel
     count, with "Open ARC" and "Take a break" (goes home). Tapping outside or waiting folds it back.
     For taps to work it is drawn as an accessibility overlay by a tiny `IslandService`
     (`res/xml/island_service.xml`) — Android layers those above the status bar. It listens to one event,
     "a window came to the front", and keeps only the package name, so the icon and time switch the
     moment you change apps instead of seconds later from the usage log. It cannot read the screen. Without
     that switch it falls back to "Display over other apps", which is display-only because the
     status bar window sits above ordinary overlays (checked with `dumpsys window`).
   - Re-measures if the display changes (foldables) and rebuilds itself if Android removes its window.
     Measures the status bar ignoring visibility, so full-screen video no longer makes it rebuild (that
     made it blink), and holds on the last app for 6 s if a session briefly drops out of the event log.
   - Onboarding has a dedicated step that shows the island on *this* phone's cutout and explains
     both modes before sending anyone to Settings; Profile has the same preview.
   - Stays up in every app, on the home screen and in ARC; hidden only in landscape.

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
  (`res/xml/swipe_service.xml`). ARC receives nothing from any other app.
- It reads geometry only: which list scrolled, the index of the first visible item, how far it
  moved, and how tall the visible item is. No text, captions, comments or anything typed.
- A swipe counts when a list whose visible item fills ≥70 % of the screen moves on to a video it
  hasn't shown before, read three ways in order: the first visible index goes up (Instagram, most
  pagers); else the list has travelled ≥60 % of a screen further than ever (YouTube's Shorts list
  reports no index, only the distance); else a different full-screen item has taken over. Normal
  feeds (small items) don't count; swiping back to rewatch doesn't count twice; scroll-settle
  events within 300 ms are merged. Logic: `core/SwipeCounter.kt`, tests in `SwipeCounterTest`.

Counts show in the live notification ("YouTube · 3m · 12 shorts"), the floating island, Today and
the app detail screen — always labelled as an estimate.

**How it was measured.** On the emulator, YouTube Shorts wouldn't accept injected swipes (its pager
reports `scrollable=false` without a signed-in account) and Instagram isn't installed. So
`pagerlab/` is a tiny debug-only app with a vertical `ViewPager2` of full-screen pages — the same
component pattern those apps use — that pages itself at irregular 0.5–2.5 s intervals, with about
one in six moves going *back*. It logs its ground truth; debug builds of ARC also watch it.

| Trial (emulator, API 37) | Ground truth | ARC counted |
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
comparison by hand on real devices: swipe through 50 reels counting aloud, compare with ARC.

Play Store note: non-accessibility use of the Accessibility API needs the in-app disclosure (done)
and a declaration in the Play Console; Google may still reject it. Ship time tracking regardless.

## Not built

- Optional productivity score — deliberately left out. Goal progress is shown instead,
  and logged time is always labelled as logged.
- Planned "15-minute session" mode with a stop/continue prompt — check-ins cover most of it.

## Known limitations

- Times come from Android's usage events. Some OEM builds (notably some Xiaomi, Oppo, Vivo,
  Huawei) drop or delay events; numbers can be off there and haven't been tested.
- Aggressive battery managers can kill the live notification. Opening ARC brings it back. Users
  on those phones may need to exempt ARC from battery optimisation.
- If the phone powers off without a shutdown event, the app that was open is counted until the
  next event Android records.
- Split-screen: only the most recently resumed app is counted.
- "Busiest hour" on DST change days is approximate by up to an hour.
- Android 9 and 10 don't give a service the cutout rectangle, so there the island is the top-centre
  pill rather than wrapping the camera. Android 11+ gets the exact shape.
- Apps installed from a file on Android 13+ may find the accessibility switches greyed out until
  "Allow restricted settings" is chosen in ARC's app info; the setup dialog says so and links there.
  Android also shows its standard "full control" warning for any accessibility service; ARC says
  so up front.
- Samsung's Now Bar only shows Live Notifications from apps Samsung has allow-listed; on
  One UI the chip won't appear — use the floating island instead.
- 90/120 Hz: ARC asks for the fastest mode, but the system has the final say (battery saver,
  thermal limits, and 60 Hz panels all cap it).
- The floating island checks for app switches every 3 s, so it can lag a switch by up to 3 s.

## Accuracy checks done so far

On the emulator, ARC's sessions were compared against the raw event log
(`adb shell dumpsys usagestats`) and against a stopwatch:

| Check | Result |
|---|---|
| YouTube held open for a timed 136 s | First build recorded **75 s** — collapsing the notification shade made the launcher blink `RESUMED` over YouTube and ARC ended the session. Fixed (test: `a launcher blink over an app does not end the app's session`). After the fix: 136 s, matching the event log. |
| Sessions vs raw event log, same day | Match to the second |
| Check-in after 10 min in YouTube | Arrived at 10 min: "10 min in YouTube · Still intentional?", silent |
| Live Update chip on Android 16+ | Shown in the status bar while YouTube was open |
| Indicator after reboot / app update | Came back on its own both times |
| ARC vs Android's own daily aggregate | Android's aggregate was *lower* (1h 18m vs 1h 33m for one app) on an emulator that had been suspended — wall-clock event timestamps vs. Android's internal accounting. Worth re-checking on real hardware before trusting either number to the minute. |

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

## Limits with liquid

Profile → Limits. Give an app a daily limit (5 minutes to 3 hours):

- **First half of the limit:** nothing on screen.
- **Second half:** liquid gathers round the island (or the top centre of the screen) and one drop falls from it every 5–6 seconds (and one more when a reel is swiped, at most every 10 seconds) as the limit nears. Touches pass straight through.
- **Limit spent:** the liquid floods into a dark, see-through wall over that app, with "10 more minutes", "1 more hour" and "Close app". Whatever was playing pauses.

The user sets both prices (₹0 = free) and the UPI ID the money goes to. ARC hands the amount to the phone's UPI app with a `upi://pay` link and unlocks when that app answers `Status=SUCCESS`. ARC has no internet permission, never holds money and takes no cut. Extra time taken is kept in the `unlocks` table and summed on the Limits screen.

Known limits:

- It is a commitment, not a lock: turning limits off or removing ARC's permissions removes the wall.
- The UPI app's answer is not a bank receipt.
- Some UPI apps refuse payment links addressed to a personal UPI ID; merchant IDs work everywhere. Not yet tried with a real UPI app.
- The liquid needs "Display over other apps" (or the ARC island accessibility service).

## Phones without a camera hole

An island needs a camera hole floating in the screen (`IslandGeometry.fits`). Phones with a notch, a teardrop or bezels get no floating island; the notification carries the same information, including time left on a limit. The liquid and the wall work the same on every phone.

## Set-up guide

Profile → Set-up guide lists every switch ARC needs, in order, each with a button to the right settings page and a tick once it's on: usage access, the ARC island accessibility service, "Allow restricted settings" (Android 13+, for APK installs), display over other apps, notifications, and on Android 16 the per-app "Live updates" switch plus OnePlus Live Alerts. The pictures in `res/drawable-nodpi/guide_*.webp` are Pixel screenshots with the switch circled; the restricted-settings and Live Alerts pages are drawn, since a Pixel doesn't show them.

## 0.4.0

- The island hides the moment the phone turns sideways and comes back upright. Orientation is read from the display, not the service's configuration, which lagged on some phones and left the island drawn across a landscape screen.
- New island style, **Peek** (the default for new installs): the full pill for 4 s on an app switch, each quarter hour and each check-in, then a ring round the camera so the status-bar icons beside it stay visible.
- ARC keeps running while the island or limits are on, even with the live notification switched off. The notification's one-tap "Turn off" is hidden while limits or the island depend on it.
- Today shows each limit against today's use, with any extra time taken and what it cost.
- Home-screen widget: today's screen time under the ARC mark and the app that took most of it, redrawn each minute while ARC runs.

## 0.4.1

- Payments: the UPI app's answer is now read as paid, pending, failed or cancelled, each with its own screen. A pending payment can unlock the time straight away; a cancelled one says no money moved.
- A second tap on the wall while a payment is open no longer starts a second payment (`UnlockActivity` is `singleTask`).
- Typing the UPI ID quickly no longer drops letters (the field was being reset when the first letter was saved).
- Limits explains "How paying works" in four steps, and why a payment can fail (paying the same bank account, apps that block personal-ID links).
- The wall's words sit on a dark card, so the app's own text showing through no longer mixes with them.
- Onboarding opens with "What ARC does" and "What it never does", and ends with where to find Limits, the set-up guide and the widget.
- Set-up guide: pick your phone's brand (Pixel, Samsung, Xiaomi/Redmi/POCO, OnePlus/OPPO/realme, vivo/iQOO, Motorola/Nothing/others) for that brand's menu paths, drawn as pictures where there's no screenshot. New step "Keep ARC running" for battery restrictions and auto-start, which these brands use to stop background apps.
- Lab only: `pagerlab` has a stand-in UPI app (`FakeUpiActivity`) for testing payments on an emulator.
