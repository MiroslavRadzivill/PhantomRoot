<div align="center">

# PhantomRoot

**A cleaner, localized, safety-hardened fork of [diabl0w/DFRoot](https://github.com/diabl0w/DFRoot) (`v4.7`)**

[![License: GPL v2](https://img.shields.io/badge/License-GPLv2-blue.svg?style=flat-square)](LICENSE)
![Android](https://img.shields.io/badge/Android-12%2B%20%28API%2032%2B%29-3DDC84?style=flat-square&logo=android&logoColor=white)
![Arch](https://img.shields.io/badge/ABI-arm64--v8a-0984E3?style=flat-square)
![Upstream](https://img.shields.io/badge/Upstream-DFRoot%20v4.7-6C5CE7?style=flat-square)

**English** · [Русский](#-русский)

</div>

---

> **Upstream exploit untouched:** `app/src/main/jni/`, `lkm/`, and `ExploitRunner.java` are kept identical to `diabl0w/DFRoot` (`v4.7`). All fork changes live in the UI, localization, diagnostics, persistent logging, and boot-guard layers.

## What's New vs Upstream `DFRoot v4.7`

- **EN / RU Localization:** extracted all hardcoded strings into `values/strings.xml` and `values-ru/strings.xml`.
- **Material You UI (zero extra dependencies):** native Android 12+ dynamic colors (`system_accent1_*` / `system_neutral*_*`), light & dark themes, and a clean 3-tab layout (**Home / Logs / Settings**).
- **Read-only Status Screen (`SystemStatusProbe`):** live `uid=0` root check (timeout-protected), SELinux mode, uptime, hook status (`/dev/df`), and KernelSU module count.
- **Pre-flight Compatibility Check (`DeviceCheck`):** device model, Android / security patch, kernel release, inferred KMI, ABI, system path visibility, kernel `6.1` note, and one-tap report copy.
- **Persistent Logs & Export (`RunLogStore`):** two rotating generations (`current.log` / `previous.log`) + dedicated `boot.log` in device-protected storage (survives reboots), completion markers, unfinished-run warning, **Copy / Share / Save to file / Clear**.
- **BootGuard & SoftRebootGate (`BootGuard` + `BootReceiver`):**
  - `goAsync()` + `INFLIGHT` deduplication against duplicate `LOCKED_BOOT_COMPLETED` / `BOOT_COMPLETED` triggers.
  - Auto-pauses **Start at Boot** after 2 consecutive failed/unfinished boot runs and notifies the user.
  - `SoftRebootGate` caps automatic soft reboots to at most once per `BOOT_COUNT`.

## Credits

- Upstream: [diabl0w/DFRoot](https://github.com/diabl0w/DFRoot) (`GPL-2.0`)
- Diagnostics & safety patterns inspired by:
  - [Claude-Reverser/DFRoot-Samsung](https://github.com/Claude-Reverser/DFRoot-Samsung) (`RunLogStore`, read-only `RootCheck`, 3-tab layout)
  - [a2333c/DFRoot](https://github.com/a2333c/DFRoot) (`DeviceCheck`, `BootReceiver` `INFLIGHT` dedup, boot log)
  - [kun520ovo/DFRoot-Shizuku](https://github.com/kun520ovo/DFRoot-Shizuku) (`SoftRebootGate`)

## Signing Note

`applicationId` stays `df.root` so the fork cannot run side-by-side with upstream `DFRoot` (avoiding duplicate boot autoruns). Uninstall upstream `DFRoot` before installing a build signed with the fork key.

---

## 🇷🇺 Русский

**PhantomRoot** — форк [diabl0w/DFRoot](https://github.com/diabl0w/DFRoot) (`v4.7`) с переработанным интерфейсом Material You, русским языком, проверкой совместимости, сохраняемыми логами и защитой автозапуска от бутлупа.

**Эксплойт, `ExploitRunner.java`, `jni/` и `lkm/` апстрима не изменены.**

### Что добавлено
1. **Русский и английский язык** (`values/strings.xml`, `values-ru/strings.xml`).
2. **Material You без тяжёлых библиотек** — нативные динамические цвета Android 12+ (`minSdk = 32`), светлая и тёмная темы, 3 вкладки (**Главная / Логи / Настройки**).
3. **Экран статуса (`SystemStatusProbe`)** — проверка `uid=0` (с таймаутом), SELinux, аптайм, флаг `/dev/df` и число модулей KernelSU.
4. **Проверка совместимости (`DeviceCheck`)** — модель, Android / патч, ядро, KMI, ABI, видимость системных путей, предупреждение по ядру `6.1` и копирование отчёта в 1 тап.
5. **Логи с сохранением и экспортом (`RunLogStore`)** — 2 поколения (`Текущий` / `Предыдущий`) + лог `Автозапуск` в device-protected storage, метки завершения, предупреждение о прерванном прошлом запуске, **Копировать / Поделиться / Сохранить в файл / Очистить**.
6. **Autorun с защитой от бутлупа (`BootGuard` + `SoftRebootGate`)** — защита от двойного триггера (`INFLIGHT`), автопауза `Start at Boot` после 2 подряд неудачных/незавершённых загрузок с уведомлением и кнопкой сброса, ограничение soft reboot не чаще 1 раза за загрузку.

### Важно
`applicationId` оставлен `df.root`, чтобы оригинал и форк не могли случайно включить двойной автозапуск одновременно. Перед первой установкой удалите оригинальный `DFRoot`.
