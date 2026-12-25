package df.root;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.lang.reflect.Method;

/**
 * Observation-only OTA / vbmeta / Epoch Lease drift detector.
 * Never mutates BootGuard pause state or autostart settings.
 */
final class OtaGuard {
    private static final String KEY_VBMETA_DIGEST = "ota_last_vbmeta_digest";
    private static final String KEY_SLOT_SUFFIX = "ota_last_slot_suffix";

    static final class Observation {
        final boolean driftDetected;
        final String summary;

        Observation(boolean driftDetected, String summary) {
            this.driftDetected = driftDetected;
            this.summary = summary;
        }
    }

    static Observation observe(Context deCtx) {
        if (deCtx == null) return new Observation(false, "");
        String leasedEpoch = BootGuard.getLeasedEpoch(deCtx);
        String currentEpoch = BootGuard.getCurrentEpoch();
        boolean epochDiff = !leasedEpoch.isEmpty() && !leasedEpoch.equals(currentEpoch);

        SharedPreferences p = deCtx.getSharedPreferences(BootGuard.PREFS_GUARD, Context.MODE_PRIVATE);
        String vbmetaNow = getSystemProperty("ro.boot.vbmeta.digest");
        String slotNow = getSystemProperty("ro.boot.slot_suffix");

        String vbmetaSaved = p.getString(KEY_VBMETA_DIGEST, "");
        String slotSaved = p.getString(KEY_SLOT_SUFFIX, "");

        boolean vbmetaChanged = !vbmetaNow.isEmpty() && !vbmetaSaved.isEmpty() && !vbmetaNow.equals(vbmetaSaved);
        boolean slotChanged = !slotNow.isEmpty() && !slotSaved.isEmpty() && !slotNow.equals(slotSaved);

        if (vbmetaSaved.isEmpty() && !vbmetaNow.isEmpty()) {
            p.edit().putString(KEY_VBMETA_DIGEST, vbmetaNow).apply();
        }
        if (slotSaved.isEmpty() && !slotNow.isEmpty()) {
            p.edit().putString(KEY_SLOT_SUFFIX, slotNow).apply();
        }

        if (!epochDiff && !vbmetaChanged && !slotChanged) {
            return new Observation(false, "");
        }
        StringBuilder sb = new StringBuilder();
        if (epochDiff) {
            sb.append(GuardCore.epochDeltaSummary(leasedEpoch, currentEpoch));
        }
        if (vbmetaChanged) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("vbmeta");
        }
        if (slotChanged) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("slot ").append(slotSaved).append("→").append(slotNow);
        }
        if (sb.length() == 0) {
            sb.append(Build.FINGERPRINT);
        }
        return new Observation(true, sb.toString());
    }

    private static String getSystemProperty(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            Object val = get.invoke(null, key, "");
            return val instanceof String ? ((String) val).trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }
}
