# Changelog

## 4.7-phantom.7
- **Fixed cold-launch crash without root (`NullPointerException`):** `MainActivity.onCreate()` previously called `setupManagers()` -> `updateRunButton()` before `setupCompatibilityCard()` initialized `mDeviceReport`. Whenever `/dev/df` did not exist (after a full reboot without active root), opening the app immediately crashed on `mDeviceReport.isArm64`. Swapped initialization order and added a defensive `mDeviceReport != null` guard.

## 4.7-phantom.6
- **Boot retry & failure alert:** notify on the first boot failure, allow one `BOOT_COMPLETED` retry after an early `LOCKED_BOOT_COMPLETED` non-zero exit in the same boot cycle, and harden `BootReceiver` exception handling (`Throwable`).

## 4.7-phantom.5
- **`GuardCore` & `Epoch Lease`:** extracted pure-JVM boot-guard state machine with BFS verification tests, fixed pending/failure reset bug, and added Epoch Lease tracking.
- **Atomic `RunLogStore` & ExitInfo export:** `fd.sync()`, atomic `.tmp -> rename` writes with 16 KiB hysteresis, and `ApplicationExitInfo` export.
- **Observation-only `OtaGuard`:** warns when `ro.boot.vbmeta.digest`, `ro.boot.slot_suffix`, or Epoch Lease change (no autorun changes).
- **Read-only Quick Settings tile (`StatusTileService`):** displays current root/guard status; tap opens `MainActivity` and never triggers the exploit.

## 4.7-phantom.4
- **BootGuard `BOOT_COUNT` fix:** counts at most one autorun attempt/failure per hardware `BOOT_COUNT` so `LOCKED_BOOT_COMPLETED` + `BOOT_COMPLETED` cannot burn both failures in a single boot.
- **Soft reboot pending reconciliation:** clears `boot_pending` automatically whenever `/dev/df` is observed active (in `BootReceiver` and `MainActivity.refreshStatus()`).
- **Runtime `POST_NOTIFICATIONS` request:** requests notification permission on Android 13+ when enabling Start at Boot or resetting BootGuard.
- **Settings Reset & Switch listener fix:** Settings Reset now also re-enables `BootReceiver` (matching the warning banner), and `refreshGuardUi()` suppresses `switchBootStart`'s listener during programmatic updates.

## 4.7-phantom.3
- Added **Soft Reboot** (`setprop ctl.restart zygote`) and **Reboot** buttons with confirmation dialogs inside the System Status card.
- `SystemStatusProbe` now checks multiple `su` paths (`su`, `/system/bin/su`, `/system/xbin/su`, `/data/adb/ksu/bin/su`).
- Added clear hint to grant `Superuser` access to `PhantomRoot` in KernelSU when `/dev/df` is present but `su` is not granted yet.

## 4.7-phantom.2
- Replaced cramped 1-line status chips with 2-line label+value tiles (`SELINUX` / `АПТАЙМ` / `МОДУЛИ`) — zero clipping.
- Localized uptime formatting (`20ч 24м` / `2д 3ч 15м`) and changed `"Unknown"` SELinux label to `"Скрыт"` / `"Hidden"`.
- Fixed button height & text wrapping on `btnRun` (`minHeight=52dp`, `wrap_content`, shorter label).
- Disabled `ALL_CAPS` on buttons and shortened bottom log actions (`Копия` / `Экспорт` / `Файл` / `Очистить`) and Compatibility header (`Совместимость` + `Отчёт`).
- Fixed release workflow (`permissions: contents: write`, `softprops/action-gh-release@v2`).

## 4.7-phantom.1
Based on `diabl0w/DFRoot` `master` @ `7a6513a` (post-`v4.7`, including `libbase` fallback from PR #185). `ExploitRunner.java`, `jni/`, and `lkm/` are untouched.

- Added full EN / RU localization (`values/strings.xml`, `values-ru/strings.xml`).
- Rebuilt UI with native Android 12+ Material You dynamic colors (light & dark themes, 3 tabs: Home / Logs / Settings, zero extra dependencies).
- Added read-only `SystemStatusProbe` (root `uid=0` with timeout, SELinux, uptime, `/dev/df`, KSU modules count).
- Added universal `DeviceCheck` pre-flight card with kernel `6.1` note and one-tap diagnostic report copy.
- Added persistent `RunLogStore` (current / previous / boot logs in device-protected storage, completion markers, unfinished-run banner, copy/share/save/clear).
- Added `BootGuard` & `SoftRebootGate` in `BootReceiver` (`goAsync()`, `INFLIGHT` dedup, auto-pause after 2 consecutive failed/unfinished boot runs, notification alert).
- Updated GitHub Actions workflow to output `PhantomRoot_*.apk`.
