package com.sovereign.storyweaver.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import java.io.InputStream
import java.security.MessageDigest

/** `models.json` filename inside the shared folder (spec §3/§4). */
const val SHARED_GGUF_INDEX_FILENAME = "models.json"

/** One `*.gguf` file enumerated under the shared folder. */
data class SharedGgufFile(
    val name: String, // bare filename, never a path
    val sizeBytes: Long,
    val uri: Uri,
    val documentFile: DocumentFile
)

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

/** [SharedGgufNode] backed by a real [DocumentFile]. */
internal class DocumentFileNode(val file: DocumentFile) : SharedGgufNode {
    override val name: String? get() = file.name
    override val isDirectory: Boolean get() = file.isDirectory
    override val length: Long get() = file.length()
    override fun findChild(name: String): SharedGgufNode? =
        file.findFile(name)?.let { DocumentFileNode(it) }

    override fun createDirectory(name: String): SharedGgufNode? =
        file.createDirectory(name)?.let { DocumentFileNode(it) }

    override fun listChildren(): List<SharedGgufNode> =
        file.listFiles().map { DocumentFileNode(it) }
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

/**
 * Android shell around [SharedGgufStoreLogic]: SAF only (spec D3).
 *
 * Lifecycle (spec §10): the UI launches the system folder picker
 * (`ACTION_OPEN_DOCUMENT_TREE`, with `FLAG_GRANT_READ_URI_PERMISSION`,
 * `FLAG_GRANT_WRITE_URI_PERMISSION`, `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`
 * and `FLAG_GRANT_PREFIX_URI_PERMISSION`) and the user picks the
 * `.Sovereign_GGUFs` folder itself — inside Documents
 * (`/storage/emulated/0/Documents/.Sovereign_GGUFs`). [adoptPickedFolder]
 * validates the pick (exact folder name) and only then persists the grant
 * (`takePersistableUriPermission`, read + write). If the folder does not
 * exist yet, onboarding tells the user to create it with the Files app in
 * Documents first and then pick it; this class never creates a folder
 * anywhere.
 *
 * If [grantLost] is true the UI re-prompts with the same flow. Nothing here
 * ever falls back to an app-private download.
 *
 * This class needs a [Context]/[ContentResolver] and is therefore NOT
 * unit-testable on plain JVM; the decision logic it delegates to is, in
 * [SharedGgufStoreLogic]. Device tests cover this shell (fd load, grant loss).
 */
class SharedGgufStore(private val context: Context) {

    /** The stored tree URI string, or null when no grant was ever stored. */
    val storedTreeUri: String?
        get() = storedGrantRecord()?.treeUri

    /** The stored grant record (tree URI + folder document ID), or null when never stored. */
    fun storedGrantRecord(): SharedGgufGrantStore.GrantRecord? =
        SharedGgufGrantStore.loadRecord(context.noBackupFilesDir)

    /** Tree URIs the OS still holds a persistable permission for. */
    fun persistedTreeUris(): List<String> =
        context.contentResolver.persistedUriPermissions.map { it.uri.toString() }

    /** True when a grant is stored and the OS still holds it. */
    fun hasGrant(): Boolean =
        SharedGgufStoreLogic.hasGrant(storedTreeUri, persistedTreeUris())

    /** True when a grant is stored but the OS no longer holds it: re-prompt. */
    fun grantLost(): Boolean =
        SharedGgufStoreLogic.isGrantLost(storedTreeUri, persistedTreeUris())

    /**
     * True when a grant is stored (and held) but the folder itself no longer
     * resolves — renamed, moved, or deleted in the Files app (SPEC D10).
     * Distinct from [grantLost]: the permission is fine, the folder is gone.
     * The caller re-prompts with copy naming the canonical folder; the store
     * never creates a second folder to replace it.
     */
    fun folderMissing(): Boolean =
        hasGrant() && storeFolder() == null

    /**
     * Persists the grant for [treeUri] (read + write) and stores the URI
     * string plus the folder's document ID (SPEC D10). Throws
     * [SecurityException] when the URI was not granted with the persistable
     * flag — that is a caller bug in the picker intent.
     */
    fun adoptGrant(treeUri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        SharedGgufGrantStore.saveRecord(
            context.noBackupFilesDir,
            SharedGgufGrantStore.GrantRecord(treeUri.toString(), documentId)
        )
    }

