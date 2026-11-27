package com.example.audio.io

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.example.audio.dsp.NativeDspBridge
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object AudioDecoder {

    const val TARGET_INFERENCE_SAMPLE_RATE = 44100

    fun queryDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx) ?: "audio_track"
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "audio_track"
    }

    fun decodeToInferenceAudio(context: Context, uri: Uri): Pair<DecodedAudio, DecodedAudio> {
        val header = ByteArray(12)
        val isWav = context.contentResolver.openInputStream(uri)?.use { stream ->
            val read = stream.read(header)
            read >= 12 && WavCodec.isWavHeader(header)
        } ?: false

        val original = if (isWav) {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                WavCodec.readWav(stream)
            } ?: throw IllegalStateException("Unable to open WAV audio stream")
        } else {
            decodeWithMediaCodec(context, uri)
        }

        val inferenceReady = if (original.sampleRate == TARGET_INFERENCE_SAMPLE_RATE) {
            original
        } else {
            val (l44, r44) = NativeDspBridge.resampleStereo(
                original.left,
                original.right,
                original.sampleRate,
                TARGET_INFERENCE_SAMPLE_RATE
            )
            DecodedAudio(
                sampleRate = TARGET_INFERENCE_SAMPLE_RATE,
                channels = 2,
                left = l44,
                right = r44
            )
        }
        return original to inferenceReady
    }

    private fun decodeWithMediaCodec(context: Context, uri: Uri): DecodedAudio {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    format = trackFormat
                    break
                }
            }
            if (audioTrackIdx < 0 || format == null) {
                throw IllegalArgumentException("No audio track found in selected file")
            }

            extractor.selectTrack(audioTrackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val codec = MediaCodec.createDecoderByType(mime)
            val pcmBuffer = ByteArrayOutputStream(1024 * 1024)
            var pcmEncodingBits = 16

            try {
                codec.configure(format, null, null, 0)
                codec.start()

                val bufferInfo = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false

                while (!sawOutputEos) {
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inputBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inputBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx, 0, sampleSize,
                                    extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                val enc = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                pcmEncodingBits = when (enc) {
                                    android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                                    else -> 16
                                }
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val chunk = ByteArray(bufferInfo.size)
                                outBuf.get(chunk)
                                pcmBuffer.write(chunk)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                    }
                }
            } finally {
                codec.stop()
                codec.release()
            }

            val raw = pcmBuffer.toByteArray()
            val bytesPerSample = pcmEncodingBits / 8
            val totalFrames = raw.size / (bytesPerSample * channelCount.coerceAtLeast(1))
            val left = FloatArray(totalFrames)
            val right = FloatArray(totalFrames)
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

            for (i in 0 until totalFrames) {
                val l = if (pcmEncodingBits == 32) bb.float else bb.short.toFloat() / 32768f
                val r = if (channelCount >= 2) {
                    val rv = if (pcmEncodingBits == 32) bb.float else bb.short.toFloat() / 32768f
                    for (c in 2 until channelCount) {
                        if (pcmEncodingBits == 32) bb.float else bb.short
                    }
                    rv
                } else {
                    l
                }
                left[i] = l.coerceIn(-1f, 1f)
                right[i] = r.coerceIn(-1f, 1f)
            }

            return DecodedAudio(sampleRate, channelCount, left, right)
        } finally {
            extractor.release()
        }
    }
}
