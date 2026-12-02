package io.github.rajasekharponakala.akshara.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.rajasekharponakala.akshara.audio.AudioLevels
import io.github.rajasekharponakala.akshara.audio.AudioPlayer
import io.github.rajasekharponakala.akshara.audio.AudioRecorder
import io.github.rajasekharponakala.akshara.audio.Sfx
import io.github.rajasekharponakala.akshara.audio.SoundEffects
import io.github.rajasekharponakala.akshara.audio.SoundPlayer
import io.github.rajasekharponakala.akshara.data.ItemType
import io.github.rajasekharponakala.akshara.data.Lesson
import io.github.rajasekharponakala.akshara.data.LessonItem
import io.github.rajasekharponakala.akshara.data.LessonRepository
import io.github.rajasekharponakala.akshara.data.ProgressStore
import io.github.rajasekharponakala.akshara.data.TeluguText
import io.github.rajasekharponakala.akshara.ml.ModelAssets
import io.github.rajasekharponakala.akshara.ml.TeluguAsrEngine
import io.github.rajasekharponakala.akshara.ml.TeluguTtsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

enum class Screen { HOME, LESSON, COMPLETE }

data class Feedback(val correct: Boolean, val message: String)

data class LessonUiState(
    val screen: Screen = Screen.HOME,
    val preparing: Boolean = true,
    val modelsReady: Boolean = false,
    val modelError: String? = null,
    val lesson: Lesson? = null,
    val itemIndex: Int = 0,
    val selectedOption: String? = null,
    val transcript: String? = null,
    val feedback: Feedback? = null,
    /** Wrong answers on the current item. */
    val attempts: Int = 0,
    val isPlaying: Boolean = false,
    val isRecording: Boolean = false,
    val recordingSeconds: Int = 0,
    /** Live microphone level, 0..1, while recording. */
    val recordingLevel: Float = 0f,
    val isProcessing: Boolean = false,
    val earnedXp: Int = 0,
    /** Items answered correctly without any wrong attempt in this session. */
    val firstTryCorrect: Int = 0,
    val totalXp: Int = 0,
    val streak: Int = 0,
    val completedLessons: Set<String> = emptySet(),
    val lessons: List<Lesson> = emptyList(),
    val error: String? = null
) {
    val currentItem: LessonItem? get() = lesson?.items?.getOrNull(itemIndex)
    val isPractice: Boolean get() = lesson?.id == PRACTICE_ID
    val allLessonsCompleted: Boolean
        get() = lessons.isNotEmpty() && lessons.all { it.id in completedLessons }
    val canPractice: Boolean get() = completedLessons.any { id -> lessons.any { it.id == id } }

    /** The lesson the home screen's main button continues with. */
    val nextLesson: Lesson?
        get() = lessons.firstOrNull { it.id !in completedLessons }
}

const val PRACTICE_ID = "practice"
const val PRACTICE_SIZE = 8
const val MAX_RECORDING_SECONDS = 12

/** A lesson is unlocked once every lesson before it has been completed. */
fun isLessonUnlocked(lessons: List<Lesson>, completed: Set<String>, lessonId: String): Boolean {
    val index = lessons.indexOfFirst { it.id == lessonId }
    return index >= 0 && lessons.take(index).all { it.id in completed }
}

/**
 * A practice set: a shuffled mix of listen and speak items drawn from completed lessons,
 * with the listen options reshuffled so answers can't be memorized by position.
 */
fun buildPracticeSet(
    lessons: List<Lesson>,
    completed: Set<String>,
    size: Int = PRACTICE_SIZE,
    random: Random = Random.Default
): Lesson? {
    val pool = lessons.filter { it.id in completed }.flatMap { it.items }
    if (pool.isEmpty()) return null
    val listen = pool.filter { it.type == ItemType.LISTEN }.shuffled(random)
    val speak = pool.filter { it.type == ItemType.SPEAK }.shuffled(random)
    // Alternate types so a set is never all-listening or all-speaking when both exist.
    val mixed = buildList {
        val longest = maxOf(listen.size, speak.size)
        for (index in 0 until longest) {
            listen.getOrNull(index)?.let(::add)
            speak.getOrNull(index)?.let(::add)
        }
    }.take(size)
    return Lesson(
        id = PRACTICE_ID,
        title = "అభ్యాసం",
        subtitle = "Practice",
        items = mixed.map { it.copy(options = it.options.shuffled(random)) }
    )
}

