package com.sovereign.storyweaver.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.sqrt

/**
 * Minimal streaming player for narration PCM (WO-005).
 *
 * The narration engine emits [com.sovereign.storyweaver.domain.VoiceEvent.PcmChunk]
 * events carrying raw 16-bit PCM; this player is what turns those chunks into
 * audible speech. It is deliberately small: one [AudioTrack] in streaming
 * mode, recreated when the sample rate or channel count changes, fed from
 * `Dispatchers.IO` by the caller (writes block). It is NOT the 3-bus mixer
 * (a later WO owns that) — there is no ducking, no gain staging, no
 * limiter here; the voice bus arrives with the mixer.
 *
 * [computeRms] is the room bridge feed: RMS amplitude 0..1 over 16-bit
 * samples, forwarded to the Godot/Compose room like the WO-002 voice-RMS
 * path. It computes real amplitude from the bytes being played — never a
 * fabricated value.
 */
class PcmAudioPlayer {

    private var track: AudioTrack? = null
    private var currentSampleRateHz: Int = 0
    private var currentChannels: Int = 0

    /** Plays [pcm] (16-bit LE) at [sampleRateHz] with [channels] (1 or 2). Blocks while writing. */
    fun play(pcm: ByteArray, sampleRateHz: Int, channels: Int = 1) {
        require(pcm.isNotEmpty()) { "Cannot play empty PCM" }
        require(sampleRateHz > 0) { "Invalid sample rate $sampleRateHz" }
        require(channels in 1..2) { "Channel count $channels unsupported" }
        if (track == null || currentSampleRateHz != sampleRateHz || currentChannels != channels) {
            releaseTrack()
            track = buildTrack(sampleRateHz, channels)
            currentSampleRateHz = sampleRateHz
            currentChannels = channels
        }
        val audioTrack = track ?: return
        if (audioTrack.playState != AudioTrack.PLAYSTATE_PLAYING) audioTrack.play()
        var offset = 0
        while (offset < pcm.size) {
            val written = audioTrack.write(pcm, offset, pcm.size - offset)
            if (written < 0) throw IllegalStateException("AudioTrack write failed (code $written)")
            offset += written
        }
    }

    /** Stops playback immediately (the track is kept for the next chunk). */
    fun stop() {
        runCatching { track?.pause() }
        runCatching { track?.flush() }
    }

    /** Releases the track. Call from `onDestroy`. */
    fun release() {
        releaseTrack()
    }

    private fun releaseTrack() {
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        currentSampleRateHz = 0
        currentChannels = 0
    }

    private fun buildTrack(sampleRateHz: Int, channels: Int): AudioTrack {
        val channelMask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuffer = AudioTrack.getMinBufferSize(sampleRateHz, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuffer * 2)
            .build()
    }

    companion object {
        /** RMS amplitude 0..1 of 16-bit little-endian [pcm] (0 for empty input). */
        fun computeRms(pcm: ByteArray): Float {
            if (pcm.size < 2) return 0f
            var sumSquares = 0.0
            var samples = 0
            var i = 0
            while (i + 1 < pcm.size) {
                val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
                val normalized = sample / 32768.0
                sumSquares += normalized * normalized
                samples++
                i += 2
            }
            if (samples == 0) return 0f
            return sqrt(sumSquares / samples).toFloat().coerceIn(0f, 1f)
        }
    }
}
