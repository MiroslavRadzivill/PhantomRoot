package df.root;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * PhantomRoot 3-tab Material You UI (Home / Logs / Settings).
 * Calls upstream ExploitRunner.run() unmodified while adding localization,
 * pre-flight compatibility check, read-only status probe, persistent run logs
 * with export, and BootGuard bootloop protection.
 */
public class MainActivity extends Activity implements IReporter {

    private static final String TAG = "dfroot";
    private static final int REQ_SAVE_LOG = 4101;
    private static final int REQ_NOTIF_PERM = 4102;
    static final String EXTRA_OPEN_TAB = "open_tab";
    private static final int TAB_HOME = 0;
    private static final int TAB_LOGS = 1;
    private static final int TAB_SETTINGS = 2;

    private static final int LOG_CURRENT = 0;
    private static final int LOG_PREVIOUS = 1;
    private static final int LOG_BOOT = 2;

    private Context mDeCtx;
    private SharedPreferences mDePrefs;
    private RunLogStore mLogStore;
    private DeviceCheck.Report mDeviceReport;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Executor mExec = Executors.newSingleThreadExecutor();
    private int mValidSuManagerPos = 0;
    private int mActiveTab = TAB_HOME;
    private int mActiveLogFilter = LOG_CURRENT;
    private boolean mRunning = false;
    private boolean mUpdatingGuardUi = false;
    private volatile String mWorkingSuPath = null;

    // Tabs & nav
    private View tabHome, tabLogs, tabSettings;
    private TextView navHome, navLogs, navSettings;

    // Home widgets
    private View bannerGuardPaused;
    private TextView txtGuardPausedBody, txtRootState, txtHookState;
    private TextView chipSelinux, chipUptime, chipModules;
    private TextView txtManagerCount, txtManagerEmpty, txtCompatBody, txtCompatWarning;
    private Spinner spinnerSuManager;
    private Button btnRun, btnRefreshStatus, btnCopyReport, btnGuardReset, btnSoftReboot, btnReboot;

    // Log widgets
    private TextView chipLogCurrent, chipLogPrevious, chipLogBoot, txtUnfinishedBanner, outputView;
    private ScrollView outputScroll;

    // Settings widgets
    private Switch switchBootStart, switchSoftReboot, switchDisableModules;
    private TextView txtGuardStatus, txtAboutBody;
    private Button btnResetGuardSettings;

