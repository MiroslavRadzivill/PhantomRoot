<div align="center">

# PhantomRoot

**A cleaner, localized, safety-hardened fork of [diabl0w/DFRoot](https://github.com/diabl0w/DFRoot) (`master` @ `7a6513a`, post-`v4.7`)**

[![Release](https://img.shields.io/github/v/release/MiroslavRadzivill/PhantomRoot?style=flat-square&color=00B894)](https://github.com/MiroslavRadzivill/PhantomRoot/releases/latest)
[![License: GPL v2](https://img.shields.io/badge/License-GPLv2-blue.svg?style=flat-square)](LICENSE)
![Android](https://img.shields.io/badge/Android-12%2B%20%28API%2032%2B%29-3DDC84?style=flat-square&logo=android&logoColor=white)
![Arch](https://img.shields.io/badge/ABI-arm64--v8a-0984E3?style=flat-square)
![Upstream](https://img.shields.io/badge/Upstream-DFRoot%207a6513a-6C5CE7?style=flat-square)

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/MiroslavRadzivill/PhantomRoot"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" height="44" alt="Get it on Obtainium" /></a>

**English** · [Русский](#-русский)

</div>

---

> **Upstream exploit untouched:** `app/src/main/jni/`, `lkm/`, and `ExploitRunner.java` are kept identical to `diabl0w/DFRoot` (`master` commit `7a6513a`, post-`v4.7`, including the `libbase` fallback from PR #185). All fork changes live in the UI, localization, diagnostics, persistent logging, power actions, and boot-guard layers.

## Download & Verification

| Asset | Size | SHA-256 |
| --- | --- | --- |
| [`PhantomRoot_4.7-phantom.4.apk`](https://github.com/MiroslavRadzivill/PhantomRoot/releases/latest/download/PhantomRoot_4.7-phantom.4.apk) | 122.6 KB (`125 589` B) | `3ab845ff890ebddc34292c973f9d8583dc536008a6403dfe8237c03d2f2e669d` |
| [`PhantomRoot_4.7-phantom.4-SHA256SUMS`](https://github.com/MiroslavRadzivill/PhantomRoot/releases/latest/download/PhantomRoot_4.7-phantom.4-SHA256SUMS) | 96 B | Checksum file |

> **Signing certificate SHA-256:** `B9:8B:CA:C7:0D:05:E9:82:2A:70:6C:52:35:C6:1B:3E:19:CF:38:98:CA:65:04:CD:55:6D:4B:F3:08:5E:A1:03` (`CN=Neuromaniac AI`)

## What's New vs Upstream (`7a6513a`)

- **EN / RU Localization:** extracted all hardcoded strings into `values/strings.xml` and `values-ru/strings.xml`.
- **Material You UI (zero extra dependencies):** native Android 12+ dynamic colors (`system_accent1_*` / `system_neutral*_*`), light & dark themes, 3-tab layout (**Home / Logs / Settings**), clean 2-line status tiles, and no `ALL_CAPS` clipping.
- **Read-only Status Screen & Power Actions (`SystemStatusProbe`):** live `uid=0` root check across multiple `su` paths (`su`, `/system/bin/su`, `/system/xbin/su`, `/data/adb/ksu/bin/su`), SELinux mode, localized uptime, hook marker (`/dev/df`), KernelSU module count, grant hint, and confirmation-guarded **Soft Reboot** / **Reboot** buttons.
- **Pre-flight Compatibility Check (`DeviceCheck`):** device model, Android / security patch, kernel release, inferred KMI, ABI, system path visibility, kernel `6.1` note, and one-tap report copy.
- **Persistent Logs & Export (`RunLogStore`):** two rotating generations (`current.log` / `previous.log`) + dedicated `boot.log` in device-protected storage (survives reboots), completion markers, unfinished-run warning, **Copy / Share / Save to file / Clear**.
- **BootGuard & SoftRebootGate (`BootGuard` + `BootReceiver`):**
  - `goAsync()` + `INFLIGHT` deduplication against duplicate `LOCKED_BOOT_COMPLETED` / `BOOT_COMPLETED` triggers.
  - Auto-pauses **Start at Boot** after 2 consecutive failed/unfinished boot runs and notifies the user.
  - `SoftRebootGate` caps automatic soft reboots to at most once per `BOOT_COUNT`.

## Credits

- Upstream: [diabl0w/DFRoot](https://github.com/diabl0w/DFRoot) (`GPL-2.0`, `master` @ `7a6513a` incl. PR #185 `libbase` fallback)
- Architectural ideas (implemented from scratch in this fork):
  - [Claude-Reverser/DFRoot-Samsung](https://github.com/Claude-Reverser/DFRoot-Samsung) (two-generation persistent run log, read-only root check, 3-tab layout)
  - [a2333c/DFRoot](https://github.com/a2333c/DFRoot) (pre-flight check, `BootReceiver` `INFLIGHT` dedup, boot log)
  - [kun520ovo/DFRoot-Shizuku](https://github.com/kun520ovo/DFRoot-Shizuku) (`SoftRebootGate`)

## Signing Note

`applicationId` stays `df.root` so the fork cannot run side-by-side with upstream `DFRoot` (avoiding duplicate boot autoruns). Uninstall upstream `DFRoot` before installing a build signed with the fork key.

---

## 🇷🇺 Русский

**PhantomRoot** — форк [diabl0w/DFRoot](https://github.com/diabl0w/DFRoot) (`master` @ `7a6513a`, после `v4.7`, включая `libbase` fallback из PR #185) с переработанным интерфейсом Material You, русским языком, проверкой совместимости, сохраняемыми логами, кнопками перезагрузки и защитой автозапуска от бутлупа.

**Эксплойт, `ExploitRunner.java`, `jni/` и `lkm/` апстрима не изменены.**

### Что добавлено
1. **Русский и английский язык** (`values/strings.xml`, `values-ru/strings.xml`).
2. **Material You без тяжёлых библиотек** — нативные динамические цвета Android 12+ (`minSdk = 32`), светлая и тёмная темы, 3 вкладки (**Главная / Логи / Настройки**), 2-строчные плитки статуса без обрезки текста.
3. **Экран статуса и перезагрузка (`SystemStatusProbe`)** — проверка `uid=0` по нескольким путям `su` (`su`, `/system/bin/su`, `/system/xbin/su`, `/data/adb/ksu/bin/su`), `SELinux`, локализованный аптайм, флаг `/dev/df`, число модулей KernelSU, подсказка о выдаче `su` и кнопки **«Софт-ребут»** / **«Перезагрузка»** с подтверждением.
4. **Проверка совместимости (`DeviceCheck`)** — модель, Android / патч, ядро, KMI, ABI, видимость системных путей, предупреждение по ядру `6.1` и копирование отчёта в 1 тап.
5. **Логи с сохранением и экспортом (`RunLogStore`)** — 2 поколения (`Текущий` / `Предыдущий`) + лог `Автозапуск` в device-protected storage, метки завершения, предупреждение о прерванном прошлом запуске, **Копия / Экспорт / Файл / Очистить**.
6. **Autorun с защитой от бутлупа (`BootGuard` + `SoftRebootGate`)** — защита от двойного триггера (`INFLIGHT`), автопауза `Start at Boot` после 2 подряд неудачных/незавершённых загрузок с уведомлением и кнопкой сброса, ограничение soft reboot не чаще 1 раза за загрузку.

### Важно
`applicationId` оставлен `df.root`, чтобы оригинал и форк не могли случайно включить двойной автозапуск одновременно. Перед первой установкой удалите оригинальный `DFRoot`.

---

<div align="center">
<sub>If PhantomRoot helps you, consider supporting it with a star ⭐<br/>Если проект полезен — поддержите его звездой ⭐</sub>
</div>
