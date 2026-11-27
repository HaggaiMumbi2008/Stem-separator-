package com.example.audio.io

import com.example.domain.model.WavBitDepth
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class DecodedAudio(
    val sampleRate: Int,
    val channels: Int,
    val left: FloatArray,
    val right: FloatArray
) {
    val numFrames: Int get() = left.size
    val durationMs: Long get() = ((numFrames.toDouble() / sampleRate.coerceAtLeast(1)) * 1000.0).toLong()
}

object WavCodec {

    fun isWavHeader(header12: ByteArray): Boolean {
        if (header12.size < 12) return false
        return header12[0] == 'R'.code.toByte() &&
            header12[1] == 'I'.code.toByte() &&
            header12[2] == 'F'.code.toByte() &&
            header12[3] == 'F'.code.toByte() &&
            header12[8] == 'W'.code.toByte() &&
            header12[9] == 'A'.code.toByte() &&
            header12[10] == 'V'.code.toByte() &&
            header12[11] == 'E'.code.toByte()
    }

    fun readWav(file: File): DecodedAudio = FileInputStream(file).use { readWav(it) }

    fun readWav(inputStream: InputStream): DecodedAudio {
        val buffered = BufferedInputStream(inputStream, 65536)
        val riffHeader = ByteArray(12)
        if (readFully(buffered, riffHeader) < 12 || !isWavHeader(riffHeader)) {
            throw IllegalArgumentException("Invalid RIFF/WAVE file header")
        }

        var audioFormat = 1
        var numChannels = 2
        var sampleRate = 44100
        var bitsPerSample = 16
        var dataBytes: ByteArray? = null

        val chunkHeader = ByteArray(8)
        while (readFully(buffered, chunkHeader) == 8) {
            val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(chunkHeader, 4, 4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .int.toLong() and 0xFFFFFFFFL

            when (chunkId) {
                "fmt " -> {
                    val fmtBuf = ByteArray(chunkSize.toInt().coerceAtLeast(16))
                    readFully(buffered, fmtBuf)
                    val bb = ByteBuffer.wrap(fmtBuf).order(ByteOrder.LITTLE_ENDIAN)
                    audioFormat = bb.short.toInt() and 0xFFFF
                    numChannels = bb.short.toInt() and 0xFFFF
                    sampleRate = bb.int
                    bb.int // byteRate
                    bb.short // blockAlign
                    bitsPerSample = bb.short.toInt() and 0xFFFF
                    if (audioFormat == 0xFFFE && fmtBuf.size >= 26) {
                        audioFormat = ByteBuffer.wrap(fmtBuf, 24, 2)
                            .order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                    }
                }
                "data" -> {
                    val buf = ByteArray(chunkSize.toInt())
                    readFully(buffered, buf)
                    dataBytes = buf
                    break
                }
                else -> {
                    skipFully(buffered, chunkSize)
                }
            }
            if ((chunkSize and 1L) != 0L) {
                skipFully(buffered, 1L)
            }
        }

        val pcm = dataBytes ?: throw IllegalArgumentException("WAV file missing data chunk")
        val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
        val totalFrames = pcm.size / (bytesPerSample * numChannels.coerceAtLeast(1))
        val left = FloatArray(totalFrames)
        val right = FloatArray(totalFrames)
        val bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until totalFrames) {
            val lVal = readSampleAsFloat(bb, audioFormat, bitsPerSample)
            val rVal = if (numChannels >= 2) {
                val r = readSampleAsFloat(bb, audioFormat, bitsPerSample)
                // Skip extra surround channels if >2 channels
                for (c in 2 until numChannels) {
                    readSampleAsFloat(bb, audioFormat, bitsPerSample)
                }
                r
            } else {
                lVal
            }
            left[i] = lVal
            right[i] = rVal
        }

        return DecodedAudio(sampleRate, numChannels, left, right)
    }

