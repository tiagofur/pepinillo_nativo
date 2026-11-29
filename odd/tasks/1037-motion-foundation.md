# odd/tasks/1037-motion-foundation.md

Issue: [#1037 — Fundación motion: tokens unificados, Reduce Motion como crossfade y gate de hápticos](https://github.com/tiagofur/pepinillo_nativo/issues/1037)
Topología: **Delegated Direct** · Único escritor: implementador · Rama: `feat/1037-motion-foundation` (base `main` @ `2d9c4f0c`)
Superficies ampliadas antes de escribir: comentario en la issue (2026-11-28) — `AppGroupContainer.swift`, `SettingsFeature.swift`, `AppGroupContainerTests.swift`, comentarios de `DashboardSharedComponents.swift`.

## Specs (S1..Sn)

Maperados 1:1 de la issue #1037.

- **S1** Tokens en uso, sin duplicados exactos inline (excepciones documentadas: tick lineal del anillo, drift de fondo, stagger de CelebrationView, loops `repeatForever`).
- **S2** Un solo estilo de pulsación (`PressableButtonStyle` con `MotionTokens.pressScale`, lee Reduce Motion); `PepinilloButtonStyle` eliminado; call sites Auth/Account/Paywall migrados.
- **S3** Política RM = crossfade: helper `conditionalTransition` aplicado en los sitios con `.transition` sin gate; los `.identity` pasan a `.opacity`.
- **S4** `HapticManager.impact/.selection/.notification` respetan `AppGroupDefaults.hapticFeedbackEnabled` (espejo de la preferencia persistida); el toggle de Ajustes apaga todos los hápticos; test de la clave.
- **S5** Código muerto eliminado: `DashboardHeroSection.swift`, `DashboardStatCards.swift`, `ADHDBreakView.swift`, `contentTransition` no-op de `PlanFilterPills`; comentarios huérfanos corregidos.
- **S6** El drift del fondo ambiente interpola entre beats (animación ligada al valor real del phase).
- **S7** Sin cambios de comportamiento en reducers; suite iOS verde; `PepinilloMac Dev` compila (sources compartidos).

## Allowed edit surfaces

- `ios/Shared/Design/**` — `MotionTokens.swift` (sin cambios esperados), `GlassModifiers.swift` (borrar `PepinilloButtonStyle`), `GlassModifier.swift` (drift), `HapticManager.swift` (gate), `CelebrationView.swift` (solo lectura; stagger = excepción)
- `ios/Shared/Extensions/{PressableButtonStyle,ConditionalAnimation}.swift`
- `ios/Shared/Persistence/AppGroupContainer.swift` — solo nueva clave `AppGroupDefaults.hapticFeedbackEnabled`
- Call sites mecánicos: `ios/App/AppView.swift`, `ios/Features/Focus/{FocusView,StreakRecordBanner,ModeIntelligenceBanner}.swift`, `ios/Features/Plan/{PlanFilterPills,PlanSplitView,PlanTaskList}.swift`, `ios/Features/Tasks/EnergySuggestionPrompt.swift`, `ios/Features/Calendar/CalendarView.swift`, `ios/Features/Auth/AuthView.swift`, `ios/Features/Paywall/PaywallView.swift`, `ios/Features/Account/{AccountView,HelpSupportView}.swift`
- `ios/Features/Settings/SettingsFeature.swift` — solo espejo del gate (2 líneas junto a `hapticEnabled`)
- Borrados: `ios/Features/Analytics/Components/{DashboardHeroSection,DashboardStatCards}.swift`, `ios/Features/Focus/ADHDBreakView.swift`; comentarios en `ios/Features/Analytics/Components/DashboardSharedComponents.swift`
- Tests: `ios/Tests/WidgetTests/AppGroupContainerTests.swift`
- `ios/Pepinillo.xcodeproj` se regenera (`xcodegen generate`), nunca se edita ni commitea.

## Tasks (T1..T5)

- **T1** Presionar + curvas: `PressableButtonStyle` → `pressScale`; borrar `PepinilloButtonStyle`; 3 call sites → `.pressable`; `FocusView:57-59` y `AppView:342,363` → tokens. `Risk: none`. SHA: `ee5e8d11`
- **T2** RM = crossfade: helper `conditionalTransition` + 12 sitios con desplazamiento real + 2 `.identity` → crossfade. `Risk: none`. SHA: `f0690659`
- **T3** Gate hápticos: clave `AppGroupDefaults.hapticFeedbackEnabled` (RED→GREEN: RED observado con getter ingenuo `bool(forKey:)`, test falló en unset-true; GREEN con `object(forKey:)`) + espejo en `SettingsFeature` (load/save) + gate en `HapticManager` (impact/notification/selection/phaseComplete/feedbackPulse). `Risk: item 3 (HapticManager es compartido; el toggle ahora silencia globalmente — comportamiento intencional de S4)`. SHA: `be6a9a80`
- **T4** Muertos: borrar 3 archivos + comentarios huérfanos + no-op de `PlanFilterPills`. `Risk: none` (verificado: 0 referencias). SHA: `2ce9ff91`
- **T5** Drift de fondo: ligar `.animation` al phase computado por beat (`beatPhase`); `@State phase` huérfana eliminada. `Risk: none`. SHA: `e0cb1bfa`

## Log

- 2026-11-28 — Auditoría read-only completa (3 auditorías paralelas + núcleo manual); plan F1–F5 aprobado por Tiago; decisiones de gusto cerradas (dígitos por minuto/eventos, crossfade sin morph, onboarding simplificado) — issues #1037–#1041.
- 2026-11-28 — Expansión de superficies declarada en la issue antes de escribir (comentario 7247849008).
- 2026-11-28 — Worktree `/private/tmp/pep-wt-1037` creado desde `main` `2d9c4f0c`.
- 2026-11-28 — T2: las transiciones que ya son `.opacity` pura (`AppView:234`, `AuthView:254`, `PlanSplitView:137`, `EnergySuggestionPrompt:104,151`) NO se envuelven en el helper — ya son el objetivo RM; envolverlas sería no-op.
- 2026-11-28 — T3 RED: `-only-testing` a nivel método matchea 0 tests en Swift Testing (gotcha #986) — correr a nivel suite. RED observado: test falló con getter ingenuo; GREEN con `object(forKey:) ?? true`.
- 2026-11-28 — Simulador de esta máquina: no existe `iPhone 17 Pro` (destino de AGENTS.md); usar `iPhone 18 Pro`.
- 2026-11-28 — `SummaryCard` viva (TaskAnalyticsView) — solo comentarios actualizados; `SummaryCard` NO se borró.
- 2026-11-28 — Borrados de archivos exigen re-ejecutar `xcodegen generate` (el `.xcodeproj` generado lista los archivos; sin regenerar, el build falla con "Build input files cannot be found") + purgar DerivedData incremental.
- 2026-11-28 — **Verificación comparada**: suite completa = 1088✓/2✗ en la rama vs 1087✓/2✗ en `main` `2d9c4f0c` prístino (worktree baseline). Mismos 2 fallos en ambos: `AppFeatureIntegrationTests/analyticsPaywallRequestedShowsPaywall` y `settingsThemeChangeForFreeUserShowsPaywall` — **pre-existentes en main, no introducidos por este diff** (ninguna ruta que asertan cruza el diff; triage aparte recomendado). El test nuevo de T3 pasa. Simulador de esta máquina: `iPhone 18 Pro` (no existe iPhone 17 Pro).
