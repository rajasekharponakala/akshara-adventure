package io.github.rajasekharponakala.akshara.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rajasekharponakala.akshara.data.ItemType
import io.github.rajasekharponakala.akshara.data.Lesson
import io.github.rajasekharponakala.akshara.data.LessonItem
import io.github.rajasekharponakala.akshara.audio.AudioLevels
import io.github.rajasekharponakala.akshara.audio.Sfx
import io.github.rajasekharponakala.akshara.audio.SoundPlayer
import io.github.rajasekharponakala.akshara.data.TeluguText

/** UI sound effects; silent by default so previews and screenshot tests make no noise. */
internal val LocalSoundPlayer = staticCompositionLocalOf { SoundPlayer { } }

/** Wraps a click handler so it also plays the tap sound. */
@Composable
private fun withTap(action: () -> Unit): () -> Unit {
    val sounds = LocalSoundPlayer.current
    return { sounds.play(Sfx.TAP); action() }
}

/** Meter position of [AudioLevels.TOO_QUIET_DBFS]: below it the meter turns amber. */
private val QUIET_METER_FRACTION = AudioLevels.meterFraction(AudioLevels.TOO_QUIET_DBFS)

/** Microphone permission state, requested only when a speaking exercise needs it. */
internal class MicPermission(
    val granted: Boolean,
    val permanentlyDenied: Boolean,
    val request: () -> Unit,
    val openSettings: () -> Unit
)

@Composable
private fun rememberMicPermission(): MicPermission {
    val context = LocalContext.current
    val activity = context as? Activity
    fun isGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(isGranted()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { result ->
        granted = result
        asked = true
    }

    // Re-check when returning from system settings.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = isGranted()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // After a denial, Android stops showing the dialog once rationale is no longer offered.
    val permanentlyDenied = asked && !granted && activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)

    return MicPermission(
        granted = granted,
        permanentlyDenied = permanentlyDenied,
        request = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
        openSettings = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    )
}

@Composable
fun AksharaApp() {
    val lessonViewModel: LessonViewModel = viewModel()
    val state by lessonViewModel.state.collectAsState()
    val soundOn by lessonViewModel.soundOn.collectAsState()
    val mic = rememberMicPermission()

    CompositionLocalProvider(LocalSoundPlayer provides lessonViewModel.soundPlayer) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                when {
                    state.preparing -> PreparingScreen()
                    state.modelError != null -> MessageScreen(
                        title = "మోడల్ సిద్ధం కాలేదు",
                        body = state.modelError ?: "Unknown model error",
                        buttonText = "మళ్లీ ప్రయత్నించండి",
                        onButton = lessonViewModel::retryModels
                    )
                    state.screen == Screen.HOME -> HomeScreen(
                        state,
                        onStart = lessonViewModel::startLesson,
                        onPractice = lessonViewModel::startPractice,
                        soundOn = soundOn,
                        onToggleSound = lessonViewModel::toggleSound
                    )
                    state.screen == Screen.LESSON -> LessonScreen(state, lessonViewModel, mic)
                    state.screen == Screen.COMPLETE -> CompleteScreen(
                        state,
                        onHome = lessonViewModel::goHome,
                        onNextLesson = { lessonViewModel.startLesson() },
                        onPractice = lessonViewModel::startPractice
                    )
                }
            }
        }
    }
}

@Composable
internal fun PreparingScreen() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(20.dp))
        Text(
            "ఆఫ్‌లైన్ మోడల్‌లను సిద్ధం చేస్తోంది…",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "అన్నీ మీ ఫోన్‌లోనే నడుస్తాయి; ఇంటర్నెట్ అవసరం లేదు.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun MessageScreen(title: String, body: String, buttonText: String, onButton: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(body, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Button(onClick = withTap(onButton)) { Text(buttonText) }
    }
}

