# odd/tasks/1039-plan-completion-motion.md

Issue: [#1039 — Plan/Tasks: celebración al completar y cabecera de Hoy sin saltos](https://github.com/tiagofur/pepinillo_nativo/issues/1039)
Topología: **Delegated Direct** · Único escritor: implementador · Rama: `feat/1039-plan-completion-motion` (base `main` @ `bd9241eb`)

## Specs (S1..S10) — mapa de implementación

- **S1** Celebración al completar → nuevo `completedCelebrationIDs: Set<UUID>` en `TaskListFeature.State`: `setTaskCompleted(_, true)` lo inserta y agenda `.completionCelebrationElapsed(id)` (~0,55 s, cancelable por id); `planFilteredTasks` incluye las tareas en celebración (la fila sobrevive para que el `bounce` del check y el tachado se vean); al expirar, la fila sale con el `.animation(.smooth)` de la lista. Undo de completado (`recentlyCompletedTask`, 5 s) ahora **visible**: banner estilo undo en `PlanTaskList` que dispara el action de undo existente. Desmarcar durante la celebración la cancela.
- **S2** Háptico de éxito SOLO al completar → gate `!task.isCompleted` en `TaskRow` y `TaskDetailView`.
- **S3** Cabecera Hoy → `conditionalAnimation(snappy)` sobre energía/prompt + `conditionalTransition(.move(top)+.opacity)` en `EnergySuggestionPrompt` (upgrade de las `.transition(.opacity)` que F1 dejó por ser ya-RM) y en `FocusGapsCard`… (la tarjeta vive siempre en Hoy; el salto venía del prompt y del gap state).
- **S4** Píldoras → quitar `withAnimation(.easeInOut(0.2))`; `conditionalAnimation(snappy, value: selection)` sobre el contenido (la cápsula matched viaja); listas a `MotionTokens.smooth` (plana y agrupada, esta última gana RM).
- **S5** Agrupado↔plano → `conditionalAnimation(snappy, value: isGroupedByEnergy)` + `conditionalTransition(.opacity)` por rama (Group wrap).
- **S6** Vacío↔lista↔carga → `conditionalAnimation(snappy, value: isLoading / isEmpty)` + `conditionalTransition(.opacity)` en ramas de `taskListContent`.
- **S7** Detalle → check con anim (bounce visible), contador de pomodoros `numericText`, pickers (subtareas/fecha/recurrencia) con `snappy` condicional.
- **S8** Calendario → círculo de selección con `matchedGeometryEffect` + `conditionalAnimation(snappy, value: selectedDate)`; cambio de mes con slide direccional (`.id(displayedMonth)` + transición según dirección); `conditionalAnimation(smooth, value: displayedMonth)`.
- **S9** Hápticos (gate F1 interno): soltar reorden `.light`, stepper pomodoros `.light`, día/mes calendario `selection()`.
- **S10** Suite verde + `PepinilloMac Dev` compila; cambios S1 cubiertos por TestStore (RED→GREEN).

## Allowed edit surfaces

- `ios/Features/Plan/{PlanTaskList,PlanFilterPills,PlanSplitView,FocusGapsCard}.swift`
- `ios/Features/Tasks/{TaskRow,TaskDetailView,EnergyGroupedTaskList,EnergySuggestionPrompt,TaskPlanningMenu}.swift`
- `ios/Features/Tasks/{TaskListFeature,TaskDetailFeature}.swift` + `TaskListFeature+PlanQueries.swift` (solo S1/S2)
- `ios/Features/Calendar/{CalendarView,CalendarFeature}.swift`
- `ios/Domain/Models/TaskPlanning.swift` (solo si S1 lo requiere; sin cambio de semántica de buckets)
- `ios/Tests/**` (tests nuevos S1; TaskFeatureTests/TaskListTests existentes si el filtro cambia assertions)
- `odd/tasks/1039-plan-completion-motion.md`

## Tasks (T1..T5)

- **T1** S1+S2 con RED→GREEN (reducer + filtro + fila + hápticos). `Risk: item 3 (el filtro de Plan cambia comportamiento visible: las tareas recién completadas permanecen ~0,55 s — intencional de S1)`. SHA: —
- **T2** S3+S5+S6 (PlanTaskList + ESP + EGL). `Risk: none`. SHA: —
- **T3** S4 (PlanFilterPills). `Risk: none`. SHA: —
- **T4** S7 (TaskDetailView). `Risk: none`. SHA: —
- **T5** S8+S9 (CalendarView + onMove + stepper). `Risk: none`. SHA: —

## Log

- 2026-11-29 — Arranque F3 tras merge de #1045 (main `bd9241eb`). Baseline: los 2 tests de #1042 siguen fallando en main (sin triar) — se esperarán idénticos.
