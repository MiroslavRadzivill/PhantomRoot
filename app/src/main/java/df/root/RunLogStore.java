package df.root;

import android.content.Context;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Persistent diagnostic log store with two rotating generations (current / previous)
 * plus a dedicated boot-autorun log. Stored in device-protected storage so logs
 * survive reboots and Direct Boot.
 */
final class RunLogStore {
    static final int MAX_LOG_BYTES = 128 * 1024;
    static final String COMPLETION_MARKER = "[PhantomRoot completion]";
    private static final String TRUNCATED_BANNER = "[Earlier output trimmed: 128 KiB limit]\n";

    private static final Object LOCK = new Object();

    private final File currentFile;
    private final File previousFile;
    private final File bootFile;

    RunLogStore(Context deCtx) {
        File dir = new File(deCtx.getFilesDir(), "logs");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        this.currentFile = new File(dir, "current.log");
        this.previousFile = new File(dir, "previous.log");
        this.bootFile = new File(dir, "boot.log");
    }

    static String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    void startNewRun(String mode) {
        synchronized (LOCK) {
            if (currentFile.exists() && currentFile.length() > 0) {
                if (previousFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    previousFile.delete();
                }
                //noinspection ResultOfMethodCallIgnored
                currentFile.renameTo(previousFile);
            }
            String header = "=== PhantomRoot " + BuildConfig.VERSION_NAME + " ===\n"
                    + "Time: " + timestamp() + "\n"
                    + "Mode: " + mode + "\n"
                    + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")\n"
                    + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
                    + ", patch " + Build.VERSION.SECURITY_PATCH + ")\n"
                    + "Kernel: " + safeProp("os.version") + "\n"
                    + "----------------------------------------\n";
            writeString(currentFile, header, false);
        }
    }

    void appendCurrent(String text) {
        if (text == null || text.isEmpty()) return;
        synchronized (LOCK) {
            writeString(currentFile, text, true);
            trimIfNeeded(currentFile);
        }
    }

    void finishRun(int rc, String note) {
        synchronized (LOCK) {
            StringBuilder sb = new StringBuilder();
            sb.append("\n").append(COMPLETION_MARKER)
                    .append(" rc=").append(rc)
                    .append(" time=").append(timestamp());
            if (note != null && !note.isEmpty()) {
                sb.append(" note=").append(note);
            }
            sb.append('\n');
            writeString(currentFile, sb.toString(), true);
        }
    }

    void appendBootEvent(String msg) {
        synchronized (LOCK) {
            String line = "[" + timestamp() + "] " + msg.trim() + "\n";
            writeString(bootFile, line, true);
            trimIfNeeded(bootFile);
        }
    }

    String readCurrent() {
        synchronized (LOCK) {
            return readString(currentFile);
        }
    }

    String readPrevious() {
        synchronized (LOCK) {
            return readString(previousFile);
        }
    }

    String readBoot() {
        synchronized (LOCK) {
            return readString(bootFile);
        }
    }

    boolean isPreviousUnfinished() {
        String prev = readPrevious();
        return !prev.isEmpty() && !prev.contains(COMPLETION_MARKER);
    }

    boolean isCurrentUnfinished() {
        String cur = readCurrent();
        return !cur.isEmpty() && !cur.contains(COMPLETION_MARKER);
    }

    void clearAll() {
        synchronized (LOCK) {
            //noinspection ResultOfMethodCallIgnored
            currentFile.delete();
            //noinspection ResultOfMethodCallIgnored
            previousFile.delete();
            //noinspection ResultOfMethodCallIgnored
            bootFile.delete();
        }
    }

    private static String safeProp(String key) {
        String v = System.getProperty(key);
        return v == null || v.isEmpty() ? "unknown" : v;
    }

    private static final int TRIM_HYSTERESIS_BYTES = 16 * 1024;

    private static void writeString(File file, String content, boolean append) {
        if (!append) {
            writeAtomic(file, content);
            return;
        }
        try (FileOutputStream fos = new FileOutputStream(file, true)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.getFD().sync();
        } catch (IOException ignored) {
        }
    }

    private static void writeAtomic(File file, String content) {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.getFD().sync();
        } catch (IOException ignored) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            if (!tmp.renameTo(file)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static String readString(File file) {
        if (!file.exists() || file.length() == 0) return "";
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) >= 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_LOG_BYTES + TRIM_HYSTERESIS_BYTES + 16384) break;
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "";
        }
    }

    private static void trimIfNeeded(File file) {
        if (file.length() <= MAX_LOG_BYTES + TRIM_HYSTERESIS_BYTES) return;
        String text = readString(file);
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        int keep = MAX_LOG_BYTES - TRUNCATED_BANNER.length();
        if (bytes.length <= keep) return;
        String tail = new String(bytes, bytes.length - keep, keep, StandardCharsets.UTF_8);
        int nl = tail.indexOf('\n');
        if (nl >= 0 && nl < 256) {
            tail = tail.substring(nl + 1);
        }
        writeAtomic(file, TRUNCATED_BANNER + tail);
    }
}
