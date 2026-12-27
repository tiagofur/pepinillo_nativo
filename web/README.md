# Pepinillo Web — `app.pepinillo.app`

App web completa (PWA) para el dominio **`app.pepinillo.app`** (split PR #869,
epic #809 cerrado; landing y guías viven en `landing/` para
**`pepinillo.app`**).

- SvelteKit 2 + Svelte 5 (runes) + TypeScript strict
- `adapter-static` (landing/guías prerender + SPA fallback para la app)
- IndexedDB (`idb`) offline-first; sync LWW rescatada del núcleo probado
- Vitest (unit) + Playwright (e2e) + pnpm

## Desarrollo

```bash
pnpm install
pnpm dev        # http://localhost:5173
pnpm test       # suite unit (núcleo domain + gates + sync)
pnpm build      # build estático en build/ (fallback SPA: app.html)
pnpm check      # svelte-check
```

Env (opcional, para W5 auth/sync): copiar `env.example` → `.env` y apuntar
`PUBLIC_API_BASE_URL` al API Go (`https://api.ppn.creapolis.dev` o `https://api.pepinillo.app`).

## Estructura

```
src/lib/design/     → tokens de diseño (color/tipo/espacio/motion) + primitivos + Icon
src/lib/domain/     → lógica pura (motor de foco, gates, inteligencia) — testeable, sin UI
src/lib/data/       → IndexedDB (idb.ts), apiClient, sync LWW
src/lib/i18n/       → catálogos es/en/pt + wrapper reactivo
src/lib/stores/     → AppStore (runes): prefs, sesión, ticker, título
src/routes/         → / stub → /focus · (app)/focus|plan|dashboard|statistics|calendar|settings|account|help · /upgrade · /guides redirect
static/             → manifest, sw.js (offline shell), iconos, robots
```

## Decisiones de diseño

- **Híbrido familiar**: system-ui (SF en Apple, Roboto en Android); sidebar estilo
  macOS ≥1024px, nav rail tablet, bottom tab bar móvil.
- **Touch-first**: targets ≥44px, sin hover-only, `safe-area`, `viewport-fit=cover`.
- **Glass solo en la escena Focus** (invariante de marca); motion calm + UN spring
  reservado para celebraciones; `prefers-reduced-motion` respetado.
- Honestidad del timer: wall-clock + recompute al volver a la pestaña; nunca
  prometemos foreground con pestaña cerrada.

## Paridad con Mac y extras del navegador

- Atajos en una sola tabla (`src/lib/domain/shortcuts/shortcuts.ts`): la usan
  el manejador de teclas y la página de Ayuda.
- Mini temporizador flotante con Document Picture-in-Picture (Chrome y Edge de
  escritorio); en los demás navegadores el botón no aparece.
- Modo Zen a pantalla completa, reloj en el título de la pestaña, anillo de
  progreso en el favicon e insignia en la app instalada.
- Accesos directos de la PWA: `/focus?action=start` y `/focus?action=new-task`.
- Estadísticas (7D/30D/Año, exportar CSV con plan de pago) y Calendario mensual.

## Batches (epic #809)

W1 scaffold → W2 Focus completo → W3 Plan → W4 Dashboard → W5 Auth+Sync →
W6 Stripe → W7 IA → W8 Landing+Guías → W9 Deploy.
