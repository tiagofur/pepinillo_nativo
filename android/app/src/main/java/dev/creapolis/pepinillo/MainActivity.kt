package dev.creapolis.pepinillo

import androidx.navigation.NavHostController
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dev.creapolis.pepinillo.core.auth.AuthStore
import dev.creapolis.pepinillo.core.billing.SubscriptionManager
import dev.creapolis.pepinillo.data.sync.SyncEngine
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.feature.focus.components.FocusPipContent
import dev.creapolis.pepinillo.feature.focus.components.FocusPipLogic
import dev.creapolis.pepinillo.service.FocusTimerService
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.feature.auth.EmailVerificationScreen
import dev.creapolis.pepinillo.feature.auth.ForgotPasswordScreen
import dev.creapolis.pepinillo.feature.auth.LoginScreen
import dev.creapolis.pepinillo.feature.auth.RcLinkScreen
import dev.creapolis.pepinillo.feature.auth.RegisterScreen
import dev.creapolis.pepinillo.feature.onboarding.OnboardingScreen
import dev.creapolis.pepinillo.feature.onboarding.OnboardingViewModel
import dev.creapolis.pepinillo.ui.components.LocalSnackbarController
import dev.creapolis.pepinillo.ui.components.rememberSnackbarController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import dev.creapolis.pepinillo.feature.calendar.CalendarScreen
import dev.creapolis.pepinillo.feature.dashboard.AIReportScreen
import dev.creapolis.pepinillo.feature.dashboard.DashboardAdaptiveLayout
import dev.creapolis.pepinillo.feature.focus.FocusScreen
import dev.creapolis.pepinillo.feature.more.MoreScreen
import dev.creapolis.pepinillo.feature.more.HelpSupportScreen
import dev.creapolis.pepinillo.feature.more.AboutScreen
import dev.creapolis.pepinillo.feature.more.ExportScreen
import dev.creapolis.pepinillo.feature.paywall.PaywallReason
import dev.creapolis.pepinillo.feature.paywall.PaywallScreen
import dev.creapolis.pepinillo.feature.profile.ProfileScreen
import dev.creapolis.pepinillo.feature.settings.AppSetupScreen
import dev.creapolis.pepinillo.feature.settings.SettingsScreen
import dev.creapolis.pepinillo.feature.tasks.TaskAnalyticsScreen
import dev.creapolis.pepinillo.feature.tasks.TasksAdaptiveLayout
import dev.creapolis.pepinillo.navigation.NavigationTransitions
import dev.creapolis.pepinillo.navigation.TopLevelDestination
import dev.creapolis.pepinillo.platform.navigateToPendingRoute
import dev.creapolis.pepinillo.ui.components.LocalNavAnimatedVisibilityScope
import dev.creapolis.pepinillo.ui.components.LocalSharedTransitionScope
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.PepinilloTheme
import dev.creapolis.pepinillo.ui.theme.ThemeController
import dev.creapolis.pepinillo.ui.theme.ThemeMode
import dev.creapolis.pepinillo.wear.WearDataLayerHelper
import dagger.hilt.android.AndroidEntryPoint

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

private const val SYNC_DEBOUNCE_MS = 30_000L

// Navigation transition timings live in NavigationTransitions (#489).

/** Translucent scrims so the gesture-nav buttons stay legible over content. */
private const val LIGHT_NAV_SCRIM = 0xE6FFFFFF.toInt()
private const val DARK_NAV_SCRIM = 0x801B1B1B.toInt()

