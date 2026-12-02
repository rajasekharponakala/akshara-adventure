package io.github.rajasekharponakala.akshara.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.io.File
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

class TeluguTtsEngine(
    private val modelDir: File,
    threads: Int = 1
) : AutoCloseable {

    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().defaultMobileOptions(threads)
    private val sessions = listOf("encoder", "decoder", "conditioning", "vocoder_step").associateWith { name ->
        env.createSession(File(modelDir, "$name.onnx").absolutePath, options)
    }
    private val config = JSONObject(File(modelDir, "config.json").readText())
    private val frontend = TeluguFrontend(File(modelDir, "tokenizer.json"))

    private val width = config.getJSONObject("architecture").getInt("width")
    private val featureDim = config.getJSONObject("architecture").getInt("feature_dim")
    private val decoderLayers = config.getJSONObject("architecture").getInt("decoder_layers")
    private val kvHeads = config.getJSONObject("architecture").getInt("kv_heads")
    private val heads = config.getJSONObject("architecture").getInt("heads")
    private val maxTokenFrames = config.getJSONObject("architecture").getInt("max_token_frames")
    private val maxUtteranceFrames = config.getJSONObject("architecture").getInt("max_utterance_frames")
    private val pauseFloor = config.optInt("pause_floor", 5)
    private val sampleRate = config.getInt("sample_rate")

    data class SynthesisResult(val pcm: FloatArray, val sampleRate: Int)

    @Synchronized
    fun synthesize(text: String): SynthesisResult {
        val tokens = frontend.phonemize(withSentenceEnd(text))
        val encoderOutputs = run(sessions.getValue("encoder")) { inputs ->
            inputs["tokens"] = longTensor(env, tokens, 1, tokens.size.toLong())
            inputs["voice"] = longTensor(env, longArrayOf(0), 1)
            inputs["lengths"] = longTensor(env, longArrayOf(tokens.size.toLong()), 1)
        }
        val encoded = encoderOutputs[0].floats ?: error("Missing encoded tokens")
        val logDurations = encoderOutputs[1].floats ?: error("Missing durations")
        val durations = resolveDurations(logDurations, tokens)
        val frames = durations.sum()
        check(frames in 1..maxUtteranceFrames) { "Text is too long for one utterance" }

        val expanded = expandTokens(encoded, durations)
        val features = decodeFrames(expanded, frames)
        val pcm = FloatArray(frames * 160)
        val states = linkedMapOf(
            "memory" to FloatArray(256),
            "gru1" to FloatArray(160),
            "gru2" to FloatArray(128),
            "gru3" to FloatArray(128),
            "frame_state" to FloatArray(164)
        )
        var deEmphasisState = 0.0f

        for (frame in 0 until frames) {
            val context = FloatArray(3 * featureDim)
            val contextIndices = intArrayOf(max(0, frame - 1), frame, min(frames - 1, frame + 1))
            for (contextIndex in contextIndices.indices) {
                features.copyInto(
                    context,
                    contextIndex * featureDim,
                    contextIndices[contextIndex] * featureDim,
                    (contextIndices[contextIndex] + 1) * featureDim
                )
            }
            val periods = LongArray(3) { contextIndex ->
                val logPitch = context[contextIndex * featureDim + 18].coerceIn(-10.0f, 10.0f)
                val period = 256.0 / 2.0.pow(logPitch + 1.5)
                period.roundToInt().coerceIn(32, 255).toLong()
            }

            val conditioningOutputs = run(sessions.getValue("conditioning")) { inputs ->
                inputs["features"] = floatTensor(env, context, 1, 3, featureDim.toLong())
                inputs["periods"] = longTensor(env, periods, 1, 3)
            }
            val conditioning = conditioningOutputs.single().floats ?: error("Missing conditioning")
            check(conditioning.size >= 320) { "Unexpected conditioning size" }

            for (subFrame in 0 until 4) {
                val slice = conditioning.copyOfRange(subFrame * 80, (subFrame + 1) * 80)
                val vocoderInputs = linkedMapOf<String, OnnxTensor>()
                try {
                    vocoderInputs["conditioning"] = floatTensor(env, slice, 1, 80)
                    vocoderInputs["period"] = longTensor(env, longArrayOf(periods[1]), 1)
                    states.forEach { (name, values) ->
                        vocoderInputs[name] = floatTensor(env, values, 1, values.size.toLong())
                    }
                    val outputs = sessions.getValue("vocoder_step").runAndCopy(vocoderInputs)
                    val excitation = outputs[0].floats ?: error("Missing excitation")
                    for (sample in excitation.indices) {
                        val outputIndex = frame * 160 + subFrame * 40 + sample
                        if (outputIndex < pcm.size) pcm[outputIndex] = excitation[sample]
                    }
                    states.keys.toList().forEachIndexed { index, name ->
                        states[name] = outputs[index + 1].floats ?: error("Missing vocoder state")
                    }
                } finally {
                    vocoderInputs.values.forEach { it.close() }
                }
            }

            for (sampleIndex in frame * 160 until (frame + 1) * 160) {
                deEmphasisState = pcm[sampleIndex] + 0.85f * deEmphasisState
                pcm[sampleIndex] = deEmphasisState
            }
        }

        val peak = pcm.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0f
        if (peak > 0.95f) {
            val scale = 0.95f / peak
            for (index in pcm.indices) pcm[index] *= scale
        }
        return SynthesisResult(pcm, sampleRate)
    }

    private fun resolveDurations(logDurations: FloatArray, tokens: LongArray): IntArray {
        val maximumLog = ln(1.0 + maxTokenFrames)
        return IntArray(tokens.size) { index ->
            val token = tokens[index].toInt()
            var frames = 0
            if (token !in 0..2) {
                val raw = logDurations[index].coerceIn(0.0f, maximumLog.toFloat())
                frames = (exp(raw.toDouble()) - 1.0).roundToInt().coerceIn(0, maxTokenFrames)
                if (token in 3..7) frames = max(frames, pauseFloor)
                if (token >= 8) frames = max(frames, 1)
            }
            frames
        }
    }

    private fun expandTokens(encoded: FloatArray, durations: IntArray): FloatArray {
        val total = durations.sum()
        val expanded = FloatArray(total * (width + 4))
        var outputFrame = 0
        for (tokenIndex in durations.indices) {
            val duration = durations[tokenIndex]
            for (offset in 0 until duration) {
                encoded.copyInto(
                    expanded,
                    outputFrame * (width + 4),
                    tokenIndex * width,
                    (tokenIndex + 1) * width
                )
                val fraction = (offset + 0.5f) / duration
                val featureOffset = outputFrame * (width + 4) + width
                expanded[featureOffset] = 2.0f * fraction - 1.0f
                expanded[featureOffset + 1] = sin(Math.PI.toFloat() * fraction)
                expanded[featureOffset + 2] = cos(Math.PI.toFloat() * fraction)
                expanded[featureOffset + 3] = ln(1.0f + duration) / ln(1.0f + maxTokenFrames)
                outputFrame++
            }
        }
        return expanded
    }

    private fun decodeFrames(expanded: FloatArray, frames: Int): FloatArray {
        val features = FloatArray(frames * featureDim)
        val headDim = width / heads
        val caches = LinkedHashMap<String, Pair<FloatArray, Int>>()
        for (layer in 0 until decoderLayers) {
            caches["key$layer"] = Pair(FloatArray(0), 0)
            caches["value$layer"] = Pair(FloatArray(0), 0)
        }

        var position = 0
        while (position < frames) {
            val size = min(16, frames - position)
            val chunk = expanded.copyOfRange(
                position * (width + 4),
                (position + size) * (width + 4)
            )
            val inputs = linkedMapOf<String, OnnxTensor>()
            try {
                inputs["expanded"] = floatTensor(env, chunk, 1, size.toLong(), (width + 4).toLong())
                inputs["position"] = longTensor(env, longArrayOf(position.toLong()))
                caches.forEach { (name, cache) ->
                    inputs[name] = floatTensor(env, cache.first, 1, kvHeads.toLong(), cache.second.toLong(), headDim.toLong())
                }
                val outputs = sessions.getValue("decoder").runAndCopy(inputs)
                val frameFeatures = outputs[0].floats ?: error("Missing frame features")
                frameFeatures.copyInto(features, position * featureDim)
                for (layer in 0 until decoderLayers) {
                    val key = outputs[1 + layer * 2].floats ?: error("Missing key cache")
                    val value = outputs[2 + layer * 2].floats ?: error("Missing value cache")
                    val history = (key.size / (kvHeads * headDim)).coerceAtLeast(1)
                    caches["key$layer"] = Pair(key, history)
                    caches["value$layer"] = Pair(value, history)
                }
            } finally {
                inputs.values.forEach { it.close() }
            }
            position += size
        }
        return features
    }

    private fun run(
        session: OrtSession,
        populate: (MutableMap<String, OnnxTensor>) -> Unit
    ): List<TensorData> {
        val inputs = linkedMapOf<String, OnnxTensor>()
        try {
            populate(inputs)
            return session.runAndCopy(inputs)
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    companion object {
        /**
         * Spanda treats unpunctuated text as unfinished: for an isolated word the final vowel
         * is cut short and the audio ends at full volume (e.g. అక్క: last vowel 5 frames,
         * last 10 ms frame at 100% of peak). With a full stop the vowel is completed and the
         * utterance decays to silence (9 frames, last frame ~1% of peak).
         */
        fun withSentenceEnd(text: String): String {
            val trimmed = text.trimEnd()
            return if (trimmed.isEmpty() || trimmed.last() in ".?!,") trimmed else "$trimmed."
        }
    }

    @Synchronized
    override fun close() {
        sessions.values.forEach { it.close() }
        options.close()
    }
}
