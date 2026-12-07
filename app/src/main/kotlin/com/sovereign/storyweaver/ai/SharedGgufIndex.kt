package com.sovereign.storyweaver.ai

/**
 * `models.json` (spec §4) read/write and merge-on-read (spec D7).
 *
 * The index is advisory only (spec D4/D7): the scanner rebuilds the truth from
 * file headers and hashes, so a corrupt or stale index must never block a scan.
 * [parse] therefore returns an empty version-1 index for malformed JSON instead
 * of throwing.
 *
 * Ported from HuntingDog core/ai/SharedGgufIndex.kt (main 3602a6e), adapted:
 * HuntingDog encodes with kotlinx.serialization; this repo has no serialization
 * plugin, so encode/parse go through [ModelsJson] (hand-rolled, same wire
 * behavior — unknown fields ignored on read, spec §4 "Unknown fields are
 * ignored"). Field names on the wire are identical to HuntingDog's
 * (`updated_at`, `source_url`, `params_b`, `added_by`, `added_at`,
 * `verified_at`), so the two apps can read each other's index files.
 */
object SharedGgufIndex {
    private val SHA256_REGEX = Regex("[0-9a-fA-F]{64}")

    /** Malformed JSON yields an empty version-1 index; the scanner rebuilds from headers. */
    fun parse(text: String): SharedModelsIndex = runCatching {
        val root = ModelsJson.parse(text) as? JsonValue.Obj ?: return SharedModelsIndex()
        with(ModelsJson) {
            SharedModelsIndex(
                version = root.int("version", 1),
                updatedAt = root.string("updated_at"),
                updatedBy = root.string("updated_by"),
                models = root.array("models").mapNotNull { item ->
                    val entry = item as? JsonValue.Obj ?: return@mapNotNull null
                    SharedModelEntry(
                        file = entry.string("file"),
                        name = entry.string("name"),
                        sourceUrl = entry.string("source_url"),
                        sha256 = entry.string("sha256"),
                        paramsB = entry.double("params_b"),
                        quant = entry.string("quant"),
                        bytes = entry.long("bytes"),
                        addedBy = entry.string("added_by"),
                        addedAt = entry.string("added_at"),
                        verifiedAt = entry.string("verified_at")
                    )
                }
            )
        }
    }.getOrElse { SharedModelsIndex() }

    fun encode(index: SharedModelsIndex): String = with(ModelsJson) {
        encode(
            objOf(
                "version" to num(index.version.toLong()),
                "updated_at" to str(index.updatedAt),
                "updated_by" to str(index.updatedBy),
                "models" to arr(index.models.map { entry ->
                    objOf(
                        "file" to str(entry.file),
                        "name" to str(entry.name),
                        "source_url" to str(entry.sourceUrl),
                        "sha256" to str(entry.sha256),
                        "params_b" to num(entry.paramsB),
                        "quant" to str(entry.quant),
                        "bytes" to num(entry.bytes),
                        "added_by" to str(entry.addedBy),
                        "added_at" to str(entry.addedAt),
                        "verified_at" to str(entry.verifiedAt)
                    )
                })
            )
        )
    }

    /** A SHA-256 is valid only as 64 hex digits (either case; matching is case-insensitive). */
    fun isValidSha256(sha256: String): Boolean = SHA256_REGEX.matches(sha256)

    /** A bare filename: non-blank, no `/` or `\`, and not `.` or `..`. Never a path. */
    fun isBareFilename(file: String): Boolean =
        file.isNotBlank() && file != "." && file != ".." && '/' !in file && '\\' !in file

    /**
     * Merge-on-read (spec D7): entries are keyed by sha256 (case-insensitive).
     * The incoming entry wins on a hash collision; entries without a valid
     * 64-hex sha256 are ignored on either side — a hash-less entry cannot be
     * keyed, and §4 says the loader ignores it anyway. Base order is kept,
     * replacements happen in place, genuinely new entries are appended in
     * incoming order. Base duplicates collapse to the first occurrence.
     * Metadata comes from the incoming index when it supplies it, else the base.
     */
    fun mergeOnRead(base: SharedModelsIndex, incoming: SharedModelsIndex): SharedModelsIndex {
        val merged = mutableListOf<SharedModelEntry>()
        val positionByHash = mutableMapOf<String, Int>()
        for (entry in base.models) {
            if (!isValidSha256(entry.sha256)) continue
            val key = entry.sha256.lowercase()
            if (key !in positionByHash) {
                positionByHash[key] = merged.size
                merged.add(entry)
            }
        }
        for (entry in incoming.models) {
            if (!isValidSha256(entry.sha256)) continue
            val key = entry.sha256.lowercase()
            val position = positionByHash[key]
            if (position != null) {
                merged[position] = entry
            } else {
                positionByHash[key] = merged.size
                merged.add(entry)
            }
        }
        return SharedModelsIndex(
            version = base.version,
            updatedAt = incoming.updatedAt.ifBlank { base.updatedAt },
            updatedBy = incoming.updatedBy.ifBlank { base.updatedBy },
            models = merged
        )
    }

    /**
     * Entries the loader may trust: a valid sha256 AND a bare filename.
     * Hash-less entries and path-traversal filenames (`../x.gguf`,
     * `sub/x.gguf`, `..`) are dropped — they can never be verified or safely
     * resolved inside the shared folder.
     */
    fun SharedModelsIndex.verifiedEntries(): List<SharedModelEntry> =
        models.filter { isValidSha256(it.sha256) && isBareFilename(it.file) }
}
