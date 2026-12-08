# SovereignStoryWeaver — Read-Only Repo Audit (full-repo sweep)

- **Repo:** GhostMan612/SovereignStoryWeaver (public Kotlin AI-assisted book/comic-manga reader, `com.sovereign.storyweaver`; native Android Kotlin/Jetpack Compose + embedded Godot 4 cozy reading room)
- **Main SHA audited:** `898330caea31412ad43231ae9d4ffd9ccd6555aa` — "docs(handbooks): place Git & GitHub Actions CI-CD (v1.1 box set) (#25)"
- **Date:** 7 Dec 2026 (~09:37–10:00 CST audit window; all reads via `gh api`, no git/build commands in the local clone)
- **Method:** API-only read of the recursive tree + contents API for the files cited below; handbook lens = tuned notes under `~/workspace/research_notes/` (read first) + placed books under `docs/handbooks/` on main. Finding style follows the vault reverse audit (G-1..G-13). Durable corrections applied (Ollama 11450, Documents `.Sovereign_GGUFs`, Moto G 2025 n_threads=2, DataStore+Tink, PBKDF2 600k, Qwen SafeTensors-only, nomic-embed-text 768d, QA D15, Geo D14, TS MCP D12, Godot D11, Federal D11, GGUF-LLM-text-not-speech).

## ⚠️ Main moved past the brief's baseline

The brief said audit against main `8eab380`, with WO-005 as draft PR #7 and 4 open draft PRs. **That state is stale.** Verified via API during this audit:

