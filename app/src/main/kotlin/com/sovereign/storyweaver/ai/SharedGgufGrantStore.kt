package com.sovereign.storyweaver.ai

/**
 * Grant persistence for the shared GGUF store (spec §10, D2/D3).
 *
 * One file under `noBackupFilesDir` holding the persisted SAF tree URI string,
 * written atomically (temp + rename, spec D7 style). This follows the plain-file
 * settings pattern used by the reference implementation.
 *
 * The file holds a two-line record (SPEC D10, hardened status quo):
 * line 1 is the tree URI, line 2 is the `.Sovereign_GGUFs` folder's document
 * ID (`primary:Documents/.Sovereign_GGUFs`). The document ID lets the store
 * resolve the folder when the stored URI string is lost (rebuild the tree URI
 * from the ID) and identify the folder among persisted grants (grant
 * recovery, D11). One-line files written before D10 (URI only) still load:
 * they decode with a null document ID, and the store repairs the record the
 * next time the folder resolves.
 *
 * Only a `content://` tree URI is ever stored: [decode] rejects blank text,
 * non-`content://` strings, and anything after the first line, so a corrupt or
 * hand-edited file degrades to "no grant" instead of a bogus URI. Losing the
 * grant (revoked, or app data cleared) is reported by
 * [SharedGgufStoreLogic.isGrantLost], never silently worked around — there is
 * no private-fallback path anywhere in this module (spec §10).
 *
 * Verbatim port of HuntingDog core/ai/SharedGgufGrantStore.kt (main 3602a6e).
 * Pure JVM: no Android imports, so [encode]/[decode]/[load]/[save]/[clear]
 * are unit-testable with a plain temp directory.
 */
object SharedGgufGrantStore {
    const val FILE_NAME = "shared_gguf_grant.txt"

    /**
     * The stored grant: the tree URI plus, when known, the folder's document
     * ID. [folderDocumentId] is null for one-line files written before D10.
     */
    data class GrantRecord(val treeUri: String, val folderDocumentId: String?)

    /** Encodes the stored tree URI as one line; null/blank encodes to empty. */
    fun encode(treeUri: String?): String = treeUri?.trim().orEmpty()

    /** Encodes a [GrantRecord] as line 1 = tree URI, line 2 = document ID (omitted when null). */
    fun encodeRecord(record: GrantRecord?): String {
        val uri = record?.treeUri?.trim().orEmpty()
        if (uri.isEmpty()) return ""
        val documentId = record?.folderDocumentId?.trim().orEmpty()
        return if (documentId.isEmpty()) uri else "$uri\n$documentId"
    }

    /**
     * Decodes the stored tree URI: the first non-blank line, only when it is a
     * `content://` URI. Anything else (blank, garbage, a non-content scheme)
     * decodes to null — no grant.
     */
    fun decode(text: String?): String? {
        val line = text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim() ?: return null
        return line.takeIf { SharedGgufStoreLogic.isTreeUriString(it) }
    }

    /**
     * Decodes a stored [GrantRecord]: line 1 is the tree URI (same rules as
     * [decode]); line 2, when present and a plausible document ID (non-blank,
     * single line, contains `:`), is the folder document ID. A second line
     * that fails the check is ignored, not fatal — the record still loads
     * with a null document ID.
     */
    fun decodeRecord(text: String?): GrantRecord? {
        val lines = text?.lineSequence()?.map { it.trim() }?.filter { it.isNotBlank() }?.toList()
            ?: return null
        val uri = lines.firstOrNull()?.takeIf { SharedGgufStoreLogic.isTreeUriString(it) }
            ?: return null
        val documentId = lines.getOrNull(1)?.takeIf { isDocumentId(it) }
        return GrantRecord(treeUri = uri, folderDocumentId = documentId)
    }

    /** A plausible document ID: non-blank, no whitespace, of the form `volume:path`. */
    fun isDocumentId(value: String?): Boolean =
        !value.isNullOrBlank() && ':' in value && value.none { it.isWhitespace() }

    /** Reads the stored tree URI, or null when there is none / it is unreadable. */
    fun load(directory: java.io.File): String? = loadRecord(directory)?.treeUri

    /** Reads the stored [GrantRecord], or null when there is none / it is unreadable. */
    fun loadRecord(directory: java.io.File): GrantRecord? = try {
        val file = java.io.File(directory, FILE_NAME)
        if (!file.isFile) null else decodeRecord(file.readText(Charsets.UTF_8))
    } catch (_: Exception) {
        null
    }

    /** Atomically persists the tree URI (temp file + rename). */
    fun save(directory: java.io.File, treeUri: String) {
        saveRecord(directory, GrantRecord(treeUri = treeUri, folderDocumentId = null))
    }

    /** Atomically persists a [GrantRecord] (temp file + rename). */
    fun saveRecord(directory: java.io.File, record: GrantRecord) {
        val target = java.io.File(directory, FILE_NAME)
        val temp = java.io.File(directory, "$FILE_NAME.tmp")
        temp.writeText(encodeRecord(record), Charsets.UTF_8)
        val moved = try {
            java.nio.file.Files.move(
                temp.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
            true
        } catch (_: Exception) {
            temp.renameTo(target)
        }
        if (!moved) temp.delete()
    }

    /** Forgets the stored tree URI (does not revoke the OS permission itself). */
    fun clear(directory: java.io.File) {
        java.io.File(directory, FILE_NAME).delete()
        java.io.File(directory, "$FILE_NAME.tmp").delete()
    }
}
