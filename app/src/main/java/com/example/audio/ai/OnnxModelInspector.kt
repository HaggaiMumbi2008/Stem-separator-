package com.example.audio.ai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.example.domain.model.ModelArchitecture
import com.example.domain.model.ModelPackInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.UUID

object OnnxModelInspector {

    private val json = Json { ignoreUnknownKeys = true }

    fun inspectOnnxFile(
        file: File,
        displayName: String,
        isBuiltIn: Boolean = false,
        customLicense: String? = null
    ): ModelPackInfo {
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions()
        opts.use {
            env.createSession(file.absolutePath, opts).use { session ->
                val firstIn = session.inputInfo.entries.firstOrNull()
                val firstOut = session.outputInfo.entries.firstOrNull()

                val inName = firstIn?.key ?: "input"
                val outName = firstOut?.key ?: "output"

                val inShapeArr = (firstIn?.value?.info as? TensorInfo)?.shape ?: longArrayOf()
                val outShapeArr = (firstOut?.value?.info as? TensorInfo)?.shape ?: longArrayOf()

                val customMeta = session.metadata.customMetadata ?: emptyMap()
                val sepMetaRaw = customMeta["sep_meta"]

                var nFft = 2048
                var hopLength = 512
                var dimF = 1025
                var dimT = 256
                var chunkSamples = 352800

                if (sepMetaRaw != null) {
                    runCatching {
                        val obj = json.parseToJsonElement(sepMetaRaw).jsonObject
                        obj["n_fft"]?.jsonPrimitive?.intOrNull?.let { nFft = it }
                        obj["hop_length"]?.jsonPrimitive?.intOrNull?.let { hopLength = it }
                        obj["dim_f"]?.jsonPrimitive?.intOrNull?.let { dimF = it }
                        obj["dim_t"]?.jsonPrimitive?.intOrNull?.let { dimT = it }
                    }
                }

                val lower = displayName.lowercase()
                val architecture = when {
                    isBuiltIn -> ModelArchitecture.STEMX_CORE_ONNX
                    lower.contains("demucs") ||
                        (outShapeArr.size == 4 && outShapeArr.getOrNull(1) == 4L) ||
                        (outShapeArr.size == 3 && outShapeArr.getOrNull(1) == 4L) -> {
                        chunkSamples = (inShapeArr.lastOrNull()?.toInt()?.takeIf { it > 16000 }) ?: 343980
                        ModelArchitecture.HTDEMUCS_4STEM
                    }
                    lower.contains("roformer") || lower.contains("melband") || lower.contains("mel_band") -> {
                        if (inShapeArr.size == 4) {
                            // [1, 2, 1025, 801] or [1, 4, F, T]
                            dimF = (inShapeArr.getOrNull(2)?.toInt()?.takeIf { it > 0 }) ?: 1025
                            dimT = (inShapeArr.getOrNull(3)?.toInt()?.takeIf { it > 0 }) ?: 801
                            nFft = (dimF - 1) * 2
                            hopLength = 441
                            chunkSamples = 352800
                            ModelArchitecture.BS_ROFORMER_STFT
                        } else {
                            chunkSamples = (inShapeArr.lastOrNull()?.toInt()?.takeIf { it > 16000 }) ?: 352800
                            ModelArchitecture.BS_ROFORMER_WAVE
                        }
                    }
                    inShapeArr.size == 4 && (inShapeArr.getOrNull(1) == 4L || lower.contains("mdx") || lower.contains("kim") || lower.contains("uvr")) -> {
                        dimF = (inShapeArr.getOrNull(2)?.toInt()?.takeIf { it > 0 }) ?: dimF
                        dimT = (inShapeArr.getOrNull(3)?.toInt()?.takeIf { it > 0 }) ?: dimT
                        if (sepMetaRaw == null) {
                            nFft = dimF * 2
                            hopLength = 1024
                        }
                        chunkSamples = (dimT - 1) * hopLength
                        ModelArchitecture.MDX_NET_STFT
                    }
                    inShapeArr.size == 3 && inShapeArr.getOrNull(1) == 2L -> {
                        chunkSamples = (inShapeArr.lastOrNull()?.toInt()?.takeIf { it > 16000 }) ?: 352800
                        ModelArchitecture.BS_ROFORMER_WAVE
                    }
                    else -> ModelArchitecture.MDX_NET_STFT
                }

                val sha = OnnxProtoBuilder.sha256Hex(file)
                return ModelPackInfo(
                    id = if (isBuiltIn) "builtin_stemx_core_v1" else "pack_${UUID.randomUUID().toString().take(8)}",
                    name = displayName,
                    architecture = architecture,
                    filePath = file.absolutePath,
                    fileSizeBytes = file.length(),
                    sha256 = sha,
                    licenseSummary = customLicense ?: architecture.defaultLicense,
                    inputName = inName,
                    inputShape = inShapeArr.contentToString(),
                    outputName = outName,
                    outputShape = outShapeArr.contentToString(),
                    nFft = nFft,
                    hopLength = hopLength,
                    dimF = dimF,
                    dimT = dimT,
                    chunkSamples = chunkSamples,
                    isBuiltIn = isBuiltIn,
                    isActiveForVocals = isBuiltIn,
                    isActiveForFullStems = isBuiltIn,
                    notes = if (isBuiltIn) {
                        "Zero-dependency ONNX Runtime spectral-spatial mask graph paired with native C++ 2D-HPSS & Mid-Side Wiener engine."
                    } else {
                        "Verified offline ONNX checkpoint (${session.inputInfo.size} input(s), ${session.outputInfo.size} output(s))."
                    }
                )
            }
        }
    }
}
