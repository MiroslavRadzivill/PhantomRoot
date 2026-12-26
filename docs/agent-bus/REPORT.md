# Отчёт по Задаче 001 + Read-Only Causal Bus v1

Исполнитель: Antigravity.

## Коммиты (в `master`)
- `6b6ad45` — **GuardCore + Epoch Lease + fsync/atomic RunLogStore + ApplicationExitInfo** (`GuardCore.java`, `BootGuard.java`, `RunLogStore.java`, `MainActivity.java`, `tests/GuardCoreTest.java`, `values/strings.xml`, `values-ru/strings.xml`). CI `51792872929` = `success`.
- `4143cc5` — **Read-Only Causal Bus v1** (`CausalBusProvider.java`, `AndroidManifest.xml`). CI [`51818258583`](https://github.com/MiroslavRadzivill/PhantomRoot/actions/runs/51818258583) = **`completed / success`** (все 8 LKM + `build-phantomroot`).

## Что сделано по Задаче 001
1. `GuardCore.java`: чистый JVM-автомат без Android-зависимостей; исправлены оба бага (`markObservedSuccessIfPending()` больше не сбрасывает счётчик без `pending`; дедупликация при `BOOT_COUNT == -1`), добавлен `Epoch Lease` (`FINGERPRINT`, `SECURITY_PATCH`, kernel, `VERSION_CODE`).
2. `tests/GuardCoreTest.java`: исчерпывающий тест (`13 860` проверок) — зелёный локально и в CI.
3. `RunLogStore.java`: `fd.sync()`, атомарная запись `.tmp → rename`, гистерезис обрезки 16 KiB.
4. `MainActivity.java`: `switchBootStart` вызывает `ensureEpochLease` вместо неявного `reset()`, ручной `rc==0` вызывает `markManualSuccess()`, в Share/Save добавлены последние 5 `ApplicationExitInfo`.

## Дополнительно: Read-Only Causal Bus v1
- `df.root.causal` (`CausalBusProvider.java`): `protectionLevel="signature"` (`com.neuromaniac.permission.READ_CAUSAL_BUS`), только `call("causal.v1.query", pkg, null)`, без root-вызовов.
- Отдаёт безопасные улики: `ROOT_EPOCH_MISMATCH`, `ROOT_BOOT_PAUSED`, `ROOT_BOOT_FAIL_COUNT`, `ROOT_BOOT_ENABLED`, последний `rc=` из `RunLogStore`.

## Границы и остаток
- `jni/`, `lkm/`, `ExploitRunner.java` не трогались, секретов в репо нет.
- Из `TASK.md` не делалось: удаление `SettingsActivity` (отдельным небольшим коммитом при необходимости) и неделя shadow-логирования Epoch Lease перед жёсткой паузой.

## Задача 002: OTA-сторож + QS-плитка статуса
- `OtaGuard.java`: наблюдение за изменением `ro.boot.vbmeta.digest`, `ro.boot.slot_suffix` и расхождением `Epoch Lease` при открытии `MainActivity` (только предупреждение, поведение автозапуска не меняется).
- `StatusTileService.java` + `ic_qs_root.xml` + `AndroidManifest.xml`: плитка показывает `Root активен` / `Пауза Epoch Lease` / `Пауза BootGuard` / `Автозапуск выкл.` / `Ожидание`; тап открывает `MainActivity` и не запускает эксплойт.
- `jni/`, `lkm/`, `ExploitRunner.java` не трогались.

## Обновление: удаление Causal Bus
- Удалён `Read-Only Causal Bus v1` (`CausalBusProvider.java` и `READ_CAUSAL_BUS` из манифеста). `StatusTileService` и `OtaGuard` сохранены.

## Финальный статус (`f7a25b1`, CI `51839875035` = `success`)
- Все 8 LKM + `build-phantomroot` зелёные; свежий подписанный APK `CN=Neuromaniac AI` передан пользователю.
- Остаток на следующий шаг (по ревью Muse): по желанию убрать мёртвую `SettingsActivity` и проверить `OtaGuard` + QS-плитку на устройстве.
