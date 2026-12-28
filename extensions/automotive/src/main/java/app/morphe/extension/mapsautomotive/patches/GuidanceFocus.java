package app.morphe.extension.mapsautomotive.patches;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.telephony.TelephonyManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

import app.morphe.extension.shared.Utils;

/**
 * Guidance without ducking (patch "Guidance without ducking", switch "guidance_no_duck"; not in upstream, 2026-12-22).
 * <p>
 * Maps asks for audio focus before every prompt. On the Omoda C5 that request itself turns the music down (car log
 * 2026-12-04: Media_Vol 9 to 5 before the voice starts, back to 9 when Maps abandons it). While the owner's switch is
 * on, a spoken direction that asks others to duck gets "granted" without the car being asked. Every other request goes
 * to the car: other prompt types, exclusive focus, during a call, other cars, and when a check fails.
 * <p>
 * Maps abandons the request afterwards either way. All its requests share one listener, by which Android tells them
 * apart, so abandoning a skipped request also releases an earlier real one.
 * The same request opens the C5's navigation sound channel; whether directions are heard without it is not known until
 * the car test, so the switch is off by default.
 */
@SuppressWarnings("unused")
public final class GuidanceFocus {
    private static final String TAG = "MorpheGuidanceFocus";
    private static final String PREFS = "morphe_guidance_focus", KEY_ON = "on";
    private static volatile int skipped, asked;

    private GuidanceFocus() {
    }

    /** Injection point: in place of Maps' AudioManager.requestAudioFocus(AudioFocusRequest). */
    public static int request(AudioManager audio, AudioFocusRequest request) {
        int answer = decide(() -> skips(audio, request), () -> audio.requestAudioFocus(request));
        try {
            if (Utils.isContextSet()) ReportBuilder.saveSnapshot(Utils.getContext(), false);
        } catch (Throwable error) {
            // For the report only.
        }
        return answer;
    }

