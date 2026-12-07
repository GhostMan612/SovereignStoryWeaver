package com.sovereign.storyweaver.ai

import android.content.Context
import android.provider.DocumentsContract
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Outcome of checking a downloaded file's SHA-256 against the catalog hash. */
sealed interface DownloadVerification {
    /** The computed hash matches the expected hash. */
    data class Verified(val sha256: String) : DownloadVerification
    /** The computed hash differs: the file must be deleted, never installed. */
    data class Mismatch(val computed: String?, val expected: String) : DownloadVerification
    /** No hash could be computed (unreadable stream): the file must be deleted. */
    data class Unavailable(val expected: String) : DownloadVerification
}

/**
 * Pure, JVM-testable decision core of the downloader (spec §7, D6).
 *
 * No Android imports: the Android shell ([SharedGgufDownloader]) only
 * supplies the network stream and the SAF folder. The rules that matter —
 * temp name, hash verdict, never install a mismatch — live here.
 */
object SharedGgufDownloaderLogic {
    /** Temp name for an in-progress download: the final name + `.tmp`. */
    fun tempFileName(file: String): String = "$file.tmp"

    /** True when [name] is a downloader temp file (never a model). */
    fun isTempFile(name: String?): Boolean = name != null && name.endsWith(".tmp", ignoreCase = true)

    /**
     * Free-space gate (SPEC D6, spec value — do not change the number in a
     * PR): free space must be at least [FREE_SPACE_MULTIPLIER]× the model
     * size, because the transient holds both the cache temp and the copy into
     * the shared folder. Glenn can change the multiplier.
     */
    const val FREE_SPACE_MULTIPLIER = 2L

    /** Outcome of the free-space gate for a download. */
    sealed interface FreeSpaceGate {
        /** Free space covers the transient: the download may start. */
        data class Allowed(val neededBytes: Long, val availableBytes: Long) : FreeSpaceGate
        /** Free space is short: block with a message naming needed and available. */
        data class Blocked(val neededBytes: Long, val availableBytes: Long) : FreeSpaceGate
    }

    /**
     * The free-space gate for downloading a model of [modelBytes] with
     * [freeBytes] free. Allowed only when the model size is positive and
     * free space is at least 2× the model size.
     */
    fun freeSpaceGate(freeBytes: Long, modelBytes: Long): FreeSpaceGate {
        val allowed = modelBytes > 0 && modelBytes <= Long.MAX_VALUE / FREE_SPACE_MULTIPLIER &&
            freeBytes >= modelBytes * FREE_SPACE_MULTIPLIER
        val needed = if (modelBytes > 0 && modelBytes <= Long.MAX_VALUE / FREE_SPACE_MULTIPLIER) {
            modelBytes * FREE_SPACE_MULTIPLIER
        } else {
            Long.MAX_VALUE
        }
        return if (allowed) FreeSpaceGate.Allowed(needed, freeBytes)
        else FreeSpaceGate.Blocked(needed, freeBytes)
    }

    /** Human-readable size for gate messages (B / KB / MB / GB, one decimal). */
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024) return "%.1f MB".format(mb)
        return "%.2f GB".format(mb / 1024.0)
    }

    /**
     * The hash verdict for a finished download. [computed] is the lowercase
     * hex SHA-256 of the temp file (null when it could not be computed).
     * [expected] is the catalog hash. Anything other than an exact match
     * refuses the install.
     */
    fun verify(computed: String?, expected: String): DownloadVerification {
        val normalized = computed?.lowercase()?.takeIf { SharedGgufIndex.isValidSha256(it) }
            ?: return DownloadVerification.Unavailable(expected)
        if (!SharedGgufIndex.isValidSha256(expected)) return DownloadVerification.Unavailable(expected)
        return if (normalized == expected.lowercase()) {
            DownloadVerification.Verified(normalized)
        } else {
            DownloadVerification.Mismatch(normalized, expected)
        }
    }
}

