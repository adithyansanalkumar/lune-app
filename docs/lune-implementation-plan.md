# Lune Implementation Plan

> Historical plan. It was written when the app lived in a `lune/` subfolder; the project has since moved to the repository root, so read `lune/X` as `X`.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build Lune, a sideloaded Android app that wakes the user shortly before their final RER destination, with GPS plus timetable tracking, alarms that ring through silent mode, earbuds mode, missed-stop rescue, a backup timer, low-battery mode, live delays and optional Google backup.

**Architecture:** All trip logic is in a pure-Kotlin `core` module with no Android dependencies, fully unit-tested on the JVM:
- station network
- snapping
- final-leg tracking
- the wake decision
- missed-stop detection
- location pacing
- delay parsing
- backup payload

The `app` module is a thin Android shell around it:
- a Compose UI in the night-sky style
- a foreground location service that feeds fixes into `core.TripEngine`
- alarm playback
- AlarmManager for the backup timer
- the PRIM client
- Firebase backup

Station data is generated from Île-de-France Mobilités GTFS by a Python script and bundled as a JSON asset.

**Tech Stack:**
- Kotlin 2.x and Gradle (Kotlin DSL, version catalog)
- Jetpack Compose with Material 3
- kotlinx.serialization and kotlinx.coroutines
- Google Play Services Location (fused provider)
- osmdroid (OpenStreetMap maps)
- OkHttp
- Firebase Auth, Credential Manager (Google sign-in) and Firestore
- JUnit 5 / kotlin.test
- Python 3.12 with pytest for the GTFS tool
- GitHub Actions to build the APK

**Spec:** `docs/lune-rer-wake-alarm-design.md`

## Global Constraints

- minSdk 26. Set targetSdk and compileSdk to 35.
- Android only, distributed as a signed APK from GitHub Actions. No Play Store.
- `core` must not depend on any Android or Google library.
- Nothing runs between trips. No WorkManager, no periodic jobs and no receivers registered in the manifest except the backup-timer alarm receiver.
- Every uncertain case resolves toward waking early. A GPS fix inside the wake zone always triggers the alarm, whatever the schedule or delay data says.
- Live delay may push the estimate later only on dead-reckoned estimates, never on a GPS-based one.
- Look: dark-only night sky, as in option C of https://claude.ai/artifact/QWGxMgpwy6MGEKGwxrZqRP. Tokens:
  - background `#0F0B22` with radial glows `#3D2A7A` and `#5B2F74` and a faint starfield
  - lavender accent `#B8A3F5`, secondary `#C9B8FF`
  - text `#ECE6FF`
  - orb cards: fill `#B8A3F5` at 8%, border `#B8A3F5` at 28%, with a soft glow
  - display font Sora, body font Inter (bundled as font resources, from Google Fonts, OFL)
- Defaults: wake 3 minutes before arrival for station places, 1.5 km for pins. Sound joins the vibration after 20 s. In earbuds mode, sound falls back to the speaker after 45 s. Battery-saving mode below 15%.
- Exact copy (use it verbatim):
  - `Pin places may not work underground. Use a station if your stop is in a tunnel.`
  - `You passed {station}. Get off at the next stop.`
  - `You've passed your stop.`
  - `Can't see your train underground. Your backup timer is your safety net.`
  - `I'm awake`
  - Ongoing notification: `Trip to {place} · ~{n} min`
- Backups never include the PRIM API key.
- Sign-in, sync and network failures must never block or affect a trip or an alarm.
- The app source lives in `lune/` at the repo root. File names: lowercase with hyphens for docs (repo README rule); normal Kotlin naming for code.

## Environment notes

- The Claude cloud container has a JDK and Gradle and can reach Maven Central, Google Maven and the Gradle plugin portal, but **not** `dl.google.com` (Android SDK), the IDFM data portal or OSM tiles.
- So locally: run `core` tests with `./gradlew :core:test`, and the GTFS tool tests with pytest on fixtures.
- Android compilation, unit tests, the APK and real station data are all produced in GitHub Actions (`ubuntu-latest` has the Android SDK and open internet).
- Every app-module task's verification is the CI run. Read its result with the GitHub MCP `actions_list`/`get_job_logs` tools.

## Review Focus

1. **Poor-accuracy GPS in the city** (accuracy worse than 250 m, or a fix near parallel tracks) must not start the final leg on the wrong branch. Low-accuracy fixes are ignored for final-leg detection, but still count for the pin wake zone. Covered by a test in Task 4.
2. **Train held in a tunnel for a long time:** the dead-reckoned countdown reaches the wake threshold while the train hasn't moved, so the alarm fires early, as designed. It must not wait for GPS. Test in Task 4.
3. **Trip started already close to the destination** (inside the wake threshold on the first fix): the alarm fires on that first fix. Test in Task 5.
4. **Destination served by more than one line** (for example Gare de Lyon on A and D, Châtelet-Les Halles on A, B and D): the final leg may be detected on any branch serving it. Test in Task 4.
5. **App process killed or phone restarted mid-trip:** the backup alarm still fires, because it's scheduled with `setAlarmClock` at trip start and cancelled only by Cancel trip or "I'm awake". Test with a fake scheduler in Task 9.

---

## File structure