    @Override
    public void report(String msg) {
        Log.i(TAG, msg.trim());
        mLogStore.appendCurrent(msg);
        mMain.post(() -> {
            if (mActiveLogFilter == LOG_CURRENT) {
                if (getString(R.string.log_empty).contentEquals(outputView.getText())) {
                    outputView.setText("");
                }
                outputView.append(msg);
                outputScroll.post(() -> outputScroll.fullScroll(View.FOCUS_DOWN));
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mDeCtx = createDeviceProtectedStorageContext();
        mDePrefs = mDeCtx.getSharedPreferences(ExploitRunner.PREFS_NAME, Context.MODE_PRIVATE);
        mLogStore = new RunLogStore(mDeCtx);
        setContentView(R.layout.activity_main);

        bindViews();
        setupNav();
        setupCompatibilityCard();
        setupManagers();
        setupLogs();
        setupSettings();

        refreshGuardUi();
        refreshStatus();
        renderActiveLog();
        handleTabIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleTabIntent(intent);
    }

    private void handleTabIntent(Intent intent) {
        if (intent == null) return;
        if ("logs".equals(intent.getStringExtra(EXTRA_OPEN_TAB))) {
            selectTab(TAB_LOGS);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshGuardUi();
        updateRunButton();
    }

    private void bindViews() {
        tabHome = findViewById(R.id.tabHome);
        tabLogs = findViewById(R.id.tabLogs);
        tabSettings = findViewById(R.id.tabSettings);
        navHome = findViewById(R.id.navHome);
        navLogs = findViewById(R.id.navLogs);
        navSettings = findViewById(R.id.navSettings);

        bannerGuardPaused = findViewById(R.id.bannerGuardPaused);
        txtGuardPausedBody = findViewById(R.id.txtGuardPausedBody);
        btnGuardReset = findViewById(R.id.btnGuardReset);
        txtRootState = findViewById(R.id.txtRootState);
        txtHookState = findViewById(R.id.txtHookState);
        chipSelinux = findViewById(R.id.chipSelinux);
        chipUptime = findViewById(R.id.chipUptime);
        chipModules = findViewById(R.id.chipModules);
        btnRefreshStatus = findViewById(R.id.btnRefreshStatus);
        btnSoftReboot = findViewById(R.id.btnSoftReboot);
        btnReboot = findViewById(R.id.btnReboot);
        txtManagerCount = findViewById(R.id.txtManagerCount);
        txtManagerEmpty = findViewById(R.id.txtManagerEmpty);
        spinnerSuManager = findViewById(R.id.spinnerSuManager);
        btnRun = findViewById(R.id.btnRun);
        txtCompatBody = findViewById(R.id.txtCompatBody);
        txtCompatWarning = findViewById(R.id.txtCompatWarning);
        btnCopyReport = findViewById(R.id.btnCopyReport);

        chipLogCurrent = findViewById(R.id.chipLogCurrent);
        chipLogPrevious = findViewById(R.id.chipLogPrevious);
        chipLogBoot = findViewById(R.id.chipLogBoot);
        txtUnfinishedBanner = findViewById(R.id.txtUnfinishedBanner);
        outputScroll = findViewById(R.id.outputScroll);
        outputView = findViewById(R.id.outputView);

        switchBootStart = findViewById(R.id.switchBootStart);
        switchSoftReboot = findViewById(R.id.switchSoftReboot);
        switchDisableModules = findViewById(R.id.switchDisableModules);
        txtGuardStatus = findViewById(R.id.txtGuardStatus);
        txtAboutBody = findViewById(R.id.txtAboutBody);
        btnResetGuardSettings = findViewById(R.id.btnResetGuardSettings);

        btnRefreshStatus.setOnClickListener(v -> refreshStatus());
        btnSoftReboot.setOnClickListener(v -> confirmPowerAction(true));
        btnReboot.setOnClickListener(v -> confirmPowerAction(false));
        btnRun.setOnClickListener(v -> startManualRun());
        btnGuardReset.setOnClickListener(v -> {
            BootGuard.reset(mDeCtx);
            BootGuard.setBootReceiverEnabled(this, true);
            ensureNotificationPermission();
            refreshGuardUi();
            Toast.makeText(this, R.string.guard_reset_done, Toast.LENGTH_SHORT).show();
        });
    }

    private void setupNav() {
        navHome.setOnClickListener(v -> selectTab(TAB_HOME));
        navLogs.setOnClickListener(v -> selectTab(TAB_LOGS));
        navSettings.setOnClickListener(v -> selectTab(TAB_SETTINGS));
    }

    private void selectTab(int tab) {
        mActiveTab = tab;
        tabHome.setVisibility(tab == TAB_HOME ? View.VISIBLE : View.GONE);
        tabLogs.setVisibility(tab == TAB_LOGS ? View.VISIBLE : View.GONE);
        tabSettings.setVisibility(tab == TAB_SETTINGS ? View.VISIBLE : View.GONE);

        styleTab(navHome, tab == TAB_HOME);
        styleTab(navLogs, tab == TAB_LOGS);
        styleTab(navSettings, tab == TAB_SETTINGS);

        if (tab == TAB_LOGS) renderActiveLog();
        if (tab == TAB_SETTINGS) refreshGuardUi();
    }

    private void styleTab(TextView tv, boolean active) {
        tv.setBackgroundResource(active ? R.drawable.bg_pill_active : 0);
        tv.setTextColor(getColor(active ? R.color.pr_on_primary : R.color.pr_on_surface_muted));
    }

    private void setupManagers() {
        PackageManager pm = getPackageManager();
        List<SuManagerEntry> entries = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (!ExploitRunner.hasKsud(ai)) continue;
            entries.add(new SuManagerEntry(ai.packageName, pm.getApplicationLabel(ai), pm.getApplicationIcon(ai)));
        }
        entries.sort((a, b) -> a.label.toString().compareToIgnoreCase(b.label.toString()));

        txtManagerCount.setText(getString(R.string.manager_detected_count, entries.size()));
        txtManagerEmpty.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);

        entries.add(0, new SuManagerEntry(null, getString(R.string.manager_select_prompt), null));
        spinnerSuManager.setAdapter(new SuManagerAdapter(this, entries));

        String saved = mDePrefs.getString(ExploitRunner.PREF_SU_MANAGER, null);
        boolean savedFound = false;
        for (int i = 1; i < entries.size(); i++) {
            if (entries.get(i).packageName.equals(saved)) {
                spinnerSuManager.setSelection(i);
                mValidSuManagerPos = i;
                savedFound = true;
                break;
            }
        }
        if (!savedFound && saved != null) {
            mDePrefs.edit().remove(ExploitRunner.PREF_SU_MANAGER).apply();
        }

        spinnerSuManager.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                SuManagerEntry e = entries.get(pos);
                if (e.packageName == null) return;
                mValidSuManagerPos = pos;
                mDePrefs.edit().putString(ExploitRunner.PREF_SU_MANAGER, e.packageName).apply();
                updateRunButton();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        updateRunButton();
    }

    private void setupCompatibilityCard() {
        mDeviceReport = DeviceCheck.inspect();
        String summary = getString(R.string.compat_device) + ": " + mDeviceReport.device + "\n"
                + getString(R.string.compat_android) + ": " + mDeviceReport.androidAndPatch + "\n"
                + getString(R.string.compat_kernel) + ": " + mDeviceReport.kernel + "\n"
                + getString(R.string.compat_kmi) + ": " + mDeviceReport.kmi + "\n"
                + getString(R.string.compat_abi) + ": " + mDeviceReport.abi + "\n"
                + getString(R.string.compat_paths) + ": " + mDeviceReport.pathsPresent + "/" + mDeviceReport.pathsTotal
                + " (" + getString(mDeviceReport.allPathsPresent ? R.string.compat_path_ok : R.string.compat_path_warn) + ")";
        txtCompatBody.setText(summary);

        StringBuilder warn = new StringBuilder();
        if (!mDeviceReport.isArm64) {
            warn.append(getString(R.string.compat_abi_warn));
        }
        if (mDeviceReport.isKernel61) {
            if (warn.length() > 0) warn.append('\n');
            warn.append(getString(R.string.compat_kernel_61_warn));
        }
        if (warn.length() > 0) {
            txtCompatWarning.setText(warn.toString());
            txtCompatWarning.setVisibility(View.VISIBLE);
        } else {
            txtCompatWarning.setVisibility(View.GONE);
        }

        btnCopyReport.setOnClickListener(v -> copyText("PhantomRoot Report", mDeviceReport.toPlainText(this), getString(R.string.compat_copied)));
    }

    private void setupLogs() {
        chipLogCurrent.setOnClickListener(v -> selectLogFilter(LOG_CURRENT));
        chipLogPrevious.setOnClickListener(v -> selectLogFilter(LOG_PREVIOUS));
        chipLogBoot.setOnClickListener(v -> selectLogFilter(LOG_BOOT));

        findViewById(R.id.btnLogCopy).setOnClickListener(v -> {
            String txt = getActiveLogText();
            if (!txt.isEmpty()) copyText("PhantomRoot Log", txt, getString(R.string.log_copied));
        });
        findViewById(R.id.btnLogShare).setOnClickListener(v -> {
            String txt = getExportLogText();
            if (txt.isEmpty()) return;
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_SUBJECT, "PhantomRoot log");
            share.putExtra(Intent.EXTRA_TEXT, txt);
            startActivity(Intent.createChooser(share, getString(R.string.log_share_title)));
        });
        findViewById(R.id.btnLogSave).setOnClickListener(v -> {
            String txt = getExportLogText();
            if (txt.isEmpty()) return;
            Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            create.addCategory(Intent.CATEGORY_OPENABLE);
            create.setType("text/plain");
            create.putExtra(Intent.EXTRA_TITLE, "phantomroot_log.txt");
            startActivityForResult(create, REQ_SAVE_LOG);
        });
        findViewById(R.id.btnLogClear).setOnClickListener(v -> {
            mLogStore.clearAll();
            renderActiveLog();
            Toast.makeText(this, R.string.log_cleared, Toast.LENGTH_SHORT).show();
        });
    }

    private void selectLogFilter(int filter) {
        mActiveLogFilter = filter;
        styleTab(chipLogCurrent, filter == LOG_CURRENT);
        styleTab(chipLogPrevious, filter == LOG_PREVIOUS);
        styleTab(chipLogBoot, filter == LOG_BOOT);
        renderActiveLog();
    }

    private String getActiveLogText() {
        return mActiveLogFilter == LOG_CURRENT ? mLogStore.readCurrent()
                : mActiveLogFilter == LOG_PREVIOUS ? mLogStore.readPrevious()
                : mLogStore.readBoot();
    }

    private String getExportLogText() {
        String base = getActiveLogText();
        if (base.isEmpty()) return "";
        String exitInfo = collectExitInfoSummary();
        return exitInfo.isEmpty() ? base : base + "\n\n" + exitInfo;
    }

    private String collectExitInfoSummary() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "";
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return "";
            List<ApplicationExitInfo> reasons = am.getHistoricalProcessExitReasons(getPackageName(), 0, 5);
            if (reasons == null || reasons.isEmpty()) return "";
            StringBuilder sb = new StringBuilder("=== Historical Process Exit Reasons (last 5) ===\n");
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
            for (ApplicationExitInfo info : reasons) {
                sb.append(fmt.format(new java.util.Date(info.getTimestamp())))
                        .append(" reason=").append(exitReasonName(info.getReason()))
                        .append(" status=").append(info.getStatus())
                        .append(" proc=").append(info.getProcessName());
                String desc = info.getDescription();
                if (desc != null && !desc.isEmpty()) {
                    sb.append(" desc=").append(desc);
                }
                sb.append('\n');
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String exitReasonName(int reason) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return String.valueOf(reason);
        switch (reason) {
            case ApplicationExitInfo.REASON_ANR: return "ANR";
            case ApplicationExitInfo.REASON_CRASH: return "CRASH";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH_NATIVE";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "EXCESSIVE_RESOURCE";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "EXIT_SELF";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "INIT_FAILURE";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case ApplicationExitInfo.REASON_OTHER: return "OTHER";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "PERM_CHANGE";
            case ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "USER_REQUESTED";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "USER_STOPPED";
            default: return "CODE_" + reason;
        }
    }

    private void renderActiveLog() {
        String txt = getActiveLogText();
        outputView.setText(txt.isEmpty() ? getString(R.string.log_empty) : txt);
        boolean unfinished = (mActiveLogFilter == LOG_PREVIOUS && mLogStore.isPreviousUnfinished())
                || (mActiveLogFilter == LOG_CURRENT && !mRunning && mLogStore.isCurrentUnfinished());
        txtUnfinishedBanner.setVisibility(unfinished ? View.VISIBLE : View.GONE);
    }

    private void setupSettings() {
        mUpdatingGuardUi = true;
        switchBootStart.setChecked(BootGuard.isBootReceiverEnabled(this));
        mUpdatingGuardUi = false;
        switchBootStart.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (mUpdatingGuardUi) return;
            BootGuard.setBootReceiverEnabled(this, isChecked);
            if (isChecked) {
                // Record an epoch lease if missing without silently wiping failure count.
                BootGuard.ensureEpochLease(mDeCtx);
                ensureNotificationPermission();
            }
            refreshGuardUi();
        });

