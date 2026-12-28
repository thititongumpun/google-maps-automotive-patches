# Spoken directions without lowering the music (approved by the owner 2026-12-22)

Reviewed 2026-12-22 by Gemini Neon, GPT-6.3 Astra and Claude Fable 5.2. All three: build with changes. Their changes are in.

## Goal

On the owner's Omoda C5 (Desay SV head unit, Android 11, `android.car`), the music gets quieter each time Maps speaks a
direction. The owner wants a switch that keeps the music at its volume while Maps speaks.

## Facts (Maps Automotive 26.10.120003.E, from its dex)

- One method (`xja.g` in this version) makes the only audio focus request, through a synthetic bridge to
  `AudioManager.requestAudioFocus(AudioFocusRequest)`. It returns whether the result is 1 (granted); on false the prompt
  ends without playing.
- Usage by prompt type: 12 (navigation guidance), 16 (assistant), 10 (notification event) or 0.
- Gain: 3 (GAIN_TRANSIENT_MAY_DUCK) or 4 (GAIN_TRANSIENT_EXCLUSIVE), by a flag of the prompt type. GUIDANCE, LANE_ADVICE
  and TRAFFIC_REPORT ask for usage 12 with gain 3; DING_ONLY_GUIDANCE for usage 12 with gain 4; RESPONSE for usage 16
  with gain 4. One other path always asks for gain 4.
- After the focus request Maps checks for a call: `TelephonyManager.getCallState()` below Android 12, else
  `AudioManager.getMode()`. That code is not touched.
- Maps abandons the stored request after the prompt. Losing focus stops the prompt.

## Facts (car log 2026-12-04, phone Maps, not Maps Automotive)

- The focus request lowers the music, before playback: request at 08:30:21.500, `Media_Vol` 5 at 21.519, navigation
  output starts at 21.58. After the abandon at 26.800, `Media_Vol` is 9 again at 26.814.
- The same request also opens the DSP's navigation channel (`channel type is navi, channel state 1`) and sets
  `Center_Amp_Mute` to 0. Whether directions are audible without that is unknown: this decides the feature.

## Design

1. New patch "Guidance without ducking". It finds the one call that reaches
   `AudioManager.requestAudioFocus(AudioFocusRequest)`, directly or through a synthetic bridge, by what it calls and not
   by obfuscated names, and sends it to `GuidanceFocus.request(AudioManager, AudioFocusRequest): int`. None or more than
   one: the patch fails. The abandon call is not changed.
2. `GuidanceFocus.request` returns `AUDIOFOCUS_REQUEST_GRANTED` without asking the system only when all of these hold:
   the car is a C5 (`C5BatterySource.wanted`), SafeMode allows it, the switch is on, usage is 12, gain is 3,
   `AudioManager.getMode()` is `MODE_NORMAL`, and `TelephonyManager.getCallState()` is idle.
   Otherwise, and on any error in these checks, it makes the real request exactly once, outside the try block, so its
   result or exception reaches Maps unchanged.
3. Mixed prompts: all requests use one listener (`xja` itself), and Android identifies a focus client by its listener. So
   abandoning a skipped request also releases an earlier real one, and the wrapper keeps no state.
4. A switch in Maps' Settings, C5 only, off by default, read at each prompt so it works without a restart. A `SafeMode`
   entry and a line in the problem report, like the other features.
5. The decision is a pure function, unit tested: each condition on its own, null attributes, a failing check, one real
   request on fallback, denied result and exception passed on. Then a patch run on the original APK, checking that
   exactly one call changed and the abandon call did not.

The first build has the switch instead of a hard-coded skip: without a cable, a hard-coded build that silences the
directions could not be turned off in the car.

## Car check (parked first; go / no-go)

1. Switch on: the direction is heard from its first word, with music and with nothing playing. If not, switch it off:
   the feature is dropped or needs another way.
2. The music keeps its volume. Switch off: it gets quieter as before, and comes back.
3. Radio, Bluetooth and CarPlay as the music source.
4. Bluetooth and CarPlay calls, Siri and the car's assistant, before and during a direction.
5. The volume knob while Maps speaks.
6. Several directions in a row, and the switch changed during one.

## Known limits

- Loud music can cover the directions.
- Without focus, a call or an assistant that starts during a direction does not stop it, and Maps also speaks where the
  head unit would have refused.
- The volume knob may change the music, not the direction's volume, while Maps speaks.
- Assistant answers and prompts that ask for exclusive focus behave as before.