    /** Forgets the stored grant and releases the OS permission (best effort). */
    fun clearGrant() {
        val stored = storedTreeUri
        SharedGgufGrantStore.clear(context.noBackupFilesDir)
        if (stored != null) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(stored),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
    }

    /**
     * Grant recovery on startup (SPEC D11): if no grant is stored but the OS
     * still lists a persisted grant for the shared folder (e.g. app data was
     * cleared — the stored URI string is gone but the system-side grant may
     * survive, device leg T2), re-store it instead of re-prompting. Exact
     * canonical document-ID match first; then any persisted grant whose tree
     * root is a directory named exactly `.Sovereign_GGUFs`. Returns true
     * when a grant was recovered. Never falls back to an app-private folder.
     */
    fun recoverGrant(): Boolean {
        if (storedTreeUri != null) return false
        val persisted = persistedTreeUris()
        val canonical = persisted.firstOrNull { uriString ->
            SharedGgufStoreLogic.treeDocumentIdFromUri(uriString) == SHARED_GGUF_CANONICAL_DOCUMENT_ID
        }
        if (canonical != null) {
            adoptRecoveredGrant(Uri.parse(canonical))
            return storedTreeUri != null
        }
        for (uriString in persisted) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: continue
            val folder = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
                ?.takeIf { it.exists() && it.isDirectory && it.name == SHARED_GGUF_FOLDER_NAME }
                ?: continue
            adoptRecoveredGrant(uri)
            return storedTreeUri != null
        }
        return false
    }

    /** Stores a recovered grant URI + its document ID without re-taking the permission (already held). */
    private fun adoptRecoveredGrant(treeUri: Uri) {
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        SharedGgufGrantStore.saveRecord(
            context.noBackupFilesDir,
            SharedGgufGrantStore.GrantRecord(treeUri.toString(), documentId)
        )
    }

    /**
     * The picked `.Sovereign_GGUFs` folder itself — the stored tree IS the
     * shared folder, not its parent. Null when there is no grant / it is
     * gone / the tree root is no longer a directory.
     *
     * Resolution order (SPEC D10, rename-resilient):
     * 1. The stored tree URI, as before.
     * 2. The tree URI rebuilt from the stored folder document ID
     *    (`DocumentsContract.buildTreeDocumentUri`) — covers a lost or
     *    corrupted stored URI string. When this succeeds the stored record
     *    is repaired to the rebuilt URI.
     * 3. Name lookup under a persisted ancestor grant: if any persisted
     *    grant covers an ancestor of the canonical folder (e.g. Documents),
     *    enumerate it for a directory named `.Sovereign_GGUFs` and adopt it.
     *
     * HONEST LIMIT: external-storage document IDs are path-based, so renaming
     * the folder changes its document ID too — a rename defeats steps 1–2,
     * and step 3 needs a parent grant this app does not hold (the grant is
     * on the folder itself, minimal-grant by design). A renamed folder is
     * therefore detected ([folderMissing]) and the user is re-prompted to
     * rename it back in Files and pick it again; the store never silently
     * creates a second empty folder. Device leg T7 proves that behaviour.
     */
    fun storeFolder(): DocumentFile? {
        val record = storedGrantRecord()
        val storedUri = record?.treeUri?.let { Uri.parse(it) }
        if (storedUri != null) {
            val folder = runCatching { DocumentFile.fromTreeUri(context, storedUri) }
                .getOrNull()?.takeIf { it.exists() && it.isDirectory }
            if (folder != null) {
                repairMissingDocumentId(storedUri, record)
                return folder
            }
        }
        val documentId = record?.folderDocumentId
        if (!documentId.isNullOrBlank()) {
            val rebuilt = runCatching {
                DocumentsContract.buildTreeDocumentUri(
                    SharedGgufStoreLogic.EXTERNAL_STORAGE_AUTHORITY, documentId
                )
            }.getOrNull()
            if (rebuilt != null && rebuilt.toString() in persistedTreeUris()) {
                val folder = runCatching { DocumentFile.fromTreeUri(context, rebuilt) }
                    .getOrNull()?.takeIf { it.exists() && it.isDirectory }
                if (folder != null) {
                    SharedGgufGrantStore.saveRecord(
                        context.noBackupFilesDir,
                        SharedGgufGrantStore.GrantRecord(rebuilt.toString(), documentId)
                    )
                    return folder
                }
            }
        }
        return findFolderUnderAncestorGrant()
    }

