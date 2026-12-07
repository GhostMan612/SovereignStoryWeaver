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
                },
                // Leases (SPEC D13): a missing or corrupt `leases` array means
                // no guard, never a load failure — malformed lease entries are
                // dropped individually, the models still parse.
                leases = root.array("leases").mapNotNull { item ->
                    val lease = item as? JsonValue.Obj ?: return@mapNotNull null
                    val packageName = lease.string("package")
                    val file = lease.string("file")
                    val lastOpen = lease.string("last_open")
                    if (packageName.isBlank() || file.isBlank() || lastOpen.isBlank()) {
                        return@mapNotNull null
                    }
                    SharedModelLease(packageName = packageName, file = file, lastOpen = lastOpen)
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
                }),
                "leases" to arr(index.leases.map { lease ->
                    objOf(
                        "package" to str(lease.packageName),
                        "file" to str(lease.file),
                        "last_open" to str(lease.lastOpen)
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
     *
     * Leases (spec D13) merge the same way: union by (package, file), and on
     * a conflict the later `last_open` wins (an unparseable timestamp loses
     * to a parseable one); base order is kept, new leases append.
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
            models = merged,
            leases = SharedGgufLeases.merge(base.leases, incoming.leases)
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

    /**
     * Rescan-rebuild (spec D12): rebuilds the index from a folder scan, so a
     * lost entry is metadata, never a lost model. [scanned] is the scan
     * result (recognized files only carry usable metadata; unrecognized files
     * still get an entry when the folder holds them, with an empty hash —
     * the loader ignores hash-less entries, and the next scan re-hashes).
     * Existing entries for files still present keep their metadata
     * (added_by/added_at/source_url/name/quant/params_b/bytes); a file whose
     * hash changed (same name, different bytes) is treated as a new file and
     * loses its old `verified_at`. Entries for files no longer in the folder
     * are dropped, as are their leases. Leases for surviving files are kept
     * as-is (leases are refreshed on open, not on scan — spec D13).
     */
    fun rebuildFromScan(
        existing: SharedModelsIndex,
        scanned: List<SharedModelInfo>,
        now: String,
        updatedBy: String
    ): SharedModelsIndex {
        val byFile = existing.models.associateBy { it.file }
        val models = scanned.map { info ->
            val old = byFile[info.file]
            if (old != null && old.sha256.equals(info.sha256, ignoreCase = true) &&
                SharedGgufIndex.isValidSha256(info.sha256)
            ) {
                old
            } else {
                SharedModelEntry(
                    file = info.file,
                    name = info.name,
                    sha256 = info.sha256.takeIf { SharedGgufIndex.isValidSha256(it) } ?: "",
                    paramsB = info.paramsB,
                    quant = info.quant,
                    bytes = info.bytes,
                    verifiedAt = if (info.verified) now else ""
                )
            }
        }
        val surviving = scanned.map { it.file }.toSet()
        return SharedModelsIndex(
            version = existing.version,
            updatedAt = now,
            updatedBy = updatedBy,
            models = models,
            leases = existing.leases.filter { it.file in surviving }
        )
    }
}

/**
 * Deletion-guard leases (SPEC D13, decided 7 Dec 2026): pure, JVM-testable.
 *
 * - One lease per (package, file), written/refreshed on model open ONLY
 *   (never on scan or download).
 * - STALE-LEASE RULE (spec value — do not change the number in a PR): a
 *   lease is stale after the model has not been opened in 30 days. A stale
 *   lease does not block deletion, and the deleting app removes the stale
 *   lease entry when it deletes the file.
 * - A lease whose timestamp does not parse is treated as stale (fail-open
 *   for deletion: a corrupt timestamp must never block a delete forever).
 * - ONLY-COPY RULE: if the file being deleted is the only copy of that
 *   catalog entry in the folder, deletion requires explicit user
 *   confirmation naming the file — even with no live lease. "Same catalog
 *   entry" means the same sha256 (when both sides carry a valid hash) or
 *   the same non-blank index name; a file with no index entry at all counts
 *   as its own only copy, so deleting it always needs confirmation.
 * - A missing or corrupt `leases` array parses to no leases (see
 *   [SharedGgufIndex.parse]) — the guard degrades to the only-copy
 *   confirmation, never a load failure.
 */
object SharedGgufLeases {
    /** Spec value: a lease is stale after 30 days with no open. Do not change in a PR. */
    const val STALE_AFTER_DAYS = 30L

    /** Outcome of asking whether [file] may be deleted right now. */
    sealed interface DeletionDecision {
        /** Delete freely: no live lease and another copy of the entry exists. */
        data class Allowed(val file: String) : DeletionDecision
        /** A live lease exists: block and prompt, naming the file and the leasing packages. */
        data class BlockedByLease(val file: String, val packages: List<String>) : DeletionDecision
        /** No live lease, but this is the only copy: delete only after explicit confirmation naming the file. */
        data class NeedsOnlyCopyConfirmation(val file: String) : DeletionDecision
    }

    /** Parses an ISO-8601 timestamp, or null when it does not parse. */
    fun parseTimestamp(value: String): java.time.Instant? =
        runCatching { java.time.Instant.parse(value) }.getOrNull()

    /** True when [lease] is live at [now]: opened within the last 30 days. Unparseable timestamps are stale. */
    fun isLive(lease: SharedModelLease, now: java.time.Instant): Boolean {
        val opened = parseTimestamp(lease.lastOpen) ?: return false
        if (opened.isAfter(now)) return true // clock skew: a future open still counts as live
        return java.time.Duration.between(opened, now).toDays() < STALE_AFTER_DAYS
    }

    /** The live leases on [file] at [now]. */
    fun liveLeasesFor(index: SharedModelsIndex, file: String, now: java.time.Instant): List<SharedModelLease> =
        index.leases.filter { it.file == file && isLive(it, now) }

    /**
     * Returns [index] with the lease for ([packageName], [file]) written or
     * refreshed to [now] (ISO-8601 UTC). One lease per (package, file);
     * other leases are untouched.
     */
    fun refreshLease(
        index: SharedModelsIndex,
        packageName: String,
        file: String,
        now: String
    ): SharedModelsIndex {
        val updated = SharedModelLease(packageName = packageName, file = file, lastOpen = now)
        val rest = index.leases.filterNot { it.packageName == packageName && it.file == file }
        return index.copy(leases = rest + updated)
    }

    /** Returns [index] with every lease on [file] removed (used when the file is deleted). */
    fun removeLeasesFor(index: SharedModelsIndex, file: String): SharedModelsIndex =
        index.copy(leases = index.leases.filterNot { it.file == file })

    /** Union of two lease lists by (package, file); on conflict the later `last_open` wins. */
    fun merge(base: List<SharedModelLease>, incoming: List<SharedModelLease>): List<SharedModelLease> {
        val merged = mutableListOf<SharedModelLease>()
        val positionByKey = mutableMapOf<Pair<String, String>, Int>()
        fun upsert(lease: SharedModelLease) {
            if (lease.packageName.isBlank() || lease.file.isBlank() || lease.lastOpen.isBlank()) return
            val key = lease.packageName to lease.file
            val position = positionByKey[key]
            if (position == null) {
                positionByKey[key] = merged.size
                merged.add(lease)
            } else {
                val current = merged[position]
                val currentTime = parseTimestamp(current.lastOpen)
                val incomingTime = parseTimestamp(lease.lastOpen)
                val incomingWins = when {
                    incomingTime == null -> false
                    currentTime == null -> true
                    else -> incomingTime.isAfter(currentTime)
                }
                if (incomingWins) merged[position] = lease
            }
        }
        base.forEach(::upsert)
        incoming.forEach(::upsert)
        return merged
    }

    /**
     * The deletion decision for [file] at [now]. [filesPresent] is every
     * model filename currently in the folder. A live lease blocks; otherwise
     * the only-copy rule decides between [DeletionDecision.Allowed] and
     * [DeletionDecision.NeedsOnlyCopyConfirmation].
     */
    fun deletionCheck(
        index: SharedModelsIndex,
        file: String,
        filesPresent: List<String>,
        now: java.time.Instant
    ): DeletionDecision {
        val live = liveLeasesFor(index, file, now)
        if (live.isNotEmpty()) {
            return DeletionDecision.BlockedByLease(file, live.map { it.packageName }.distinct().sorted())
        }
        if (isOnlyCopy(index, file, filesPresent)) {
            return DeletionDecision.NeedsOnlyCopyConfirmation(file)
        }
        return DeletionDecision.Allowed(file)
    }

    /** True when no other file in the folder is the same catalog entry as [file]. */
    fun isOnlyCopy(index: SharedModelsIndex, file: String, filesPresent: List<String>): Boolean {
        val entry = index.models.firstOrNull { it.file == file } ?: return true
        val others = filesPresent.filter { it != file }
        if (others.isEmpty()) return true
        val sameHash = SharedGgufIndex.isValidSha256(entry.sha256)
        return others.none { other ->
            val otherEntry = index.models.firstOrNull { it.file == other }
            when {
                otherEntry == null -> false
                sameHash && SharedGgufIndex.isValidSha256(otherEntry.sha256) &&
                    otherEntry.sha256.equals(entry.sha256, ignoreCase = true) -> true
                entry.name.isNotBlank() && otherEntry.name.isNotBlank() &&
                    otherEntry.name == entry.name -> true
                else -> false
            }
        }
    }
}
