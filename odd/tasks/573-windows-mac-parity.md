# 573-windows-mac-parity — Windows con las pantallas y funciones de macOS

Issue: https://github.com/tiagofur/pepinillo_nativo/issues/573 (epic aprobado) · smoke físico: #575
Rama: `claude/project-thread-vr7zd1` · Entrega: un PR · Base: `main` 01d0077
Autorización: pedido explícito del dueño (2026-12-27), que saca a Windows de la pausa.

## Specs

- **S1** "todas funciones posibles de MacOS también": cada función de `ios/Mac/` tiene equivalente en Windows o figura en "Fuera de alcance".
- **S2** "con diseño de app windows": controles Fluent, Mica, barra de título propia, bandeja, barra de tareas y notificaciones del sistema.
- **S3** "los mismos colores de la app para MacOS, mismas pantallas": paletas de `AppTheme.swift` y variantes de descanso de `PhaseColors.swift`; Foco, Plan, Panel, Estadísticas, Calendario, Ajustes por pestañas, Ayuda, Cuenta y Pepinillo+.
- **S4** "algo bonito, no una app fea y aburrida": anillo con malla ambiente, claro y oscuro, español, inglés y portugués.
- **S5** el motor sobrevive a cierres, suspensión y cambios de reloj: la cuenta sale de marcas de tiempo y la sesión se recupera al abrir.

## Allowed edit surfaces

- `windows/**`, `.github/workflows/windows-build.yml`
- `docs/product-map.md`, `docs/prd-v2.md`, `docs/strategy/PLATFORM_DECISIONS.md`, `docs/verification.md`, `AGENTS.md`, `README.md`
- `odd/tasks/573-windows-mac-parity.md`

## Tareas

- [x] Motor, estadísticas, plan y migración de preferencias en `Pepinillo.Core` con pruebas.
- [x] Pantallas, ventanas flotantes y servicios de escritorio en `Pepinillo.WinUI`.
- [x] Recorrido de la interfaz en CI: abre cada sección y guarda capturas.
- [x] Doble revisión independiente y una ronda de correcciones.

## Fuera de alcance

- Sin equivalente en Windows: iCloud/CloudKit, Notch, Spotlight y Servicios, Live Activities. Windows tampoco deja que una app active No molestar.
- Queda para después: reportes con IA de la nube y calendarios externos.
- Compras reales de Microsoft Store y equipo físico: #568 y #575.
- `BackendApiClient` ya apuntaba a `https://api.pepinillo.app/v1`, y sus rutas empiezan con `/`, así que `/v1` se pierde; el contrato declara `https://api.ppn.creapolis.dev/api/v1`. La cuenta y la sincronización de Windows necesitan un issue propio.
- Los atajos con Ctrl+Alt equivalen a AltGr: en el teclado polaco y en el inglés internacional tapan algún carácter. Se cambian o se quitan en Ajustes.
