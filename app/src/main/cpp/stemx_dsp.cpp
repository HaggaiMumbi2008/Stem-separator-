#include <jni.h>
#include <cmath>
#include <vector>
#include <algorithm>
#include <cstring>

namespace {

constexpr float kPi = 3.14159265358979323846f;

void fftRadix2(std::vector<float>& re, std::vector<float>& im, bool inverse) {
    const size_t n = re.size();
    for (size_t i = 1, j = 0; i < n; ++i) {
        size_t bit = n >> 1;
        for (; j & bit; bit >>= 1) {
            j ^= bit;
        }
        j ^= bit;
        if (i < j) {
            std::swap(re[i], re[j]);
            std::swap(im[i], im[j]);
        }
    }

    for (size_t len = 2; len <= n; len <<= 1) {
        const float ang = 2.0f * kPi / static_cast<float>(len) * (inverse ? 1.0f : -1.0f);
        const float wLenRe = std::cos(ang);
        const float wLenIm = std::sin(ang);
        for (size_t i = 0; i < n; i += len) {
            float wRe = 1.0f;
            float wIm = 0.0f;
            const size_t half = len >> 1;
            for (size_t j = 0; j < half; ++j) {
                const size_t uIdx = i + j;
                const size_t vIdx = uIdx + half;
                const float uRe = re[uIdx];
                const float uIm = im[uIdx];
                const float vRe = re[vIdx] * wRe - im[vIdx] * wIm;
                const float vIm = re[vIdx] * wIm + im[vIdx] * wRe;
                re[uIdx] = uRe + vRe;
                im[uIdx] = uIm + vIm;
                re[vIdx] = uRe - vRe;
                im[vIdx] = uIm - vIm;
                const float nextWRe = wRe * wLenRe - wIm * wLenIm;
                wIm = wRe * wLenIm + wIm * wLenRe;
                wRe = nextWRe;
            }
        }
    }

    if (inverse) {
        const float invN = 1.0f / static_cast<float>(n);
        for (size_t i = 0; i < n; ++i) {
            re[i] *= invN;
            im[i] *= invN;
        }
    }
}

std::vector<float> makePeriodicHann(int nFft) {
    std::vector<float> w(nFft);
    for (int i = 0; i < nFft; ++i) {
        w[i] = 0.5f * (1.0f - std::cos(2.0f * kPi * static_cast<float>(i) / static_cast<float>(nFft)));
    }
    return w;
}

float quickMedian(std::vector<float>& buf) {
    if (buf.empty()) return 0.0f;
    const size_t mid = buf.size() / 2;
    std::nth_element(buf.begin(), buf.begin() + mid, buf.end());
    return buf[mid];
}

} // namespace

