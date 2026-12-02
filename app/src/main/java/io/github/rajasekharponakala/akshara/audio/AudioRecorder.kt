package io.github.rajasekharponakala.akshara.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.concurrent.thread

@SuppressLint("MissingPermission")
class AudioRecorder(private val sampleRate: Int = 16_000) {

    @Volatile
    private var recording = false
    private var worker: Thread? = null
    private var samples = ShortArray(0)

    /** Level of the most recent buffer in dBFS, for a live meter. */
    @Volatile
    var currentLevelDbfs: Double = -96.0
        private set

    fun start(maxSeconds: Int = 12) {
        check(!recording) { "Recorder is already running" }
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuffer
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("Could not initialize microphone")
        }

        val maxSamples = sampleRate * maxSeconds
        val buffer = ShortArray(minBuffer / 2)
        val captured = ShortArray(maxSamples)
        var count = 0
        currentLevelDbfs = -96.0
        recording = true
        record.startRecording()

        worker = thread(name = "telugu-recorder") {
            try {
                while (recording && count < captured.size) {
                    val read = record.read(buffer, 0, minOf(buffer.size, captured.size - count))
                    if (read <= 0) break
                    buffer.copyInto(captured, count, 0, read)
                    count += read
                    var sum = 0.0
                    for (index in 0 until read) sum += buffer[index].toDouble() * buffer[index]
                    val rms = kotlin.math.sqrt(sum / read) / 32768.0
                    currentLevelDbfs = if (rms > 0) 20 * kotlin.math.log10(rms) else -96.0
                }
            } finally {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
                record.release()
                samples = captured.copyOf(count)
            }
        }
    }

    fun stopAndRead(): FloatArray {
        recording = false
        worker?.join()
        worker = null
        return FloatArray(samples.size) { samples[it] / 32768.0f }
    }

    fun cancel() {
        recording = false
        worker?.join()
        worker = null
        samples = ShortArray(0)
    }
}
