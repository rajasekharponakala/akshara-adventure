package io.github.rajasekharponakala.akshara

import io.github.rajasekharponakala.akshara.data.TeluguText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeluguTextTest {

    @Test
    fun exactMatchHasFullSimilarity() {
        assertEquals(1.0, TeluguText.similarity("అమ్మ", "అమ్మ"), 0.0)
    }

    @Test
    fun punctuationAndWhitespaceAreIgnored() {
        assertEquals(1.0, TeluguText.similarity("నమస్కారం!", "నమస్కారం"), 0.0)
    }

    @Test
    fun missingVowelSignIsNotTreatedAsExact() {
        assertFalse(TeluguText.isCloseMatch("మ", "మీ"))
    }

    @Test
    fun smallDifferenceIsAccepted() {
        assertTrue(TeluguText.isCloseMatch("నా పేరు రాజా", "నా పేరు రాజా."))
    }

    @Test
    fun unrelatedWordsAreRejected() {
        assertFalse(TeluguText.isCloseMatch("ఆట", "ఇల్లు"))
    }
}
