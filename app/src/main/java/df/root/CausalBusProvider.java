package df.root;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * Strictly read-only, signature-protected ContentProvider exposing safe device-wide
 * BootGuard & last run health clues for Read-Only Causal Bus v1.
 */
public class CausalBusProvider extends ContentProvider {
    private static final String METHOD_QUERY_V1 = "causal.v1.query";
    private static final String EXTRA_JSON = "json";
    private static final int SCHEMA_V1 = 1;
    private static final String SOURCE = "phantom_root";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!METHOD_QUERY_V1.equals(method)) return null;
        Context ctx = getContext();
        if (ctx == null) return null;
        Context deCtx = ctx.createDeviceProtectedStorageContext();
        long nowMs = System.currentTimeMillis();
        String targetPkg = arg == null ? "" : arg.trim();

        JSONArray clues = new JSONArray();
        try {
            if (BootGuard.isEpochMismatch(deCtx)) {
                addClue(clues, "ROOT_EPOCH_MISMATCH", "warn",
                        "Сменилось ядро/прошивка — автозапуск приостановлен", nowMs);
            }
            if (BootGuard.isPaused(deCtx)) {
                int fails = BootGuard.getFailCount(deCtx);
                addClue(clues, "ROOT_BOOT_PAUSED", "error",
                        "BootGuard на паузе после сбоев (" + fails + ")", nowMs);
            } else {
                int fails = BootGuard.getFailCount(deCtx);
                if (fails > 0) {
                    addClue(clues, "ROOT_BOOT_FAIL_COUNT", "warn",
                            "Неудачных запусков подряд: " + fails, nowMs);
                }
            }
            if (BootGuard.isBootReceiverEnabled(ctx)) {
                addClue(clues, "ROOT_BOOT_ENABLED", "info",
                        "Автозапуск при загрузке включён", 0L);
            }

            File currentLog = new File(new File(deCtx.getFilesDir(), "logs"), "current.log");
            if (currentLog.isFile()) {
                long logTs = Math.max(0L, currentLog.lastModified());
                String text = new RunLogStore(deCtx).readCurrent();
                Integer rc = parseLastCompletionRc(text);
                if (rc != null && rc != 0) {
                    addClue(clues, "ROOT_LAST_RUN_FAILED", "warn",
                            "Последний запуск завершился с кодом rc=" + rc, logTs);
                } else if (rc != null) {
                    addClue(clues, "ROOT_LAST_RUN_OK", "info",
                            "Последний запуск успешен (rc=0)", logTs);
                }
            }
        } catch (Throwable ignored) {
            // Best-effort read-only diagnostics.
        }

        try {
            JSONObject root = new JSONObject();
            root.put("schema", SCHEMA_V1);
            root.put("source", SOURCE);
            root.put("package", targetPkg.length() > 128 ? targetPkg.substring(0, 128) : targetPkg);
            root.put("generatedAtMs", nowMs);
            root.put("clues", clues);
            Bundle out = new Bundle();
            out.putString(EXTRA_JSON, root.toString());
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void addClue(JSONArray arr, String code, String severity, String summary, long tsMs) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("code", code);
            obj.put("severity", severity);
            obj.put("summary", summary);
            obj.put("tsMs", Math.max(0L, tsMs));
            arr.put(obj);
        } catch (Throwable ignored) {
        }
    }

    private static Integer parseLastCompletionRc(String log) {
        if (log == null || log.isEmpty()) return null;
        int idx = log.lastIndexOf(RunLogStore.COMPLETION_MARKER);
        if (idx < 0) return null;
        int rcIdx = log.indexOf("rc=", idx);
        if (rcIdx < 0) return null;
        int start = rcIdx + 3;
        int end = start;
        if (end < log.length() && log.charAt(end) == '-') end++;
        while (end < log.length() && Character.isDigit(log.charAt(end))) end++;
        if (end == start || (end == start + 1 && log.charAt(start) == '-')) return null;
        try {
            return Integer.parseInt(log.substring(start, end));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
