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

## Tasks (T1..T6)

- **T1** Presionar + curvas: `PressableButtonStyle` → `pressScale`; borrar `PepinilloButtonStyle`; 3 call sites → `.pressable`; `FocusView:57-59` y `AppView:342,363` → tokens. `Risk: none` (solo curvas, RM gate intacto). SHA: —
- **T2** RM = crossfade: helper `conditionalTransition` + 15 sitios + 2 `.identity` → `.opacity`. `Risk: none`. SHA: —
- **T3** Gate hápticos: clave `AppGroupDefaults.hapticFeedbackEnabled` (RED→GREEN con test) + espejo en `SettingsFeature` + gate en `HapticManager`. `Risk: item 3 (HapticManager es compartido por Focus/Plan/Tasks/Account; el toggle ahora silencia globalmente — comportamiento intencional de S4)` SHA: —
- **T4** Muertos: borrar 3 archivos + comentarios huérfanos + no-op de `PlanFilterPills`. `Risk: none` (verificado: 0 referencias). SHA: —
- **T5** Drift de fondo: ligar `.animation` al phase computado por beat. `Risk: none`. SHA: —

## Log

- 2026-11-28 — Auditoría read-only completa (3 auditorías paralelas + núcleo manual); plan F1–F5 aprobado por Tiago; decisiones de gusto cerradas (dígitos por minuto/eventos, crossfade sin morph, onboarding simplificado) — issues #1037–#1041.
- 2026-11-28 — Expansión de superficies declarada en la issue antes de escribir (comentario 7247849008).
- 2026-11-28 — Worktree `/private/tmp/pep-wt-1037` creado desde `main` `2d9c4f0c`.
