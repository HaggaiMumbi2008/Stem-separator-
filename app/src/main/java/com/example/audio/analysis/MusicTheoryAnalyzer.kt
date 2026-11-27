package com.example.audio.analysis

import com.example.audio.dsp.NativeDspBridge
import com.example.audio.io.DecodedAudio
import com.example.domain.model.ChordSegment
import com.example.domain.model.MusicTheoryAnalysis
import com.example.domain.model.ScaleCandidate
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object MusicTheoryAnalyzer {

    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    // Scale interval bitmasks (12-bin chromagram templates)
    private data class ScaleTemplate(val name: String, val weights: FloatArray)

    private val SCALE_TEMPLATES = listOf(
        // Krumhansl-Kessler / harmonic-aware weights
        ScaleTemplate(
            "Major",
            floatArrayOf(6.35f, 0.2f, 3.48f, 0.2f, 4.38f, 4.09f, 0.2f, 5.19f, 0.2f, 3.66f, 0.2f, 2.88f)
        ),
        ScaleTemplate(
            "Natural Minor",
            floatArrayOf(6.33f, 0.2f, 3.52f, 5.38f, 0.2f, 3.53f, 0.2f, 4.75f, 3.98f, 0.2f, 3.34f, 0.2f)
        ),
        ScaleTemplate(
            "Harmonic Minor",
            floatArrayOf(6.33f, 0.2f, 3.52f, 5.38f, 0.2f, 3.53f, 0.2f, 4.75f, 4.05f, 0.2f, 0.1f, 3.85f)
        ),
        ScaleTemplate(
            "Melodic Minor",
            floatArrayOf(6.33f, 0.2f, 3.52f, 5.38f, 0.2f, 3.53f, 0.2f, 4.75f, 0.1f, 3.70f, 0.1f, 3.85f)
        ),
        ScaleTemplate(
            "Dorian",
            floatArrayOf(6.10f, 0.2f, 3.60f, 5.20f, 0.2f, 3.80f, 0.2f, 4.80f, 0.2f, 3.85f, 3.30f, 0.2f)
        ),
        ScaleTemplate(
            "Mixolydian",
            floatArrayOf(6.10f, 0.2f, 3.50f, 0.2f, 4.45f, 3.90f, 0.2f, 5.10f, 0.2f, 3.50f, 3.60f, 0.2f)
        )
    )

    private data class ChordQuality(val suffix: String, val intervals: IntArray)

    private val CHORD_QUALITIES = listOf(
        ChordQuality("", intArrayOf(0, 4, 7)),
        ChordQuality("m", intArrayOf(0, 3, 7)),
        ChordQuality("maj7", intArrayOf(0, 4, 7, 11)),
        ChordQuality("m7", intArrayOf(0, 3, 7, 10)),
        ChordQuality("7", intArrayOf(0, 4, 7, 10)),
        ChordQuality("dim", intArrayOf(0, 3, 6)),
        ChordQuality("aug", intArrayOf(0, 4, 8))
    )

    fun analyze(
        melodyAudio: DecodedAudio,
        vocalsAudio: DecodedAudio? = null
    ): MusicTheoryAnalysis {
        val sr = melodyAudio.sampleRate.coerceAtLeast(8000)
        val n = melodyAudio.numFrames
        val mono = FloatArray(n) { i ->
            val m = 0.5f * (melodyAudio.left[i] + melodyAudio.right[i])
            val v = if (vocalsAudio != null && i < vocalsAudio.numFrames) {
                0.35f * (vocalsAudio.left[i] + vocalsAudio.right[i])
            } else {
                0f
            }
            m + v
        }

        if (mono.size < sr) {
            return MusicTheoryAnalysis(
                rootNote = "C",
                scaleType = "Major",
                keyLabel = "C Major",
                confidencePercent = 0f,
                isAmbiguous = true,
                uncertaintyNote = "Audio too short for reliable tonal analysis.",
                alternativeScales = emptyList(),
                tuningCentsOffset = 0f,
                chordProgression = emptyList(),
                detectedNotes = emptyList(),
                chromagram12 = List(12) { 0f }
            )
        }

        val nFft = 8192
        val hopLength = 4096
        val stft = NativeDspBridge.computeStft(mono, nFft, hopLength)
        val numFrames = stft.numFrames
        val numBins = stft.numBins
        val binHz = (sr * 0.5f) / (numBins - 1)
        val frameRate = sr.toFloat() / hopLength.toFloat()

        // 1. Estimate tuning offset relative to A4 = 440 Hz (-50..+50 cents)
        var centsSum = 0.0
        var centsWeight = 0.0
        for (f in 0 until numFrames) {
            val offset = f * numBins
            for (b in 2 until numBins - 1) {
                val freq = b * binHz
                if (freq < 90f || freq > 1600f) continue
                val mag = magAt(stft.real, stft.imag, offset + b)
                val prev = magAt(stft.real, stft.imag, offset + b - 1)
                val next = magAt(stft.real, stft.imag, offset + b + 1)
                if (mag > prev && mag > next && mag > 1e-3f) {
                    val midiFloat = 69.0 + 12.0 * (ln(freq / 440.0) / ln(2.0))
                    val centsDev = (midiFloat - midiFloat.roundToInt()) * 100.0
                    centsSum += centsDev * mag
                    centsWeight += mag
                }
            }
        }
        val tuningCents = if (centsWeight > 1e-6) {
            (centsSum / centsWeight).toFloat().coerceIn(-48f, 48f)
        } else {
            0f
        }
        val refA4 = 440.0 * Math.pow(2.0, tuningCents / 1200.0)

        // 2. Compute frame-by-frame HPCP (12-bin chromagram)
        val frameChromas = Array(numFrames) { FloatArray(12) }
        val globalChroma = FloatArray(12)

        for (f in 0 until numFrames) {
            val offset = f * numBins
            val chroma = frameChromas[f]
            for (b in 2 until numBins - 1) {
                val freq = b * binHz
                if (freq < 55f || freq > 3520f) continue
                val mag = magAt(stft.real, stft.imag, offset + b)
                if (mag < 1e-5f) continue

                val midiFloat = 69.0 + 12.0 * (ln(freq / refA4) / ln(2.0))
                val nearestMidi = midiFloat.roundToInt()
                val distSemitones = abs(midiFloat - nearestMidi)
                if (distSemitones < 0.45) {
                    val weight = cosWeight(distSemitones / 0.45) * mag
                    val pitchClass = ((nearestMidi % 12) + 12) % 12
                    chroma[pitchClass] += weight.toFloat()
                }
            }
            for (pc in 0 until 12) {
                globalChroma[pc] += chroma[pc]
            }
        }

        val maxGlobal = globalChroma.maxOrNull()?.coerceAtLeast(1e-6f) ?: 1f
        val normChroma = FloatArray(12) { globalChroma[it] / maxGlobal }

        // 3. Score all 12 roots x 6 scale templates with explicit minor 6th/7th discrimination
        val candidates = mutableListOf<ScaleCandidate>()
        for (root in 0 until 12) {
            for (template in SCALE_TEMPLATES) {
                var score = cosineCorrelation(normChroma, template.weights, root)

                // Explicit discrimination between Natural, Harmonic, Melodic Minor, and Dorian
                val nat6 = normChroma[(root + 8) % 12]
                val maj6 = normChroma[(root + 9) % 12]
                val nat7 = normChroma[(root + 10) % 12]
                val maj7 = normChroma[(root + 11) % 12]

                when (template.name) {
                    "Harmonic Minor" -> {
                        if (maj7 > nat7 * 1.15f && maj7 > 0.18f) score += 0.06f
                        if (nat7 > maj7 * 1.4f) score -= 0.08f
                    }
                    "Melodic Minor" -> {
                        if (maj6 > nat6 * 1.1f && maj7 > nat7 * 1.1f && maj6 > 0.18f && maj7 > 0.18f) {
                            score += 0.07f
                        } else {
                            score -= 0.06f
                        }
                    }
                    "Natural Minor" -> {
                        if (maj7 > nat7 * 1.35f && maj7 > 0.25f) score -= 0.04f
                    }
                    "Dorian" -> {
                        if (maj6 > nat6 * 1.25f && nat7 > maj7 * 1.15f) score += 0.05f
                    }
                }

                val pct = ((score.coerceIn(0f, 1f)) * 100f)
                candidates.add(
                    ScaleCandidate(
                        rootNote = NOTE_NAMES[root],
                        scaleType = template.name,
                        confidencePercent = (pct * 10f).roundToInt() / 10f
                    )
                )
            }
        }

        val sorted = candidates.sortedByDescending { it.confidencePercent }
        val top = sorted.first()
        val second = sorted.getOrNull(1)
        val gap = if (second != null) top.confidencePercent - second.confidencePercent else 100f
        val isAmbiguous = gap < 3.5f || top.confidencePercent < 62f

        val uncertaintyNote = when {
            top.confidencePercent < 55f ->
                "High harmonic/chromatic ambiguity detected; multiple modal interpretations are plausible."
            isAmbiguous && second != null ->
                "Close tonal match between ${top.rootNote} ${top.scaleType} (${top.confidencePercent}%) and ${second.rootNote} ${second.scaleType} (${second.confidencePercent}%)."
            else ->
                "Clear tonal center with strong harmonic profile consistency."
        }

        // 4. Detected active notes (>32% of strongest pitch class)
        val detectedNotes = (0 until 12)
            .filter { normChroma[it] >= 0.32f }
            .sortedByDescending { normChroma[it] }
            .map { NOTE_NAMES[it] }

        // 5. Windowed Chord Progression (~1.8s blocks collapsed cleanly)
        val winFrames = max(2, (1.8f * frameRate).roundToInt())
        val rawChords = mutableListOf<ChordSegment>()
        var f = 0
        while (f < numFrames) {
            val end = min(numFrames, f + winFrames)
            val blockChroma = FloatArray(12)
            for (k in f until end) {
                for (pc in 0 until 12) blockChroma[pc] += frameChromas[k][pc]
            }
            val blockEnergy = blockChroma.sum()
            if (blockEnergy > 1e-4f) {
                val (label, conf) = matchBestChord(blockChroma)
                val startSec = f / frameRate
                val endSec = end / frameRate
                val prev = rawChords.lastOrNull()
                if (prev != null && prev.chordLabel == label) {
                    rawChords[rawChords.lastIndex] = prev.copy(
                        endSec = endSec,
                        confidence = max(prev.confidence, conf)
                    )
                } else {
                    rawChords.add(ChordSegment(startSec, endSec, label, conf))
                }
            }
            f = end
        }

        return MusicTheoryAnalysis(
            rootNote = top.rootNote,
            scaleType = top.scaleType,
            keyLabel = "${top.rootNote} ${top.scaleType}",
            confidencePercent = top.confidencePercent,
            isAmbiguous = isAmbiguous,
            uncertaintyNote = uncertaintyNote,
            alternativeScales = sorted.drop(1).take(3),
            tuningCentsOffset = (tuningCents * 10f).roundToInt() / 10f,
            chordProgression = rawChords.take(32),
            detectedNotes = detectedNotes,
            chromagram12 = normChroma.toList()
        )
    }

    private fun matchBestChord(chroma: FloatArray): Pair<String, Float> {
        val maxV = chroma.maxOrNull()?.coerceAtLeast(1e-6f) ?: 1f
        val norm = FloatArray(12) { chroma[it] / maxV }
        var bestLabel = "N.C."
        var bestScore = -1f
        for (root in 0 until 12) {
            for (q in CHORD_QUALITIES) {
                val tpl = FloatArray(12)
                for (iv in q.intervals) tpl[(root + iv) % 12] = 1f
                // Slight preference for triads over 7th chords unless 7th tone is clearly present
                val penalty = if (q.intervals.size > 3) 0.94f else 1.0f
                val sim = cosineCorrelation(norm, tpl, 0) * penalty
                if (sim > bestScore) {
                    bestScore = sim
                    bestLabel = "${NOTE_NAMES[root]}${q.suffix}"
                }
            }
        }
        return bestLabel to (bestScore.coerceIn(0f, 1f) * 100f)
    }

    private fun cosineCorrelation(a: FloatArray, b: FloatArray, shift: Int): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in 0 until 12) {
            val av = a[(i + shift) % 12]
            val bv = b[i]
            dot += av * bv
            na += av * av
            nb += bv * bv
        }
        val denom = sqrt(na * nb)
        return if (denom > 1e-8f) dot / denom else 0f
    }

    private fun magAt(real: FloatArray, imag: FloatArray, idx: Int): Float {
        return sqrt(real[idx] * real[idx] + imag[idx] * imag[idx])
    }

    private fun cosWeight(normDist: Double): Double {
        return 0.5 * (1.0 + kotlin.math.cos(Math.PI * normDist))
    }
}
