# odd/tasks/1038-focus-session-motion.md

Issue: [#1038 — Focus: animar el ciclo de sesión (pausa, fase, banners, bloom en toda completación)](https://github.com/tiagofur/pepinillo_nativo/issues/1038)
Topología: **Delegated Direct** · Único escritor: implementador · Rama: `feat/1038-focus-session-motion` (base `main` @ `af058768`)
Decisiones de producto ya cerradas (28-nov): dígitos ruedan sólo por minuto/±5/fase (no por segundo); Start→pausa = crossfade pulido (morph Liquid Glass rechazado).

## Specs (S1..S9) — mapa de implementación

- **S1** Pausa/reanudar anima → root `conditionalAnimation(snappy, value: isPaused)` (activa el `symbolEffect(.replace.byLayer)` del botón y la transición de la etiqueta "Pausado").
- **S2** Etiqueta de fase con crossfade en todas las rutas → `conditionalAnimation(snappy, value: phaseLabel)`; el `.id`+`.transition` existente pasa a ejecutarse.
- **S3** Banners con entrada animada y layout sin salto → `conditionalAnimation(snappy, value: modeSuggestion)` y `value: streakRecordBanner` en la raíz; las transiciones ya están en los banners (F1).
- **S4** Bloom en TODA completación (auto-start incluido) → `onChange(of: store.phase)` con guard `isRunning && !isWaitingForNextPhase`; se conserva el bloom de entrada al hold (acorde de completado manual).
- **S5** "Halfway there!" / "Break suggested" ≥3 s → hold por ticks en el reducer (`transientLabelTicks`, 12 ticks @4 Hz = 3 s, determinista, sin reloj): `midpointReached`/`breakSuggested` lo activan; `timerTicked` lo consume sólo corriendo; pause/resume/waiting/startNext/reset lo limpian (eventos reales ganan). Cubierto por TestStore (RED→GREEN).
- **S6** Dígitos ruedan sólo al cambiar minuto / ±5 / fase → `conditionalAnimation(snappy, value: minuteKey)` sobre el `Text(store.displayTime)` con `minuteKey = displayTime sin "ss"`.
- **S7** Idle↔running con crossfade pulido → `conditionalTransition` en las 3 raíces de rama de `controlButtons` (waiting / running / idle); sin morph (decisión).
- **S8** RM degrada todo lo anterior a crossfade/directo (helpers de F1).
- **S9** Sin cambios de semántica del engine (`FocusEngine` NO se toca); estado nuevo del reducer (`transientLabelTicks`) cubierto por TestStore; suite verde; `PepinilloMac Dev` compila.

## Allowed edit surfaces

- `ios/Features/Focus/FocusView.swift`
- `ios/Features/Focus/FocusFeature.swift` (solo: estado `transientLabelTicks`, handlers `midpointReached`/`breakSuggested`/`timerTicked`/`pauseTapped`/`resumeTapped`/`waitingForNextPhase`/`startNextPhaseTapped`/`extendSessionTapped`/`resetState`)
- `ios/Tests/FocusFeatureTests/**` (nuevos tests del hold)
- `odd/tasks/1038-focus-session-motion.md`
- `ios/Pepinillo.xcodeproj` solo se regenera; nunca se edita ni commitea.

## Tasks (T1..T4)

- **T1** Reducer hold de etiqueta transitoria (S5) — RED primero (TestStore), luego GREEN. `Risk: none` (solo presentación de label, engine intacto). SHA: —
- **T2** Root animation set (S1/S2/S3) + transiciones de `controlButtons` (S7). `Risk: none`. SHA: —
- **T3** Bloom en flip de fase (S4). `Risk: none`. SHA: —
- **T4** Roll de dígitos por minuto (S6). `Risk: none`. SHA: —

## Log

- 2026-11-29 — Arranque F2 tras merge de #1044 (main `af058768`). Baseline conocido: 2 tests de paywall fallan en main (#1042, sin triar) — se esperarán idénticos en la suite de esta rama.
