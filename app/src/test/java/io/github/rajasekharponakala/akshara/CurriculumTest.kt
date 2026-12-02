package io.github.rajasekharponakala.akshara

import io.github.rajasekharponakala.akshara.data.Lesson
import io.github.rajasekharponakala.akshara.data.LessonItem
import io.github.rajasekharponakala.akshara.data.ItemType
import io.github.rajasekharponakala.akshara.ui.isLessonUnlocked
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CurriculumTest {

    /**
     * Speaking targets verified end-to-end (Spanda TTS -> Gonthuka ASR -> isCloseMatch),
     * each scoring >= 0.95 so there is margin for real voices. See
     * evidence/controlled_experiment.json and evidence/phrase_validation.json.
     * Isolated words (0.1-0.29 s audio, 4-14 CTC frames) never decode, and length alone
     * is not enough (some 1+ s phrases score < 0.3), so every ASR-graded target must come
     * from this validated set.
     */
    private val validatedSpeakTargets = setOf(
        "నా పేరు రాజా.",
        "నేను తెలుగు నేర్చుకుంటున్నాను.",
        "ధన్యవాదాలు మీరు సమాధానం సేవ్ చేయబడింది.",
        "నేను మీకు సహాయం చేస్తాను.",
        "ఈ రోజు మీకు ఎలా సహాయం చేయగలను?",
        "నాకు తెలుగు అంటే ఇష్టం."
    )

    private val curriculum: JSONObject by lazy {
        val file = listOf("src/main/assets/curriculum.json", "app/src/main/assets/curriculum.json")
            .map(::File)
            .first { it.exists() }
        JSONObject(file.readText())
    }

    private fun items(): List<JSONObject> {
        val lessons = curriculum.getJSONArray("lessons")
        return (0 until lessons.length()).flatMap { lessonIndex ->
            val array = lessons.getJSONObject(lessonIndex).getJSONArray("items")
            (0 until array.length()).map { array.getJSONObject(it) }
        }
    }

    @Test
    fun itemIdsAreUnique() {
        val ids = items().map { it.getString("id") }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun itemTypesAreKnown() {
        items().forEach { assertTrue(it.getString("type") in setOf("listen", "speak")) }
    }

    @Test
    fun speakTargetsArePhraseLengthAndValidated() {
        val speak = items().filter { it.getString("type") == "speak" }
        assertTrue(speak.isNotEmpty())
        speak.forEach { item ->
            val target = item.getString("target")
            assertTrue("Unvalidated speak target: $target", target in validatedSpeakTargets)
            assertTrue("Speak target must be a phrase: $target", target.trim().split(Regex("\\s+")).size >= 3)
        }
    }

    @Test
    fun listenOptionsContainTargetOnceAndAreDistinct() {
        items().filter { it.getString("type") == "listen" }.forEach { item ->
            val array = item.getJSONArray("options")
            val options = (0 until array.length()).map { array.getString(it) }
            assertTrue(options.size >= 2)
            assertEquals(options.size, options.toSet().size)
            assertEquals(1, options.count { it == item.getString("target") })
        }
    }

    @Test
    fun targetsAreTeluguScriptOnly() {
        // Spanda's frontend rejects digits and Latin letters.
        items().forEach { item ->
            val target = item.getString("target")
            assertFalse(target.any { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' })
        }
    }

    @Test
    fun lessonsUnlockInOrder() {
        fun lesson(id: String) = Lesson(id, id, "", listOf(LessonItem("$id-1", ItemType.LISTEN, "అ", "", listOf("అ"))))
        val lessons = listOf(lesson("a"), lesson("b"), lesson("c"))
        assertTrue(isLessonUnlocked(lessons, emptySet(), "a"))
        assertFalse(isLessonUnlocked(lessons, emptySet(), "b"))
        assertTrue(isLessonUnlocked(lessons, setOf("a"), "b"))
        assertFalse(isLessonUnlocked(lessons, setOf("a"), "c"))
        assertFalse(isLessonUnlocked(lessons, setOf("a", "b"), "missing"))
    }
}
