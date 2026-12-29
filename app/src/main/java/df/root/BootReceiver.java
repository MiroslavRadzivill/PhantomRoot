package df.root;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * BootReceiver hardened with goAsync(), double-trigger protection (INFLIGHT),
 * persistent RunLogStore, BootGuard bootloop protection, and SoftRebootGate.
 * Upstream ExploitRunner is called unmodified.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "dfroot";
    private static final long WAKELOCK_TIMEOUT_MS = 60_000L;
    private static final AtomicInteger INFLIGHT = new AtomicInteger(0);

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent != null ? intent.getAction() : "unknown";
        final Context deCtx = context.createDeviceProtectedStorageContext();
        final RunLogStore logStore = new RunLogStore(deCtx);

        if (new File("/dev/df").exists()) {
            BootGuard.markObservedSuccessIfPending(deCtx, logStore);
            logStore.appendBootEvent(action + ": already hooked (/dev/df), skipping");
            Log.i(TAG, "boot: already hooked, skipping");
            return;
        }

        if (!INFLIGHT.compareAndSet(0, 1)) {
            logStore.appendBootEvent(action + ": ignored duplicate broadcast (already running)");
            return;
        }

        if (!BootGuard.checkAndMarkStart(context, deCtx, action, logStore)) {
            INFLIGHT.set(0);
            return;
        }

        final boolean isLockedBoot = Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action);
        logStore.appendBootEvent(action + ": starting boot run");
        logStore.startNewRun("boot (" + action + ")");

        // SoftRebootGate: prevent repeating soft reboot in the same hardware boot cycle
        SharedPreferences dePrefs = deCtx.getSharedPreferences(ExploitRunner.PREFS_NAME, Context.MODE_PRIVATE);
        boolean wantSoftReboot = dePrefs.getBoolean(ExploitRunner.PREF_SOFT_REBOOT, false);
        boolean temporarilySuppressedSoftReboot = false;
        if (wantSoftReboot && !BootGuard.shouldAllowSoftRebootForThisBoot(deCtx)) {
            dePrefs.edit().putBoolean(ExploitRunner.PREF_SOFT_REBOOT, false).commit();
            temporarilySuppressedSoftReboot = true;
            logStore.appendBootEvent("SoftRebootGate: skipped repeated soft reboot in same boot");
        } else if (wantSoftReboot) {
            BootGuard.markSoftRebootUsedForThisBoot(deCtx);
        }
        final boolean restoreSoftReboot = temporarilySuppressedSoftReboot;

        final PendingResult pending = goAsync();
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wl = pm != null
                ? pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phantomroot:boot")
                : null;
        if (wl != null) {
            wl.acquire(WAKELOCK_TIMEOUT_MS);
        }

        IReporter reporter = msg -> {
            Log.i(TAG, msg.trim());
            logStore.appendCurrent(msg);
        };

        new Thread(() -> {
            int rc = -99;
            try {
                rc = ExploitRunner.run(deCtx, reporter);
                logStore.finishRun(rc, "boot");
                BootGuard.markResult(context, deCtx, rc, isLockedBoot, logStore);
            } catch (Throwable t) {
                Log.e(TAG, "boot: throwable", t);
                logStore.appendCurrent("\nexception: " + t + "\n");
                logStore.finishRun(-1, "exception");
                BootGuard.markResult(context, deCtx, -1, isLockedBoot, logStore);
            } finally {
                if (restoreSoftReboot) {
                    dePrefs.edit().putBoolean(ExploitRunner.PREF_SOFT_REBOOT, true).commit();
                }
                INFLIGHT.set(0);
                if (wl != null && wl.isHeld()) {
                    try { wl.release(); } catch (Exception ignored) {}
                }
                pending.finish();
            }
        }, "phantomroot-boot").start();
    }
}
