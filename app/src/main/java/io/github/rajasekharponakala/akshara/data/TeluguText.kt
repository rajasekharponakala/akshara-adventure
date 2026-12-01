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

    fun isCloseMatch(transcript: String, target: String): Boolean =
        similarity(transcript, target) >= 0.80
}
