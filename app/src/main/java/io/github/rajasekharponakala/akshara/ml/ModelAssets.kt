package io.github.rajasekharponakala.akshara.ml

import android.content.Context
import android.os.Build
import java.io.File

object ModelAssets {

    private const val MARKER = ".ready"

    private val ASSETS = listOf(
        "asr/model_quantized.onnx",
        "asr/vocab.json",
        "tts/config.json",
        "tts/tokenizer.json",
        "tts/encoder.onnx",
        "tts/decoder.onnx",
        "tts/conditioning.onnx",
        "tts/vocoder_step.onnx"
    )

    /**
     * Copies bundled model assets to internal storage so ONNX Runtime can mmap them.
     *
     * The marker records the APK install/update time, so an app update that ships new
     * assets (for example the merged ASR vocabulary) replaces stale copies instead of
     * silently reusing them. Each file is written to a temp file and renamed, so an
     * interrupted copy never leaves a truncated model that would be treated as valid.
     */
    fun ensureCopied(context: Context) {
        val root = File(context.filesDir, "models")
        val marker = File(root, MARKER)
        val stamp = installStamp(context)
        if (marker.exists() && marker.readText() == stamp && ASSETS.all { File(root, it).length() > 0 }) {
            return
        }

        marker.delete()
        root.mkdirs()
        ASSETS.forEach { path -> copyAsset(context, "models/$path", File(root, path)) }
        marker.writeText(stamp)
    }

    private fun installStamp(context: Context): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return "$versionCode:${info.lastUpdateTime}"
    }

    private fun copyAsset(context: Context, assetPath: String, destination: File) {
        destination.parentFile?.mkdirs()
        val temp = File(destination.parentFile, "${destination.name}.tmp")
        context.assets.open(assetPath).use { input ->
            temp.outputStream().use { output -> input.copyTo(output) }
        }
        if (!temp.renameTo(destination)) {
            destination.delete()
            check(temp.renameTo(destination)) { "Could not install model file $assetPath" }
        }
    }
}
