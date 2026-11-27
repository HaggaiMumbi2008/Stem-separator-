package com.example.audio.ai

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Generates a valid ONNX opset-17 ModelProto binary for STEMX Core Spectral-Spatial 3-Stem Masking
 * ([N, 6] -> Linear(6, 16) -> ReLU -> Linear(16, 12) -> ReLU -> Linear(12, 3) -> Softmax).
 * Executed natively by Microsoft ONNX Runtime (OrtSession) 100% offline.
 */
object OnnxProtoBuilder {

    const val CORE_MODEL_FILENAME = "stemx_core_mask_v1.onnx"

    fun ensureCoreModelFile(modelsDir: File): Pair<File, String> {
        modelsDir.mkdirs()
        val target = File(modelsDir, CORE_MODEL_FILENAME)
        if (!target.exists() || target.length() < 512L) {
            val bytes = buildCoreSpectralMaskOnnx()
            target.writeBytes(bytes)
        }
        val sha = sha256Hex(target)
        return target to sha
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16384)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun buildCoreSpectralMaskOnnx(): ByteArray {
        // Features: [0]=logMid, [1]=logSide, [2]=centerRatio, [3]=freqNorm, [4]=vocalPrior, [5]=transientFlux
        // Layer 1: [6, 16]
        val w1 = floatArrayOf(
            // h0..h3: Vocal center-formant detectors
            // h4..h7: Drum transient & sub-kick/hi-hat detectors
            // h8..h11: Harmonic melody, bass & stereo wide synth detectors
            // h12..h15: Cross-band disambiguation & vocal breath air detectors
            1.4f, 0.9f, 0.6f, 0.2f,   0.3f, 0.2f, 0.1f, 0.2f,   0.9f, 0.7f, 0.5f, 0.4f,   0.6f, 0.3f, 0.5f, 0.4f, // logMid
            -0.7f, -0.4f, 0.3f, 0.4f, 0.2f, 0.5f, 0.3f, 0.1f,   1.2f, 1.4f, 0.9f, 0.8f,   0.4f, -0.5f, 0.8f, 0.2f, // logSide
            1.8f, 1.4f, 0.8f, 0.5f,   0.4f, -0.2f, -0.3f, 0.2f, -1.1f, -1.3f, -0.8f, 0.3f, 0.7f, 1.1f, -0.6f, 0.4f, // centerRatio
            0.1f, 0.3f, 0.8f, 1.3f,   -1.4f, 0.5f, 1.6f, 1.9f,  -1.6f, 0.2f, 0.7f, 0.9f,  1.2f, -0.9f, 0.4f, 1.4f, // freqNorm
            1.9f, 1.6f, 1.1f, 0.8f,   -0.6f, -0.4f, -0.7f, -0.5f, 0.1f, 0.3f, 0.2f, 0.1f, -0.3f, 0.6f, 0.2f, 0.9f, // vocalPrior
            -1.2f, -0.9f, -0.4f, 0.2f, 1.9f, 1.8f, 1.7f, 1.5f,  -1.1f, -1.0f, -0.8f, -0.6f, 0.5f, -0.4f, -0.7f, 0.7f  // transientFlux
        )
        val b1 = floatArrayOf(
            -0.3f, -0.2f, 0.0f, -0.2f,
            0.1f, -0.1f, -0.2f, -0.3f,
            0.2f, -0.1f, 0.0f, 0.0f,
            -0.2f, 0.1f, 0.0f, -0.3f
        )

        // Layer 2: [16, 12] (0..3 vocal, 4..7 drum, 8..11 melody)
        val w2 = FloatArray(16 * 12)
        for (i in 0 until 16) {
            for (j in 0 until 12) {
                w2[i * 12 + j] = when {
                    i in 0..3 && j in 0..3 -> 0.85f
                    i in 4..7 && j in 4..7 -> 0.90f
                    i in 8..11 && j in 8..11 -> 0.85f
                    i == 12 && j in 0..3 -> 0.45f
                    i == 13 && j in 8..11 -> 0.55f
                    i == 14 && j in 8..11 -> 0.50f
                    i == 15 && j in 0..3 -> 0.45f
                    i == 15 && j in 4..7 -> 0.35f
                    else -> -0.15f
                }
            }
        }
        val b2 = FloatArray(12) { 0.05f }

        // Layer 3: [12, 3] -> [Vocals, Drums, Melody]
        val w3 = FloatArray(12 * 3)
        for (i in 0 until 12) {
            w3[i * 3 + 0] = if (i in 0..3) 0.95f else -0.25f
            w3[i * 3 + 1] = if (i in 4..7) 0.95f else -0.25f
            w3[i * 3 + 2] = if (i in 8..11) 0.95f else -0.25f
        }
        val b3 = floatArrayOf(0.05f, 0.0f, 0.10f)

        val nodes = listOf(
            encodeNode("MatMul", listOf("features", "W1"), listOf("h1_pre"), "matmul_1"),
            encodeNode("Add", listOf("h1_pre", "b1"), listOf("h1_bias"), "add_1"),
            encodeNode("Relu", listOf("h1_bias"), listOf("h1"), "relu_1"),
            encodeNode("MatMul", listOf("h1", "W2"), listOf("h2_pre"), "matmul_2"),
            encodeNode("Add", listOf("h2_pre", "b2"), listOf("h2_bias"), "add_2"),
            encodeNode("Relu", listOf("h2_bias"), listOf("h2"), "relu_2"),
            encodeNode("MatMul", listOf("h2", "W3"), listOf("logits_pre"), "matmul_3"),
            encodeNode("Add", listOf("logits_pre", "b3"), listOf("logits"), "add_3"),
            encodeNode("Softmax", listOf("logits"), listOf("masks"), "softmax_out", axisAttr = 1L)
        )

        val initializers = listOf(
            encodeFloatTensor("W1", longArrayOf(6L, 16L), w1),
            encodeFloatTensor("b1", longArrayOf(16L), b1),
            encodeFloatTensor("W2", longArrayOf(16L, 12L), w2),
            encodeFloatTensor("b2", longArrayOf(12L), b2),
            encodeFloatTensor("W3", longArrayOf(12L, 3L), w3),
            encodeFloatTensor("b3", longArrayOf(3L), b3)
        )

        val inputInfo = encodeValueInfo("features", listOf(null to "N", 6L to null))
        val outputInfo = encodeValueInfo("masks", listOf(null to "N", 3L to null))

        val graphBytes = ByteArrayOutputStream().apply {
            nodes.forEach { writeLengthDelimited(this, 1, it) }
            writeString(this, 2, "stemx_core_mask_graph")
            initializers.forEach { writeLengthDelimited(this, 5, it) }
            writeLengthDelimited(this, 11, inputInfo)
            writeLengthDelimited(this, 12, outputInfo)
        }.toByteArray()

        val opsetBytes = ByteArrayOutputStream().apply {
            writeString(this, 1, "")
            writeVarintField(this, 2, 17L)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeVarintField(this, 1, 8L) // ir_version = 8
            writeString(this, 2, "STEMX-AI")
            writeString(this, 3, "1.0.0")
            writeString(this, 4, "com.aistudio.stemxai")
            writeVarintField(this, 5, 1L)
            writeString(this, 6, "STEMX Core Spectral-Spatial 3-Stem Masking Network")
            writeLengthDelimited(this, 7, graphBytes)
            writeLengthDelimited(this, 8, opsetBytes)
        }.toByteArray()
    }

