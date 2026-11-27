package com.example.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class StftResult(
    val numFrames: Int,
    val numBins: Int,
    val real: FloatArray,
    val imag: FloatArray
)

data class RefinedMasks(
    val vocalMask: FloatArray,
    val drumMask: FloatArray,
    val melodyMask: FloatArray
)

object NativeDspBridge {

    val isNativeLoaded: Boolean = try {
        System.loadLibrary("stemx_dsp")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeResampleStereo(
        leftIn: FloatArray,
        rightIn: FloatArray,
        srcRate: Int,
        dstRate: Int
    ): FloatArray

    private external fun nativeComputeStft(
        audioIn: FloatArray,
        nFft: Int,
        hopLength: Int,
        outReal: FloatArray,
        outImag: FloatArray
    ): Int

    private external fun nativeComputeIstft(
        inReal: FloatArray,
        inImag: FloatArray,
        numFrames: Int,
        nFft: Int,
        hopLength: Int,
        outAudio: FloatArray,
        outSamples: Int
    )

    private external fun nativeRefineMasksHpssWiener(
        realL: FloatArray,
        imagL: FloatArray,
        realR: FloatArray,
        imagR: FloatArray,
        onnxVocalMask: FloatArray,
        onnxDrumMask: FloatArray,
        onnxMelodyMask: FloatArray,
        numFrames: Int,
        numBins: Int,
        sampleRate: Int,
        passes: Int,
        outVocalMask: FloatArray,
        outDrumMask: FloatArray,
        outMelodyMask: FloatArray
    )

    fun resampleStereo(
        left: FloatArray,
        right: FloatArray,
        srcRate: Int,
        dstRate: Int
    ): Pair<FloatArray, FloatArray> {
        if (srcRate == dstRate || left.isEmpty()) return left to right
        if (isNativeLoaded) {
            val packed = nativeResampleStereo(left, right, srcRate, dstRate)
            val dstLen = packed.size / 2
            return packed.copyOfRange(0, dstLen) to packed.copyOfRange(dstLen, packed.size)
        }
        return kotlinResampleStereo(left, right, srcRate, dstRate)
    }

    fun computeStft(audio: FloatArray, nFft: Int, hopLength: Int): StftResult {
        val pad = nFft / 2
        val paddedLen = audio.size + 2 * pad
        val numFrames = 1 + (paddedLen - nFft) / hopLength
        val numBins = nFft / 2 + 1
        val outReal = FloatArray(numFrames * numBins)
        val outImag = FloatArray(numFrames * numBins)
        if (isNativeLoaded) {
            nativeComputeStft(audio, nFft, hopLength, outReal, outImag)
        } else {
            kotlinComputeStft(audio, nFft, hopLength, outReal, outImag, numFrames, numBins)
        }
        return StftResult(numFrames, numBins, outReal, outImag)
    }

    fun computeIstft(
        real: FloatArray,
        imag: FloatArray,
        numFrames: Int,
        nFft: Int,
        hopLength: Int,
        outSamples: Int
    ): FloatArray {
        val out = FloatArray(outSamples)
        if (isNativeLoaded) {
            nativeComputeIstft(real, imag, numFrames, nFft, hopLength, out, outSamples)
        } else {
            kotlinComputeIstft(real, imag, numFrames, nFft, hopLength, out, outSamples)
        }
        return out
    }

    fun refineMasksHpssWiener(
        realL: FloatArray,
        imagL: FloatArray,
        realR: FloatArray,
        imagR: FloatArray,
        onnxVocalMask: FloatArray,
        onnxDrumMask: FloatArray,
        onnxMelodyMask: FloatArray,
        numFrames: Int,
        numBins: Int,
        sampleRate: Int,
        passes: Int
    ): RefinedMasks {
        val total = numFrames * numBins
        val outV = FloatArray(total)
        val outD = FloatArray(total)
        val outM = FloatArray(total)
        if (isNativeLoaded) {
            nativeRefineMasksHpssWiener(
                realL, imagL, realR, imagR,
                onnxVocalMask, onnxDrumMask, onnxMelodyMask,
                numFrames, numBins, sampleRate, passes,
                outV, outD, outM
            )
        } else {
            kotlinRefineMasksHpssWiener(
                realL, imagL, realR, imagR,
                onnxVocalMask, onnxDrumMask, onnxMelodyMask,
                numFrames, numBins, sampleRate, passes,
                outV, outD, outM
            )
        }
        return RefinedMasks(outV, outD, outM)
    }

    fun computeWaveformPeaks(
        left: FloatArray,
        right: FloatArray,
        targetBars: Int = 180
    ): List<Float> {
        if (left.isEmpty()) return List(targetBars) { 0f }
        val step = max(1, left.size / targetBars)
        val peaks = ArrayList<Float>(targetBars)
        var maxPeak = 1e-6f
        for (i in 0 until targetBars) {
            val start = i * step
            if (start >= left.size) {
                peaks.add(0f)
                continue
            }
            val end = min(left.size, start + step)
            var peak = 0f
            for (j in start until end) {
                val m = 0.5f * (abs(left[j]) + abs(right.getOrElse(j) { left[j] }))
                if (m > peak) peak = m
            }
            if (peak > maxPeak) maxPeak = peak
            peaks.add(peak)
        }
        val norm = if (maxPeak > 0.01f) 1f / maxPeak else 1f
        return peaks.map { (it * norm).coerceIn(0.02f, 1f) }
    }

    // --- Pure Kotlin fallback implementations (used on JVM Robolectric tests when Android .so is absent) ---

    private fun fftRadix2(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = (2.0 * PI / len * if (inverse) 1.0 else -1.0).toFloat()
            val wLenRe = cos(ang)
            val wLenIm = sin(ang)
            val half = len shr 1
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val u = i + k
                    val v = u + half
                    val uRe = re[u]
                    val uIm = im[u]
                    val vRe = re[v] * wRe - im[v] * wIm
                    val vIm = re[v] * wIm + im[v] * wRe
                    re[u] = uRe + vRe
                    im[u] = uIm + vIm
                    re[v] = uRe - vRe
                    im[v] = uIm - vIm
                    val nextRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            val inv = 1f / n
            for (i in 0 until n) {
                re[i] *= inv
                im[i] *= inv
            }
        }
    }