```
lune/
  settings.gradle.kts, build.gradle.kts, gradle.properties, gradlew(.bat), gradle/wrapper/*, gradle/libs.versions.toml
  README.md                          setup guide for the user (Task 13)
  core/src/main/kotlin/lune/core/
    geo/Geo.kt                       LatLon, distanceMeters, projectOnSegment
    network/RerNetwork.kt            Station, Branch, RerNetwork, Snap, JSON loading
    place/Place.kt                   Place (StationPlace, PinPlace), Settings
    trip/FinalLegTracker.kt          final-leg detection + remaining time
    trip/TripEngine.kt               phases, wake decision, missed stop, pins
    trip/LocationPolicy.kt           location interval/accuracy choice
    delay/DelayParser.kt             PRIM SIRI-Lite JSON -> delay seconds
    backup/BackupPayload.kt          versioned backup JSON
  core/src/test/kotlin/lune/core/... one test file per main file
  core/src/test/resources/           small network.json fixture, PRIM JSON samples
  app/src/main/
    AndroidManifest.xml
    assets/rer_network.json          generated (Task 3)
    res/font/ sora_*.ttf inter_*.ttf
    kotlin/lune/app/
      LuneApp.kt                     Application; service locator (no DI framework)
      data/PlacesStore.kt            JSON file store for places + settings
      data/NetworkRepository.kt      loads rer_network.json once
      ui/theme/NightSky.kt           colours, typography, starfield background, OrbCard
      ui/home/HomeScreen.kt          saved places list, start trip
      ui/place/EditPlaceScreen.kt    add/edit: station search or map pin
      ui/trip/TripScreen.kt          moon ring, minutes/stops left, warnings, cancel
      ui/alarm/AlarmActivity.kt      full-screen alarm, "I'm awake"
      ui/settings/SettingsScreen.kt  PRIM key, Google backup
      trip/TripService.kt            foreground service hosting TripEngine
      trip/TripController.kt         start/cancel API used by UI; backup timer scheduling
      trip/FusedLocationSource.kt    LocationSource impl (fused, fallback LocationManager)
      alarm/AlarmPlayer.kt           vibration + sound + earbuds routing + escalation
      alarm/BackupAlarmReceiver.kt   receives setAlarmClock broadcast -> AlarmActivity
      delay/PrimClient.kt            HTTP fetch for live delays
      backup/BackupManager.kt        Google sign-in + Firestore read/write
    app/src/test/kotlin/lune/app/... JVM tests for PlacesStore, TripController (fakes)
  tools/gtfs/
    build_network.py                 GTFS zip -> rer_network.json
    underground_stations.txt         hand-maintained list of underground RER stations
    test_build_network.py, fixtures/mini_gtfs/
.github/workflows/lune-build.yml     core tests, app tests, signed APK artifact
.github/workflows/lune-network.yml   manual: download GTFS, regenerate asset, open PR
```

---

### Task 1: Project skeleton and CI for `core`

**Files:**
- Create: `lune/settings.gradle.kts`, `lune/build.gradle.kts`, `lune/gradle.properties`, `lune/gradle/libs.versions.toml`, the wrapper (`gradle wrapper --gradle-version 8.14.3` run inside `lune/`), `lune/core/build.gradle.kts`, `lune/core/src/test/kotlin/lune/core/SmokeTest.kt`
- Create: `.github/workflows/lune-build.yml` (job `core-tests` only for now), `lune/.gitignore` (`build/`, `.gradle/`, `local.properties`, `*.jks`, `app/google-services.json`)

**Interfaces:**
- Produces: the Gradle project `lune` with module `:core` (Kotlin JVM, toolchain 17, kotlinx.serialization plugin, JUnit 5). `:app` is added in Task 7.

- [ ] **Step 1:** Write `SmokeTest` with `assertEquals(2, 1 + 1)`.
- [ ] **Step 2:** Write the build files. Set the `core` toolchain to 17. Add dependencies `kotlinx-serialization-json` and `kotlin-test-junit5`.
- [ ] **Step 3:** Run `cd lune && ./gradlew :core:test`. Expected: BUILD SUCCESSFUL, 1 test passed.
- [ ] **Step 4:** Write the workflow:
  - trigger on push/PR to paths `lune/**` and `.github/workflows/lune-*.yml`, plus `workflow_dispatch`
  - `permissions: contents: read`
  - `actions/setup-java@v4` with Temurin 17
  - `working-directory: lune`
  - run `./gradlew :core:test`
- [ ] **Step 5:** Commit with `feat(lune): project skeleton and core CI`, push, and check that the `core-tests` job is green.

### Task 2: Geo helpers and station network model

**Files:**
- Create: `core/.../geo/Geo.kt`, `core/.../network/RerNetwork.kt`, `core/src/test/resources/network-fixture.json`
- Test: `core/.../geo/GeoTest.kt`, `core/.../network/RerNetworkTest.kt`

**Interfaces:**
- Produces:
  - `@Serializable data class LatLon(val lat: Double, val lon: Double)`
  - `fun distanceMeters(a: LatLon, b: LatLon): Double` (haversine, R = 6 371 000)
  - `fun projectOnSegment(p: LatLon, a: LatLon, b: LatLon): Pair<Double /*fraction 0..1*/, Double /*offset m*/>` (local equirectangular projection)
  - `@Serializable data class Station(val id: String, val name: String, val pos: LatLon, val underground: Boolean)`
  - `@Serializable data class Branch(val id: String, val line: String, val stationIds: List<String>, val runSeconds: List<Int>)`. Invariant: `runSeconds.size == stationIds.size - 1`. A branch is one direction of travel.
  - `@Serializable data class NetworkFile(val version: Int, val generated: String, val stations: List<Station>, val branches: List<Branch>)`
  - `data class Snap(val branch: Branch, val segmentIndex: Int, val fraction: Double, val offsetM: Double)`
  - `class RerNetwork(file: NetworkFile)` with:
    - `val stations: Map<String, Station>`
    - `fun branchesServing(stationId: String): List<Branch>`
    - `fun snap(p: LatLon, maxOffsetM: Double = 300.0): List<Snap>`: every branch segment within `maxOffsetM`, nearest first
    - `fun scheduledSecondsBetween(branch: Branch, fromProgress: Double, toStationIndex: Int): Int`. Here `progress = segmentIndex + fraction`, and the time inside a segment is proportional to the fraction.
    - `fun tunnelOnlyApproach(stationId: String): Boolean`: true when, on every branch serving it, the station and the two stations before it are all `underground`
    - `fun searchStations(query: String): List<Station>`: case- and accent-insensitive "contains" match, sorted by name
  - `companion fun RerNetwork.Companion.fromJson(json: String): RerNetwork`

