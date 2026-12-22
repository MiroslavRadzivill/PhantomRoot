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
 * Explicit read-only system probe inspired by Claude-Reverser/DFRoot-Samsung RootCheck.
 * Reports root state (uid=0), SELinux mode, uptime, hook marker, and KSU module count
 * without ever starting the native root loader.
 */
final class SystemStatusProbe {
    enum RootState { ACTIVE, NONE, TIMEOUT, ERROR }

    static final class Snapshot {
        final RootState rootState;
        final boolean hookPresent;
        final String selinux;
        final String uptime;
        final int ksuModulesCount; // -1 if unavailable

        Snapshot(RootState rootState, boolean hookPresent, String selinux, String uptime, int ksuModulesCount) {
            this.rootState = rootState;
            this.hookPresent = hookPresent;
            this.selinux = selinux;
            this.uptime = uptime;
            this.ksuModulesCount = ksuModulesCount;
        }
    }

    interface Callback {
        void onResult(Snapshot snapshot);
    }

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
            String uptime = formatUptime(SystemClock.elapsedRealtime());
            String selinux = readSelinuxFile();
            RootState rootState = RootState.NONE;
            int modules = -1;

            try {
                CmdRes idRes = execWithTimeout(new String[]{"su", "-c", "id"}, 3000L);
                if (idRes.timedOut) {
                    rootState = RootState.TIMEOUT;
                } else if (idRes.exitCode == 0 && ROOT_ID.matcher(idRes.output).find()) {
                    rootState = RootState.ACTIVE;
                    if ("Unknown".equals(selinux)) {
                        CmdRes seRes = execWithTimeout(new String[]{"su", "-c", "getenforce"}, 2000L);
                        if (!seRes.timedOut && seRes.exitCode == 0 && !seRes.output.trim().isEmpty()) {
                            selinux = seRes.output.trim();
                        }
                    }
                    CmdRes modRes = execWithTimeout(
                            new String[]{"su", "-c", "ls -1 /data/adb/modules 2>/dev/null | wc -l"},
                            2000L
                    );
                    if (!modRes.timedOut && modRes.exitCode == 0) {
                        try {
                            modules = Integer.parseInt(modRes.output.trim());
                        } catch (NumberFormatException ignored) {
                            modules = -1;
                        }
                    }
                } else {
                    rootState = RootState.NONE;
                }
            } catch (Exception e) {
                rootState = RootState.NONE;
            }

            callback.onResult(new Snapshot(rootState, hookPresent, selinux, uptime, modules));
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
