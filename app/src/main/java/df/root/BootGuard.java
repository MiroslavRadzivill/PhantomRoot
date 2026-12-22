package df.root;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Bootloop safety guard & SoftRebootGate.
 * - Counts at most one failed/unfinished attempt per hardware BOOT_COUNT
 *   so LOCKED_BOOT_COMPLETED + BOOT_COMPLETED cannot burn both failures in one boot.
 * - Clears pending state automatically if /dev/df is observed after a soft reboot.
 * - Auto-pauses Start-at-Boot after 2 consecutive failed/unfinished boots.
 */
final class BootGuard {
    static final String PREFS_GUARD = "phantomroot_guard";
    static final int MAX_CONSECUTIVE_FAILURES = 2;

    private static final String KEY_PENDING = "boot_pending";
    private static final String KEY_PENDING_BOOT = "boot_pending_boot_count";
    private static final String KEY_LAST_FAILED_BOOT = "last_failed_boot_count";
    private static final String KEY_LAST_ATTEMPT_BOOT = "last_attempt_boot_count";
    private static final String KEY_FAIL_COUNT = "boot_fail_count";
    private static final String KEY_PAUSED = "boot_paused";
    private static final String KEY_SOFT_REBOOT_BOOT_COUNT = "soft_reboot_boot_count";
    private static final String CHANNEL_ID = "phantomroot_safety";

    private static SharedPreferences prefs(Context deCtx) {
        return deCtx.getSharedPreferences(PREFS_GUARD, Context.MODE_PRIVATE);
    }

