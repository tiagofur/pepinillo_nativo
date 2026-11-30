# What's New — 1.3.0 (11)

> Copia lista para pegar en App Store Connect. **Notas ACUMULATIVAS por
> plataforma**: macOS desde 1.2.4(10) (READY_FOR_SALE, 25-nov) y iPhone/Watch
> desde 1.2.3 (última conocida; si 1.2.3 sigue en revisión al enviar,
> cancelarla y enviar 1.3.0 — una versión pendiente por plataforma). La
> novedad líder de esta versión para el usuario: funciones nuevas de
> planificación (fechas naturales, «Planificar para…», huecos de calendario,
> ⌘K, energía) + el programa completo de motion (iOS 5 fases + Mac 3 fases)
> + 2 crashes corregidos (widgets de Tareas y tap de notificación).

## iPhone / Apple Watch

ES:
```
Novedades en 1.3.0

• Planificar para…: escribe "mañana" o "el viernes" al crear una tarea y Pepinillo la agenda por ti
• Huecos de calendario: conecta tu calendario y Pepinillo encuentra tus franjas libres para enfocar
• Energía a tu favor: Pepinillo sugiere por dónde empezar hoy y ordena tu Plan según tu energía
• La app completa ahora fluye: transiciones suaves al cambiar de pestaña o de fase, celebraciones al completar y banners animados
• Corregido: el widget de Tareas se quedaba vacío — ahora muestra tus tareas al instante
• Corregido: abrir la app desde una notificación ya no la interrumpe
• Sincronización más fiel: fechas planificadas, orden del día y completado viajan bien entre tus dispositivos
```

EN:
```
What's new in 1.3.0

• Plan for later: type "tomorrow" or "on Friday" while creating a task and Pepinillo schedules it for you
• Calendar gaps: connect your calendar and Pepinillo finds your free slots to focus
• Energy on your side: Pepinillo suggests where to start today and sorts your Plan around your energy
• The whole app now flows: smooth transitions between tabs and phases, celebrations on completion, animated banners
• Fixed: the Tasks widget could go empty — it now shows your tasks right away
• Fixed: opening the app from a notification no longer interrupts it
• Truer sync: planned dates, today's order and completions travel correctly across your devices
```

PT:
```
Novidades na 1.3.0

• Planejar para depois: digite "amanhã" ou "na sexta" ao criar uma tarefa e o Pepinillo agenda pra você
• Lacunas do calendário: conecte seu calendário e o Pepinillo encontra seus horários livres para focar
• Energia a seu favor: o Pepinillo sugere por onde começar hoje e organiza seu Plano pela sua energia
• O app inteiro agora flui: transições suaves entre abas e fases, celebrações ao concluir e banners animados
• Corrigido: o widget de Tarefas podia ficar vazio — agora mostra suas tarefas na hora
• Corrigido: abrir o app por uma notificação não o interrompe mais
• Sincronização mais fiel: datas planejadas, ordem do dia e conclusões viajam corretamente entre seus dispositivos
```

## macOS

ES:
```
Novedades en 1.3.0

• Corregido: el widget de Tareas se quedaba vacío — ahora muestra tus tareas al instante
• Planificar para…: escribe "mañana" o "el viernes" al crear una tarea y Pepinillo la agenda por ti
• Huecos de calendario: conecta tu calendario y encuentra tus franjas libres para enfocar
• ⌘K abre el selector de tareas; ⌘↩ la enlaza y arranca el foco al instante
• Energía a tu favor: Pepinillo sugiere por dónde empezar hoy y ordena tu Plan según tu energía
• Toda la interfaz ahora fluye: pestañas y fases con transición suave, celebraciones al completar y cifras que ruedan en Estadísticas
• Detalles con vida: la píldora de la muesca aparece y se disuelve con fade, y la Captura Rápida (⌃⌥T) entra en escena cada vez que la abres
• Sincronización más fiel: fechas planificadas, orden del día y completado viajan bien entre tu Mac, iPhone y iPad
```

EN:
```
What's new in 1.3.0

• Fixed: the Tasks widget could go empty — it now shows your tasks right away
• Plan for later: type "tomorrow" or "on Friday" while creating a task and Pepinillo schedules it for you
• Calendar gaps: connect your calendar and find your free slots to focus
• ⌘K opens the task picker; ⌘↩ links it and starts your focus instantly
• Energy on your side: Pepinillo suggests where to start today and sorts your Plan around your energy
• The whole interface now flows: tabs and phases transition smoothly, celebrations on completion, rolling figures in Statistics
• Living details: the notch pill fades in and out, and Quick Capture (⌃⌥T) makes an entrance every time you open it
• Truer sync: planned dates, today's order and completions travel correctly across your Mac, iPhone and iPad
```

