package io.github.rajasekharponakala.akshara.ml

import android.content.Context
import java.io.File

object ModelAssets {

    private const val MARKER = ".ready"

    fun ensureCopied(context: Context) {
        val root = File(context.filesDir, "models")
        val marker = File(root, MARKER)
        if (marker.exists()) return

        root.mkdirs()
        val assetRoot = "models"
        copyAsset(context, "$assetRoot/asr/model_quantized.onnx", File(root, "asr/model_quantized.onnx"))
        copyAsset(context, "$assetRoot/asr/vocab.json", File(root, "asr/vocab.json"))
        copyAsset(context, "$assetRoot/tts/config.json", File(root, "tts/config.json"))
        copyAsset(context, "$assetRoot/tts/tokenizer.json", File(root, "tts/tokenizer.json"))
        listOf("encoder", "decoder", "conditioning", "vocoder_step").forEach { name ->
            copyAsset(context, "$assetRoot/tts/$name.onnx", File(root, "tts/$name.onnx"))
        }
        marker.writeText("ok")
    }

    private fun copyAsset(context: Context, assetPath: String, destination: File) {
        if (destination.exists() && destination.length() > 0) return
        destination.parentFile?.mkdirs()
        context.assets.open(assetPath).use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        }
    }
}