    private fun readSampleAsFloat(bb: ByteBuffer, audioFormat: Int, bitsPerSample: Int): Float {
        return when {
            audioFormat == 3 && bitsPerSample == 32 -> bb.float.coerceIn(-1f, 1f)
            audioFormat == 1 && bitsPerSample == 16 -> bb.short.toFloat() / 32768f
            audioFormat == 1 && bitsPerSample == 24 -> {
                val b0 = bb.get().toInt() and 0xFF
                val b1 = bb.get().toInt() and 0xFF
                val b2 = bb.get().toInt() // signed high byte
                val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                sample24.toFloat() / 8388608f
            }
            audioFormat == 1 && bitsPerSample == 32 -> bb.int.toFloat() / 2147483648f
            audioFormat == 1 && bitsPerSample == 8 -> ((bb.get().toInt() and 0xFF) - 128) / 128f
            else -> 0f
        }
    }

    fun writeWav(
        file: File,
        left: FloatArray,
        right: FloatArray,
        sampleRate: Int,
        bitDepth: WavBitDepth
    ) {
        StreamingWavWriter(file, sampleRate, 2, bitDepth).use { writer ->
            writer.writeStereo(left, right)
        }
    }

    private fun readFully(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val read = input.read(dest, total, dest.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun skipFully(input: InputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) break
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }
}

class StreamingWavWriter(
    private val file: File,
    private val sampleRate: Int,
    private val channels: Int,
    private val bitDepth: WavBitDepth
) : Closeable {

    private val out: BufferedOutputStream
    private var dataByteCount: Long = 0L

    init {
        file.parentFile?.mkdirs()
        out = BufferedOutputStream(FileOutputStream(file), 65536)
        writeHeaderPlaceholder()
    }

    private fun writeHeaderPlaceholder() {
        val audioFormat = if (bitDepth == WavBitDepth.FLOAT_32) 3 else 1
        val bitsPerSample = bitDepth.bits
        val blockAlign = channels * (bitsPerSample / 8)
        val byteRate = sampleRate * blockAlign

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(audioFormat.toShort())
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(0)
        }
        out.write(header.array())
    }

    fun writeStereo(left: FloatArray, right: FloatArray, count: Int = left.size) {
        val bytesPerSample = bitDepth.bits / 8
        val chunkBytes = ByteArray(count * channels * bytesPerSample)
        val bb = ByteBuffer.wrap(chunkBytes).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until count) {
            val l = left[i].coerceIn(-1f, 1f)
            val r = if (i < right.size) right[i].coerceIn(-1f, 1f) else l
            writeSample(bb, l)
            if (channels >= 2) {
                writeSample(bb, r)
            }
        }
        out.write(chunkBytes)
        dataByteCount += chunkBytes.size
    }

    private fun writeSample(bb: ByteBuffer, value: Float) {
        when (bitDepth) {
            WavBitDepth.PCM_16 -> {
                val s = (value * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                bb.putShort(s)
            }
            WavBitDepth.PCM_24 -> {
                val s = (value * 8388607f).roundToInt().coerceIn(-8388608, 8388607)
                bb.put((s and 0xFF).toByte())
                bb.put(((s ushr 8) and 0xFF).toByte())
                bb.put(((s ushr 16) and 0xFF).toByte())
            }
            WavBitDepth.FLOAT_32 -> {
                bb.putFloat(value)
            }
        }
    }

    override fun close() {
        out.flush()
        out.close()
        RandomAccessFile(file, "rw").use { raf ->
            val riffSize = (36L + dataByteCount).toInt()
            val dataSize = dataByteCount.toInt()
            val sizeBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            raf.seek(4)
            sizeBuf.putInt(riffSize)
            raf.write(sizeBuf.array())

            sizeBuf.clear()
            raf.seek(40)
            sizeBuf.putInt(dataSize)
            raf.write(sizeBuf.array())
        }
    }
}
