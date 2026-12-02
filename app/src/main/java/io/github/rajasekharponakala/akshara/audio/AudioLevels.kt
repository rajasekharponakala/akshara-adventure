package io.github.rajasekharponakala.akshara.audio

import kotlin.math.log10
import kotlin.math.sqrt

object AudioLevels {

    /**
     * Below this loudest-frames level the ASR model stops recognising speech reliably.
     * Measured with the 18 speak phrases plus a -55 dBFS noise floor: 14/18 pass at about
     * -40 dBFS and 6/18 at -44 dBFS (evidence/audio_quality.json).
     */
    const val TOO_QUIET_DBFS = -42.0

    private const val SILENCE_DBFS = -96.0

    fun rmsDbfs(samples: FloatArray, from: Int = 0, to: Int = samples.size): Double {
        if (to <= from) return SILENCE_DBFS
        var sum = 0.0
        for (index in from until to) sum += samples[index].toDouble() * samples[index]
        val rms = sqrt(sum / (to - from))
        return if (rms <= 0.0) SILENCE_DBFS else (20 * log10(rms)).coerceAtLeast(SILENCE_DBFS)
    }

    /**
     * Level of the loudest speech in a recording: the 90th percentile of 50 ms frame RMS.
     * Robust to a single click and to long silences before/after speaking.
     */
    fun loudestFramesDbfs(samples: FloatArray, sampleRate: Int = 16_000): Double {
        val frame = sampleRate / 20
        if (samples.size < frame) return rmsDbfs(samples)
        val levels = (0 until samples.size / frame)
            .map { rmsDbfs(samples, it * frame, (it + 1) * frame) }
            .sorted()
        return levels[((levels.size - 1) * 0.9).toInt()]
    }

    fun isTooQuiet(samples: FloatArray, sampleRate: Int = 16_000): Boolean =
        loudestFramesDbfs(samples, sampleRate) < TOO_QUIET_DBFS

    /** Maps a dBFS level to 0..1 for a meter: -60 dBFS is empty, -10 dBFS is full. */
    fun meterFraction(dbfs: Double): Float = ((dbfs + 60.0) / 50.0).coerceIn(0.0, 1.0).toFloat()
}
