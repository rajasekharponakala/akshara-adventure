package io.github.rajasekharponakala.akshara.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.rajasekharponakala.akshara.audio.Sfx
import io.github.rajasekharponakala.akshara.audio.SoundPlayer
import io.github.rajasekharponakala.akshara.data.ItemType
import io.github.rajasekharponakala.akshara.data.Lesson
import io.github.rajasekharponakala.akshara.data.LessonItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every screen with sample state on the JVM (Robolectric native graphics) and
 * saves a PNG per screen under app/src/test/screenshots/.
 *
 *   ./gradlew recordRoborazziDebug   # write/refresh reference images
 *   ./gradlew verifyRoborazziDebug   # fail if a screen changed visually
 *
 * Screens take plain state plus [LessonActions], so no models or ViewModel are loaded.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private class RecordingActions : LessonActions {
        val calls = mutableListOf<String>()
        override fun playCurrent() { calls += "play" }
        override fun startRecording() { calls += "startRecording" }
        override fun stopRecording() { calls += "stopRecording" }
        override fun chooseOption(option: String) { calls += "choose:$option" }
        override fun retry() { calls += "retry" }
        override fun next() { calls += "next" }
        override fun goHome() { calls += "home" }
    }

    private val actions = RecordingActions()

    private val lessons = listOf(
        lesson("vowels-1", "అక్షరాల ప్రారంభం", "First vowels & introductions"),
        lesson("gunintalu-1", "గుణింతల తోట", "Vowel signs & helpful phrases"),
        Lesson(
            id = "family-1",
            title = "కుటుంబం",
            subtitle = "Family",
            items = listOf(
                LessonItem("f1-listen-1", ItemType.LISTEN, "అక్క", "Elder sister", listOf("నాన్న", "అక్క", "తాత")),
                LessonItem("f1-speak-1", ItemType.SPEAK, "నాకు ఒక అక్క ఉంది.", "I have an elder sister.", emptyList()),
                LessonItem("f1-listen-2", ItemType.LISTEN, "నాన్న", "Father", listOf("తాత", "నాన్న", "అక్క")),
                LessonItem("f1-speak-2", ItemType.SPEAK, "మా నాన్న ఇంట్లో ఉన్నారు.", "My father is at home.", emptyList()),
                LessonItem("f1-listen-3", ItemType.LISTEN, "తాత", "Grandfather", listOf("అక్క", "తాత", "నాన్న")),
                LessonItem("f1-speak-3", ItemType.SPEAK, "మా తాతయ్య కథలు చెబుతారు.", "My grandfather tells stories.", emptyList())
            )
        ),
        lesson("food-colours-1", "ఇష్టాలు", "Food & colours"),
        lesson("daily-1", "దినచర్య", "Daily routine"),
        lesson("talk-1", "మాట్లాడుకుందాం", "Everyday conversation")
    )
    private val family = lessons[2]

    private val micGranted = MicPermission(granted = true, permanentlyDenied = false, request = {}, openSettings = {})

    private fun lesson(id: String, title: String, subtitle: String) = Lesson(
        id, title, subtitle,
        List(6) { index ->
            if (index % 2 == 0) {
                LessonItem("$id-l$index", ItemType.LISTEN, "అ", "", listOf("అ", "ఆ", "ఇ"))
            } else {
                LessonItem("$id-s$index", ItemType.SPEAK, "నా పేరు రాజా.", "", emptyList())
            }
        }
    )

    private fun base(completed: Set<String> = emptySet()) = LessonUiState(
        screen = Screen.HOME,
        preparing = false,
        modelsReady = true,
        totalXp = 340,
        streak = 4,
        completedLessons = completed,
        lessons = lessons
    )

    private fun inLesson(itemIndex: Int, lesson: Lesson = family) =
        base(setOf("vowels-1", "gunintalu-1")).copy(screen = Screen.LESSON, lesson = lesson, itemIndex = itemIndex, earnedXp = 30)

    private fun snap(name: String, content: @Composable () -> Unit) {
        compose.setContent {
            AksharaTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun home_firstLaunch() = snap("01_home_first_launch") {
        HomeScreen(base().copy(totalXp = 0, streak = 0), onStart = {}, onPractice = {})
    }

    @Test
    fun home_inProgress() = snap("02_home_in_progress") {
        HomeScreen(base(setOf("vowels-1", "gunintalu-1")), onStart = {}, onPractice = {})
    }

    @Test
    fun home_allComplete() = snap("03_home_all_complete") {
        HomeScreen(base(lessons.map { it.id }.toSet()), onStart = {}, onPractice = {})
    }

    @Test
    fun listen_question() {
        snap("04_listen_question") { LessonScreen(inLesson(0), actions, micGranted) }
        // A new item speaks automatically, and tapping an option reports the choice.
        compose.onNodeWithText("తాత").performClick()
        assertEquals(listOf("play", "choose:తాత"), actions.calls)
    }

    @Test
    fun listen_playing() = snap("05_listen_playing") {
        LessonScreen(inLesson(0).copy(isPlaying = true), actions, micGranted)
    }

    @Test
    fun listen_correct() = snap("06_listen_correct") {
        LessonScreen(
            inLesson(0).copy(
                selectedOption = "అక్క",
                feedback = Feedback(true, "సరైన సమాధానం! \"అక్క\" = Elder sister")
            ),
            actions, micGranted
        )
    }

    @Test
    fun listen_revealedAfterTwoMisses() = snap("07_listen_revealed") {
        LessonScreen(
            inLesson(0).copy(
                selectedOption = "తాత",
                attempts = 2,
                feedback = Feedback(false, "సరైన సమాధానం: \"అక్క\" (Elder sister)")
            ),
            actions, micGranted
        )
    }

    @Test
    fun speak_ready() {
        snap("08_speak_ready") { LessonScreen(inLesson(1), actions, micGranted) }
        compose.onNodeWithContentDescription("Start recording").performClick()
        assertEquals("startRecording", actions.calls.last())
    }

    @Test
    fun speak_recording() = snap("09_speak_recording") {
        LessonScreen(inLesson(1).copy(isRecording = true, recordingSeconds = 3, recordingLevel = 0.62f), actions, micGranted)
    }

    @Test
    fun speak_processing() = snap("10_speak_processing") {
        LessonScreen(inLesson(1).copy(isProcessing = true), actions, micGranted)
    }

    @Test
    fun speak_correct() = snap("11_speak_correct") {
        LessonScreen(
            inLesson(1).copy(
                transcript = "నాకు ఒక అక్క ఉంది",
                feedback = Feedback(true, "బాగుంది! మీరు సరిగ్గా చెప్పారు.")
            ),
            actions, micGranted
        )
    }

    @Test
    fun speak_tryAgain() {
        snap("12_speak_try_again") {
            LessonScreen(
                inLesson(1).copy(
                    transcript = "నాకు అక్క",
                    attempts = 1,
                    feedback = Feedback(false, "కొంచెం భిన్నంగా వినిపించింది. మళ్లీ విని ప్రయత్నించండి.")
                ),
                actions, micGranted
            )
        }
        compose.onNodeWithText("మళ్లీ").performClick()
        compose.onNodeWithText("దాటవేయండి").performClick()
        assertEquals(listOf("retry", "next"), actions.calls.takeLast(2))
    }

    @Test
    fun speak_micPermanentlyDenied() {
        snap("13_speak_mic_denied") {
            LessonScreen(
                inLesson(1),
                actions,
                MicPermission(granted = false, permanentlyDenied = true, request = {}, openSettings = {})
            )
        }
        // Without a microphone the learner must still be able to move on.
        compose.onNodeWithText("దాటవేయండి").performClick()
        assertEquals("next", actions.calls.last())
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun lesson_exitConfirmation() {
        compose.setContent {
            AksharaTheme { Surface { LessonScreen(inLesson(2), actions, micGranted) } }
        }
        compose.onNodeWithContentDescription("Close lesson").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/14_lesson_exit_dialog.png")
    }

    @Test
    fun complete_lesson() = snap("15_complete_lesson") {
        CompleteScreen(
            base(setOf("vowels-1", "gunintalu-1", "family-1")).copy(
                screen = Screen.COMPLETE, lesson = family, earnedXp = 90, firstTryCorrect = 5
            ),
            onHome = {}, onNextLesson = {}, onPractice = {}
        )
    }

    @Test
    fun complete_practice() = snap("16_complete_practice") {
        val practice = buildPracticeSet(lessons, setOf("family-1"))!!
        CompleteScreen(
            base(setOf("vowels-1", "gunintalu-1", "family-1")).copy(
                screen = Screen.COMPLETE, lesson = practice, earnedXp = 80, firstTryCorrect = 6
            ),
            onHome = {}, onNextLesson = {}, onPractice = {}
        )
    }

    @Test
    fun preparing() = snap("17_preparing") { PreparingScreen() }

    @Test
    fun modelError() = snap("18_model_error") {
        MessageScreen(
            title = "మోడల్ సిద్ధం కాలేదు",
            body = "models/asr/model_quantized.onnx: No such file",
            buttonText = "మళ్లీ ప్రయత్నించండి",
            onButton = {}
        )
    }

    @Test
    fun home_soundOff() = snap("19_home_sound_off") {
        HomeScreen(base(setOf("vowels-1")), onStart = {}, onPractice = {}, soundOn = false)
    }

    @Test
    fun navigationButtonsPlayTap() {
        val played = mutableListOf<Sfx>()
        var toggled = false
        compose.setContent {
            AksharaTheme {
                CompositionLocalProvider(LocalSoundPlayer provides SoundPlayer { played += it }) {
                    HomeScreen(base(), onStart = {}, onPractice = {}, onToggleSound = { toggled = true })
                }
            }
        }
        compose.onNodeWithText("పాఠం ప్రారంభించండి").performClick()
        assertEquals(listOf(Sfx.TAP), played)
        compose.onNodeWithContentDescription("Sound effects on").performClick()
        assertEquals(true, toggled)
    }

    @Test
    fun answerOptionsDoNotPlayTap() {
        // Answer options get their correct/wrong sound from the ViewModel, not a tap.
        val played = mutableListOf<Sfx>()
        compose.setContent {
            AksharaTheme {
                CompositionLocalProvider(LocalSoundPlayer provides SoundPlayer { played += it }) {
                    LessonScreen(inLesson(0), actions, micGranted)
                }
            }
        }
        compose.onNodeWithText("తాత").performClick()
        assertEquals(emptyList<Sfx>(), played)
    }
}