PT:
```
Novidades na 1.3.0

• Corrigido: o widget de Tarefas podia ficar vazio — agora mostra suas tarefas na hora
• Planejar para depois: digite "amanhã" ou "na sexta" ao criar uma tarefa e o Pepinillo agenda pra você
• Lacunas do calendário: conecte seu calendário e encontre seus horários livres para focar
• ⌘K abre o seletor de tarefas; ⌘↩ a vincula e inicia o foco na hora
• Energia a seu favor: o Pepinillo sugere por onde começar hoje e organiza seu Plano pela sua energia
• Toda a interface agora flui: abas e fases com transição suave, celebrações ao concluir e números que rolam nas Estatísticas
• Detalhes vivos: a pílula do notch aparece e some com fade, e a Captura Rápida (⌃⌥T) entra em cena toda vez que você abre
• Sincronização mais fiel: datas planejadas, ordem do dia e conclusões viajam corretamente entre seu Mac, iPhone e iPad
```

## Notas de verificación (internas — no van a ASC)

- **Widget de Tareas (#988, mergeado 25-nov)**: crash de timeline iOS+Mac
  desde 2026-06-12 (`#Predicate` con `task.isDeleted` — sombra SwiftData del
  rename de esquema); el síntoma del usuario = "las tareas no aparecen en el
  widget". Fix verificado en main (`d228b2f2` era), con RED→GREEN de 52
  tests. Es el bullet líder de macOS (pedido explícito de Tiago).
- **Motion (iOS #1037-#1041 / Mac #1049-#1051)**: puro pulido visual — cero
  cambios funcionales; Reduce Motion degrada a cambio instantáneo. Seguro de
  claimar. El sonido de celebración en Mac ya venía de #1049 (1.2.4+).
- **Huecos de calendario (#992, #1017/#1018)**: integración lectura de
  calendario (EventKit) con tarjeta de huecos + picker de tareas y ruta de
  lanzamiento. Los notes NO claiman tier (verificar el gate Pepinillo+/Pro
  antes de añadir etiqueta de tier al copy).
- **Fechas naturales (#994)**: parser de lenguaje natural en las 4 entradas
  de captura (ES/EN/PT; dígitos ASCII, límites de palabra en scalars
  Unicode). iPhone/iPad/Mac/Android/Web.
- **⌘K (#993)**: solo macOS — comando "Link Task" con ⌘K abre el picker;
  ⌘↩ dentro del picker enlaza y arranca cuando idle. NO mencionado en
  iPhone/Watch.
- **Crash de notificación (#1054/PR #1056)**: tap de notificación en lock
  screen iOS (delegate off-main). Solo en bloque iOS — en Mac no hay crash
  verificado, no se claima.
- **Fix IME #1021 omitido a propósito**: niche (composición CJK) — no gasta
  bullets.
- **Live Activities Mac en el archive (decisión Tiago 30-nov)**:
  `MAC_LIVE_ACTIVITIES` vive en **Debug y Release** (app + widget); Staging
  queda SIN flag a propósito — el gate `macos-build` del CI compila Staging
  con SDK estable y ahí ActivityKit macOS no existe. El archive 1.3.0 se
  compila con **Xcode 27.3 beta** (ASC acepta builds beta-SDK desde el
  3-nov; ventana pre-release abierta) y lleva la Live Activity de menú bar +
  regiones Dynamic Island para las MacBook touch. **Runtime-gated**: se
  activa cuando el usuario corra macOS 27.3+ (en 27.2 queda dormida). Sigue
  SIN claim público en las notas (el runtime 27.3 aún no es final).
  Se activará sola cuando Apple publique 27.3.
- **Compilación Mac desde 1.3.0**: Debug y Release (archives) SOLO con
  Xcode-beta; **Staging sigue compilando con estable** (gate CI intacto).
  Fallback si Apple devolviera el binario beta: revertir el flag de Release
  en project.yml y re-archivar con 27.2 estable — misma versión, sin Live
  Activities (la 1.2.4 ya publicada es la red segura).
- **Versión 1.3.0 (11)**: minor bump decidido por funciones nuevas + hito de
  motion (1.2.5 subvendería la tanda). Build 11 = siguiente tras Mac
  1.2.4(10). Si iOS aún tiene 1.2.3 en revisión: cancelar y enviar 1.3.0.