private data class WearUserSyncPayload(
    val isPro: Boolean,
    val sessions: Int,
    val isLoggedIn: Boolean,
    val metricsOptIn: Boolean,
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_NAV_ROUTE = "nav_route"
        const val ROUTE_PAYWALL = "paywall"

        // Launcher shortcut actions (#727). Static shortcut XML cannot carry extras,
        // so each shortcut intent is identified by its action and mapped to a route.
        const val ACTION_SHORTCUT_START_FOCUS = "dev.creapolis.pepinillo.action.START_FOCUS"
        const val ACTION_SHORTCUT_OPEN_TASKS = "dev.creapolis.pepinillo.action.OPEN_TASKS"

        /** Maps a launcher-shortcut intent action to its top-level navigation route. */
        fun routeForShortcutAction(action: String?): String? = when (action) {
            ACTION_SHORTCUT_START_FOCUS -> TopLevelDestination.Focus.route
            ACTION_SHORTCUT_OPEN_TASKS -> TopLevelDestination.Plan.route
            else -> null
        }
    }

    private var isPipMode by mutableStateOf(value = false)
    private var pendingNavRoute by mutableStateOf<String?>(null)
    /**
     * Persisted onboarding flag; `null` until DataStore answers. The splash and the
     * NavHost wait for it so a fresh install never composes Focus first and then
     * swaps the graph to onboarding (#1117).
     */
    private var onboardingCompleted by mutableStateOf<Boolean?>(value = null)

    @Inject lateinit var focusEngine: FocusEngine
    @Inject lateinit var syncEngine: SyncEngine
    @Inject lateinit var authStore: AuthStore
    @Inject lateinit var prefsRepository: UserPreferencesRepository
    @Inject lateinit var subscriptionManager: SubscriptionManager
    @Inject lateinit var userRepository: dev.creapolis.pepinillo.data.repository.UserRepository
    @Inject lateinit var syncStatusManager: dev.creapolis.pepinillo.data.sync.SyncStatusManager
    @Inject lateinit var authExpiredEvent: dev.creapolis.pepinillo.core.network.AuthExpiredEvent
    @Inject lateinit var inAppReviewManager: dev.creapolis.pepinillo.util.InAppReviewManager

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastSyncTime: Long = 0L

    private val foregroundSyncObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
            val now = System.currentTimeMillis()
            if ((now - lastSyncTime) < SYNC_DEBOUNCE_MS) return@LifecycleEventObserver
            if (authStore.getAccessToken() == null) return@LifecycleEventObserver

            lastSyncTime = now
            syncScope.launch {
                Log.d("MainActivity", "Foreground sync triggered")
                syncEngine.syncAll()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        // Edge-to-edge with explicit system bar styles so status/nav bar icons keep contrast
        // over transparent bars regardless of content underneath (e.g. the dashboard hero).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                LIGHT_NAV_SCRIM,
                DARK_NAV_SCRIM,
            ),
        )
        super.onCreate(savedInstanceState)
        // A deep link consumed while waiting at the onboarding/auth gate must survive
        // recreation (rotation, process death) — otherwise it is silently dropped (#1072).
        pendingNavRoute = if (savedInstanceState != null) {
            savedInstanceState.getString(EXTRA_NAV_ROUTE)
        } else {
            dev.creapolis.pepinillo.platform.DeepLinkRouter.resolveIntent(intent)
        }
        var isAppReady by mutableStateOf(value = false)

        // Keep the splash screen on-screen until the theme is seeded AND the onboarding
        // flag is known, so the first visible frame is already the right destination (#1117).
        splashScreen.setKeepOnScreenCondition { !isAppReady || onboardingCompleted == null }

        // Read onboarding flag before first frame so startDestination can gate on it (#395).
        // Time-bounded like the theme seed: a slow/broken DataStore must never trap the
        // user on the splash. The fallback keeps the previous default (skip onboarding).
        syncScope.launch {
            onboardingCompleted = runCatching {
                withTimeoutOrNull(PepinilloApplication.THEME_SEED_TIMEOUT_MS) {
                    prefsRepository.preferences.first().onboardingCompleted
                }
            }.getOrNull() ?: true
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(foregroundSyncObserver)

        // Keep PiP params (Pause/Resume/Stop actions, auto-enter) in sync with the timer.
        // Run on lifecycleScope (Main) because Activity and PendingIntent APIs are main-thread bound.
        lifecycleScope.launch {
            focusEngine.state
                .map { it.status to it.phase }
                .distinctUntilChanged()
                .collect {
                    runCatching { setPictureInPictureParams(buildPipParams()) }
                        .onFailure { Log.w("MainActivity", "setPictureInPictureParams failed", it) }
                }
        }
        // Sync subscription, login status, metrics consent, and cycle preferences to Wear OS
        syncScope.launch {
            authStore.isLoggedIn.collect { loggedIn ->
                if (loggedIn) {
                    runCatching { userRepository.fetchAndCacheProfile() }
                }
            }
        }
        syncScope.launch {
            combine(
                subscriptionManager.subscriptionState,
                prefsRepository.preferences,
                authStore.isLoggedIn,
                userRepository.metricsOptIn,
            ) { subState, prefs, isLoggedIn, metricsOptIn ->
                 WearUserSyncPayload(
                    isPro = subState.hasLocalPremium,
                    sessions = prefs.sessionsBeforeLongBreak,
                    isLoggedIn = isLoggedIn,
                    metricsOptIn = if (isLoggedIn) metricsOptIn else false,
                )
            }.collect { payload ->
                Log.d(
                    "MainActivity",
                    "Syncing user status to Wear: isPro=${payload.isPro}, sessions=${payload.sessions}, isLoggedIn=${payload.isLoggedIn}, metricsOptIn=${payload.metricsOptIn}",
                )
                WearDataLayerHelper.pushUserStatus(
                    this@MainActivity,
                    payload.isPro,
                    payload.sessions,
                    isLoggedIn = payload.isLoggedIn,
                    metricsOptIn = payload.metricsOptIn,
                )
            }
        }

        setContent {
            // Hold the splash until the persisted theme has been seeded by the Application,
            // so we never draw a frame with the default theme for users who chose another.
            val themeSeeded by ThemeController.isSeeded.collectAsState()
            LaunchedEffect(themeSeeded) {
                if (themeSeeded) {
                    isAppReady = true
                }
            }
            val subscriptionState by subscriptionManager.subscriptionState.collectAsState()
            val themeMode by ThemeController.themeMode.collectAsState()
            val dynamicColor by ThemeController.dynamicColor.collectAsState()
            val selectedTheme by ThemeController.selectedTheme.collectAsState()

            val darkTheme = when (themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }

                PepinilloTheme(
                    darkTheme = darkTheme,
                    dynamicColor = dynamicColor,
                    selectedThemeId = selectedTheme,
                    isPro = subscriptionState.hasLocalPremium,
                ) {
                    // Nothing behind the splash until the onboarding flag is known (#1117).
                    val resolvedOnboardingCompleted = onboardingCompleted ?: return@PepinilloTheme
                    PepinilloApp(
                        prefsRepository = prefsRepository,
                        isPipMode = FocusPipLogic.resolveEffectivePipMode(isPipMode, isInPictureInPictureMode),
                        syncStatusManager = syncStatusManager,
                        initialNavRoute = pendingNavRoute,
                        onNavRouteConsumed = { pendingNavRoute = null },
                        authStore = authStore,
                        authExpiredEvent = authExpiredEvent,
                        onboardingCompleted = resolvedOnboardingCompleted,
                        onRateClick = { inAppReviewManager.openPlayStore(this@MainActivity) },
                        onStartFocusOnTask = { taskId ->
                            focusEngine.linkTask(taskId)
                            focusEngine.start()
                            syncScope.launch {
                                dev.creapolis.pepinillo.widget.WidgetTaskStateManager.updateLinkedTaskId(
                                    this@MainActivity,
                                    taskId,
                                )
                            }
                        },
                    )
                }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dev.creapolis.pepinillo.platform.DeepLinkRouter.resolveIntent(intent)?.let { route ->
            pendingNavRoute = route
        }
    }

    override fun onSaveInstanceState(outState: android.os.Bundle) {
        super.onSaveInstanceState(outState)
        pendingNavRoute?.let { outState.putString(EXTRA_NAV_ROUTE, it) }
    }

    override fun onStart() {
        super.onStart()
        isPipMode = isInPictureInPictureMode
    }

    override fun onResume() {
        super.onResume()
        isPipMode = isInPictureInPictureMode
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Lock/unlock and uiMode changes can reach us while floating: re-sync from the platform.
        isPipMode = isInPictureInPictureMode
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isPipMode = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Enter PiP if a focus session is active
        if (FocusPipLogic.shouldAutoEnterPip(focusEngine.state.value.status) && !isInPictureInPictureMode) {
            runCatching { enterPictureInPictureMode(buildPipParams()) }
        }
    }

    /** PiP params with native Pause/Resume + Stop actions shown over the floating window. */
    private fun buildPipParams(
        state: FocusTimerState = focusEngine.state.value,
    ): android.app.PictureInPictureParams {
        val actions = ArrayList<android.app.RemoteAction>()
        fun action(
            iconRes: Int,
            titleRes: Int,
            serviceAction: String,
            requestCode: Int,
        ): android.app.RemoteAction {
            val title = getString(titleRes)
            val pending = android.app.PendingIntent.getService(
                this,
                100 + requestCode,
                android.content.Intent(this, FocusTimerService::class.java).apply {
                    this.action = serviceAction
                },
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            return android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, iconRes),
                title,
                title,
                pending,
            )
        }
        when (state.status) {
            TimerStatus.Running ->
                actions += action(R.drawable.ic_pip_pause, R.string.btn_pause, FocusTimerService.ACTION_PAUSE, 1)
            TimerStatus.Paused ->
                actions += action(R.drawable.ic_pip_play, R.string.btn_resume, FocusTimerService.ACTION_RESUME, 2)
            TimerStatus.WaitingForNext -> {
                val startTitleRes = when (state.phase) {
                    dev.creapolis.pepinillo.domain.timer.FocusPhase.ShortBreak -> R.string.btn_start_break
                    dev.creapolis.pepinillo.domain.timer.FocusPhase.LongBreak -> R.string.btn_start_long_break
                    else -> R.string.btn_start_focus
                }
                actions += action(R.drawable.ic_pip_play, startTitleRes, FocusTimerService.ACTION_RESUME, 2)
            }
            else -> Unit
        }
        if (state.status != TimerStatus.Idle) {
            actions += action(R.drawable.ic_pip_stop, R.string.btn_stop, FocusTimerService.ACTION_STOP, 3)
        }
        val builder = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(16, 9))
            .setActions(actions)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(FocusPipLogic.shouldAutoEnterPip(state.status))
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }


    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(foregroundSyncObserver)
        syncScope.cancel()
        super.onDestroy()
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun PepinilloApp(
    prefsRepository: UserPreferencesRepository,
    isPipMode: Boolean = false,
    syncStatusManager: dev.creapolis.pepinillo.data.sync.SyncStatusManager,
    initialNavRoute: String? = null,
    onNavRouteConsumed: () -> Unit = {},
    authStore: AuthStore? = null,
    authExpiredEvent: dev.creapolis.pepinillo.core.network.AuthExpiredEvent? = null,
    onboardingCompleted: Boolean = true,
    onRateClick: () -> Unit = {},
    onStartFocusOnTask: (String) -> Unit = {},
) {
    val navController = rememberNavController()

    // Deep routes (external pepinillo:// URIs, widgets, notifications, launcher shortcuts)
    // wait for persisted onboarding to finish — never pushing a fresh install past
    // onboarding (#727) — and still land + consume once onboarding completes (#1072 S1).
    LaunchedEffect(initialNavRoute) {
        val route = initialNavRoute ?: return@LaunchedEffect
        prefsRepository.preferences.first { it.onboardingCompleted }
        navController.currentBackStackEntryFlow
            .map { it.destination.route }
            .first { route ->
                route != null &&
                    route != "onboarding" &&
                    route != "login" &&
                    route != "register" &&
                    !route.startsWith("email-verification/")
            }
        navController.navigateToPendingRoute(route)
        onNavRouteConsumed()
    }

    // Global auth-expired handler: when the session is cleared mid-flight (refresh-401),
    // force-navigate to login instead of leaving the user on a stale screen (#345).
    LaunchedEffect(authExpiredEvent) {
        authExpiredEvent?.events?.collect {
            navController.navigate("login") {
                popUpTo(TopLevelDestination.Focus.route) { inclusive = true }
            }
        }
    }

    // Conditional start destination: if tokens exist but email is NOT verified, cold-start
    // on the verification screen instead of Focus — unverified tokens must not be treated
    // as fully authenticated (#336).
    val startDestination = remember(authStore, onboardingCompleted) {
        // Gate priority: onboarding (first launch) → verification (unverified tokens) → Focus.
        if (!onboardingCompleted) {
            "onboarding"
        } else {
            val token = authStore?.getAccessToken()
            val verified = authStore?.isEmailVerified() ?: false
            if (((token != null) && verified.not())) "email-verification/cold-start" else TopLevelDestination.Focus.route
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    // Hide navigation on non-top-level screens (like Profile, Auth) or when in PiP
    val topLevelRoutes = remember { TopLevelDestination.entries.asSequence().map { it.route }.toSet() }
    val isImeVisible = WindowInsets.isImeVisible
    val showBottomBar = (currentRoute in topLevelRoutes) && !isPipMode && !isImeVisible

    // Global connectivity indicator: a subtle banner when offline.
    val isOnline by syncStatusManager.isOnline.collectAsState()

    val snackbarController = rememberSnackbarController()

    CompositionLocalProvider(LocalSnackbarController provides snackbarController) {
        // PiP: render only the compact timer. The nav suite, offline banner and safe-drawing
        // padding must never be composed inside the floating window.
        if (isPipMode) {
            FocusPipContent()
            return@CompositionLocalProvider
        }
        // Snackbar floats above NavigationSuiteScaffold so it's always visible
        // regardless of which navigation type is active.
        androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize()) {
            val navLayoutType = if (!showBottomBar) NavigationSuiteType.None
                                else NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(
                                    currentWindowAdaptiveInfo(),
                                )
            NavigationSuiteScaffold(
                navigationSuiteItems = {
                    TopLevelDestination.entries.forEach { destination ->
                        val isSelected = currentRoute == destination.route
                        item(
                            selected = isSelected,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (isSelected) destination.selectedIcon
                                                  else destination.unselectedIcon,
                                    contentDescription = stringResource(destination.labelRes),
                                )
                            },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                },
                layoutType = navLayoutType,
            ) {
                Column(
                    // safeDrawingPadding handles both status and navigation bars automatically
                    // across all form factors and edge-to-edge configurations (#490).
                    modifier = Modifier
                        .fillMaxSize()
                        // Onboarding is full-bleed: its color also fills the system bars.
                        .background(
                            if (currentRoute == "onboarding") MaterialTheme.colorScheme.primaryContainer
                            else Color.Transparent,
                        )
                        .safeDrawingPadding(),
                ) {
                    // Offline banner — surfaces connectivity state that previously only lived in Settings.
                    OfflineBanner(isOnline = isOnline)
                    // Resolve Reduce motion once: every transition gets 0ms so it's instant (#489).
                    val reduceMotion = dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled()
                    val topLevelDur = if (reduceMotion) 0 else NavigationTransitions.DURATION_TOP_LEVEL
                    val detailDur = if (reduceMotion) 0 else NavigationTransitions.DURATION_DETAIL
                // SharedTransitionLayout wraps the NavHost so destinations can connect
                // shared-element anchors (Dashboard↔Calendar icon/title, TaskItem↔Analytics title)
                // via LocalSharedTransitionScope + LocalNavAnimatedVisibilityScope (#489).
                SharedTransitionLayout {
                    CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = NavigationTransitions.topLevelEnter(topLevelDur),
                    exitTransition = NavigationTransitions.topLevelExit(topLevelDur),
                    popEnterTransition = NavigationTransitions.topLevelEnter(topLevelDur),
                    popExitTransition = NavigationTransitions.topLevelExit(topLevelDur),
                ) {
            composable(TopLevelDestination.Focus.route) {
                FocusScreen(
                    isPipMode = isPipMode,
                    onMoreClick = {
                        navController.navigate(TopLevelDestination.More.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                ) {
                    // FocusViewModel only opens the paywall for a locked mode.
                    navController.navigate(PaywallReason.FocusMode.route)
                }
            }
            composable(TopLevelDestination.Plan.route) {
                CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                    TasksAdaptiveLayout(
                        onNavigateToAnalytics = { taskId ->
                            navController.navigate("tasks/$taskId/analytics")
                        },
                        // TasksViewModel only opens the paywall at the free task cap.
                        onNavigateToPaywall = {
                            navController.navigate(PaywallReason.TaskLimit.route)
                        },
                    ) {
                        navController.navigate(TopLevelDestination.Focus.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            }
            composable(
                "tasks/{taskId}/analytics",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) { backStackEntry ->
                CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                    TaskAnalyticsScreen(
                        onBack = { navController.popBackStack() },
                        taskId = backStackEntry.arguments?.getString("taskId"),
                    )
                }
            }
            composable(
                route = dev.creapolis.pepinillo.platform.DeepLinkRouter.ROUTE_TASK_DETAIL_PATTERN,
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) { backStackEntry ->
                val taskId = backStackEntry.arguments?.getString("taskId")?.takeIf { it.isNotBlank() }
                if (taskId == null) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                    return@composable
                }
                val detailViewModel: dev.creapolis.pepinillo.feature.tasks.detail.TaskDetailViewModel =
                    androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(key = taskId)
                val uiState by detailViewModel.uiState.collectAsState()
                LaunchedEffect(taskId) {
                    detailViewModel.initialize(taskId)
                }
                LaunchedEffect(uiState.isLoading, uiState.task) {
                    if (!uiState.isLoading && uiState.task == null) {
                        navController.popBackStack()
                    }
                }
                dev.creapolis.pepinillo.feature.tasks.detail.TaskDetailScreen(
                    onBack = { navController.popBackStack() },
                    onNavigateToPaywall = { navController.navigate(MainActivity.ROUTE_PAYWALL) },
                    onNavigateToAnalytics = { id -> navController.navigate("tasks/$id/analytics") },
                    onStartFocusTask = { id ->
                        onStartFocusOnTask(id)
                        navController.navigateToPendingRoute(TopLevelDestination.Focus.route)
                    },
                    viewModel = detailViewModel,
                )
            }
            composable(TopLevelDestination.Dashboard.route) {
                CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                    DashboardAdaptiveLayout(
                        onCalendarClick = { navController.navigate("calendar") },
                        onNavigateToPaywall = { reason -> navController.navigate(reason.route) },
                        onStartFocusClick = {
                            navController.navigate(TopLevelDestination.Focus.route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    ) {
                        navController.navigate("ai_report")
                    }
                }
            }
            composable(
                "ai_report",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                AIReportScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                "calendar",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                    CalendarScreen(onBack = { navController.popBackStack() })
                }
            }
            composable(
                "profile",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                ProfileScreen(
                    onBackClick = { navController.popBackStack() },
                    onSignInClick = { navController.navigate("login") },
                    onRcLinkClick = { navController.navigate("rc-link") },
                ) {
                    // Navigate to login after sessionManager.signOut() completes
                    // (ProfileViewModel.logout awaits it before calling this) (#351).
                    navController.navigate("login") {
                        popUpTo(TopLevelDestination.Focus.route) { inclusive = true }
                    }
                }
            }
            composable(TopLevelDestination.More.route) {
                MoreScreen(
                    onProfileClick = { navController.navigate("profile") },
                    onSignInClick = { navController.navigate("login") },
                    onCreateAccountClick = { navController.navigate("register") },
                    onSettingsClick = { navController.navigate("settings") },
                    onAppSetupClick = { navController.navigate("app_setup") },
                    onExportClick = { navController.navigate("export") },
                    onHelpSupportClick = { navController.navigate("help") },
                    onAboutClick = { navController.navigate("about") },
                    onRateClick = onRateClick,
                ) {
                    navController.navigate("paywall")
                }
            }
            composable(
                "help",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                HelpSupportScreen(onBack = { navController.popBackStack() })
            }
            composable(
                "about",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                AboutScreen(onBack = { navController.popBackStack() })
            }
            composable(
                "export",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                ExportScreen(onBack = { navController.popBackStack() })
            }
            composable(
                "settings",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                SettingsScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToAppSetup = { navController.navigate("app_setup") },
                    onNavigateToPaywall = { navController.navigate("paywall") },
                )
            }
            composable(
                "app_setup",
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) {
                AppSetupScreen(
                    onBack = { navController.popBackStack() },
                )
            }

            // Auth routes
            composable("login") {
                LoginScreen(
                    // Opened from More there is a screen to go back to; as the app's
                    // entry there is none, and only then «continue as guest» makes sense.
                    onNavigateBack = navController.popBackStackOrNull(),
                    onNavigateToRegister = { navController.navigate("register") },
                    onNavigateToForgotPassword = { navController.navigate("forgot-password") },
                    onAuthenticated = {
                        navController.navigate(TopLevelDestination.Focus.route) {
                            popUpTo("login") { inclusive = true }
                        }
                    },
                    onEmailVerificationRequired = { email ->
                        // Uri.encode the path segment so '+' and special chars don't
                        // break navigation (#343).
                        navController.navigate("email-verification/${android.net.Uri.encode(email)}")
                    },
                )
            }
            composable("register") {
                RegisterScreen(
                    onNavigateBack = navController.popBackStackOrNull(),
                    // More opens this screen directly, so sign-in may not be underneath.
                    onNavigateToLogin = {
                        navController.navigate("login") {
                            popUpTo("register") { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onAuthenticated = {
                        navController.navigate(TopLevelDestination.Focus.route) {
                            popUpTo("login") { inclusive = true }
                        }
                    },
                    onEmailVerificationRequired = { email ->
                        navController.navigate("email-verification/${android.net.Uri.encode(email)}")
                    },
                )
            }
            composable("forgot-password") {
                ForgotPasswordScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onResetSuccess = {
                        navController.navigate("login") {
                            popUpTo("forgot-password") { inclusive = true }
                        }
                    },
                )
            }
            composable("rc-link") {
                RcLinkScreen(
                    onNavigateBack = { navController.popBackStack() },
                )
            }
            composable("email-verification/{email}") { backStackEntry ->
                val email = backStackEntry.arguments?.getString("email") ?: ""
                val authViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel<dev.creapolis.pepinillo.feature.auth.AuthViewModel>()
                val uiState by authViewModel.uiState.collectAsState()
                LaunchedEffect(Unit) {
                    authViewModel.restoreEmailVerificationState(email)
                }
                LaunchedEffect(uiState.isAuthenticated) {
                    if (uiState.isAuthenticated) {
                        navController.navigate(TopLevelDestination.Focus.route) {
                            popUpTo("login") { inclusive = true }
                        }
                    }
                }
                EmailVerificationScreen(
                    email = email,
                    onNavigateBack = {
                        authViewModel.dismissEmailVerification()
                        navController.navigate("login") {
                            popUpTo("login") { inclusive = true }
                        }
                    },
                    onVerificationSuccess = {
                        navController.navigate(TopLevelDestination.Focus.route) {
                            popUpTo("login") { inclusive = true }
                        }
                    },
                )
            }
            // Cold-start route for unverified sessions: tokens exist but email isn't
            // verified — force the user to verify before proceeding (#336).
            composable("email-verification/cold-start") {
                val authStore = (authStore)
                val userEmail = authStore?.getUserEmail() ?: ""
                val authViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel<dev.creapolis.pepinillo.feature.auth.AuthViewModel>()
                val uiState by authViewModel.uiState.collectAsState()
                LaunchedEffect(Unit) {
                    authViewModel.restoreEmailVerificationState(userEmail)
                }
                LaunchedEffect(uiState.isAuthenticated) {
                    if (uiState.isAuthenticated) {
                        navController.navigate(TopLevelDestination.Focus.route) {
                            popUpTo("email-verification/cold-start") { inclusive = true }
                        }
                    }
                }
                EmailVerificationScreen(
                    email = userEmail,
                    onNavigateBack = {
                        authViewModel.dismissEmailVerification()
                        navController.navigate("login") {
                            popUpTo("email-verification/cold-start") { inclusive = true }
                        }
                    },
                    onVerificationSuccess = {
                        navController.navigate(TopLevelDestination.Focus.route) {
                            popUpTo("email-verification/cold-start") { inclusive = true }
                        }
                    },
                )
            }

            composable(
                PaywallReason.ROUTE_PATTERN,
                arguments = listOf(
                    androidx.navigation.navArgument(PaywallReason.ARG) {
                        type = androidx.navigation.NavType.StringType
                        defaultValue = PaywallReason.General.routeValue
                    },
                ),
                enterTransition = NavigationTransitions.detailEnter(detailDur),
                popExitTransition = NavigationTransitions.detailPopExit(detailDur),
            ) { entry ->
                PaywallScreen(
                    reason = PaywallReason.fromRouteValue(entry.arguments?.getString(PaywallReason.ARG)),
                    onDismiss = { navController.popBackStack() },
                    // Guest-rescue: the nudge's CTA routes to sign-in so the RC
                    // alias transfers the fresh purchase to the new account.
                    onNavigateToAuth = { navController.navigate("login") },
                )
            }

            composable("onboarding") {
                val onboardingViewModel: OnboardingViewModel =
                    androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
                val prefs by prefsRepository.preferences.collectAsState(initial = null)
                // The saved step and task only apply to the first composition.
                val savedPrefs = prefs ?: return@composable
                val onboardingContext = androidx.compose.ui.platform.LocalContext.current
                val reminderTimeText = remember(savedPrefs.dailyReminderHour, savedPrefs.dailyReminderMinute) {
                    val calendar = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, savedPrefs.dailyReminderHour)
                        set(java.util.Calendar.MINUTE, savedPrefs.dailyReminderMinute)
                    }
                    android.text.format.DateFormat.getTimeFormat(onboardingContext).format(calendar.time)
                }

                OnboardingScreen(
                    initialPage = savedPrefs.onboardingPage,
                    initialTaskTitle = savedPrefs.onboardingTaskTitle,
                    reminderTimeText = reminderTimeText,
                    onPageChanged = onboardingViewModel::saveStep,
                    onTaskTitleSaved = onboardingViewModel::saveTaskTitle,
                    onFinish = { result ->
                        onboardingViewModel.finish(result) {
                            navController.navigate(TopLevelDestination.Focus.route) {
                                popUpTo("onboarding") { inclusive = true }
                            }
                        }
                    },
                )
            }
        } // NavHost
                    } // CompositionLocalProvider(LocalSharedTransitionScope)
                } // SharedTransitionLayout
                } // Column
            } // NavigationSuiteScaffold
            SnackbarHost(
                hostState = snackbarController.hostState,
                // #1139: the host sits over the whole scaffold — lift it above
                // the bottom navigation bar instead of covering the tabs.
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    // With the keyboard open, sit above it and above the quick-add field:
                    // «planned for tomorrow · Remove date» used to be hidden behind it.
                    .imePadding()
                    .padding(
                        bottom = if (navLayoutType == NavigationSuiteType.NavigationBar || isImeVisible) {
                            BOTTOM_NAV_BAR_HEIGHT
                        } else {
                            0.dp
                        },
                    ),
            )
        } // Box
    } // CompositionLocalProvider
}

/** Goes back, or null when this is the first screen of the stack. */
@Composable
private fun NavHostController.popBackStackOrNull(): (() -> Unit)? {
    val canGoBack = remember(this) { previousBackStackEntry != null }
    return if (canGoBack) ({ popBackStack(); Unit }) else null
}

/** Material 3 navigation bar height, used to keep snackbars above it (#1139). */
private val BOTTOM_NAV_BAR_HEIGHT = 80.dp

/**
 * Subtle offline banner shown at the top of the app content when there's no connection.
 * Surfaces connectivity state that previously only lived in Settings (SyncStatusManager.isOnline).
 */
@Composable
private fun OfflineBanner(isOnline: Boolean) {
    AnimatedVisibility(
        visible = !isOnline,
        enter = slideInVertically { -it } + MotionScheme.fadeEnter(NavigationTransitions.DURATION_TOP_LEVEL),
        exit = slideOutVertically { -it } + MotionScheme.fadeExit(NavigationTransitions.DURATION_TOP_LEVEL),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.banner_offline),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}