        switchSoftReboot.setChecked(mDePrefs.getBoolean(ExploitRunner.PREF_SOFT_REBOOT, false));
        switchSoftReboot.setOnCheckedChangeListener((buttonView, isChecked) ->
                mDePrefs.edit().putBoolean(ExploitRunner.PREF_SOFT_REBOOT, isChecked).apply());

        switchDisableModules.setChecked(mDePrefs.getBoolean("disable_modules", false));
        switchDisableModules.setOnCheckedChangeListener((buttonView, isChecked) ->
                mDePrefs.edit().putBoolean("disable_modules", isChecked).apply());

        btnResetGuardSettings.setOnClickListener(v -> {
            BootGuard.reset(mDeCtx);
            BootGuard.setBootReceiverEnabled(this, true);
            ensureNotificationPermission();
            refreshGuardUi();
            Toast.makeText(this, R.string.guard_reset_done, Toast.LENGTH_SHORT).show();
        });

        txtAboutBody.setText(getString(R.string.about_body, BuildConfig.VERSION_NAME));
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERM);
        }
    }

    private void refreshGuardUi() {
        boolean paused = BootGuard.isPaused(mDeCtx);
        boolean epochMismatch = BootGuard.isEpochMismatch(mDeCtx);
        int fails = BootGuard.getFailCount(mDeCtx);
        bannerGuardPaused.setVisibility(paused ? View.VISIBLE : View.GONE);
        if (paused && epochMismatch) {
            String delta = GuardCore.epochDeltaSummary(BootGuard.getLeasedEpoch(mDeCtx), BootGuard.getCurrentEpoch());
            txtGuardPausedBody.setText(getString(R.string.guard_epoch_paused_body, delta));
            txtGuardStatus.setText(getString(R.string.guard_status_epoch_mismatch, delta));
            txtGuardStatus.setTextColor(getColor(R.color.pr_warn));
        } else if (paused) {
            txtGuardPausedBody.setText(getString(R.string.guard_paused_body, fails));
            txtGuardStatus.setText(getString(R.string.guard_status_paused, fails));
            txtGuardStatus.setTextColor(getColor(R.color.pr_warn));
        } else {
            OtaGuard.Observation ota = OtaGuard.observe(mDeCtx);
            if (ota.driftDetected) {
                txtGuardStatus.setText(getString(R.string.guard_status_ota_drift, ota.summary));
                txtGuardStatus.setTextColor(getColor(R.color.pr_warn));
            } else {
                txtGuardStatus.setText(getString(R.string.guard_status_ok, fails, BootGuard.MAX_CONSECUTIVE_FAILURES));
                txtGuardStatus.setTextColor(getColor(R.color.pr_on_surface_muted));
            }
        }
        mUpdatingGuardUi = true;
        switchBootStart.setChecked(BootGuard.isBootReceiverEnabled(this));
        mUpdatingGuardUi = false;
    }

    private void refreshStatus() {
        txtRootState.setText(R.string.status_checking);
        SystemStatusProbe.probeAsync(snap -> mMain.post(() -> {
            mWorkingSuPath = snap.suPath;
            if (snap.hookPresent) {
                BootGuard.markObservedSuccessIfPending(mDeCtx, mLogStore);
                refreshGuardUi();
            }
            switch (snap.rootState) {
                case ACTIVE:
                    txtRootState.setText(R.string.status_root_active);
                    txtRootState.setTextColor(getColor(R.color.pr_ok));
                    break;
                case TIMEOUT:
                    txtRootState.setText(R.string.status_root_timeout);
                    txtRootState.setTextColor(getColor(R.color.pr_warn));
                    break;
                case ERROR:
                    txtRootState.setText(R.string.status_root_error);
                    txtRootState.setTextColor(getColor(R.color.pr_err));
                    break;
                default:
                    txtRootState.setText(R.string.status_root_none);
                    txtRootState.setTextColor(getColor(R.color.pr_on_surface));
                    break;
            }
            if (snap.hookPresent && snap.rootState != SystemStatusProbe.RootState.ACTIVE) {
                txtHookState.setText(getString(R.string.status_hook_active) + " · " + getString(R.string.status_root_grant_hint));
            } else {
                txtHookState.setText(snap.hookPresent ? R.string.status_hook_active : R.string.status_hook_idle);
            }
            chipSelinux.setText("Unknown".equals(snap.selinux) ? getString(R.string.status_selinux_hidden) : snap.selinux);
            chipUptime.setText(formatUptimeLocalized(snap.uptimeMs));
            if (snap.ksuModulesCount >= 0) {
                chipModules.setText(String.valueOf(snap.ksuModulesCount));
            } else {
                chipModules.setText(R.string.status_modules_na);
            }
        }));
    }

    private void confirmPowerAction(boolean softReboot) {
        if (mWorkingSuPath == null) {
            Toast.makeText(this, R.string.power_need_root, Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(softReboot ? R.string.dlg_soft_reboot_title : R.string.dlg_reboot_title)
                .setMessage(softReboot ? R.string.dlg_soft_reboot_body : R.string.dlg_reboot_body)
                .setNegativeButton(R.string.dlg_cancel, null)
                .setPositiveButton(R.string.dlg_confirm, (d, w) ->
                        SystemStatusProbe.runPowerCommandAsync(mWorkingSuPath, softReboot, rc -> {
                            if (rc != 0) {
                                mMain.post(() -> Toast.makeText(
                                        this, getString(R.string.power_failed, rc), Toast.LENGTH_LONG
                                ).show());
                            }
                        }))
                .show();
    }

    private String formatUptimeLocalized(long elapsedMs) {
        long totalSec = elapsedMs / 1000L;
        long days = totalSec / 86400L;
        long hours = (totalSec % 86400L) / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        if (days > 0) {
            return getString(R.string.uptime_fmt_dhm, days, hours, mins);
        }
        return getString(R.string.uptime_fmt_hm, hours, mins);
    }

    private void updateRunButton() {
        boolean hooked = new File("/dev/df").exists();
        if (mRunning) {
            btnRun.setEnabled(false);
            btnRun.setText(R.string.btn_running);
        } else if (hooked) {
            btnRun.setEnabled(false);
            btnRun.setText(R.string.btn_already_run);
        } else {
            btnRun.setEnabled(mValidSuManagerPos >= 1 && mDeviceReport != null && mDeviceReport.isArm64);
            btnRun.setText(R.string.btn_run);
        }
    }

    private void startManualRun() {
        if (mRunning) return;
        mRunning = true;
        mLogStore.startNewRun("manual");
        selectTab(TAB_LOGS);
        selectLogFilter(LOG_CURRENT);
        outputView.setText(mLogStore.readCurrent());
        updateRunButton();

        mExec.execute(() -> {
            int rc = -99;
            try {
                rc = ExploitRunner.run(mDeCtx, this);
                mLogStore.finishRun(rc, "manual");
                final int finalRc = rc;
                if (finalRc == 0) {
                    BootGuard.markManualSuccess(mDeCtx, mLogStore);
                }
                String msg = finalRc == 0 ? getString(R.string.run_success)
                        : finalRc == 1 ? getString(R.string.run_err_ksud)
                        : finalRc == 2 ? getString(R.string.run_err_generic)
                        : getString(R.string.run_err_patch);
                mMain.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                Log.e(TAG, "exploit exception", e);
                mLogStore.appendCurrent("\nexception: " + e + "\n");
                mLogStore.finishRun(-1, "exception");
                report("\nexception: " + e + "\n");
            } finally {
                mMain.post(() -> {
                    mRunning = false;
                    updateRunButton();
                    refreshStatus();
                });
            }
        });
    }

    private void copyText(String label, String text, String toast) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAVE_LOG && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String content = getExportLogText();
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os != null) {
                    os.write(content.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    Toast.makeText(this, R.string.log_saved, Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, R.string.log_save_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private static class SuManagerEntry {
        final String packageName;
        final CharSequence label;
        final Drawable icon;

        SuManagerEntry(String pkg, CharSequence label, Drawable icon) {
            this.packageName = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    private static class SuManagerAdapter extends ArrayAdapter<SuManagerEntry> {
        SuManagerAdapter(Context ctx, List<SuManagerEntry> items) {
            super(ctx, R.layout.item_su_manager, items);
        }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            if (v == null || v.getTag() != Boolean.FALSE) {
                v = LayoutInflater.from(getContext()).inflate(R.layout.item_su_manager_closed, parent, false);
            }
            v.setTag(Boolean.FALSE);
            SuManagerEntry e = getItem(pos);
            ImageView icon = v.findViewById(R.id.iconApp);
            TextView label = v.findViewById(R.id.labelApp);
            if (e.packageName == null) {
                icon.setVisibility(View.GONE);
                label.setVisibility(View.VISIBLE);
                label.setText(e.label);
            } else {
                icon.setVisibility(View.VISIBLE);
                label.setVisibility(View.VISIBLE);
                icon.setImageDrawable(e.icon);
                label.setText(e.label);
            }
            return v;
        }

        @Override
        public View getDropDownView(int pos, View v, ViewGroup parent) {
            if (v == null || v.getTag() != Boolean.TRUE) {
                v = LayoutInflater.from(getContext()).inflate(R.layout.item_su_manager, parent, false);
            }
            v.setTag(Boolean.TRUE);
            SuManagerEntry e = getItem(pos);
            ImageView icon = v.findViewById(R.id.iconApp);
            TextView label = v.findViewById(R.id.labelApp);
            icon.setImageDrawable(e.icon);
            icon.setVisibility(e.packageName == null ? View.GONE : View.VISIBLE);
            label.setText(e.label);
            return v;
        }

        @Override
        public boolean isEnabled(int pos) {
            return getItem(pos).packageName != null;
        }
    }
}
