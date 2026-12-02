package io.github.rajasekharponakala.akshara

import io.github.rajasekharponakala.akshara.audio.AudioLevels
import io.github.rajasekharponakala.akshara.audio.AudioPlayer
import io.github.rajasekharponakala.akshara.ml.TeluguTtsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

class AudioTest {

    private fun tone(seconds: Double, amplitude: Double, sampleRate: Int = 16_000) =
        FloatArray((seconds * sampleRate).toInt()) { (amplitude * sin(2 * PI * 220 * it / sampleRate)).toFloat() }

    @Test
    fun sineLevelIsMeasuredInDbfs() {
        // A sine of peak A has RMS A/sqrt(2): 0.1 peak -> -23 dBFS.
        assertEquals(-23.0, AudioLevels.loudestFramesDbfs(tone(1.0, 0.1)), 0.2)
    }

    @Test
    fun loudestFramesIgnoreSurroundingSilence() {
        val clip = FloatArray(16_000) + tone(0.6, 0.1) + FloatArray(24_000)
        assertEquals(-23.0, AudioLevels.loudestFramesDbfs(clip), 0.5)
        assertFalse(AudioLevels.isTooQuiet(clip))
    }

    @Test
    fun whisperIsTooQuiet() {
        val amplitude = 10.0.pow(-50.0 / 20) * 1.414
        assertTrue(AudioLevels.isTooQuiet(tone(1.0, amplitude)))
        assertTrue(AudioLevels.isTooQuiet(FloatArray(16_000)))
    }

    @Test
    fun meterSpansSixtyToTenDbfs() {
        assertEquals(0f, AudioLevels.meterFraction(-80.0), 0f)
        assertEquals(1f, AudioLevels.meterFraction(0.0), 0f)
        assertEquals(0.5f, AudioLevels.meterFraction(-35.0), 1e-6f)
    }

    @Test
    fun playbackPaddingAddsLeadInTailAndFade() {
        val pcm = FloatArray(1_600) { 0.5f }
        val out = AudioPlayer.padForPlayback(pcm, 16_000)
        val lead = 16_000 * AudioPlayer.LEAD_IN_MS / 1000
        val tail = 16_000 * AudioPlayer.TAIL_MS / 1000
        assertEquals(lead + pcm.size + tail, out.size)
        assertTrue(out.take(lead).all { it == 0f })
        assertTrue(out.takeLast(tail).all { it == 0f })
        assertEquals(0.5f, out[lead], 0f)
        // The clip fades to silence instead of ending on a full-amplitude sample.
        assertEquals(0f, out[lead + pcm.size - 1], 0f)
        assertTrue(abs(out[lead + pcm.size - 2]) < 0.05f)
    }

    @Test
    fun wordsGetASentenceEndSoTheLastVowelIsNotCut() {
        assertEquals("అక్క.", TeluguTtsEngine.withSentenceEnd("అక్క"))
        assertEquals("అక్క.", TeluguTtsEngine.withSentenceEnd("అక్క  "))
        assertEquals("మీ పేరు ఏమిటి?", TeluguTtsEngine.withSentenceEnd("మీ పేరు ఏమిటి?"))
        assertEquals("నా పేరు రాజా.", TeluguTtsEngine.withSentenceEnd("నా పేరు రాజా."))
    }
}
