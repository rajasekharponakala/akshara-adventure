package io.github.rajasekharponakala.akshara.ml

import org.json.JSONObject
import java.io.File

class TeluguFrontend(tokenizerFile: File) {

    private val phoneToId: Map<String, Int>

    init {
        val json = JSONObject(tokenizerFile.readText())
        val phones = json.getJSONArray("phones")
        phoneToId = buildMap {
            for (index in 0 until phones.length()) put(phones.getString(index), index)
        }
    }

    fun phonemize(text: String): LongArray {
        validate(text)
        val clean = text.filterNot { it == '\u200C' || it == '\u200D' || it == '\u200B' }
        val output = mutableListOf<Int>()

        fun wordBoundary() {
            if (output.isNotEmpty() && output.last() != id("_")) output.add(id("_"))
        }

        var index = 0
        while (index < clean.length) {
            val char = clean[index]
            when {
                punctuation.containsKey(char) -> {
                    if (output.isNotEmpty() && output.last() == id("_")) output.removeAt(output.lastIndex)
                    output.add(punctuation.getValue(char))
                    index++
                    if (index < clean.length && !clean[index].isWhitespace()) wordBoundary()
                }
                char.isWhitespace() -> {
                    wordBoundary()
                    index++
                }
                vowels.containsKey(char) -> {
                    output.add(id(vowels.getValue(char)))
                    index++
                }
                consonants.containsKey(char) -> {
                    output.add(id(consonants.getValue(char)))
                    var cursor = index + 1
                    val virama = cursor < clean.length && clean[cursor] == '్'
                    if (virama) cursor++
                    if (cursor < clean.length && signs.containsKey(clean[cursor])) {
                        output.add(id(signs.getValue(clean[cursor])))
                        cursor++
                    } else if (!virama) {
                        output.add(id("a"))
                    }
                    if (cursor < clean.length && clean[cursor] == 'ం') {
                        val next = clean.getOrNull(cursor + 1) ?: ' '
                        output.add(id(anusvara(next)))
                        cursor++
                    }
                    index = cursor
                }
                char == 'ం' -> {
                    output.add(id("m"))
                    index++
                }
                char == 'ః' -> {
                    output.add(id("h"))
                    index++
                }
                else -> error("Unsupported Telugu character: $char")
            }
        }
        while (output.isNotEmpty() && output.last() == id("_")) output.removeAt(output.lastIndex)
        return longArrayOf(id("<bos>").toLong()) + output.map { it.toLong() } + id("<eos>").toLong()
    }

    private fun validate(text: String) {
        require(text.isNotBlank()) { "Telugu text is empty" }
        require(text.length <= 500) { "Telugu text is too long" }
        require(text.none { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' }) {
            "Spanda accepts Telugu script only"
        }
        require(text.any { it in '\u0C00'..'\u0C7F' }) { "Telugu script is required" }
    }

    private fun id(phone: String): Int = phoneToId[phone] ?: error("Missing phone: $phone")

    private fun anusvara(next: Char): String = when (next) {
        in "కఖగఘఙ" -> "ng"
        in "చఛజఝఞ" -> "nj"
        in "టఠడఢణతథదధన" -> "n"
        else -> "m"
    }

    private val vowels: Map<Char, String> = mapOf(
        'అ' to "a", 'ఆ' to "aa", 'ఇ' to "i", 'ఈ' to "ii", 'ఉ' to "u", 'ఊ' to "uu",
        'ఎ' to "e", 'ఏ' to "ee", 'ఐ' to "ai", 'ఒ' to "o", 'ఓ' to "oo", 'ఔ' to "au",
        'ఋ' to "rr", 'ౠ' to "rrh"
    )

    private val signs: Map<Char, String> = mapOf(
        'ా' to "aa", 'ి' to "i", 'ీ' to "ii", 'ు' to "u", 'ూ' to "uu",
        'ె' to "e", 'ే' to "ee", 'ై' to "ai", 'ొ' to "o", 'ో' to "oo",
        'ౌ' to "au", 'ృ' to "rx", 'ౄ' to "rrh"
    )

    private val consonants: Map<Char, String> = mapOf(
        'క' to "k", 'ఖ' to "kh", 'గ' to "g", 'ఘ' to "gh", 'ఙ' to "ng",
        'చ' to "c", 'ఛ' to "ch", 'జ' to "j", 'ఝ' to "jh", 'ఞ' to "nj",
        'ట' to "tx", 'ఠ' to "txh", 'డ' to "dx", 'ఢ' to "dxh", 'ణ' to "nx",
        'త' to "t", 'థ' to "th", 'ద' to "d", 'ధ' to "dh", 'న' to "n",
        'ప' to "p", 'ఫ' to "ph", 'బ' to "b", 'భ' to "bh", 'మ' to "m",
        'య' to "y", 'ర' to "r", 'ల' to "l", 'ళ' to "lx", 'వ' to "w",
        'శ' to "sh", 'ష' to "sx", 'స' to "s", 'హ' to "h"
    )
    private val punctuation = mapOf(',' to 4, '.' to 5, '?' to 6, '!' to 7)
}