extern "C" {

JNIEXPORT jfloatArray JNICALL
Java_com_example_audio_dsp_NativeDspBridge_nativeResampleStereo(
    JNIEnv* env, jobject,
    jfloatArray leftIn, jfloatArray rightIn,
    jint srcRate, jint dstRate
) {
    const jsize srcLen = env->GetArrayLength(leftIn);
    if (srcLen <= 0 || srcRate <= 0 || dstRate <= 0) {
        return env->NewFloatArray(0);
    }
    std::vector<float> l(srcLen), r(srcLen);
    env->GetFloatArrayRegion(leftIn, 0, srcLen, l.data());
    env->GetFloatArrayRegion(rightIn, 0, srcLen, r.data());

    const double ratio = static_cast<double>(srcRate) / static_cast<double>(dstRate);
    const jsize dstLen = std::max<jsize>(1, static_cast<jsize>(std::llround(srcLen / ratio)));
    std::vector<float> out(static_cast<size_t>(dstLen) * 2);

    auto cubic = [](float y0, float y1, float y2, float y3, float t) -> float {
        const float a0 = -0.5f * y0 + 1.5f * y1 - 1.5f * y2 + 0.5f * y3;
        const float a1 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
        const float a2 = -0.5f * y0 + 0.5f * y2;
        const float a3 = y1;
        return ((a0 * t + a1) * t + a2) * t + a3;
    };

    auto sampleAt = [](const std::vector<float>& arr, int idx) -> float {
        const int clamped = std::max(0, std::min(static_cast<int>(arr.size()) - 1, idx));
        return arr[clamped];
    };

    for (jsize i = 0; i < dstLen; ++i) {
        const double pos = i * ratio;
        const int idx = static_cast<int>(std::floor(pos));
        const float frac = static_cast<float>(pos - idx);
        out[i] = cubic(sampleAt(l, idx - 1), sampleAt(l, idx), sampleAt(l, idx + 1), sampleAt(l, idx + 2), frac);
        out[dstLen + i] = cubic(sampleAt(r, idx - 1), sampleAt(r, idx), sampleAt(r, idx + 1), sampleAt(r, idx + 2), frac);
    }

    jfloatArray result = env->NewFloatArray(dstLen * 2);
    env->SetFloatArrayRegion(result, 0, dstLen * 2, out.data());
    return result;
}

JNIEXPORT jint JNICALL
Java_com_example_audio_dsp_NativeDspBridge_nativeComputeStft(
    JNIEnv* env, jobject,
    jfloatArray audioIn, jint nFft, jint hopLength,
    jfloatArray outReal, jfloatArray outImag
) {
    const jsize nSamples = env->GetArrayLength(audioIn);
    if (nSamples <= 0 || nFft <= 0 || hopLength <= 0) return 0;

    std::vector<float> signal(nSamples);
    env->GetFloatArrayRegion(audioIn, 0, nSamples, signal.data());

    const int pad = nFft / 2;
    const int paddedLen = nSamples + 2 * pad;
    std::vector<float> padded(paddedLen, 0.0f);
    std::copy(signal.begin(), signal.end(), padded.begin() + pad);

    // Reflect pad edges to minimize boundary spectral leakage
    for (int i = 0; i < pad; ++i) {
        const int srcIdx = std::min(nSamples - 1, pad - i);
        padded[i] = signal[srcIdx];
        const int tailSrc = std::max(0, nSamples - 2 - i);
        padded[pad + nSamples + i] = signal[tailSrc];
    }

    const int numFrames = 1 + (paddedLen - nFft) / hopLength;
    const int numBins = nFft / 2 + 1;
    const std::vector<float> window = makePeriodicHann(nFft);

    std::vector<float> reOut(static_cast<size_t>(numFrames) * numBins);
    std::vector<float> imOut(static_cast<size_t>(numFrames) * numBins);
    std::vector<float> frameRe(nFft), frameIm(nFft);

    for (int f = 0; f < numFrames; ++f) {
        const int start = f * hopLength;
        for (int k = 0; k < nFft; ++k) {
            frameRe[k] = padded[start + k] * window[k];
            frameIm[k] = 0.0f;
        }
        fftRadix2(frameRe, frameIm, false);
        const size_t offset = static_cast<size_t>(f) * numBins;
        for (int b = 0; b < numBins; ++b) {
            reOut[offset + b] = frameRe[b];
            imOut[offset + b] = frameIm[b];
        }
    }

    const jsize totalBins = static_cast<jsize>(numFrames) * numBins;
    env->SetFloatArrayRegion(outReal, 0, totalBins, reOut.data());
    env->SetFloatArrayRegion(outImag, 0, totalBins, imOut.data());
    return numFrames;
}

JNIEXPORT void JNICALL
Java_com_example_audio_dsp_NativeDspBridge_nativeComputeIstft(
    JNIEnv* env, jobject,
    jfloatArray inReal, jfloatArray inImag,
    jint numFrames, jint nFft, jint hopLength,
    jfloatArray outAudio, jint outSamples
) {
    const int numBins = nFft / 2 + 1;
    const size_t totalSpec = static_cast<size_t>(numFrames) * numBins;
    std::vector<float> specRe(totalSpec), specIm(totalSpec);
    env->GetFloatArrayRegion(inReal, 0, static_cast<jsize>(totalSpec), specRe.data());
    env->GetFloatArrayRegion(inImag, 0, static_cast<jsize>(totalSpec), specIm.data());

    const int pad = nFft / 2;
    const int paddedLen = outSamples + 2 * pad;
    std::vector<float> accum(paddedLen, 0.0f);
    std::vector<float> winSum(paddedLen, 0.0f);
    const std::vector<float> window = makePeriodicHann(nFft);

    std::vector<float> frameRe(nFft), frameIm(nFft);

    for (int f = 0; f < numFrames; ++f) {
        const size_t offset = static_cast<size_t>(f) * numBins;
        frameRe[0] = specRe[offset];
        frameIm[0] = 0.0f;
        for (int b = 1; b < nFft / 2; ++b) {
            frameRe[b] = specRe[offset + b];
            frameIm[b] = specIm[offset + b];
            frameRe[nFft - b] = specRe[offset + b];
            frameIm[nFft - b] = -specIm[offset + b];
        }
        frameRe[nFft / 2] = specRe[offset + nFft / 2];
        frameIm[nFft / 2] = 0.0f;

        fftRadix2(frameRe, frameIm, true);

        const int start = f * hopLength;
        for (int k = 0; k < nFft; ++k) {
            if (start + k < paddedLen) {
                const float w = window[k];
                accum[start + k] += frameRe[k] * w;
                winSum[start + k] += w * w;
            }
        }
    }

    std::vector<float> output(outSamples, 0.0f);
    for (int i = 0; i < outSamples; ++i) {
        const float denom = winSum[pad + i];
        output[i] = (denom > 1e-8f) ? (accum[pad + i] / denom) : accum[pad + i];
    }

    env->SetFloatArrayRegion(outAudio, 0, outSamples, output.data());
}

JNIEXPORT void JNICALL
Java_com_example_audio_dsp_NativeDspBridge_nativeRefineMasksHpssWiener(
    JNIEnv* env, jobject,
    jfloatArray realL, jfloatArray imagL,
    jfloatArray realR, jfloatArray imagR,
    jfloatArray onnxVocalMask, jfloatArray onnxDrumMask, jfloatArray onnxMelodyMask,
    jint numFrames, jint numBins, jint sampleRate, jint passes,
    jfloatArray outVocalMask, jfloatArray outDrumMask, jfloatArray outMelodyMask
) {
    const size_t total = static_cast<size_t>(numFrames) * numBins;
    std::vector<float> rL(total), iL(total), rR(total), iR(total);
    std::vector<float> nnV(total), nnD(total), nnM(total);

    env->GetFloatArrayRegion(realL, 0, static_cast<jsize>(total), rL.data());
    env->GetFloatArrayRegion(imagL, 0, static_cast<jsize>(total), iL.data());
    env->GetFloatArrayRegion(realR, 0, static_cast<jsize>(total), rR.data());
    env->GetFloatArrayRegion(imagR, 0, static_cast<jsize>(total), iR.data());
    env->GetFloatArrayRegion(onnxVocalMask, 0, static_cast<jsize>(total), nnV.data());
    env->GetFloatArrayRegion(onnxDrumMask, 0, static_cast<jsize>(total), nnD.data());
    env->GetFloatArrayRegion(onnxMelodyMask, 0, static_cast<jsize>(total), nnM.data());

    std::vector<float> magMid(total), magSide(total), magTotal(total);
    for (size_t idx = 0; idx < total; ++idx) {
        const float midRe = 0.5f * (rL[idx] + rR[idx]);
        const float midIm = 0.5f * (iL[idx] + iR[idx]);
        const float sideRe = 0.5f * (rL[idx] - rR[idx]);
        const float sideIm = 0.5f * (iL[idx] - iR[idx]);
        magMid[idx] = std::sqrt(midRe * midRe + midIm * midIm);
        magSide[idx] = std::sqrt(sideRe * sideRe + sideIm * sideIm);
        magTotal[idx] = std::sqrt(rL[idx] * rL[idx] + iL[idx] * iL[idx] +
                                  rR[idx] * rR[idx] + iR[idx] * iR[idx]) * 0.70710678f;
    }

    // Iterative 2D Median HPSS (Harmonic along time, Percussive along frequency)
    std::vector<float> harm(total), perc(total);
    const int tHalf = (passes >= 2) ? 6 : 4;
    const int fHalf = (passes >= 2) ? 6 : 4;
    std::vector<float> buf;
    buf.reserve(std::max(2 * tHalf + 1, 2 * fHalf + 1));

    for (int f = 0; f < numFrames; ++f) {
        for (int b = 0; b < numBins; ++b) {
            const size_t idx = static_cast<size_t>(f) * numBins + b;
            buf.clear();
            const int fStart = std::max(0, f - tHalf);
            const int fEnd = std::min(numFrames - 1, f + tHalf);
            for (int t = fStart; t <= fEnd; ++t) {
                buf.push_back(magTotal[static_cast<size_t>(t) * numBins + b]);
            }
            harm[idx] = quickMedian(buf);

            buf.clear();
            const int bStart = std::max(0, b - fHalf);
            const int bEnd = std::min(numBins - 1, b + fHalf);
            for (int k = bStart; k <= bEnd; ++k) {
                buf.push_back(magTotal[static_cast<size_t>(f) * numBins + k]);
            }
            perc[idx] = quickMedian(buf);
        }
    }

    const float nyquist = static_cast<float>(sampleRate) * 0.5f;
    const float binHz = nyquist / static_cast<float>(numBins - 1);
    const float wienerExp = (passes >= 3) ? 2.0f : 1.75f;

    std::vector<float> outV(total), outD(total), outM(total);

    for (int f = 0; f < numFrames; ++f) {
        for (int b = 0; b < numBins; ++b) {
            const size_t idx = static_cast<size_t>(f) * numBins + b;
            const float freq = b * binHz;

            const float hPow = std::pow(harm[idx] + 1e-7f, wienerExp);
            const float pPow = std::pow(perc[idx] + 1e-7f, wienerExp);
            const float percRatio = pPow / (hPow + pPow + 1e-7f);
            const float harmRatio = 1.0f - percRatio;

            // Mid/Side spatial coherence (preserves stereo harmonies/doubles while isolating lead vocal)
            const float mid = magMid[idx];
            const float side = magSide[idx];
            const float centerCoherence = (mid * mid) / (mid * mid + side * side + 1e-8f);

            // Vocal formant & air frequency weighting (110 Hz fundamental to 14 kHz breath)
            float vocalFreqPrior = 0.0f;
            if (freq >= 95.0f && freq <= 14500.0f) {
                const float lowRamp = std::min(1.0f, (freq - 95.0f) / 140.0f);
                const float highRamp = (freq > 7500.0f) ? std::max(0.25f, 1.0f - (freq - 7500.0f) / 7000.0f) : 1.0f;
                vocalFreqPrior = lowRamp * highRamp;
            }

            // Combine ONNX neural mask with spatial-harmonic evidence
            float vRaw = nnV[idx] * (0.45f + 0.55f * harmRatio) *
                         (0.32f + 0.68f * centerCoherence) * (0.20f + 0.80f * vocalFreqPrior);
            // Preserve quiet vocal harmonies & breaths in upper-mid presence band
            if (freq >= 240.0f && freq <= 5500.0f && harmRatio > 0.55f && centerCoherence > 0.55f) {
                vRaw += 0.22f * harmRatio * centerCoherence;
            }

            // Drums: percussive vertical transients + sub-kick punch (<140Hz transient) + snare/hat air
            float dRaw = nnD[idx] * (0.35f + 0.65f * percRatio);
            if (freq < 140.0f && percRatio > 0.62f) {
                dRaw *= 1.15f;
            }

            // Melody: harmonic accompaniment (bass <160Hz harmonic + stereo/panned instruments + chords)
            float mRaw = nnM[idx] * (0.40f + 0.60f * harmRatio);
            if (freq < 160.0f) {
                mRaw += 0.35f * harmRatio;
            }
            // Stereo side harmonic energy belongs primarily to wide synths/guitars/pads/strings
            mRaw += 0.25f * harmRatio * (1.0f - centerCoherence);

            // Normalize to exact phase-coherent partition of unity
            const float sum = vRaw + dRaw + mRaw + 1e-7f;
            outV[idx] = std::max(0.0f, std::min(1.0f, vRaw / sum));
            outD[idx] = std::max(0.0f, std::min(1.0f, dRaw / sum));
            outM[idx] = std::max(0.0f, std::min(1.0f, 1.0f - outV[idx] - outD[idx]));
        }
    }

    // Temporal smoothing on vocal mask to prevent metallic chirps & preserve consonants/breaths
    if (passes >= 2 && numFrames >= 3) {
        std::vector<float> smoothV = outV;
        for (int f = 1; f < numFrames - 1; ++f) {
            for (int b = 0; b < numBins; ++b) {
                const size_t prev = static_cast<size_t>(f - 1) * numBins + b;
                const size_t curr = static_cast<size_t>(f) * numBins + b;
                const size_t next = static_cast<size_t>(f + 1) * numBins + b;
                const float vSmoothed = 0.2f * outV[prev] + 0.6f * outV[curr] + 0.2f * outV[next];
                smoothV[curr] = vSmoothed;
                const float remain = std::max(0.0f, 1.0f - vSmoothed);
                const float dmSum = outD[curr] + outM[curr] + 1e-7f;
                outD[curr] = remain * (outD[curr] / dmSum);
                outM[curr] = remain - outD[curr];
            }
        }
        outV.swap(smoothV);
    }

    env->SetFloatArrayRegion(outVocalMask, 0, static_cast<jsize>(total), outV.data());
    env->SetFloatArrayRegion(outDrumMask, 0, static_cast<jsize>(total), outD.data());
    env->SetFloatArrayRegion(outMelodyMask, 0, static_cast<jsize>(total), outM.data());
}

} // extern "C"
