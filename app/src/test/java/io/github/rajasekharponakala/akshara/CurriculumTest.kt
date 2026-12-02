package io.github.rajasekharponakala.akshara

import io.github.rajasekharponakala.akshara.data.Lesson
import io.github.rajasekharponakala.akshara.data.TeluguText
import io.github.rajasekharponakala.akshara.data.LessonItem
import io.github.rajasekharponakala.akshara.data.ItemType
import io.github.rajasekharponakala.akshara.ui.PRACTICE_ID
import io.github.rajasekharponakala.akshara.ui.buildPracticeSet
import io.github.rajasekharponakala.akshara.ui.isLessonUnlocked
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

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
        "నాకు తెలుగు అంటే ఇష్టం.",
        // Practice sets added later; see evidence/phrase_validation.json.
        "నాకు ఒక అక్క ఉంది.",
        "మా నాన్న ఇంట్లో ఉన్నారు.",
        "మా తాతయ్య కథలు చెబుతారు.",
        "నాకు మామిడి పండు ఇష్టం.",
        "ఉదయం నేను పాలు తాగుతాను.",
        "నాకు పసుపు రంగు ఇష్టం.",
        "నేను బడికి వెళ్తున్నాను.",
        "నేను ఇప్పుడు పని చేస్తున్నాను.",
        "రాత్రి నేను పుస్తకం చదువుతాను.",
        "ఈ పువ్వు ఎరుపు రంగులో ఉంది.",
        "నాకు రెండు పుస్తకాలు కావాలి.",
        "దయచేసి నెమ్మదిగా మాట్లాడండి."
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

    @Test
    fun everyLessonHasBothExerciseTypes() {
        val lessons = curriculum.getJSONArray("lessons")
        assertTrue(lessons.length() >= 6)
        for (index in 0 until lessons.length()) {
            val items = lessons.getJSONObject(index).getJSONArray("items")
            val types = (0 until items.length()).map { items.getJSONObject(it).getString("type") }.toSet()
            assertEquals(setOf("listen", "speak"), types)
        }
    }

    @Test
    fun practiceSetDrawsOnlyFromCompletedLessonsAndMixesTypes() {
        fun item(id: String, type: ItemType) =
            LessonItem(id, type, "అ", "", if (type == ItemType.LISTEN) listOf("అ", "ఆ", "ఇ") else emptyList())
        val lessons = listOf(
            Lesson("a", "a", "", (1..4).flatMap { listOf(item("a-l$it", ItemType.LISTEN), item("a-s$it", ItemType.SPEAK)) }),
            Lesson("b", "b", "", listOf(item("b-l1", ItemType.LISTEN), item("b-s1", ItemType.SPEAK)))
        )
        assertEquals(null, buildPracticeSet(lessons, emptySet()))

        val practice = buildPracticeSet(lessons, setOf("a"), size = 6, random = Random(7))!!
        assertEquals(PRACTICE_ID, practice.id)
        assertEquals(6, practice.items.size)
        assertTrue(practice.items.all { it.id.startsWith("a-") })
        assertEquals(practice.items.size, practice.items.map { it.id }.toSet().size)
        assertEquals(3, practice.items.count { it.type == ItemType.SPEAK })
        practice.items.filter { it.type == ItemType.LISTEN }.forEach {
            assertEquals(setOf("అ", "ఆ", "ఇ"), it.options.toSet())
        }
    }

    @Test
    fun speakTargetsStayDistinguishableAfterFolding() {
        // A learner saying one phrase must never pass as another.
        val targets = items().filter { it.getString("type") == "speak" }.map { it.getString("target") }
        for (a in targets) for (b in targets) if (a != b) {
            assertTrue("$a ~ $b", TeluguText.matchScore(a, b) < 0.65)
        }
    }
}
