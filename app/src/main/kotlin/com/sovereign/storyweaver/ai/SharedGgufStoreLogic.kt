package com.sovereign.storyweaver.ai

import java.io.InputStream

/**
 * Pure, JVM-testable core of the SAF store, extracted verbatim from
 * SharedGgufStore.kt (same package, so no call site changes): the
 * [SharedGgufNode] abstraction, the [PickedFolderValidation] outcome, and
 * the [SharedGgufStoreLogic] object. The Android shell stays in
 * SharedGgufStore.kt.
 */

/**
 * A folder node the pure store logic can walk, without touching Android.
 * [DocumentFileNode] adapts a real [DocumentFile]; unit tests supply fakes.
 * The SAF tree is the only source of nodes — never a `java.io.File` path into
 * shared storage (spec D3: SAF only).
 */
interface SharedGgufNode {
    val name: String?
    val isDirectory: Boolean
    val length: Long
    fun findChild(name: String): SharedGgufNode?
    fun createDirectory(name: String): SharedGgufNode?
    fun listChildren(): List<SharedGgufNode>
}

/** Outcome of validating a user-picked folder tree (spec D2). */
sealed interface PickedFolderValidation {
    /** The picked tree is the `.Sovereign_GGUFs` folder. [inDocuments] is true
     * only when the tree document id proves it sits inside Documents
     * (`primary:Documents/.Sovereign_GGUFs`); false means the user picked a
     * same-named folder somewhere else — usable, but other Sovereign apps
     * will not see these models, and the UI must say so. */
    data class Valid(val inDocuments: Boolean) : PickedFolderValidation
    /** The picked tree is not the shared folder: the reason names what is wrong. */
    data class Rejected(val reason: String) : PickedFolderValidation
}

/**
 * Pure, JVM-testable core of the SAF store (spec §2 D1–D3, §5, §10).
 *
 * Everything here works on [SharedGgufNode], plain strings, and lambdas — no
 * Android imports — so unit tests exercise it with fake trees. The Android
 * shell is [SharedGgufStore]; it only adapts [DocumentFile]/[Context] into
 * this logic and back. No loader, migration, downloader, or UI code lives
 * here, and there is no app-private fallback anywhere in this module: every
 * path that needs the shared folder returns empty/null when the folder or the
 * grant is missing, so the caller re-prompts (spec §10).
 *
 * ADAPTATION vs HuntingDog (deliberate — see WO-005 §1): HuntingDog
 * stores the *parent* tree URI and adopts/creates `.Sovereign_GGUFs`
 * inside it. StoryWeaver instead stores the tree URI of the
 * `.Sovereign_GGUFs` folder itself: the user picks that folder — inside
 * Documents (a subfolder pick, which the picker allows) — as the tree.
 * The store therefore NEVER creates a folder: if `.Sovereign_GGUFs` does
 * not exist yet in Documents, onboarding guides the user to create it
 * with the Files app first, then pick it. There is no fallback to any
 * other parent — creating a folder anywhere else would silently fork the
 * shared store. (Path history: Glenn first decided a different parent on
 * 6 Dec 2026 21:14 CST, then reversed the call the same evening, 22:13
 * CST, to KEEP Documents — SPEC D2's Documents parent stands. The full
 * reversal note is in WO-005 §2.)
 */
object SharedGgufStoreLogic {

    /** A stored tree URI must be a non-blank `content://` URI. */
    fun isTreeUriString(value: String?): Boolean =
        !value.isNullOrBlank() && value.trim().startsWith("content://")

    /** Authority of the external-storage DocumentsProvider. */
    const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    /**
     * The `EXTRA_INITIAL_URI` convergence hint (SPEC D9): the document URI
     * of the canonical folder, as `DocumentsContract.buildDocumentUri`
     * builds it — `content://<authority>/document/<encoded document ID>`.
     * A display hint only: it grants nothing and does not force the pick.
     * Whether the picker opens at this folder, and what it does when the
     * folder does not exist yet, is device leg T1 (unverified here).
     */
    fun canonicalFolderUriString(): String =
        "content://$EXTERNAL_STORAGE_AUTHORITY/document/" +
            "primary%3ADocuments%2F.Sovereign_GGUFs"

    /**
     * The tree document ID encoded in a persisted tree URI string
     * (`content://<authority>/tree/<encoded document ID>`), or null when
     * the string is not such a URI. Pure string parsing (percent-decoding),
     * so grant recovery can match persisted grants against the canonical
     * document ID without Android APIs.
     */
    fun treeDocumentIdFromUri(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        val marker = "/tree/"
        val index = uriString.indexOf(marker)
        if (index < 0) return null
        val encoded = uriString.substring(index + marker.length)
        if (encoded.isBlank()) return null
        return percentDecode(encoded)
    }

