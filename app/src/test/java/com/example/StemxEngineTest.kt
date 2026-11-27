package com.example

import com.example.audio.ai.OnnxModelInspector
import com.example.audio.ai.OnnxProtoBuilder
import com.example.audio.ai.OnnxStemSeparator
import com.example.audio.analysis.MusicTheoryAnalyzer
import com.example.audio.analysis.TempoAnalyzer
import com.example.audio.dsp.NativeDspBridge
import com.example.audio.io.DecodedAudio
import com.example.audio.io.WavCodec
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelArchitecture
import com.example.domain.model.SeparationQuality
import com.example.domain.model.WavBitDepth
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

class StemxEngineTest {

    @Test
    fun `onnx core spectral mask graph builds, inspects, and separates 3 synchronized WAV stems`() = runBlocking {
        val tmpDir = Files.createTempDirectory("stemx_onnx_test").toFile()
        try {
            val modelsDir = File(tmpDir, "models")
            val (onnxFile, sha) = OnnxProtoBuilder.ensureCoreModelFile(modelsDir)
            assertTrue(onnxFile.exists() && onnxFile.length() > 512L)
            assertTrue(sha.length == 64)

            val packInfo = OnnxModelInspector.inspectOnnxFile(
                file = onnxFile,
                displayName = "STEMX Core ONNX v1",
                isBuiltIn = true
            )
            assertEquals(ModelArchitecture.STEMX_CORE_ONNX, packInfo.architecture)
            assertEquals("features", packInfo.inputName)
            assertEquals("masks", packInfo.outputName)

            // Build 3-second 44.1 kHz stereo musical mix:
            // - Centered lead vocal formant (523Hz + 1046Hz, center panned)
            // - Transient drums at 120 BPM (kick + snare clicks every 0.5s)
            // - Wide stereo melody pad (A3=220Hz, C4=261.6Hz, E4=329.6Hz)
            val sr = 44100
            val n = sr * 3
            val left = FloatArray(n)
            val right = FloatArray(n)
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                val vocal = 0.35 * sin(2.0 * PI * 523.25 * t) + 0.15 * sin(2.0 * PI * 1046.5 * t)
                val beatPhase = (t % 0.5)
                val kick = if (beatPhase < 0.08) 0.45 * exp(-beatPhase * 45.0) * sin(2.0 * PI * 65.0 * beatPhase) else 0.0
                val melL = 0.25 * sin(2.0 * PI * 220.0 * t) + 0.15 * sin(2.0 * PI * 329.63 * t)
                val melR = 0.25 * sin(2.0 * PI * 261.63 * t) + 0.15 * sin(2.0 * PI * 329.63 * t)
                left[i] = (vocal + kick + melL).toFloat().coerceIn(-1f, 1f)
                right[i] = (vocal + kick + melR).toFloat().coerceIn(-1f, 1f)
            }

            val mix = DecodedAudio(sr, 2, left, right)
            val outDir = File(tmpDir, "out")
            val separator = OnnxStemSeparator()
            val result = separator.separateToThreeStems(
                audio = mix,
                outputDir = outDir,
                quality = SeparationQuality.HIGH_QUALITY,
                vocalPack = packInfo,
                fullStemPack = packInfo,
                executionProvider = ExecutionProvider.CPU_XNNPACK,
                threads = 2
            ) { _, _ -> }
            separator.releaseSessions()

            assertTrue(result.vocalsFile.exists())
            assertTrue(result.drumsFile.exists())
            assertTrue(result.melodyFile.exists())

            val vDec = WavCodec.readWav(result.vocalsFile)
            val dDec = WavCodec.readWav(result.drumsFile)
            val mDec = WavCodec.readWav(result.melodyFile)

            assertEquals(n, vDec.numFrames)
            assertEquals(n, dDec.numFrames)
            assertEquals(n, mDec.numFrames)

            assertTrue(rms(vDec.left) > 0.01f)
            assertTrue(rms(dDec.left) > 0.005f)
            assertTrue(rms(mDec.left) > 0.01f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `wav codec roundtrips 16-bit, 24-bit, and 32-bit float stereo files cleanly`() {
        val tmpDir = Files.createTempDirectory("stemx_wav_test").toFile()
        try {
            val sr = 48000
            val n = 4800
            val left = FloatArray(n) { i -> (0.7 * sin(2.0 * PI * 440.0 * i / sr)).toFloat() }
            val right = FloatArray(n) { i -> (0.5 * sin(2.0 * PI * 660.0 * i / sr)).toFloat() }

            for (bitDepth in WavBitDepth.entries) {
                val f = File(tmpDir, "test_${bitDepth.bits}.wav")
                WavCodec.writeWav(f, left, right, sr, bitDepth)
                val decoded = WavCodec.readWav(f)
                assertEquals(sr, decoded.sampleRate)
                assertEquals(n, decoded.numFrames)
                val err = abs(decoded.left[123] - left[123])
                assertTrue("Error too high for ${bitDepth.label}: $err", err < 0.001f)
            }

            val (l44, r44) = NativeDspBridge.resampleStereo(left, right, 48000, 44100)
            assertTrue(l44.size in 4405..4415)
            assertEquals(l44.size, r44.size)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `tempo analyzer detects 124 BPM drum pulse and beat positions`() {
        val sr = 44100
        val bpmTarget = 124.0
        val beatPeriod = 60.0 / bpmTarget
        val seconds = 8
        val n = sr * seconds
        val left = FloatArray(n)
        val right = FloatArray(n)

        var nextBeat = 0.1
        while (nextBeat < seconds - 0.1) {
            val startIdx = (nextBeat * sr).toInt()
            val len = minOf(n - startIdx, (0.09 * sr).toInt())
            for (k in 0 until len) {
                val dt = k.toDouble() / sr
                val env = exp(-dt * 42.0)
                val sample = (0.85 * env * sin(2.0 * PI * (95.0 - 40.0 * dt / 0.09) * dt)).toFloat()
                left[startIdx + k] += sample
                right[startIdx + k] += sample
            }
            nextBeat += beatPeriod
        }

        val analysis = TempoAnalyzer.analyze(DecodedAudio(sr, 2, left, right))
        assertTrue(
            "Expected ~124 BPM, got ${analysis.primaryBpm}",
            abs(analysis.primaryBpm - 124.0f) <= 2.5f
        )
        assertTrue(analysis.beatPositionsSec.size >= 10)
        assertTrue(analysis.confidencePercent > 30f)
    }

    @Test
    fun `music theory analyzer distinguishes A Harmonic Minor from Natural Minor`() {
        val sr = 44100
        val seconds = 6
        val n = sr * seconds
        val left = FloatArray(n)
        val right = FloatArray(n)

        // Play A Harmonic Minor chords & melody: Am (A,C,E) + E7 (E,G#,B,D) + Dm (D,F,A) + E7 (E,G#,B)
        // G# (415.30 Hz) is the raised 7th characteristic of A Harmonic Minor!
        val freqs = listOf(220.0, 261.63, 329.63, 293.66, 349.23, 415.30, 493.88)
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            var s = 0.0
            for (f in freqs) {
                s += 0.12 * sin(2.0 * PI * f * t)
            }
            left[i] = s.toFloat()
            right[i] = s.toFloat()
        }

        val theory = MusicTheoryAnalyzer.analyze(DecodedAudio(sr, 2, left, right))
        assertEquals("A", theory.rootNote)
        assertEquals("Harmonic Minor", theory.scaleType)
        assertTrue(theory.detectedNotes.contains("G#"))
        assertTrue(theory.confidencePercent > 50f)
    }

    @Test
    fun `fast, high, and maximum quality modes execute distinct pipelines and preserve sample alignment`() = runBlocking {
        val tmpDir = Files.createTempDirectory("stemx_modes_test").toFile()
        try {
            val (onnxFile, _) = OnnxProtoBuilder.ensureCoreModelFile(File(tmpDir, "models"))
            val packInfo = OnnxModelInspector.inspectOnnxFile(onnxFile, "STEMX Core ONNX v1", isBuiltIn = true)

            val sr = 44100
            val n = sr * 2
            val left = FloatArray(n)
            val right = FloatArray(n)
            // Vocal harmony (center + stereo double) + Afrobeat log-drum/shaker + Amapiano chord pad
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                val leadVocal = 0.30 * sin(2.0 * PI * 392.0 * t)
                val harmonyL = 0.14 * sin(2.0 * PI * 493.88 * t)
                val harmonyR = 0.14 * sin(2.0 * PI * 587.33 * t)
                val shaker = if (((t * 8.0) % 1.0) < 0.04) 0.20 * sin(2.0 * PI * 6800.0 * t) else 0.0
                val bass = 0.28 * sin(2.0 * PI * 98.0 * t)
                left[i] = (leadVocal + harmonyL + shaker + bass).toFloat().coerceIn(-1f, 1f)
                right[i] = (leadVocal + harmonyR + shaker + bass).toFloat().coerceIn(-1f, 1f)
            }
            val mix = DecodedAudio(sr, 2, left, right)
            val separator = OnnxStemSeparator()

            for (quality in SeparationQuality.entries) {
                val res = separator.separateToThreeStems(
                    audio = mix,
                    outputDir = File(tmpDir, "out_${quality.name}"),
                    quality = quality,
                    vocalPack = packInfo,
                    fullStemPack = packInfo,
                    executionProvider = ExecutionProvider.CPU_XNNPACK,
                    threads = 2
                ) { _, _ -> }
                assertEquals(n, WavCodec.readWav(res.vocalsFile).numFrames)
                assertEquals(n, WavCodec.readWav(res.drumsFile).numFrames)
                assertEquals(n, WavCodec.readWav(res.melodyFile).numFrames)
                assertTrue(res.engineUsedSummary.contains(quality.label))
            }
            separator.releaseSessions()
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    private fun rms(arr: FloatArray): Float {
        var sum = 0.0
        for (v in arr) sum += v * v
        return sqrt(sum / arr.size.coerceAtLeast(1)).toFloat()
    }
}
