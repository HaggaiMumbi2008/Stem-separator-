package com.example.audio.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.audio.io.DecodedAudio
import com.example.audio.io.WavCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh

data class StemTrackControl(
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val isSolo: Boolean = false,
    val meterLevel: Float = 0f
)

data class PlaybackUiState(
    val isLoaded: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val sampleRate: Int = 44100,
    val compareOriginalMix: Boolean = false,
    val masterVolume: Float = 1.0f,
    val vocals: StemTrackControl = StemTrackControl(),
    val drums: StemTrackControl = StemTrackControl(),
    val melody: StemTrackControl = StemTrackControl()
)

/**
 * Sample-accurate, zero-drift synchronized 3-stem mixer using a single stereo AudioTrack.
 */
class StemAudioPlayer(private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    @Volatile private var vocalsAudio: DecodedAudio? = null
    @Volatile private var drumsAudio: DecodedAudio? = null
    @Volatile private var melodyAudio: DecodedAudio? = null
    @Volatile private var mixAudio: DecodedAudio? = null

    @Volatile private var totalFrames: Int = 0
    @Volatile private var sampleRate: Int = 44100
    @Volatile private var cursorFrame: Int = 0
    @Volatile private var playing: Boolean = false

    private var playbackJob: Job? = null

    suspend fun loadStems(
        vocalsPath: String,
        drumsPath: String,
        melodyPath: String,
        mixPath: String
    ) = withContext(Dispatchers.IO) {
        stop()
        val vFile = File(vocalsPath)
        val dFile = File(drumsPath)
        val mFile = File(melodyPath)
        if (!vFile.exists() || !dFile.exists() || !mFile.exists()) {
            _state.update { it.copy(isLoaded = false) }
            return@withContext
        }

        val v = WavCodec.readWav(vFile)
        val d = WavCodec.readWav(dFile)
        val m = WavCodec.readWav(mFile)
        val mix = File(mixPath).takeIf { it.exists() }?.let { WavCodec.readWav(it) }

        vocalsAudio = v
        drumsAudio = d
        melodyAudio = m
        mixAudio = mix

        sampleRate = v.sampleRate.coerceAtLeast(8000)
        totalFrames = minOf(v.numFrames, d.numFrames, m.numFrames)
        cursorFrame = 0

        _state.value = PlaybackUiState(
            isLoaded = true,
            isPlaying = false,
            positionMs = 0L,
            durationMs = ((totalFrames.toDouble() / sampleRate) * 1000.0).toLong(),
            sampleRate = sampleRate
        )
    }

    fun togglePlayPause() {
        if (!_state.value.isLoaded) return
        if (playing) pause() else play()
    }

    fun play() {
        if (!_state.value.isLoaded || playing) return
        if (cursorFrame >= totalFrames - 1) cursorFrame = 0
        playing = true
        _state.update { it.copy(isPlaying = true) }

        playbackJob = scope.launch(Dispatchers.IO) {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(8192)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            val chunkFrames = 2048
            val pcmBytes = ByteArray(chunkFrames * 4)

            try {
                track.play()
                while (isActive && playing) {
                    val v = vocalsAudio ?: break
                    val d = drumsAudio ?: break
                    val m = melodyAudio ?: break
                    val mix = mixAudio

                    val start = cursorFrame
                    if (start >= totalFrames) {
                        cursorFrame = 0
                        playing = false
                        _state.update {
                            it.copy(
                                isPlaying = false,
                                positionMs = 0L,
                                vocals = it.vocals.copy(meterLevel = 0f),
                                drums = it.drums.copy(meterLevel = 0f),
                                melody = it.melody.copy(meterLevel = 0f)
                            )
                        }
                        break
                    }

                    val count = min(chunkFrames, totalFrames - start)
                    val cur = _state.value
                    val anySolo = cur.vocals.isSolo || cur.drums.isSolo || cur.melody.isSolo

                    val gV = if (cur.vocals.isMuted || (anySolo && !cur.vocals.isSolo)) 0f else cur.vocals.volume
                    val gD = if (cur.drums.isMuted || (anySolo && !cur.drums.isSolo)) 0f else cur.drums.volume
                    val gM = if (cur.melody.isMuted || (anySolo && !cur.melody.isSolo)) 0f else cur.melody.volume
                    val master = cur.masterVolume
                    val compareMix = cur.compareOriginalMix && mix != null

                    var peakV = 0f
                    var peakD = 0f
                    var peakM = 0f
                    val bb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)

                    for (i in 0 until count) {
                        val idx = start + i
                        val vl = v.left[idx]; val vr = v.right[idx]
                        val dl = d.left[idx]; val dr = d.right[idx]
                        val ml = m.left[idx]; val mr = m.right[idx]

                        peakV = max(peakV, max(abs(vl), abs(vr)) * gV)
                        peakD = max(peakD, max(abs(dl), abs(dr)) * gD)
                        peakM = max(peakM, max(abs(ml), abs(mr)) * gM)

                        val outL: Float
                        val outR: Float
                        if (compareMix && mix != null && idx < mix.numFrames) {
                            outL = mix.left[idx] * master
                            outR = mix.right[idx] * master
                        } else {
                            outL = (vl * gV + dl * gD + ml * gM) * master
                            outR = (vr * gV + dr * gD + mr * gM) * master
                        }

                        // Soft limiter prevents digital clipping when summing boosted stems
                        val limitedL = if (abs(outL) > 0.95f) tanh(outL.toDouble()).toFloat() else outL
                        val limitedR = if (abs(outR) > 0.95f) tanh(outR.toDouble()).toFloat() else outR

                        bb.putShort((limitedL * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                        bb.putShort((limitedR * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                    }

                    track.write(pcmBytes, 0, count * 4)
                    cursorFrame = start + count
                    val posMs = ((cursorFrame.toDouble() / sampleRate) * 1000.0).toLong()

                    _state.update { st ->
                        st.copy(
                            positionMs = posMs,
                            vocals = st.vocals.copy(meterLevel = (st.vocals.meterLevel * 0.45f + peakV * 0.55f).coerceIn(0f, 1f)),
                            drums = st.drums.copy(meterLevel = (st.drums.meterLevel * 0.45f + peakD * 0.55f).coerceIn(0f, 1f)),
                            melody = st.melody.copy(meterLevel = (st.melody.meterLevel * 0.45f + peakM * 0.55f).coerceIn(0f, 1f))
                        )
                    }
                }
            } finally {
                runCatching {
                    track.pause()
                    track.flush()
                    track.release()
                }
            }
        }
    }

    fun pause() {
        playing = false
        playbackJob?.cancel()
        playbackJob = null
        _state.update {
            it.copy(
                isPlaying = false,
                vocals = it.vocals.copy(meterLevel = 0f),
                drums = it.drums.copy(meterLevel = 0f),
                melody = it.melody.copy(meterLevel = 0f)
            )
        }
    }

    fun stop() {
        pause()
        cursorFrame = 0
        _state.update { it.copy(positionMs = 0L) }
    }

    fun seekToFraction(fraction: Float) {
        if (totalFrames <= 0) return
        val clamped = fraction.coerceIn(0f, 1f)
        cursorFrame = (clamped * totalFrames).roundToInt().coerceIn(0, totalFrames - 1)
        val posMs = ((cursorFrame.toDouble() / sampleRate) * 1000.0).toLong()
        _state.update { it.copy(positionMs = posMs) }
    }

    fun setCompareOriginalMix(enabled: Boolean) {
        _state.update { it.copy(compareOriginalMix = enabled) }
    }

    fun setMasterVolume(volume: Float) {
        _state.update { it.copy(masterVolume = volume.coerceIn(0f, 1.5f)) }
    }

    fun setStemVolume(stemIndex: Int, volume: Float) {
        val v = volume.coerceIn(0f, 1.5f)
        _state.update {
            when (stemIndex) {
                0 -> it.copy(vocals = it.vocals.copy(volume = v))
                1 -> it.copy(drums = it.drums.copy(volume = v))
                else -> it.copy(melody = it.melody.copy(volume = v))
            }
        }
    }

    fun toggleStemMute(stemIndex: Int) {
        _state.update {
            when (stemIndex) {
                0 -> it.copy(vocals = it.vocals.copy(isMuted = !it.vocals.isMuted))
                1 -> it.copy(drums = it.drums.copy(isMuted = !it.drums.isMuted))
                else -> it.copy(melody = it.melody.copy(isMuted = !it.melody.isMuted))
            }
        }
    }

    fun toggleStemSolo(stemIndex: Int) {
        _state.update {
            when (stemIndex) {
                0 -> it.copy(vocals = it.vocals.copy(isSolo = !it.vocals.isSolo))
                1 -> it.copy(drums = it.drums.copy(isSolo = !it.drums.isSolo))
                else -> it.copy(melody = it.melody.copy(isSolo = !it.melody.isSolo))
            }
        }
    }

    fun release() {
        stop()
        vocalsAudio = null
        drumsAudio = null
        melodyAudio = null
        mixAudio = null
    }
}
