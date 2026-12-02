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

    @Test
    fun initialVowelGlidesAreFolded() {
        // ASR writes the spoken v-glide: ఉంది is transcribed వుంది, ఉన్నారు as వన్నారు/వున్నారు.
        assertEquals(1.0, TeluguText.matchScore("నాకు ఒక అక్క వుంది", "నాకు ఒక అక్క ఉంది."), 0.0)
        assertEquals(1.0, TeluguText.matchScore("యేమిటి", "ఏమిటి"), 0.0)
    }

    @Test
    fun aspirationAndLlaVariantsAreFolded() {
        assertEquals(1.0, TeluguText.matchScore("కతలు", "కథలు"), 0.0)
        assertEquals(1.0, TeluguText.matchScore("బోజనం", "భోజనం"), 0.0)
        // Voicing is a real distinction and is not folded.
        assertTrue(TeluguText.matchScore("తాత", "దాద") < 0.8)
        assertEquals(1.0, TeluguText.matchScore("మళ్లీ", "మళ్ళీ"), 0.0)
    }

    @Test
    fun strayDigitsAreIgnored() {
        assertEquals(1.0, TeluguText.matchScore("నేను ఉదయం ఆ6రు", "నేను ఉదయం ఆరు"), 0.0)
    }

    @Test
    fun vowelLengthIsStillTaught() {
        assertFalse(TeluguText.isCloseMatch("కల", "కాల"))
        assertFalse(TeluguText.isCloseMatch("కిల", "కల"))
    }

    @Test
    fun foldingDoesNotRescueDifferentPhrases() {
        assertFalse(TeluguText.isCloseMatch("నాకు తెలుగు అంటే ఇష్టం", "నాకు పసుపు రంగు ఇష్టం."))
        assertFalse(TeluguText.isCloseMatch("మా నాన్న ఇంట్లో ఉన్నారు", "మా తాతయ్య కథలు చెబుతారు."))
    }
}