    /** Percent-decodes `%XX` escapes; a malformed escape is left as-is. */
    fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3)
                val code = hex.toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar())
                    i += 3
                    continue
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }

    /**
     * True when [candidate] is a strict ancestor of [folderDocumentId] in
     * the external-storage document-ID tree — e.g. `primary:Documents` is an
     * ancestor of `primary:Documents/.Sovereign_GGUFs`, and `primary:` is an
     * ancestor of both. Used by the name-lookup fallback: a persisted grant
     * on an ancestor can enumerate the folder by name.
     */
    fun isAncestorDocumentId(candidate: String?, folderDocumentId: String): Boolean {
        if (candidate.isNullOrBlank()) return false
        if (candidate == folderDocumentId) return false
        // A volume root ("primary:") is an ancestor of everything under it;
        // anything else must be a path prefix cut at a "/" boundary.
        if (!folderDocumentId.startsWith(candidate)) return false
        val rest = folderDocumentId.removePrefix(candidate)
        return rest.startsWith("/") || candidate.endsWith(":")
    }

    /** True when a stored grant is still held (the stored URI is persisted). */
    fun hasGrant(storedTreeUri: String?, persistedTreeUris: Collection<String>): Boolean =
        !storedTreeUri.isNullOrBlank() && storedTreeUri in persistedTreeUris

    /**
     * True when a tree URI is stored but the OS no longer holds the permission
     * for it (revoked by the user, or the permission died with app data).
     * False when nothing is stored — that is "never set up", not "lost".
     * A lost grant means re-prompt with the same picker flow (spec §10).
     */
    fun isGrantLost(storedTreeUri: String?, persistedTreeUris: Collection<String>): Boolean =
        !storedTreeUri.isNullOrBlank() && storedTreeUri !in persistedTreeUris

    /**
     * True when the onboarding preference holds a folder tree URI but the
     * grant store holds none — the pref was written (picker) but never
     * bridged into the grant file, so the store cannot see the folder.
     * The bridge adopts the pref URI (validating the folder name first);
     * when a grant is already stored the pref is stale history and nothing
     * is bridged. A non-`content://` pref is never bridged.
     */
    fun shouldBridgePrefFolder(storedTreeUri: String?, prefFolderUri: String?): Boolean =
        storedTreeUri.isNullOrBlank() && isTreeUriString(prefFolderUri)

    /**
     * A `*.gguf` filename: a bare filename (no `/` or `\`) with a `.gguf`
     * extension (case-insensitive) and a non-empty stem. A file literally
     * named `.gguf` has no stem and is not a model.
     */
    fun isGgufFilename(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        if ('/' in name || '\\' in name) return false
        return name.length > ".gguf".length && name.endsWith(".gguf", ignoreCase = true)
    }

    /** The model files among a folder's children: files only, `*.gguf` only. */
    fun filterGgufFiles(children: List<SharedGgufNode>): List<SharedGgufNode> =
        children.filter { !it.isDirectory && isGgufFilename(it.name) }

    /**
     * Missing-model scan (SPEC D14): diffs [catalog] against the shared-folder
     * inventory — [scanned] files plus [index] — and returns every catalog
     * entry that is missing, with its reason. A catalog entry matches a
     * scanned file by filename (case-insensitive). A matched file counts as
     * present only when none of these hold:
     * - the header did not parse (unrecognized: re-download/verify);
     * - the index records a size for the file and it differs from the
     *   scanned size (wrong size);
     * - the catalog pins an expected SHA-256 and the scanned hash is known
     *   and differs (wrong hash).
     * A scanned hash that is unknown (never hashed) is not a mismatch — the
     * file is present, unverified, and the loader's confirmation path
     * governs it. The catalog's `approxBytes` is display-only, never a
     * correctness check: the Qwen entry's size is approximate, so an exact
     * comparison would wrongly flag a good file as missing.
     */
    fun missingModels(
        catalog: List<SharedCatalogEntry>,
        scanned: List<SharedModelInfo>,
        index: SharedModelsIndex
    ): List<Pair<SharedCatalogEntry, MissingReason>> {
        val byFile = scanned.associateBy { it.file.lowercase() }
        return catalog.mapNotNull { entry ->
            val file = byFile[entry.file.lowercase()] ?: return@mapNotNull entry to MissingReason.ABSENT
            val wrong = when {
                !file.recognized -> true
                else -> {
                    val recorded = index.models.firstOrNull { it.file.equals(file.file, ignoreCase = true) }
                    val wrongSize = recorded != null && recorded.bytes > 0 && recorded.bytes != file.bytes
                    val wrongHash = entry.expectedSha256 != null &&
                        SharedGgufIndex.isValidSha256(file.sha256) &&
                        !file.sha256.equals(entry.expectedSha256, ignoreCase = true)
                    wrongSize || wrongHash
                }
            }
            if (wrong) entry to MissingReason.WRONG_SIZE_OR_HASH else null
        }
    }

    /**
     * True when [treeDocumentId] is the tree document id of the
     * `.Sovereign_GGUFs` folder inside Documents:
     * `primary:Documents/.Sovereign_GGUFs`. Any other id (e.g.
     * `primary:.Sovereign_GGUFs`) means the folder sits somewhere else —
     * same folder name, different shared store.
     */
    fun isDocumentsTreeDocumentId(treeDocumentId: String?): Boolean =
        treeDocumentId == SHARED_GGUF_CANONICAL_DOCUMENT_ID

    /**
     * Validates a user-picked folder tree: the tree root itself must be a
     * directory named exactly `.Sovereign_GGUFs` (case-sensitive, spec D1).
     * A wrong name or a file is rejected — the grant is never stored for it.
     * [treeDocumentId] is the `DocumentsContract.getTreeDocumentId` of the
     * picked tree, used only for the in-Documents flag.
     */
    fun validatePickedFolder(
        folderNode: SharedGgufNode,
        treeDocumentId: String?
    ): PickedFolderValidation {
        val name = folderNode.name
            ?: return PickedFolderValidation.Rejected("Could not read the picked folder's name.")
        if (!folderNode.isDirectory) {
            return PickedFolderValidation.Rejected(
                "“$name” is a file, not a folder. Pick the .Sovereign_GGUFs folder."
            )
        }
        if (name != SHARED_GGUF_FOLDER_NAME) {
            return PickedFolderValidation.Rejected(
                "“$name” is not the shared model folder. Pick the folder named " +
                    ".Sovereign_GGUFs inside Documents."
            )
        }
        return PickedFolderValidation.Valid(
            inDocuments = isDocumentsTreeDocumentId(treeDocumentId)
        )
    }

    /**
     * Scanner wiring (spec §5): turns enumerated nodes into [SharedModelInfo]
     * using the preserved header parser and index ([GgufHeaderParser],
     * [SharedGgufIndex]). [openStream] opens a node for header reading (null
     * when it cannot be opened); [hashFile] stream-hashes a node and returns
     * the lowercase hex SHA-256, or null when hashing is unavailable.
     *
     * Per file, in order:
     * - Parse the header. A file whose header does not parse is listed as
     *   unrecognized (`recognized = false`): never suggested, never loaded.
     * - Cross-check the index by filename first. On a filename match the
     *   index hash is used and the file counts as verified only when the
     *   index entry carries a `verified_at` timestamp (spec §8: the index
     *   marks what it has verified); the file is NOT re-hashed on this path.
     * - With no filename match, stream-hash the file ([hashFile]) and look
     *   the hash up in the index: a hash match is verified; no match leaves
     *   the hash recorded but `verified = false` — unknown to any index or
     *   catalog, it loads only after an explicit user confirmation (spec §11).
     * - Name/arch/params come from the header when it parsed, else from the
     *   index entry, else from the filename. Quant prefers the index value
     *   when the file is verified (the index keeps the precise `Q4_K_M`;
     *   the header carries only the coarse family, e.g. `Q4_K`); otherwise
     *   the header value wins as ground truth for the file on disk.
     */
    fun scan(
        children: List<SharedGgufNode>,
        index: SharedModelsIndex,
        openStream: (SharedGgufNode) -> InputStream?,
        hashFile: (SharedGgufNode) -> String?
    ): List<SharedModelInfo> {
        // Member extension: needs the SharedGgufIndex dispatch receiver in scope.
        val trusted = with(SharedGgufIndex) { index.verifiedEntries() }
        return filterGgufFiles(children).map { node ->
            val file = node.name ?: ""
            val header = runCatching {
                openStream(node)?.use { GgufHeaderParser.parse(it) }
            }.getOrNull()
            val filenameEntry = trusted.firstOrNull { it.file == file }
            var sha256 = ""
            var verified = false
            var entry: SharedModelEntry? = filenameEntry
            if (filenameEntry != null) {
                sha256 = filenameEntry.sha256
                verified = filenameEntry.verifiedAt.isNotBlank()
            } else {
                val hash = hashFile(node)?.lowercase()
                if (hash != null && SharedGgufIndex.isValidSha256(hash)) {
                    sha256 = hash
                    entry = trusted.firstOrNull { it.sha256.equals(hash, ignoreCase = true) }
                    verified = entry != null
                }
            }
            val name = header?.name?.ifBlank { null }
                ?: entry?.name?.ifBlank { null }
                ?: file.substringBeforeLast('.', file).ifBlank { file }
            val indexQuant = entry?.quant?.ifBlank { null }
            val quant = when {
                verified && indexQuant != null -> indexQuant
                header != null && header.quant != "unknown" -> header.quant
                indexQuant != null -> indexQuant
                else -> "unknown"
            }
            val paramsB = if (header != null && header.paramsB > 0) header.paramsB else entry?.paramsB ?: 0.0
            SharedModelInfo(
                file = file,
                name = name,
                arch = header?.arch ?: "unknown",
                quant = quant,
                paramsB = paramsB,
                paramsSource = if (header != null && header.paramsB > 0) "header" else "catalog",
                bytes = node.length,
                sha256 = sha256,
                verified = verified,
                source = when {
                    header != null && entry != null -> SharedModelSource.BOTH
                    entry != null -> SharedModelSource.INDEX
                    // Neither header nor index entry: the header was the attempted
                    // source (unrecognized file); the listing itself is the rest.
                    else -> SharedModelSource.HEADER
                },
                recognized = header != null
            )
        }
    }
}

