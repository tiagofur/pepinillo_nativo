# Decisiones de plataformas

## Plataformas activas

El foco de producto activo es:

- iOS + watchOS + macOS (`PepinilloMac`) — ecosistema Apple.
- Android + Wear OS — ecosistema Google.
- Backend Go — infraestructura requerida por la funcionalidad actual
  (sync Everywhere+, IA cloud, push).

Estas superficies concentran la mayor probabilidad de validar el negocio.

## Windows

Estado: reanudada el 2026-12-27 por decisión explícita del dueño del producto.

El objetivo es llevar a `windows/` todo lo que PepinilloMac hace y Windows
permite, con las mismas pantallas y colores y con controles propios de Windows.
No bloquea la paridad obligatoria de las demás plataformas y no se publica
hasta cerrar el smoke en equipo físico (#575) y Partner Center (#568).

Fuera de alcance porque Windows no lo ofrece o depende de Apple: iCloud, Notch,
Spotlight, Live Activities y activar No molestar desde la app.

## Web

Estado: exploración en pausa.

El companion web (`web/`) permanece documentado (shell offline W1, auth/sync
W2 explorados). Debe regresar solo cuando haya una necesidad de usuario clara
o justificación de negocio.

## Principio de decisión

Toda inversión futura en plataformas debe responder:

- ¿Aumenta adquisición?
- ¿Aumenta retención?
- ¿Aumenta ingresos?

Si la respuesta es no, la plataforma permanece experimental.
