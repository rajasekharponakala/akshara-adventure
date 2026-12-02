package io.github.rajasekharponakala.akshara.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock

class AudioPlayer(private val sampleRate: Int = 16_000) {

    @Volatile
    private var current: AudioTrack? = null

    @Volatile
    private var stopped = false

    /**
     * Blocking playback; call from a background dispatcher.
     *
     * Returns only after the last sample has actually been rendered. The previous
     * implementation slept for the clip length and then flushed the track, which cut off
     * the end of every clip by the device's output latency (50-300 ms, more on Bluetooth).
     */
    fun playBlocking(pcm: FloatArray) {
        stop()
        stopped = false
        val shorts = toPcm16(padForPlayback(pcm, sampleRate))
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
            // Wait until the playback head has rendered every frame, with a generous
            // timeout in case the head position never advances (e.g. audio focus lost).
            val clipMs = shorts.size * 1000L / sampleRate
            val deadline = SystemClock.elapsedRealtime() + clipMs + PLAYBACK_TIMEOUT_SLACK_MS
            while (!stopped && SystemClock.elapsedRealtime() < deadline) {
                if (track.playbackHeadPosition >= shorts.size) break
                Thread.sleep(POLL_MS)
            }
        } finally {
            try {
                track.stop()
            } catch (_: IllegalStateException) {
                // Track may already be stopped.
            }
            track.release()
            if (current === track) current = null
        }
    }

    fun stop() {
        stopped = true
        current?.let { track ->
            try {
                track.pause()
                track.flush()
            } catch (_: IllegalStateException) {
                // Already released by another caller.
            }
        }
    }

    companion object {
        private const val POLL_MS = 15L
        private const val PLAYBACK_TIMEOUT_SLACK_MS = 1_500L

        /** Silence before the clip: devices often swallow the first ~100 ms while the output wakes. */
        const val LEAD_IN_MS = 120
        /** Silence after the clip, so the tail is never cut at the output boundary. */
        const val TAIL_MS = 200
        /** Fade applied to the last samples so a clip never ends with a click. */
        const val FADE_OUT_MS = 15

        /** Adds lead-in and tail silence and a short fade-out. Pure function, unit-tested. */
        fun padForPlayback(pcm: FloatArray, sampleRate: Int): FloatArray {
            val lead = sampleRate * LEAD_IN_MS / 1000
            val tail = sampleRate * TAIL_MS / 1000
            val fade = minOf(pcm.size, sampleRate * FADE_OUT_MS / 1000)
            val out = FloatArray(lead + pcm.size + tail)
            pcm.copyInto(out, lead)
            for (index in 0 until fade) {
                val position = lead + pcm.size - fade + index
                out[position] *= 1f - (index + 1).toFloat() / fade
            }
            return out
        }

        fun toPcm16(pcm: FloatArray): ShortArray = ShortArray(pcm.size) { index ->
            (pcm[index].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort()
        }
    }
}