    private static int currentBootCount(Context deCtx) {
        return Settings.Global.getInt(deCtx.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    static boolean isBootReceiverEnabled(Context ctx) {
        ComponentName cn = new ComponentName(ctx, BootReceiver.class);
        return ctx.getPackageManager().getComponentEnabledSetting(cn)
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    static void setBootReceiverEnabled(Context ctx, boolean enabled) {
        ComponentName cn = new ComponentName(ctx, BootReceiver.class);
        ctx.getPackageManager().setComponentEnabledSetting(
                cn,
                enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
        );
    }

    static boolean isPaused(Context deCtx) {
        return prefs(deCtx).getBoolean(KEY_PAUSED, false);
    }

    static int getFailCount(Context deCtx) {
        return prefs(deCtx).getInt(KEY_FAIL_COUNT, 0);
    }

    /**
     * If /dev/df exists after a soft reboot killed the app before markResult(),
     * reconcile pending state as success so the next reboot is not miscounted as a failure.
     */
    static void markObservedSuccessIfPending(Context deCtx, RunLogStore logStore) {
        SharedPreferences p = prefs(deCtx);
        if (!p.getBoolean(KEY_PENDING, false)
                && (p.getBoolean(KEY_PAUSED, false) || p.getInt(KEY_FAIL_COUNT, 0) == 0)) {
            return;
        }
        p.edit()
                .putBoolean(KEY_PENDING, false)
                .putInt(KEY_FAIL_COUNT, 0)
                .putBoolean(KEY_PAUSED, false)
                .commit();
        if (logStore != null) {
            logStore.appendBootEvent("Observed /dev/df active; cleared pending state & reset failure counter");
        }
    }

    /**
     * Returns true if autorun is permitted to proceed for this boot broadcast.
     * Enforces at most one counted attempt per hardware BOOT_COUNT.
     */
    static boolean checkAndMarkStart(Context ctx, Context deCtx, RunLogStore logStore) {
        SharedPreferences p = prefs(deCtx);
        int curBoot = currentBootCount(deCtx);

        // Skip duplicate broadcast within the same boot if we already attempted it
        if (curBoot >= 0 && p.getInt(KEY_LAST_ATTEMPT_BOOT, -2) == curBoot) {
            logStore.appendBootEvent("Skipping second broadcast in same boot_count=" + curBoot);
            return false;
        }

        int fails = p.getInt(KEY_FAIL_COUNT, 0);
        boolean wasPending = p.getBoolean(KEY_PENDING, false);
        int pendingBoot = p.getInt(KEY_PENDING_BOOT, -2);
        int lastFailedBoot = p.getInt(KEY_LAST_FAILED_BOOT, -2);

        if (wasPending) {
            if (pendingBoot < 0 || pendingBoot != lastFailedBoot) {
                fails++;
                lastFailedBoot = pendingBoot;
                logStore.appendBootEvent("Previous boot run did not complete (boot=" + pendingBoot + ", fail count -> " + fails + ")");
            }
        }

        if (fails >= MAX_CONSECUTIVE_FAILURES) {
            p.edit()
                    .putBoolean(KEY_PENDING, false)
                    .putInt(KEY_FAIL_COUNT, fails)
                    .putInt(KEY_LAST_FAILED_BOOT, lastFailedBoot)
                    .putInt(KEY_LAST_ATTEMPT_BOOT, curBoot)
                    .putBoolean(KEY_PAUSED, true)
                    .commit();
            setBootReceiverEnabled(ctx, false);
            logStore.appendBootEvent("BootGuard PAUSED Start at Boot after " + fails + " failed/unfinished boots");
            postNotification(
                    ctx,
                    ctx.getString(R.string.guard_notif_paused_title),
                    ctx.getString(R.string.guard_notif_paused_text),
                    1001
            );
            return false;
        }

        p.edit()
                .putBoolean(KEY_PENDING, true)
                .putInt(KEY_PENDING_BOOT, curBoot)
                .putInt(KEY_LAST_ATTEMPT_BOOT, curBoot)
                .putInt(KEY_LAST_FAILED_BOOT, lastFailedBoot)
                .putInt(KEY_FAIL_COUNT, fails)
                .commit();
        return true;
    }

    static void markResult(Context ctx, Context deCtx, int rc, RunLogStore logStore) {
        SharedPreferences p = prefs(deCtx);
        int curBoot = currentBootCount(deCtx);
        if (rc == 0) {
            p.edit()
                    .putBoolean(KEY_PENDING, false)
                    .putInt(KEY_FAIL_COUNT, 0)
                    .putBoolean(KEY_PAUSED, false)
                    .commit();
            logStore.appendBootEvent("Boot run succeeded (rc=0); failure counter reset");
            return;
        }

        int fails = p.getInt(KEY_FAIL_COUNT, 0);
        int lastFailedBoot = p.getInt(KEY_LAST_FAILED_BOOT, -2);
        if (curBoot < 0 || lastFailedBoot != curBoot) {
            fails++;
            lastFailedBoot = curBoot;
        }
        boolean shouldPause = fails >= MAX_CONSECUTIVE_FAILURES;
        p.edit()
                .putBoolean(KEY_PENDING, false)
                .putInt(KEY_FAIL_COUNT, fails)
                .putInt(KEY_LAST_FAILED_BOOT, lastFailedBoot)
                .putBoolean(KEY_PAUSED, shouldPause)
                .commit();
        logStore.appendBootEvent("Boot run exited rc=" + rc + " (boot=" + curBoot + ", fail count -> " + fails + ")");
        if (shouldPause) {
            setBootReceiverEnabled(ctx, false);
            logStore.appendBootEvent("BootGuard PAUSED Start at Boot after " + fails + " failed boots");
            postNotification(
                    ctx,
                    ctx.getString(R.string.guard_notif_paused_title),
                    ctx.getString(R.string.guard_notif_paused_text),
                    1001
            );
        }
    }

    static void reset(Context deCtx) {
        prefs(deCtx).edit()
                .putBoolean(KEY_PENDING, false)
                .putInt(KEY_PENDING_BOOT, -2)
                .putInt(KEY_LAST_FAILED_BOOT, -2)
                .putInt(KEY_LAST_ATTEMPT_BOOT, -2)
                .putInt(KEY_FAIL_COUNT, 0)
                .putBoolean(KEY_PAUSED, false)
                .commit();
    }

    /** Prevents endless soft-reboot cycles within the same hardware boot count. */
    static boolean shouldAllowSoftRebootForThisBoot(Context deCtx) {
        int currentBoot = currentBootCount(deCtx);
        if (currentBoot < 0) return true;
        int last = prefs(deCtx).getInt(KEY_SOFT_REBOOT_BOOT_COUNT, -2);
        return last != currentBoot;
    }

    static void markSoftRebootUsedForThisBoot(Context deCtx) {
        int currentBoot = currentBootCount(deCtx);
        if (currentBoot >= 0) {
            prefs(deCtx).edit().putInt(KEY_SOFT_REBOOT_BOOT_COUNT, currentBoot).commit();
        }
    }

    private static void postNotification(Context ctx, String title, String text, int id) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    ctx.getString(R.string.guard_notif_channel),
                    NotificationManager.IMPORTANCE_HIGH
            );
            nm.createNotificationChannel(ch);
            Intent i = new Intent(ctx, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(
                    ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            Notification n = new Notification.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_monochrome)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(id, n);
        } catch (Exception ignored) {
        }
    }
}