- WO-005 **merged** as `c601ef2` (PR #7, merged 2026-12-07T15:14:53Z). Godot 4 handbook PR #9 also merged.
- Copy-A1 (#10) and Copy-D D1 (#11) merged. Handbook placements #15–#20, #24, #25, **#28 (Offline Knowledge Graphs, merged 15:36:21Z)** all landed.
- **17 handbook PDFs now on main** (was 7 placed + set 8 draft at the brief's snapshot).
- Open PRs are now **8 drafts**, all copy work except none handbook: #12 (D2 fit modes), #13 (A2 mmap/libarchive), #14 (D3 TriState filters), #21 (D4 SAF onboarding), #22 (A3 ComicInfo.xml), #23 (Copy-C C1 panel detection), #26 (Copy-D D5 themes), #27 (copy-A4 viewer flags). PR #28 in the brief's list is already merged.
- Latest CI runs green (head `898330c`, `SovereignStoryWeaver CI`, success) — but see SW-5: that workflow only runs a secret-scan grep, pytest, and schema/manifest validation.

Findings below are against `898330c`, not `8eab380`. Anything the brief described as "draft PR #7 / #9" is now merged code and was audited as such.

## Findings table

| # | Severity | Finding |
|---|----------|---------|
| SW-1 | BLOCKER | RTDN webhook + all `/v1` endpoints unauthenticated; anyone can POST `SUBSCRIBED` and grant premium, or mint fresh uids to reset trial/quota |
| SW-2 | MAJOR | Entitlement store is in-memory only — restart wipes trial clock, quotas, and RTDN dedup |
| SW-3 | MAJOR | llama `n_threads` clamped to 4 on the 8-core Dimensity 6300; durable correction says 2 |
| SW-4 | MAJOR | No SBOM; NOTICE covers Mihon only (llama.cpp, Godot, Media3, sqlite-bundled missing); OSS Licensing book unplaced; no CI license gate |
| SW-5 | MAJOR | QA D15 violated: no `docs/qa/runs/` at all; CI runs no JVM tests and no APK build |
| SW-6 | MAJOR | Unbounded import/decompression: `copyUriToTemp`, `EpubParser.readEntryText` (`readBytes()`), TXT `readText()` — hostile file can OOM a 4 GB phone |
| SW-7 | MINOR | Handbook README Fit/Corrections sections still verified against `cc125a8`; several claims now false (WO-004 collision, Media3/mixer "interface only") |
| SW-8 | MINOR | Missing domain books: OSS Licensing/SBOM + Offline Backup/Restore unplaced; no user-state backup/restore code at all |
| SW-9 | MINOR | Proxy `narration_cache` unbounded dict, no TTL/eviction; no FinOps per-user COGS alerts or vendor hard caps |
| SW-10 | MINOR | Catalog rigor gaps: Qwen `approxBytes` 596M is an unverified estimate; LFM3 hash copied from HuntingDog, not re-checked live; `STANDARD_3B_Q4` tier has no pinned 3B model |
| SW-11 | MINOR | No certificate pinning on proxy endpoints; release proxy URL still placeholder `https://proxy.sovereignstoryweaver.invalid` |

**Counts: 1 BLOCKER, 5 MAJOR, 5 MINOR — 11 findings.**

---

## SW-1 — BLOCKER — Unauthenticated RTDN webhook grants premium; all proxy endpoints trust a self-asserted uid

- **Evidence:**
  - `proxy/app/main.py:338-348` (`play_rtdn`): `POST /v1/webhooks/play-rtdn` takes `{uid, message_id, event}` and calls `store.apply_rtdn(...)` with **no signature, JWT/OIDC, or Google Play verification anywhere** — grep for `Authorization|Bearer|api_key|verify|jwt|JWT|signature` across `proxy/app/main.py` + `proxy/app/entitlements.py` returns **zero hits**. `proxy/requirements.txt` has no `google-api-python-client` / auth library (fastapi, uvicorn, pydantic, httpx, pytest only).
  - `proxy/app/entitlements.py:159-180` (`apply_rtdn`): event string `SUBSCRIBED`/`RENEWED`/`ACTIVE` → `stored_tier = TIER_PREMIUM`. Idempotency by `message_id` is implemented (dedup set) — the *only* part of the book's Pack 3 rule present.
  - Every other endpoint is the same shape: `GET /v1/entitlement?uid=…` (`main.py:234`), `POST /v1/narrate/stream`, `POST /v1/qa` — uid is a client-supplied string; the server never authenticates the caller. A modified client can mint a fresh uid per request and get a fresh 10-day trial + full quotas forever.
- **Handbook violated:** Metered AI Proxy book, Pack 3 (Play Billing RTDN & Webhook Verification — "OIDC JWT verify, `subscriptionsv2.get`, idempotency by `messageId`"; "trust the client; verify server-side") and Pack 2 (server-side trial clock — "Prevents reinstall trial resets"). Also Android Security Hardening book (server-side entitlement verification).
- **Fix shape:** code (VM-buildable proxy change) + Glenn-decision: verify RTDN via Google Play Developer API `subscriptionsv2.get` with a service-account credential (never in the APK; server env only), reject unsigned webhooks, and bind uid to a Play purchase token / signed install attestation. Until then the proxy must not be treated as a billing boundary — it is a demo seam only. **Do not ship a paid tier on this proxy as-is.**
- **Note:** the client side is honest about the seam — `ProxyClient.kt:62-63,70` enforces TLS-only (loopback http for dev) and `proxy/app/main.py:3` states "Zero keys in the Android APK". The hole is entirely server-side.

## SW-2 — MAJOR — Entitlement store is in-memory only; restart wipes trial clock, quotas, and RTDN dedup

- **Evidence:** `proxy/app/entitlements.py:60-70` — `EntitlementStore._records: dict[str, EntitlementRecord] = {}`; no SQLite, no file, no Redis anywhere in `proxy/`. `proxy/app/main.py:215` — `narration_cache: dict[str, bytes] = {}` likewise. A proxy restart (deploy, crash, scale-to-zero) resets every trial to day 0, zeroes all daily quotas, and clears `seen_message_ids`, so a previously-applied RTDN event applies again.
- **Handbook violated:** Metered AI Proxy book, Pack 2 (authoritative DB entitlement schema — "Authoritative DB" trial clock; "Blocks infinite free trials") and Pack 10 (FinOps telemetry). The book's table row is explicit: trial clock "Display only | Authoritative DB".
- **Fix shape:** code (VM-buildable): persist `EntitlementStore` to SQLite (one table, same fields as the in-memory record; WAL; `message_id` unique) or Redis if the host provides it; load on startup. Spec-only if Glenn wants a hosted DB choice instead. This is the precondition for SW-1's fix to mean anything — verification without persistence still resets on restart.

## SW-3 — MAJOR — llama `n_threads` clamped to 4 on the Dimensity 6300; durable correction says 2

- **Evidence:**
  - `app/src/main/kotlin/com/sovereign/storyweaver/ai/NativeLlamaRuntime.kt:38` — `internal fun clampLlamaThreads(processors: Int): Int = processors.coerceIn(1, 4)`; `:58` — `val threads = clampLlamaThreads(Runtime.getRuntime().availableProcessors())`. On the Moto G 2025 `availableProcessors()` returns 8 (2× performance + 6× A55) → threads = **4**.
  - The JNI side faithfully applies it: `app/src/main/cpp/storyweaver_llama_jni.cpp:204-205` — `ctx_params.n_threads = threads; ctx_params.n_threads_batch = threads`.
  - The Local AI notes already record this exact error twice (`local-ai-master-handbook-notes.md:265-267, 615, 1259-1262`): "pin n_threads to your 4 performance cores" is wrong for the Dimensity 6300; `n_threads = 2`, not 4.
- **Handbook violated:** On-Device AI & Local LLMs book §2.4/§11.3 as corrected by the tuned notes + the durable correction in this brief (Moto G 2025: 2 performance cores → n_threads=2).
- **Fix shape:** code (VM-buildable, JVM-testable): clamp to performance-core count, not total cores — hardcode `2` on the known Moto G 2025 profile or derive from `/sys/devices/system/cpu` topology; add a unit test asserting `clampLlamaThreads(8) == 2`. Device leg: re-measure tokens/sec + thermals on Moto G after the change.
- **Related (folded in, not separate):** `HardwareTierAdvisor.kt:12-13` still advertises a `STANDARD_3B_Q4` tier (2,048 ctx) above 4.5 GB RAM — see SW-10 for the missing 3B catalog model.

## SW-4 — MAJOR — No SBOM; NOTICE covers Mihon only; OSS Licensing book unplaced; no CI license gate

- **Evidence:**
  - `NOTICE` is 32 lines and names **only Mihon** (Apache-2.0). No entry for llama.cpp (MIT, vendored via FetchContent from `ggml-org/llama.cpp` — `app/src/main/cpp/CMakeLists.txt`), Godot engine (MIT, `org.godotengine:godot:4.7.2.stable`), Media3/session (Apache-2.0), `androidx.sqlite:sqlite-bundled`, Compose BOM artifacts, or the LFM3/Qwen weight licenses. Apache-2.0 §4(d) requires preserving upstream NOTICE text; the OSS notes flag exactly this (`oss-licensing-compliance-sbom-master-handbook-notes.md:151,155,171`).
  - No SBOM file anywhere in the tree (no `sbom.cdx.json`, no CycloneDX/SPDX artifact, no `config/licenses/`); no license-scan step in `.github/workflows/ci.yml` (secret-scan grep + pytest + schema validation only).
  - The OSS Licensing / Compliance / SBOM book exists in `~/workspace/research_notes/` but has **no PDF under `docs/handbooks/`** — it is one of the unplaced sets (see SW-8).
  - Weight-license angle: the OSS notes (§Pack 7 / line 202) require a CycloneDX ML-BOM entry per downloadable model with SHA-256 + verified weight license URL. The LFM3 entry in `SharedGgufModels.kt:96-108` carries a hash + HF URL; the Qwen entry (`:88-95`) carries neither (by design — no publisher GGUF exists). Neither is recorded in any SBOM.
  - `CMakeLists.txt` pins llama.cpp by `GIT_TAG b8999` with `GIT_SHALLOW TRUE` — a short-hash tag with no full-commit pin and no source-hash verification at fetch time.
- **Handbook violated:** OSS Licensing / Compliance / SBOM Master Handbook, Packs 7 (CycloneDX 1.7, SPDX 3.0, ML-BOM), 8 (NOTICE preservation), 9 (fail-closed Trivy/Syft CI gate).
- **Fix shape:** code (VM-buildable: SBOM generation script + `NOTICE` completion + CI license-scan job) + spec-only for the ML-BOM weight-license URLs (Glenn picks the Qwen community quant first — SW-10). Pin the full llama.cpp commit SHA in CMakeLists.txt.

## SW-5 — MAJOR — QA D15 violated: no `docs/qa/runs/`; CI runs no JVM tests and no APK build

- **Evidence:**
  - `docs/qa/runs` → contents API 404 (verified this audit). No QA JSON file exists anywhere in the tree. QA D15 requires one JSON per run at `docs/qa/runs/<date>_<sha>.json`, status `pass|fail|flaky|quarantined`.
  - `.github/workflows/ci.yml` (read via API): jobs = Zero-Key APK Secret Scan (grep) + Proxy Test Suite (pytest) + Validate SQLite Schemas & JSON Manifests. **No `./gradlew test` job, no APK build, no 16 KB ELF gate** — despite `app/build.gradle.kts` comments asserting 16 KB alignment "verified in APK" for the llama `.so` and the Godot libs, and despite the WO-002 16 KB hard invariant (Godot 4.7.2 vs 4.3/4.4.1 4 KB).
  - The Testing & QA Master (v1.2) book *is* placed (`docs/handbooks/testing_qa_master_complete_masterbook_v1_2.pdf`), so the gap is enforcement, not coverage. The handbooks README itself admits it ("the live `.github/workflows/ci.yml` runs only a secret-scan grep and schema/manifest validation — no unit-test job, no APK build").
- **Handbook violated:** Testing & QA Master v1.2 + QA D15 decision; Android Gradle KTS/NDK/16 KB book Pack 9 (CI 16 KB gate — "readelf CI gate").
- **Fix shape:** code (VM-buildable workflow edit is **workflow-scope** — the GitHub token cannot touch `.github/workflows/*`, so this is Glenn's browser/laptop step per the standing token limitation; spec it exactly: add `testDebugUnitTest` + `assembleDebug` + `readelf -l` 16 KB check jobs, then record the first run as `docs/qa/runs/2026-12-07_<sha>.json`).

## SW-6 — MAJOR — Unbounded import/decompression: hostile EPUB/CBZ/TXT can OOM a 4 GB phone

- **Evidence:**
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/SafBookImporters.kt` (`copyUriToTemp`): copies the picked SAF stream to `cacheDir` with **no size cap** — `inp.copyTo(out)` in a 64 KB loop, no byte budget, no `contentLength` check.
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/EpubParser.kt:104-110` (`readEntryText`): `zip.getInputStream(entry).use { input -> input.readBytes() }` — uncapped decompression of an arbitrary zip entry (classic zip-bomb shape; a small compressed entry can expand to gigabytes). Same pattern for every spine chapter (`:61`).
  - TXT path: `importFromTempFile` falls through to `tempFile.readText(...)` — whole file into memory, no cap.
  - `CbzParser.kt:15-16` lists all entries; no entry-count cap. (Mitigating: `ComicViewport` does bounded 24 MB sampled-bitmap LRU + power-of-two `inSampleSize` per the handbook README — the *render* path is bounded, the *import* path is not.)
  - Note: `EpubParser.normalizePath` (`:112-126`) correctly collapses `..` segments, so zip-slip traversal is handled — the gap is size, not path.
- **Handbook violated:** Ebook Reader Engines book, Pack 1 (canonical ingestion pipeline — bounded streaming) + Pack 5 (streaming & bitmap pool — "streaming", not load-whole-file); Android Security Hardening book (untrusted-input handling — imported files are attacker-controlled).
- **Fix shape:** code (VM-buildable): cap `copyUriToTemp` at a documented max book size (e.g. reject > 512 MB with a user-facing error), cap `readEntryText` with a bounded read (e.g. 16 MB per entry), cap zip entry count; unit-test with a crafted oversized entry. No device leg needed beyond a Moto G import of a large CBZ.

## SW-7 — MINOR — Handbook README Fit/Corrections sections stale vs post-merge main

- **Evidence:** `docs/handbooks/README.md` — every Fit section is stamped "verified against live main `cc125a8`". Since then: WO-004 landed (3-bus mixer + MediaSessionService — `app/build.gradle.kts` now has `androidx.media3:media3-session:1.4.1`; the README's Adaptive Soundscapes section still says "no Media3/ExoPlayer dependency; `MediaSessionService` hits only docs, no code" and the TTS section says Pack 6 "no Media3 in code"); the WO-004 numbering collision called "open" in the Soundscapes Decisions section was resolved by the GGUF work becoming WO-005 (merged `c601ef2`); Pack 1 mixer "interface only" is now implemented (`ThreeBusAudioMixer.kt`, `ThreeBusMixerCore.kt`, `StoryPlaybackService.kt`).
- **Handbook violated:** none in substance — the README is self-timestamped, so the claims are stale-dated rather than false. But the audit method explicitly asks for stale handbook claims, and a reader landing on the README today gets a wrong picture of shipped code.
- **Fix shape:** spec-only/doc edit (VM-buildable): one re-verification pass over the README's 17 sections against `898330c`, updating base SHAs and striking resolved corrections. Cheap; do it once the merge run settles.

## SW-8 — MINOR — Missing domain books: OSS Licensing/SBOM + Offline Backup/Restore unplaced; no user-state backup/restore

- **Evidence:** 17 of the 20 gap-audit sets are placed on main. Unplaced sets relevant to shipped code: (a) **OSS Licensing / Compliance / SBOM** — notes at `~/workspace/research_notes/oss-licensing-compliance-sbom-master-handbook-notes.md`, no PDF in `docs/handbooks/` (see SW-4 for the live consequences); (b) **Offline Backup / Restore & Portability** — notes at `~/workspace/research_notes/offline-backup-restore-portability-master-handbook-notes.md`, no PDF in `docs/handbooks/`. The app has a two-database split (`schema/book_content_v1.sql` immutable vs `schema/user_state_v1.sql` progress/bookmarks/notes/cast) with **no export/import/backup path** — uninstall or data-clear loses all user state with no recovery. (c) The third unplaced set could not be pinned from the matrix file (no StoryWeaver row found in `masterbook-matrix-gaps-2026-12-05.md`); the gap-audit list itself should be re-checked.
- **Handbook violated:** gap-audit completeness (20 sets); Offline Backup/Restore book (user-state portability).
- **Fix shape:** doc placement (Glenn's Drive step — place the two PDFs as draft PRs like #15–#28) + spec-only for the backup/restore work order (SAF export of `user_state.db` + re-import; Glenn-decision on scope).

## SW-9 — MINOR — Proxy `narration_cache` unbounded; no FinOps caps/alerts

- **Evidence:** `proxy/app/main.py:215` — `narration_cache: dict[str, bytes] = {}`; `:257-271` — cache key is `sha256(text+voice)` with no size bound, no TTL, no eviction, no max-entries. A long-running proxy accumulates PCM indefinitely. No per-user COGS tracking, spend alerts, or vendor hard caps anywhere in `proxy/` (the metered book's Pack 10).
- **Handbook violated:** Metered AI Proxy book, Pack 10 (FinOps Telemetry, Spend Alerts & Launch Checklist — "Per-user COGS alerts, vendor hard caps").
- **Fix shape:** code (VM-buildable): bounded LRU (e.g. 256 entries / 512 MB) with TTL; log per-uid daily cost counters. Vendor hard caps are spec-only until a real TTS vendor is chosen (the cloud adapter is currently a deterministic mock — `main.py:95,124` "Cloud adapter seam: configured purely by env").

## SW-10 — MINOR — Catalog rigor gaps: Qwen size estimate unverified; LFM3 hash second-hand; 3B tier has no model

- **Evidence:**
  - `SharedGgufModels.kt:88-95`: Qwen3.5-0.8B entry deliberately leaves URL + hash empty ("never invent a hash", correct — Qwen ships SafeTensors only, every GGUF is a community quant) — but `approxBytes = 596_000_000` is still stated as a bare number with no source or date. An estimate presented with the same precision as the verified LFM3 byte count (`1_099_627_808`, HF LFS oid) invites the reader to trust it equally.
  - `:96-108`: LFM3 hash `3793e1e6…` is "Copied from HuntingDog's verified catalog entry (same date, same source); this WO did not re-check the hash live." Second-hand verification, flagged honestly in-code — still owed a live re-check.
  - `HardwareTierAdvisor.kt:12-13`: `STANDARD_3B_Q4` tier (2,048 ctx) is offered above 4.5 GB RAM, but the catalog (`SharedModelCatalog.entries`) contains **no 3B model at all** — the tier can never be satisfied by a pinned download. The Local AI notes say a 3B model is "not a realistic daily phone model on 4 GB" and the only realistic 4 GB picks are Qwen3.5-0.8B / LFM3-1.7B.
- **Handbook violated:** On-Device AI book (pinned downloads with verified hash/URL) + durable correction (Qwen3.5-0.8B publisher build still unpicked).
- **Fix shape:** Glenn-decision (pick one Qwen community quant to pin, with URL + hash + date checked) + code (VM-buildable: mark `approxBytes` as an estimate in the field name/comment; re-verify the LFM3 hash live via the HF tree API; either pin a 3B model or delete the `STANDARD_3B_Q4` tier).

## SW-11 — MINOR — No certificate pinning; release proxy URL still a placeholder

- **Evidence:** `app/build.gradle.kts:36-40` — release `PROXY_BASE_URL` is `"https://proxy.sovereignstoryweaver.invalid"` (placeholder "until a real domain exists"). `ProxyClient.kt` uses `HttpURLConnection` (platform stack, so `network_security_config.xml` does govern it — cleartext denied globally, loopback-only exceptions for 127.0.0.1/localhost/10.0.2.2 — that part is correct) but there is **no certificate-pinning configuration** (`<pin-set>` / `TrustManager`) for the proxy host. The Android Security Hardening book's pinning guidance cannot be applied until the real domain exists.
- **Handbook violated:** Android Security Hardening book (certificate pinning for metered/billing endpoints).
- **Fix shape:** Glenn-decision (choose the real proxy domain/hosting) + code (VM-buildable once the domain exists: add `<pin-set>` with backup pin + rotation plan). Ship-blocker in the sense that no paid tier can launch on `.invalid`; not a code defect today.

---

## Verified compliant (checked, no finding)

- **Spoiler gate (hard SQL barrier):** `SqliteFts5RagEngine.kt:31-38` — `WHERE chunks_fts MATCH ? AND c.end_order <= ?`; `:56-66` last-5-sentences immediate context at/below cursor; `:87-93` FTS sanitization (strip non-ASCII-alphanumeric so user input never breaks MATCH syntax). Matches Spoiler-Safe Literary RAG book §1.1 exactly. No vector index exists, so the book's vector pre-filter layer is N/A (FTS5-only retrieval — noted, not a gap).
- **GGUF LLM generates text, not speech:** `LocalNarrationEngine.kt:23-25` states it in the interface doc; `AndroidTtsSpeaker.kt` is the only `TtsSpeaker`; `audio/AndroidLocalTtsNarrationEngine.kt` renders directed text via Android TTS. WO-005's narration-vs-TTS split is defined in code, closing the brief's open question. `WHISPER` style maps to lower pitch with the comment "Android TTS cannot whisper" — honest, per the Expressive Neural TTS book.
- **Shared GGUF store canonical:** `SharedGgufModels.kt:19-25` — `/storage/emulated/0/Documents/.Sovereign_GGUFs`, folder name exact; SHA-256 verification before first load; index advisory only; grant stored as a plain file under `noBackupFilesDir` holding only a `content://` tree URI (`SharedGgufGrantStore.kt` — atomic temp+rename, strict decode, no private-fallback path). No EncryptedSharedPreferences usage found (nothing to migrate); the stored value is a revocable grant URI, not a credential.
- **Proxy client transport:** TLS-only enforcement in `ProxyClient.kt:70,215-216`; `network_security_config.xml` denies cleartext globally with loopback-only exceptions. Zero keys in APK (CI secret-scan grep covers `sk-`, `xi-api-key`, `AIza`).
- **Godot room / D11 warmup:** `godot_room/project.godot` — Godot 4.7, `gl_compatibility`, 30 FPS cap; `godot_room/scripts/room_controller.gd:31-32,87-94` — thermal FPS cap + particle kill-switch (matches ThermalPolicy). No in-frustum PSO warmup exists — **not a finding**: Godot D11 exempts pure-2D `gl_compatibility` loading screens, and the shipped room is the 2D `cozy_study_2d.tscn`. If a 3D room ever ships, the v1.1 in-frustum warmup becomes required.
- **Install uid privacy:** `network/InstallUid.kt` — ANDROID_ID hashed with SHA-256, truncated to 32 hex chars; raw device id never leaves the device; server keys by its own `sha256(uid)[:16]` (`entitlements.py:8`). Reinstall-stable (same ANDROID_ID → same uid), which is the correct anti-reset property — defeated only by SW-1/SW-2, not by the uid design.
- **NDK / 16 KB:** `app/build.gradle.kts:13` pins NDK `27.2.12479018` (r27c — matches the Gradle book's pin, "r27+ / r28"); `packaging.jniLibs.useLegacyPackaging = false`; `noCompress += "pck"` (Godot `.pck` stored uncompressed — WO-002 invariant). Godot AAR pinned `4.7.2.stable` with the measured 16 KB LOAD alignment comment (`:96-102`). The *code* is right; the *CI gate* proving it is missing (SW-5).
- **RTDN idempotency (the one correct half):** `apply_rtdn` dedups by `message_id` — keep this when SW-1 is fixed.

## Already covered / in-flight (do not duplicate)

- **Full recursive reconciliation (side chat, live during this audit):** covers WO-001–WO-006 code-vs-spec reconciliation, handbook placement verification, and the REA pass. This audit deliberately did not re-audit that scope; findings above are handbook-vs-code gaps, stale claims, and license/SBOM items outside (or only lightly inside) a reconciliation's remit. Where the reconciliation lands first, it may close SW-7 (README re-verification) — check before acting.
- **Auto-copy program (Glenn, StoryWeaver-only):** 8 open draft PRs (#12, #13, #14, #21, #22, #23, #26, #27) — Mihon Apache-2.0 copies (A1 strip decoding merged as #10, D1 tap-zone map merged as #11; A2 mmap/libarchive, A3 ComicInfo.xml, A4 viewer flags, D2 fit modes, D3 TriState filters, D4 SAF onboarding, D5 themes) + Copy-C C1 panel detection (clean-room). Attribution is being kept: `NOTICE` records Mihon A1 + D1 with upstream paths and commit `3ba8b8d8`. **Do not touch PRs #12–#27 from this audit**; SW-4's NOTICE work should extend the same file once the next copies merge, not race them. Note: Copy-A2 (#13, mmap + libarchive lazy archive reading) would *reduce* SW-6's blast radius if it replaces whole-file ZipFile reads — watch it, don't duplicate it.
- **WO-007 (Comic Panel OCR & UX Restraint) + WO-008 (Hostile Audit & Release Gate):** docs exist on main (`docs/work_orders/WO-007…`, `WO-008…`); no OCR/panel code is shipped yet (ebook book Packs 6–8, 10 remain "next import work" per the README). WO-008's hostile audit has not been executed — it is the natural vehicle for re-testing SW-1/SW-6 after fixes.
- **REA pass 1 (Mihon, KOReader, Librera):** in progress per the brief; this audit did not repeat REA work.
- **Merged during the audit window:** PRs #7, #9, #10, #11, #15–#20, #24, #25, #28 — the brief's "in-flight" list is now mostly main. Any follow-up should re-baseline on `898330c`, not `8eab380`.

## Counts summary

- **BLOCKER: 1** (SW-1 — unauthenticated RTDN / self-asserted uid; the proxy is not a billing boundary today)
- **MAJOR: 5** (SW-2 in-memory entitlements; SW-3 n_threads=4; SW-4 no SBOM / incomplete NOTICE; SW-5 QA D15 + CI has no tests/APK build; SW-6 unbounded import)
- **MINOR: 5** (SW-7 stale README; SW-8 missing OSS + backup books, no backup/restore; SW-9 unbounded proxy cache, no FinOps caps; SW-10 catalog rigor; SW-11 no pinning, placeholder proxy URL)
- **Total: 11 findings.** Verified-compliant areas: spoiler gate, GGUF text-not-speech split, canonical GGUF store, proxy TLS/client hygiene, Godot D11 warmup exemption, InstallUid privacy, NDK/16 KB code pins.
- **Nothing blocked this audit.** No execution-risk flag tripped (API reads only; no git/build commands in the local clone; one transient subprocess-drain rejection on a retried exec was a runner hiccup, not a flag — the command was re-run cleanly and its results are cited above).
