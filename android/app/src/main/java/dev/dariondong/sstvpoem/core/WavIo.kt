package dev.dariondong.sstvpoem.core

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Minimal RIFF/WAVE helpers shared by the demo streamer (read) and WAV export
 * (write). Only PCM 16-bit mono/stereo is supported.
 */
internal object WavIo {

    data class Header(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val dataBytes: Long,
    )

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = input.read(buf, off, count - off)
            if (n < 0) throw EOFException("WAV 文件提前结束")
            off += n
        }
        return buf
    }

    private fun le16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray, off: Int): Long =
        le16(b, off).toLong() or (le16(b, off + 2).toLong() shl 16)

    private fun fourcc(b: ByteArray, off: Int = 0): String = String(b, off, 4, Charsets.US_ASCII)

    private fun skipExact(input: InputStream, count: Long) {
        var remaining = count
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val want = minOf(remaining, scratch.size.toLong()).toInt()
            val n = input.read(scratch, 0, want)
            if (n < 0) throw EOFException("WAV 文件提前结束")
            remaining -= n
        }
    }

    /**
     * Reads the RIFF/WAVE chunks up to and including the `fmt ` chunk and leaves
     * [input] positioned at the first byte of the `data` payload.
     */
    fun readHeader(input: InputStream): Header {
        val riff = readExact(input, 12)
        if (fourcc(riff) != "RIFF" || fourcc(riff, 8) != "WAVE") {
            throw IOException("不是有效的 WAV 文件")
        }
        var fmtTag = 0
        var channels = 0
        var sampleRate = 0
        var bits = 0
        var guard = 0
        while (guard++ < 64) {
            val ch = readExact(input, 8)
            val id = fourcc(ch)
            val size = le32(ch, 4)
            when (id) {
                "fmt " -> {
                    val bodySize = minOf(size, 16L).toInt()
                    val body = readExact(input, bodySize)
                    if (body.size < 16) throw IOException("WAV fmt 块过短")
                    fmtTag = le16(body, 0)
                    channels = le16(body, 2)
                    sampleRate = le32(body, 4).toInt()
                    bits = le16(body, 14)
                    val rest = size - body.size
                    if (rest > 0) skipExact(input, rest)
                    if (size % 2L == 1L) skipExact(input, 1)
                }
                "data" -> {
                    if (fmtTag != 1) throw IOException("仅支持 PCM WAV（format=$fmtTag）")
                    if (bits != 16) throw IOException("仅支持 16-bit PCM WAV（bits=$bits）")
                    if (channels !in 1..2) throw IOException("仅支持单声道或立体声 WAV（channels=$channels）")
                    if (sampleRate !in 8000..192000) throw IOException("WAV 采样率无效（$sampleRate）")
                    if (size <= 0L) throw IOException("WAV 数据为空")
                    return Header(sampleRate, channels, bits, size)
                }
                else -> {
                    skipExact(input, size)
                    if (size % 2L == 1L) skipExact(input, 1)
                }
            }
        }
        throw IOException("WAV 中缺少 data 块")
    }

    private fun writeLe16(out: ByteArray, off: Int, value: Int) {
        out[off] = (value and 0xFF).toByte()
        out[off + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun writeLe32(out: ByteArray, off: Int, value: Long) {
        out[off] = (value and 0xFF).toByte()
        out[off + 1] = ((value ushr 8) and 0xFF).toByte()
        out[off + 2] = ((value ushr 16) and 0xFF).toByte()
        out[off + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    /**
     * Writes a canonical 44-byte RIFF/WAVE PCM16 header at offset 0 and restores
     * the file pointer (to 44 when the file was empty, otherwise to its previous
     * position). [dataBytes] is the byte length of the sample payload.
     */
    fun writeHeader(file: RandomAccessFile, dataBytes: Long, sampleRate: Int, channels: Int, bits: Int) {
        val h = ByteArray(44)
        "RIFF".toByteArray(Charsets.US_ASCII).copyInto(h, 0)
        writeLe32(h, 4, 36L + dataBytes)
        "WAVE".toByteArray(Charsets.US_ASCII).copyInto(h, 8)
        "fmt ".toByteArray(Charsets.US_ASCII).copyInto(h, 12)
        writeLe32(h, 16, 16)
        writeLe16(h, 20, 1) // PCM
        writeLe16(h, 22, channels)
        writeLe32(h, 24, sampleRate.toLong())
        writeLe32(h, 28, sampleRate.toLong() * channels * (bits / 8))
        writeLe16(h, 32, channels * (bits / 8))
        writeLe16(h, 34, bits)
        "data".toByteArray(Charsets.US_ASCII).copyInto(h, 36)
        writeLe32(h, 40, dataBytes)
        val previous = file.filePointer
        file.seek(0)
        file.write(h)
        file.seek(if (previous < 44L) 44L else previous)
    }
}
