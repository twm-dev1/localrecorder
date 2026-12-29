package com.localcore.recorder.recording

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Streams 16-bit mono PCM little-endian audio into a valid RIFF/WAVE file and patches
 * exact chunk sizes on finish().
 */
class WavWriter(
    private val file: File,
    private val sampleRate: Int = 16_000,
    private val channels: Int = 1,
    private val bitsPerSample: Int = 16,
) {
    private val fos = FileOutputStream(file)
    private var totalAudioBytes: Long = 0L

    init {
        fos.write(ByteArray(44))
    }

    fun writePcm16(samples: ShortArray, count: Int) {
        if (count <= 0) return
        val bytes = ByteArray(count * 2)
        for (i in 0 until count) {
            val s = samples[i].toInt()
            bytes[i * 2] = (s and 0xFF).toByte()
            bytes[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        fos.write(bytes)
        totalAudioBytes += bytes.size
    }

    fun finish(): Long {
        runCatching { fos.flush() }
        runCatching { fos.close() }

        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val riffChunkSize = (36L + totalAudioBytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val dataChunkSize = totalAudioBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(riffChunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM fmt chunk size
            putShort(1) // AudioFormat = 1 (PCM)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataChunkSize)
        }.array()

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header)
        }

        val samplesWritten = totalAudioBytes / (channels * (bitsPerSample / 8))
        return (samplesWritten * 1000L) / sampleRate
    }
}
