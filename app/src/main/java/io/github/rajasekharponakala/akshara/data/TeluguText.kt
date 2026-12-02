package io.github.rajasekharponakala.akshara.data

import java.text.Normalizer

object TeluguText {

    fun normalize(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        return buildString {
            normalized.forEach { ch ->
                if (ch in '\u0C00'..'\u0C7F' || ch.isLetterOrDigit()) append(ch)
            }
        }
    }

    fun similarity(first: String, second: String): Double {
        val left = normalize(first)
        val right = normalize(second)
        if (left == right) return 1.0
        if (left.isEmpty() || right.isEmpty()) return 0.0

        var previous = IntArray(right.length + 1) { it }
        var current = IntArray(right.length + 1)
        for (i in left.indices) {
            current[0] = i + 1
            for (j in right.indices) {
                val cost = if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return 1.0 - previous[right.length].toDouble() / maxOf(left.length, right.length)
    }

    /**
     * Folds spellings that sound the same, or that the ASR model writes interchangeably,
     * so a correctly spoken phrase is not marked wrong for an orthographic variant:
     *  - word-initial v/y glides: వుంది ~ ఉంది, వన్నారు's వు ~ ఉ, యేమి ~ ఏమి
     *  - aspirated ~ unaspirated stops (కథలు ~ కతలు, భోజనం ~ బోజనం), a common learner and ASR
     *    merge; voicing (త vs ద) is kept
     *  - ళ ~ ల (మళ్ళీ ~ మళ్లీ)
     *  - stray ASCII digits (the call-centre ASR vocabulary includes 0-9)
     * Vowel length is deliberately NOT folded: కల vs కాల is a distinction being taught.
     * Measured on 18 phrases x 11 recording conditions: never lifts a wrong phrase above
     * 0.63 (threshold 0.80); see evidence/audio_quality.json.
     */
    fun fold(text: String): String {
        val nfc = Normalizer.normalize(text, Normalizer.Form.NFC).filterNot { it in '0'..'9' }
        val words = nfc.split(Regex("\\s+")).map { word ->
            var w = word
            if (w.length >= 2 && w[0] == 'వ' && w[1] in ROUNDED_SIGNS) w = w.substring(1)
            if (w.length >= 2 && w[0] == 'య' && w[1] in FRONT_SIGNS) w = w.substring(1)
            INDEPENDENT_VOWEL[w.firstOrNull()]?.let { w = it + w.substring(1) }
            w
        }
        val folded = buildString {
            words.joinToString(" ").forEach { ch -> append(UNASPIRATED[ch] ?: if (ch == 'ళ') 'ల' else ch) }
        }
        return normalize(folded)
    }

    /** Score used for grading and shown to the learner: similarity after [fold]. */
    fun matchScore(transcript: String, target: String): Double = similarity(fold(transcript), fold(target))

    fun isCloseMatch(transcript: String, target: String): Boolean =
        matchScore(transcript, target) >= MATCH_THRESHOLD

    const val MATCH_THRESHOLD = 0.80

    private const val ROUNDED_SIGNS = "ుూొో"
    private const val FRONT_SIGNS = "ెే"
    private val INDEPENDENT_VOWEL = mapOf('ు' to "ఉ", 'ూ' to "ఊ", 'ొ' to "ఒ", 'ో' to "ఓ", 'ె' to "ఎ", 'ే' to "ఏ")
    private val UNASPIRATED = mapOf(
        'ఖ' to 'క', 'ఘ' to 'గ', 'ఛ' to 'చ', 'ఝ' to 'జ', 'ఠ' to 'ట',
        'ఢ' to 'డ', 'థ' to 'త', 'ధ' to 'ద', 'ఫ' to 'ప', 'భ' to 'బ'
    )
}
