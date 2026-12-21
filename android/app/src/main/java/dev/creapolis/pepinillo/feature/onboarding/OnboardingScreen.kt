package dev.creapolis.pepinillo.feature.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.ui.components.pepinilloContentWidth
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val EXIT_DURATION_MS = 220

/**
 * First-launch onboarding (#1138): welcome, first task, default mode and daily
 * reminder. Same four steps and copy as iOS.
 */
@Composable
fun OnboardingScreen(
    onFinish: (OnboardingResult) -> Unit,
    initialPage: Int = 0,
    initialTaskTitle: String = "",
    onPageChanged: (Int) -> Unit = {},
    onTaskTitleSaved: (String) -> Unit = {},
    /** Formatted default reminder time (e.g. «9:00»). */
    reminderTimeText: String = "9:00",
) {
    val steps = OnboardingStep.entries
    // Steps move with their buttons only: a swipe would leave a typed task
    // neither created nor discarded.
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, steps.lastIndex),
        pageCount = { steps.size },
    )
    val step = steps[pagerState.currentPage]
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val reduceMotion = isReduceMotionEnabled()

    var firstTaskTitle by rememberSaveable { mutableStateOf(initialTaskTitle) }
    var draftTitle by rememberSaveable { mutableStateOf(initialTaskTitle) }
    var selectedMode by rememberSaveable { mutableStateOf(FocusMode.Pomodoro) }

    fun goTo(page: Int) {
        focusManager.clearFocus()
        scope.launch {
            if (reduceMotion) pagerState.scrollToPage(page) else pagerState.animateScrollToPage(page)
        }
    }

    fun commitTask(title: String) {
        firstTaskTitle = title.trim()
        draftTitle = firstTaskTitle
        onTaskTitleSaved(firstTaskTitle)
        goTo(OnboardingStep.Mode.ordinal)
    }

    // S1 (#1070): a designed exit — the screen fades and its content scales
    // down slightly before the app takes over. Reduce Motion skips it.
    var exitResult by remember { mutableStateOf<OnboardingResult?>(null) }
    val exitDuration = if (reduceMotion) 0 else EXIT_DURATION_MS
    val exitProgress by animateFloatAsState(
        targetValue = if (exitResult != null) 1f else 0f,
        animationSpec = tween(exitDuration),
        label = "onboardingExit",
    )
    LaunchedEffect(exitResult) {
        exitResult?.let {
            delay(exitDuration.toLong())
            onFinish(it)
        }
    }
    fun finish(enableReminder: Boolean = false) {
        if (exitResult == null) {
            exitResult = OnboardingResult(selectedMode, firstTaskTitle, enableReminder)
        }
    }

    // #1119: the reminder is only enabled once notifications can actually be
    // posted; a denial finishes onboarding without it (no nagging).
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> finish(enableReminder = granted) }
    fun acceptDailyReminder() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            finish(enableReminder = true)
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { onPageChanged(it) }
    }
    BackHandler(enabled = step != OnboardingStep.Welcome) { goTo(pagerState.currentPage - 1) }

    val containerColor = MaterialTheme.colorScheme.primaryContainer
    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - exitProgress }
            .background(containerColor),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .pepinilloContentWidth()
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1f - 0.04f * exitProgress
                    scaleY = 1f - 0.04f * exitProgress
                }
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step != OnboardingStep.Welcome) {
                    IconButton(onClick = { goTo(pagerState.currentPage - 1) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = contentColor,
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (step != OnboardingStep.Reminder) {
                    // Keeps a task that was already created, with the default mode.
                    TextButton(onClick = {
                        focusManager.clearFocus()
                        selectedMode = FocusMode.Pomodoro
                        finish()
                    }) {
                        Text(text = stringResource(R.string.btn_skip), color = contentColor)
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                userScrollEnabled = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if (steps[page] == OnboardingStep.FirstTask) {
                        Arrangement.Top
                    } else {
                        Arrangement.Center
                    },
                ) {
                    when (steps[page]) {
                        OnboardingStep.Welcome -> WelcomeStep()
                        OnboardingStep.FirstTask -> FirstTaskStep(
                            title = draftTitle,
                            onTitleChange = { draftTitle = it },
                            onSubmit = { if (draftTitle.isNotBlank()) commitTask(draftTitle) },
                            requestFocus = pagerState.settledPage == page,
                        )
                        OnboardingStep.Mode -> ModeStep(
                            selectedMode = selectedMode,
                            onModeSelected = { selectedMode = it },
                        )
                        OnboardingStep.Reminder -> ReminderStep(reminderTimeText)
                    }
                }
            }

            Spacer(modifier = Modifier.size(16.dp))
            StepIndicator(current = pagerState.currentPage, count = steps.size, reduceMotion = reduceMotion)
            Spacer(modifier = Modifier.size(16.dp))

            Button(
                onClick = {
                    when (step) {
                        OnboardingStep.Welcome, OnboardingStep.Mode -> goTo(pagerState.currentPage + 1)
                        OnboardingStep.FirstTask -> commitTask(draftTitle)
                        OnboardingStep.Reminder -> acceptDailyReminder()
                    }
                },
                enabled = step != OnboardingStep.FirstTask || draftTitle.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                shape = PepinilloShapeTokens.button,
                colors = ButtonDefaults.buttonColors(
                    containerColor = contentColor,
                    contentColor = containerColor,
                ),
            ) {
                Text(
                    text = when (step) {
                        OnboardingStep.Welcome, OnboardingStep.Mode ->
                            stringResource(R.string.onboarding_continue)
                        OnboardingStep.FirstTask -> stringResource(R.string.onboarding_task_create)
                        OnboardingStep.Reminder ->
                            stringResource(R.string.onboarding_reminder_enable, reminderTimeText)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }

            if (step == OnboardingStep.FirstTask || step == OnboardingStep.Reminder) {
                TextButton(
                    onClick = { if (step == OnboardingStep.FirstTask) commitTask("") else finish() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_not_now),
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor,
                    )
                }
            } else {
                // Same height as the «Ahora no» slot so the CTA doesn't jump.
                Spacer(modifier = Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun StepHeader(title: String, message: String) {
    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    // No maxLines, so both wrap at the largest font scale.
    Text(
        text = title,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        color = contentColor,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(modifier = Modifier.size(12.dp))
    Text(
        text = message,
        style = MaterialTheme.typography.bodyLarge,
        color = contentColor.copy(alpha = 0.8f),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun WelcomeStep() {
    Image(
        painter = painterResource(R.mipmap.ic_launcher_foreground),
        contentDescription = null,
        modifier = Modifier.size(240.dp),
    )
    StepHeader(
        title = stringResource(R.string.onboarding_welcome_title),
        message = stringResource(R.string.onboarding_welcome_desc),
    )
}

@Composable
private fun FirstTaskStep(
    title: String,
    onTitleChange: (String) -> Unit,
    onSubmit: () -> Unit,
    requestFocus: Boolean,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(requestFocus) {
        if (requestFocus) focusRequester.requestFocus()
    }
    StepHeader(
        title = stringResource(R.string.onboarding_task_title),
        message = stringResource(R.string.onboarding_task_desc),
    )
    Spacer(modifier = Modifier.size(24.dp))
    val fieldLabel = stringResource(R.string.cd_onboarding_task_field)
    OutlinedTextField(
        value = title,
        onValueChange = onTitleChange,
        placeholder = { Text(stringResource(R.string.onboarding_task_placeholder)) },
        singleLine = true,
        shape = PepinilloShapeTokens.textField,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics { contentDescription = fieldLabel },
    )
}

@Composable
private fun ModeStep(selectedMode: FocusMode, onModeSelected: (FocusMode) -> Unit) {
    StepHeader(
        title = stringResource(R.string.onboarding_mode_title),
        message = stringResource(R.string.onboarding_mode_desc),
    )
    Spacer(modifier = Modifier.size(24.dp))
    OnboardingModePicker(selectedMode = selectedMode, onModeSelected = onModeSelected)
}

@Composable
private fun ReminderStep(reminderTimeText: String) {
    Icon(
        imageVector = Icons.Rounded.NotificationsActive,
        contentDescription = null,
        modifier = Modifier.size(80.dp),
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    Spacer(modifier = Modifier.size(32.dp))
    StepHeader(
        title = stringResource(R.string.onboarding_reminder_title),
        message = stringResource(R.string.onboarding_reminder_desc, reminderTimeText),
    )
}

@Composable
private fun StepIndicator(current: Int, count: Int, reduceMotion: Boolean) {
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    val progress = stringResource(R.string.cd_onboarding_step, current + 1, count)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = progress },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            // S1 (#1070): dots animate color and size instead of snapping.
            val isSelected = index == current
            val duration = if (reduceMotion) 0 else MotionScheme.DURATION_FADE
            val dotColor by animateColorAsState(
                targetValue = if (isSelected) color else color.copy(alpha = 0.35f),
                animationSpec = tween(duration),
                label = "onboardingDotColor$index",
            )
            val dotSize by animateDpAsState(
                targetValue = if (isSelected) 10.dp else 8.dp,
                animationSpec = tween(duration),
                label = "onboardingDotSize$index",
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
    }
}
