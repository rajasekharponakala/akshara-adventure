package io.github.rajasekharponakala.akshara.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.WifiOff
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rajasekharponakala.akshara.data.ItemType
import io.github.rajasekharponakala.akshara.data.TeluguText

@Composable
fun AksharaApp() {
    val context = LocalContext.current
    val lessonViewModel: LessonViewModel = viewModel()
    val state by lessonViewModel.state.collectAsState()
    var hasMicrophonePermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasMicrophonePermission = granted }

    LaunchedEffect(Unit) {
        if (!hasMicrophonePermission) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when {
            state.preparing -> PreparingScreen()
            state.modelError != null -> MessageScreen(
                title = "మోడల్ సిద్ధం కాలేదు",
                body = state.modelError ?: "Unknown model error",
                buttonText = "మళ్లీ ప్రయత్నించండి",
                onButton = lessonViewModel::retryModels
            )
            !hasMicrophonePermission -> PermissionScreen { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            state.screen == Screen.HOME -> HomeScreen(state, lessonViewModel::startLesson)
            state.screen == Screen.LESSON -> LessonScreen(state, lessonViewModel)
            state.screen == Screen.COMPLETE -> CompleteScreen(state, lessonViewModel::goHome) { lessonViewModel.startLesson() }
        }
    }
}

@Composable
private fun PreparingScreen() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(20.dp))
        Text("ఆఫ్‌లైన్ మోడల్‌లను సిద్ధం చేస్తోంది…", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "అన్నీ మీ ఫోన్‌లోనే నడుస్తాయి; ఇంటర్నెట్ అవసరం లేదు.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.Mic,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(20.dp))
        Text("మైక్ అనుమతి అవసరం", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            "మీరు తెలుగు వాక్యాలను చెప్పి సరిగ్గా నేర్చుకోవడానికి మైక్ అనుమతి ఇవ్వండి.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onGrant) { Text("అనుమతి ఇవ్వండి") }
    }
}

@Composable
private fun MessageScreen(title: String, body: String, buttonText: String, onButton: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(body, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onButton) { Text(buttonText) }
    }
}

@Composable
private fun HomeScreen(state: LessonUiState, onStart: (String?) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFFFE7DC), MaterialTheme.colorScheme.background)
                )
            )
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("అక్షర అడ్వెంచర్", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Learn Telugu by speaking",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
        Spacer(Modifier.height(12.dp))
        state.lessons.forEachIndexed { index, lesson ->
            if (index > 0) Spacer(Modifier.height(12.dp))
            val locked = !isLessonUnlocked(state.lessons, state.completedLessons, lesson.id)
            LessonPathCard(
                title = lesson.title,
                subtitle = "${lesson.subtitle} · ${lesson.items.size} activities",
                number = index + 1,
                completed = lesson.id in state.completedLessons,
                locked = locked,
                onClick = if (locked) null else ({ onStart(lesson.id) })
            )
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = { onStart(null) },
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("పాఠం ప్రారంభించండి", style = MaterialTheme.typography.titleMedium)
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
        StatCard(Icons.Filled.School, state.completedLessons.size.toString(), "Lessons", Modifier.weight(1f))
    }
}