/** User actions available on the lesson screens; lets screens render without a ViewModel. */
interface LessonActions {
    fun playCurrent()
    fun startRecording()
    fun stopRecording()
    fun chooseOption(option: String)
    fun retry()
    fun next()
    fun goHome()
}

class LessonViewModel(application: Application) : AndroidViewModel(application), LessonActions {

    private val repository = LessonRepository(application)
    private val progress = ProgressStore(application)
    private val recorder = AudioRecorder(16_000)
    private val player = AudioPlayer(16_000)
    private val sounds = SoundEffects(application).also { it.enabled = progress.soundEffectsEnabled }

    /** UI sounds for buttons; plays nothing while sound effects are switched off. */
    val soundPlayer: SoundPlayer get() = sounds

    private val _soundOn = MutableStateFlow(progress.soundEffectsEnabled)
    val soundOn: StateFlow<Boolean> = _soundOn.asStateFlow()

    fun toggleSound() {
        val on = !_soundOn.value
        progress.soundEffectsEnabled = on
        sounds.enabled = on
        _soundOn.value = on
        if (on) sounds.play(Sfx.TAP)
    }
    private var asr: TeluguAsrEngine? = null
    private var tts: TeluguTtsEngine? = null
    private var recordingTimeout: Job? = null
    private var playJob: Job? = null
    private var recordingStarting = false
    private val awardedItems = mutableSetOf<String>()
    private val lessons: List<Lesson> by lazy { repository.loadLessons() }

    private val _state = MutableStateFlow(
        LessonUiState(
            totalXp = progress.xp,
            streak = progress.currentStreak,
            completedLessons = progress.completedLessons
        )
    )
    val state: StateFlow<LessonUiState> = _state.asStateFlow()

    init {
        loadModels()
    }

    /** (Re)initializes the on-device models. Safe to call again after a failure. */
    fun retryModels() {
        if (_state.value.preparing || _state.value.modelsReady) return
        loadModels()
    }

