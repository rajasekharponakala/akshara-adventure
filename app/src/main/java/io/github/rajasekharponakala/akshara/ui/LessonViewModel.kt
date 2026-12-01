package io.github.rajasekharponakala.akshara.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.rajasekharponakala.akshara.audio.AudioPlayer
import io.github.rajasekharponakala.akshara.audio.AudioRecorder
import io.github.rajasekharponakala.akshara.data.Lesson
import io.github.rajasekharponakala.akshara.data.LessonRepository
import io.github.rajasekharponakala.akshara.data.ProgressStore
import io.github.rajasekharponakala.akshara.data.TeluguText
import io.github.rajasekharponakala.akshara.ml.ModelAssets
import io.github.rajasekharponakala.akshara.ml.TeluguAsrEngine
import io.github.rajasekharponakala.akshara.ml.TeluguTtsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    val error: String? = null
)

class LessonViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = LessonRepository(application)
    private val progress = ProgressStore(application)
    private val recorder = AudioRecorder(16_000)
    private val player = AudioPlayer(16_000)
    private var asr: TeluguAsrEngine? = null
    private var tts: TeluguTtsEngine? = null
    private var recordingTimeout: Job? = null
    private val awardedItems = mutableSetOf<String>()

    private val _state = MutableStateFlow(
        LessonUiState(
            totalXp = progress.xp,
            streak = progress.streak,
            completedLessons = progress.completedLessons
        )
    )
    val state: StateFlow<LessonUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ModelAssets.ensureCopied(getApplication())
                    asr = TeluguAsrEngine(
                        repository.modelFile("asr/model_quantized.onnx"),
                        repository.modelFile("asr/vocab.json"),
                        threads = 4
                    )
                    tts = TeluguTtsEngine(repository.modelFile("tts"), threads = 1)
                }
                _state.update { it.copy(preparing = false, modelsReady = true) }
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

    fun startLesson() {
        if (!_state.value.modelsReady) return
        val completed = progress.completedLessons
        val lessons = repository.loadLessons()
        val lesson = lessons.firstOrNull { it.id !in completed } ?: lessons.first()
        awardedItems.clear()
        _state.update {
            LessonUiState(
                screen = Screen.LESSON,
                preparing = false,
                modelsReady = true,
                lesson = lesson,
                totalXp = progress.xp,
                streak = progress.streak,
                completedLessons = completed
            )
        }
    }

    fun playCurrent() {
        val currentState = _state.value
        val item = currentState.lesson?.items?.getOrNull(currentState.itemIndex) ?: return
        val engine = tts ?: return
        viewModelScope.launch {
            _state.update { it.copy(isPlaying = true, error = null) }
            try {
                withContext(Dispatchers.IO) {
                    val result = engine.synthesize(item.target)
                    player.playBlocking(result.pcm)
                }
                _state.update { it.copy(isPlaying = false) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isPlaying = false, error = error.message ?: "Speech playback failed")
                }
            }
        }
    }

    fun stopPlayback() {
        player.stop()
        _state.update { it.copy(isPlaying = false) }
    }

    fun startRecording() {
        val currentState = _state.value
        val item = currentState.lesson?.items?.getOrNull(currentState.itemIndex) ?: return
        if (item.type != io.github.rajasekharponakala.akshara.data.ItemType.SPEAK) return
        if (currentState.isRecording || currentState.isProcessing) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { recorder.start(maxSeconds = 12) }
                _state.update { it.copy(isRecording = true, transcript = null, feedback = null, error = null) }
                recordingTimeout = viewModelScope.launch {
                    delay(12_000)
                    stopRecording()
                }
            } catch (error: Exception) {
                _state.update { it.copy(error = error.message ?: "Microphone failed") }
            }
        }
    }

    fun stopRecording() {
        if (!_state.value.isRecording) return
        recordingTimeout?.cancel()
        _state.update { it.copy(isRecording = false, isProcessing = true) }
        viewModelScope.launch {
            try {
                val audio = withContext(Dispatchers.IO) { recorder.stopAndRead() }
                val engine = asr ?: error("ASR is not ready")
                val transcript = withContext(Dispatchers.IO) { engine.transcribe(audio) }
                evaluateSpeaking(transcript)
            } catch (error: Exception) {
                _state.update {
                    it.copy(isProcessing = false, error = error.message ?: "Transcription failed")
                }
            }
        }
    }

    private fun evaluateSpeaking(transcript: String) {
        val currentState = _state.value
        val item = currentState.lesson?.items?.getOrNull(currentState.itemIndex) ?: return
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
        val item = currentState.lesson?.items?.getOrNull(currentState.itemIndex) ?: return
        if (item.type != io.github.rajasekharponakala.akshara.data.ItemType.LISTEN) return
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
        val lesson = currentState.lesson ?: return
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

    fun goHome() {
        stopPlayback()
        recorder.cancel()
        recordingTimeout?.cancel()
        _state.update {
            LessonUiState(
                screen = Screen.HOME,
                preparing = false,
                modelsReady = it.modelsReady,
                totalXp = progress.xp,
                streak = progress.streak,
                completedLessons = progress.completedLessons
            )
        }
    }

    override fun onCleared() {
        stopPlayback()
        recorder.cancel()
        asr?.close()
        tts?.close()
        super.onCleared()
    }
}
