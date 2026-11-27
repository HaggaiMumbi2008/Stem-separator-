package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class StemType(val label: String) {
    VOCALS("VOCALS"),
    DRUMS("DRUMS"),
    MELODY("MELODY")
}

@Serializable
enum class SeparationQuality(
    val label: String,
    val subtitle: String,
    val nFft: Int,
    val hopLength: Int,
    val overlapRatio: Float,
    val hpssPasses: Int,
    val useMultiResolution: Boolean
) {
    FAST(
        label = "FAST",
        subtitle = "Single-res 2048 STFT • 25% overlap • Quick preview",
        nFft = 2048,
        hopLength = 1024,
        overlapRatio = 0.25f,
        hpssPasses = 1,
        useMultiResolution = false
    ),
    HIGH_QUALITY(
        label = "HIGH QUALITY",
        subtitle = "Dual-res 4096/1024 STFT • 50% Hann overlap • 2-pass HPSS",
        nFft = 4096,
        hopLength = 1024,
        overlapRatio = 0.50f,
        hpssPasses = 2,
        useMultiResolution = true
    ),
    MAXIMUM_QUALITY(
        label = "MAXIMUM QUALITY",
        subtitle = "Ensemble STFT • 75% overlap • 3-pass Wiener + Vocal Air Recovery",
        nFft = 4096,
        hopLength = 512,
        overlapRatio = 0.75f,
        hpssPasses = 3,
        useMultiResolution = true
    )
}

@Serializable
enum class WavBitDepth(val bits: Int, val label: String) {
    PCM_16(16, "16-bit PCM WAV"),
    PCM_24(24, "24-bit PCM WAV"),
    FLOAT_32(32, "32-bit Float WAV")
}

@Serializable
enum class ExecutionProvider(val label: String) {
    CPU_XNNPACK("CPU (XNNPACK Multi-Thread)"),
    NNAPI("Android NNAPI Accelerator"),
    AUTO("Auto (NNAPI + CPU Fallback)")
}

@Serializable
enum class ModelArchitecture(
    val displayName: String,
    val sourceRepo: String,
    val defaultLicense: String
) {
    STEMX_CORE_ONNX(
        displayName = "STEMX Core ONNX v1 (Built-in)",
        sourceRepo = "Bundled ONNX + C++ NDK DSP",
        defaultLicense = "Apache-2.0 / Built-in"
    ),
    BS_ROFORMER_STFT(
        displayName = "BS-RoFormer (STFT Spectrogram)",
        sourceRepo = "lucidrains/BS-RoFormer • ZFTurbo",
        defaultLicense = "MIT Code (Verify checkpoint dataset terms)"
    ),
    BS_ROFORMER_WAVE(
        displayName = "BS-RoFormer / MelBand-RoFormer (Waveform)",
        sourceRepo = "ZFTurbo/Music-Source-Separation-Training",
        defaultLicense = "MIT Code (Verify checkpoint dataset terms)"
    ),
    HTDEMUCS_4STEM(
        displayName = "HTDemucs (4-Stem → Vocals/Drums/Melody)",
        sourceRepo = "facebookresearch/demucs • sevagh/demucs.onnx",
        defaultLicense = "MIT License (Check MUSDB18 training terms)"
    ),
    MDX_NET_STFT(
        displayName = "UVR MDX-Net (Kim_Vocal_2 / Inst_HQ)",
        sourceRepo = "Anjok07/UVR • nomadkaraoke/audio-separator",
        defaultLicense = "MIT Code (Checkpoint-specific terms)"
    )
}

@Serializable
data class ModelPackInfo(
    val id: String,
    val name: String,
    val architecture: ModelArchitecture,
    val filePath: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val licenseSummary: String,
    val inputName: String,
    val inputShape: String,
    val outputName: String,
    val outputShape: String,
    val nFft: Int = 2048,
    val hopLength: Int = 512,
    val dimF: Int = 1025,
    val dimT: Int = 256,
    val chunkSamples: Int = 352800,
    val isBuiltIn: Boolean = false,
    val isActiveForVocals: Boolean = false,
    val isActiveForFullStems: Boolean = false,
    val notes: String = ""
)

@Serializable
data class TempoSegment(
    val startSec: Float,
    val endSec: Float,
    val bpm: Float
)

@Serializable
data class TempoAnalysis(
    val primaryBpm: Float,
    val halfTimeBpm: Float,
    val doubleTimeBpm: Float,
    val confidencePercent: Float,
    val beatPositionsSec: List<Float>,
    val tempoSegments: List<TempoSegment>,
    val hasTempoVariation: Boolean,
    val manualBpmOverride: Float? = null
) {
    val effectiveBpm: Float get() = manualBpmOverride ?: primaryBpm
}

@Serializable
data class ScaleCandidate(
    val rootNote: String,
    val scaleType: String,
    val confidencePercent: Float
)

@Serializable
data class ChordSegment(
    val startSec: Float,
    val endSec: Float,
    val chordLabel: String,
    val confidence: Float
)

@Serializable
data class MusicTheoryAnalysis(
    val rootNote: String,
    val scaleType: String,
    val keyLabel: String,
    val confidencePercent: Float,
    val isAmbiguous: Boolean,
    val uncertaintyNote: String,
    val alternativeScales: List<ScaleCandidate>,
    val tuningCentsOffset: Float,
    val chordProgression: List<ChordSegment>,
    val detectedNotes: List<String>,
    val chromagram12: List<Float>
)

@Serializable
enum class JobStatus {
    PROCESSING,
    INTERRUPTED,
    COMPLETED,
    CANCELLED,
    FAILED
}

@Serializable
data class SeparationProject(
    val id: String,
    val title: String,
    val sourceFileName: String,
    val sourceUriString: String,
    val sourceSampleRate: Int,
    val sourceChannels: Int,
    val durationMs: Long,
    val quality: SeparationQuality,
    val engineSummary: String,
    val status: JobStatus,
    val progress: Float = 0f,
    val progressStage: String = "",
    val vocalsPath: String = "",
    val drumsPath: String = "",
    val melodyPath: String = "",
    val mixPath: String = "",
    val mixWaveform: List<Float> = emptyList(),
    val vocalsWaveform: List<Float> = emptyList(),
    val drumsWaveform: List<Float> = emptyList(),
    val melodyWaveform: List<Float> = emptyList(),
    val tempoAnalysis: TempoAnalysis? = null,
    val theoryAnalysis: MusicTheoryAnalysis? = null,
    val processingTimeMs: Long = 0L,
    val peakMemoryMb: Float = 0f,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)
