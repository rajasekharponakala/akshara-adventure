package io.github.rajasekharponakala.akshara.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

class AudioPlayer(private val sampleRate: Int = 16_000) {

    @Volatile
    private var current: AudioTrack? = null

    /** Blocking playback; call from a background dispatcher. */
    fun playBlocking(pcm: FloatArray) {
        stop()
        val shorts = ShortArray(pcm.size) { index ->
            (pcm[index].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(shorts.size * 2)
            .build()

        current = track
        try {
            track.write(shorts, 0, shorts.size)
            track.play()
            val durationMs = (pcm.size * 1000L) / sampleRate
            Thread.sleep(durationMs + 50)
        } finally {
            try {
                track.pause()
                track.flush()
            } catch (_: IllegalStateException) {
                // Track may already be stopped.
            }
            track.release()
            current = null
        }
    }

    fun stop() {
        current?.let { track ->
            try {
                track.pause()
                track.flush()
            } catch (_: IllegalStateException) {
                // Already released by another caller.
            } finally {
                track.release()
                current = null
            }
        }
    }
}
