# odd/tasks/1040-dashboard-settings-motion.md

Issue: [#1040 — Dashboard/Settings/Account: sin esqueletos repetidos ni cambios de estado en seco](https://github.com/tiagofur/pepinillo_nativo/issues/1040)
Topología: **Delegated Direct** · Único escritor: implementador · Rama: `feat/1040-dashboard-settings-motion` (base `main` @ `2361858e`)

## Specs (S1..S9) — mapa de implementación

- **S1** Sin esqueleto en cambios de rango: condición de esqueleto = `isLoading && !hasLoadedData` (primera carga únicamente); los datos nuevos transicionan con `MotionTokens.smooth` sobre el valor de datos; el refresh por eventos de sesión tampoco borra la pantalla.
- **S2** Reviews (Weekly/Monthly) y Task Analytics sin flash de primer frame: `isLoading` inicial `true` en los tres features; carga→contenido con crossfade.
- **S3** Informe IA: generando→informe con crossfade; «Regenerate» conserva el informe visible; anillo de score y barras animan entrada/valor.
- **S4** Una sola entrada con tokens en Dashboard: spark con `MotionTokens.heroEntrance` (hoy spring 0.7 inline), sin `easeIn` por tarjeta, racha con `numericText` animado, selección de charts con `snappy`.
- **S5** Settings: filas condicionales (Daily reminder, Privacy/iCloud) con `snappy`; celda de tema con feedback de selección animado; tema claro/oscuro con crossfade global.
- **S6** Account: login/logout/cambios de plan con transición de opacidad; avatar con crossfade; hápticos login/logout/export-terminada.
- **S7** Export: etiqueta del botón con crossfade; fila de error animada.
- **S8** Reduce Motion vía helpers de F1 (todo lo anterior degrada a crossfade/directo).
- **S9** Suite verde; `PepinilloMac Dev` compila. Cambios de flags en reducers cubiertos por tests existentes (semántica de datos sin cambios).

## Allowed edit surfaces

- `ios/Features/Dashboard/DashboardView.swift`
- `ios/Features/Analytics/**` (vistas + `AnalyticsFeature.swift`, `WeeklyReviewFeature.swift`, `MonthlyReviewFeature.swift`, `TaskAnalyticsFeature.swift`, `AIReportFeature.swift`: solo flags `isLoading`/`hasLoadedData`/estados de regeneración, sin semántica de datos)
- `ios/Features/Settings/{SettingsView,SettingsFeature}.swift` (solo transiciones)
- `ios/Features/Account/{AccountView,ExportView,HelpSupportView}.swift`
- `ios/Shared/Design/ProfileAvatarImageView.swift`
- `ios/App/AppView.swift` (solo crossfade de tema/appearance; `App/AppFeature.swift` si S1 requiere tocar `sessionEventRefreshEffects`, cambio mínimo)
- `ios/Tests/**` (si algún test pina el valor inicial de `isLoading`)
- `odd/tasks/1040-dashboard-settings-motion.md`

## Tasks (T1..T4)

- **T1** Dashboard core (S1+S4): condición de esqueleto, datos con smooth, entradas con tokens, racha numericText, selección snappy. `Risk: none`. SHA: —
- **T2** Reviews/TaskAnalytics/AI (S2+S3): flags iniciales + crossfades + regenerar conserva informe + anillo animado. `Risk: none`. SHA: —
- **T3** Settings + tema global (S5). `Risk: none`. SHA: —
- **T4** Account/Export/avatar + hápticos (S6+S7). `Risk: none`. SHA: —

## Log

- 2026-11-29 — Arranque F4 tras merge de #1046 (main `2361858e`). Antes: fix del build local de Tiago (xcodegen + purga DerivedData tras los borrados de F1). Baseline: 2 fallos #1042 esperados idénticos.
- 2026-11-29 — T1-T4 implementados en 3 commits (`af5f0b63`, `31336dae`, `7b057cd4`): esqueleto sólo primera carga + datos con smooth (S1/S4), flags `isLoading` iniciales en reviews + crossfades + regeneración conserva informe + anillo animado (S2/S3), filas de Settings en el `Form` + tema/appearance con crossfade global en `AppView` (S5), Account/Export/avatar + hápticos de export (S6/S7). Test pin `testDefaultState` actualizado (isLoading inicial true — intencional de S2).
- 2026-11-29 — Decisión: `isLoading` de reviews inicia en `true` (primer frame = loading, nunca contenido en cero); hápticos de login/logout diferidos a F5 (viven en el flujo auth, fuera de estas superficies).
- 2026-11-29 — Reinicio de sesión perdió el worktree (/tmp purgado) pero la rama `feat/1040-dashboard-settings-motion` sobrevivió con los 4 commits; worktree recreado y verificaciones relanzadas.
