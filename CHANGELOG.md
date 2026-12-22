# Changelog

## 4.7-phantom.1
Based on `diabl0w/DFRoot` v4.7 (`ExploitRunner`, `jni/`, and `lkm/` untouched).

- Added full EN / RU localization (`values/strings.xml`, `values-ru/strings.xml`).
- Rebuilt UI with native Android 12+ Material You dynamic colors (light & dark themes, 3 tabs: Home / Logs / Settings, zero extra dependencies).
- Added read-only `SystemStatusProbe` (root `uid=0` with timeout, SELinux, uptime, `/dev/df`, KSU modules count).
- Added universal `DeviceCheck` pre-flight card with kernel `6.1` note and one-tap diagnostic report copy.
- Added persistent `RunLogStore` (current / previous / boot logs in device-protected storage, completion markers, unfinished-run banner, copy/share/save/clear).
- Added `BootGuard` & `SoftRebootGate` in `BootReceiver` (`goAsync()`, `INFLIGHT` dedup, auto-pause after 2 consecutive failed/unfinished boot runs, notification alert).
- Updated GitHub Actions workflow to output `PhantomRoot_*.apk`.