    /** Granted when [skip] says so; else, or when it fails, [car]'s own answer or exception, asked once. */
    static int decide(BooleanSupplier skip, IntSupplier car) {
        boolean skips = false;
        try {
            skips = skip.getAsBoolean();
        } catch (Throwable error) {
            try {
                ReportLog.w(TAG, "check failed, the car is asked", error);
            } catch (Throwable ignored) {
                // Unit tests have no Android log.
            }
        }
        if (skips) {
            skipped++;
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
        asked++;
        return car.getAsInt();
    }

    private static boolean skips(AudioManager audio, AudioFocusRequest request) {
        if (!Utils.isContextSet()) return false;
        Context context = Utils.getContext();
        boolean on = SafeMode.on(SafeMode.GUIDANCE_NO_DUCK) && chosen(context) && C5BatterySource.wanted(context);
        if (!on) return false;
        int usage = request.getAudioAttributes().getUsage(), gain = request.getFocusGain(), mode = audio.getMode();
        int call = context.getSystemService(TelephonyManager.class).getCallState();
        boolean skips = skips(true, usage, gain, mode, call);
        ReportLog.i(TAG, (skips ? "music kept: " : "car asked: ") + "usage " + usage + ", gain " + gain + ", mode " + mode
                + ", call " + call);
        return skips;
    }

    static boolean skips(boolean on, int usage, int gain, int mode, int call) {
        return on && usage == AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
                && gain == AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                && mode == AudioManager.MODE_NORMAL && call == TelephonyManager.CALL_STATE_IDLE;
    }

    private static boolean chosen(Context context) {
        return prefs(context).getBoolean(KEY_ON, false);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Injection point: the row title. */
    public static String getSettingsTitle(Context context) {
        return UiDensityPatch.isThai(context) ? "ไม่เบาเพลงตอนพูดนำทาง" : "Keep music volume during directions";
    }

    /** Injection point: the row subtitle. */
    public static String getSettingsSummary(Context context) {
        boolean thai = UiDensityPatch.isThai(context);
        String why = unavailable(context, thai);
        if (why != null) return why;
        return state(chosen(context), thai);
    }

    /** The row says the state, not an action. */
    private static String state(boolean on, boolean thai) {
        return on ? (thai ? "เปิดอยู่ · เพลงดังเท่าเดิม" : "On · music keeps its volume")
                : (thai ? "ปิดอยู่ · เพลงเบาลงตอนพูด" : "Off · music gets quieter");
    }

    /** Why the switch does nothing here, or null. */
    private static String unavailable(Context context, boolean thai) {
        if (!SafeMode.on(context, SafeMode.GUIDANCE_NO_DUCK)) {
            return (thai ? "ปิดชั่วคราว (เปิดคืนใน " : "Off for now (back on in ") + ReportPatch.reportPlace(context, thai) + ")";
        }
        return C5BatterySource.wanted(context) ? null : thai ? "ใช้ได้เฉพาะ Omoda C5 ที่มี C5 App" : "Omoda C5 with C5 App only";
    }

    /** Injection point: the row's click action. */
    public static Runnable getSettingsAction(Context context, View container) {
        return () -> show(context, container);
    }

    private static void show(Context context, View container) {
        Activity activity = UiDensityPatch.findActivity(context);
        if (activity == null && container != null) activity = UiDensityPatch.findActivity(container.getContext());
        if (activity == null || activity.isFinishing() || unavailable(activity, false) != null) return;
        Activity host = activity;
        boolean thai = UiDensityPatch.isThai(host);
        M3.Builder builder = new M3.Builder(host).setTitle(getSettingsTitle(host)).setMessage(thai
                ? "เพลงดังเท่าเดิมตอน Maps พูดนำทาง ถ้าไม่ได้ยินเสียงนำทาง ให้ปิดตัวเลือกนี้ มีผลตั้งแต่ประโยคถัดไป"
                : "Music keeps its volume while Maps speaks a direction. If you can't hear directions, turn this off. "
                + "Applies from the next direction.");
        // Radio rows: two plain buttons did not show which one is on (owner, 2026-12-22).
        boolean before = chosen(host);
        String[] labels = {thai ? "เปิด · เพลงดังเท่าเดิม" : "On · music keeps its volume",
                thai ? "ปิด · เพลงเบาลงตอนพูด" : "Off · music gets quieter"};
        builder.setSingleChoiceItems(labels, before ? 0 : 1, (dialog, which) -> {
                    dialog.dismiss();
                    if ((which == 0) != before) choose(host, container, which == 0);
                })
                .setNegativeButton(thai ? "ยกเลิก" : "Cancel", null)
                .show();
    }

    private static void choose(Activity host, View container, boolean on) {
        String before = getSettingsSummary(host), title = getSettingsTitle(host);
        prefs(host).edit().putBoolean(KEY_ON, on).apply();
        ReportLog.i(TAG, "switch -> " + (on ? "on" : "off"));
        ReportBuilder.saveSnapshot(host.getApplicationContext(), true);
        updateSummary(container != null ? container : host.getWindow().getDecorView(), title, before, getSettingsSummary(host));
    }

    // "On" and "Off" are other rows' subtitles too: only the text next to this row's title changes.
    private static boolean updateSummary(View view, String title, String before, String after) {
        if (!(view instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (updateSummary(group.getChildAt(i), title, before, after)) return true;
        }
        if (findText(group, title) == null) return false;
        TextView summary = findText(group, before);
        if (summary == null) return false;
        summary.setText(after);
        return true;
    }

    private static TextView findText(View view, String text) {
        if (view instanceof TextView) return text.contentEquals(((TextView) view).getText()) ? (TextView) view : null;
        if (!(view instanceof ViewGroup)) return null;
        for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            TextView found = findText(((ViewGroup) view).getChildAt(i), text);
            if (found != null) return found;
        }
        return null;
    }

    /** For the problem report (main process). */
    static JSONObject report(Context context) throws JSONException {
        return new JSONObject()
                .put("on", SafeMode.on(SafeMode.GUIDANCE_NO_DUCK) && chosen(context))
                .put("skipped", skipped)
                .put("asked", asked);
    }
}
