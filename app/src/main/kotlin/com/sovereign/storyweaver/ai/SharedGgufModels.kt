package com.sovereign.storyweaver.ai

// Shared GGUF model store — contract types for the cross-repo spec (v1),
// ~/workspace/shared-gguf-store/SPEC.md. One shared folder `.Sovereign_GGUFs`
// inside Documents (`/storage/emulated/0/Documents/.Sovereign_GGUFs`),
// reached only through SAF (D3) — no MANAGE_EXTERNAL_STORAGE, no
// Android/data sharing. The folder is untrusted input: SHA-256 verification
// runs before first load, always; the index is advisory.
//
// Ported from HuntingDog core/ai/SharedGgufModels.kt (main 3602a6e), adapted:
// - No kotlinx.serialization in this repo: SharedModelsIndex/SharedModelEntry
//   are plain data classes; JSON lives in SharedGgufIndex via ModelsJson.
// - The catalog is the same two entries; the LFM3 hash/URL below are copied
//   from HuntingDog's catalog entry, which records them as VERIFIED 2026-12-06
//   from the publisher repo LiquidAI/LFM3-1.7B-GGUF — this WO did not re-check
//   them live against Hugging Face.

const val SHARED_GGUF_FOLDER_NAME = ".Sovereign_GGUFs"

/** Canonical parent of the shared folder (SPEC D2; Glenn, kept 6 Dec 2026). */
const val SHARED_GGUF_PARENT_PATH = "/storage/emulated/0/Documents"

/** Canonical absolute path of the shared folder. */
const val SHARED_GGUF_STORE_PATH = "/storage/emulated/0/Documents/.Sovereign_GGUFs"

/**
 * Canonical document ID of the shared folder in the external-storage
 * provider (SPEC D2/D9/D10): the folder as picked from Documents.
 * Used for the `EXTRA_INITIAL_URI` convergence hint (D9), for
 * rename-resilient resolution (D10), and for grant recovery (D11).
 * NOTE: external-storage document IDs are path-based — renaming the folder
 * in the Files app changes this ID, so storing it does not by itself
 * survive a rename (see `SharedGgufStore.storeFolder()`); it survives a
 * lost stored URI string and identifies the folder among persisted grants.
 */
const val SHARED_GGUF_CANONICAL_DOCUMENT_ID = "primary:Documents/.Sovereign_GGUFs"

enum class SharedModelSource { INDEX, HEADER, BOTH }

/**
 * One model found by the scanner. [sha256] is "" when unknown; [verified] is true
 * only when the hash is known and matches the index or catalog. [recognized] is
 * false for unparseable files: they are listed, never suggested, never loaded.
 */
data class SharedModelInfo(
    val file: String, // bare filename, never a path
    val name: String,
    val arch: String, // general.architecture, or "unknown"
    val quant: String, // e.g. "Q4_K_M", or "unknown"
    val paramsB: Double,
    val paramsSource: String, // "header" | "catalog"
    val bytes: Long,
    val sha256: String,
    val verified: Boolean,
    val source: SharedModelSource,
    val recognized: Boolean
)

/** `models.json` (spec §4, version 1). Unknown fields are ignored on read. */
data class SharedModelsIndex(
    val version: Int = 1,
    val updatedAt: String = "",
    val updatedBy: String = "",
    val models: List<SharedModelEntry> = emptyList(),
    /** Deletion-guard leases (SPEC D13, decided). Additive: old clients ignore it. */
    val leases: List<SharedModelLease> = emptyList()
)

/**
 * One deletion-guard lease (SPEC D13): an app that opened [file] records
 * itself here so another app does not delete a model in use. One lease per
 * (package, file); refreshed on every open. [lastOpen] is an ISO-8601 UTC
 * timestamp of the last open. A lease is stale after 30 days with no open
 * (spec value — do not change the number in a PR) and does not block
 * deletion; a missing or corrupt `leases` array means no guard at all.
 */
data class SharedModelLease(
    val packageName: String, // `package` on the wire (spec §4)
    val file: String, // bare filename, never a path
    val lastOpen: String // ISO-8601 UTC, e.g. "2026-12-07T12:00:00Z"
)

data class SharedModelEntry(
    val file: String, // bare filename, never a path
    val name: String = "",
    val sourceUrl: String = "",
    val sha256: String, // required; entries without a hash are ignored by the loader
    val paramsB: Double = 0.0,
    val quant: String = "",
    val bytes: Long = 0,
    val addedBy: String = "",
    val addedAt: String = "",
    val verifiedAt: String = ""
)

