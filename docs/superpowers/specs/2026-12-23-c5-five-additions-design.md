# C5: five additions of our own (owner 2026-12-23: "do all of it")

Order and limits are those listed to the owner. Repos: this one (0.2.5-c5.2) and C5 App (`feat/maps-battery-badges`).

1. **Arrival % check.** Maps already logs `C5 energy forecast: …` (energy, km, minutes; no place). C5 App keeps one such line a
   minute in its `maps` log rows, with the battery % at that moment. Nothing is shown and the model is not changed: that waits for data.
2. **DC charging time.** The C5 model gets charging curves from upstream's `BydDcCurve` (generic shape). Peak 110 kW, chosen because
   it gives 28 min for 30-80%, the maker's figure; not measured on this car. 80 kW, sent as the maximum until now, gives 38 min.
   Upstream's safe-mode switch "DC charging" turns it off; a failure to build sends the model without curves.
3. **Speed on the map.** `content://app.ojapp.battery/speed` answers the dashboard speed C5 App holds during a trip. Maps' existing
   pill shows it beside the battery. No reading = battery alone. Only the pill uses it: not dead reckoning, not the floating window.
4. **Free chargers.** C5 App adds `free/total` to the label of up to the 3 nearest DC stations that have an availability id at TomTom (`PTT 120 2/4`; 2 of 15 had one in a Bangkok check). At most one request
   each 2 minutes, a figure is refreshed after 5 minutes and dropped after 10. The Worker's shared cap (300 a day) stays.
5. **Tap a badge to navigate.** A tap sends a Maps directions URL with `dir_action=navigate`. `google.navigation:q=` sent the car to the middle of the
   subdistrict instead of the station (Windows emulator, 2026-12-23). Drags, pinches and
   long presses that begin on a badge still reach the map.

Old and new versions of the two apps keep working together. Approaches rejected: scaling the energy model now (upstream measured
that Maps adds its own overhead, so the missing A/C and losses may already be counted); availability for every badge (request cap);
a dialog on tap (more to read while driving).
