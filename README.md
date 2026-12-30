# C5 branch of Google Maps Automotive patches

The `c5` branch targets **Maps Automotive 26.11.300005.E** (1068917791) on the Omoda C5 (Desay SV, Android 11, arm64) with Morphe MicroG 8.0.1. It builds on [fangkampanat v0.3.1](https://github.com/fangkampanat/google-maps-automotive-patches/releases/tag/v0.3.1).

**0.3.1-c5.5 is a test build pending vehicle testing.** For Maps 26.10.120003.E, use the [v0.2.5-c5.5 release](https://github.com/thititongumpun/google-maps-automotive-patches/releases/tag/v0.2.5-c5.5).

On an Android 11 emulator, the upgrade from 26.10 kept the same Android UID and first install time. Maps opened successfully on two cold starts. An earlier signed-in run with simulated GPS showed the map, route and EV badges, and delivered the destination to C5 App. Lane data, live vehicle readings and audible guidance still need verification on the car.

Changes from upstream v0.3.1:
- Car battery comes from the C5 App content provider (`app.ojapp`) instead of BYD's, with the outside temperature and the kilometres per 1% from C5 App's own trips when it sends them; on the C5 nothing is written to the Google account.
- Distance unit is kilometres when the car is not a BYD (the C5 reports a unit Maps reads as miles).
- The guided destination and route line are broadcast to C5 App (`app.ojapp.MAPS_GUIDE`), for the instrument-cluster map.
- The cluster navigation state Maps builds for the car (next steps, distances, lanes) is built without the `CAR_NAVIGATION_MANAGER` permission and broadcast to C5 App; nothing is sent to the car.
- Guidance without ducking: a switch in Settings (off by default) that keeps the music at its volume while Maps speaks a direction. Not yet tested in the car: without the request the head unit may also keep its navigation sound channel closed, so check that directions are heard before relying on it.
- Tunnel arrow also counts the speed Maps gets from the head unit's own `android.car` (a BYD has none). It counts only while it matches GPS (about 15 s above 20 km/h first). The text in the Position and arrow row shows it. Not yet confirmed that the C5 sends it.
- Charging-station badges drawn over the map, coloured by operator (own colours and short names, no logos). The station list comes from C5 App (`content://app.ojapp.battery/ev`, TomTom's stations around the car, fetched by C5 App); no station data is in this repository. Shown while C5 App's charging-station switch is on. Needs an account signed in to MicroG-RE: signed out, Google refuses Maps' requests, so the map stays grey and no badge shows.
- Free chargers on those badges (`PTT 120 2/4` = 2 of 4 DC plugs free), for the three nearest DC stations that report it; most stations report nothing. C5 App asks at most once in 2 minutes. Not yet tested in the car.
- A tap on a badge asks Maps for the route there; drags, pinches and long presses that start on a badge go to Maps as before (a long press opens Maps' own page for that point). Maps shows the route and starts by itself after a few seconds; during guidance it adds the station as the next stop the same way and keeps the destination. Maps may show the name of a neighbouring place, and warn that it is closed. Tested on the emulator, not yet in the car.
- A music card on the centre map: cover, title, artist, time bar, previous, play or pause and next for the Spotify or YouTube Music session C5 App reports (`content://app.ojapp.music`, C5 App needs notification access). A Music card row in Maps' Settings shows it on the right (the default: under the search box; during guidance folded beside the trip card, within the driver's reach), on the left (above the speed and battery) or not at all. It folds to a small card, hides without a song, stays clear of Maps' own cards and reads left to right on a car that mirrors its apps. Needs the C5 App build that has this provider; with an older one there is no card. Not yet tested in the car.
- The car's speed beside the battery on the map, from C5 App (`content://app.ojapp.battery/speed`) while it records a trip. Only shown; Maps' own position does not use it. Not yet tested in the car.
- DC charging curves for the C5 in Maps' energy model: upstream's generic shape with a 110 kW peak, which gives the maker's 28 minutes for 30-80%. Not measured on this car.

In Car battery, Range by speed estimates kilometres at 80–120 km/h from a C5 App reading up to 30 seconds old. Choose 0, 5, 10, 15 or 20% to keep. This only changes the table. Maps routing and arrival settings stay unchanged.

The C5 estimate assumes a level road, steady speed, 61.05 kWh capacity, 90% drivetrain efficiency and 1 kW for A/C and accessories. These values come from the spec sheet and plain physics and were not fitted to the car. Checked against car logs from November and December 2026: over ten stretches averaging 79–115 km/h (67 km in total), the formula gave about 4% more energy use than the battery percentage showed. Single stretches ranged from 12% too low to 27% too high, and one more was left out because its battery reading barely moved. The logs hold about one reading a minute, so this is a rough check. Mixed driving with stops used about 15% more than the steady-speed formula. Wind, hills, temperature and battery wear can reduce actual range.

Build: `sh gradlew buildAndroid` (Java 21, Android SDK, `GITHUB_ACTOR` / `GITHUB_TOKEN` with `read:packages`). Output `patches/build/libs/patches-<version>.mpp`.
For the next Maps version, branch from `c5`. Compare changes with [upstream main](https://github.com/fangkampanat/google-maps-automotive-patches/tree/main). GPL-3: keep `LICENSE` and `NOTICE`. Supply your own Maps APK. This repository distributes only patches.

---

# Google Maps Automotive for MicroG on BYD cars

Google Maps Automotive on a BYD DiLink 3 head unit (Android 10) with [Morphe MicroG 8.0.1](https://github.com/MorpheApp/MicroG-RE/releases/tag/8.0.1). The patched app, **Maps**, installs alongside phone Google Maps. This repository publishes `.mpp` bundles only; bring your own original APK.

[BYD Files](https://tryy.cc/byd), PIN: 344993

![The patched Maps on a BYD Dolphin during guidance: a 3D Dolphin instead of the arrow, the car's speed (38 km/h) and battery (46%) at the bottom left, and the arrival in 13 min (6.8 km, 14:32) with 46% battery](docs/byd-141940.webp)

## Features

### Screen

- **Display size**: Makes everything in Maps smaller or larger with − and +, for example to fit split screen.
- **Language**: English or Thai for this app, whatever the head unit's language.
- **Driver side**: Puts Maps' cards on the driver's side.
- **Day/night colors**: By headlights, by time (18:00 to 06:00 by default) or the head unit's own mode.
- **3D buildings** in the map layer menu.
- **Speed limits**: Maps' speed limit sign also shows without guidance, where Google's map data has a limit (few on Thai roads so far).
- **Home and Work** replace the third and fourth icons under the search box. Tap one to start the route to the place saved in your Google account.
- **Search card starts collapsed**, off by default (choose it in Morphe Desktop): The search card opens with only the search box.
- **Vehicle icon**: A 3D car on the map instead of the arrow: a BYD Dolphin, Atto 3, Seal or Sealion 7, or Google's car, SUV or truck. The one you choose is downloaded once (up to 0.3 MB): BYD cars from this project's server, the others from Google. The arrow is the default.
- **Floating window**: During guidance, when the camera, another app or Home covers Maps, a small window shows the next turn, the map and the arrival time. On BYD it shows only in D, and after P, R or N only once the car has been in D for 30 seconds, so it never covers the rear camera. After you start guidance, keep Maps open for about 10 seconds, or about 30 while driving, so the window can get ready. It needs "Display over other apps", which the Floating window row in Maps' Settings opens. If the window doesn't show on Android 12 or newer, turn on "Use picture-in-picture" in that row.
- **Cluster map**: If Maps also draws a map on the instrument cluster, it uses the main map's colors and layers.
- **HUD and instrument cluster**, off by default: During guidance, the next turn on the head-up display, and BYD's turn card or Google's map on the instrument cluster. Its row in Settings shows only on BYD cars that let apps do this. Made for the Sealion 7, not tested on a car yet.

### BYD battery (EV)

- Battery on arrival from the car's own reading (read-only), with BYD's energy table adjusted to your car from guided routes.
- On cars with BYD's energy table, **Range by speed** estimates how far you can go at 80, 90, 100, 110 and 120 km/h (50 to 70 mph when Maps shows miles) before the battery is down to the level you choose. An asterisk marks estimates from BYD's model when there's too little trip data at that speed.
- **Battery icon**: The battery on arrival and at chargers shows as a number inside a battery, colored by level, and the map shows the car's speed and battery.
- **Charging stations**: Choose your charging networks under EV payment filters in Maps' Settings. A station's page also shows the networks it takes and how to find the charger. All of this shows only where Google has the data.
- Choose the battery to arrive with at charging stops, choose whether Maps adds charging stops, and see the battery health.
- Charging times from your car's own fast-charging power: learned from DC charges with Maps open, or picked in the battery dialog.
- **Battery on the phone**, on by default: Maps sends the battery percentage and this car's energy model (capacity, weight, consumption, charging curves, outside temperature) to your Google account, so Google Maps on your phone can show the battery. A switch in the BYD battery dialog turns it off.
- **Plug-in hybrids** on DiLink 3 get the battery and fuel level only, on the map and in the BYD battery dialog. Maps can't calculate the battery on arrival for a car that also uses fuel.
- **BYD's trip log**: Maps reads the car's trip log, so a new install starts from the car's real consumption. Without "Do it now", tap **Allow** on the card in the BYD battery dialog, then on Android's prompt.

### More

- **Send to car** from phone Google Maps on the same Google account, with a status check. Navigation to a place you send starts by itself after 10 seconds; the Send to car row in Settings turns that off.
- **BYD navigation volume** for spoken directions.
- **BYD motion sensors**: On cars with the Dolphin's, the Seal's or the Sealion 7's sensors, Maps uses the car's gyro, accelerometer and speed to place the arrow between GPS fixes.
- **Even map motion**: Maps shows its map frames at even intervals, so the map moves with fewer small jerks.
- **Position and arrow**: The arrow is steadier while you drive, stop and go through tunnels. On Android 10, GPS keeps working while another app covers Maps during guidance. Each is a switch in one Settings row.
- **Stuck position fix**: Maps starts from the car's GPS position, not from the place where it was last parked. If the arrow still stays far from the car while you're parked, Maps works out its position again after about 10 seconds.
- **Google account**: Choose which Morphe MicroG account Maps uses.
- **Traffic delay and trip bar**, off by default (turn each part on in Settings): "(+N min)" after the travel time shows the delay from traffic, and a bar in the trip box or beside the map shows the trip. Slow stretches and long waits are orange or red on the bar and on the route line.
- **Navigation speech**: When Google's online voice has no prompt ready, Maps uses the head unit's voice, so you still hear street names.
- **Updates**: A daily check for a new release, on by default. It sends only the patches version. Maps from the ready-made APK in BYD Files can install the next release after you confirm.
- **Report Maps** icon for problem reports, and a safe mode.

Most features have a row in Maps' Settings. All patches except Search card starts collapsed are on by default; only that set is tested.

## Tested

Tested on a BYD Dolphin (DiLink 3.0, Android 10) with Morphe MicroG 8.0.1.

- Other BYD models, DiLink 5 and Android 11 or newer are untested.
- BYD battery starts on for every BYD on DiLink 3 that has BYD's energy tables. If the car's own data is too far from its table, or the car refuses the battery readings, it starts off and the dialog says why. On DiLink 5 it starts off.
- Plug-in hybrids are untested.

## Requirements

- [Morphe Desktop](https://github.com/MorpheApp/morphe-desktop) 2.2.0 or newer, with Java 21
- The original **Google Maps (Android Automotive) 26.11.300005.E** APK (version code `1068917791`), for example from APKMirror. Other versions can't be patched.
- An ARM64 BYD head unit with Android 10 or newer, 4 KiB memory pages and wireless ADB on. For Android 9, use the last [0.2.x release](https://github.com/fangkampanat/google-maps-automotive-patches/releases) with Maps 26.10.120003.E and [MicroG-RE 7.6.0](https://github.com/MorpheApp/MicroG-RE/releases/tag/7.6.0).

## Install

### 1. Morphe MicroG on the head unit

1. Install `microg-8.0.1-icon-arm64-v8a.apk` from [Morphe MicroG 8.0.1](https://github.com/MorpheApp/MicroG-RE/releases/tag/8.0.1). If you have MicroG-RE 7, don't uninstall it first.
2. Turn OFF **Morphe MicroG** in BYD's **Disable Autostart**.
3. Open Morphe MicroG. If you had MicroG-RE 7, it copies your account; otherwise sign in.
4. For Send to car, turn on **Cloud messaging** and keep **Device registration** on.
5. For voice guidance, install [Google TTS for MicroG](https://github.com/fangkampanat/google-tts-microg) and download your voices.

### 2. Patch in Morphe Desktop

1. Add this repository as a **Remote** source and turn off other sources for Google Maps:

   ```text
   https://github.com/fangkampanat/google-maps-automotive-patches
   ```

2. Turn on **Settings › Advanced › Expert mode**.
3. Drop the original APK onto **Drop APK here** and click **Continue**.
4. Optional: To rename the app, set **App name** under **Configure options** of "Google Maps Automotive for MicroG".
5. Click **Patch**. Leave **Continue on error** off, and don't patch in a synced folder such as Google Drive.

### 3. Maps on the head unit

1. Install the result and start **Maps**. Allow every permission Android asks for.
2. When Maps shows "Morphe MicroG needs a setting", tap **Do it now**, tick "Always allow" on Android's prompt and tap **Allow**. Without it, Morphe MicroG stops sending your location to Maps on DiLink 3.
3. For Send to car while Maps is closed, turn OFF **Maps** in BYD's **Disable Autostart**. BYD turns it back on after each install or update.

## Reporting problems

1. Open the red **Report Maps** icon and tap **Send**. If the app hangs on a grey screen, send the report before you restart the head unit.
2. Tap **QR code to talk** and scan it with your phone. On that page you can add details and read the developer's reply. You get no notification, so open the page again later.

Only the latest release can send reports. The release before it can still send them for 3 days.

Reports leave out your location, e-mail, VIN and push tokens, and are deleted after 14 days. If no report can be sent, attach the crash file from `/sdcard/Documents/Morphe/` to an [issue](https://github.com/fangkampanat/google-maps-automotive-patches/issues).

**Safe mode**: After two crashes within 10 minutes, the app starts with its extra features off. Turn them back on one at a time in Report Maps to find the one that crashes.

## Patches list

<!-- PATCHES_START -->
v0.3.1-c5.5 (test build) · 28 patches

Eligible versions: 26.11.300005.E.

| Patch | Description | Options |
| --- | --- | --- |
| 3D buildings | Adds Maps' own 3D buildings to the map layers. Google hides them in this app. The cluster map shows them only when you turn them on. |  |
| BYD GPS interval | On BYD DiLink 3 (Android 10), asks for GPS every 500 ms instead of every 100 ms. The car delivers a fix every 500 ms either way. |  |
| BYD battery (EV) | Feeds the BYD battery into Maps' EV routing (battery on arrival, chargers). On by default on DiLink 3 cars with BYD's energy tables, unless the car's own data is too far from the table; off on DiLink 5. A plug-in hybrid on DiLink 3 gets its battery and fuel level only, as Maps can't calculate the battery on arrival for a car that also uses fuel. A Settings row turns it on or off and sets the battery to arrive with at charging stops and at the destination, whether Maps adds charging stops by itself, and the car's fastest DC charging for the charging times (Auto learns it from the car's DC charges). By default Maps also sends the battery percentage and this car's energy model to your Google account, so Google Maps on your phone can show the battery; a switch there turns that off. |  |
| BYD location flicker fix | Holds back BYD's brief location off/on flips for up to 3 s, so Maps does not flash its location lockout. |  |
| BYD motion sensors | On BYD cars with the Dolphin's, the Seal's or the Sealion 7's motion sensors, Maps' dead reckoning between GPS fixes uses the car's gyroscope, accelerometer and speed (on DiLink 3 the speed needs BYD battery on). Tested on a Dolphin, a Seal and a Sealion 7. |  |
| BYD navigation volume | Plays Maps' spoken directions on BYD's navigation volume instead of the media volume. |  |
| Battery icon | Shows the battery on arrival and at chargers as a horizontal battery with the percentage inside, green, yellow or red by level, where Maps shows the percentage beside its battery icon (guidance card, stops, search results). On BYD the map also shows the car's speed and battery, and a plug-in hybrid's fuel level, in a bottom corner. A Battery icon row in Settings switches back to Maps' icon, moves the speed and battery to the top or turns them off. |  |
| Charging networks and station details | Turns on parts of Maps that Google keeps off on some cars: choosing your charging networks (EV payment filters in Settings), the networks a station takes, and how to find the charger, with photos. Each shows only where Google has the data. |  |
| Even map motion | Shows the map's frames at even intervals, so the map and the floating window move with fewer small jerks. A frame may come up to 0.03 s later. |  |
| Floating Maps window | Shows the next turn, the map and the arrival time in a small window at the bottom right during guidance, when the camera, another app or Home covers Maps. Tap the window to open Maps; drag it to move it, or drag its top-left corner to resize it. On BYD it shows only in D; after P, R or N it comes back after 30 s in D. It needs "Display over other apps"; its Settings row opens that page, turns the window on or off, keeps it off Home and sets its size and opacity. |  |
| Google Maps Automotive for MicroG | Runs Google Maps for Android Automotive on Android 10 with Morphe MicroG 8.0.1, named "Maps" unless the App name option says otherwise. Adds display size, language, driver side and day/night color settings, a problem report, an update check and a safe mode. The cluster map uses the main map's colors and satellite layer. | • App name |
| Google account switch | Choose which Morphe MicroG account Maps uses, in a Google account row in Settings. Another app signed with your key, or adb, can switch it with the broadcast app.morphe.mapsautomotive.SWITCH_ACCOUNT or app.morphe.android.apps.maps.automotive.SWITCH_ACCOUNT sent to Maps' package. |  |
| Guidance without ducking | Omoda C5 only: keeps the music at its volume while Maps speaks a direction. Off by default: turn it on in the Keep music volume during directions row in Settings. |  |
| HUD and instrument cluster | For BYD cars with a head-up display or an instrument cluster that takes navigation from apps (known from a Sealion 7, not tested on one yet). During guidance: the next turn on the HUD, and BYD's turn card or Google's map on the cluster. Off by default: choose in the HUD and instrument cluster row in Settings, which other cars do not show. |  |
| Home and Work shortcuts | Turns the third and fourth icons under the search box into Home and Work, but keeps a charging or gas station icon there. Tap Home or Work to start the route to the place saved in your Google account. |  |
| Location in the background | On Android 10, keeps Maps' GPS working while another app covers Maps during guidance or with Maps in a launcher's frame, with a notification. A switch in the Position and arrow row in Settings. |  |
| Navigation speech | Lets Maps use the head unit's text-to-speech voice for spoken directions when Google's online voice has none ready, so you hear street names instead of short canned prompts. |  |
| Position priority | Starts Maps' position and guidance threads at a higher CPU priority, so the arrow doesn't fall behind while another app keeps the head unit busy. A switch in the Position and arrow row in Settings. |  |
| Search card starts collapsed | The home screen's search card opens collapsed to the search box; the chevron expands it. |  |
| Send to car | Lets phone Maps send a trip to the head unit through Morphe MicroG (push routes, the notification service identity and maps.app.goo.gl links). A sent trip opens on the display Maps is on, so Maps stays in a launcher's map frame, and navigation starts by itself 10 seconds later. Adds a Send to car row in Settings: a status check, the car's name in phone Maps (default "Vehicle 1") and the switch for that start. |  |
| Smooth arrow | Stops the arrow from jumping back while driving or stopping: it aims at where the car is now, not where a late position put it. A switch in the Position and arrow row in Settings. |  |
| Speed limits | Shows Maps' own speed limit sign also without guidance, on every road where Google's map data has a limit. Google turns it on for this app only in some countries. |  |
| Stuck position fix | Keeps Maps from starting at an old place: with a good GPS fix it leaves out the position it saved when the car last stopped. If the arrow still stays more than 200 m from GPS while the car is parked, Maps works out its position again. |  |
| Traffic delay and trip bar | While navigating, shows "(+N min)" after the travel time when traffic adds to it, and a trip progress bar in the trip box or beside the map. Slow stretches and long waits are orange or red on the bar and on the route line. Off by default: turn each part on in the Traffic delay and trip bar row in Settings. Tested on a Dolphin and a Seal. |  |
| Tunnel arrow | In tunnels, keeps the arrow normal (no grey arrow, no "Searching for GPS") for up to 3 minutes while Maps gets the car's speed from BYD motion sensors. A switch in the Position and arrow row in Settings. |  |
| Tunnel rhythm | Without GPS (tunnels), Maps places the arrow about every second instead of every 1.5-2 s. A switch in the Position and arrow row in Settings. |  |
| Vehicle icon | Adds a Vehicle icon row to Settings: a BYD car, or Google's 3D car, SUV or truck, on the map instead of the arrow. The arrow stays until you choose one, and whenever Maps can't show the icon. |  |
| Zoom buttons | Hides the + and - buttons beside the map and moves the arrival time card to the edge, so more of the map shows. The Zoom buttons row in Settings brings the buttons back or leaves the card where it was. |  |

<!-- PATCHES_END -->

## Credits and license

Built on [Morphe](https://github.com/MorpheApp) and [Morphe MicroG](https://github.com/MorpheApp/MicroG-RE). The project is unofficial and not endorsed by Google, BYD or Morphe. Source code is licensed under [GPL-3.0](LICENSE); preserve [NOTICE](NOTICE). Build instructions: [docs/build-setup.md](docs/build-setup.md).

Many features came from BYD owners' pull requests (Seal, Atto 3 and Yuan Up).

Base pull requests for this fork on `c5`.