    /** Stores the folder document ID into the record when an older record lacks it. */
    private fun repairMissingDocumentId(treeUri: Uri, record: SharedGgufGrantStore.GrantRecord?) {
        if (record?.folderDocumentId != null) return
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return
        SharedGgufGrantStore.saveRecord(
            context.noBackupFilesDir,
            SharedGgufGrantStore.GrantRecord(treeUri.toString(), documentId)
        )
    }

    /** Name lookup under a persisted ancestor grant (SPEC D10 fallback, step 3). */
    private fun findFolderUnderAncestorGrant(): DocumentFile? {
        for (uriString in persistedTreeUris()) {
            val ancestorId = SharedGgufStoreLogic.treeDocumentIdFromUri(uriString)
                ?: continue
            if (!SharedGgufStoreLogic.isAncestorDocumentId(ancestorId, SHARED_GGUF_CANONICAL_DOCUMENT_ID)) {
                continue
            }
            val parent = runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(uriString))
            }.getOrNull()?.takeIf { it.exists() && it.isDirectory } ?: continue
            val folder = parent.findFile(SHARED_GGUF_FOLDER_NAME)
                ?.takeIf { it.exists() && it.isDirectory } ?: continue
            adoptRecoveredGrant(folder.uri)
            return folder
        }
        return null
    }

    /** The tree document id of the stored tree, or null when no grant is stored. */
    fun storedTreeDocumentId(): String? {
        val uri = storedTreeUri?.let { Uri.parse(it) } ?: return null
        return runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
    }

    /** True when the stored folder is provably the one inside Documents. */
    fun isInDocuments(): Boolean =
        SharedGgufStoreLogic.isDocumentsTreeDocumentId(storedTreeDocumentId())

    /**
     * Validates the picked folder tree and, only when valid, persists the
     * grant for it. Returns the validation: on [PickedFolderValidation.Valid]
     * the grant is stored; on [PickedFolderValidation.Rejected] nothing is
     * stored and the caller surfaces [PickedFolderValidation.Rejected.reason].
     */
    fun adoptPickedFolder(treeUri: Uri): PickedFolderValidation {
        val folder = DocumentFile.fromTreeUri(context, treeUri)
            ?: return PickedFolderValidation.Rejected("The system picker did not return a folder.")
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val validation = SharedGgufStoreLogic.validatePickedFolder(DocumentFileNode(folder), documentId)
        if (validation is PickedFolderValidation.Valid) adoptGrant(treeUri)
        return validation
    }

    /** Short label for the Models screen, e.g. "Documents / .Sovereign_GGUFs". */
    fun folderLabel(): String? {
        if (storeFolder() == null) return null
        return if (isInDocuments()) {
            "Documents / $SHARED_GGUF_FOLDER_NAME"
        } else {
            "$SHARED_GGUF_FOLDER_NAME (not inside Documents — other Sovereign apps will not see these models)"
        }
    }

    /** Every `*.gguf` file in the shared folder (empty when no folder/grant). */
    fun enumerate(): List<SharedGgufFile> {
        val folder = storeFolder() ?: return emptyList()
        return SharedGgufStoreLogic.filterGgufFiles(DocumentFileNode(folder).listChildren())
            .mapNotNull { node ->
                val documentFile = (node as? DocumentFileNode)?.file ?: return@mapNotNull null
                val name = documentFile.name ?: return@mapNotNull null
                SharedGgufFile(
                    name = name,
                    sizeBytes = documentFile.length(),
                    uri = documentFile.uri,
                    documentFile = documentFile
                )
            }
    }

    /** The shared folder's `models.json`, or an empty index when absent/unreadable. */
    fun readIndex(): SharedModelsIndex {
        val folder = storeFolder()?.let { DocumentFileNode(it) } ?: return SharedModelsIndex()
        val indexNode = folder.findChild(SHARED_GGUF_INDEX_FILENAME) ?: return SharedModelsIndex()
        if (indexNode.isDirectory) return SharedModelsIndex()
        val documentFile = (indexNode as? DocumentFileNode)?.file ?: return SharedModelsIndex()
        val text = runCatching {
            context.contentResolver.openInputStream(documentFile.uri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return SharedModelsIndex()
        return SharedGgufIndex.parse(text)
    }

    /**
     * Atomically replaces the shared folder's `models.json` with [index]
     * (temp file + rename, spec D7). Best effort: failures are swallowed —
     * the index is advisory (spec D7) and must never block a verified load
     * or a completed move. No-op when there is no folder or grant. The
     * loader's verification write-back and the downloader's entry write share
     * this one implementation instead of duplicating the SAF write.
     *
     * Exact replace: callers that rebuild the truth from the folder
     * ([rebuildIndex]) or remove an entry ([deleteModel]) use this directly.
     * Incremental updates use [publishIndexUpdate] instead, so entries
     * another app wrote between the read and the write are not lost.
     */
    fun writeIndex(index: SharedModelsIndex) {
        val folder = storeFolder() ?: return
        runCatching {
            val tmp = folder.createFile("application/json", "$SHARED_GGUF_INDEX_FILENAME.tmp")
                ?: return
            context.contentResolver.openOutputStream(tmp.uri, "wt")?.use {
                it.write(SharedGgufIndex.encode(index).toByteArray(Charsets.UTF_8))
            } ?: run {
                tmp.delete()
                return
            }
            folder.findFile(SHARED_GGUF_INDEX_FILENAME)?.delete()
            if (!tmp.renameTo(SHARED_GGUF_INDEX_FILENAME)) tmp.delete()
        }
    }

    /**
     * Publishes an incremental index update (SPEC D12, single-writer
     * convention): re-reads the on-disk index, merges [update] into it
     * (merge-on-read, incoming wins on a hash collision), then writes the
     * merged index atomically. This is the write path for the loader's
     * verification write-back, the downloader's entry write, and lease
     * refreshes — the app that downloads a model writes the entry, other
     * apps merge on read, and no app's entries are silently clobbered by a
     * stale read-modify-write. Best effort, like [writeIndex].
     */
    fun publishIndexUpdate(update: SharedModelsIndex) {
        val current = readIndex()
        runCatching { writeIndex(SharedGgufIndex.mergeOnRead(current, update)) }
    }

    /**
     * Rescan-rebuild (SPEC D12): scans the folder and rebuilds `models.json`
     * from what is actually on disk, then writes it (exact replace — the
     * rebuild IS the truth). Returns the rebuilt index, or null when there
     * is no folder or grant. A lost entry is metadata, never a lost model.
     */
    fun rebuildIndex(): SharedModelsIndex? {
        val folder = storeFolder() ?: return null
        val scanned = scan()
        val rebuilt = SharedGgufIndex.rebuildFromScan(
            readIndex(), scanned, java.time.Instant.now().toString(), context.packageName
        )
        runCatching { writeIndex(rebuilt) }
        return rebuilt
    }

    /**
     * Refreshes this app's deletion-guard lease on [file] (SPEC D13): called
     * on model open only, never on scan or download. Best effort — a failed
     * lease write must never block a load; the index is advisory.
     */
    fun refreshLeaseFor(file: String) {
        val now = java.time.Instant.now()
        val updated = SharedGgufLeases.refreshLease(
            readIndex(), context.packageName, file, now.toString()
        )
        runCatching { publishIndexUpdate(updated) }
    }

    /**
     * Deletes a model file under the deletion guard (SPEC D13). The decision
     * is pure ([SharedGgufLeases.deletionCheck]): a live lease blocks the
     * delete outright; the only copy of a catalog entry needs
     * [confirmOnlyCopy] to be true (the UI confirms with the user, naming
     * the file); otherwise the file is deleted, its leases and its index
     * entry are removed. Returns the outcome; nothing is deleted on
     * [DeleteOutcome.BlockedByLease] or
     * [DeleteOutcome.NeedsOnlyCopyConfirmation].
     */
    fun deleteModel(file: String, confirmOnlyCopy: Boolean = false): DeleteOutcome {
        if (!SharedGgufStoreLogic.isGgufFilename(file)) {
            return DeleteOutcome.NotAFile(file)
        }
        val folder = storeFolder() ?: return DeleteOutcome.NoFolder(file)
        val index = readIndex()
        val now = java.time.Instant.now()
        val filesPresent = enumerate().map { it.name }
        return when (val decision = SharedGgufLeases.deletionCheck(index, file, filesPresent, now)) {
            is SharedGgufLeases.DeletionDecision.BlockedByLease ->
                DeleteOutcome.BlockedByLease(file, decision.packages)
            is SharedGgufLeases.DeletionDecision.NeedsOnlyCopyConfirmation ->
                if (!confirmOnlyCopy) DeleteOutcome.NeedsOnlyCopyConfirmation(file)
                else deleteModelFile(folder, file, index)
            is SharedGgufLeases.DeletionDecision.Allowed ->
                deleteModelFile(folder, file, index)
        }
    }

    private fun deleteModelFile(
        folder: DocumentFile,
        file: String,
        index: SharedModelsIndex
    ): DeleteOutcome {
        val target = folder.findFile(file)?.takeIf { it.isFile } ?: return DeleteOutcome.NotAFile(file)
        val deleted = runCatching { target.delete() }.getOrDefault(false)
        if (!deleted) return DeleteOutcome.DeleteFailed(file)
        val withoutLeases = SharedGgufLeases.removeLeasesFor(index, file)
        val withoutEntry = withoutLeases.copy(
            models = withoutLeases.models.filterNot { it.file == file }
        )
        runCatching { writeIndex(withoutEntry) }
        return DeleteOutcome.Deleted(file)
    }

    /**
     * Full scan (spec §5): enumerate, parse headers, cross-check the index.
     * Files whose index entry is missing are stream-hashed; hashing a 1–2 GB
     * file on first scan is acceptable (spec §5) and happens at most once per
     * file per scan. Empty when there is no folder or no grant. No loader
     * code: files are only read, never opened for native load.
     */
    fun scan(): List<SharedModelInfo> {
        val folderNode = storeFolder()?.let { DocumentFileNode(it) } ?: return emptyList()
        return SharedGgufStoreLogic.scan(
            children = folderNode.listChildren(),
            index = readIndex(),
            openStream = { node ->
                (node as? DocumentFileNode)?.let {
                    runCatching { context.contentResolver.openInputStream(it.file.uri) }.getOrNull()
                }
            },
            hashFile = { node ->
                (node as? DocumentFileNode)?.let { sha256Of(it.file.uri) }
            }
        )
    }

    internal fun sha256Of(uri: Uri): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        } ?: return@runCatching null
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }.getOrNull()
}

/**
 * Outcome of [SharedGgufStore.deleteModel] (SPEC D13). Nothing is deleted
 * on [BlockedByLease], [NeedsOnlyCopyConfirmation], [NotAFile], [NoFolder],
 * or [DeleteFailed] — only [Deleted] removes the file (and its leases and
 * index entry).
 */
sealed interface DeleteOutcome {
    /** The file was deleted; its leases and index entry were removed. */
    data class Deleted(val file: String) : DeleteOutcome
    /** A live lease exists: the delete is blocked; [packages] name the leasing apps. */
    data class BlockedByLease(val file: String, val packages: List<String>) : DeleteOutcome
    /** The only copy of the entry: delete only after explicit user confirmation naming the file. */
    data class NeedsOnlyCopyConfirmation(val file: String) : DeleteOutcome
    /** [file] is not a `*.gguf` filename, or no such file is in the folder. */
    data class NotAFile(val file: String) : DeleteOutcome
    /** No shared folder / grant: nothing to delete from. */
    data class NoFolder(val file: String) : DeleteOutcome
    /** The file exists but the SAF delete failed. */
    data class DeleteFailed(val file: String) : DeleteOutcome
}