/**
 * A known-good model the app can recommend and download. [expectedSha256] is null
 * when no publisher hash has been verified for this build: a download then
 * requires a user-supplied expected SHA-256 and no hash is ever invented.
 * [sourceUrl] is "" when no publisher URL has been verified; same rule — the
 * user supplies it at download time.
 */
data class SharedCatalogEntry(
    val name: String,
    val file: String, // expected filename in the shared folder
    val paramsB: Double,
    val quant: String,
    val approxBytes: Long,
    val sourceUrl: String,
    val expectedSha256: String?
)

/** Recommended models (spec §1). Hashes/URLs are pinned only from a verified publisher source. */
object SharedModelCatalog {
    val entries: List<SharedCatalogEntry> = listOf(
        // Qwen2.5-1.5B-Instruct Q4_K_M - VERIFIED 2026-12-08 (WO-010, D-01)
        // from the publisher repo bartowski/Qwen2.5-1.5B-Instruct-GGUF, file
        // Qwen2.5-1.5B-Instruct-Q4_K_M.gguf, 986,048,768 bytes, HF LFS oid
        // (SHA-256) via
        // https://huggingface.co/api/models/bartowski/Qwen2.5-1.5B-Instruct-GGUF/tree/main.
        // Glenn's WO-010 decision replaced the unpinned Qwen3.5-0.8B entry.
        SharedCatalogEntry(
            "Qwen2.5-1.5B-Instruct", "qwen2.5-1.5b-instruct-q4_k_m.gguf", 1.5, "Q4_K_M",
            986_048_768,
            "https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
            "1adf0b11065d8ad2e8123ea110d1ec956dab4ab038eab665614adba04b6c3370"
        ),
        // LFM3-1.7B Q4_K_M — VERIFIED 2026-12-06 from the publisher repo
        // LiquidAI/LFM3-1.7B-GGUF (the official Liquid AI build), file
        // LFM3-1.7B-Q4_K_M.gguf, 1,099,627,808 bytes, HF LFS oid (SHA-256)
        // via https://huggingface.co/api/models/LiquidAI/LFM3-1.7B-GGUF/tree/main.
        // Copied from HuntingDog's verified catalog entry (same date, same
        // source); this WO did not re-check the hash live. The publisher
        // filename differs in case from the catalog filename; the hash
        // verifies bytes, not the local name.
        SharedCatalogEntry(
            "LFM3-1.7B", "lfm3-1.7b-q4_k_m.gguf", 1.7, "Q4_K_M", 1_099_627_808,
            "https://huggingface.co/LiquidAI/LFM3-1.7B-GGUF/resolve/main/LFM3-1.7B-Q4_K_M.gguf",
            "3793e1e6e2266919d6e015287221b41100175a98eddaba92e111aed3b05c93c4"
        )
    )
}

/** Suggester outcome (spec §6). [fits] false means nothing fits: say so plainly. */
data class SharedSuggestion(
    val info: SharedModelInfo?, // verified model already present, if any
    val catalog: SharedCatalogEntry?, // model to download, if none present fits
    val expectedRamBytes: Long,
    val reason: String,
    val fits: Boolean
)

/** One legacy private-dir model offered for the one-time migration (spec §9). */
data class LegacyMigrationCandidate(
    val file: java.io.File,
    val name: String,
    val bytes: Long,
    val sha256: String,
    val alreadyInSharedFolder: Boolean
)

/** Why a catalog model counts as missing from the shared folder (SPEC D14). */
enum class MissingReason {
    /** No file with the catalog filename is in the folder. */
    ABSENT,
    /** A file with the name is present but wrong: unrecognized header, wrong
     * size (vs the size recorded for it in `models.json`), or wrong hash (vs
     * the catalog's pinned SHA-256). Counts as missing: re-download/verify. */
    WRONG_SIZE_OR_HASH
}

/**
 * One catalog model missing from the shared folder (SPEC D14), with the fit
 * info the Models screen shows: [expectedRamBytes] from the spec §6 rule of
 * thumb, [fits] whether it fits this device, [recommended] whether it is the
 * suggester's current recommendation.
 */
data class MissingCatalogModel(
    val entry: SharedCatalogEntry,
    val reason: MissingReason,
    val expectedRamBytes: Long,
    val fits: Boolean,
    val recommended: Boolean
)
