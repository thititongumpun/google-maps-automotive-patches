# C5 battery card: km per 1% and outside temperature (approved 2026-12-23)

## Intent
On the Omoda C5 (Desay SV head unit, Android 11) the "Car battery" dialog in patched Google Maps shows "per 1%: learning"
forever and hides Battery health, Battery temp. and Outside. The owner wants those boxes filled, as BYD owners have.

## Repos
- Maps patches: this repository, on top of the merged v0.2.5 (0.2.5-c5.1).
  Java in `extensions/automotive/src/main/java/app/morphe/extension/mapsautomotive/patches/`.
- C5 App: `ojapp` (private), branch `feat/maps-battery-badges`. Kotlin in `app/src/main/java/app/ojapp/`.

## How it works today
- Maps: `BydBatteryPatch.pollC5` polls `C5BatterySource`, which queries `content://app.ojapp.battery/soc` (columns `soc`, `elapsed`).
  It does not set `sampleOutsideC`, `sampleHealthRaw` or `sampleTemperatures`; BYD learning never runs on the C5, so
  `kmPerPercent` returns NaN and the box says "learning".
- C5 App: `BatteryProvider.query` answers that row to the Maps package only. `Telemetry.outC` holds the outside temperature
  (CarInfo 327690/19, raw / 2 - 56; the scale comes from one dash reading; owner confirmed the feature works).
  `TripStore.learnedAvg(trips)` gives (kWh/100 km, confidence) from the newest trips until 150 km; confidence is 0 below
  20 km or 4 % used.
- Car probe on 2026-11-30: 327682/25 ("battery health", name guessed from decompiled code) answered 0. 327682/83 = 62 and
  327684/100 = 4 (battery / VCU temperature candidates), no known scale. The 12 V battery voltage is read and is a different battery.

## Change
1. C5 App, `BatteryProvider`: the `soc` row gets two nullable columns (`arrayOf<Any?>`).
   - `outside_c`: read from the car (327690/19, `Telemetry.tempC`) beside the SOC read, not from `Telemetry.outC`, which is empty in a
     provider-only process and has no age. It never delays or drops the SOC: a late answer is served by the next query (Maps asks every
     10 s) for up to 30 s, so the box does not blink; no answer or an empty one gives null.
   - `km_per_pct`: `TripStore.PACK_KWH / learnedAvg.first` (= km / % used; the pack size cancels), only with confidence > 0
     (more than 20 km and at least 4 % used). From `TripRecorder.learnedAvg`; when that is empty, computed from the stored trips
     once per process, not at every poll.
2. Maps, `C5BatterySource`: both columns optional (`getColumnIndex` >= 0 and not `isNull`: a null cell reads as 0, and 0 C is valid).
   Accept -40..70 C (rounded to a whole degree) and 0.5..20 km. Anything else = unknown.
3. Maps, `pollC5`: writes both fields at every reading, unknown included, so no old value stays.
4. Maps, `kmPerPercent`: returns the C5 value on the C5, so the box and the problem report agree.
5. Battery health and battery temperature stay hidden.
6. Not changed: energy model, routing, arrival %, range-by-speed table, BYD behaviour. Old/new app pairs keep working.

## Tests (first)
- C5 App: row with both values, with either null, SOC kept when the temperature is missing; km per 1% from trips, null at low confidence.
- Maps: both columns, missing columns, null cells (not 0), out of range, value then unknown clears.

## Known limits
- A trip that charged with the car left in READY and still ended lower can raise km per 1%. Left as is: the consumption filter drops
  the large cases, the 150 km window dilutes the rest, and changing the trip filter would also change the arrival %.
- The outside temperature scale rests on one comparison point.

## Approaches
- A (proposed): C5 App computes from its trip history; Maps only displays.
- B: run BYD's learner on the C5: needs mileage and power signals the C5 branch does not feed, and starts from nothing.
- C: Maps shows `61.05 kWh / model Wh per km`: no real data from this car, so it would look measured when it is not.
