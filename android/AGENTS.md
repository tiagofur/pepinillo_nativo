# android/AGENTS.md — Android y Wear OS Nativo

Mapa rápido para agentes que tocan `android/**`. Arquitectura completa:
[`../docs/architecture.md`](../docs/architecture.md) §4.

---

## Proyecto Gradle

- Módulos: `:app` (phone/tablet/foldable — `applicationId
  dev.creapolis.pepinillo`, `compileSdk 37`, `minSdk 29`, `targetSdk 36`,
  `versionName 3.2.0`, `versionCode 32`) y `:wear` (Wear OS — `minSdk 26`,
  `targetSdk 36`, `versionCode 10032`, `versionName 3.2.0`).
- Catálogo de versiones: `gradle/libs.versions.toml` (AGP, Kotlin, Compose BOM,
  Hilt, Room, Ktor, RevenueCat, Wear Compose/Tiles, Glance, WorkManager,
  Play Review). Gradle 9.6.1, toolchain JVM 21, target JVM 17.
- Firebase no se usa en Android (sin `google-services.json` ni plugins/SDKs de
  Firebase). `local.properties` y la firma de release (`key.properties` +
  `pepinillo.jks`) son locales y los ignora `android/.gitignore` (#1064).
- Room: version 16, `exportSchema = true` (schemas en `app/schemas/`),
  migraciones `MIGRATION_1_2..MIGRATION_15_16` (incluye auto-reparación `15→16`
  para `users.birthDate` #1082) — toda nueva migración añade schema JSON
  exportado.

## Arquitectura `:app`

Paquete base `dev.creapolis.pepinillo`:

- `core/`: `auth/` (EncryptedSharedPreferences, `SessionManager`),
  `billing/` (`SubscriptionManager`, `SubscriptionMapper` con gracia 3 días,
  `SubscriptionState`, `FeatureGate` con `FREE_TASK_LIMIT=10`),
  `identity/`, `network/` (Ktor+OkHttp, refresh automático), `result/`.
- `data/`: Room v16 (7 entidades: Task, FocusSession, DailyStats, Subtask,
  ProductivityReport, User, PreferenceSync), DataStore, `sync/` (`SyncEngine`
  serializado con `SyncLock`, `SettingsSyncEngine` (17 claves),
  `InitialSyncManager` download-then-swap, `SyncWebSocketClient`
  (`Sec-WebSocket-Protocol: bearer, <jwt>`), `SyncWorker` 15 min).
- `domain/`: `timer/FocusEngine` (4 Hz, estados `Idle/Running/Paused/
  WaitingForNext`), `report/` (remote → on-device stub → template),
  `soundscape/` (8 paisajes), `streak/`, `tasks/` (incl. `NaturalDateParser`,
  motor de huecos de calendario).
- `feature/`: shell `Focus / Plan / Dashboard / More`
  (`NavigationSuiteScaffold`, `ListDetailPaneScaffold` adaptativo en Tasks y
  Dashboard), `FocusMode` = `Pomodoro`/`Flow`/`Blocks`/`Chrono`, drag-to-reorder
  en Plan, `FocusGapsCard` (`READ_CALENDAR` + divulgación prominente previa,
  Pepinillo+), paywall, auth (merge vs wipe), onboarding, `InAppReviewManager`
  (3 sesiones).
- `platform/` + `appfunctions/`: deep links `pepinillo://*`, Share
  `QuickCaptureActivity` (`ACTION_SEND` text/plain), Gemini AppFunctions
  (`createTask`, `startFocus`, `pauseFocus`, `skipPhase` para Android 16+).
- `widget/`: Glance (FocusTimer, Tasks, DailyStats) + `FocusTimerRecovery`.
- `service/`: `FocusTimerService` (FGS `specialUse` + recovery prefs;
  notificación promovida a Live Update con `ProgressStyle` en API 36+,
  `DecoratedCustomViewStyle` en API 29–35),
  `FocusTileService` (Quick Settings tile), recordatorios diarios,
  BootCompletedReceiver.
- PiP automático en `onUserLeaveHint` con timer `Running`.

## Arquitectura `:wear` (Wear OS)

- `presentation/`: `HorizontalPager` 4 páginas (Stats/Timer/Tasks/
  Diagnostics) + ambiente dimming.
- `data/`: `WearDataStore` (flows en memoria), `WearSnapshotStore`
  (SharedPrefs), `WearPendingCommandQueue` (máx 40, coalescida),
  `WearCommandWatchdog` (5 s revert de updates optimistas).
- `service/`: `WearSyncListenerService` (DataItems
  `/pepinillo/{timer,tasks,stats,user,theme}`, evento
  `/pepinillo/event/phase_complete`, cola al reconectar),
  `WearFocusService` (FGS + OngoingActivity).
- `tile/` + `complication/`: `FocusTileService` (freshness 30/60 s),
  `TasksTileService` (Pro, máx 4), `FocusComplicationDataSource`
  (SHORT_TEXT/LONG_TEXT/RANGED_VALUE, recalc por epoch).

## Verificación

```bash
cd android && ./gradlew :app:testDebugUnitTest :wear:testDebugUnitTest
cd android && ./gradlew :app:assembleDebug :wear:assembleDebug
./gradlew :app:connectedDebugAndroidTest   # MigrationTest (instrumentado)
```

CI: `.github/workflows/android-test.yml` corre la suite unitaria completa de
`:app` y `:wear` y `assembleDebug` de ambos módulos (#1063); en local,
`make test-android assemble-android`.
