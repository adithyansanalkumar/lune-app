# Lune

Lune is an Android app that lets you sleep on the RER. Pick a saved place (Home, School, Work…), start a trip, and Lune vibrates and then rings shortly before you arrive. It works even when the phone is on silent or Do Not Disturb.

- **Station places** use GPS plus the RER timetable, so they keep counting down in tunnels.
- **Map pins** use GPS only.
- **Backup timer:** "wake me in N minutes no matter what" is a safety net that fires even if Lune is closed.
- **Earbuds mode:** with headphones in, the sound plays in your ears first. It moves to the speaker after 45 seconds if you're still asleep.
- **Missed stop:** if you pass your station, the alarm keeps going and tells you to get off at the next stop.
- **Optional:** live RER delays (with your own free key) and Google backup of your places.

Lune is also a full day-to-day transit companion for all of Île-de-France (bus, métro, tram, RER, Transilien), using live data from Île-de-France Mobilités with your own free key:

- **Live map:** a calm dark map of where you are, with every bus, tram, métro, RER and train line you can catch nearby listed below it: each at its closest stop, with the next departure live. Tap a line for its route on the map with its vehicles moving, the next three departures, GO to follow one, and every stop still to come with its time.
- **Stops, live:** open a stop to see the vehicles on their way to it and the ones that have just left moving on a map, with every line leaving from there.
- **Follow a vehicle live:** tap any departure to see where that bus or train is now, its next stops with predicted times and delay, and tap 🔔 next to a stop so Lune wakes you before it. Share your arrival time in one tap.
- **Stops:** search any stop or see the ones around you, with live departure boards grouped by line and direction, delays and disruption notices. Favourite the ones you use.
- **Plan a trip:** door-to-door routes from your location, an address, a stop or one of your places; leave now, depart at or arrive by. Open a route to see it on the map and set "Wake me before my stop" for the last ride.
- **Traffic, my lines:** pick the lines you take (search, or tick lines near you). Their status sits at the top of Traffic: interrupted, disrupted or works, or running normally, with the full message and dates. "All lines" still lists every disruption, filterable by mode.
- **Alerts for my lines:** Lune checks your lines at the times you set in Settings (07:00 and 17:00 by default) and notifies each new problem once. Nothing runs between checks.
- **Your trips:** history of every wake-up trip with weekly stats (trips, time on board, streak).

Vehicle positions are estimated from live arrival times (Île-de-France Mobilités publishes predicted times, not GPS positions), so the map says so.

Nothing runs between trips, so Lune uses no battery when you're not travelling. Live screens refresh only while they're on screen.

Design: [`docs/lune-rer-wake-alarm-design.md`](docs/lune-rer-wake-alarm-design.md)

## 1. Install the app on your phone

1. On GitHub, open **Actions → "Lune - build and tests"** and click the latest green run.
2. Under **Artifacts**, download **lune-release** (or **lune-debug**). It downloads as a zip.
3. Unzip it on your phone (the Files app can do this) and tap the `.apk` file.
4. If Android asks, allow **Install unknown apps** for Files (or your browser), then tap **Install**.

> Until you set up your own signing key (section 3), each build is signed with a different temporary key, so Android won't update an existing install. Uninstall the old Lune first. Your saved places are lost unless you use Google backup.

## 2. First run

When you start your first trip, Lune asks for three permissions:

- **Location:** choose "While using the app". Lune tracks you only during a trip.
- **Notifications:** needed for the trip notification and the wake-up alarm.
- **Alarms & reminders:** usually granted automatically; check it's on under Settings → Apps → Lune if the backup timer doesn't fire.

Some phones (Samsung, Xiaomi, Huawei…) also stop apps to save battery. If a trip stops tracking with the screen off, set Lune to **Unrestricted** under Settings → Apps → Lune → Battery.

## 3. Make your own signing key (do this once)

This lets new versions install over old ones, and Google sign-in needs it.

On a computer with Java installed:

```bash
keytool -genkeypair -v -keystore lune.jks -alias lune -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 lune.jks > lune.jks.b64
```

(On a Mac, use `base64 -i lune.jks -o lune.jks.b64`.)

In the GitHub repository, go to **Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret | Value |
| --- | --- |
| `LUNE_KEYSTORE_B64` | the whole content of `lune.jks.b64` |
| `LUNE_KEYSTORE_PASSWORD` | the keystore password you chose |
| `LUNE_KEY_ALIAS` | `lune` |
| `LUNE_KEY_PASSWORD` | the key password (same as the keystore password if you pressed Enter) |

Keep `lune.jks` and its password somewhere safe. If you lose it, you have to uninstall and reinstall the app.

Then run **Actions → "Lune - build and tests" → Run workflow**. The **lune-release** artifact is now signed with your key.

## 4. Turn on Google backup (optional)

1. Go to <https://console.firebase.google.com>, click **Add project**, and give it a name (for example `lune`). Analytics isn't needed.
2. **Add app → Android.** Package name: `lune.app`.
3. Add your key's **SHA-1** fingerprint. Get it with:
   ```bash
   keytool -list -v -keystore lune.jks -alias lune
   ```
