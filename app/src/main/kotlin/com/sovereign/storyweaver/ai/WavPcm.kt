package com.sovereign.storyweaver.ai

/**
 * Minimal WAV reader for TTS output (pure Kotlin stdlib, no Android APIs).
 *
 * `TextToSpeech.synthesizeToFile` writes a WAV file; the narration engine
 * needs raw PCM, so the RIFF header is parsed and stripped here. The parser
 * walks subchunks (it never assumes a 44-byte header — engines may write
 * extra chunks before `data`), accepts PCM format only, and returns 16-bit
 * little-endian samples. 8-bit PCM (unsigned) is converted to 16-bit
 * signed; anything else (float, ADPCM, …) throws [IllegalArgumentException].
 *
 * The sample rate comes from the file header and is returned, never assumed.
 */
object WavPcm {
    /** Parses WAV [bytes] into [PcmAudio]; throws on malformed/unsupported WAV. */
    fun parse(bytes: ByteArray): PcmAudio {
        require(bytes.size >= 12) { "WAV too short: ${bytes.size} bytes" }
        require(bytes.asciiAt(0) == "RIFF" || bytes.asciiAt(0) == "RIFX") { "Not a WAV file" }
        require(bytes.asciiAt(8) == "WAVE") { "Not a WAV file" }

        var audioFormat = -1
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val chunkId = bytes.asciiAt(pos)
            val chunkSize = bytes.u32LeAt(pos + 4).toInt()
            require(chunkSize >= 0) { "WAV chunk $chunkId has a negative size" }
            val bodyStart = pos + 8
            require(bodyStart + chunkSize <= bytes.size) { "WAV chunk $chunkId is truncated" }
            when (chunkId) {
                "fmt " -> {
                    require(chunkSize >= 16) { "WAV fmt chunk too short" }
                    audioFormat = bytes.u16LeAt(bodyStart)
                    channels = bytes.u16LeAt(bodyStart + 2)
                    sampleRate = bytes.u32LeAt(bodyStart + 4).toInt()
                    bitsPerSample = bytes.u16LeAt(bodyStart + 14)
                }
                "data" -> {
                    dataOffset = bodyStart
                    dataSize = chunkSize
                }
            }
            // Chunks are word-aligned: odd sizes have one pad byte.
            pos = bodyStart + chunkSize + (chunkSize and 1)
            if (dataOffset >= 0 && audioFormat >= 0) break
        }
        require(audioFormat == 1) { "WAV is not PCM (format $audioFormat)" }
        require(channels in 1..2) { "WAV channel count $channels unsupported" }
        require(sampleRate > 0) { "WAV sample rate $sampleRate invalid" }
        require(dataOffset >= 0) { "WAV has no data chunk" }
        val data = bytes.copyOfRange(dataOffset, dataOffset + dataSize)
        val pcm16 = when (bitsPerSample) {
            16 -> data
            8 -> {
                // 8-bit WAV PCM is unsigned (128 = silence); expand to 16-bit signed.
                val out = ByteArray(data.size * 2)
                for (i in data.indices) {
                    val signed16 = ((data[i].toInt() and 0xFF) - 128) shl 8
                    out[i * 2] = (signed16 and 0xFF).toByte()
                    out[i * 2 + 1] = ((signed16 ushr 8) and 0xFF).toByte()
                }
                out
            }
            else -> throw IllegalArgumentException("WAV bits-per-sample $bitsPerSample unsupported")
        }
        return PcmAudio(pcm = pcm16, sampleRateHz = sampleRate, channels = channels)
    }

    private fun ByteArray.asciiAt(offset: Int): String =
        String(copyOfRange(offset, offset + 4), Charsets.US_ASCII)

    private fun ByteArray.u16LeAt(offset: Int): Int =
        (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

    private fun ByteArray.u32LeAt(offset: Int): Long {
        var value = 0L
        for (i in 3 downTo 0) value = (value shl 8) or (this[offset + i].toLong() and 0xFF)
        return value
    }
}
