# Lune: RER wake-up alarm (design)

Date: 2026-11-25. Status: approved and built (the app is this repository). Optional Google sign-in for backup was added after approval, at the user's request.

"Lune" is a working name (Claude's call), chosen to match the night-sky look. Easy to change.

## Intent and the why

Adithyan takes the RER every day, from home to school or work and back again, and wants to sleep on the train without missing their stop. The app tracks the trip and vibrates the phone hard (plus sound) shortly before the destination station so there's time to wake up and get off.

The commutes include changes of train, but only the final destination matters. There's no wake-up at the change stations, because the user is awake for those. The four regular trips are home → work, home → school, school → home and work → home.

The app is for one person, on Android, with no Play Store listing.

Success means never missing a stop, and the app costing no battery when no trip is running.

## Goals

1. **Saved places.** The user creates destinations, names them (for example "Home", "School" or "Work"), and can edit or delete them. A place is set one of two ways:
   - **RER station** picked from a built-in list. This works in tunnels, because the app knows the line, the station order and the scheduled travel times.
   - **Map pin** dropped anywhere. This relies on GPS only. The add screen warns: "Pin places may not work underground. Use a station if your stop is in a tunnel."
2. **Start a trip with one tap** on a saved place. Nothing runs between trips.
3. **Wake-up alarm** about 3 minutes before arrival by default, adjustable per place. For map pins the setting is a distance (default 1.5 km, adjustable). The alarm is strong repeating vibration first. If it isn't dismissed within about 20 seconds, sound is added. Dismissing it is a simple "I'm awake" button or swipe.
4. **Rings through silent mode and Do Not Disturb** (alarm-class vibration and audio).
5. **Earbuds mode.** If headphones (Bluetooth or wired) are connected when the alarm fires, the sound plays only through them and the phone still vibrates. If they disconnect during the alarm, or the alarm hasn't been dismissed after about 45 seconds, the sound switches to the phone's loud speaker alarm. This was confirmed by the user: waking up matters more than embarrassment.
6. **Missed-stop rescue.** If the user ends up past their station (alarm never dismissed, or dismissed but they stayed on), the alarm keeps going or fires again, and the screen says "You passed <station>. Get off at the next stop." It deliberately doesn't name the next station, because some RER trains skip stops and the app can't always tell which train the user is on (confirmed by the user).
7. **Backup timer.** The app remembers the last duration used for each place, so it's one tap. When starting a trip, the user can also set "wake me in N minutes no matter what". It fires independently of location, even if tracking fails or the app process dies, because it's scheduled as a system alarm clock.
8. **Low-battery warning.** If the battery is below 15% at trip start, the app shows a warning and switches to battery-saving tracking (fewer, coarser location checks).
9. **Live RER delays.** When mobile data is available, the app uses Île-de-France Mobilités real-time data (PRIM API) to adjust the expected arrival time when the train is running late. The user enters their own free PRIM API key in Settings, and the app explains how to get one. Without a key or without data, the app works on schedule plus GPS.

10. **Optional Google sign-in for backup.** In Settings, the user can sign in with Google to back up their saved places and settings, and restore them on a new phone. The app works fully without signing in. Sign-in, sync or network failures never affect trips or alarms: places always live on the phone, and the backup is a copy. Backup uses Firebase (Google sign-in through Firebase Authentication, data in Cloud Firestore, both free at this scale), stored under the user's own account with security rules that allow only them to read or write it. Sync happens when places or settings change and the phone is online, never during a trip. The Île-de-France Mobilités API key is not backed up and stays on the phone (Claude's call: keeps a secret out of the cloud).

## Non-goals

- No iPhone version.
- No Play Store release and no analytics. No account is required (sign-in is optional and only for backup).
- No metro, bus or tram station data. Map pins cover anything else, GPS only.
- No wake-ups at change stations.
- Left out for now, possibly later: a gentle pre-warning one stop early, hold-to-dismiss, a home-screen widget, smartwatch vibration, smart School/Work suggestions.

## Anti-goals (failures even if it "works")

- **Waking the user late, or not at all.** Every uncertain case resolves toward waking early. In particular, live-delay data may only push the alarm later when GPS doesn't contradict it, and a GPS reading inside the wake zone always triggers the alarm, whatever the schedule or live data says.
- **Failing silently.** If location permission is missing, GPS has been lost for a long time, or the tracking service is killed, the user has to know. At minimum: a visible trip notification, the backup timer as an independent safety net, and a clear warning on the trip screen when the position is only estimated.
- **Using battery between trips.** No background services, no periodic work, no listeners when no trip is active.

## Constraints

