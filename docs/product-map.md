# Mapa de producto — qué existe hoy

**Última reconciliación**: 2026-12-14 (fuente ejecutable: código + tests +
`contracts/openapi.yaml`). Distingue siempre **implemented today** de
**target/visión** (`docs/prd-v2.md`).

---

## Plataformas

| Plataforma | Estado | Base local | Build |
| :--- | :--- | :--- | :--- |
| **iOS (iPhone/iPad)** | Activa, App Store (`com.pepinillo.app`, 1.3.1 build 17 enviada a Apple el 2026-12-15; `main` en v1.4.0 build 18) | SwiftData `SchemaV8` (CloudKit-safe `#1055`, `PepinilloLocal.sqlite` en App Group) | `xcodebuild -scheme "Pepinillo Dev"` |
| **watchOS** | Activa, companion completo (timer/tasks/dashboard) | Compartida con iOS vía `WatchConnectivityClient` (ticks 1 Hz) | scheme `Pepinillo Dev` (embed watch) |
| **macOS (`PepinilloMac`)** | Activa, App Store (`com.pepinillo.app`, 1.3.1 build 17 enviada a Apple el 2026-12-15; `main` en v1.4.0 build 18 con Live Activities Mac en SDK 27.3+; menu bar + Notch + Quick Capture + Spotlight + Dock arc) | SwiftData `SchemaV8` local; **nota**: `syncModeClient.reconcile` aún no cableado en `MacAppBootstrap` | scheme `PepinilloMac Dev` |
| **Android (phone/tablet)** | Activa, Play Store (`dev.creapolis.pepinillo`; 3.2.0 build 32 publicada el 2026-12-15; `main` lleva v3.2.1 build 33 con las correcciones posteriores) | Room v16 (7 entidades, `schemas/` 8–16; auto-reparación `users.birthDate` #1082) | `./gradlew :app:assembleDebug` |
| **Wear OS** | Activa, companion (timer/tasks/stats, Tiles, Complications, FGS `specialUse`) | Snapshot + DataLayer (`/pepinillo/{timer,tasks,stats,theme,user}`) | `./gradlew :wear:assembleDebug` |
| **Backend Go** | Activa, producción `api.ppn.creapolis.dev` (VPS IONOS + Caddy) | PostgreSQL 16 + Redis 7 (`migrations/000001..000021`) | `go test ./...`, `deploy.yml` |
| **Web (`web/`)** | **SHIPPED + PARIDAD MAC** (epic #809 cerrado + issue #871: PWA `app.pepinillo.app` + landing `pepinillo.app`; design system idéntico a PepinilloMac — tokens AppTheme.classic, sidebar Reminders con filtros de Plan, toolbars por panel, ring de Foco con malla ambiente y PhaseColors, menús contextuales, Panel = Mac Today, Plan = tabla con inspector lateral, Estadísticas, Calendario, Preferencias por pestañas, Ayuda, atajos de MacCommands, modo Zen y mini temporizador flotante; móvil con gramática Mac táctil) | IndexedDB (`idb`) | `pnpm test` / `make test-web` |
| **Windows (`windows/`)** | **REANUDADA** (epic #573): mismas pantallas y paletas que PepinilloMac con controles Fluent — Foco con anillo y malla ambiente, Plan con filtros, tabla e inspector, Panel, Estadísticas 7/30/365, Calendario de bloques, Ajustes por pestañas, Ayuda; bandeja con panel, mini temporizador, captura rápida, atajos globales, progreso en la barra de tareas, recordatorios y sesión recuperable. Sin publicar: falta smoke en equipo físico #575 + Partner Center #568 | SQLite (EF Core) en la carpeta privada de la app | `windows-build.yml` (Core tests, x64/ARM64, MSIX y recorrido de la interfaz con capturas) |

---

## Capacidades implementadas hoy

### Motor de foco (4 modos, paridad obligatoria)
- **Pomodoro** (free): 25/5/15 configurable, ciclo largo, auto-advance.
  iOS `PomodoroStrategy`; Android `FocusMode.Pomodoro` (25:00 free); backend
  `focus_mode.go` fases `work/short_break/long_break`.
- **Flowtime** (Pepinillo+): count-up, descansos sugeridos por fórmula
  (<25→5, <50→8, <90→10, ≥90→15). Android `FocusMode.Flow` (Pro).
- **Time Block** (Pepinillo+): duración planificada (60 min default) +
  midpoint check-in. Android `FocusMode.Blocks` (Pro).
- **Stopwatch** (free): count-up libre. Android `FocusMode.Chrono` (free).
- Anclaje a wall-clock, recuperación de sesiones huérfanas (ghost resume),
  hold de espera de fase, reconciliador backend `session_reconciler.go` (TTL
  `FOCUS_SESSION_STALE_TTL_HOURS`, default 168 h).

### Tareas
- CRUD + subtareas + prioridad + energía (`deep`/`shallow`/`admin`) + recurrencia
  con generación server-side (ventana 14 días, cron 24 h) y generación manual
  (`POST /api/v1/tasks/recurrences/generate`, máx. 370 días).
- Import desde **Apple Reminders** (iOS) y **EventKit Calendar** (iOS);
  **Calendar** propio multiplataforma (mes + detalle día).
- Límite free: **10 tareas activas** (antes 3, #1118) (`FREE_TASK_LIMIT` Android, cap iOS #216).
- Reordenamiento drag-and-drop (iOS/Mac sí; Android vía arrastre desde el mango en Plan con orden «Personalizado», en teléfono y tablet).

### Ecosistema Apple
- Widgets Home/Lock (iOS), **Live Activity + Dynamic Island**, **Control Center**
  (iOS 18+), **Share Extension** (`PepinilloShareExtension`), **App Intents/Siri**
  (start/pause/skip), Spotlight (iOS + macOS con deep-link `pepinillo://task/`),
  **HealthKit** (Mindful Minutes, write-only), Dashboard/Statistics macOS (⌘4,
  7D/30D/Year).
- Paridad de retención, fechas naturales y huecos de foco (#732–#735, #991,
  #992, #994): recordatorio diario con racha real, Home Screen quick actions,
  celebración de récord de racha, resumen semanal notificado, fechas naturales en
  captura rápida y tarjeta de huecos de calendario.
- **macOS nativo**: `NSStatusItem` + `NSPopover` (1 Hz `MacPresencePulse`),
  estilos de menú (Countdown/Time only/Icon only), atajos globales
  (`⌃⌥Space`, `⌃⌥T` Quick Capture, `⌃⌥→`, `⌃⌥X`, `⌃⌥P`), Dock menu + badge +
  progress arc, panel Notch (v2.1, hold de fase), Services "Add Task to
  Pepinillo", muestreo opt-in de app en primer plano (`AppActivityUsageStore`).

### Ecosistema Android
- **Deep links (`pepinillo://focus`, `plan`, `dashboard`, `task/{id}`)** declarados
  en el Manifest con `singleTop`, consumo de ruta pendiente tras onboarding y
  back stack limpio; **tile de Quick Settings** en el teléfono (estado
  parado/en marcha/pausado; iniciar, pausar y parar con el mismo gate de
  funciones que la app, enrutado por el FGS); **compartir a Pepinillo**
  (#1072 S4: `ACTION_SEND` text/plain abre una captura rápida translúcida
  sobre la app de origen con título prellenado y chip de fecha sugerida por
  `NaturalDateParser`; `CreateTaskFunction` aplica el gate del plan free);
  **AppFunctions para Gemini**
  (#912 + #1072 S3: `createTask`, `startFocus`, `pauseFocus`, `skipPhase` con
  metadata del agente y guardas en tests; requieren Android 16+ y
  Connected Apps); **«Dónde cabe foco hoy»** (#1031: lectura local
  `READ_CALENDAR` con divulgación prominente previa, motor compartido de huecos
  ≥25 min, tarjeta M3 Expressive en Plan/Today solo Pepinillo+ y lanzamiento de
  Time Block recortado al hueco); **Glance widgets** (Focus →
  Focus, Tasks → Plan, DailyStats → Dashboard), notificación persistente FGS
  con cronómetro y notificaciones de fase/recordatorio/resumen enrutadas a su
  pantalla, **Tiles** (Focus, Tasks Pro) y **Complications** (SHORT_TEXT,
  LONG_TEXT, RANGED_VALUE) en Wear OS, **Google Play In-App Review** tras 3
  sesiones con never-prompt-again, sonidos/paisajes (8 soundscapes), PiP
  automático al salir de la app con timer corriendo.
- **Paquete de retención 3.1.0** (PRs #728/#731): recordatorio diario con
  racha real (`StreakProtectionService` + `FeatureGate.isPro`, plurales
  es/en/pt), launcher shortcuts (*Iniciar foco* / *Tareas* con guard de
  onboarding), celebración de récord de racha integrada en el journal sheet
  (regla pura `StreakRecordCelebration`, latch anti-repetición, banner
  fallback, haptic "award") y **resumen semanal notificado** (domingo 18:00,
  WorkManager en cascada, dedup 6 días, deep-link al Dashboard). Políticas
  Play vigentes: targetSdk 36 + Billing Library 8.3.0 (vía RevenueCat 10.30.1).

### Sincronización y cuentas
- **Offline-first**: todo funciona sin cuenta; sync es opcional y premium.
- **Apple CloudKit dual-store** (`PersistenceStoreRouter`): `.local` →
  `.appleCloud` (Pepinillo+) o `.backend` (Everywhere/AI+), migración y
  export-import entre stores.
- **Backend LWW** (Everywhere/AI+): `/sync/initial-upload`, `/sync/full`
  (paginado cursor `updatedAt|id`), `/sync/sessions`, `/tasks/sync`,
  `PUT /preferences`; WebSocket `/api/v1/ws` con eventos push server→client.
- **Auth**: email+password con verificación obligatoria para datos, Google y
  Sign in with Apple (nonce + revocación al borrar cuenta), refresh rotation
  con detección de robo, rate limiting por IP e identidad.
- **Wear/Watch companion sync**: DataLayer Android (cola offline 40 comandos +
  watchdog 5 s), `WatchConnectivityClient` iOS (1 Hz throttle).

### Monetización (v3.1)
- Productos: `com.pepinillo.app.pro.lifetime` ($19.99, **Pepinillo+**),
  `pro.monthly` ($4.99) y `pro.annual` ($34.99, **Everywhere/AI+**);
  precios LATAM $9.99/$2.49/$17.99.
- Tiers backend: `free`, `pepinillo_plus`, `everywhere_monthly`,
  `everywhere_annual` (`EffectiveTierAt` con lifetime sticky).
- **IA on-device** (Pepinillo+): Foundation Models (`iOS/macOS 26+`) con
  fallback de plantilla (`OnDeviceReportGenerator` → `TemplateReportGenerator`).
- **IA cloud** (Everywhere/AI+): `/api/v1/ai/*` con 100 créditos/mes, deduct
  atómico con refund, Gemini + fallback. `ml_service` FastAPI opcional.
- Webhook RevenueCat con dedupe `webhook_events` y claims `purchase_claims`.

### Seguridad y observabilidad backend
- JWT HS256 (access 15 min / refresh 30 d, HMAC-hashed en Redis), email
  verification gate, fail-closed en producción (`REFRESH_TOKEN_HASH_KEY` ≥32
  bytes, CORS sin `*`, `APPLE_BUNDLE_ID`), rate limiters duales, Sentry,
  `/health/*` con deps/metrics/prometheus/alerts/slo.

---

## Deuda y gaps conocidos (verificar en Issues antes de actuar)

- `PepinilloMac` no cablea `syncModeClient.reconcile` (solo `.local` hoy).
- CI Android ejecuta la suite unitaria completa de `:app` y `:wear` y
  `assembleDebug` de ambos módulos (#1063); los tests instrumentados de Room
  (`MigrationTest`) siguen corriendo solo en local.
- CI iOS ejecuta solo subconjuntos `-only-testing:` (fast/full); no toda la
  suite de 1,098 tests corre en cada PR.
- Errores HTTP aún no RFC 9457 (envolvente `{"error": ...}` vigente; objetivo
  en `ADR-0003` para endpoints nuevos).
