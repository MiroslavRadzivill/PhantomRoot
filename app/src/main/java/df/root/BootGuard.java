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
    static final int MAX_CONSECUTIVE_FAILURES = GuardCore.MAX_CONSECUTIVE_FAILURES;

    private static final String KEY_PENDING = "boot_pending";
    private static final String KEY_PENDING_BOOT = "boot_pending_boot_count";
    private static final String KEY_LAST_FAILED_BOOT = "last_failed_boot_count";
    private static final String KEY_LAST_ATTEMPT_BOOT = "last_attempt_boot_count";
    private static final String KEY_FAIL_COUNT = "boot_fail_count";
    private static final String KEY_PAUSED = "boot_paused";
    private static final String KEY_LEASED_EPOCH = "boot_leased_epoch";
    private static final String KEY_EPOCH_MISMATCH = "boot_epoch_mismatch";
    private static final String KEY_SOFT_REBOOT_BOOT_COUNT = "soft_reboot_boot_count";
    private static final String KEY_RETRY_BOOT_COUNT = "boot_retry_boot_count";
    private static final String CHANNEL_ID = "phantomroot_safety";

    private static SharedPreferences prefs(Context deCtx) {
        return deCtx.getSharedPreferences(PREFS_GUARD, Context.MODE_PRIVATE);
    }

    private static int currentBootCount(Context deCtx) {
        return Settings.Global.getInt(deCtx.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    static String getCurrentEpoch() {
        String kernel = System.getProperty("os.version");
        if (kernel == null || kernel.isEmpty()) kernel = "unknown";
        return GuardCore.formatEpoch(
                android.os.Build.FINGERPRINT,
                android.os.Build.VERSION.SECURITY_PATCH,
                kernel,
                BuildConfig.VERSION_CODE
        );
    }

    private static GuardCore.State loadState(SharedPreferences p) {
        return new GuardCore.State(
                p.getBoolean(KEY_PENDING, false),
                p.getInt(KEY_PENDING_BOOT, -2),
                p.getInt(KEY_LAST_FAILED_BOOT, -2),
                p.getInt(KEY_LAST_ATTEMPT_BOOT, -2),
                p.getInt(KEY_FAIL_COUNT, 0),
                p.getBoolean(KEY_PAUSED, false),
                p.getString(KEY_LEASED_EPOCH, ""),
                p.getBoolean(KEY_EPOCH_MISMATCH, false)
        );
    }

    private static void saveState(SharedPreferences p, GuardCore.State s) {
        p.edit()
                .putBoolean(KEY_PENDING, s.pending)
                .putInt(KEY_PENDING_BOOT, s.pendingBoot)
                .putInt(KEY_LAST_FAILED_BOOT, s.lastFailedBoot)
                .putInt(KEY_LAST_ATTEMPT_BOOT, s.lastAttemptBoot)
                .putInt(KEY_FAIL_COUNT, s.failCount)
                .putBoolean(KEY_PAUSED, s.paused)
                .putString(KEY_LEASED_EPOCH, s.leasedEpoch)
                .putBoolean(KEY_EPOCH_MISMATCH, s.epochMismatch)
                .commit();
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

    static boolean isEpochMismatch(Context deCtx) {
        return prefs(deCtx).getBoolean(KEY_EPOCH_MISMATCH, false);
    }

    static String getLeasedEpoch(Context deCtx) {
        return prefs(deCtx).getString(KEY_LEASED_EPOCH, "");
    }

    static int getFailCount(Context deCtx) {
        return prefs(deCtx).getInt(KEY_FAIL_COUNT, 0);
    }

    /**
     * If /dev/df exists after a soft reboot killed the app before markResult(),
     * reconcile pending state as success. Strict no-op when no boot run is pending.
     */
    static void markObservedSuccessIfPending(Context deCtx, RunLogStore logStore) {
        SharedPreferences p = prefs(deCtx);
        GuardCore.State cur = loadState(p);
        GuardCore.State next = GuardCore.markObservedSuccessIfPending(cur);
        if (next == cur) {
            return;
        }
        saveState(p, next);
        if (logStore != null) {
            logStore.appendBootEvent("Observed /dev/df active; cleared pending state & reset failure counter");
        }
    }

    /**
     * Returns true if autorun is permitted to proceed for this boot broadcast.
     * Enforces BOOT_COUNT deduplication, Epoch Lease (OTA/kernel/app guard), and max failures.
     */
    static boolean checkAndMarkStart(Context ctx, Context deCtx, String action, RunLogStore logStore) {
        SharedPreferences p = prefs(deCtx);
        int curBoot = currentBootCount(deCtx);
        String curEpoch = getCurrentEpoch();
        GuardCore.State cur = loadState(p);
        GuardCore.Decision d = GuardCore.checkAndMarkStart(cur, curBoot, curEpoch);

        if ("duplicate_boot".equals(d.reason)) {
            boolean isBootCompleted = Intent.ACTION_BOOT_COMPLETED.equals(action);
            int lastRetriedBoot = p.getInt(KEY_RETRY_BOOT_COUNT, -2);
            if (GuardCore.canRetryAfterEarlyFailure(cur, curBoot, isBootCompleted, lastRetriedBoot, curEpoch)) {
                saveState(p, GuardCore.markRetryStart(cur, curBoot));
                p.edit().putInt(KEY_RETRY_BOOT_COUNT, curBoot).commit();
                logStore.appendBootEvent("Retrying once on BOOT_COMPLETED after early failure (boot=" + curBoot + ")");
                return true;
            }
            logStore.appendBootEvent("Skipping second broadcast in same boot_count=" + curBoot + " (action=" + action + ")");
            return false;
        }
        if ("already_paused".equals(d.reason)) {
            logStore.appendBootEvent("Skipping boot run: BootGuard is paused (epochMismatch=" + cur.epochMismatch + ")");
            return false;
        }

        if (d.accountedPreviousPending) {
            logStore.appendBootEvent("Previous boot run did not complete (boot=" + cur.pendingBoot + ", fail count -> " + d.next.failCount + ")");
        }

        saveState(p, d.next);

        if (d.epochMismatch) {
            setBootReceiverEnabled(ctx, false);
            String delta = GuardCore.epochDeltaSummary(cur.leasedEpoch, curEpoch);
            logStore.appendBootEvent("Epoch Lease PAUSED Start at Boot: " + delta);
            postNotification(
                    ctx,
                    ctx.getString(R.string.guard_notif_epoch_title),
                    ctx.getString(R.string.guard_notif_epoch_text, delta),
                    1002
            );
            return false;
        }

        if (d.pauseNow) {
            setBootReceiverEnabled(ctx, false);
            logStore.appendBootEvent("BootGuard PAUSED Start at Boot after " + d.next.failCount + " failed/unfinished boots");
            postNotification(
                    ctx,
                    ctx.getString(R.string.guard_notif_paused_title),
                    ctx.getString(R.string.guard_notif_paused_text),
                    1001
            );
            return false;
        }

        return d.allow;
    }

    static void markResult(Context ctx, Context deCtx, int rc, boolean isLockedBoot, RunLogStore logStore) {
        SharedPreferences p = prefs(deCtx);
        int curBoot = currentBootCount(deCtx);
        String curEpoch = getCurrentEpoch();
        GuardCore.State cur = loadState(p);
        GuardCore.Decision d = GuardCore.markResult(cur, curBoot, rc, curEpoch);

        if ("ignored_not_pending".equals(d.reason)) {
            logStore.appendBootEvent("Ignored duplicate failure callback (not pending, rc=" + rc + ")");
            return;
        }

        saveState(p, d.next);
        if (rc == 0) {
            logStore.appendBootEvent("Boot run succeeded (rc=0); failure counter reset & epoch leased");
            return;
        }

        logStore.appendBootEvent("Boot run exited rc=" + rc + " (boot=" + curBoot + ", fail count -> " + d.next.failCount + ")");
        if (d.pauseNow) {
            setBootReceiverEnabled(ctx, false);
            logStore.appendBootEvent("BootGuard PAUSED Start at Boot after " + d.next.failCount + " failed boots");
            postNotification(
                    ctx,
                    ctx.getString(R.string.guard_notif_paused_title),
                    ctx.getString(R.string.guard_notif_paused_text),
                    1001
            );
        } else {
            boolean willRetry = isLockedBoot && curBoot >= 0 && p.getInt(KEY_RETRY_BOOT_COUNT, -2) != curBoot;
            postNotification(
                    ctx,
                    ctx.getString(R.string.guard_notif_failed_title, rc),
                    ctx.getString(willRetry ? R.string.guard_notif_failed_retry_text : R.string.guard_notif_failed_text),
                    1003
            );
        }
    }

    static void markManualSuccess(Context deCtx, RunLogStore logStore) {
        SharedPreferences p = prefs(deCtx);
        GuardCore.State next = GuardCore.markManualSuccess(loadState(p), getCurrentEpoch());
        saveState(p, next);
        if (logStore != null) {
            logStore.appendBootEvent("Manual run succeeded; Epoch Lease updated");
        }
    }

    static void ensureEpochLease(Context deCtx) {
        SharedPreferences p = prefs(deCtx);
        GuardCore.State cur = loadState(p);
        GuardCore.State next = GuardCore.ensureEpochLease(cur, getCurrentEpoch());
        if (next != cur) {
            saveState(p, next);
        }
    }

    static void reset(Context deCtx) {
        SharedPreferences p = prefs(deCtx);
        saveState(p, GuardCore.resetWithEpoch(getCurrentEpoch()));
        p.edit().remove(KEY_RETRY_BOOT_COUNT).commit();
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
            Intent i = new Intent(ctx, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_OPEN_TAB, "logs")
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(
                    ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            Notification n = new Notification.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_monochrome)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(id, n);
        } catch (Exception ignored) {
        }
    }
}
