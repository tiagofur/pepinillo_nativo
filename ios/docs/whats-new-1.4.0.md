# What's New — 1.4.0 (18)

> Copia lista para pegar en App Store Connect. **Notas sobre 1.3.1 (17)**,
> subida a Apple el 15-dic-2026 para iPhone y Mac. Cada punto es trazable a
> commits de `main` entre `587c9873..HEAD`.
>
> Si la 1.3.1 no llegó a publicarse en una plataforma, añade también los
> puntos de [`whats-new-1.3.1.md`](whats-new-1.3.1.md) para esa plataforma.

## iPhone / iPad / Apple Watch

ES:
```
Novedades en 1.4.0

• Más espacio gratis: hasta 10 tareas activas sin pagar, antes 3
• Recordatorio diario que nombra tus tareas de hoy
• Al terminar un intervalo, marca la tarea como completada desde el iPhone o el Apple Watch
• Las Actividades en Vivo y Dynamic Island vuelven a funcionar
• El aviso de fin de sesión llega aunque el iPhone esté bloqueado
• Los botones de los widgets y del Centro de Control actúan sin abrir la app
• Rachas, estadísticas e informes corregidos: ahora cuentan tus sesiones reales
• Próximas se ordena por fecha y muestra el día planificado
• Apple Watch: puedes cancelar un inicio que el iPhone no ha confirmado
• Mejor en iPad, con textos grandes y con VoiceOver
```

EN:
```
What's new in 1.4.0

• More room for free: up to 10 active tasks without paying, up from 3
• A daily reminder that names today's tasks
• When an interval ends, mark the task as done from your iPhone or Apple Watch
• Live Activities and Dynamic Island work again
• The end-of-session alert arrives even when your iPhone is locked
• Widget and Control Center buttons act without opening the app
• Corrected streaks, statistics and reports: they now count your real sessions
• Upcoming is sorted by date and shows the planned day
• Apple Watch: you can cancel a start your iPhone has not confirmed
• Better on iPad, with large text and with VoiceOver
```

PT:
```
Novidades na 1.4.0

• Mais espaço grátis: até 10 tarefas ativas sem pagar, antes eram 3
• Lembrete diário que cita as suas tarefas de hoje
• Ao terminar um intervalo, marque a tarefa como concluída no iPhone ou no Apple Watch
• As Atividades ao Vivo e a Dynamic Island voltam a funcionar
• O aviso de fim de sessão chega mesmo com o iPhone bloqueado
• Os botões dos widgets e da Central de Controle agem sem abrir o app
• Sequências, estatísticas e relatórios corrigidos: agora contam suas sessões reais
• Próximas fica em ordem de data e mostra o dia planejado
• Apple Watch: você pode cancelar um início que o iPhone não confirmou
• Melhor no iPad, com textos grandes e com VoiceOver
```

## macOS

ES:
```
Novedades en 1.4.0

• Nuevo en Mac: Revisión Semanal y Mensual, calendario de sesiones y exportación de tus datos
• Más espacio gratis: hasta 10 tareas activas sin pagar, antes 3
• Mucho menos uso de procesador, con el temporizador en marcha o en reposo
• Al terminar un intervalo, marca la tarea como completada
• Los enlaces a una tarea abren su detalle
• Completar una tarea desde su detalle ahora se puede deshacer
• Rachas, estadísticas e informes corregidos: ahora cuentan tus sesiones reales
• Próximas se ordena por fecha y muestra el día planificado
• Botones más grandes para pantallas táctiles y mejor lectura con VoiceOver
```

EN:
```
What's new in 1.4.0

• New on Mac: Weekly and Monthly Review, a session calendar and data export
• More room for free: up to 10 active tasks without paying, up from 3
• Much lower processor use, with the timer running or idle
• When an interval ends, mark the task as done
• Links to a task open its details
• Completing a task from its details can now be undone
• Corrected streaks, statistics and reports: they now count your real sessions
• Upcoming is sorted by date and shows the planned day
• Larger buttons for touch screens and better VoiceOver reading
```

PT:
```
Novidades na 1.4.0

• Novo no Mac: Revisão Semanal e Mensal, calendário de sessões e exportação dos seus dados
• Mais espaço grátis: até 10 tarefas ativas sem pagar, antes eram 3
• Uso do processador muito menor, com o timer em andamento ou parado
• Ao terminar um intervalo, marque a tarefa como concluída
• Os links para uma tarefa abrem os detalhes dela
• Concluir uma tarefa pelos detalhes agora pode ser desfeito
• Sequências, estatísticas e relatórios corrigidos: agora contam suas sessões reais
• Próximas fica em ordem de data e mostra o dia planejado
• Botões maiores para telas sensíveis ao toque e melhor leitura com o VoiceOver
```

## Notas de verificación (internas — no van a ASC)

- **Límite gratis de 10 tareas (`0770c595`)**: iOS y macOS (`TaskListFeature.freeActiveTaskLimit`).
- **Recordatorio diario (`a89e9997`, `2711fe0a`)** y **tarea al terminar el intervalo (`d299bc43`, `18752560`, `81080c6b`)**.
- **Live Activities (`2e9efe38`, #1178)**: el bundle de iPhone había perdido `NSSupportsLiveActivities`. Comprobar la clave en cada archive.
- **Aviso con el iPhone bloqueado (`1f970d02`)**, **widgets y Centro de Control (`cffb29a8`)**, **inicio desde el reloj (`e0a8bd77`, #1199)**.
- **Rachas, estadísticas e informes (`6f46ec25`, `62776503`, `df0f5b14`, `19588b45`, `68e5f304`, `72abb0d5`, `c60aa386`, `d163f7ce`, `a8f9942b`)**.
- **Próximas (`58ab146b`, `3473f038`)**.
- **Mac: revisiones, calendario y exportación (`d2911fa5`)**; **procesador (`646bb098`)**: medido del 23 % al 0,7 % en reposo y del 42 % al 5,5 % con el temporizador.
- **Enlaces y deshacer (`e70fa3cc`, `8af54a31`)**.
- **Sin verificar en aparatos reales**: inicio de sesión con Apple en Mac, iPhone y Watch enlazados, aviso con el iPhone bloqueado.
