using System;
using System.Collections.Generic;
using System.Linq;

namespace Pepinillo.Core.Services;

/// <summary>
/// In-memory EN / ES / PT catalog for primary Windows surfaces.
/// Professional neutral Spanish/Portuguese (not regional slang).
/// .resw can wrap the same keys later without changing call sites.
/// </summary>
public class LocalizationService : ILocalizationService
{
    /// <summary>Tuple order: Key, English, Spanish (neutral), Portuguese (neutral).</summary>
    private static readonly (string Key, string En, string Es, string Pt)[] Entries =
    {
        // ── Common ──────────────────────────────────────────────────────────
        ("Common.Cancel", "Cancel", "Cancelar", "Cancelar"),
        ("Common.Save", "Save", "Guardar", "Salvar"),
        ("Common.Never", "Never", "Nunca", "Nunca"),

        // ── Nav shell ───────────────────────────────────────────────────────
        ("Nav.Focus", "Focus", "Foco", "Foco"),
        ("Nav.Calendar", "Calendar", "Calendario", "Calendário"),
        ("Nav.Soundscapes", "Soundscapes", "Ambiente sonoro", "Ambiente sonoro"),
        ("Nav.Account", "Account", "Cuenta", "Conta"),
        ("Nav.Upgrade", "Upgrade", "Mejorar plan", "Melhorar plano"),
        ("Nav.Settings", "Settings", "Configuración", "Configurações"),

        // ── Calendar / day planner (W13) ────────────────────────────────────
        ("Calendar.PrevDay", "Previous day", "Día anterior", "Dia anterior"),
        ("Calendar.NextDay", "Next day", "Día siguiente", "Próximo dia"),
        ("Calendar.Start", "Start", "Empezar", "Iniciar"),
        ("Calendar.DefaultTitle", "Time Block", "Bloque de tiempo", "Bloco de tempo"),
        ("Calendar.PremiumRequired", "Time blocks come with Pepinillo+ or Everywhere.", "Los bloques de tiempo vienen con Pepinillo+ o Everywhere.", "Os blocos de tempo vêm com Pepinillo+ ou Everywhere."),
        ("Calendar.SessionBusy", "Finish or stop the current focus session before starting a block.", "Termina o detén la sesión de enfoque actual antes de empezar un bloque.", "Finalize ou pare a sessão de foco atual antes de iniciar um bloco."),

        // ── Settings ────────────────────────────────────────────────────────
        ("Settings.PomodoroFocus", "Focus", "Enfoque", "Foco"),
        ("Settings.ShortBreak", "Short break", "Descanso corto", "Pausa curta"),
        ("Settings.LongBreak", "Long break", "Descanso largo", "Pausa longa"),
        ("Settings.LongBreakInterval", "Pomodoros before the long break", "Pomodoros antes del descanso largo", "Pomodoros antes da pausa longa"),
        ("Settings.FlowtimeTarget", "Flowtime target", "Objetivo de Tiempo fluido", "Meta do Tempo fluido"),
        ("Settings.AutoStartBreaks", "Start breaks automatically", "Iniciar los descansos solos", "Iniciar as pausas automaticamente"),
        ("Settings.AutoStartFocus", "Start the next focus automatically", "Iniciar solo el siguiente enfoque", "Iniciar o próximo foco automaticamente"),
        ("Settings.Appearance", "Appearance", "Apariencia", "Aparência"),
        ("Settings.Saved", "Settings saved", "Configuración guardada", "Configurações salvas"),
        ("Settings.Language", "Language", "Idioma", "Idioma"),
        ("Settings.Privacy", "Privacy policy", "Política de privacidad", "Política de privacidade"),
        ("Settings.Terms", "Terms of use", "Términos de uso", "Termos de uso"),
        ("Settings.Mica", "Translucent background", "Fondo translúcido", "Fundo translúcido"),
        ("Settings.AutoPlaySoundscape", "Play the soundscape when focus starts", "Reproducir el sonido al empezar", "Reproduzir o som ao começar"),
        ("Settings.Toasts", "Windows notifications", "Notificaciones de Windows", "Notificações do Windows"),
        ("Settings.PremiumThemesUpgrade", "These colors come with Pepinillo+.", "Estos colores vienen con Pepinillo+.", "Estas cores vêm com o Pepinillo+."),
        ("Settings.FocusAssistUnavailable", "Focus Assist: status unavailable", "Asistente de concentración: estado no disponible", "Assistente de foco: status indisponível"),
        ("Settings.SaveFailed", "Save failed: {0}", "Error al guardar: {0}", "Falha ao salvar: {0}"),

        // ── Focus ───────────────────────────────────────────────────────────
        ("Focus.Title", "Focus", "Foco", "Foco"),
        ("Focus.Ready", "Ready", "Listo", "Pronto"),
        ("Focus.Focusing", "Focusing", "Enfocando", "Focando"),
        ("Focus.Paused", "Paused", "Pausado", "Pausado"),
        ("Focus.OnBreak", "On break", "En descanso", "Em pausa"),
        ("Focus.Completed", "Completed", "Completado", "Concluído"),
        ("Focus.Start", "Start", "Iniciar", "Iniciar"),
        ("Focus.Pause", "Pause", "Pausar", "Pausar"),
        ("Focus.Stop", "Stop", "Detener", "Parar"),
        ("Focus.SkipBreak", "Skip break", "Saltar descanso", "Pular pausa"),
        ("Focus.LinkTask", "Link a task (optional)", "Vincular tarea (opcional)", "Vincular tarefa (opcional)"),
        ("Focus.FreeFocus", "No task linked", "Sin tarea vinculada", "Sem tarefa vinculada"),
        ("Focus.JournalTitle", "How did it go?", "¿Cómo te fue?", "Como foi?"),
        ("Focus.JournalDismiss", "Skip", "Omitir", "Pular"),
        ("Focus.ModePomodoro", "Pomodoro", "Pomodoro", "Pomodoro"),
        ("Focus.ModeStopwatch", "Stopwatch", "Cronómetro", "Cronômetro"),
        ("Focus.ModeFlowtime", "Flowtime", "Tiempo fluido", "Tempo fluido"),
        ("Focus.ModeTimeBlocking", "Time block", "Bloque de tiempo", "Bloco de tempo"),
        ("Focus.ModeRequiresUpgrade", "{0} requires Pepinillo+ or Everywhere.", "{0} requiere Pepinillo+ o Everywhere.", "{0} requer Pepinillo+ ou Everywhere."),
        ("Focus.ModeIntelligence", "Mode suggestions", "Sugerencias de modo", "Sugestões de modo"),
        ("Focus.ModeIntelligenceUpgrade", "Pepinillo+ suggests the mode that works best for you", "Pepinillo+ te sugiere el modo que mejor te funciona", "O Pepinillo+ sugere o modo que funciona melhor para você"),
        ("Focus.SoundscapeChip", "Soundscape: {0}", "Paisaje sonoro: {0}", "Paisagem sonora: {0}"),
        ("Focus.SessionSaved", "Saved {0} min {1} session", "Sesión {1} de {0} min guardada", "Sessão {1} de {0} min salva"),
        ("Focus.SessionSaveFailed", "Session finished (save failed)", "Sesión finalizada (error al guardar)", "Sessão finalizada (falha ao salvar)"),
        ("Focus.MiniTimer", "Mini timer", "Mini temporizador", "Mini temporizador"),


        // ── Analytics ───────────────────────────────────────────────────────
        ("Analytics.Title", "Analytics", "Analítica", "Análises"),
        ("Analytics.Subtitle", "Local session totals from SQLite (UTC). Charts use simple ProgressBars.", "Totales de sesión locales desde SQLite (UTC). Los gráficos usan ProgressBars simples.", "Totais de sessão locais do SQLite (UTC). Os gráficos usam ProgressBars simples."),
        ("Analytics.FocusToday", "Focus today", "Enfoque de hoy", "Foco de hoje"),
        ("Analytics.SevenDayFocus", "7-day focus", "Enfoque de 7 días", "Foco de 7 dias"),
        ("Analytics.CurrentStreak", "Current streak", "Racha actual", "Sequência atual"),
        ("Analytics.BestStreak", "Best streak", "Mejor racha", "Melhor sequência"),
        ("Analytics.Achievements", "Achievements", "Logros", "Conquistas"),
        ("Analytics.Export", "Export", "Exportar", "Exportar"),
        ("Analytics.ExportCsv", "Export CSV", "Exportar CSV", "Exportar CSV"),
        ("Analytics.ExportPdf", "Export PDF", "Exportar PDF", "Exportar PDF"),
        ("Analytics.WeeklyReview", "Weekly Review", "Resumen semanal", "Revisão semanal"),
        ("Analytics.MonthlyReview", "Monthly Review", "Resumen mensual", "Revisão mensal"),
        ("Analytics.ProtectionApplied", " · with a protected day", " · con un día protegido", " · com um dia protegido"),
        ("Analytics.StreakProtectionPremium", "You can miss one day this week without losing your streak", "Esta semana puedes faltar un día sin perder tu racha", "Nesta semana você pode falhar um dia sem perder a sequência"),
        ("Analytics.StreakProtectionUsed", "This week's free day already protected your streak", "El día libre de esta semana ya protegió tu racha", "O dia livre desta semana já protegeu sua sequência"),
        ("Analytics.StreakProtectionUpgrade", "Pepinillo+ protects your streak one day a week", "Pepinillo+ protege tu racha un día por semana", "O Pepinillo+ protege sua sequência um dia por semana"),
        ("Analytics.ExportPremium", "Export is a Pepinillo+ feature.", "Exportar es una función de Pepinillo+.", "Exportar é um recurso do Pepinillo+."),
        ("Analytics.ExportUnavailable", "Export service is unavailable.", "El servicio de exportación no está disponible.", "O serviço de exportação está indisponível."),
        ("Analytics.ExportCsvReady", "CSV ready ({0} sessions).", "CSV listo ({0} sesiones).", "CSV pronto ({0} sessões)."),
        ("Analytics.ExportCsvEmpty", "CSV ready (no sessions in range).", "CSV listo (sin sesiones en el rango).", "CSV pronto (sem sessões no intervalo)."),
        ("Analytics.ExportPdfReady", "PDF ready ({0} sessions).", "PDF listo ({0} sesiones).", "PDF pronto ({0} sessões)."),
        ("Analytics.ExportPdfEmpty", "PDF ready (no sessions in range).", "PDF listo (sin sesiones en el rango).", "PDF pronto (sem sessões no intervalo)."),
        ("Analytics.EmptyState", "Finish a session and your progress shows up here.", "Termina una sesión y tu progreso aparecerá aquí.", "Termine uma sessão e seu progresso aparece aqui."),
        ("Analytics.InsightEmpty", "Your insights start after the first completed session. Full AI narrative reports unlock with Everywhere/AI+.", "Tus insights empiezan tras la primera sesión completada. Los informes narrativos con IA se desbloquean con Everywhere/AI+.", "Seus insights começam após a primeira sessão concluída. Relatórios narrativos com IA desbloqueiam com Everywhere/AI+."),
        ("Analytics.InsightSummary", "Last {0} days: {1}h focus · Streak {2}d (best {3}d){4}. AI narrative reports unlock with Everywhere/AI+.", "Últimos {0} días: {1}h de enfoque · Racha {2}d (mejor {3}d){4}. Los informes narrativos con IA se desbloquean con Everywhere/AI+.", "Últimos {0} dias: {1}h de foco · Sequência {2}d (melhor {3}d){4}. Relatórios narrativos com IA desbloqueiam com Everywhere/AI+."),

        // ── Soundscapes ─────────────────────────────────────────────────────
        ("Soundscapes.Title", "Soundscapes", "Paisajes sonoros", "Paisagens sonoras"),
        ("Soundscapes.MasterVolume", "Volume", "Volumen", "Volume"),
        ("Soundscapes.PremiumLocked", "Included in Pepinillo+", "Incluido en Pepinillo+", "Incluído no Pepinillo+"),
        ("Soundscapes.Play", "Play", "Reproducir", "Reproduzir"),
        ("Soundscapes.Stop", "Stop", "Detener", "Parar"),
        ("Soundscapes.Stopped", "Stopped", "Detenido", "Parado"),
        ("Soundscapes.AllStopped", "All stopped", "Todo detenido", "Tudo parado"),
        ("Soundscapes.Playing", "Playing {0}", "Reproduciendo {0}", "Reproduzindo {0}"),
        ("Soundscapes.PlaybackError", "Playback error: {0}", "Error de reproducción: {0}", "Erro de reprodução: {0}"),

        // ── Account ─────────────────────────────────────────────────────────
        ("Account.Title", "Account", "Cuenta", "Conta"),
        ("Account.Subtitle", "Pepinillo works without an account. Sign in to sync your sessions with Everywhere.", "Pepinillo funciona sin cuenta. Inicia sesión para sincronizar tus sesiones con Everywhere.", "O Pepinillo funciona sem conta. Entre para sincronizar suas sessões com o Everywhere."),
        ("Account.Login", "Sign in", "Iniciar sesión", "Entrar"),
        ("Account.Register", "Create account", "Crear cuenta", "Criar conta"),
        ("Account.Logout", "Sign out", "Cerrar sesión", "Sair"),
        ("Account.SyncNow", "Sync now", "Sincronizar ahora", "Sincronizar agora"),
        ("Account.Email", "Email", "Correo electrónico", "E-mail"),
        ("Account.Password", "Password", "Contraseña", "Senha"),
        ("Account.DisplayName", "Name (only to create an account)", "Nombre (solo para crear una cuenta)", "Nome (só para criar uma conta)"),
        ("Account.LastSync", "Last sync: ", "Última sincronización: ", "Última sincronização: "),
        ("Account.LocalOnly", "Not signed in", "Sin sesión iniciada", "Sem sessão iniciada"),
        ("Account.SignedInMode", "Signed in. Your sessions sync with Everywhere.", "Sesión iniciada. Tus sesiones se sincronizan con Everywhere.", "Sessão iniciada. Suas sessões sincronizam com o Everywhere."),
        ("Account.SignedInTokenRestored", "Signed in (token restored). Cloud sync needs Everywhere.", "Sesión iniciada (token restaurado). La sincronización en la nube requiere Everywhere.", "Sessão iniciada (token restaurado). Sincronização na nuvem requer Everywhere."),
        ("Account.NotSignedInOffline", "Your tasks and sessions are saved on this computer.", "Tus tareas y sesiones se guardan en este equipo.", "Suas tarefas e sessões ficam salvas neste computador."),
        ("Account.SignedInSuccess", "Signed in successfully.", "Sesión iniciada correctamente.", "Sessão iniciada com sucesso."),
        ("Account.LoginFailed", "Could not sign in. Check your email, password and connection.", "No se pudo iniciar sesión. Revisa tu correo, contraseña y conexión.", "Não foi possível entrar. Confira e-mail, senha e conexão."),
        ("Account.SignedOut", "Signed out. Local data always works offline.", "Sesión cerrada. Los datos locales siempre funcionan sin conexión.", "Sessão encerrada. Dados locais sempre funcionam offline."),
        ("Account.ValidEmail", "Enter a valid email address.", "Introduce un correo electrónico válido.", "Informe um e-mail válido."),
        ("Account.EmailPasswordRequired", "Email and password are required.", "Se requieren correo y contraseña.", "E-mail e senha são obrigatórios."),
        ("Account.AccountCreated", "Account created and signed in.", "Cuenta creada y sesión iniciada.", "Conta criada e sessão iniciada."),
        ("Account.AccountCreatedSignIn", "Account created. Sign in to continue.", "Cuenta creada. Inicia sesión para continuar.", "Conta criada. Entre para continuar."),
        ("Account.RegistrationFailed", "Registration failed (network or email already used).", "Error de registro (red o correo ya usado).", "Falha no registro (rede ou e-mail já usado)."),
        ("Account.CloudSyncNeedsEverywhere", "Cloud sync needs Everywhere. Local data always works.", "La sincronización en la nube requiere Everywhere. Los datos locales siempre funcionan.", "Sincronização na nuvem requer Everywhere. Dados locais sempre funcionam."),
        ("Account.AuthInitFailed", "Auth init failed: {0}", "Error al iniciar autenticación: {0}", "Falha na inicialização de autenticação: {0}"),
        ("Account.LoginError", "Login error: {0}", "Error de inicio de sesión: {0}", "Erro de login: {0}"),
        ("Account.RegistrationError", "Registration error: {0}", "Error de registro: {0}", "Erro de registro: {0}"),
        ("Account.LogoutError", "Logout error: {0}", "Error al cerrar sesión: {0}", "Erro ao sair: {0}"),
        ("Account.SyncFailed", "Sync failed: {0}", "Error de sincronización: {0}", "Falha na sincronização: {0}"),

        // ── Paywall ─────────────────────────────────────────────────────────
        ("Paywall.Title", "More room to focus", "Más espacio para enfocarte", "Mais espaço para focar"),
        ("Paywall.FreeBlurb", "The free plan includes Pomodoro, Stopwatch, 10 open tasks and 7 days of statistics.", "El plan gratis incluye Pomodoro, Cronómetro, 10 tareas abiertas y 7 días de estadísticas.", "O plano grátis inclui Pomodoro, Cronômetro, 10 tarefas abertas e 7 dias de estatísticas."),
        ("Paywall.Subscription", "Subscription", "Suscripción", "Assinatura"),
        ("Paywall.BuyPlus", "Buy Pepinillo+", "Comprar Pepinillo+", "Comprar Pepinillo+"),
        ("Paywall.SubscribeMonthly", "Monthly", "Mensual", "Mensal"),
        ("Paywall.SubscribeAnnual", "Yearly", "Anual", "Anual"),
        ("Paywall.Restore", "Restore purchases", "Restaurar compras", "Restaurar compras"),
        ("Paywall.ManageStore", "Manage purchases in Microsoft Store", "Administrar compras en Microsoft Store", "Gerenciar compras na Microsoft Store"),
        ("Paywall.NotASubscription", "One-time purchase, for this Windows account", "Pago único, para esta cuenta de Windows", "Pagamento único, para esta conta do Windows"),
        ("Paywall.CurrentTier", "Your plan: {0}", "Tu plan: {0}", "Seu plano: {0}"),
        ("Paywall.CurrentTierFree", "Your plan: Free", "Tu plan: Gratis", "Seu plano: Grátis"),
        ("Paywall.TierFree", "Free", "Gratis", "Grátis"),
        ("Paywall.TierPlus", "Pepinillo+", "Pepinillo+", "Pepinillo+"),
        ("Paywall.TierEverywhere", "Everywhere / AI+", "Everywhere / AI+", "Everywhere / AI+"),
        ("Paywall.RestoreSuccess", "Purchases restored. Your plan is active.", "Compras restauradas. Tu plan está activo.", "Compras restauradas. Seu plano está ativo."),
        ("Paywall.RestoreNone", "No active purchases found. You are on the free plan.", "No encontramos compras activas. Tienes el plan gratis.", "Não encontramos compras ativas. Você está no plano grátis."),
        ("Paywall.RestoreError", "Restore error: {0}", "Error al restaurar: {0}", "Erro ao restaurar: {0}"),
        ("Paywall.PurchaseError", "Purchase error: {0}", "Error de compra: {0}", "Erro de compra: {0}"),

        // ── Onboarding ──────────────────────────────────────────────────────
        ("Onboarding.StepTitle0", "Welcome to Pepinillo", "Te damos la bienvenida a Pepinillo", "Boas-vindas ao Pepinillo"),
        ("Onboarding.StepTitle1", "Four ways to focus", "Cuatro formas de enfocarte", "Quatro formas de focar"),
        ("Onboarding.StepTitle2", "At home on your desktop", "A la mano en tu escritorio", "À mão na sua área de trabalho"),
        ("Onboarding.StepTitle3", "Optional account", "Cuenta opcional", "Conta opcional"),
        ("Onboarding.StepTitle4", "You're ready", "Todo listo", "Você está pronto"),
        ("Onboarding.StepBody0", "A timer, your tasks and your progress in one place, to work on one thing at a time.", "Un temporizador, tus tareas y tu progreso en un solo lugar, para trabajar en una cosa a la vez.", "Um temporizador, suas tarefas e seu progresso em um só lugar, para trabalhar em uma coisa de cada vez."),
        ("Onboarding.StepBody1", "Pick the one you want to start with. You can switch any time.", "Elige con cuál quieres empezar. Puedes cambiar cuando quieras.", "Escolha com qual quer começar. Você pode mudar quando quiser."),
        ("Onboarding.StepBody2", "Pepinillo stays close while you work in other programs.", "Pepinillo te acompaña mientras trabajas en otros programas.", "O Pepinillo acompanha você enquanto trabalha em outros programas."),
        ("Onboarding.StepBody3", "Everything works without an account. Sign in later if you want to sync sessions.", "Todo funciona sin cuenta. Inicia sesión después si quieres sincronizar sesiones.", "Tudo funciona sem conta. Entre depois se quiser sincronizar sessões."),
        ("Onboarding.StepBody4", "Choose a task, press Start and forget about the clock.", "Elige una tarea, presiona Iniciar y olvídate del reloj.", "Escolha uma tarefa, pressione Iniciar e esqueça o relógio."),
        ("Onboarding.DesktopTray", "Close the window and the timer keeps running next to the clock.", "Cierra la ventana y el temporizador sigue junto al reloj.", "Feche a janela e o temporizador continua ao lado do relógio."),
        ("Onboarding.DesktopHotkeys", "From any program: Ctrl+Alt+F starts or pauses, Ctrl+Alt+T captures a task.", "Desde cualquier programa: Ctrl+Alt+F inicia o pausa, Ctrl+Alt+T captura una tarea.", "Em qualquer programa: Ctrl+Alt+F inicia ou pausa, Ctrl+Alt+T captura uma tarefa."),
        ("Onboarding.DesktopMini", "The mini timer (Ctrl+Alt+M) stays on top of your windows.", "El mini temporizador (Ctrl+Alt+M) queda encima de tus ventanas.", "O mini temporizador (Ctrl+Alt+M) fica por cima das janelas."),
        ("Onboarding.AccountTeaser", "Your tasks and sessions are stored on this computer.", "Tus tareas y sesiones se guardan en este equipo.", "Suas tarefas e sessões ficam neste computador."),
        ("Onboarding.Skip", "Skip", "Omitir", "Pular"),
        ("Onboarding.Back", "Back", "Atrás", "Voltar"),
        ("Onboarding.Next", "Next", "Siguiente", "Próximo"),
        ("Onboarding.GetStarted", "Get started", "Empezar", "Começar"),
        ("Onboarding.StepProgress", "Step {0} of {1}", "Paso {0} de {1}", "Etapa {0} de {1}"),
        ("Onboarding.SaveFailed", "Could not save onboarding: {0}", "No se pudo guardar la bienvenida: {0}", "Não foi possível salvar o onboarding: {0}"),
    };

