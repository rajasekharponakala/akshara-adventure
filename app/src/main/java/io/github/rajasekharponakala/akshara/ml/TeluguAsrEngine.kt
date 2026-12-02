package io.github.rajasekharponakala.akshara.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.io.File
import kotlin.math.sqrt

class TeluguAsrEngine(
    private val modelFile: File,
    vocabFile: File,
    threads: Int = 4
) : AutoCloseable {

    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().defaultMobileOptions(threads)
    private val session = env.createSession(modelFile.absolutePath, options)
    private val idToToken: Map<Int, String>
    private val blankId: Int

    init {
        val vocab = JSONObject(vocabFile.readText())
        idToToken = buildMap {
            vocab.keys().forEach { token -> put(vocab.getInt(token), token) }
        }
        blankId = vocab.getInt("<pad>")
    }

    @Synchronized
    fun transcribe(audio: FloatArray): String {
        require(audio.isNotEmpty()) { "Audio is empty" }
        // wav2vec2's feature encoder has a 400-sample receptive field; shorter input makes
        // the convolution stack fail inside ONNX Runtime. Zero-pad so it yields >= 1 frame.
        val padded = if (audio.size >= MIN_SAMPLES) audio else audio.copyOf(MIN_SAMPLES)
        val normalized = normalize(padded)
        val input = floatTensor(env, normalized, 1, normalized.size.toLong())
        try {
            val outputs = session.runAndCopy(mapOf("input_values" to input))
            val logits = outputs.single().floats ?: error("Missing ASR logits")
            val shape = outputs.single().shape
            val frames = shape[1].toInt()
            val classes = shape[2].toInt()
            val ids = IntArray(frames) { frame ->
                var best = 0
                var bestValue = logits[frame * classes]
                for (token in 1 until classes) {
                    val value = logits[frame * classes + token]
                    if (value > bestValue) {
                        bestValue = value
                        best = token
                    }
                }
                best
            }
            return decode(ids)
        } finally {
            input.close()
        }
    }

    private fun normalize(audio: FloatArray): FloatArray {
        var sum = 0.0
        var sumSquares = 0.0
        for (sample in audio) {
            sum += sample
            sumSquares += sample.toDouble() * sample
        }
        val count = audio.size.toDouble()
        val mean = sum / count
        val variance = sumSquares / count - mean * mean
        val denominator = sqrt(variance + 1e-7)
        return FloatArray(audio.size) { index ->
            ((audio[index] - mean) / denominator).toFloat()
        }
    }

    private fun decode(ids: IntArray): String {
        val tokens = mutableListOf<String>()
        var previous = -1
        for (id in ids) {
            if (id != previous && id != blankId) {
                idToToken[id]?.let { tokens.add(it) }
            }
            previous = id
        }
        return tokens.joinToString("")
            .replace("|", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    companion object {
        const val MIN_SAMPLES = 400
    }

    @Synchronized
    override fun close() {
        session.close()
        options.close()
    }
}