    private fun loadModels() {
        _state.update { it.copy(preparing = true, modelError = null) }
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    ModelAssets.ensureCopied(getApplication())
                    asr?.close()
                    tts?.close()
                    asr = null
                    tts = null
                    asr = TeluguAsrEngine(
                        repository.modelFile("asr/model_quantized.onnx"),
                        repository.modelFile("asr/vocab.json"),
                        threads = 4
                    )
                    tts = TeluguTtsEngine(repository.modelFile("tts"), threads = 1)
                    lessons
                }
                _state.update { it.copy(preparing = false, modelsReady = true, lessons = loaded) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        preparing = false,
                        modelsReady = false,
                        modelError = error.message ?: "Model initialization failed"
                    )
                }
            }
        }
    }

    /**
     * Starts [lessonId] if it is unlocked, otherwise the first lesson not yet completed
     * (or the first lesson when everything is done).
     */
    fun startLesson(lessonId: String? = null) {
        if (!_state.value.modelsReady || lessons.isEmpty()) return
        val completed = progress.completedLessons
        val lesson = lessonId
            ?.takeIf { isLessonUnlocked(lessons, completed, it) }
            ?.let { id -> lessons.first { it.id == id } }
            ?: lessons.firstOrNull { it.id !in completed }
            ?: lessons.first()
        // Shuffle answer options each run so the answer position can't be memorized.
        begin(lesson.copy(items = lesson.items.map { it.copy(options = it.options.shuffled()) }))
    }

    /** Starts a mixed review of items from completed lessons. */
    fun startPractice() {
        if (!_state.value.modelsReady) return
        val practice = buildPracticeSet(lessons, progress.completedLessons) ?: return
        begin(practice)
    }

    private fun begin(lesson: Lesson) {
        cancelAudio()
        awardedItems.clear()
        _state.update {
            LessonUiState(
                screen = Screen.LESSON,
                preparing = false,
                modelsReady = true,
                lesson = lesson,
                totalXp = progress.xp,
                streak = progress.currentStreak,
                completedLessons = progress.completedLessons,
                lessons = lessons
            )
        }
    }

    override fun playCurrent() {
        val currentState = _state.value
        if (currentState.isPlaying || currentState.isRecording || currentState.isProcessing) return
        val item = currentState.currentItem ?: return
        val engine = tts ?: return
        _state.update { it.copy(isPlaying = true, error = null) }
        playJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val result = engine.synthesize(item.target)
                    // Synthesis is not interruptible; drop the audio if the user left meanwhile.
                    ensureActive()
                    player.playBlocking(result.pcm)
                }
                _state.update { it.copy(isPlaying = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(isPlaying = false, error = "ఆడియో ప్లే కాలేదు. మళ్లీ ప్రయత్నించండి.")
                }
            }
        }
    }

    fun stopPlayback() {
        playJob?.cancel()
        playJob = null
        player.stop()
        _state.update { it.copy(isPlaying = false) }
    }

    override fun startRecording() {
        val currentState = _state.value
        val item = currentState.currentItem ?: return
        if (item.type != ItemType.SPEAK) return
        if (currentState.isRecording || currentState.isProcessing || recordingStarting) return
        // Never record the app's own TTS output.
        if (currentState.isPlaying) stopPlayback()
        recordingStarting = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { recorder.start(maxSeconds = MAX_RECORDING_SECONDS) }
                _state.update {
                    it.copy(isRecording = true, recordingSeconds = 0, transcript = null, feedback = null, error = null)
                }
                recordingTimeout = viewModelScope.launch {
                    val ticks = MAX_RECORDING_SECONDS * 1_000 / LEVEL_TICK_MS
                    repeat(ticks) { tick ->
                        delay(LEVEL_TICK_MS.toLong())
                        val level = AudioLevels.meterFraction(recorder.currentLevelDbfs)
                        _state.update {
                            it.copy(recordingSeconds = (tick + 1) * LEVEL_TICK_MS / 1_000, recordingLevel = level)
                        }
                    }
                    stopRecording()
                }
            } catch (error: Exception) {
                _state.update { it.copy(error = "మైక్ ప్రారంభం కాలేదు. ఇంకో యాప్ మైక్ వాడుతోందేమో చూడండి.") }
            } finally {
                recordingStarting = false
            }
        }
    }

    override fun stopRecording() {
        if (!_state.value.isRecording) return
        val item = _state.value.currentItem ?: return
        recordingTimeout?.cancel()
        _state.update { it.copy(isRecording = false, isProcessing = true, recordingLevel = 0f) }
        viewModelScope.launch {
            try {
                val audio = withContext(Dispatchers.IO) { recorder.stopAndRead() }
                if (audio.size < MIN_RECORDING_SAMPLES) {
                    _state.update {
                        it.copy(
                            isProcessing = false,
                            error = "రికార్డింగ్ చాలా చిన్నది. పూర్తి వాక్యం చెప్పి తర్వాత ఆపండి."
                        )
                    }
                    return@launch
                }
                if (AudioLevels.isTooQuiet(audio)) {
                    // Grading a near-silent clip would show a nonsense transcript as "wrong";
                    // ask the learner to speak up instead, without counting an attempt.
                    _state.update {
                        it.copy(
                            isProcessing = false,
                            error = "చాలా నెమ్మదిగా వినిపించింది. ఫోన్‌ను నోటికి దగ్గరగా పెట్టి కొంచెం గట్టిగా చెప్పండి."
                        )
                    }
                    return@launch
                }
                val engine = asr ?: error("ASR is not ready")
                val transcript = withContext(Dispatchers.IO) { engine.transcribe(audio) }
                evaluateSpeaking(item, transcript)
            } catch (error: Exception) {
                _state.update {
                    it.copy(isProcessing = false, error = "మీ మాటను గుర్తించలేకపోయాం. మళ్లీ ప్రయత్నించండి.")
                }
            }
        }
    }

    private fun evaluateSpeaking(item: LessonItem, transcript: String) {
        val currentState = _state.value
        // The learner may have left or advanced while transcription was running.
        if (currentState.currentItem?.id != item.id) return
        val correct = TeluguText.isCloseMatch(transcript, item.target)
        val message = when {
            correct -> "బాగుంది! మీరు సరిగ్గా చెప్పారు."
            transcript.isBlank() -> "ఏమీ వినిపించలేదు. ఫోన్ దగ్గరగా పట్టుకుని గట్టిగా చెప్పండి."
            else -> "కొంచెం భిన్నంగా వినిపించింది. మళ్లీ విని ప్రయత్నించండి."
        }
        award(item, correct, xp = 20, transcript = transcript, message = message)
    }

    override fun chooseOption(option: String) {
        val currentState = _state.value
        if (currentState.feedback?.correct == true) return
        val item = currentState.currentItem ?: return
        if (item.type != ItemType.LISTEN) return
        val correct = option == item.target
        val message = when {
            correct -> "సరైన సమాధానం! \"${item.target}\" = ${item.meaning}"
            // After repeated misses, reveal the answer instead of leaving the learner stuck.
            currentState.attempts + 1 >= REVEAL_AFTER_ATTEMPTS ->
                "సరైన సమాధానం: \"${item.target}\" (${item.meaning})"
            else -> "సరైన సమాధానం కాదు. మళ్లీ వినండి."
        }
        award(item, correct, xp = 10, selected = option, message = message)
    }

    private fun award(
        item: LessonItem,
        correct: Boolean,
        xp: Int,
        message: String,
        transcript: String? = null,
        selected: String? = null
    ) {
        val currentState = _state.value
        sounds.play(if (correct) Sfx.CORRECT else Sfx.WRONG)
        val firstAward = correct && item.id !in awardedItems
        if (firstAward) {
            awardedItems.add(item.id)
            progress.addXp(xp)
        }
        _state.update {
            it.copy(
                selectedOption = selected ?: it.selectedOption,
                transcript = transcript ?: it.transcript,
                feedback = Feedback(correct, message),
                isProcessing = false,
                attempts = if (correct) it.attempts else it.attempts + 1,
                earnedXp = if (firstAward) it.earnedXp + xp else it.earnedXp,
                firstTryCorrect = if (firstAward && currentState.attempts == 0) {
                    it.firstTryCorrect + 1
                } else {
                    it.firstTryCorrect
                },
                totalXp = progress.xp
            )
        }
    }

    override fun retry() {
        _state.update {
            it.copy(selectedOption = null, transcript = null, feedback = null, error = null)
        }
    }

    override fun next() {
        val currentState = _state.value
        if (currentState.isRecording || currentState.isProcessing) return
        val lesson = currentState.lesson ?: return
        cancelAudio()
        if (currentState.itemIndex < lesson.items.lastIndex) {
            _state.update {
                it.copy(
                    itemIndex = it.itemIndex + 1,
                    selectedOption = null,
                    transcript = null,
                    feedback = null,
                    attempts = 0,
                    error = null
                )
            }
            return
        }
        if (currentState.isPractice) progress.recordActivity() else progress.completeLesson(lesson.id)
        sounds.play(Sfx.COMPLETE)
        _state.update {
            it.copy(
                screen = Screen.COMPLETE,
                totalXp = progress.xp,
                streak = progress.currentStreak,
                completedLessons = progress.completedLessons,
                selectedOption = null,
                transcript = null,
                feedback = null
            )
        }
    }

    private fun cancelAudio() {
        stopPlayback()
        recordingTimeout?.cancel()
        recorder.cancel()
        _state.update { it.copy(isRecording = false) }
    }

    override fun goHome() {
        cancelAudio()
        _state.update {
            LessonUiState(
                screen = Screen.HOME,
                preparing = false,
                modelsReady = it.modelsReady,
                totalXp = progress.xp,
                streak = progress.currentStreak,
                completedLessons = progress.completedLessons,
                lessons = it.lessons
            )
        }
    }

    override fun onCleared() {
        stopPlayback()
        recordingTimeout?.cancel()
        recorder.cancel()
        // Engine close() is synchronized with inference, so it waits for in-flight work.
        asr?.close()
        tts?.close()
        sounds.close()
        super.onCleared()
    }

    private companion object {
        /** 0.3 s at 16 kHz: anything shorter cannot contain a phrase. */
        const val MIN_RECORDING_SAMPLES = 4_800
        const val REVEAL_AFTER_ATTEMPTS = 2
        const val LEVEL_TICK_MS = 100
    }
}
