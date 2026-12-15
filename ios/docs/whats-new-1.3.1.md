# What's New — 1.3.1 (17)

> Copia lista para pegar en App Store Connect. **Notas acumuladas sobre
> 1.3.0 (30-nov-2026)** para iPhone / Apple Watch y macOS. Cada punto es
> trazable a commits reales en `main` entre `2447703c..HEAD`.

## iPhone / Apple Watch

ES:
```
Novedades en 1.3.1

• iCloud Sync más fiable desde el arranque: nuevo esquema compatible con CloudKit y corrección del cierre al iniciar con iCloud activo
• Cronómetro y Flowtime: al detener una sesión tras 1 minuto o más ahora se guarda y completa correctamente
• Español y portugués al día: más de 140 textos corregidos, incluyendo mensajes de planes y respuestas de Siri
• Paisajes sonoros: cambiar o desactivar el sonido de fondo aplica de inmediato
• Sincronización y Apple Watch más precisos: fechas planificadas, marcas de tiempo del servidor, carga de planes y total diario de tareas en el reloj
```

EN:
```
What's new in 1.3.1

• More reliable iCloud Sync on launch: CloudKit-compatible schema and fix for a crash when opening with iCloud enabled
• Stopwatch & Flowtime: stopping a session after 1 minute or more now saves and completes properly
• Complete Spanish & Portuguese localization: over 140 strings updated, including paywall messages and Siri responses
• Soundscapes: switching or clearing your background sound now takes effect immediately
• Sharper sync & Apple Watch: accurate planned dates, fractional server timestamps, paywall loading and Watch daily task total
```

PT:
```
Novidades na 1.3.1

• iCloud Sync mais confiável desde a abertura: novo esquema compatível com CloudKit e correção de falha ao iniciar com o iCloud ativo
• Cronômetro e Flowtime: parar uma sessão após 1 minuto ou mais agora salva e conclui corretamente
• Espanhol e português completos: mais de 140 textos atualizados, incluindo mensagens de planos e respostas da Siri
• Paisagens sonoras: trocar ou desativar o som de fundo passa a valer na hora
• Sincronização e Apple Watch mais precisos: datas planejadas, horários do servidor, carregamento de planos e total diário de tarefas no relógio
```

## macOS

ES:
```
Novedades en 1.3.1

• Live Activities en macOS 27.3+: sigue tu sesión de foco en tiempo real desde la barra de menús y Dynamic Island
• Cronómetro y Flowtime: al detener una sesión tras 1 minuto o más ahora se guarda y completa correctamente
• Español y portugués al día: más de 140 textos corregidos y mensajes localizados en la pantalla de planes
• Paisajes sonoros: cambiar o desactivar el sonido de fondo aplica de inmediato
• Carga de planes y sincronización más fiables con fechas planificadas y marcas de tiempo del servidor
```

EN:
```
What's new in 1.3.1

• Live Activities on macOS 27.3+: follow your active focus session in real time from the menu bar and Dynamic Island
• Stopwatch & Flowtime: stopping a session after 1 minute or more now saves and completes properly
• Complete Spanish & Portuguese localization: over 140 strings updated and localized paywall copy
• Soundscapes: switching or clearing your background sound now takes effect immediately
• More reliable plan loading and sync with accurate planned dates and server timestamps
```

PT:
```
Novidades na 1.3.1

• Live Activities no macOS 27.3+: acompanhe sua sessão de foco em tempo real pela barra de menus e Dynamic Island
• Cronômetro e Flowtime: parar uma sessão após 1 minuto ou mais agora salva e conclui corretamente
• Espanhol e português completos: mais de 140 textos atualizados e mensagens localizadas na tela de planos
• Paisagens sonoras: trocar ou desativar o som de fundo passa a valer na hora
• Carregamento de planos e sincronização mais confiáveis com datas planejadas e horários do servidor
```

## Notas de verificación (internas — no van a ASC)

- **iCloud Sync / CloudKit (`a64776be`, `45bd6ee9`, `838c7b16`, `ea8a7779`, `2b23bc42`)**: `SchemaV8` compatible con CloudKit y apertura segura del store iCloud en el arranque. Solo en bloque **iPhone / Apple Watch** — `PepinilloMacApp` sigue con store local fijo y no se claima iCloud sync en macOS.
- **Cronómetro y Flowtime ≥ 1 min (`3bcdc1cf`)**: detener tras 60 s o más completa y persiste la sesión (iOS + macOS).
- **Localización y Siri (`d0640eb5`, `ce17380e`, `0f782501`)**: 146 cadenas traducidas en `Localizable.xcstrings`, copia localizada del error de carga de paywall y pluralización en `CheckStats` de Siri (Siri solo en bloque iPhone/Watch).
- **Soundscapes (`7aa002c5`)**, **Paywall load once (`7d235137`)**, **Fechas planificadas (`1abde547`)** y **Timestamps fraccionales (`8011b96f`)**: aplican a iOS y macOS.
- **Watch total de tareas + polish (`40a89197`)**: solo bloque iPhone / Apple Watch.
- **Live Activities en macOS (`#746`)**: `MAC_LIVE_ACTIVITIES` habilitado en `Debug` y `Release` cuando el SDK es macOS 27.3+ (`Xcode 27.3 GA`, `27C47`), runtime-gated con `@available(macOS 27.3, *)`. Se menciona explícitamente «en macOS 27.3+» porque requiere ese sistema operativo en el Mac del usuario.
- **Guard de Release (`ce17380e`, `12fceada`)**: `Staging`/`Release` ya no pisan `SENTRY_DSN`, y `Release` falla en compilación si `REVENUECAT_API_KEY` está vacío.
