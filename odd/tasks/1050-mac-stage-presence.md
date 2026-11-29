# odd/tasks/1050-mac-stage-presence.md

Issue: [#1050 — Mac M2: vida de fase en el stage y fades de presencia](https://github.com/tiagofur/pepinillo_nativo/issues/1050)
Topología: **Delegated Direct** · Único escritor: implementador · Rama: `feat/1050-mac-stage-presence` (base `main` @ `41b88890`)

## Specs (S1..S7)

- **S1** Crossfade de tabs en el shell — `MacAppView.swift:331-343` con `conditionalTransition(.opacity)` + `conditionalAnimation(MotionTokens.smooth, value: selectedTab)`.
- **S2** Vida de fase en `MacFocusView` — gates `conditionalAnimation(MotionTokens.snappy, value:)` sobre `phaseLabel` (:263), "Next: …" (:268-271), dim de ±5 (:423), primaryAction/steppers con `isRunning`.
- **S3** Banners del reducer compartido renderizados en MacFocusView (sugerencia de modo + récord de racha) con entrada animada — el reducer ya los produce; hoy Mac no los muestra.
- **S4** Notch island — fade del contenido al materializar (NSPanel intacto); springs ya tokenizados en M1.
- **S5** Quick capture — fade+scale al aparecer/desaparecer (estado SwiftUI, NSPanel intacto); botón enviar con transición (:174).
- **S6** RM: degrada a crossfade/directo (helpers F1).
- **S7** Mac compila; suite iOS verde (shared sin regresión).

## Allowed edit surfaces

- `ios/Mac/MacAppView.swift`, `ios/Mac/MacFocusView.swift`, `ios/Mac/MacNotchPanelController.swift`, `ios/Mac/MacQuickCaptureController.swift`
- `odd/tasks/1050-mac-stage-presence.md`

## Tasks

- **T1** Tabs crossfade (S1). **T2** Vida de fase + banners (S2/S3). **T3** Notch/quick capture fades (S4/S5).

## Log

- 2026-11-29 — Creado tras merge de M1 (#1052, main `41b88890`).