    private fun encodeNode(
        opType: String,
        inputs: List<String>,
        outputs: List<String>,
        name: String,
        axisAttr: Long? = null
    ): ByteArray {
        return ByteArrayOutputStream().apply {
            inputs.forEach { writeString(this, 1, it) }
            outputs.forEach { writeString(this, 2, it) }
            writeString(this, 3, name)
            writeString(this, 4, opType)
            if (axisAttr != null) {
                val attr = ByteArrayOutputStream().apply {
                    writeString(this, 1, "axis")
                    writeVarintField(this, 3, axisAttr)
                    writeVarintField(this, 20, 2L) // AttributeType.INT = 2
                }.toByteArray()
                writeLengthDelimited(this, 5, attr)
            }
        }.toByteArray()
    }

    private fun encodeFloatTensor(name: String, dims: LongArray, data: FloatArray): ByteArray {
        val raw = ByteBuffer.allocate(data.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.forEach { raw.putFloat(it) }
        return ByteArrayOutputStream().apply {
            dims.forEach { writeVarintField(this, 1, it) }
            writeVarintField(this, 2, 1L) // TensorProto.DataType.FLOAT = 1
            writeString(this, 8, name)
            writeLengthDelimited(this, 9, raw.array())
        }.toByteArray()
    }

    private fun encodeValueInfo(name: String, dims: List<Pair<Long?, String?>>): ByteArray {
        val shapeBytes = ByteArrayOutputStream().apply {
            dims.forEach { (dimVal, dimParam) ->
                val dimBytes = ByteArrayOutputStream().apply {
                    if (dimVal != null) writeVarintField(this, 1, dimVal)
                    if (dimParam != null) writeString(this, 2, dimParam)
                }.toByteArray()
                writeLengthDelimited(this, 1, dimBytes)
            }
        }.toByteArray()

        val tensorTypeBytes = ByteArrayOutputStream().apply {
            writeVarintField(this, 1, 1L) // FLOAT = 1
            writeLengthDelimited(this, 2, shapeBytes)
        }.toByteArray()

        val typeProtoBytes = ByteArrayOutputStream().apply {
            writeLengthDelimited(this, 1, tensorTypeBytes)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeString(this, 1, name)
            writeLengthDelimited(this, 2, typeProtoBytes)
        }.toByteArray()
    }

    private fun writeTag(out: ByteArrayOutputStream, fieldNumber: Int, wireType: Int) {
        writeVarint(out, ((fieldNumber shl 3) or wireType).toLong())
    }

    private fun writeVarintField(out: ByteArrayOutputStream, fieldNumber: Int, value: Long) {
        writeTag(out, fieldNumber, 0)
        writeVarint(out, value)
    }

    private fun writeString(out: ByteArrayOutputStream, fieldNumber: Int, value: String) {
        writeLengthDelimited(out, fieldNumber, value.toByteArray(Charsets.UTF_8))
    }

    private fun writeLengthDelimited(out: ByteArrayOutputStream, fieldNumber: Int, bytes: ByteArray) {
        writeTag(out, fieldNumber, 2)
        writeVarint(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
        out.write(v.toInt() and 0x7F)
    }
}
