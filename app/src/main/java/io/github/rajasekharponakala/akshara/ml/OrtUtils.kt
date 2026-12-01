package io.github.rajasekharponakala.akshara.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.LongBuffer

data class TensorData(
    val shape: LongArray,
    val floats: FloatArray? = null,
    val longs: LongArray? = null
)

fun floatTensor(
    env: OrtEnvironment,
    values: FloatArray,
    vararg shape: Long
): OnnxTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape)

fun longTensor(
    env: OrtEnvironment,
    values: LongArray,
    vararg shape: Long
): OnnxTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(values), shape)

fun OrtSession.runAndCopy(inputs: Map<String, OnnxTensor>): List<TensorData> {
    val result = run(inputs)
    try {
        return List(result.size()) { index ->
            val tensor = result.get(index) as OnnxTensor
            val shape = tensor.info.shape.copyOf()
            when (tensor.info.type) {
                ai.onnxruntime.OnnxJavaType.FLOAT -> {
                    val buffer = tensor.floatBuffer.duplicate()
                    val data = FloatArray(buffer.remaining())
                    buffer.get(data)
                    TensorData(shape, floats = data)
                }
                ai.onnxruntime.OnnxJavaType.INT64 -> {
                    val buffer = tensor.longBuffer.duplicate()
                    val data = LongArray(buffer.remaining())
                    buffer.get(data)
                    TensorData(shape, longs = data)
                }
                else -> error("Unsupported ONNX output type: ${tensor.info.type}")
            }
        }
    } finally {
        result.close()
    }
}

fun OrtSession.SessionOptions.defaultMobileOptions(threads: Int): OrtSession.SessionOptions = apply {
    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    setIntraOpNumThreads(threads)
    setCPUArenaAllocator(true)
}
