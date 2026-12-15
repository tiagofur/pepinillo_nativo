# What's New — 3.2.0 (32 / 10032)

> Copia lista para pegar en Google Play Console (≤ 500 caracteres por idioma).
> Cubre todo lo incorporado en Android y Wear OS desde la 3.1.0 publicada
> (12-nov-2026) hasta el `main` actual — verificado contra el código; sin promesas no implementadas.

## Teléfono / Tablet / Wear OS

### ES (es-ES / es-419)
```
Novedades en 3.2.0

• Más fluido: animaciones refinadas, Quitar animaciones y diseño adaptado a tablets y plegables
• Sistema: Live Updates en Android 16+, tile de Ajustes rápidos, deep links y Compartir con fecha natural
• Plan más claro: «Planificar para…», fechas naturales, energía, reordenar y huecos con calendario (Pepinillo+)
• Sincronización entre dispositivos, ajustes de reloj y estabilidad mejorada
```

### EN (en-US)
```
What's new in 3.2.0

• Smoother feel: refined motion, Reduce Motion support and adaptive layouts for tablets and foldables
• System integration: Live Updates on Android 16+, Quick Settings tile, deep links and Share with natural dates
• Smarter Plan: "Schedule for…", natural dates, energy suggestions, drag to reorder and calendar gaps (Pepinillo+)
• Cross-device sync, Wear OS refinements and stability fixes
```

### PT (pt-BR)
```
Novidades na 3.2.0

• Mais fluidez: animações refinadas, Reduzir animações e layout para tablets e dobráveis
• Integração: Live Updates no Android 16+, bloco em Config. rápidas, deep links e Compartilhar com datas
• Plano inteligente: «Planejar para…», datas naturais, energia, reordenar e lacunas da agenda (Pepinillo+)
• Sincronização entre dispositivos, ajustes no relógio e mais estabilidade
```

### Notas de verificación

- Todos los bloques cumplen el límite estricto de **500 caracteres** de Google Play Console.
- **Live Updates en Android 16+** (`8485ae0c`): notificación `ProgressStyle` promovida en API 36+ con `POST_PROMOTED_NOTIFICATIONS`.
- **No se menciona IA on-device / Gemini Nano** (diferido por spike #1073).
- **AppFunctions de foco para Gemini** (`startFocus`, `pauseFocus`, `skipPhase`) están empaquetadas y guardadas para Android 16+ / Connected Apps, pero se omiten del resumen comercial hasta completar el alta en Connected Apps (#912).
- **Huecos de calendario («Dónde cabe foco hoy»)** marcados explícitamente como `(Pepinillo+)` y protegidos con diálogo de divulgación prominente previo a `READ_CALENDAR` (PR `#1096`).
- **Incluye fixes posteriores al 2-dic**: Crono/Flow ≥1 min completa la sesión (`9de214b1`), reloj/ejes del Dashboard (`f226d423`, `0c0eaaaf`, `5c9ed553`), plurales en Wear (`e8d20c9d`, `6a8d1740`, `0c10113d`), voz Wear ES/PT (`6e803622`), guard de llaves en Release (`121596c8`) y eliminación de Firebase sin uso (`65af3d8b`).