@Composable
internal fun HomeScreen(
    state: LessonUiState,
    onStart: (String?) -> Unit,
    onPractice: () -> Unit,
    soundOn: Boolean = true,
    onToggleSound: () -> Unit = {}
) {
    val tap = LocalSoundPlayer.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.background)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("అక్షర అడ్వెంచర్", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Learn Telugu by speaking",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onToggleSound) {
                    Icon(
                        if (soundOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = if (soundOn) "Sound effects on" else "Sound effects off",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.WifiOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Offline", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            StatsRow(state)
            Spacer(Modifier.height(28.dp))

            Text("మీ నేర్చుకునే దారి", style = MaterialTheme.typography.titleLarge)
            Text(
                "${state.completedLessons.count { id -> state.lessons.any { it.id == id } }} / ${state.lessons.size} పాఠాలు పూర్తయ్యాయి",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            state.lessons.forEachIndexed { index, lesson ->
                if (index > 0) Spacer(Modifier.height(12.dp))
                val locked = !isLessonUnlocked(state.lessons, state.completedLessons, lesson.id)
                LessonPathCard(
                    lesson = lesson,
                    number = index + 1,
                    completed = lesson.id in state.completedLessons,
                    locked = locked,
                    current = lesson.id == state.nextLesson?.id,
                    onClick = if (locked) null else ({ tap.play(Sfx.TAP); onStart(lesson.id) })
                )
            }

            Spacer(Modifier.height(20.dp))
            PracticeCard(enabled = state.canPractice, onClick = withTap(onPractice))
        }

        val next = state.nextLesson
        Button(
            onClick = withTap { if (next != null) onStart(next.id) else onPractice() },
            modifier = Modifier.fillMaxWidth().padding(20.dp).height(58.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Icon(
                if (next != null) Icons.Filled.PlayArrow else Icons.Filled.FitnessCenter,
                contentDescription = null
            )
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    next == null -> "అభ్యాసం చేయండి"
                    state.completedLessons.isEmpty() -> "పాఠం ప్రారంభించండి"
                    else -> "కొనసాగించండి: ${next.title}"
                },
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun StatsRow(state: LessonUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StatCard(Icons.Filled.Whatshot, state.streak.toString(), "Day streak", Modifier.weight(1f))
        StatCard(Icons.Filled.Star, state.totalXp.toString(), "Total XP", Modifier.weight(1f))
        StatCard(
            Icons.Filled.School,
            state.completedLessons.count { id -> state.lessons.any { it.id == id } }.toString(),
            "Lessons",
            Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatCard(icon: ImageVector, value: String, label: String, modifier: Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LessonPathCard(
    lesson: Lesson,
    number: Int,
    completed: Boolean,
    locked: Boolean,
    current: Boolean,
    onClick: (() -> Unit)?
) {
    val container = when {
        current -> MaterialTheme.colorScheme.primaryContainer
        completed -> MaterialTheme.colorScheme.secondaryContainer
        locked -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.surface
    }
    val listenCount = lesson.items.count { it.type == ItemType.LISTEN }
    val speakCount = lesson.items.count { it.type == ItemType.SPEAK }
    val status = when {
        completed -> "Completed"
        locked -> "Locked"
        else -> "Open"
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Start lesson", onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                when {
                    completed -> Icon(Icons.Filled.Check, contentDescription = status, tint = MaterialTheme.colorScheme.secondary)
                    locked -> Icon(Icons.Filled.Lock, contentDescription = status, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Text(number.toString(), style = MaterialTheme.typography.titleLarge)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(lesson.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    lesson.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "$listenCount listen · $speakCount speak",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (onClick != null) {
                Icon(
                    if (completed) Icons.Filled.Replay else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun PracticeCard(enabled: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable(onClickLabel = "Start practice", onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (enabled) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.FitnessCenter, contentDescription = null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("అభ్యాసం · Practice set", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (enabled) "$PRACTICE_SIZE mixed items from lessons you finished"
                    else "Finish a lesson to unlock practice",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
internal fun LessonScreen(state: LessonUiState, viewModel: LessonActions, mic: MicPermission) {
    val lesson = state.lesson ?: return
    val item = state.currentItem ?: return
    val answered = state.itemIndex + if (state.feedback?.correct == true) 1 else 0
    val progress = answered.toFloat() / lesson.items.size
    var confirmExit by remember { mutableStateOf(false) }

    BackHandler { confirmExit = true }

    // Speak each new item automatically, like a tutor would.
    LaunchedEffect(lesson.id, state.itemIndex) { viewModel.playCurrent() }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("పాఠం ఆపాలా?") },
            text = { Text("ఇప్పటివరకు సంపాదించిన XP ఉంటుంది, కానీ ఈ పాఠం పూర్తి కాదు.") },
            confirmButton = {
                TextButton(onClick = withTap { confirmExit = false; viewModel.goHome() }) { Text("ఆపండి") }
            },
            dismissButton = {
                TextButton(onClick = withTap { confirmExit = false }) { Text("కొనసాగించండి") }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = withTap { confirmExit = true }) {
                Icon(Icons.Filled.Close, contentDescription = "Close lesson")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(lesson.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${state.itemIndex + 1} / ${lesson.items.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("+${state.earnedXp} XP", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(10.dp))
        Spacer(Modifier.height(16.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            when (item.type) {
                ItemType.LISTEN -> ListenExercise(state, item, viewModel)
                ItemType.SPEAK -> SpeakExercise(state, item, viewModel, mic)
            }

            state.error?.let {
                Spacer(Modifier.height(12.dp))
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.feedback?.correct == false) {
                OutlinedButton(
                    onClick = withTap(viewModel::retry),
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Filled.Replay, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("మళ్లీ")
                }
            }
            // Speaking items can always be skipped (no mic, noisy room, can't speak now).
            val skippable = item.type == ItemType.SPEAK && state.feedback == null
            val canContinue = (state.feedback != null || skippable) && !state.isProcessing && !state.isRecording
            Button(
                onClick = withTap(viewModel::next),
                enabled = canContinue,
                modifier = Modifier.weight(1f).height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    when {
                        state.feedback?.correct == false || skippable -> "దాటవేయండి"
                        state.itemIndex == lesson.items.lastIndex -> "ముగించండి"
                        else -> "తదుపరి"
                    }
                )
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
            }
        }
    }
}

@Composable
private fun ListenExercise(state: LessonUiState, item: LessonItem, viewModel: LessonActions) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("వినండి", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Listen and choose the word you hear",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        FilledIconButton(
            onClick = viewModel::playCurrent,
            enabled = !state.isPlaying,
            modifier = Modifier.size(104.dp)
        ) {
            if (state.isPlaying) {
                CircularProgressIndicator(modifier = Modifier.size(34.dp), color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "Play the Telugu word again",
                    modifier = Modifier.size(48.dp)
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Text("ఏమి విన్నారు?", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        val solved = state.feedback?.correct == true
        val revealed = state.feedback?.correct == false && state.attempts >= 2
        item.options.forEach { option ->
            val selected = state.selectedOption == option
            val isAnswer = option == item.target
            val colors = when {
                (solved || revealed) && isAnswer ->
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        disabledContainerColor = MaterialTheme.colorScheme.secondary,
                        disabledContentColor = MaterialTheme.colorScheme.onSecondary
                    )
                selected && state.feedback?.correct == false ->
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                else -> ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { viewModel.chooseOption(option) },
                enabled = !solved,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(16.dp),
                colors = colors
            ) {
                Text(option, style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(10.dp))
        }
        state.feedback?.let { FeedbackCard(it) }
    }
}

@Composable
private fun SpeakExercise(state: LessonUiState, item: LessonItem, viewModel: LessonActions, mic: MicPermission) {
    // A tick when capture has actually started, so learners don't speak into the dead time
    // before the microphone opens (losing the first syllable drops 18/18 to ~11/18).
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.isRecording) {
        if (state.isRecording) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    // Ask for the microphone in context, the first time a speaking exercise appears.
    LaunchedEffect(Unit) { if (!mic.granted && !mic.permanentlyDenied) mic.request() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("చెప్పండి", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Listen, then repeat the phrase",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Text(
            item.target,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center
        )
        Text(
            item.meaning,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = viewModel::playCurrent,
            enabled = !state.isPlaying && !state.isRecording && !state.isProcessing
        ) {
            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (state.isPlaying) "వినిపిస్తోంది…" else "మళ్లీ వినండి")
        }
        Spacer(Modifier.height(24.dp))

        when {
            !mic.granted -> MicPermissionCard(mic)
            state.isProcessing -> {
                CircularProgressIndicator(modifier = Modifier.size(72.dp))
                Spacer(Modifier.height(12.dp))
                Text("మీ మాటను గుర్తిస్తోంది…")
            }
            else -> {
                FilledIconButton(
                    onClick = if (state.isRecording) viewModel::stopRecording else viewModel::startRecording,
                    modifier = Modifier.size(92.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (state.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        if (state.isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = if (state.isRecording) "Stop recording" else "Start recording",
                        modifier = Modifier.size(42.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (state.isRecording) {
                    // Live level so the learner can see they are loud enough to be recognised.
                    LinearProgressIndicator(
                        progress = { state.recordingLevel },
                        modifier = Modifier.width(160.dp).height(8.dp).semantics { contentDescription = "Microphone level" },
                        color = if (state.recordingLevel < QUIET_METER_FRACTION) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    if (state.isRecording) {
                        "వింటోంది… 0:%02d / 0:%02d · ఆపడానికి నొక్కండి".format(state.recordingSeconds, MAX_RECORDING_SECONDS)
                    } else {
                        "చెప్పడానికి నొక్కండి"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center
                )
            }
        }

        state.transcript?.let { transcript ->
            Spacer(Modifier.height(20.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("మీరు చెప్పినది", style = MaterialTheme.typography.labelLarge)
                    Text(
                        transcript.ifBlank { "—" },
                        style = MaterialTheme.typography.titleLarge
                    )
                    val match = (TeluguText.matchScore(transcript, item.target) * 100).toInt()
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { match / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = if (match >= 80) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "సరిపోలిక: $match% (80% అవసరం)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        state.feedback?.let { FeedbackCard(it) }
    }
}

@Composable
private fun MicPermissionCard(mic: MicPermission) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.MicOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(
                "మాట్లాడే అభ్యాసానికి మైక్ అనుమతి అవసరం. మీ గొంతు ఫోన్‌లోనే ఉంటుంది.",
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            if (mic.permanentlyDenied) {
                Button(onClick = withTap(mic.openSettings)) { Text("సెట్టింగ్స్ తెరవండి") }
            } else {
                Button(onClick = withTap(mic.request)) { Text("అనుమతి ఇవ్వండి") }
            }
            Text(
                "లేదా ఈ అంశాన్ని దాటవేయవచ్చు.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FeedbackCard(feedback: Feedback) {
    Spacer(Modifier.height(16.dp))
    val container = if (feedback.correct) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
    val content = if (feedback.correct) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (feedback.correct) Icons.Filled.Check else Icons.Filled.Replay,
                contentDescription = null
            )
            Spacer(Modifier.width(10.dp))
            Text(feedback.message, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun CompleteScreen(
    state: LessonUiState,
    onHome: () -> Unit,
    onNextLesson: () -> Unit,
    onPractice: () -> Unit
) {
    BackHandler(onBack = onHome)
    val total = state.lesson?.items?.size ?: 0
    val accuracy = if (total == 0) 0 else state.firstTryCorrect * 100 / total
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.EmojiEvents,
            contentDescription = null,
            modifier = Modifier.size(112.dp),
            tint = MaterialTheme.colorScheme.tertiary
        )
        Spacer(Modifier.height(20.dp))
        Text(
            if (state.isPractice) "అభ్యాసం పూర్తయింది!" else "పాఠం పూర్తయింది!",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                accuracy == 100 -> "Perfect! Every answer right on the first try."
                accuracy >= 70 -> "Great work. Keep your streak going!"
                else -> "Good effort — practice makes it stick."
            },
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard(Icons.Filled.Star, "+${state.earnedXp}", "XP earned", Modifier.weight(1f))
            StatCard(Icons.Filled.Check, "$accuracy%", "First try", Modifier.weight(1f))
            StatCard(Icons.Filled.Whatshot, state.streak.toString(), "Day streak", Modifier.weight(1f))
        }
        Spacer(Modifier.height(36.dp))
        if (state.allLessonsCompleted || state.isPractice) {
            Button(
                onClick = withTap(onPractice),
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(if (state.isPractice) "ఇంకో అభ్యాసం" else "అభ్యాసం చేయండి")
            }
            if (state.isPractice && !state.allLessonsCompleted) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = withTap(onNextLesson),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("తదుపరి పాఠం")
                }
            }
        } else {
            Button(
                onClick = withTap(onNextLesson),
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("తదుపరి పాఠం")
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = withTap(onHome),
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("హోమ్‌కు వెళ్లండి")
        }
    }
}
