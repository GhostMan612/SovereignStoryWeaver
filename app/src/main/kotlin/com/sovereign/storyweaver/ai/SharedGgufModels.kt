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
    val models: List<SharedModelEntry> = emptyList()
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
        // Qwen3.5-0.8B: UNVERIFIED — empty on purpose, never invent a hash.
        // The publisher (Qwen) ships SafeTensors only: Qwen/Qwen3.5-0.8B
        // (checked 2026-12-06 via the HF tree API — no .gguf in the repo).
        // Every GGUF build is a community quant with its own bytes and hash
        // (axteam, bartowski, daniloreddy, ...), so no single publisher hash
        // exists to pin. Fill this in only once Glenn picks one publisher
        // build to pin, with its source URL and the date checked.
        SharedCatalogEntry("Qwen3.5-0.8B", "qwen3.5-0.8b-q4_k_m.gguf", 0.8, "Q4_K_M", 596_000_000, "", null),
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
