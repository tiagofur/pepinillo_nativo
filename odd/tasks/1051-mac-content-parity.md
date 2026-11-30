# odd/tasks/1051-mac-content-parity.md

Issue: [#1051 — Mac M3: paridad de contenido Plan/Hoy/Stats con iOS](https://github.com/tiagofur/pepinillo_nativo/issues/1051)
Topología: **Delegated Direct** · Único escritor: implementador · Rama: `feat/1051-mac-content-parity` (base `main` @ `fb776658`)

## Specs (S1..S10)

- **S1** Celebración al completar en Mac — `planFilteredTasks` con `celebrating: store.completedCelebrationIDs` (retención 0.55 s paridad #1039 S1); check done con `conditionalAnimation(snappy, value: task.isCompleted)` en tabla (:349-351) e inspector (:83).
- **S2** Banners de undo (completado/borrado/fecha) con `conditionalTransition(.move(bottom)+.opacity)` + `conditionalAnimation(snappy)` sobre la presencia (paridad literal PlanTaskList.swift:94-112; hoy :115-121 y :793-859 secos).
- **S3** Tabla — `.conditionalAnimation(MotionTokens.smooth, value: tasks.map(\.id))` para insert/remove/reorder; composer ⇄ "New task" con `conditionalAnimation(snappy, value: composerPresented)` (:584-586).
- **S4** Inspector — crossfade al cambiar tarea en vez del `.id()` seco (:745); DatePicker "Schedule for…" con snappy (:226-235); subtareas con animation smooth + `.symbolEffect(.replace)` en checks (:280-313).
- **S5** Cabecera Hoy (huecos + energía) con snappy (:214-235); carga⇄tabla⇄vacío con crossfade (:200-208,:236-240).
- **S6** MacTodayView — selección de chart con snappy (:261-274); KPIs con `contentTransition(.numericText())` (:528-532); vacío⇄datos con crossfade (:226-231,:360-370,:450-475); callout período con smooth sobre `store.period`.
- **S7** MacStatisticsView — periodo con smooth (:267-274); Top activity card sin pop (:199-214); cifra grande numericText (:148).
- **S8** MacSettingsView filas condicionales con snappy (:315-322,:272-282,:509-515); MacAccountView login/logout con crossfade (:23-29) y flips de plan (:156-176); tema crossfade ya en M1.
- **S9** Dynamic Type — celdas `.frame(height: 30)` de MacPlanView (:253,:279,:287,:295,:303) pasan a `minHeight`.
- **S10** Suite verde; Mac compila.

## Out of Scope

- Crossfade agrupado↔plano (Mac no tiene modo agrupado — por diseño sidebar).
- Dock tile interpolación (→ #1043).
- iOS: sin cambios.

## Allowed edit surfaces

- `ios/Mac/MacPlanView.swift`, `ios/Mac/MacTaskInspectorView.swift`, `ios/Mac/MacTodayView.swift`, `ios/Mac/MacStatisticsView.swift`, `ios/Mac/MacSettingsView.swift`, `ios/Mac/MacAccountView.swift`
- `odd/tasks/1051-mac-content-parity.md`

## Tasks

- **T1** Celebración + banners + tabla (S1/S2/S3). **T2** Inspector (S4). **T3** Hoy/Stats/Settings/Account (S5-S9).

## Log

- 2026-11-29 — Creado tras merge de M2 (#1053, main `fb776658`).
- 2026-11-29 — T1 (`d5f8db78`): S1 celebración en `.today` vía `celebrating:` + checks animados; S2 banners undo con move+opacity y gates de presencia; S3 tabla conditionalAnimation sobre IDs + composer crossfade; S9 `height: 30` → `minHeight: 30`.
- 2026-11-29 — T2+T3 (`176b63bb`): S4 inspector (check animado, subtareas symbolEffect, planning gates); S5 cabecera Hoy con gates; S6 Hoy KPIs numericText + chart gate + crossfades; S7 Stats numericText + topActivity Group; S8 Settings/Account crossfades.
- 2026-11-29 — Correcciones mecánicas (`b1a408df` firma frame, `d68eee75` gates a parents View-typed, `a7d32af7` subtasks tras cierre de Section).
- 2026-11-29 — Ronda de revisión interna detecta P1: (a) summaryHeader con HStack cerrado prematuro y `foregroundStyle` huérfano; (b) planning Section sin `header:` tras mover gates. Reparado en `9d2ef23c`: gate de periodo en el HStack compartido (numericText de la cifra grande viaja en la transacción), header Planning restaurado, gates tras cierre completo de Section.
- 2026-11-29 — Gate Mac: `PepinilloMac Dev` Debug EXIT=0 (sin errores; warnings pre-existentes de M2 ya en main).
- 2026-11-29 — Suite iOS (`Pepinillo Dev`, iPhone 18 Pro): 1097 passed / 2 failed — fallos = `analyticsPaywallRequestedShowsPaywall` + `settingsThemeChangeForFreeUserShowsPaywall`, pre-existentes en main (residuo #1042, sin relación con este diff; archivos no compilados en target iOS).
- 2026-11-29 — Juez C4 (contexto limpio, handoff `f58dd72fcae0`): NEEDS_FIX con 1×P1 + 2×P2 + 3×P3; los 4 puntos de rondas previas verificados resueltos. P1 = crossfade vacío⇄chart semanal sin implementar (:226-231). P2 → follow-up #1043 (Table runtime, presupuesto de líneas).
- 2026-11-29 — Respuesta al juez: P1 corregido (Group + gate `weeklyPoints.isEmpty` fuera del condicional, patrón Recent Sessions) + 3×P3 (indentación `minHeight`, no-op transition en Label "Next Focus" removido, gate redundante `lastAppleCloudActivationError` removido). Mac EXIT=0 post-fix. Re-review del head final solicitado al mismo juez.