    private readonly Dictionary<string, Dictionary<string, string>> _catalog;

    public string CurrentLanguage { get; private set; } = "en";

    public LocalizationService()
    {
        _catalog = new Dictionary<string, Dictionary<string, string>>(StringComparer.OrdinalIgnoreCase)
        {
            ["en"] = new(StringComparer.OrdinalIgnoreCase),
            ["es"] = new(StringComparer.OrdinalIgnoreCase),
            ["pt"] = new(StringComparer.OrdinalIgnoreCase),
        };

        foreach (var (key, en, es, pt) in Entries.Concat(DesktopStrings.Entries))
        {
            _catalog["en"][key] = en;
            _catalog["es"][key] = es;
            _catalog["pt"][key] = pt;
        }
    }

    public void SetLanguage(string languageCode)
    {
        var code = Normalize(languageCode);
        CurrentLanguage = _catalog.ContainsKey(code) ? code : "en";
    }

    public string GetString(string key)
    {
        if (_catalog.TryGetValue(CurrentLanguage, out var dict)
            && dict.TryGetValue(key, out var value))
            return value;

        if (_catalog["en"].TryGetValue(key, out var en))
            return en;

        return key;
    }

    public IReadOnlyCollection<string> GetKeys(string languageCode)
    {
        var code = Normalize(languageCode);
        if (!_catalog.TryGetValue(code, out var dict))
            dict = _catalog["en"];
        return dict.Keys.ToList();
    }

    private static string Normalize(string? code)
    {
        if (string.IsNullOrWhiteSpace(code))
            return "en";
        code = code.Trim().ToLowerInvariant();
        if (code.StartsWith("es", StringComparison.Ordinal)) return "es";
        if (code.StartsWith("pt", StringComparison.Ordinal)) return "pt";
        return "en";
    }
}
