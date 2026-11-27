package com.example.audio.analysis

import com.example.audio.dsp.NativeDspBridge
import com.example.audio.io.DecodedAudio
import com.example.domain.model.TempoAnalysis
import com.example.domain.model.TempoSegment
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object TempoAnalyzer {

    fun analyze(
        audio: DecodedAudio,
        drumsAudio: DecodedAudio? = null
    ): TempoAnalysis {
        val targetAudio = drumsAudio ?: audio
        val sr = targetAudio.sampleRate.coerceAtLeast(8000)
        val mono = FloatArray(targetAudio.numFrames) { i ->
            0.5f * (targetAudio.left[i] + targetAudio.right[i])
        }
        if (mono.size < sr) {
            return TempoAnalysis(
                primaryBpm = 120f,
                halfTimeBpm = 60f,
                doubleTimeBpm = 240f,
                confidencePercent = 0f,
                beatPositionsSec = emptyList(),
                tempoSegments = emptyList(),
                hasTempoVariation = false
            )
        }

        val nFft = 2048
        val hopLength = 512
        val frameRate = sr.toFloat() / hopLength.toFloat()
        val stft = NativeDspBridge.computeStft(mono, nFft, hopLength)
        val numFrames = stft.numFrames
        val numBins = stft.numBins
        val binHz = (sr * 0.5f) / (numBins - 1)

        // Multi-band log-compressed spectral flux (Kick 30-150Hz, Snare 150-2500Hz, Hats 2500-12kHz)
        val onsetEnv = FloatArray(numFrames)
        val prevLogMag = FloatArray(numBins)

        for (f in 0 until numFrames) {
            val offset = f * numBins
            var fluxLow = 0f
            var fluxMid = 0f
            var fluxHigh = 0f

            for (b in 1 until numBins) {
                val re = stft.real[offset + b]
                val im = stft.imag[offset + b]
                val mag = sqrt(re * re + im * im)
                val logMag = ln(1f + 100f * mag)
                val diff = max(0f, logMag - prevLogMag[b])
                prevLogMag[b] = logMag

                val freq = b * binHz
                when {
                    freq in 30f..150f -> fluxLow += diff
                    freq in 150f..2500f -> fluxMid += diff
                    freq in 2500f..12000f -> fluxHigh += diff
                }
            }
            onsetEnv[f] = if (f == 0) 0f else (1.35f * fluxLow + 1.0f * fluxMid + 0.85f * fluxHigh)
        }

        // Subtract local moving average (adaptive threshold / ODF whitening)
        val halfWin = (0.25f * frameRate).roundToInt().coerceAtLeast(3)
        val whitened = FloatArray(numFrames)
        for (f in 0 until numFrames) {
            val start = max(0, f - halfWin)
            val end = min(numFrames - 1, f + halfWin)
            var sum = 0f
            for (k in start..end) sum += onsetEnv[k]
            val mean = sum / (end - start + 1)
            whitened[f] = max(0f, onsetEnv[f] - 0.9f * mean)
        }

        val globalEstimate = estimateBpmWindow(whitened, 0, numFrames, frameRate)
        val beats = trackBeatsDynamicProgramming(whitened, globalEstimate.first, frameRate)

        // Sliding window tempo change detection (10s window, 5s hop)
        val winFrames = (10f * frameRate).roundToInt()
        val hopFrames = (5f * frameRate).roundToInt()
        val segments = mutableListOf<TempoSegment>()
        if (numFrames > winFrames) {
            var pos = 0
            while (pos + winFrames <= numFrames) {
                val (segBpm, segConf) = estimateBpmWindow(whitened, pos, pos + winFrames, frameRate)
                if (segConf > 25f) {
                    segments.add(
                        TempoSegment(
                            startSec = pos / frameRate,
                            endSec = (pos + winFrames) / frameRate,
                            bpm = (segBpm * 10f).roundToInt() / 10f
                        )
                    )
                }
                pos += hopFrames
            }
        }

        val hasVariation = if (segments.size >= 2) {
            val minSeg = segments.minOf { it.bpm }
            val maxSeg = segments.maxOf { it.bpm }
            (maxSeg - minSeg) > 4.0f
        } else {
            false
        }

        val cleanBpm = (globalEstimate.first * 10f).roundToInt() / 10f
        return TempoAnalysis(
            primaryBpm = cleanBpm,
            halfTimeBpm = ((cleanBpm * 0.5f) * 10f).roundToInt() / 10f,
            doubleTimeBpm = ((cleanBpm * 2.0f) * 10f).roundToInt() / 10f,
            confidencePercent = globalEstimate.second.coerceIn(0f, 99.5f),
            beatPositionsSec = beats,
            tempoSegments = segments,
            hasTempoVariation = hasVariation
        )
    }

    private fun estimateBpmWindow(
        odf: FloatArray,
        startIdx: Int,
        endIdx: Int,
        frameRate: Float
    ): Pair<Float, Float> {
        val len = endIdx - startIdx
        if (len < 32) return 120f to 0f

        val minBpm = 56
        val maxBpm = 204
        val scores = FloatArray(maxBpm - minBpm + 1)

        // Autocorrelation + harmonic comb scoring across integer BPM grid
        var maxScore = 1e-9f
        var sumScore = 0f
        var bestIdx = 0

        for (bpm in minBpm..maxBpm) {
            val periodFrames = (60f * frameRate) / bpm
            var combScore = 0f
            for (harmonic in 1..4) {
                val lag = (periodFrames * harmonic).roundToInt()
                if (lag >= len - 2) continue
                var acf = 0f
                val count = len - lag
                for (i in 0 until count) {
                    acf += odf[startIdx + i] * odf[startIdx + i + lag]
                }
                acf /= count.toFloat()
                val weight = 1f / harmonic
                combScore += acf * weight
            }
            // Perceptual log-Gaussian prior around 118 BPM to resolve half/double octave ties
            val logDist = ln(bpm / 118.0) / 0.55
            val prior = exp(-0.5 * logDist * logDist).toFloat()
            val weighted = combScore * (0.55f + 0.45f * prior)

            val idx = bpm - minBpm
            scores[idx] = weighted
            sumScore += weighted
            if (weighted > maxScore) {
                maxScore = weighted
                bestIdx = idx
            }
        }

        // Sub-BPM parabolic interpolation
        val refinedBpm = if (bestIdx in 1 until scores.lastIndex) {
            val y0 = scores[bestIdx - 1]
            val y1 = scores[bestIdx]
            val y2 = scores[bestIdx + 1]
            val denom = 2f * (y0 - 2f * y1 + y2)
            val delta = if (abs(denom) > 1e-9f) ((y0 - y2) / denom).coerceIn(-0.5f, 0.5f) else 0f
            (minBpm + bestIdx + delta)
        } else {
            (minBpm + bestIdx).toFloat()
        }

        val meanScore = sumScore / scores.size
        val peakToMean = maxScore / (meanScore + 1e-9f)
        val confidence = ((peakToMean - 1.0f) * 28f).coerceIn(5f, 99f)
        return refinedBpm to confidence
    }

    private fun trackBeatsDynamicProgramming(
        odf: FloatArray,
        bpm: Float,
        frameRate: Float
    ): List<Float> {
        val n = odf.size
        val period = ((60f * frameRate) / bpm.coerceIn(45f, 220f)).coerceAtLeast(4f)
        val maxVal = odf.maxOrNull()?.coerceAtLeast(1e-6f) ?: 1f
        val normOdf = FloatArray(n) { odf[it] / maxVal }

        val cumScore = FloatArray(n)
        val backPtr = IntArray(n) { -1 }
        val minLag = max(2, (0.5 * period).roundToInt())
        val maxLag = min(n - 1, (2.0 * period).roundToInt())
        val tightness = 100.0f

        for (t in 0 until n) {
            var bestPrevScore = -1e9f
            var bestPrev = -1
            val startLag = max(0, t - maxLag)
            val endLag = t - minLag
            if (endLag >= startLag) {
                for (p in startLag..endLag) {
                    val dt = (t - p).toFloat()
                    val logErr = ln(dt / period)
                    val penalty = tightness * logErr * logErr
                    val cand = cumScore[p] - penalty
                    if (cand > bestPrevScore) {
                        bestPrevScore = cand
                        bestPrev = p
                    }
                }
            }
            cumScore[t] = normOdf[t] + if (bestPrev >= 0 && bestPrevScore > 0f) bestPrevScore else 0f
            backPtr[t] = bestPrev
        }

        // Backtrack from highest score in trailing tail
        val tailStart = max(0, n - (2f * period).roundToInt())
        var endFrame = tailStart
        var bestEndScore = -1e9f
        for (t in tailStart until n) {
            if (cumScore[t] > bestEndScore) {
                bestEndScore = cumScore[t]
                endFrame = t
            }
        }

        val beatFrames = ArrayList<Int>()
        var cur = endFrame
        while (cur >= 0) {
            beatFrames.add(cur)
            cur = backPtr[cur]
        }
        beatFrames.reverse()
        return beatFrames.map { it / frameRate }
    }
}