@Composable
private fun StatCard(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String, modifier: Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LessonPathCard(
    title: String,
    subtitle: String,
    number: Int,
    completed: Boolean,
    locked: Boolean,
    onClick: (() -> Unit)? = null
) {
    val container = when {
        completed -> MaterialTheme.colorScheme.secondaryContainer
        locked -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val cardModifier = Modifier
        .fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    Card(
        modifier = cardModifier,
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
                if (completed) {
                    Icon(Icons.Filled.Check, contentDescription = "Completed", tint = MaterialTheme.colorScheme.secondary)
                } else if (locked) {
                    Icon(Icons.Filled.Lock, contentDescription = "Locked", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(number.toString(), style = MaterialTheme.typography.titleLarge)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LessonScreen(state: LessonUiState, viewModel: LessonViewModel) {
    val lesson = state.lesson ?: return
    val item = lesson.items.getOrNull(state.itemIndex) ?: return
    val progress = (state.itemIndex + 1).toFloat() / lesson.items.size

    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = viewModel::goHome) {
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
        Spacer(Modifier.height(24.dp))

        when (item.type) {
            ItemType.LISTEN -> ListenExercise(state, item.target, item.options, viewModel)
            ItemType.SPEAK -> SpeakExercise(state, item.target, item.meaning, viewModel)
        }

        state.error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.feedback?.correct == false) {
                OutlinedButton(
                    onClick = viewModel::retry,
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Filled.Replay, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("మళ్లీ")
                }
            }
            Button(
                onClick = viewModel::next,
                enabled = state.feedback != null && !state.isProcessing && !state.isRecording,
                modifier = Modifier.weight(1f).height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("తదుపరి")
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Filled.ArrowForward, contentDescription = null)
            }
        }
    }
}

@Composable
private fun ListenExercise(
    state: LessonUiState,
    target: String,
    options: List<String>,
    viewModel: LessonViewModel
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("వినండి", style = MaterialTheme.typography.headlineMedium)
        Text("Listen and choose the word you hear", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        FilledIconButton(
            onClick = viewModel::playCurrent,
            enabled = !state.isPlaying,
            modifier = Modifier.size(104.dp)
        ) {
            if (state.isPlaying) {
                CircularProgressIndicator(modifier = Modifier.size(34.dp), color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Icon(Icons.Filled.VolumeUp, contentDescription = "Play Telugu word", modifier = Modifier.size(48.dp))
            }
        }
        Spacer(Modifier.height(28.dp))
        Text("ఏమి విన్నారు?", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        options.forEach { option ->
            val selected = state.selectedOption == option
            val correct = state.feedback?.correct == true && option == target
            val wrong = selected && state.feedback?.correct == false
            val colors = when {
                correct -> ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                wrong -> ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                else -> ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(
                onClick = { viewModel.chooseOption(option) },
                enabled = state.feedback?.correct != true,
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
private fun SpeakExercise(
    state: LessonUiState,
    target: String,
    meaning: String,
    viewModel: LessonViewModel
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("చెప్పండి", style = MaterialTheme.typography.headlineMedium)
        Text("Listen, then repeat the phrase", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Text(target, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        Text(meaning, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = viewModel::playCurrent,
            enabled = !state.isPlaying && !state.isRecording && !state.isProcessing
        ) {
            Icon(Icons.Filled.VolumeUp, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (state.isPlaying) "వినిపిస్తోంది…" else "మళ్లీ వినండి")
        }
        Spacer(Modifier.height(24.dp))

        if (state.isProcessing) {
            CircularProgressIndicator(modifier = Modifier.size(72.dp))
            Spacer(Modifier.height(12.dp))
            Text("మీ మాటను లిప్యంతరీకరిస్తోంది…")
        } else {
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
            Text(
                if (state.isRecording) "ఆపడానికి నొక్కండి" else "చెప్పడానికి నొక్కండి",
                style = MaterialTheme.typography.labelLarge
            )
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
                    Text(transcript, style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "ఇచ్చిన సమాధానంతో సమానత: ${(TeluguText.similarity(transcript, target) * 100).toInt()}%",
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
private fun FeedbackCard(feedback: Feedback) {
    Spacer(Modifier.height(16.dp))
    val container = if (feedback.correct) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
    val content = if (feedback.correct) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        modifier = Modifier.fillMaxWidth(),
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
private fun CompleteScreen(state: LessonUiState, onHome: () -> Unit, onNextLesson: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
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
        Text("పాఠం పూర్తయింది!", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("Great work. Keep your streak going!", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatCard(Icons.Filled.Star, "+${state.earnedXp}", "XP earned", Modifier.width(140.dp))
            StatCard(Icons.Filled.Whatshot, state.streak.toString(), "Day streak", Modifier.width(140.dp))
        }
        Spacer(Modifier.height(36.dp))
        Button(
            onClick = onNextLesson,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("తదుపరి పాఠం")
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onHome,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("హోమ్‌కు వెళ్లండి")
        }
    }
}