The fixture is a hand-made network:
- line `A`, branch `A-E1` with stations `S1`…`S5` along a straight east-west line about 1 km apart, `runSeconds` `[120,120,120,120]`
- its reverse `A-W1`
- line `D`, branch `D-N1` crossing at `S3`
- `S4` and `S5` underground (`S3` too, for the tunnel test)

- [ ] **Step 1:** Write the failing tests:
  - `distanceMeters` Paris→Versailles, (48.8566, 2.3522)→(48.8049, 2.1204), is 17 900 ± 200 m.
  - `projectOnSegment` of the midpoint gives a fraction of 0.5 ± 0.01 and an offset under 1 m.
  - `snap` of a point 50 m off segment S2–S3 returns `A-E1` segment 1, fraction ≈ 0.5, and also `A-W1`. A point 1 km away returns nothing.
  - `scheduledSecondsBetween(A-E1, 1.5, 4)` is 300.
  - `branchesServing("S3")` contains `A-E1`, `A-W1` and `D-N1`.
  - `tunnelOnlyApproach("S5")` is true and `tunnelOnlyApproach("S2")` is false.
  - `searchStations("chatelet")` finds the station named "Châtelet-Les Halles" (add that name to the fixture's S3).
  - `fromJson` rejects a branch whose `runSeconds` size is wrong (`IllegalArgumentException`).
- [ ] **Step 2:** Run `./gradlew :core:test`. Expected: compile failure (types missing).
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew :core:test`. Expected: all pass.
- [ ] **Step 5:** Commit with `feat(lune): geo and RER network model`.

### Task 3: GTFS → `rer_network.json` tool and its workflow

**Files:**
- Create: `tools/gtfs/build_network.py`, `tools/gtfs/underground_stations.txt`, `tools/gtfs/test_build_network.py`, `tools/gtfs/fixtures/mini_gtfs/{stops,routes,trips,stop_times}.txt`, `.github/workflows/lune-network.yml`
- Create (generated, committed by the workflow): `lune/app/src/main/assets/rer_network.json`

**Interfaces:**
- Consumes: the `NetworkFile` JSON schema from Task 2. Field names must match exactly.
- Produces: `python build_network.py <gtfs.zip|dir> <underground.txt> <out.json>`

**Algorithm, as decided:**
1. Keep routes where `route_short_name` is in A–E and the route is RER, either `route_type` 2 or an IDFM RER route id. Check the real feed's `routes.txt` and filter on what identifies RER there.
2. Map each `stop_id` to its `parent_station`, and use the parent (stop area) as the station id. Name and position come from the parent.
3. For each route and `direction_id`, collect each trip's ordered list of parent stations. Branches are the distinct sequences that aren't a contiguous-or-skipping subsequence of another sequence for the same route and direction. This drops express patterns and keeps all-stops patterns.
4. The run seconds between consecutive branch stations are the median, over trips that serve both consecutively, of `arrival(next) − departure(this)`. If no trip serves the pair consecutively, interpolate from a trip that serves both, in proportion to straight-line distance.
5. Branch id is `{line}-{direction}-{n}`.
6. `underground` is true when the station's name (accent-folded, case-insensitive) appears in `underground_stations.txt`.
7. `version = 1`, and `generated` = the feed's `feed_info` date, or today's date.

Seed `underground_stations.txt` with the known underground RER stations in central Paris and La Défense. At least: Châtelet-Les Halles, Gare de Lyon, Auber, Charles de Gaulle-Étoile, Nation, La Défense, Saint-Michel Notre-Dame, Luxembourg, Port-Royal, Denfert-Rochereau, Cité Universitaire, Gare du Nord, Magenta, Haussmann Saint-Lazare, Invalides, Musée d'Orsay, Bibliothèque François Mitterrand, Pont de l'Alma, Avenue Foch, Neuilly-Porte Maillot, Gare d'Austerlitz, Javel. One name per line, with a comment line at the top explaining what the list is for.

- [ ] **Step 1:** Write the fixture: two RER A trips, all-stops S1→S5 and express S1→S3→S5, plus one bus route that must be ignored. Then write the tests:
  - `test_express_pattern_dropped`: exactly one branch for direction 0.
  - `test_run_seconds_median`: with two all-stops trips taking 120 s and 140 s for S1→S2, the result is 130.
  - `test_parent_station_used`
  - `test_bus_route_ignored`
  - `test_underground_flag_accent_insensitive`: "Chatelet-Les Halles" in the list matches "Châtelet-Les Halles".
  - `test_output_schema`: keys `version`, `generated`, `stations`, `branches`, and `runSeconds` length equals stations − 1.
- [ ] **Step 2:** Run `cd tools/gtfs && python -m pytest -q`. Expected: FAIL (module missing).
- [ ] **Step 3:** Implement using only the standard library (`csv`, `zipfile`, `statistics`, `json`, `unicodedata`).
- [ ] **Step 4:** Run `python -m pytest -q`. Expected: all pass.
- [ ] **Step 5:** Write `lune-network.yml`, triggered by `workflow_dispatch`, with `permissions: contents: write, pull-requests: write`. Steps:
  1. Download the IDFM GTFS. The dataset is "Horaires prévus sur les lignes de transport en commun d'Île-de-France (GTFS Datahub)" on `data.iledefrance-mobilites.fr`, and the workflow takes its URL as an input with that default.
  2. Run the tool.
  3. Run a sanity check: at least 200 stations, and at least one branch per line A–E.
  4. Commit `lune/app/src/main/assets/rer_network.json` to a branch `lune-network-update` and open a PR with `gh pr create`.
- [ ] **Step 6:** Commit with `feat(lune): GTFS network builder`. After this plan's branch is pushed, ask the user to run the workflow once from the Actions tab, or trigger it with `actions_run_trigger`. Merge its JSON into the working branch. Until then, Task 7 ships the Task 2 fixture as the asset.

### Task 4: Final-leg tracker

**Files:**
- Create: `core/.../trip/FinalLegTracker.kt`
- Test: `core/.../trip/FinalLegTrackerTest.kt` (uses `network-fixture.json`)

**Interfaces:**
- Consumes: `RerNetwork`, `Snap`, `LatLon` (Task 2)
- Produces:
  - `data class Fix(val pos: LatLon, val accuracyM: Float, val timeMs: Long)`
  - `enum class EstimateSource { GPS, DEAD_RECKONING, NONE }`
  - `data class Estimate(val secondsToArrival: Int?, val stopsLeft: Int?, val source: EstimateSource)`
  - `class FinalLegTracker(network: RerNetwork, destStationId: String)` with:
    - `val finalLegSeen: Boolean`
    - `fun onFix(fix: Fix)`
    - `fun estimate(nowMs: Long, delaySeconds: Int = 0): Estimate`
    - `fun lastProgressPastDestination(): Boolean`: true when the last accepted fix is beyond the destination on the confirmed branch, more than 300 m past it
    - `val destinationName: String`

**Rules, as decided:**
- Ignore fixes with `accuracyM > 250` for leg detection.
- A candidate snap is on a branch serving the destination, in a segment before the destination (`segmentIndex < destIndex`), or on the destination's own approach.
- The leg is confirmed after **two** accepted fixes, at least 20 s apart, on the same branch, with progress increasing by at least 0.05 segments. When fixes near a shared station are ambiguous, pick the branch whose progress increased the most.
- **GPS estimate** = `scheduledSecondsBetween(branch, progressAtFix, destIndex)` minus the time since the fix, if the fix is under 60 s old. That estimate has source `GPS` and **ignores** `delaySeconds`.
- **Dead reckoning** (last fix 60 s old or more): `remainingAtLastFix − elapsed + delaySeconds`, clamped at 0, with source `DEAD_RECKONING`.
- Not confirmed gives `Estimate(null, null, NONE)`.
- `stopsLeft = destIndex − ceil(progress)`.

- [ ] **Step 1:** Write the failing tests:
  - `confirmsAfterTwoForwardFixes`
  - `ignoresLowAccuracyFixes`: accuracy 400 → not confirmed. *(Review Focus 1)*
  - `doesNotConfirmWhenMovingAway`: fixes going west on the eastbound approach → not confirmed.
  - `gpsEstimateIgnoresDelay`: fix at progress 1.5 toward S5 → 300 s, and with `delaySeconds = 120` still 300.
  - `deadReckoningCountsDown`: last fix at t0 with 300 s left; at t0 + 200 s the estimate is 100, source `DEAD_RECKONING`.
  - `deadReckoningAddsDelay`: the same case with delay 60 → 160.
  - `trainHeldInTunnelStillReachesZero`: no more fixes, t0 + 400 s → 0. *(Review Focus 2)*
  - `confirmsOnEitherLineServingDestination`: destination S3 and fixes along `D-N1` → confirmed. *(Review Focus 4)*
  - `detectsPassedDestination`: confirmed toward S3, then a fix 500 m past S3 on the same branch → `lastProgressPastDestination()` is true.
  - `stopsLeftCounts`: progress 1.5 toward S5 → 2.
- [ ] **Step 2:** Run `./gradlew :core:test --tests '*FinalLegTracker*'`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit with `feat(lune): final-leg tracker`.

### Task 5: Places model and trip engine (wake decision, pins, missed stop)

**Files:**
- Create: `core/.../place/Place.kt`, `core/.../trip/TripEngine.kt`
- Test: `core/.../place/PlaceTest.kt`, `core/.../trip/TripEngineTest.kt`

**Interfaces:**
- Consumes: `FinalLegTracker`, `Fix`, `Estimate` (Task 4), `RerNetwork` (Task 2)
- Produces:
  - `@Serializable sealed interface Place { val id: String; val name: String; val backupMinutes: Int? }`, with:
    - `@Serializable @SerialName("station") data class StationPlace(id, name, val stationId: String, val wakeMinutes: Int = 3, backupMinutes: Int? = null)`
    - `@Serializable @SerialName("pin") data class PinPlace(id, name, val pos: LatLon, val wakeDistanceM: Int = 1500, backupMinutes: Int? = null)`
  - `@Serializable data class Settings(val primApiKey: String? = null, val backupEnabled: Boolean = false)`
  - `enum class Phase { WAITING_FOR_FINAL_LEG, FINAL_LEG, ALARM, PASSED, WATCHING_AFTER_DISMISS, ENDED }`
  - `data class TripStatus(val phase: Phase, val minutesLeft: Int?, val stopsLeft: Int?, val positionEstimated: Boolean, val showUndergroundWarning: Boolean, val passedMessage: String?)`
  - `class TripEngine(place: Place, network: RerNetwork)` with:
    - `fun onFix(fix: Fix)`
    - `fun onDelay(seconds: Int)`
    - `fun tick(nowMs: Long): TripStatus`
    - `fun onDismissed(nowMs: Long)`
    - `fun onCancelled()`
    - `val needsBackupPrompt: Boolean`: true for a `StationPlace` whose station has `tunnelOnlyApproach` and no `backupMinutes`

**Rules, as decided:**
- **Station places.** Enter `ALARM` when any of these holds:
  - the estimate's `secondsToArrival ≤ wakeMinutes*60`
  - any accepted fix lies within 600 m of the destination station
  - `lastProgressPastDestination()` (then go straight to `PASSED`)
- **Pin places.** `ALARM` when `distanceMeters(fix, pin) ≤ wakeDistanceM`. The accuracy filter doesn't apply.
- **Missed stop (pins):** record the minimum distance. When the distance is above `min + 400 m` after being under `wakeDistanceM`, go to `PASSED`.
- **Underground warning:** `showUndergroundWarning` is true when in `WAITING_FOR_FINAL_LEG` with no accepted fix in the last 5 minutes and the trip is older than 5 minutes, or when the tracker is in `DEAD_RECKONING` for over 10 minutes.
- **Dismissed:** `onDismissed` goes to `WATCHING_AFTER_DISMISS` for 5 minutes. If a pass is detected in that window, go to `PASSED`. Otherwise go to `ENDED`.
- **Passed:** `PASSED` stays until `onDismissed`, which then goes to `ENDED`.
- **Passed message:** for stations, `"You passed {destinationName}. Get off at the next stop."`. For pins, `"You've passed your stop."`.
- `minutesLeft = ceil(secondsToArrival / 60)`.

- [ ] **Step 1:** Write the failing tests:
  - `PlaceTest`: polymorphic JSON round-trip for both kinds; defaults are 3 and 1500.
  - `alarmsWhenEstimateUnderThreshold`
  - `alarmsOnFirstFixWhenAlreadyClose`: the first fix is 400 m from the destination → `ALARM` on that tick. *(Review Focus 3)*
  - `gpsInWakeZoneOverridesDelay`: a fix within 600 m with `onDelay(600)` → still `ALARM`.
  - `pinAlarmsInsideDistance`
  - `pinPassedAfterMovingAway`
  - `stationPassedMessageExactCopy`
  - `pinPassedMessageExactCopy`
  - `dismissThenEndAfterFiveMinutes`
  - `dismissThenPassDetected` → `PASSED`
  - `undergroundWarningAfterFiveMinutesWithoutFix`
  - `needsBackupPromptForTunnelOnlyStation` (S5 → true; S2 → false)
- [ ] **Step 2:** Run `./gradlew :core:test --tests '*TripEngine*' --tests '*PlaceTest*'`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit with `feat(lune): trip engine and places`.

### Task 6: Location policy, delay parser, backup payload

**Files:**
- Create: `core/.../trip/LocationPolicy.kt`, `core/.../delay/DelayParser.kt`, `core/.../backup/BackupPayload.kt`, `core/src/test/resources/prim-stop-monitoring.json`
- Test: one test file per main file

**Interfaces:**
- Consumes: `Place`, `Settings` (Task 5)
- Produces:
  - `data class LocationSpec(val intervalMs: Long, val highAccuracy: Boolean)`
  - `object LocationPolicy { fun choose(secondsToArrival: Int?, lowBattery: Boolean): LocationSpec }`
  - `object DelayParser { fun delaySeconds(siriJson: String, lineRef: String, now: java.time.Instant): Int? }`
  - `@Serializable data class BackupPayload(val schema: Int = 1, val places: List<Place>, val settings: BackupSettings)`
  - `@Serializable data class BackupSettings(val backupEnabled: Boolean)`
  - `fun BackupPayload.Companion.from(places: List<Place>, settings: Settings): BackupPayload`, which drops the PRIM key
  - `fun BackupPayload.toJson(): String`
  - `fun BackupPayload.Companion.parse(json: String): BackupPayload`, which throws on `schema > 1`

**Values, as decided:**
- **`LocationPolicy`:**

  | Condition | Interval | Accuracy |
  | --- | --- | --- |
  | unknown time to arrival | 30 s | balanced |
  | more than 600 s to arrival | 60 s | balanced |
  | otherwise | 10 s | high |

  When `lowBattery`, double every interval, and use balanced accuracy unless fewer than 180 s remain.
- **`DelayParser`:** reads the PRIM SIRI-Lite StopMonitoring JSON at `Siri.ServiceDelivery.StopMonitoringDelivery[].MonitoredStopVisit[]`. For each visit whose `MonitoredVehicleJourney.LineRef.value` contains `lineRef` and whose `ExpectedArrivalTime` is after `now`, the delay is `Expected − Aimed` arrival in seconds. Take the next 3 such visits and return the **minimum** delay, floored at 0. This leans early. Return null if there are none or the JSON is malformed. It must never throw.

- [ ] **Step 1:** Write the failing tests:
  - `LocationPolicy`: the table above, including `lowBattery` at 120 s → 20 s high, and `lowBattery` at 900 s → 120 s balanced.
  - `DelayParser`: the fixture with delays 180, 60 and 240 → 60; a different line → null; malformed JSON → null; all expected times in the past → null.
  - `BackupPayload`: a round-trip keeps places; `from()` with `primApiKey = "secret"` gives JSON that doesn't contain "secret"; `parse` with schema 2 throws `IllegalArgumentException`.
- [ ] **Step 2:** Run `./gradlew :core:test`. Expected: FAIL for the new tests.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew :core:test`. Expected: all pass.
- [ ] **Step 5:** Commit with `feat(lune): location policy, delay parser, backup payload`.

### Task 7: Android app shell, night-sky theme, places storage, home screen

**Files:**
- Create: `lune/app/build.gradle.kts`; `settings.gradle.kts` (add `:app`); `AndroidManifest.xml`; `LuneApp.kt`; `data/PlacesStore.kt`; `data/NetworkRepository.kt`; `ui/theme/NightSky.kt`; `ui/home/HomeScreen.kt`; `MainActivity.kt` with Compose navigation (`home`, `place/{id?}`, `trip`, `settings`); `res/font/*`; launcher icon (a lavender crescent moon on `#0F0B22`)
- Create: `assets/rer_network.json` (a copy of the Task 2 fixture until Task 3's real data lands)
- Test: `app/src/test/kotlin/lune/app/data/PlacesStoreTest.kt`
- Modify: `.github/workflows/lune-build.yml`. Add job `app` with:
  - `android-actions/setup-android@v3`
  - `./gradlew :app:testDebugUnitTest :app:assembleDebug`
  - upload `app/build/outputs/apk/debug/*.apk` as artifact `lune-debug`

**Interfaces:**
- Consumes: `Place`, `Settings`, `RerNetwork.fromJson` (core)
- Produces:
  - `class PlacesStore(file: java.io.File)` with:
    - `val places: StateFlow<List<Place>>`
    - `val settings: StateFlow<Settings>`
    - `suspend fun upsert(place: Place)`
    - `suspend fun delete(id: String)`
    - `suspend fun updateSettings(transform: (Settings) -> Settings)`
    - `suspend fun replaceAll(places: List<Place>)`

    It stores one JSON file under `filesDir/places.json`, written atomically (temp file + rename).
  - `class NetworkRepository(context)` with `suspend fun network(): RerNetwork`, loaded once and cached.
  - Theme composables: `NightSkyTheme {}`, `StarfieldBackground(modifier)` (drawn on a Canvas with a fixed-seed random set of ~60 stars, static), `OrbCard(onClick, content)`, `PlanetIcon(letter)`
  - `HomeScreen(onStartTrip: (Place) -> Unit, onEdit: (Place?) -> Unit, onSettings: () -> Unit)`

**Home layout (from mockup C):**
- greeting label ("Good morning", "Good afternoon" or "Good evening", by local time)
- "Where to?" headline
- one `OrbCard` per place: planet icon with the first letter, name, subtitle (station name and lines, or "Map pin")
- dashed "+ Add place · station or map pin" orb
- the empty state reads "Add Home, School and Work to get started."

- [ ] **Step 1:** Write the failing `PlacesStoreTest` (JVM, using a temp dir):
  - upsert then reload from a new instance keeps the place
  - delete removes it
  - a corrupt file → empty list, no crash
  - `replaceAll` replaces
- [ ] **Step 2:** Push. Expected: CI `app` job FAIL (class missing).
- [ ] **Step 3:** Implement the store, repository, theme, home screen, navigation shell and manifest. For now, the trip and place routes can be placeholders.
- [ ] **Step 4:** Push. Expected: CI `app` job green, and the `lune-debug` APK artifact is present.
- [ ] **Step 5:** Commit with `feat(lune): app shell, theme, places store, home`.

### Task 8: Add/edit place screen (station search and map pin)

**Files:**
- Create: `ui/place/EditPlaceScreen.kt`, `ui/place/StationSearch.kt`, `ui/place/PinPicker.kt` (osmdroid `MapView` in `AndroidView`, dark-filtered tiles, centred on Paris at 48.8566, 2.3522 zoom 11, tap to set the pin)
- Modify: `AndroidManifest.xml` (INTERNET), app `build.gradle.kts` (osmdroid). Set the osmdroid user agent to the app id `lune.app`.

**Interfaces:**
- Consumes: `PlacesStore.upsert/delete`, `NetworkRepository.network()`, `RerNetwork.searchStations`, `tunnelOnlyApproach`
- Produces: `EditPlaceScreen(placeId: String?, onDone: () -> Unit)`

**Behaviour:**
- name field
- choice: "Station" or "Map pin"
- **station:** a search list (name and lines), plus a wake-minutes stepper from 1 to 10 (default 3)
- **pin:** the map, plus a wake-distance stepper from 0.5 to 5 km in 0.5 km steps (default 1.5)
- an optional backup-timer minutes field
- choosing "Map pin" shows the exact pin warning copy
- choosing a station where `tunnelOnlyApproach` is true shows "This stop is underground. Set a backup timer so you're always woken."
- Delete is confirmed by a second tap on the button ("Tap again to delete"). There are no dialogs.

- [ ] **Step 1:** Write a failing JVM test `EditPlaceValidationTest` for `fun validatePlace(name: String, kind: Kind, stationId: String?, pin: LatLon?): String?`, a pure function in `EditPlaceScreen.kt` that returns an error message or null:
  - blank name → "Give this place a name."
  - station kind with no station → "Pick a station."
  - pin kind with no pin → "Tap the map to drop a pin."
- [ ] **Step 2:** Push. Expected: CI FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Push. Expected: CI green.
- [ ] **Step 5:** Commit with `feat(lune): add and edit places`.

### Task 9: Trip service, location source, controller, trip screen, backup timer

**Files:**
- Create: `trip/TripService.kt`, `trip/TripController.kt`, `trip/FusedLocationSource.kt`, `alarm/BackupAlarmReceiver.kt`, `ui/trip/TripScreen.kt`
- Modify: `AndroidManifest.xml`:
  - permissions `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`, `USE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`
  - the service with `foregroundServiceType="location"`
  - the receiver
- Test: `app/src/test/kotlin/lune/app/trip/TripControllerTest.kt`

**Interfaces:**
- Consumes: `TripEngine`, `LocationPolicy`, `Place` (core), `PlacesStore`
- Produces:
  - `interface LocationSource { fun start(spec: LocationSpec, onFix: (Fix) -> Unit); fun update(spec: LocationSpec); fun stop() }`, implemented by `FusedLocationSource`, which falls back to `LocationManager` GPS_PROVIDER when Play Services is unavailable
  - `interface AlarmScheduler { fun scheduleBackup(atMs: Long); fun cancelBackup() }`, with a real impl using `AlarmManager.setAlarmClock` and a `PendingIntent` to `BackupAlarmReceiver`
  - `class TripController(scheduler: AlarmScheduler, startService: (Place) -> Unit, stopService: () -> Unit, clock: () -> Long)` with:
    - `fun start(place: Place, backupMinutes: Int?)`: schedules the backup if given, starts the service, and saves `backupMinutes` back onto the place
    - `fun cancel()`: cancels the backup and stops the service
    - `fun dismissed()`: cancels the backup only
    - `val state: StateFlow<TripStatus?>`
  - `TripService` exposes the engine status to the controller through a process-wide `MutableStateFlow` held in `LuneApp`.

**Behaviour:**
- **Service:** `startForeground` with the ongoing notification `Trip to {place} · ~{n} min` (or `Trip to {place}` while minutes are unknown).
- **Ticks:** tick every 5 s.
- **Location pacing:** apply `LocationPolicy` whenever the estimate band changes.
- **Low battery:** read the battery level at start. Below 15%, use low-battery mode and show the banner "Battery is low ({n}%). Lune will check your position less often to save power."
- **On `ALARM` or `PASSED`:** launch the alarm (Task 10).
- **On `ENDED`:** stop the location source and `stopSelf()`.
- **Start screen:** before starting, request location and notification permissions. If location is denied, show "Lune needs your location to know when to wake you." with a button to open settings, and don't start.
- **Backup prompt:** if `needsBackupPrompt` is true, pre-fill the backup field with 30 minutes and highlight it.
- **Trip screen (mockup C):**
  - "Trip to" label and place name
  - glowing moon ring with minutes left (or "--")
  - an orb row with "{n} stops to go" and "Wake {m} min before" (pins: "{km} km to go" and "Wake {km} km before")
  - the exact underground warning copy when `showUndergroundWarning` is true
  - when `positionEstimated` is true: "Estimated from the timetable"
  - a "Cancel trip" orb

- [ ] **Step 1:** Write the failing `TripControllerTest` with a fake scheduler and lambdas:
  - `startWithBackupSchedulesAlarmClock`: start at t with 25 → `scheduleBackup(t + 25*60_000)`. *(Review Focus 5)*
  - `cancelCancelsBackupAndStopsService`
  - `dismissCancelsBackupButKeepsServiceForWatching`
  - `startWithoutBackupSchedulesNothing`
- [ ] **Step 2:** Push. Expected: CI FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Push. Expected: CI green.
- [ ] **Step 5:** Commit with `feat(lune): trip service, controller and trip screen`.

### Task 10: Alarm: vibration, sound escalation, earbuds mode, full-screen alarm

**Files:**
- Create: `alarm/AlarmPlayer.kt`, `ui/alarm/AlarmActivity.kt`, `res/raw/lune_alarm.ogg` (generate a soft rising chime, 5 s loop, with a script or a synthesized tone; no copyrighted audio)
- Modify: `TripService.kt` (launches the alarm), `BackupAlarmReceiver.kt` (launches the alarm with the message "Backup timer: you should be near your stop.")
- Test: `app/src/test/kotlin/lune/app/alarm/EscalationTest.kt`

**Interfaces:**
- Consumes: `TripController.dismissed()`, `TripStatus.passedMessage`
- Produces:
  - `fun escalationAt(elapsedMs: Long, headsetConnected: Boolean): Output`, where `enum class Output { VIBRATE_ONLY, VIBRATE_HEADSET_SOUND, VIBRATE_SPEAKER_SOUND }`. It's a pure function.
  - `class AlarmPlayer(context)` with `fun start(headsetConnected: () -> Boolean)` and `fun stop()`

**Rules, as decided:**
- **Escalation:**

  | Time since alarm | No headset | Headset connected |
  | --- | --- | --- |
  | under 20 s | `VIBRATE_ONLY` | `VIBRATE_ONLY` |
  | 20–45 s | `VIBRATE_SPEAKER_SOUND` | `VIBRATE_HEADSET_SOUND` |
  | 45 s or more | `VIBRATE_SPEAKER_SOUND` | `VIBRATE_SPEAKER_SOUND` |

  A headset disconnecting during `VIBRATE_HEADSET_SOUND` switches to `VIBRATE_SPEAKER_SOUND` immediately. Re-evaluate every second.
- **Vibration:** a `VibrationEffect` waveform `[0, 800, 400]` repeating. On API 33 and above, use `VibrationAttributes.USAGE_ALARM`; below that, `AudioAttributes.USAGE_ALARM`.
- **Speaker sound:** `MediaPlayer` with `USAGE_ALARM` and `CONTENT_TYPE_SONIFICATION`, looping.
- **Headset sound:** `MediaPlayer` with `USAGE_MEDIA`, `setPreferredDevice(` the first `AudioDeviceInfo` of type BLUETOOTH_A2DP, BLE_HEADSET, WIRED_HEADSET, WIRED_HEADPHONES or USB_HEADSET `)`, with stream volume raised to at least 60% of max for the alarm's duration and restored afterwards.
- **Full-screen alarm:** shown through a high-priority notification channel "Wake-up alarm" (importance HIGH, bypass DND) with `setFullScreenIntent`. `AlarmActivity` uses `setShowWhenLocked(true)` and `setTurnScreenOn(true)`. It shows:
  - the place name
  - `passedMessage` when present, otherwise "You're nearly there"
  - a large glowing moon button labelled exactly `I'm awake`
- `I'm awake` stops the player and calls `TripController.dismissed()`, or, for the backup alarm, just stops.

- [ ] **Step 1:** Write the failing `EscalationTest`, covering every cell of the table plus the boundaries 19 999, 20 000, 44 999 and 45 000 ms.
- [ ] **Step 2:** Push. Expected: CI FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Push. Expected: CI green.
- [ ] **Step 5:** Commit with `feat(lune): alarm with escalation and earbuds mode`.

### Task 11: Live RER delays

**Files:**
- Create: `delay/PrimClient.kt`
- Modify: `TripService.kt`, `ui/settings/SettingsScreen.kt` (create the screen with a PRIM key section)
- Test: `app/src/test/kotlin/lune/app/delay/PrimClientTest.kt` (OkHttp `MockWebServer`)

**Interfaces:**
- Consumes: `DelayParser.delaySeconds` (Task 6), `TripEngine.onDelay`, `Settings.primApiKey`
- Produces: `class PrimClient(http: OkHttpClient, baseUrl: HttpUrl = "https://prim.iledefrance-mobilites.fr/marketplace/".toHttpUrl())` with `suspend fun stopDelay(apiKey: String, stopAreaRef: String, lineRef: String): Int?`. It calls `GET {base}stop-monitoring?MonitoringRef=STIF:StopArea:SP:{id}:` with header `apikey: {key}`, has a 10 s timeout, and returns null on any error.

**Notes:**
- Confirm the exact MonitoringRef format and how the GTFS parent-station id maps to it against the PRIM docs. If needed, store the PRIM stop-area ref per station in the network JSON by extending Task 3 with an optional `primRef` field.
- **Polling:** only during `FINAL_LEG`, only when a key is set and the phone is online, every 60 s.
- **Settings screen:** a key field (masked), plus a short "How to get a key" text. Create a free account at prim.iledefrance-mobilites.fr, then copy the API key from "Mon jeton d'authentification". Show the URL as selectable text.

- [ ] **Step 1:** Write the failing tests:
  - sends the `apikey` header and `MonitoringRef` parameter
  - 200 with the fixture body → 60
  - 401 → null
  - timeout → null
- [ ] **Step 2:** Push. Expected: CI FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Push. Expected: CI green.
- [ ] **Step 5:** Commit with `feat(lune): live RER delays`.

### Task 12: Optional Google sign-in and Firestore backup

**Files:**
- Create: `backup/BackupManager.kt`, `lune/firestore.rules`
- Modify: app `build.gradle.kts`: apply the `com.google.gms.google-services` plugin **only if** `app/google-services.json` exists, and set `BuildConfig.BACKUP_AVAILABLE` accordingly. Also modify `SettingsScreen.kt` (backup section) and `.github/workflows/lune-build.yml`: write secret `GOOGLE_SERVICES_JSON` to `app/google-services.json` when it's set.
- Test: `app/src/test/kotlin/lune/app/backup/BackupSyncTest.kt`

**Interfaces:**
- Consumes: `BackupPayload` (Task 6), `PlacesStore`
- Produces:
  - `interface BackupRemote { suspend fun read(uid: String): String?; suspend fun write(uid: String, json: String) }`, with a Firestore impl storing document `users/{uid}/backup/main` as `{json: String, updatedAt: serverTimestamp}`
  - `class BackupSync(store: PlacesStore, remote: BackupRemote, uid: () -> String?)` with:
    - `suspend fun pushNow()`: no-op when signed out; catches every exception
    - `suspend fun restore(): Int`: returns the number of places restored; replaces local places only when the remote has a payload
  - `BackupManager` handles Credential Manager Google sign-in, using `GetGoogleIdOption` with the web client id from `google-services.json`, then `FirebaseAuth.signInWithCredential`. It also handles sign-out.

**Behaviour:**
- Push after each place or settings change while signed in. Debounce by 5 s, and never push during a trip.
- **Settings, signed out:** "Back up your places with Google", plus "Sign in with Google".
- **Settings, signed in:** the account email, "Last backed up {time}", "Restore from backup", and "Sign out".
- **Restore:** asks for confirmation with an in-page second tap: "Tap again to replace your places on this phone".
- Without `BACKUP_AVAILABLE`, the section reads "Backup isn't set up in this build."
- `firestore.rules`: allow read and write on `users/{uid}/**` only when `request.auth.uid == uid`.

- [ ] **Step 1:** Write the failing `BackupSyncTest` with a fake remote:
  - signed out → `pushNow` writes nothing
  - signed in → the written JSON parses and doesn't contain the PRIM key
  - a remote that throws on `pushNow` → no exception escapes
  - `restore` replaces local places and returns the count
  - `restore` with a null remote → 0 and local data untouched
- [ ] **Step 2:** Push. Expected: CI FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Push without the secret. Expected: CI green, and the build shows "Backup isn't set up in this build."
- [ ] **Step 5:** Commit with `feat(lune): optional Google backup`.

### Task 13: Signed release APK and user setup guide

**Files:**
- Modify: app `build.gradle.kts`: a `release` signing config read from env vars `LUNE_KEYSTORE_B64`, `LUNE_KEYSTORE_PASSWORD`, `LUNE_KEY_ALIAS` and `LUNE_KEY_PASSWORD`, falling back to the debug signing config when they're absent. Also modify `.github/workflows/lune-build.yml`: add job `release`, run on `workflow_dispatch` and on pushes to `main`, which builds `assembleRelease` and uploads artifact `lune-release`.
- Create: `lune/README.md`

**README sections:** what Lune does; installing the APK (download the artifact from Actions, unzip, open on the phone, allow "Install unknown apps" for the browser or Files app); first run (grant location, notifications, and alarms & reminders); making a signing key (exact `keytool -genkeypair -v -keystore lune.jks -alias lune -keyalg RSA -keysize 2048 -validity 10000` command, encoding it with `base64 -w0`, and adding the four GitHub secrets); setting up Firebase (create a project, add an Android app with package `lune.app`, add the SHA-1 from `keytool -list -v -keystore lune.jks -alias lune`, enable Google in Authentication, create a Firestore database, paste `lune/firestore.rules`, download `google-services.json` into secret `GOOGLE_SERVICES_JSON`); getting a PRIM key; refreshing station data (run the "Lune network" workflow); and an **on-phone test checklist**:
1. A pin place 1 km from home, walked toward, alarms.
2. The phone on silent and DND still vibrates and rings.
3. With earbuds in, sound only in the earbuds, then the speaker after 45 s.
4. The backup timer fires with the app swiped away.
5. A real RER trip to School, logging where the alarm fired.
6. The battery settings page shows no Lune usage the day after a trip-free day.

- [ ] **Step 1:** Push without the signing secrets. Expected: the `release` job is green and the APK is signed with the debug key.
- [ ] **Step 2:** Check the README renders on GitHub and that every command in it is complete.
- [ ] **Step 3:** Commit with `feat(lune): release build and setup guide`.
- [ ] **Step 4:** Move `docs/lune-rer-wake-alarm-design.md` and this plan to `docs/` (repo rule: finished docs go there), and update the root `README.md` folder table with a `lune/` row. Commit with `docs: move Lune design and plan to docs`.