    private fun periodicHann(nFft: Int): FloatArray {
        return FloatArray(nFft) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / nFft))).toFloat()
        }
    }

    private fun kotlinResampleStereo(
        left: FloatArray,
        right: FloatArray,
        srcRate: Int,
        dstRate: Int
    ): Pair<FloatArray, FloatArray> {
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val dstLen = max(1, (left.size / ratio).roundToInt())
        val outL = FloatArray(dstLen)
        val outR = FloatArray(dstLen)

        fun sampleAt(arr: FloatArray, idx: Int): Float =
            arr[idx.coerceIn(0, arr.lastIndex)]

        fun cubic(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
            val a0 = -0.5f * y0 + 1.5f * y1 - 1.5f * y2 + 0.5f * y3
            val a1 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3
            val a2 = -0.5f * y0 + 0.5f * y2
            return ((a0 * t + a1) * t + a2) * t + y1
        }

        for (i in 0 until dstLen) {
            val pos = i * ratio
            val idx = floor(pos).toInt()
            val frac = (pos - idx).toFloat()
            outL[i] = cubic(
                sampleAt(left, idx - 1), sampleAt(left, idx),
                sampleAt(left, idx + 1), sampleAt(left, idx + 2), frac
            )
            outR[i] = cubic(
                sampleAt(right, idx - 1), sampleAt(right, idx),
                sampleAt(right, idx + 1), sampleAt(right, idx + 2), frac
            )
        }
        return outL to outR
    }

    private fun kotlinComputeStft(
        audio: FloatArray,
        nFft: Int,
        hopLength: Int,
        outReal: FloatArray,
        outImag: FloatArray,
        numFrames: Int,
        numBins: Int
    ) {
        val pad = nFft / 2
        val padded = FloatArray(audio.size + 2 * pad)
        audio.copyInto(padded, pad)
        for (i in 0 until pad) {
            padded[i] = audio[(pad - i).coerceAtMost(audio.lastIndex)]
            padded[pad + audio.size + i] = audio[(audio.size - 2 - i).coerceAtLeast(0)]
        }
        val window = periodicHann(nFft)
        val frameRe = FloatArray(nFft)
        val frameIm = FloatArray(nFft)
        for (f in 0 until numFrames) {
            val start = f * hopLength
            for (k in 0 until nFft) {
                frameRe[k] = padded[start + k] * window[k]
                frameIm[k] = 0f
            }
            fftRadix2(frameRe, frameIm, false)
            val offset = f * numBins
            for (b in 0 until numBins) {
                outReal[offset + b] = frameRe[b]
                outImag[offset + b] = frameIm[b]
            }
        }
    }

    private fun kotlinComputeIstft(
        inReal: FloatArray,
        inImag: FloatArray,
        numFrames: Int,
        nFft: Int,
        hopLength: Int,
        outAudio: FloatArray,
        outSamples: Int
    ) {
        val numBins = nFft / 2 + 1
        val pad = nFft / 2
        val paddedLen = outSamples + 2 * pad
        val accum = FloatArray(paddedLen)
        val winSum = FloatArray(paddedLen)
        val window = periodicHann(nFft)
        val frameRe = FloatArray(nFft)
        val frameIm = FloatArray(nFft)
        for (f in 0 until numFrames) {
            val offset = f * numBins
            frameRe[0] = inReal[offset]
            frameIm[0] = 0f
            for (b in 1 until nFft / 2) {
                frameRe[b] = inReal[offset + b]
                frameIm[b] = inImag[offset + b]
                frameRe[nFft - b] = inReal[offset + b]
                frameIm[nFft - b] = -inImag[offset + b]
            }
            frameRe[nFft / 2] = inReal[offset + nFft / 2]
            frameIm[nFft / 2] = 0f
            fftRadix2(frameRe, frameIm, true)
            val start = f * hopLength
            for (k in 0 until nFft) {
                if (start + k < paddedLen) {
                    val w = window[k]
                    accum[start + k] += frameRe[k] * w
                    winSum[start + k] += w * w
                }
            }
        }
        for (i in 0 until outSamples) {
            val denom = winSum[pad + i]
            outAudio[i] = if (denom > 1e-8f) accum[pad + i] / denom else accum[pad + i]
        }
    }

    private fun kotlinRefineMasksHpssWiener(
        realL: FloatArray,
        imagL: FloatArray,
        realR: FloatArray,
        imagR: FloatArray,
        onnxVocalMask: FloatArray,
        onnxDrumMask: FloatArray,
        onnxMelodyMask: FloatArray,
        numFrames: Int,
        numBins: Int,
        sampleRate: Int,
        passes: Int,
        outV: FloatArray,
        outD: FloatArray,
        outM: FloatArray
    ) {
        val total = numFrames * numBins
        val magMid = FloatArray(total)
        val magSide = FloatArray(total)
        val magTotal = FloatArray(total)
        for (idx in 0 until total) {
            val midRe = 0.5f * (realL[idx] + realR[idx])
            val midIm = 0.5f * (imagL[idx] + imagR[idx])
            val sideRe = 0.5f * (realL[idx] - realR[idx])
            val sideIm = 0.5f * (imagL[idx] - imagR[idx])
            magMid[idx] = sqrt(midRe * midRe + midIm * midIm)
            magSide[idx] = sqrt(sideRe * sideRe + sideIm * sideIm)
            magTotal[idx] = sqrt(
                realL[idx] * realL[idx] + imagL[idx] * imagL[idx] +
                    realR[idx] * realR[idx] + imagR[idx] * imagR[idx]
            ) * 0.70710678f
        }
        val harm = FloatArray(total)
        val perc = FloatArray(total)
        val half = if (passes >= 2) 5 else 3
        val scratch = FloatArray(2 * half + 1)
        for (f in 0 until numFrames) {
            for (b in 0 until numBins) {
                val idx = f * numBins + b
                var count = 0
                val f0 = max(0, f - half)
                val f1 = min(numFrames - 1, f + half)
                for (t in f0..f1) scratch[count++] = magTotal[t * numBins + b]
                scratch.sort(0, count)
                harm[idx] = scratch[count / 2]

                count = 0
                val b0 = max(0, b - half)
                val b1 = min(numBins - 1, b + half)
                for (k in b0..b1) scratch[count++] = magTotal[f * numBins + k]
                scratch.sort(0, count)
                perc[idx] = scratch[count / 2]
            }
        }
        val binHz = (sampleRate * 0.5f) / (numBins - 1)
        val wienerExp = if (passes >= 3) 2.0f else 1.75f
        for (f in 0 until numFrames) {
            for (b in 0 until numBins) {
                val idx = f * numBins + b
                val freq = b * binHz
                val hPow = (harm[idx] + 1e-7f).pow(wienerExp)
                val pPow = (perc[idx] + 1e-7f).pow(wienerExp)
                val percRatio = pPow / (hPow + pPow + 1e-7f)
                val harmRatio = 1f - percRatio
                val mid = magMid[idx]
                val side = magSide[idx]
                val centerCoherence = (mid * mid) / (mid * mid + side * side + 1e-8f)
                var vocalPrior = 0f
                if (freq in 95f..14500f) {
                    val lowRamp = min(1f, (freq - 95f) / 140f)
                    val highRamp = if (freq > 7500f) max(0.25f, 1f - (freq - 7500f) / 7000f) else 1f
                    vocalPrior = lowRamp * highRamp
                }
                var vRaw = onnxVocalMask[idx] * (0.45f + 0.55f * harmRatio) *
                    (0.32f + 0.68f * centerCoherence) * (0.20f + 0.80f * vocalPrior)
                if (freq in 240f..5500f && harmRatio > 0.55f && centerCoherence > 0.55f) {
                    vRaw += 0.22f * harmRatio * centerCoherence
                }
                var dRaw = onnxDrumMask[idx] * (0.35f + 0.65f * percRatio)
                if (freq < 140f && percRatio > 0.62f) dRaw *= 1.15f
                var mRaw = onnxMelodyMask[idx] * (0.40f + 0.60f * harmRatio)
                if (freq < 160f) mRaw += 0.35f * harmRatio
                mRaw += 0.25f * harmRatio * (1f - centerCoherence)
                val sum = vRaw + dRaw + mRaw + 1e-7f
                outV[idx] = (vRaw / sum).coerceIn(0f, 1f)
                outD[idx] = (dRaw / sum).coerceIn(0f, 1f)
                outM[idx] = (1f - outV[idx] - outD[idx]).coerceIn(0f, 1f)
            }
        }
    }
}
