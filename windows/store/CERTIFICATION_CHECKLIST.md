# Microsoft Store certification checklist — Pepinillo

Use before submitting a package flight or public release. Mark items only after verification on a clean Windows 10 19041+ or Windows 11 machine (x64 and ideally ARM64).

## 1. Launch & stability

- [ ] Cold start completes without crash (first run + subsequent runs)
- [ ] No unhandled exceptions on main navigation (Focus, Plan, Dashboard, Statistics, Calendar, Settings, Account, Help, Paywall)
- [ ] App survives minimize / restore / close-to-tray (if tray enabled)
- [ ] Uninstall via Settings → Apps leaves no blocking error

## 2. Offline free tier

- [ ] Airplane mode / no network: Focus sessions start, pause, complete
- [ ] Tasks CRUD works offline
- [ ] Settings persist after restart offline
- [ ] Dashboard and Statistics show local data without backend
- [ ] No forced login wall for free features

## 3. Privacy & legal

- [ ] Privacy policy reachable: https://creapolis.dev/privacy-policy/ (in-app link + Store listing)
- [ ] Terms reachable: https://creapolis.dev/terms-of-use/
- [ ] App does not collect unexpected personal data beyond documented privacy policy
- [ ] Support contact present on Store listing

## 4. In-app purchases (honesty)

- [ ] Free vs paid features clearly distinguished
- [ ] Paywall prices match Store (or show honest placeholder disclaimer until D1 + live SKUs)
- [ ] No “dark patterns” (fake countdown, pre-checked purchases)
- [ ] Purchase cancel path returns to app without crash
- [ ] Product IDs match Partner Center (`PARTNER_CENTER_IAP.md`)

## 5. Capabilities & fullTrust

| Capability | Required? | Justification |
| ---------- | --------- | ------------- |
| `internetClient` | Yes | Auth, sync, optional Store catalog |
| `runFullTrust` | Yes | WinUI 3 desktop / Windows App SDK full-trust host; system tray (`H.NotifyIcon`); global hotkeys (`RegisterHotKey`); Compact Overlay mini-timer; desktop shell integration |

- [ ] No extra capabilities beyond the two above without a written reason
- [ ] Certification notes / submission notes document fullTrust justification (copy table above)

## 6. Tray, toasts, hotkeys

- [ ] Tray icon appears and remains usable after main window close (expected product behavior)
- [ ] Tray menu actions work (show window / focus controls as implemented)
- [ ] Toast notifications display for session phase changes (when enabled)
- [ ] Global hotkeys do not hard-crash if registration fails; conflicts documented or rebindable when settings exist
- [ ] Uninstall / exit removes tray icon

## 7. Accessibility basics (W15 / #589)

Full Narrator + keyboard + scale smoke steps: [A11Y_SMOKE.md](./A11Y_SMOKE.md). Mark only after real Windows hardware.

- [ ] Keyboard: Tab order reaches primary controls on Focus, Tasks, and Paywall (XAML visual order)
- [ ] Focus accelerators: `Ctrl+Enter` start/resume, `Ctrl+Space` pause when available (Escape not swallowed)
- [ ] Tasks accelerator: `Ctrl+N` focuses new task title field
- [ ] High contrast theme: cards/timer use ThemeResource text; CTAs remain usable
- [ ] Text scale 200% (or strong OS scaling): no critical clipped Start / Save / Buy CTAs
- [ ] Meaningful `AutomationProperties.Name` on primary controls (Focus modes/Start/Pause/Stop/Skip/journal, Plan filters/add/complete/delete, Paywall buy/subscribe/restore/manage, Settings toggles/hotkeys/Save, Statistics range/Settings export, Account auth/sync, soundscape picker play/stop/volume, Mini timer elapsed)
- [ ] Session timer: `AutomationProperties.LiveSetting=Polite` (occasional announcements OK)
- [ ] Color is not the only indicator of session state (status text + icons also)
- [ ] Settings caption documents accelerators: “Focus: Ctrl+Enter start/resume · Ctrl+Space pause when available. Tasks: Ctrl+N focus add field.”

## 8. Performance & battery

- [ ] Idle focus timer does not pin a full CPU core (timer tick reasonable)
- [ ] No continuous disk thrash when idle
- [ ] Soundscapes stop when session ends or user stops audio
- [ ] App size / startup acceptable for productivity category (self-contained WASDK noted)

## 9. Package identity

- [ ] Version four-part (`Major.Minor.Build.Revision`) incremented for this submission
- [ ] Publisher CN matches Partner Center certificate (**not** `CN=PepinilloDev` for Store)
- [ ] Display name and logos correct; splash/tiles load
- [ ] x64 package tested; ARM64 package tested if submitted

## 10. Localization & content

- [ ] Primary EN strings free of placeholder “TODO” / “lorem”
- [ ] ES/PT partial localization does not show broken keys (fallback to EN OK)
- [ ] Age-appropriate productivity content only

## 11. Known non-blockers (document in submission notes if needed)

- Real soundscape mp3 assets may still be incomplete — silent/no-op tracks must not crash
- WinUI manual smoke backlog from P0–P2 should be zero for submitted build
- D1 pricing still open → do not mislabel temporary display prices as final

## Sign-off

| Role | Name | Date | Build / version |
| ---- | ---- | ---- | --------------- |
| Eng | | | |
| Product | | | |
