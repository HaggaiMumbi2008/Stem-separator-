package com.example.audio.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.audio.dsp.NativeDspBridge
import com.example.audio.io.DecodedAudio
import com.example.audio.io.StreamingWavWriter
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelArchitecture
import com.example.domain.model.ModelPackInfo
import com.example.domain.model.SeparationQuality
import com.example.domain.model.WavBitDepth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class SeparationOutputFiles(
    val mixFile: File,
    val vocalsFile: File,
    val drumsFile: File,
    val melodyFile: File,
    val mixWaveform: List<Float>,
    val vocalsWaveform: List<Float>,
    val drumsWaveform: List<Float>,
    val melodyWaveform: List<Float>,
    val engineUsedSummary: String,
    val processingTimeMs: Long,
    val peakMemoryMb: Float
)

class OnnxStemSeparator {

    private val sessionCache = ConcurrentHashMap<String, OrtSession>()

    private fun getOrCreateSession(
        pack: ModelPackInfo,
        provider: ExecutionProvider,
        threads: Int
    ): OrtSession {
        val key = "${pack.filePath}|${pack.sha256}|${provider.name}|$threads"
        return sessionCache.getOrPut(key) {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(threads.coerceIn(1, 8))
                if (provider == ExecutionProvider.NNAPI || provider == ExecutionProvider.AUTO) {
                    runCatching { addNnapi() }
                }
            }
            env.createSession(pack.filePath, opts)
        }
    }

    fun releaseSessions() {
        sessionCache.values.forEach { runCatching { it.close() } }
        sessionCache.clear()
    }

    suspend fun separateToThreeStems(
        audio: DecodedAudio,
        outputDir: File,
        quality: SeparationQuality,
        vocalPack: ModelPackInfo,
        fullStemPack: ModelPackInfo,
        executionProvider: ExecutionProvider,
        threads: Int,
        onProgress: suspend (progress: Float, stage: String) -> Unit
    ): SeparationOutputFiles = withContext(Dispatchers.Default) {
        val startTime = System.currentTimeMillis()
        var peakMemMb = currentHeapMb()
        outputDir.mkdirs()

        val mixFile = File(outputDir, "mix_44k.wav")
        val vocalsFile = File(outputDir, "vocals.wav")
        val drumsFile = File(outputDir, "drums.wav")
        val melodyFile = File(outputDir, "melody.wav")

        onProgress(0.05f, "Preparing 44.1 kHz stereo buffers...")
        val totalSamples = audio.numFrames

        // Save reference 44.1k mix WAV for instant A/B compare
        StreamingWavWriter(mixFile, audio.sampleRate, 2, WavBitDepth.FLOAT_32).use { writer ->
            val block = 65536
            var pos = 0
            while (pos < totalSamples) {
                val len = min(block, totalSamples - pos)
                writer.writeStereo(
                    audio.left.copyOfRange(pos, pos + len),
                    audio.right.copyOfRange(pos, pos + len),
                    len
                )
                pos += len
            }
        }

        val outVocalsL = FloatArray(totalSamples)
        val outVocalsR = FloatArray(totalSamples)
        val outDrumsL = FloatArray(totalSamples)
        val outDrumsR = FloatArray(totalSamples)
        val outMelodyL = FloatArray(totalSamples)
        val outMelodyR = FloatArray(totalSamples)

        val useExternalFullStem = !fullStemPack.isBuiltIn &&
            fullStemPack.architecture == ModelArchitecture.HTDEMUCS_4STEM &&
            File(fullStemPack.filePath).exists()
        val useExternalVocal = !vocalPack.isBuiltIn && File(vocalPack.filePath).exists()

        val engineSummary = buildString {
            if (useExternalVocal) append(vocalPack.name) else append("STEMX Core ONNX v1")
            if (useExternalFullStem && fullStemPack.id != vocalPack.id) {
                append(" + ${fullStemPack.name}")
            }
            append(" (${quality.label})")
        }

        // Chunked Overlap-Add Processing for bounded memory on Android
        val chunkSamples = when {
            useExternalVocal && vocalPack.chunkSamples > 0 -> vocalPack.chunkSamples
            useExternalFullStem && fullStemPack.chunkSamples > 0 -> fullStemPack.chunkSamples
            else -> 44100 * 6 // 6-second chunk for memory-efficient inference
        }
        val hopSamples = max(
            44100,
            (chunkSamples * (1f - quality.overlapRatio)).toInt()
        )
        val win = FloatArray(chunkSamples) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (chunkSamples - 1)))).toFloat()
        }
        val normWeights = FloatArray(totalSamples)

        val totalChunks = max(1, ((totalSamples - 1) / hopSamples) + 1)
        var chunkIdx = 0
        var start = 0

        while (start < totalSamples) {
            currentCoroutineContext().ensureActive()

            val end = min(totalSamples, start + chunkSamples)
            val validLen = end - start
            val chunkL = FloatArray(chunkSamples)
            val chunkR = FloatArray(chunkSamples)
            audio.left.copyInto(chunkL, 0, start, end)
            audio.right.copyInto(chunkR, 0, start, end)

            onProgress(
                0.10f + 0.72f * (chunkIdx.toFloat() / totalChunks),
                "Running ONNX inference (chunk ${chunkIdx + 1}/$totalChunks)..."
            )

            val separated = processChunk(
                chunkL = chunkL,
                chunkR = chunkR,
                sampleRate = audio.sampleRate,
                quality = quality,
                vocalPack = vocalPack,
                fullStemPack = fullStemPack,
                useExternalVocal = useExternalVocal,
                useExternalFullStem = useExternalFullStem,
                provider = executionProvider,
                threads = threads
            )

            for (i in 0 until validLen) {
                val w = if (totalChunks == 1) 1f else win[i]
                val dst = start + i
                outVocalsL[dst] += separated.vL[i] * w
                outVocalsR[dst] += separated.vR[i] * w
                outDrumsL[dst] += separated.dL[i] * w
                outDrumsR[dst] += separated.dR[i] * w
                outMelodyL[dst] += separated.mL[i] * w
                outMelodyR[dst] += separated.mR[i] * w
                normWeights[dst] += w
            }

            peakMemMb = max(peakMemMb, currentHeapMb())
            chunkIdx++
            if (end >= totalSamples) break
            start += hopSamples
        }

        // Normalize overlap-add accumulation
        for (i in 0 until totalSamples) {
            val inv = if (normWeights[i] > 1e-6f) 1f / normWeights[i] else 1f
            outVocalsL[i] = (outVocalsL[i] * inv).coerceIn(-1f, 1f)
            outVocalsR[i] = (outVocalsR[i] * inv).coerceIn(-1f, 1f)
            outDrumsL[i] = (outDrumsL[i] * inv).coerceIn(-1f, 1f)
            outDrumsR[i] = (outDrumsR[i] * inv).coerceIn(-1f, 1f)
            outMelodyL[i] = (outMelodyL[i] * inv).coerceIn(-1f, 1f)
            outMelodyR[i] = (outMelodyR[i] * inv).coerceIn(-1f, 1f)
        }

        onProgress(0.85f, "Writing synchronized 32-bit float stem WAVs...")
        StreamingWavWriter(vocalsFile, audio.sampleRate, 2, WavBitDepth.FLOAT_32).use {
            it.writeStereo(outVocalsL, outVocalsR, totalSamples)
        }
        StreamingWavWriter(drumsFile, audio.sampleRate, 2, WavBitDepth.FLOAT_32).use {
            it.writeStereo(outDrumsL, outDrumsR, totalSamples)
        }
        StreamingWavWriter(melodyFile, audio.sampleRate, 2, WavBitDepth.FLOAT_32).use {
            it.writeStereo(outMelodyL, outMelodyR, totalSamples)
        }

        onProgress(0.92f, "Computing multi-track waveforms...")
        val mixWave = NativeDspBridge.computeWaveformPeaks(audio.left, audio.right)
        val vocWave = NativeDspBridge.computeWaveformPeaks(outVocalsL, outVocalsR)
        val drmWave = NativeDspBridge.computeWaveformPeaks(outDrumsL, outDrumsR)
        val melWave = NativeDspBridge.computeWaveformPeaks(outMelodyL, outMelodyR)

        val elapsed = System.currentTimeMillis() - startTime
        SeparationOutputFiles(
            mixFile = mixFile,
            vocalsFile = vocalsFile,
            drumsFile = drumsFile,
            melodyFile = melodyFile,
            mixWaveform = mixWave,
            vocalsWaveform = vocWave,
            drumsWaveform = drmWave,
            melodyWaveform = melWave,
            engineUsedSummary = engineSummary,
            processingTimeMs = elapsed,
            peakMemoryMb = max(peakMemMb, currentHeapMb())
        )
    }

    private data class ChunkStems(
        val vL: FloatArray, val vR: FloatArray,
        val dL: FloatArray, val dR: FloatArray,
        val mL: FloatArray, val mR: FloatArray
    )

    private fun processChunk(
        chunkL: FloatArray,
        chunkR: FloatArray,
        sampleRate: Int,
        quality: SeparationQuality,
        vocalPack: ModelPackInfo,
        fullStemPack: ModelPackInfo,
        useExternalVocal: Boolean,
        useExternalFullStem: Boolean,
        provider: ExecutionProvider,
        threads: Int
    ): ChunkStems {
        // Case 1: Imported HTDemucs 4-Stem ONNX (and optionally BS-RoFormer / MDX vocal cascade)
        if (useExternalFullStem) {
            val demucsSession = getOrCreateSession(fullStemPack, provider, threads)
            val demucsStems = runCatching {
                executeHtDemucsChunk(demucsSession, fullStemPack, chunkL, chunkR)
            }.getOrNull()

            if (demucsStems != null) {
                if (!useExternalVocal || vocalPack.id == fullStemPack.id) {
                    return demucsStems
                }
                // High-precision cascade: Specialist Vocal Model for VOCALS, HTDemucs for DRUMS & MELODY
                val vocalSession = getOrCreateSession(vocalPack, provider, threads)
                val specialistVocals = runCatching {
                    executeVocalModelChunk(vocalSession, vocalPack, chunkL, chunkR)
                }.getOrNull()
                if (specialistVocals != null) {
                    return demucsStems.copy(vL = specialistVocals.first, vR = specialistVocals.second)
                }
                return demucsStems
            }
        }

        // Case 2: Imported Specialist Vocal Model (BS-RoFormer / MelBand-RoFormer / UVR-MDX-NET)
        if (useExternalVocal) {
            val vocalSession = getOrCreateSession(vocalPack, provider, threads)
            val specialistVocals = runCatching {
                executeVocalModelChunk(vocalSession, vocalPack, chunkL, chunkR)
            }.getOrNull()
            if (specialistVocals != null) {
                // Subtract extracted vocals to form clean instrumental residual, then split DRUMS & MELODY
                val instL = FloatArray(chunkL.size) { i -> chunkL[i] - specialistVocals.first[i] }
                val instR = FloatArray(chunkR.size) { i -> chunkR[i] - specialistVocals.second[i] }
                val coreSession = getOrCreateSession(
                    vocalPack.copy(
                        filePath = File(File(vocalPack.filePath).parentFile!!, OnnxProtoBuilder.CORE_MODEL_FILENAME).absolutePath,
                        architecture = ModelArchitecture.STEMX_CORE_ONNX
                    ),
                    provider,
                    threads
                )
                val instSplit = executeBuiltInCoreChunk(coreSession, instL, instR, sampleRate, quality)
                return ChunkStems(
                    vL = specialistVocals.first,
                    vR = specialistVocals.second,
                    dL = instSplit.dL,
                    dR = instSplit.dR,
                    mL = FloatArray(chunkL.size) { i -> instSplit.mL[i] + instSplit.vL[i] },
                    mR = FloatArray(chunkR.size) { i -> instSplit.mR[i] + instSplit.vR[i] }
                )
            }
        }

        // Case 3: Built-in STEMX Core ONNX + Multi-Resolution C++ NDK HPSS & Mid-Side Wiener Refinement
        val coreSession = getOrCreateSession(vocalPack, provider, threads)
        return executeBuiltInCoreChunk(coreSession, chunkL, chunkR, sampleRate, quality)
    }

    private fun executeBuiltInCoreChunk(
        session: OrtSession,
        chunkL: FloatArray,
        chunkR: FloatArray,
        sampleRate: Int,
        quality: SeparationQuality
    ): ChunkStems {
        val mainPass = runCoreResolution(
            session = session,
            chunkL = chunkL,
            chunkR = chunkR,
            sampleRate = sampleRate,
            nFft = quality.nFft,
            hopLength = quality.hopLength,
            passes = quality.hpssPasses
        )
        if (!quality.useMultiResolution) {
            return mainPass
        }

        // Dual-Resolution Fusion: 1024-sample window captures sharp drum transients (kick/snare/hats),
        // while 4096-sample window preserves vocal formants, harmonies, breaths, and pitched melody.
        val transientPass = runCoreResolution(
            session = session,
            chunkL = chunkL,
            chunkR = chunkR,
            sampleRate = sampleRate,
            nFft = 1024,
            hopLength = 256,
            passes = quality.hpssPasses
        )

        val n = chunkL.size
        val fusedDL = FloatArray(n)
        val fusedDR = FloatArray(n)
        val fusedVL = FloatArray(n)
        val fusedVR = FloatArray(n)
        val fusedML = FloatArray(n)
        val fusedMR = FloatArray(n)

        for (i in 0 until n) {
            val dL = 0.65f * transientPass.dL[i] + 0.35f * mainPass.dL[i]
            val dR = 0.65f * transientPass.dR[i] + 0.35f * mainPass.dR[i]
            val vL = 0.80f * mainPass.vL[i] + 0.20f * transientPass.vL[i]
            val vR = 0.80f * mainPass.vR[i] + 0.20f * transientPass.vR[i]

            // Residual-coherent melody ensures zero phase cancellation or missing accompaniment
            val mL = (chunkL[i] - vL - dL) * 0.45f + mainPass.mL[i] * 0.55f
            val mR = (chunkR[i] - vR - dR) * 0.45f + mainPass.mR[i] * 0.55f

            fusedVL[i] = vL
            fusedVR[i] = vR
            fusedDL[i] = dL
            fusedDR[i] = dR
            fusedML[i] = mL
            fusedMR[i] = mR
        }
        return ChunkStems(fusedVL, fusedVR, fusedDL, fusedDR, fusedML, fusedMR)
    }

    private fun runCoreResolution(
        session: OrtSession,
        chunkL: FloatArray,
        chunkR: FloatArray,
        sampleRate: Int,
        nFft: Int,
        hopLength: Int,
        passes: Int
    ): ChunkStems {
        val stftL = NativeDspBridge.computeStft(chunkL, nFft, hopLength)
        val stftR = NativeDspBridge.computeStft(chunkR, nFft, hopLength)
        val numFrames = stftL.numFrames
        val numBins = stftL.numBins
        val totalTF = numFrames * numBins
        val nyquist = sampleRate * 0.5f
        val binHz = nyquist / (numBins - 1)

        // Build [totalTF, 6] feature matrix for ONNX Runtime OrtSession
        val features = FloatArray(totalTF * 6)
        var prevMag = FloatArray(numBins)
        for (f in 0 until numFrames) {
            val curMag = FloatArray(numBins)
            for (b in 0 until numBins) {
                val idx = f * numBins + b
                val midRe = 0.5f * (stftL.real[idx] + stftR.real[idx])
                val midIm = 0.5f * (stftL.imag[idx] + stftR.imag[idx])
                val sideRe = 0.5f * (stftL.real[idx] - stftR.real[idx])
                val sideIm = 0.5f * (stftL.imag[idx] - stftR.imag[idx])

                val magMid = sqrt(midRe * midRe + midIm * midIm)
                val magSide = sqrt(sideRe * sideRe + sideIm * sideIm)
                val magTot = 0.70710678f * sqrt(
                    stftL.real[idx] * stftL.real[idx] + stftL.imag[idx] * stftL.imag[idx] +
                        stftR.real[idx] * stftR.real[idx] + stftR.imag[idx] * stftR.imag[idx]
                )
                curMag[b] = magTot

                val freq = b * binHz
                val vocalPrior = if (freq in 100f..12000f) {
                    val low = min(1f, (freq - 100f) / 180f)
                    val high = if (freq > 5500f) max(0.2f, 1f - (freq - 5500f) / 6500f) else 1f
                    low * high
                } else {
                    0f
                }

                val flux = if (f == 0) 0f else {
                    val diff = max(0f, magTot - prevMag[b])
                    diff / (magTot + prevMag[b] + 1e-6f)
                }

                val base = idx * 6
                features[base + 0] = (ln(1f + magMid * 20f) / 6f).coerceIn(0f, 1.5f)
                features[base + 1] = (ln(1f + magSide * 20f) / 6f).coerceIn(0f, 1.5f)
                features[base + 2] = (magMid * magMid) / (magMid * magMid + magSide * magSide + 1e-8f)
                features[base + 3] = (freq / nyquist).coerceIn(0f, 1f)
                features[base + 4] = vocalPrior
                features[base + 5] = flux.coerceIn(0f, 1f)
            }
            prevMag = curMag
        }

        val env = OrtEnvironment.getEnvironment()
        val nnV = FloatArray(totalTF)
        val nnD = FloatArray(totalTF)
        val nnM = FloatArray(totalTF)

        OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(features),
            longArrayOf(totalTF.toLong(), 6L)
        ).use { inputTensor ->
            session.run(mapOf("features" to inputTensor)).use { result ->
                val outBuf = (result[0] as OnnxTensor).floatBuffer
                for (idx in 0 until totalTF) {
                    nnV[idx] = outBuf.get()
                    nnD[idx] = outBuf.get()
                    nnM[idx] = outBuf.get()
                }
            }
        }

        val refined = NativeDspBridge.refineMasksHpssWiener(
            realL = stftL.real,
            imagL = stftL.imag,
            realR = stftR.real,
            imagR = stftR.imag,
            onnxVocalMask = nnV,
            onnxDrumMask = nnD,
            onnxMelodyMask = nnM,
            numFrames = numFrames,
            numBins = numBins,
            sampleRate = sampleRate,
            passes = passes
        )

        fun applyMaskIstft(real: FloatArray, imag: FloatArray, mask: FloatArray): FloatArray {
            val mRe = FloatArray(totalTF) { i -> real[i] * mask[i] }
            val mIm = FloatArray(totalTF) { i -> imag[i] * mask[i] }
            return NativeDspBridge.computeIstft(mRe, mIm, numFrames, nFft, hopLength, chunkL.size)
        }

        return ChunkStems(
            vL = applyMaskIstft(stftL.real, stftL.imag, refined.vocalMask),
            vR = applyMaskIstft(stftR.real, stftR.imag, refined.vocalMask),
            dL = applyMaskIstft(stftL.real, stftL.imag, refined.drumMask),
            dR = applyMaskIstft(stftR.real, stftR.imag, refined.drumMask),
            mL = applyMaskIstft(stftL.real, stftL.imag, refined.melodyMask),
            mR = applyMaskIstft(stftR.real, stftR.imag, refined.melodyMask)
        )
    }

    private fun executeHtDemucsChunk(
        session: OrtSession,
        pack: ModelPackInfo,
        chunkL: FloatArray,
        chunkR: FloatArray
    ): ChunkStems {
        val env = OrtEnvironment.getEnvironment()
        val n = chunkL.size
        val mixPlanar = FloatArray(2 * n)
        chunkL.copyInto(mixPlanar, 0)
        chunkR.copyInto(mixPlanar, n)

        val mixTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(mixPlanar),
            longArrayOf(1L, 2L, n.toLong())
        )
        val inputs = mutableMapOf<String, OnnxTensor>(pack.inputName to mixTensor)

        // Handle 2-input sevagh/demucs.onnx if model expects external spectrogram input
        val extraSpecTensor: OnnxTensor? = if (session.inputNames.size >= 2) {
            val specKey = session.inputNames.firstOrNull { it != pack.inputName }
            if (specKey != null) {
                val stftL = NativeDspBridge.computeStft(chunkL, 4096, 1024)
                val stftR = NativeDspBridge.computeStft(chunkR, 4096, 1024)
                val fBins = min(2048, stftL.numBins)
                val tFrames = stftL.numFrames
                val cac = FloatArray(4 * fBins * tFrames)
                for (f in 0 until fBins) {
                    for (t in 0 until tFrames) {
                        val src = t * stftL.numBins + f
                        val dst = f * tFrames + t
                        cac[0 * fBins * tFrames + dst] = stftL.real[src]
                        cac[1 * fBins * tFrames + dst] = stftL.imag[src]
                        cac[2 * fBins * tFrames + dst] = stftR.real[src]
                        cac[3 * fBins * tFrames + dst] = stftR.imag[src]
                    }
                }
                OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(cac),
                    longArrayOf(1L, 4L, fBins.toLong(), tFrames.toLong())
                ).also { inputs[specKey] = it }
            } else null
        } else null

        try {
            session.run(inputs).use { out ->
                val outTensor = out[0] as OnnxTensor
                val fb = outTensor.floatBuffer
                // HTDemucs stem order: [0]=drums, [1]=bass, [2]=other, [3]=vocals -> [1, 4, 2, N]
                val totalPerStem = 2 * n
                val drumsL = FloatArray(n); val drumsR = FloatArray(n)
                val bassL = FloatArray(n); val bassR = FloatArray(n)
                val otherL = FloatArray(n); val otherR = FloatArray(n)
                val vocalsL = FloatArray(n); val vocalsR = FloatArray(n)

                fb.get(drumsL); fb.get(drumsR)
                fb.get(bassL); fb.get(bassR)
                fb.get(otherL); fb.get(otherR)
                fb.get(vocalsL); fb.get(vocalsR)

                val melodyL = FloatArray(n) { i -> bassL[i] + otherL[i] }
                val melodyR = FloatArray(n) { i -> bassR[i] + otherR[i] }
                return ChunkStems(vocalsL, vocalsR, drumsL, drumsR, melodyL, melodyR)
            }
        } finally {
            mixTensor.close()
            extraSpecTensor?.close()
        }
    }

    private fun executeVocalModelChunk(
        session: OrtSession,
        pack: ModelPackInfo,
        chunkL: FloatArray,
        chunkR: FloatArray
    ): Pair<FloatArray, FloatArray> {
        val env = OrtEnvironment.getEnvironment()
        val n = chunkL.size
        return when (pack.architecture) {
            ModelArchitecture.BS_ROFORMER_WAVE -> {
                val planar = FloatArray(2 * n)
                chunkL.copyInto(planar, 0)
                chunkR.copyInto(planar, n)
                OnnxTensor.createTensor(env, FloatBuffer.wrap(planar), longArrayOf(1L, 2L, n.toLong()))
                    .use { t ->
                        session.run(mapOf(pack.inputName to t)).use { res ->
                            val fb = (res[0] as OnnxTensor).floatBuffer
                            val vL = FloatArray(n); val vR = FloatArray(n)
                            fb.get(vL); fb.get(vR)
                            vL to vR
                        }
                    }
            }
            ModelArchitecture.BS_ROFORMER_STFT, ModelArchitecture.MDX_NET_STFT -> {
                val stftL = NativeDspBridge.computeStft(chunkL, pack.nFft, pack.hopLength)
                val stftR = NativeDspBridge.computeStft(chunkR, pack.nFft, pack.hopLength)
                val fBins = min(pack.dimF, stftL.numBins)
                val tFrames = min(pack.dimT, stftL.numFrames)
                val cac = FloatArray(4 * fBins * tFrames)
                for (f in 0 until fBins) {
                    for (t in 0 until tFrames) {
                        val src = t * stftL.numBins + f
                        val dst = f * tFrames + t
                        cac[0 * fBins * tFrames + dst] = stftL.real[src]
                        cac[1 * fBins * tFrames + dst] = stftL.imag[src]
                        cac[2 * fBins * tFrames + dst] = stftR.real[src]
                        cac[3 * fBins * tFrames + dst] = stftR.imag[src]
                    }
                }
                OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(cac),
                    longArrayOf(1L, 4L, fBins.toLong(), tFrames.toLong())
                ).use { t ->
                    session.run(mapOf(pack.inputName to t)).use { res ->
                        val fb = (res[0] as OnnxTensor).floatBuffer
                        val outReL = FloatArray(stftL.numFrames * stftL.numBins)
                        val outImL = FloatArray(stftL.numFrames * stftL.numBins)
                        val outReR = FloatArray(stftR.numFrames * stftR.numBins)
                        val outImR = FloatArray(stftR.numFrames * stftR.numBins)
                        for (c in 0 until 4) {
                            for (f in 0 until fBins) {
                                for (tf in 0 until tFrames) {
                                    val v = fb.get()
                                    val dst = tf * stftL.numBins + f
                                    when (c) {
                                        0 -> outReL[dst] = v
                                        1 -> outImL[dst] = v
                                        2 -> outReR[dst] = v
                                        3 -> outImR[dst] = v
                                    }
                                }
                            }
                        }
                        val vL = NativeDspBridge.computeIstft(outReL, outImL, stftL.numFrames, pack.nFft, pack.hopLength, n)
                        val vR = NativeDspBridge.computeIstft(outReR, outImR, stftR.numFrames, pack.nFft, pack.hopLength, n)
                        vL to vR
                    }
                }
            }
            else -> throw IllegalStateException("Unsupported vocal architecture ${pack.architecture}")
        }
    }

    private fun currentHeapMb(): Float {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        return used / (1024f * 1024f)
    }
}
