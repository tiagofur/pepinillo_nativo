# odd/tasks/1041-onboarding-auth-motion.md

Issue: [#1041 — Onboarding/Auth/Paywall: transición a la app y estados con movimiento](https://github.com/tiagofur/pepinillo_nativo/issues/1041)
Topología: **Delegated Direct** · Único escritor: implementador · Rama: `feat/1041-onboarding-auth-motion` (base `main` @ `50b7b237`)

## Specs (S1..S9) — mapa de implementación

- **S1** Onboarding→app con crossfade (`MotionTokens.smooth`) en el `Group` de `AppView`; el reset `currentPage = 0` se mueve a `onDisappear` del onboarding para no rebobinar en la misma transacción que `onComplete`.
- **S2** Entrada de página simplificada: UNA `MotionTokens.heroEntrance` para los tres bloques (emoji/título/desc) en vez de 3 springs de 0,8 s escalonados; SIN flotación infinita del emoji; RM = aparición directa.
- **S3** Una sola curva para Continue/Skip/fondo: `MotionTokens.snappy` (el fondo usa conditionalAnimation ya existente → tokenizado); háptico selection en última página + Continue/Skip (S6).
- **S4** Auth: error con `conditionalTransition(.opacity)` + `conditionalAnimation(snappy, value: errorMessage)`; ojo con `contentTransition(.symbolEffect(.replace))` + anim; `AuthField` borde con `conditionalAnimation(snappy, value: isFocused)`; CTA con spinner de altura fija en carga; login↔registro ya usa `snappy` con RM (F1) — verificado.
- **S5** Paywall: overlay `.ultraThinMaterial` sólo mientras `isLoading` Y sin productos (carga de productos), con salida con fade (`conditionalTransition(.opacity)` + `conditionalAnimation(smooth, value:)` compuesta); tarjetas de producto con entrada; regeneración de selección respeta RM (ya: `.animation(.smooth(0.22))` → tokenizar `MotionTokens.snappy`).
- **S6** Fallo de compra con `HapticManager.notification(.error)` (hoy sólo éxito); háptico `selection()` en última página del onboarding y cambio de modo auth (ya tiene en píldoras? verificar).
- **S7** ForgotPassword: pasos con `conditionalTransition` + snappy (T1-T2-T3 del flujo); EmailVerification: spinner con altura fija.
- **S8** RcLink: no vaciar estado de éxito antes de delegar (rebote); confirmación con `heroEntrance` + `symbolEffect(.bounce)` + háptico éxito.
- **S9** Suite verde; `PepinilloMac Dev` compila (los archivos Auth/Onboarding compilan en Mac).

## Allowed edit surfaces

- `ios/App/AppView.swift` (solo la rama onboarding y su transición)
- `ios/Features/Onboarding/OnboardingView.swift`
- `ios/Features/Auth/{AuthView,ForgotPasswordView,EmailVerificationView,RcLinkView}.swift`
- `ios/Features/Auth/{AuthFeature,RcLinkFeature}.swift` (solo S6/S8: hápticos y orden de vaciado)
- `ios/Features/Paywall/{PaywallView,PaywallFeature}.swift` (solo overlay/isLoading por operación + hápticos)
- `ios/Shared/Design/AuthField.swift`
- `odd/tasks/1041-onboarding-auth-motion.md`

## Tasks (T1..T4)

- **T1** Onboarding (S1/S2/S3/S6 parcial). `Risk: none`. SHA: —
- **T2** Auth (S4). `Risk: none`. SHA: —
- **T3** Paywall (S5/S6). `Risk: item 3 (isLoading polisémico se divide: overlay sólo en carga de productos — comportamiento visible en compra/restaurar/canje cambia a spinner-en-botón)`. SHA: —
- **T4** ForgotPassword/EmailVerification/RcLink (S7/S8). `Risk: none`. SHA: —

## Log

- 2026-11-29 — Arranque F5 tras merge de #1047 (main `50b7b237`). Última fase del plan. Baseline: 2 fallos #1042 esperados idénticos.