/**
 * The downloader (spec §7, D6): catalog-driven, into the shared folder only.
 *
 * Stream to a `.tmp` file in the shared folder (resume with HTTP Range where
 * the host supports it), SHA-256 the temp file, then move it into place and
 * append the index entry. On a hash mismatch the temp file is deleted and
 * the error names the file — a tampered download never lands. A cancelled
 * download leaves no partial file in the shared folder. The model is never
 * staged in app-private storage.
 *
 * Only catalog entries with a verified publisher URL *and* hash are
 * downloadable ([SharedCatalogEntry.sourceUrl] non-blank,
 * [SharedCatalogEntry.expectedSha256] non-null). The Qwen3.5-0.8B entry has
 * neither (no single publisher GGUF build to pin), so the Models screen
 * never offers it for download until Glenn picks a build to pin.
 *
 * Network via [HttpURLConnection] only — no new dependency. Runs on
 * [Dispatchers.IO]. Progress is reported as (downloadedBytes, totalBytes)
 * with totalBytes = -1 when the server does not send a length.
 */
class SharedGgufDownloader(
    private val context: Context,
    private val store: SharedGgufStore,
    /** Free space in bytes (usually free /data space): the D6 gate reads it before every download. */
    private val freeBytes: () -> Long = { 0L }
) {
    /**
     * Downloads [entry] into the shared folder and returns its [SharedModelInfo].
     * Throws [IllegalArgumentException] for an unpinned entry,
     * [IllegalStateException] when the folder/grant is missing, the network
     * fails, the hash mismatches (temp file deleted in all failure cases),
     * or the free-space gate blocks (D6: free space must be ≥ 2× the model
     * size; the message names the space needed and the space available),
     * and [CancellationException] when [isCancelled] turns true mid-download
     * (temp file deleted). [onProgress] is invoked on the IO dispatcher.
     */
    suspend fun download(
        entry: SharedCatalogEntry,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): SharedModelInfo = withContext(Dispatchers.IO) {
        val sourceUrl = entry.sourceUrl
        val expectedSha256 = entry.expectedSha256
        require(sourceUrl.isNotBlank()) { "No verified download URL pinned for ${entry.name}." }
        require(expectedSha256 != null) { "No verified SHA-256 pinned for ${entry.name}." }
        when (val gate = SharedGgufDownloaderLogic.freeSpaceGate(freeBytes(), entry.approxBytes)) {
            is SharedGgufDownloaderLogic.FreeSpaceGate.Blocked -> throw IllegalStateException(
                "Not enough free space to download ${entry.name}: needs " +
                    "${SharedGgufDownloaderLogic.formatBytes(gate.neededBytes)} free " +
                    "(2× the ${SharedGgufDownloaderLogic.formatBytes(entry.approxBytes)} model), " +
                    "${SharedGgufDownloaderLogic.formatBytes(gate.availableBytes)} available."
            )
            is SharedGgufDownloaderLogic.FreeSpaceGate.Allowed -> Unit
        }
        val folder = store.storeFolder()
            ?: throw IllegalStateException("Shared model folder is not set up.")
        val tempName = SharedGgufDownloaderLogic.tempFileName(entry.file)
        val tmp = folder.findFile(tempName)?.takeIf { it.isFile }
            ?: folder.createFile("application/octet-stream", tempName)
            ?: throw IllegalStateException("Cannot create the download temp file in the shared folder.")
        val resumedBytes = tmp.length().coerceAtLeast(0L)
        try {
            val (computedSha256, totalBytes) = streamDownload(
                url = URL(sourceUrl),
                tempUri = tmp.uri.toString(),
                resumedBytes = resumedBytes,
                onProgress = onProgress,
                isCancelled = isCancelled
            )
            when (val verdict = SharedGgufDownloaderLogic.verify(computedSha256, expectedSha256)) {
                is DownloadVerification.Verified -> {
                    folder.findFile(entry.file)?.delete()
                    if (!tmp.renameTo(entry.file)) {
                        runCatching { tmp.delete() }
                        throw IllegalStateException("Download verified but could not be moved into place: ${entry.file}")
                    }
                    val now = Instant.now().toString()
                    val info = SharedModelInfo(
                        file = entry.file,
                        name = entry.name,
                        arch = "unknown",
                        quant = entry.quant,
                        paramsB = entry.paramsB,
                        paramsSource = "catalog",
                        bytes = totalBytes.coerceAtLeast(0L),
                        sha256 = verdict.sha256,
                        verified = true,
                        source = SharedModelSource.INDEX,
                        recognized = true
                    )
                    val updated = SharedGgufLoaderLogic.withVerifiedEntry(
                        store.readIndex(), info, verdict.sha256, now, context.packageName,
                        addedBy = context.packageName
                    )
                    // Merge-on-read publish (SPEC D12): the app that downloads
                    // the model writes the entry; other apps' entries written
                    // since the read are preserved.
                    runCatching { store.publishIndexUpdate(updated) }
                    info
                }
                is DownloadVerification.Mismatch -> {
                    runCatching { tmp.delete() }
                    throw IllegalStateException(
                        "Download failed verification: ${entry.file} " +
                            "(computed ${verdict.computed}, expected ${verdict.expected})"
                    )
                }
                is DownloadVerification.Unavailable -> {
                    runCatching { tmp.delete() }
                    throw IllegalStateException("Download could not be verified: ${entry.file}")
                }
            }
        } catch (failure: CancellationException) {
            runCatching { tmp.delete() }
            throw failure
        } catch (failure: Exception) {
            // A failed download must never leave a partial file behind.
            // (A hash mismatch above already deleted the temp file; the
            // delete is idempotent, so a second attempt here is harmless.)
            runCatching { tmp.delete() }
            throw failure
        }
    }

    /**
     * Streams [url] into the SAF temp file at [tempUri], resuming at
     * [resumedBytes] when the server answers 206, restarting from 0 on 200.
     * Returns (computed SHA-256 lowercase hex, total bytes written). Throws
     * on network failure or cancellation (checked every chunk).
     */
    private fun streamDownload(
        url: URL,
        tempUri: String,
        resumedBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        isCancelled: () -> Boolean
    ): Pair<String?, Long> {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 30_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "SovereignStoryWeaver/1.0")
            if (resumedBytes > 0) setRequestProperty("Range", "bytes=$resumedBytes-")
            instanceFollowRedirects = true
        }
        try {
            val responseCode = connection.responseCode
            require(responseCode in 200..299) { "Download failed: HTTP $responseCode for $url" }
            val resumed = responseCode == HttpURLConnection.HTTP_PARTIAL
            val contentLength = connection.getHeaderFieldLong("Content-Length", -1L)
            val totalBytes = if (contentLength >= 0) contentLength + if (resumed) resumedBytes else 0L else -1L
            val digest = MessageDigest.getInstance("SHA-256")
            val resolver = context.contentResolver
            val uri = android.net.Uri.parse(tempUri)
            var written = if (resumed) resumedBytes else 0L
            if (isCancelled()) throw CancellationException("Download cancelled.")
            // Append ("wa") only when resuming; otherwise truncate ("wt").
            val mode = if (resumed && resumedBytes > 0) "wa" else "wt"
            connection.inputStream.use { input ->
                resolver.openOutputStream(uri, mode)?.use { output ->
                    copyWithDigest(input, output, digest) { chunkBytes ->
                        written += chunkBytes
                        onProgress(written, totalBytes)
                        if (isCancelled()) throw CancellationException("Download cancelled.")
                    }
                } ?: throw IllegalStateException("Cannot open the download temp file for writing.")
            }
            val computed = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
            return computed to written
        } finally {
            connection.disconnect()
        }
    }

    private fun copyWithDigest(
        input: InputStream,
        output: OutputStream,
        digest: MessageDigest,
        onChunk: (Int) -> Unit
    ) {
        val buffer = ByteArray(128 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
            output.write(buffer, 0, read)
            onChunk(read)
        }
        output.flush()
    }
}