- **Android only.** minSdk 26, targetSdk the current stable (Claude's call).
- **The RER runs partly underground.** GPS drops out in tunnels, and some likely destination stations are underground (for example Châtelet or Gare de Lyon).
- **RER lines branch** (for example RER A splits east and west into several branches). Station data has to model branches, so "next station" and travel times are correct for the branch the user is on.
- **Distribution is a sideloaded APK.** The user downloads it and installs it.
- **Google sign-in needs setup by the user:** a free Firebase project, the app registered with the SHA-1 fingerprint of the key the APK is signed with, and the generated `google-services.json` file. So the APK has to be signed with one consistent key (for example a keystore stored as GitHub Actions secrets). The plan should include step-by-step instructions for the user.
- **No Google services dependency for maps.** Use OpenStreetMap tiles (osmdroid or MapLibre). Location can use Google Play Services' fused location provider (present on the user's phone) with a fallback to the platform LocationManager.
- **Look: "Night sky" (option C in the mockups).** Deep indigo/black background with a faint starfield, lavender glows, saved places as softly glowing "orb" cards with a planet-like icon, and the trip screen centred on a glowing moon ring showing minutes left. Display font Sora, body font Inter. Mockup: https://claude.ai/artifact/QWGxMgpwy6MGEKGwxrZqRP (option C). The app is dark-only.

## Approaches considered

| Approach | Trade-off | Verdict |
| --- | --- | --- |
| **A. Native Android, Kotlin + Jetpack Compose** | Full control over foreground location service, alarm audio and vibration, Do Not Disturb, audio routing. Android only. | **Chosen** by the user. |
| B. Flutter | Could reach iPhone later, but every critical piece needs native Android code anyway, and the plugins for them are less reliable. | Rejected: complexity for an iPhone option that isn't needed. |
| C. Web app / PWA | Fastest to make, but loses tracking once the screen locks and can't ring through silent. | Ruled out: fails exactly when the user is asleep. |

## How it works (decided)

### Trip lifecycle

1. The user taps a saved place, optionally sets a backup timer, and taps Start.
2. The app starts a **foreground service** (location type) with an ongoing notification ("Trip to School · ~14 min"). Because the service starts while the app is in the foreground, background-location permission isn't needed.
3. The service tracks position and estimates time to arrival (below), and the trip screen shows minutes left, stops left and the wake setting.
4. When the wake condition is met, the alarm fires through a full-screen notification that shows over the lock screen.
5. After "I'm awake", tracking continues for a few minutes to catch a missed stop, then the service stops itself. Cancel trip stops everything, including the backup timer.

### Working out where the user is (station places)

- **Trips include changes.** The app doesn't model the whole journey and doesn't need the origin. It only cares about the **final leg**: the RER line(s) that serve the destination station, on the branch toward it.
- **Before the final leg:** track coarsely, and don't wake.
- **Detecting the final leg:** a GPS fix that snaps onto a destination line, between stations leading to the destination and moving toward it, starts the final-leg estimate.
- **If the final leg is never seen** (both the change station and the destination are underground, with tunnels between): the trip screen says plainly "Can't see your train underground. Your backup timer is your safety net." When no backup timer is set, the app strongly prompts for one at trip start for that place. Station data can flag in advance which destinations are at risk: those reachable only through tunnels.
- **With GPS:** snap the fix to the line, work out the position between stations, and compute remaining time from scheduled inter-station times.
- **Without GPS (tunnel), once on the final leg:** dead-reckon from the last known position plus elapsed time against the schedule. This leans early by assuming the train runs on time or faster.
- **Live delays (if a key and data are available):** fetch real-time predictions for upcoming stations on the line/direction and shift the estimate later by the observed delay, within the anti-goal rule above.
- **Wake** when estimated time to arrival ≤ the place's wake setting, or when a GPS fix falls inside the station's wake zone.

### Map-pin places

Wake when the GPS distance to the pin ≤ the place's distance setting. Detect a missed stop when the distance has reached its minimum and is growing again by a margin.

### Battery-aware tracking

Check location often near the destination and rarely far from it, for example every 60 s at balanced accuracy when more than about 10 min away, every 10 s at high accuracy when close. Battery-saving mode (below 15%) stretches these intervals. All tracking stops when the trip ends.

### Alarm behaviour

- Vibration uses alarm usage attributes, so it isn't muted by silent or Do Not Disturb.
- Sound uses the alarm stream (`USAGE_ALARM`) normally.
- **Earbuds mode:** Android plays the alarm stream through the speaker even with headphones connected, so in earbuds mode the sound plays as media routed to the connected headset device, while vibration stays alarm-class.
- The backup timer uses `AlarmManager.setAlarmClock` so it survives the app being killed.

### Station data

RER A–E stations, coordinates, line and branch order, and scheduled inter-station travel times, taken from Île-de-France Mobilités open data (GTFS) and bundled in the app as a preprocessed file, so it works offline. A script in the repo regenerates it.

### Where things live

- App source: the root of this repository (`app/`, `core/`), with the GTFS tool in `tools/gtfs/`.
- This design: `drafts/`, moved to `docs/` once approved.

## Left to the builder

- Module/package structure, architecture pattern, dependency injection or not.
- Exact location intervals and the tuning of distance and time thresholds, within the behaviour above.
- How to compute scheduled inter-station times from GTFS (for example median off-peak run times) and the bundled file format.
- Which PRIM endpoint to use for live delays, and how to match the user's train or direction.
- Choice of map library (osmdroid vs MapLibre).
- Alarm sound asset, vibration pattern, exact copy.
- How the APK is built and handed over (for example a GitHub Actions workflow that publishes the APK as a downloadable build artifact).
- Testing approach. The estimation and wake logic should be unit-tested, ideally including replaying recorded or synthetic GPS traces with tunnel gaps.
