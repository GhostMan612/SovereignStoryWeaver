package com.sovereign.storyweaver.audio

/**
 * Copy-B1 (clean-room from the Librera TTS-to-file pattern, GPLv3 —
 * IDEAS-ONLY, no Librera code): hand-rolled RIFF/WAVE parsing and joining.
 *
 * The one rule that matters: never trust the sizes an engine writes in a
 * part file's header. Every chunk is bounds-checked against the actual
 * byte length, unknown chunks (LIST, fact, JUNK, …) are skipped with
 * word-alignment padding, and the joined file gets a freshly computed
 * 44-byte header with correct sizes.
 *
 * Only PCM (format 1) is accepted; anything else is rejected rather than
 * guessed at. All parts must share channels / sample rate / bits per
 * sample, or the join fails.
 *
 * Pure Kotlin, no Android dependency — JVM-testable.
 */
object RiffWav {

    data class WavFormat(
        val audioFormat: Int,
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int
    ) {
        val byteRate: Int get() = sampleRate * channels * bitsPerSample / 8
        val blockAlign: Int get() = channels * bitsPerSample / 8
    }

    data class ParsedWav(val format: WavFormat, val pcmData: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ParsedWav) return false
            return format == other.format && pcmData.contentEquals(other.pcmData)
        }

        override fun hashCode(): Int = 31 * format.hashCode() + pcmData.contentHashCode()
    }

    private const val HEADER_SIZE = 44

    /**
     * Parses a WAV byte array. Returns null when the bytes are not a
     * readable PCM RIFF/WAVE file (short file, wrong magic, truncated
     * chunk header, missing fmt/data, or non-PCM format). A data chunk
     * whose declared size exceeds the bytes present is clamped to the
     * actual bytes — engines write placeholder sizes they never fix up,
     * so the file's real length is the only trustworthy bound.
     */
    fun parse(bytes: ByteArray): ParsedWav? {
        if (bytes.size < HEADER_SIZE) return null
        if (readAscii(bytes, 0) != "RIFF" || readAscii(bytes, 8) != "WAVE") return null
        var format: WavFormat? = null
        var pcm: ByteArray? = null
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = readAscii(bytes, pos)
            val declared = readLeInt(bytes, pos + 4)
            if (declared < 0) return null
            val bodyStart = pos + 8
            // Clamp the chunk body to what is actually present; a chunk
            // whose declared size runs past the buffer is truncated, not
            // trusted — and a data chunk that is truncated fails the parse.
            val available = bytes.size - bodyStart
            val bodySize = minOf(declared, available)
            when (id) {
                "fmt " -> {
                    if (bodySize < 16) return null
                    val audioFormat = readLeShort(bytes, bodyStart)
                    val channels = readLeShort(bytes, bodyStart + 2)
                    val sampleRate = readLeInt(bytes, bodyStart + 4)
                    val bits = readLeShort(bytes, bodyStart + 14)
                    if (channels <= 0 || sampleRate <= 0 || bits <= 0) return null
                    format = WavFormat(audioFormat, channels, sampleRate, bits)
                }
                "data" -> {
                    // Never trust the declared size: clamp to the bytes
                    // actually present. Engines commonly write placeholder
                    // sizes they never fix up; the file's real length is
                    // the only trustworthy bound.
                    pcm = bytes.copyOfRange(bodyStart, bodyStart + bodySize)
                }
            }
            // Chunks are word-aligned: odd sizes carry one pad byte.
            pos = bodyStart + bodySize + (bodySize % 2)
        }
        val fmt = format ?: return null
        if (fmt.audioFormat != 1) return null // PCM only.
        val data = pcm ?: return null
        return ParsedWav(fmt, data)
    }

    /**
     * Joins part WAVs into one WAV byte array with a corrected header.
     * Returns null for an empty list, an unparseable part, or parts whose
     * formats disagree.
     */
    fun join(parts: List<ByteArray>): ByteArray? {
        if (parts.isEmpty()) return null
        val parsed = parts.map { parse(it) ?: return null }
        val format = parsed.first().format
        if (parsed.any { it.format != format }) return null
        val total = parsed.sumOf { it.pcmData.size }
        val pcm = ByteArray(total)
        var pos = 0
        for (part in parsed) {
            part.pcmData.copyInto(pcm, pos)
            pos += part.pcmData.size
        }
        return writeWav(format, pcm)
    }

    /** Writes a WAV byte array with a freshly computed 44-byte header. */
    fun writeWav(format: WavFormat, pcmData: ByteArray): ByteArray {
        val out = ByteArray(HEADER_SIZE + pcmData.size)
        writeAscii(out, 0, "RIFF")
        writeLeInt(out, 4, 36 + pcmData.size)
        writeAscii(out, 8, "WAVE")
        writeAscii(out, 12, "fmt ")
        writeLeInt(out, 16, 16)
        writeLeShort(out, 20, format.audioFormat)
        writeLeShort(out, 22, format.channels)
        writeLeInt(out, 24, format.sampleRate)
        writeLeInt(out, 28, format.byteRate)
        writeLeShort(out, 32, format.blockAlign)
        writeLeShort(out, 34, format.bitsPerSample)
        writeAscii(out, 36, "data")
        writeLeInt(out, 40, pcmData.size)
        pcmData.copyInto(out, HEADER_SIZE)
        return out
    }

    private fun readAscii(bytes: ByteArray, offset: Int): String =
        String(bytes, offset, 4, Charsets.US_ASCII)

    private fun readLeShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readLeInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun writeAscii(out: ByteArray, offset: Int, value: String) {
        value.toByteArray(Charsets.US_ASCII).copyInto(out, offset)
    }

    private fun writeLeShort(out: ByteArray, offset: Int, value: Int) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun writeLeInt(out: ByteArray, offset: Int, value: Int) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value shr 8) and 0xFF).toByte()
        out[offset + 2] = ((value shr 16) and 0xFF).toByte()
        out[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }
}
