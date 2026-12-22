package df.root;

import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Explicit read-only system probe inspired by Claude-Reverser/DFRoot-Samsung RootCheck,
 * plus safe helper to run explicit user-confirmed power commands (Soft Reboot / Reboot).
 */
final class SystemStatusProbe {
    enum RootState { ACTIVE, NONE, TIMEOUT, ERROR }

    static final class Snapshot {
        final RootState rootState;
        final boolean hookPresent;
        final String selinux;
        final long uptimeMs;
        final int ksuModulesCount; // -1 if unavailable
        final String suPath;

        Snapshot(RootState rootState, boolean hookPresent, String selinux, long uptimeMs, int ksuModulesCount, String suPath) {
            this.rootState = rootState;
            this.hookPresent = hookPresent;
            this.selinux = selinux;
            this.uptimeMs = uptimeMs;
            this.ksuModulesCount = ksuModulesCount;
            this.suPath = suPath;
        }
    }

    interface Callback {
        void onResult(Snapshot snapshot);
    }

    interface CmdCallback {
        void onDone(int exitCode);
    }

    private static final String[] SU_CANDIDATES = {
            "su",
            "/system/bin/su",
            "/system/xbin/su",
            "/data/adb/ksu/bin/su",
    };

    private static final Pattern ROOT_ID = Pattern.compile("(?m)^uid=0(?:\\([^\\r\\n)]*\\))?(?=\\s|$)");
    private static final Semaphore OUTPUT_SLOTS = new Semaphore(4);
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "phantomroot-status-probe");
        t.setDaemon(true);
        return t;
    });

    static void probeAsync(Callback callback) {
        WORKER.execute(() -> {
            boolean hookPresent = new File("/dev/df").exists();
            long uptimeMs = SystemClock.elapsedRealtime();
            String selinux = readSelinuxFile();
            RootState rootState = RootState.NONE;
            int modules = -1;
            String workingSu = null;

            boolean anyTimeout = false;
            for (String candidate : SU_CANDIDATES) {
                if (candidate.startsWith("/") && !new File(candidate).exists()) continue;
                try {
                    CmdRes idRes = execWithTimeout(new String[]{candidate, "-c", "id"}, 2500L);
                    if (idRes.timedOut) {
                        anyTimeout = true;
                        continue;
                    }
                    if (idRes.exitCode == 0 && ROOT_ID.matcher(idRes.output).find()) {
                        rootState = RootState.ACTIVE;
                        workingSu = candidate;
                        break;
                    }
                } catch (Exception ignored) {
                }
            }

            if (rootState == RootState.ACTIVE && workingSu != null) {
                try {
                    if ("Unknown".equals(selinux)) {
                        CmdRes seRes = execWithTimeout(new String[]{workingSu, "-c", "getenforce"}, 2000L);
                        if (!seRes.timedOut && seRes.exitCode == 0 && !seRes.output.trim().isEmpty()) {
                            selinux = seRes.output.trim();
                        }
                    }
                } catch (Exception ignored) {
                }
                try {
                    CmdRes modRes = execWithTimeout(
                            new String[]{workingSu, "-c", "ls -1 /data/adb/modules 2>/dev/null | wc -l"},
                            2000L
                    );
                    if (!modRes.timedOut && modRes.exitCode == 0) {
                        modules = Integer.parseInt(modRes.output.trim());
                    }
                } catch (Exception ignored) {
                    modules = -1;
                }
            } else if (anyTimeout) {
                rootState = RootState.TIMEOUT;
            }

            callback.onResult(new Snapshot(rootState, hookPresent, selinux, uptimeMs, modules, workingSu));
        });
    }

    static void runPowerCommandAsync(String suPath, boolean softReboot, CmdCallback callback) {
        final String su = (suPath != null && !suPath.isEmpty()) ? suPath : "su";
        final String cmd = softReboot
                ? "setprop ctl.restart zygote"
                : "(svc power reboot || /system/bin/reboot)";
        WORKER.execute(() -> {
            int code = -1;
            try {
                CmdRes res = execWithTimeout(new String[]{su, "-c", cmd}, 5000L);
                code = res.timedOut ? -2 : res.exitCode;
            } catch (Exception ignored) {
                code = -1;
            }
            callback.onDone(code);
        });
    }

    private static String readSelinuxFile() {
        File f = new File("/sys/fs/selinux/enforce");
        if (!f.exists() || !f.canRead()) return "Unknown";
        try (FileInputStream fis = new FileInputStream(f)) {
            int b = fis.read();
            if (b == '1') return "Enforcing";
            if (b == '0') return "Permissive";
        } catch (Exception ignored) {
        }
        return "Unknown";
    }

    static String formatUptime(long elapsedMs) {
        long totalSec = elapsedMs / 1000L;
        long days = totalSec / 86400L;
        long hours = (totalSec % 86400L) / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        if (days > 0) {
            return String.format(Locale.US, "%dd %dh %dm", days, hours, mins);
        }
        return String.format(Locale.US, "%dh %dm", hours, mins);
    }

    private static final class CmdRes {
        final String output;
        final int exitCode;
        final boolean timedOut;

        CmdRes(String output, int exitCode, boolean timedOut) {
            this.output = output;
            this.exitCode = exitCode;
            this.timedOut = timedOut;
        }
    }

    private static CmdRes execWithTimeout(String[] cmd, long timeoutMs) throws Exception {
        if (!OUTPUT_SLOTS.tryAcquire()) {
            return new CmdRes("", -1, true);
        }
        Process p = null;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            final InputStream is = p.getInputStream();
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try {
                    byte[] buf = new byte[1024];
                    int n;
                    while ((n = is.read(buf)) >= 0) {
                        if (out.size() < 8192) {
                            out.write(buf, 0, Math.min(n, 8192 - out.size()));
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    OUTPUT_SLOTS.release();
                }
            }, "pr-cmd-reader");
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                p.destroyForcibly();
                return new CmdRes("", -1, true);
            }
            reader.join(300L);
            return new CmdRes(out.toString(StandardCharsets.UTF_8.name()), p.exitValue(), false);
        } catch (Exception e) {
            OUTPUT_SLOTS.release();
            if (p != null) p.destroyForcibly();
            throw e;
        }
    }
}
