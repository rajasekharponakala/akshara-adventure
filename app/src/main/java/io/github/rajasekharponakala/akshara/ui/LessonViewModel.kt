package io.github.rajasekharponakala.akshara.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.rajasekharponakala.akshara.audio.AudioPlayer
import io.github.rajasekharponakala.akshara.audio.AudioRecorder
import io.github.rajasekharponakala.akshara.data.ItemType
import io.github.rajasekharponakala.akshara.data.Lesson
import io.github.rajasekharponakala.akshara.data.LessonItem
import io.github.rajasekharponakala.akshara.data.LessonRepository
import io.github.rajasekharponakala.akshara.data.ProgressStore
import io.github.rajasekharponakala.akshara.data.TeluguText
import io.github.rajasekharponakala.akshara.ml.ModelAssets
import io.github.rajasekharponakala.akshara.ml.TeluguAsrEngine
import io.github.rajasekharponakala.akshara.ml.TeluguTtsEngine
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
    val isPlaying: Boolean = false,
    val isRecording: Boolean = false,
    val isProcessing: Boolean = false,
    val earnedXp: Int = 0,
    val totalXp: Int = 0,
    val streak: Int = 0,
    val completedLessons: Set<String> = emptySet(),
    val lessons: List<Lesson> = emptyList(),
    val error: String? = null
)

/** A lesson is unlocked once every lesson before it has been completed. */
fun isLessonUnlocked(lessons: List<Lesson>, completed: Set<String>, lessonId: String): Boolean {
    val index = lessons.indexOfFirst { it.id == lessonId }
    return index >= 0 && lessons.take(index).all { it.id in completed }
}

class LessonViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = LessonRepository(application)
    private val progress = ProgressStore(application)
    private val recorder = AudioRecorder(16_000)
    private val player = AudioPlayer(16_000)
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
            streak = progress.streak,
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
        cancelAudio()
        awardedItems.clear()
        _state.update {
            LessonUiState(
                screen = Screen.LESSON,
                preparing = false,
                modelsReady = true,
                lesson = lesson,
                totalXp = progress.xp,
                streak = progress.streak,
                completedLessons = completed,
                lessons = lessons
            )
        }
    }

    private fun currentItem(): LessonItem? {
        val currentState = _state.value
        return currentState.lesson?.items?.getOrNull(currentState.itemIndex)
    }

    fun playCurrent() {
        val currentState = _state.value
        if (currentState.isPlaying || currentState.isRecording || currentState.isProcessing) return
        val item = currentItem() ?: return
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
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(isPlaying = false, error = error.message ?: "Speech playback failed")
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

    fun startRecording() {
        val currentState = _state.value
        val item = currentItem() ?: return
        if (item.type != ItemType.SPEAK) return
        if (currentState.isRecording || currentState.isProcessing || recordingStarting) return
        // Never record the app's own TTS output.
        if (currentState.isPlaying) stopPlayback()
        recordingStarting = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { recorder.start(maxSeconds = MAX_RECORDING_SECONDS) }
                _state.update { it.copy(isRecording = true, transcript = null, feedback = null, error = null) }
                recordingTimeout = viewModelScope.launch {
                    delay(MAX_RECORDING_SECONDS * 1_000L)
                    stopRecording()
                }
            } catch (error: Exception) {
                _state.update { it.copy(error = error.message ?: "Microphone failed") }
            } finally {
                recordingStarting = false
            }
        }
    }

    fun stopRecording() {
        if (!_state.value.isRecording) return
        val item = currentItem() ?: return
        recordingTimeout?.cancel()
        _state.update { it.copy(isRecording = false, isProcessing = true) }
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
                val engine = asr ?: error("ASR is not ready")
                val transcript = withContext(Dispatchers.IO) { engine.transcribe(audio) }
                evaluateSpeaking(item, transcript)
            } catch (error: Exception) {
                _state.update {
                    it.copy(isProcessing = false, error = error.message ?: "Transcription failed")
                }
            }
        }
    }

    private fun evaluateSpeaking(item: LessonItem, transcript: String) {
        val currentState = _state.value
        // The learner may have left or advanced while transcription was running.
        if (currentItem()?.id != item.id) return
        val correct = TeluguText.isCloseMatch(transcript, item.target)
        val message = if (correct) {
            "బాగుంది! మీరు సరిగ్గా చెప్పారు."
        } else {
            "కొంచెం భిన్నంగా వినిపించింది. మళ్లీ ప్రయత్నించండి."
        }
        val newXp = if (correct && item.id !in awardedItems) {
            awardedItems.add(item.id)
            progress.addXp(20)
            currentState.earnedXp + 20
        } else {
            currentState.earnedXp
        }
        _state.update {
            it.copy(
                transcript = transcript,
                feedback = Feedback(correct, message),
                isProcessing = false,
                earnedXp = newXp,
                totalXp = progress.xp
            )
        }
    }

    fun chooseOption(option: String) {
        val currentState = _state.value
        if (currentState.feedback?.correct == true) return
        val item = currentItem() ?: return
        if (item.type != ItemType.LISTEN) return
        val correct = option == item.target
        val newXp = if (correct && item.id !in awardedItems) {
            awardedItems.add(item.id)
            progress.addXp(10)
            currentState.earnedXp + 10
        } else {
            currentState.earnedXp
        }
        _state.update {
            it.copy(
                selectedOption = option,
                feedback = Feedback(
                    correct,
                    if (correct) "సరైన సమాధానం! బాగుంది." else "సరైన సమాధానం కాదు. మళ్లీ వినండి."
                ),
                earnedXp = newXp,
                totalXp = progress.xp
            )
        }
    }

    fun retry() {
        _state.update {
            it.copy(selectedOption = null, transcript = null, feedback = null, error = null)
        }
    }

    fun next() {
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
                    error = null
                )
            }
            return
        }
        progress.completeLesson(lesson.id)
        _state.update {
            it.copy(
                screen = Screen.COMPLETE,
                totalXp = progress.xp,
                streak = progress.streak,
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
    }

    fun goHome() {
        cancelAudio()
        _state.update {
            LessonUiState(
                screen = Screen.HOME,
                preparing = false,
                modelsReady = it.modelsReady,
                totalXp = progress.xp,
                streak = progress.streak,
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
        super.onCleared()
    }

    private companion object {
        const val MAX_RECORDING_SECONDS = 12
        /** 0.3 s at 16 kHz: anything shorter cannot contain a phrase. */
        const val MIN_RECORDING_SAMPLES = 4_800
    }
}