4. Download `google-services.json`.
5. In Firebase, open **Build → Authentication → Get started → Sign-in method** and enable **Google**.
6. Open **Build → Firestore Database → Create database** (production mode, a European location). Then go to **Rules**, paste the content of [`firestore.rules`](firestore.rules), and click **Publish**.
7. In GitHub, add a repository secret `GOOGLE_SERVICES_JSON` with the whole content of `google-services.json`.
8. Run the workflow again and install the new APK. In Lune, go to **Settings → Sign in with Google**.

Your places and settings are backed up a few seconds after each change. The PRIM key is never backed up. To restore on a new phone, sign in, then tap **Restore from backup** twice.

## 5. Live data: departures, live map, planner, traffic and RER delays (optional)

1. Create a free account at **prim.iledefrance-mobilites.fr**.
2. Copy your API key from **"Mon jeton d'authentification"**.
3. In the PRIM API catalogue, subscribe (free) to **"Prochains passages"** (live RER delays) and to the **Navitia "Calculateur"** API (live departures, vehicle tracking, journey planner and traffic).
4. In Lune, go to **Settings → PRIM API key**, paste the key and tap **Save key**.

Without a key, wake-up trips, the RER map and your history still work; the live screens show how to add one.

During the last part of a trip, Lune checks delays every minute while you have mobile data. Delays can only make Lune wait longer while it's estimating from the timetable. A GPS position close to your stop always wakes you.

## 6. Refresh the RER station data

The app ships with the RER station list built from Île-de-France Mobilités open data. To build or refresh it:

1. Go to **Actions → "Lune - refresh RER station data" → Run workflow**.
2. It opens a pull request with the new `rer_network.json`. Merge it, and the next build includes it.

The list of underground stations (used for the "set a backup timer" warning) is in [`tools/gtfs/underground_stations.txt`](tools/gtfs/underground_stations.txt). Add a line if one is missing.

## 7. Update Lune from inside the app

Every change merged into `main` is built and published as a GitHub release (`build-<number>`). Lune checks for one when it opens: if there's a newer build, the home screen shows an **Update** button. You can also check any time in **Settings → Updates**.

This needs two things, once:

1. **Your own signing key** (section 3). Without it, builds aren't published as updates, because Android refuses to install an update signed with a different key. After you add the key, uninstall Lune once and install the new signed build by hand (section 1); from then on, the Update button does the rest.
2. **A read-only GitHub token, only while the repository is private.** If the repository is public, skip this step: Lune checks for updates without one.
   1. On GitHub, open **Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token**.
   2. Name it `Lune updates`, pick an expiration, and under **Repository access** choose **Only select repositories** → this repository.
   3. Under **Permissions → Repository permissions**, set **Contents** to **Read-only**. Nothing else is needed.
   4. Generate it, copy it, and paste it in Lune under **Settings → Updates → GitHub token → Save token**.

   The token stays on the phone and is never backed up. When it expires, make a new one the same way.

When you tap **Update**, Lune downloads the new version and opens Android's installer. The first time, Android asks you to allow Lune to **install unknown apps**: allow it, go back, and tap **Install**. Your places and settings are kept. Lune won't update during a trip, because installing restarts the app.

## 8. Test it on your phone

Before trusting Lune on a real commute, try these:

1. **Walking test:** make a map pin about 1 km from home with "Wake me 0.5 km before". Start a trip and walk toward it. The alarm should go off about 500 m away.
2. **Silent mode:** turn on silent mode and Do Not Disturb, then repeat test 1. It should still vibrate, and ring after 20 s.
3. **Earbuds:** with earbuds connected, the sound should play only in the earbuds, then move to the speaker after 45 s if you don't tap "I'm awake".
4. **Backup timer:** start a trip with a 2-minute backup timer, then swipe Lune away from recent apps. The alarm should still fire.
5. **Real trip:** take a real RER trip to School or Work and note how many minutes before your stop the alarm fired.
6. **Battery:** the day after a day with no trips, check Settings → Battery. Lune should show no usage.
7. **Update:** merge any change into `main`, wait for the build, then open Lune. The home screen should offer the new version, and after installing it, **Settings → Updates** shows the new build number.

## For developers

- `core/transit/`: the Navitia client and parsers, live vehicle position estimates, favourites; `core/history/`: trip history and stats.
- `core/`: all the trip logic in plain Kotlin, with unit tests. Run them with `./gradlew :core:test` (no Android SDK needed).
- `app/`: the Android app (Jetpack Compose). It builds only where an Android SDK is installed (`ANDROID_HOME`): `./gradlew :app:assembleDebug`.
- `tools/gtfs/`: the GTFS → `rer_network.json` builder. Run its tests with `python -m pytest -q`.
- Fonts: Sora and Inter, under the SIL Open Font License (see `app/licenses/`).
