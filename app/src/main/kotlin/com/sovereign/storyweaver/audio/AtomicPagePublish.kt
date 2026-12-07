package com.sovereign.storyweaver.audio

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Copy-B1 (clean-room from the Librera TTS-to-file pattern, GPLv3 —
 * IDEAS-ONLY, no Librera code): atomic per-page publish.
 *
 * The recording is always staged in a `.tmp` sibling first; only a
 * completed file is renamed over the destination. A failed publish leaves
 * any previously published file untouched — the old recording stays
 * playable until a new one is fully written.
 *
 * The staging file must live in the same directory as the destination so
 * the rename stays on one filesystem (rename across filesystems is a
 * copy, not atomic).
 *
 * Pure java.io — JVM-testable.
 */
object AtomicPagePublish {

    /** Staging name for a page recording, e.g. `page-0001.wav.tmp`. */
    fun tmpNameFor(fileName: String): String = "$fileName.tmp"

    /**
     * Atomically publishes [tmpFile] as [destFile] via same-directory
     * rename. Returns true on success. On failure the destination is
     * untouched (an existing file is kept) and the staging file is left
     * in place for diagnosis; callers should clean it up.
     */
    fun publish(tmpFile: File, destFile: File): Boolean {
        if (!tmpFile.isFile || destFile.isDirectory) return false
        destFile.parentFile?.mkdirs()
        return try {
            Files.move(
                tmpFile.toPath(),
                destFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            true
        } catch (_: AtomicMoveNotSupportedException) {
            // Same-directory staging should make this unreachable; fall back to
            // a plain move (still a rename on the same filesystem) rather than
            // reporting failure for a publish that can safely land.
            try {
                Files.move(tmpFile.toPath(), destFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                true
            } catch (_: Exception) {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
