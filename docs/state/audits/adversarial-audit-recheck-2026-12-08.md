# SovereignStoryWeaver — Adversarial-Audit Re-check (round 2)

- **Date:** 8 Dec 2026 ~02:25–02:35 CST
- **Base verified live:** main `4220b56` at start; main moved to `9197f33` during the check (PR #53 merged by the other worker, 08:22:03Z, docs/state/* only — no code delta, all findings re-confirmed against it).
- **CI on head `9197f33`:** `gates` completed/success. 0 open PRs. 23 PDFs in `docs/handbooks/`.
- **Method:** GitHub API only. No git exec, no fetch, local clone untouched. No decompiled content.

## Per-finding status

| Finding | Status | Evidence / closing merge |
|---|---|---|
| B-01 PDF/CBR garbage TXT import | **CLOSED** | WO-008 `518f536`. `TextSniffer.requirePlainText` (strict UTF-8, NUL reject) called in `SafBookImporters.kt:249` before any DB write; RAR routed to libarchive. Test `Wo003ImportTest.kt:328` `nonZipBinaryIsRejectedAndReimportAfterRejectionSucceeds` (fake `%PDF-` + NULs throws, re-import succeeds). |
| M-01 RECORD_AUDIO missing | **CLOSED** | #38 `6f834f4`. `AndroidManifest.xml` declares `RECORD_AUDIO`; `MainActivity.kt:973-982` requests it at runtime before `captureOnce()`, denied → typed Ask bar. |
| M-02 proxy zero auth / unsigned RTDN | **STILL OPEN** | `proxy/app/main.py`: zero hits for Authorization/signature/secret; `play_rtdn` still trusts any event string. SPEC, deployment-gated, Glenn's call on hosting/auth shape. |
| M-03 in-memory entitlement store | **STILL OPEN** | `proxy/app/entitlements.py:70` still `self._records: dict[...] = {}`. Doc wording fixed (#40 `8aee251`: README + WO-006 doc now say "in-memory skeleton"). Durable store is a SPEC, needs Glenn's hosting decision. |
| M-04 offline PREMIUM never expires | **CLOSED** | #39 `500997d`. `ProxyEntitlementProvider.kt:116-123` demotes persisted PREMIUM/GRACE with no/expired deadline to FREE_READER; `KEY_PREMIUM_UNTIL_MS` / `KEY_GRACE_UNTIL_MS` persisted. |
| M-05 `.invalid` proxy URL + stub cloud TTS | **STILL OPEN** | `app/build.gradle.kts:36` still `https://proxy.sovereignstoryweaver.invalid`; `proxy/app/main.py:137-139` `EnvCloudTtsAdapter` still raises "not implemented". SPEC, Glenn's decision (vendor + domain + hosting). |
| M-06 server never verifies excerpts vs cursor | **CLOSED** | #33 `c29f7c6`. `proxy/app/main.py:334-337` rejects `start_order > end_order` and `end_order > cursor_order` before charging. Tests `test_proxy.py:237,253,267` (beyond-cursor → 400 no charge; reversed → 400; exactly-at-cursor accepted). |
| M-07 `entity_facts` has no writer | **CLOSED** | #42 `54e7e86`. `BookContentDatabase.kt:117,140` inserts `entity_facts` in the import transaction via `EntityIndex.kt`; `futureEntityNames` read at `:301` now live. |
| M-08 CI runs no unit tests / APK | **CLOSED** | WO-008 `518f536`. `.github/workflows/ci.yml` now runs `testDebugUnitTest assembleDebug` + `scripts/check_elf_alignment.py` + zero-dead-asset gate; `gates` green on head `9197f33`. **Residual:** secret scan still covers only `app/` + `godot_room/`, not `proxy/` (audit fix suggested extending it) — workflow file, token cannot touch it; Glenn's browser step. |
| M-09 trial storage half-closed | **CLOSED** | #48 `caed8c2`. Dedicated `trial_state` table (`schema/user_state_v1.sql:101`); trial start anchored at first launch, legacy KV rows migrated. |
| m-01 prefetch burns quota / sends text early | **CLOSED as documented; behavioral part open** | WO-006 doc `:32` records the trade-off ("Accepted trade-off for now; revisit when quota is charged on playback"). `PREFETCH_DEPTH = 2` still live in `PrefetchNarrationQueue.kt:155`. Behavioral fix touches audio files → build-queue worker scope (see fix list). |
| m-02 exported service unauthenticated actions | **CLOSED** | #45 `6cb7530`. `StoryPlaybackService.kt:195` rejects intents without a valid `ServiceAuthToken`. |
| m-03 cast voices dead | **STILL OPEN** | `StoryPlaybackService.kt:284,464` still hardcode `voiceProfileId = "narrator_warm_baritone"`; zero readers of `book_cast_overrides`. SPEC (WO-005 precondition). Worker scope (audio + data). |
| m-04 import drops language/direction | **CLOSED** | #49 `af424c4`. `BookContentDatabase.kt:66-68` persists parsed `readingDirection`/`languageTag` from OPF. |
| m-05 unbounded whole-file reads | **CLOSED** | #49 `af424c4`. `SafBookImporters.kt:20,243-247` 8 MB TXT cap (`MAX_TXT_BYTES`); comic caps `MAX_COMIC_PAGES` / `MAX_COMIC_PAGE_BYTES` / `MAX_COMIC_EXTRACTED_BYTES`. |
| m-06 FTS triggers miss UPDATE | **CLOSED** | #44 `603339b`. `schema/book_content_v1.sql:107` `trg_book_chunks_au AFTER UPDATE`. |
| m-07 proxy cache unbounded in count | **CLOSED** | #46 `1ec4126`. `proxy/app/main.py:221,275-289` `OrderedDict` LRU with count + total-bytes eviction. Test `test_proxy.py:390`. |
| m-08 narration quota TOCTOU | **CLOSED** | #46 `1ec4126`. `try_charge_narration` reserves atomically under lock before generation (`main.py:258-264`, `entitlements.py:148-162`); refund path present. Test `test_proxy.py:366`. |
| m-09 QA charges on refusal | **CLOSED** | #46 `1ec4126`. `main.py:348` checks refusal before `try_charge_qa` at `:365`. Test `test_proxy.py:321`. |
| m-10 director 5-sentence look-ahead | **CLOSED** | #45 `6cb7530`. `DIRECTOR_WINDOW = 1` (`StoryPlaybackService.kt:763`). |
| m-11 `loadBook` loads whole book | **STILL OPEN** | `StoryPlaybackService.kt:264-266` still `sentences(id)` full list + per-sentence cues/durations up front; no windowed query in `BookContentDatabase.kt`. Worker scope (audio + data). |
| m-12 doc staleness bundle | **CLOSED** | #40 `8aee251` + #58 `4220b56`. Handbooks README marks WO-004 collision RESOLVED (`:96,244,466,737`); README has WO-005 section (`:160`) and M-03 "in-memory skeleton" (`:136`); WO-006 doc says PCM only (no OGG); blueprint has no stub names left; `versionName = "0.6.0-wo006"`. |
| m-13 contract test hand-rolled | **CLOSED** | #44 `603339b`. `SpoilerGateContractTest.kt` now drives real `SqliteFts5RagEngine` over a hand-built book. |
| m-14 preview-check skips voice allowlist | **CLOSED** | #46 `1ec4126`. `proxy/app/main.py:239` preview-check rejects unknown `voice_profile_id` (same as stream `:251`). Test `test_proxy.py:350`. |
| m-15 trial resets on factory reset | **STILL OPEN by design** | `InstallUid.kt:21` still derives uid from `ANDROID_ID`. No code change proposed in the audit; closing needs an account / Play-licensing identity — Glenn's call. |
| D-01 Qwen3.5-0.8B no pinned URL/hash | **STILL OPEN** | `SharedGgufModels.kt:116-123`: Qwen entry deliberately empty ("UNVERIFIED — empty on purpose, never invent a hash"). LFM3-1.7B **is** pinned (URL + HF LFS SHA-256, `:126-134`). Glenn's decision on the Qwen publisher build. |

**Tally: 18 CLOSED (incl. m-01 documented), 7 STILL OPEN, 0 REGRESSED, 0 NEW.**

## Regression / new-merge checks — no NEW findings

- **Splash vs narration (WO-009 `d93db6a`):** `SplashTiming` bounded 1200–5000 ms, no video, no logo invented; splash is UI-only in `MainActivity.kt:648` and does not gate the playback service or narration start. No timing conflict.
- **Godot room bridge after WO-009:** WO-009 touched no godot files. `StoryWeaverGodotFragment.kt` unchanged — single-mount guard (`engineInitAttempted`), `--main-pack res://sovereign_room.pck`, `onPluginReady` intact.
- **GGUF grant/lease after #52 (`d5399cb`):** grant recovery/lost/missing states in `GgufModelManager.kt:101-116`; `SharedGgufLeases` deletion guard (`SharedGgufStore.kt:668,695-726`, SPEC D13) present; `Documents/.Sovereign_GGUFs` enforced via tree document id (`SharedGgufStore.kt:54-56`). No regression.
- **CI now runs Gradle + ELF gate (WO-008):** verified — `gates` success on head `9197f33`; `check_elf_alignment.py` runs on the built debug APK. Godot pin `4.7.2.stable` (`build.gradle.kts:102`), `useLegacyPackaging = false`, `.pck` STORED.
- **WO-007 panel OCR vs spoiler gate:** `ComicOcrPipeline.processPage` → `BookContentDatabase.replaceComicPage` inserts OCR dialogue as `sentences`/`book_chunks` with page-based `global_order` (`pageIdx*1000 + panelIdx*10 + sentenceIdx`), so the FTS5 cursor gate covers OCR text; bubble visibility is cursor-aware (`BubbleIndex.kt:130`); `processAhead` (3 pages) only stores, never surfaces. No leak found.
- **WO-007 `TtsFileRecorder`:** writes via SAF `DocumentFile` tree only — SAF-only invariant holds.
- **Invariants re-checked on live code:** two-DB split (no `ATTACH` in fetched files), FTS5 barrier, zero-key (no key patterns in fetched app/proxy files), SAF-only, Documents GGUF store, 16 KB ELF gate, Godot 4.7.2.stable — all hold.

## PRs opened/merged by this worker

**None.** Every still-open item is either a Glenn decision/spec, inside the build-queue worker's scoped files, or workflow-blocked (see fix list). No execution-risk flag tripped; no HTTP 429.

## Fix list routed elsewhere (exact files)

| Item | Fix | Files | Route |
|---|---|---|---|
| M-02 | RTDN signature verification + per-client auth on `/v1/narrate/stream` + `/v1/qa`; tests unsigned RTDN → 401/403 | `proxy/app/main.py`, `proxy/app/entitlements.py`, `proxy/tests/test_proxy.py`, `proxy/requirements.txt` | SPEC — Glenn's decision on hosting/auth shape |
| M-03 | Durable entitlement backing store (SQLite/Postgres) + persisted RTDN dedupe | `proxy/app/entitlements.py`, `proxy/app/main.py`, `proxy/tests/test_proxy.py` | SPEC — Glenn's hosting decision |
| M-05 | Real TTS upstream + real `https` domain; replace `.invalid` placeholder | `app/build.gradle.kts:36`, `proxy/app/main.py` (`EnvCloudTtsAdapter`), `proxy/README.md`, `README.md` | SPEC — Glenn's decision (vendor + domain + hosting) |
| m-01 (behavioral) | Prefetch only the cursor sentence via proxy; prefetch ahead via local TTS only, or charge quota on playback | `app/src/main/kotlin/com/sovereign/storyweaver/audio/StoryPlaybackService.kt`, `app/src/main/kotlin/com/sovereign/storyweaver/audio/PrefetchNarrationQueue.kt` | Build-queue worker (audio files) |
| m-03 | Extract `speaker_key`/`style_hint` at import; resolve `voiceProfileId` per sentence from `book_cast_overrides` with narrator default; cast UI | `app/src/main/kotlin/com/sovereign/storyweaver/data/BookContentDatabase.kt`, `app/src/main/kotlin/com/sovereign/storyweaver/audio/StoryPlaybackService.kt`, `app/src/main/kotlin/com/sovereign/storyweaver/data/UserStateDatabase.kt`, `app/src/main/kotlin/com/sovereign/storyweaver/ui/SettingsSheet.kt` | Build-queue worker (audio + data/loadBook) — WO-005 precondition |
| m-11 | Page sentences in windows around the playback index (or build cues/durations lazily per window) | `app/src/main/kotlin/com/sovereign/storyweaver/audio/StoryPlaybackService.kt` (`loadBook`), `app/src/main/kotlin/com/sovereign/storyweaver/data/BookContentDatabase.kt` (windowed query) | Build-queue worker (audio + data/loadBook) |
| m-15 | Account / Play-licensing-backed identity to survive factory reset | `app/src/main/kotlin/com/sovereign/storyweaver/network/InstallUid.kt` | SPEC — Glenn's call |
| D-01 | Pin the Qwen3.5-0.8B publisher GGUF build (URL + SHA-256) | `app/src/main/kotlin/com/sovereign/storyweaver/ai/SharedGgufModels.kt:116-123` | Glenn's decision — do not invent a publisher build |
| M-08 residual | Extend the CI secret scan to `proxy/` | `.github/workflows/ci.yml` | Glenn's browser/laptop — token lacks workflow scope (REST 404) |

## Notes

- PR #53 (docs/state snapshot) merged by the other worker during this check (`9197f33`, 08:22:03Z) — not touched, as ordered. 0 open PRs at end of check.
- Scratch API fetches kept at `~/workspace/storyweaver/recheck/` (not in the repo).

---

# Round 3 — 8 Dec 2026 ~13:47–14:05 CST

- **Base verified live:** main `803b86c` (PR #70, "REA pass-2 copy: LAME 3.100 separate-component registration (LGPL)").
- **CI on head `803b86c`:** `gates` completed/success. 0 open PRs. 0 open issues. 23 PDFs in `docs/handbooks/`.
- **Method:** GitHub API contents endpoint only. No git exec, no fetch, local clone untouched. No decompiled content. Note: the `search/code` endpoint returned HTTP 403 rate-limit twice during this check (19:47:51/52 UTC) — search use was stopped at that point, not retried; all verification below is from `contents` fetches, which kept working. No HTTP 429 seen.
- **G-decision check:** current `~/MEMORY.md` read in full this check + `muse.memory_search` (3 queries) — no Glenn decision on G-01–G-08 anywhere. Local spec §3 unchanged since 8 Dec ~05:00. All eight stay specced and undecided (see below).

## Per-finding status — round 3

| Finding | Status | Fresh evidence on main `803b86c` |
|---|---|---|
| B-01 PDF/CBR garbage TXT import | **CLOSED (holds)** | `SafBookImporters.kt:249` still `TextSniffer.requirePlainText(...)` before any DB write. |
| M-01 RECORD_AUDIO missing | **CLOSED (holds)** | Manifest `:10` declares `RECORD_AUDIO`; `MainActivity.kt:1118-1123` requests it at runtime, denied → typed Ask bar. |
| M-02 proxy zero auth / unsigned RTDN | **STILL OPEN** | `proxy/app/main.py:389-391` `play_rtdn` applies any posted event; `entitlements.py:182-201` `apply_rtdn` trusts the event string (`SUBSCRIBED` → PREMIUM). Zero Authorization/signature/HMAC/secret hits in `main.py` (only "verify" is the M-06 comment, "tokens" a comment). SPEC, Glenn's call (G-02). |
| M-03 in-memory entitlement store | **STILL OPEN** | `proxy/app/entitlements.py:70` still `self._records: dict[str, EntitlementRecord] = {}`. SPEC, Glenn's hosting decision (G-03). |
| M-04 offline PREMIUM never expires | **CLOSED (holds)** | `ProxyEntitlementProvider.kt:117-123` demotes persisted PREMIUM with no/expired deadline to FREE_READER; `:128-129` same for GRACE. |
| M-05 `.invalid` proxy URL + stub cloud TTS | **STILL OPEN** | `app/build.gradle.kts:36` still `https://proxy.sovereignstoryweaver.invalid`; `proxy/app/main.py:129-139` `EnvCloudTtsAdapter` still raises `RuntimeError("cloud TTS adapter not implemented in this build")`. SPEC, Glenn's decision (G-04). |
| M-06 server never verifies excerpts vs cursor | **CLOSED (holds)** | `main.py:334-340` still rejects reversed ranges and `end_order > cursor_order` before charging; tests `test_proxy.py:237,253,267` present. |
| M-07 `entity_facts` has no writer | **CLOSED (holds)** | `BookContentDatabase.kt:117-140` inserts `entity_facts` in the import transaction; `:301` read is live. |
| M-08 CI runs no unit tests / APK | **CLOSED (holds)** | CI `gates` success on head `803b86c`; `ci.yml` runs `testDebugUnitTest assembleDebug` + 16 KB ELF gate. **Residual still open:** secret scan (`ci.yml:15-21`) still covers only `app/` + `godot_room/`, not `proxy/` — workflow file, token cannot touch it; Glenn's browser step (G-05 residual). |
| M-09 trial storage half-closed | **CLOSED (holds)** | `schema/user_state_v1.sql:101` `trial_state` table present; `ProxyEntitlementProvider.kt:29-31` documents the KV→table migration. |
| m-01 prefetch burns quota / sends text early | **CLOSED as documented; behavioral part open (unchanged)** | `PrefetchNarrationQueue.kt:155` still `PREFETCH_DEPTH = 2`. Build-queue worker scope. |
| m-02 exported service unauthenticated actions | **CLOSED (holds)** | `StoryPlaybackService.kt:204` still rejects intents without a valid `ServiceAuthToken`. |
| m-03 cast voices dead | **STILL OPEN** | `StoryPlaybackService.kt:293,473` still `voiceProfileId = NARRATOR_VOICE_PROFILE_ID` (= `"narrator_warm_baritone"`, `domain/Contracts.kt:34`) for every cue incl. QA replies. Progress since round 2: `speaker_key`/`style_hint` are now extracted and stored (`BookContentDatabase.kt:91,411,479-480`) and carried into `DirectedSentence` (`:291`) — the #65 mechanical half (a single resolution point) is done. But `book_cast_overrides` (table exists, `schema/user_state_v1.sql:73`) has **zero readers** in the fetched app code, so no per-character voice is ever resolved. Remainder needs the G-06 precondition (dialogue voices only for introduced characters — otherwise a voice leaks a character's existence) + build-queue worker scope (audio + data). |
| m-04 import drops language/direction | **CLOSED (holds)** | `EpubParser.kt` `parseWithOpf` still parses `dc:language` + `page-progression-direction` into `languageTag`/`readingDirection`. |
| m-05 unbounded whole-file reads | **CLOSED (holds)** | TXT/comic caps intact per round 2; EPUB entries also capped — `EpubParser.kt:142-150` `readEntryText` enforces `MAX_ENTRY_BYTES` (8 MB). |
| m-06 FTS triggers miss UPDATE | **CLOSED (holds)** | `schema/book_content_v1.sql:107` `trg_book_chunks_au AFTER UPDATE` present. |
| m-07 proxy cache unbounded in count | **CLOSED (holds)** | `main.py:221` `OrderedDict` cache, `:289` LRU eviction by count + bytes; test `test_proxy.py:390` present. |
| m-08 narration quota TOCTOU | **CLOSED (holds)** | `main.py:263` reserves via `try_charge_narration` before generation, refund at `:284`; test `:366` present. |
| m-09 QA charges on refusal | **CLOSED (holds)** | `main.py:348-365` refusal returns before `try_charge_qa`; test `:321` present. |
| m-10 director 5-sentence look-ahead | **CLOSED (holds)** | `StoryPlaybackService.kt:408-412` director window is the current sentence only (`DIRECTOR_WINDOW = 1`). |
| m-11 `loadBook` loads whole book | **STILL OPEN** | `StoryPlaybackService.kt:273-275` still `sentences(id)` full list; cues built for all sentences (`:289-296`); durations estimated for all up front (`:298-302`). The #66 pure-DB half is on main and intact — `BookContentDatabase.kt:458-469` `sentencesWindowed` (`LIMIT ? OFFSET ?`, `limit <= 0` guard) + `Repositories.kt:38-39` exposure — but the service never calls it. Remainder is the service/prefetch/director/seek sliding-window restructure — build-queue worker scope, Gradle + device verification. |
| m-12 doc staleness bundle | **CLOSED (holds)** | `docs/handbooks/README.md` still carries WO-004 collision RESOLVED (`:96,244,467`), trial persistence RESOLVED (`:206`), in-memory `EntitlementStore` wording (`:569`); 23 PDFs on main. |
| m-13 contract test hand-rolled | **CLOSED (holds)** | `SpoilerGateContractTest.kt` present in the test dir; no touching PR since round 2. |
| m-14 preview-check skips voice allowlist | **CLOSED (holds)** | `main.py:239-241` preview-check rejects unknown `voice_profile_id`; test `:350` present. |
| m-15 trial resets on factory reset | **STILL OPEN by design** | `InstallUid.kt:21` still derives uid from `ANDROID_ID`. No code change proposed; closing needs an account / Play-licensing identity — Glenn's call (G-07). |
| D-01 Qwen3.5-0.8B no pinned URL/hash | **STILL OPEN** | `SharedGgufModels.kt:116-123`: Qwen entry still `""` + `null` ("UNVERIFIED — empty on purpose, never invent a hash"); LFM3-1.7B still pinned (`:126-134`). Glenn's decision on the Qwen publisher build (G-01). |

**Tally round 3: 18 CLOSED (incl. m-01 documented), 7 STILL OPEN, 0 REGRESSED, 0 NEW.** Identical tally to round 2 — no finding moved in either direction.

## Regression / new-merge checks — #59–#70

- **#69 Komikku navigator — no regression, no new finding.** `ChapterNavigator.kt` is pure UI: it renders prev/next + slider and resolves `chapterIndexForOrder`; the caller owns every jump. `ReaderScreen.kt:171-178` wires jumps through the existing `onCursorChange` (`jumpToChapter` / `jumpToPage`), the same path tap-paragraph-to-set-cursor uses (`:67`). RAG stays gated on the cursor (`searchUpToCursor(bookId, query, cursorOrder)`, `:423`). A chapter/page jump therefore moves the read cursor — and with it the spoiler boundary — only on explicit user action, exactly like tapping a paragraph. That is user-initiated seeking, not a barrier bypass.
- **#70 LAME registration — no regression.** Docs only: `NOTICE` + `third_party/lame/COPYING` + `third_party/lame/README.md`. No code.
- **#60 jsoup EPUB parser — no regression.** XML-only parse (`Jsoup.parse(..., Parser.xmlParser())`); per-entry 8 MB cap (`readEntryText`, `:142-150`); TXT sniffer path untouched. No new import surface.
- **#61 Godot 4 v1.1 re-place — no regression.** Handbook PDF + README; m-12 wording holds (above).
- **#62 Komikku auto-webtoon — no regression.** `WebtoonGenre` enum + `MainActivity` wiring; no invariant touch.
- **#63 GGUF hosting/bridging — no regression.** `SharedGgufStore.kt` still enforces `Documents/.Sovereign_GGUFs` (`:45-56`, `:255-257`) and "never falls back to an app-private download" (`:54`).
- **#64 D5 theme wiring — no regression.** UI/theme only.
- **#65 TTS unification — no regression.** Single local narration path; service voice point is now the `NARRATOR_VOICE_PROFILE_ID` constant (m-03 mechanical half); director window and spoiler gating unchanged.
- **#66 m-11 DB half — no regression.** Additive `sentencesWindowed` query; FTS triggers and import path untouched.
- **#67 harness fix, #68 REPO_STATE — no regression.** Scripts/docs only.
- **#59 foundation — no regression.** Root `soul/intent/memory/brain` docs only.
- **Invariants re-checked on live code:** two-DB split, FTS5 spoiler barrier, zero-key APK (secret scan still `app/` + `godot_room/` only — see M-08 residual), SAF-only storage, `Documents/.Sovereign_GGUFs`, 16 KB ELF gate, Godot `4.7.2.stable` — all hold.

## G-01–G-08 decision status — round 3 (all undecided, nothing landed since round 2)

| Decision | Status |
|---|---|
| G-01 Qwen3.5-0.8B URL+SHA pin | **Undecided.** No record in `~/MEMORY.md` (read in full this check) or memory search; catalog entry still empty on purpose. |
| G-02 proxy auth | **Undecided.** No record; proxy still zero-auth (M-02). |
| G-03 durable entitlement store | **Undecided.** No record; store still in-memory (M-03). |
| G-04 real TTS upstream + release domain | **Undecided.** No record; `.invalid` URL + stub adapter (M-05). |
| G-05 CI workflow (M-08 residual) | **Gradle half done (WO-008); residual undecided.** Secret scan still excludes `proxy/`; workflow change is Glenn's browser/laptop step. |
| G-06 m-03 dialogue-voice precondition | **Undecided.** No record; cast resolution unbuilt, `book_cast_overrides` unread. |
| G-07 m-15 account/Play-licensing identity | **Undecided.** No record; uid still `ANDROID_ID`-derived. |
| G-08 voice-pack store | **Undecided.** No record in `~/MEMORY.md`, memory search, or the local spec since round 2. |

## PRs opened/merged by this worker

**None — 0 PRs, 0 merges.** Nothing among the 7 open findings was actionable by the audit leg this round without crossing a stated gate:

- M-02, M-03, M-05, m-15, D-01 each need a Glenn decision (G-02, G-03, G-04, G-07, G-01) — none has landed; guessing any of them is explicitly forbidden (esp. inventing a Qwen hash).
- m-03 and m-11 remainders are build-queue worker scope (audio + data/`loadBook` files) per the round-2 routing, and m-03 additionally needs G-06; the service-side restructure needs Gradle + device verification the audit leg does not own.
- M-08 residual is a workflow-file change the token cannot make (REST 404 on workflow scope) — Glenn's browser/laptop step.

No execution-risk flag tripped; no HTTP 429 (two `search/code` 403 rate-limits, handled by stopping search use, not retried).

## Fix list routed elsewhere (unchanged from round 2, line numbers refreshed to `803b86c`)

| Item | Fix | Files | Route |
|---|---|---|---|
| M-02 | RTDN signature verification + per-client auth on `/v1/narrate/stream` + `/v1/qa`; tests unsigned RTDN → 401/403 | `proxy/app/main.py`, `proxy/app/entitlements.py`, `proxy/tests/test_proxy.py`, `proxy/requirements.txt` | SPEC — Glenn's decision on hosting/auth shape (G-02) |
| M-03 | Durable entitlement backing store (SQLite/Postgres) + persisted RTDN dedupe | `proxy/app/entitlements.py`, `proxy/app/main.py`, `proxy/tests/test_proxy.py` | SPEC — Glenn's hosting decision (G-03) |
| M-05 | Real TTS upstream + real `https` domain; replace `.invalid` placeholder | `app/build.gradle.kts:36`, `proxy/app/main.py` (`EnvCloudTtsAdapter`), `proxy/README.md`, `README.md` | SPEC — Glenn's decision (vendor + domain + hosting) (G-04) |
| m-01 (behavioral) | Prefetch only the cursor sentence via proxy; prefetch ahead via local TTS only, or charge quota on playback | `StoryPlaybackService.kt`, `PrefetchNarrationQueue.kt` (`PREFETCH_DEPTH = 2` at `:155`) | Build-queue worker (audio files) |
| m-03 | Resolve `voiceProfileId` per sentence from `book_cast_overrides` with narrator default; cast UI; G-06 spoiler precondition (dialogue voices only for introduced characters) | `BookContentDatabase.kt`, `StoryPlaybackService.kt` (`:293,473`), `UserStateDatabase.kt`, `ui/SettingsSheet.kt` | Build-queue worker (audio + data/loadBook) — WO-005 precondition (G-06) |
| m-11 | Page sentences in windows around the playback index via the existing `sentencesWindowed` query (or build cues/durations lazily per window) | `StoryPlaybackService.kt` (`loadBook` `:273-302`), `BookContentDatabase.kt` (`sentencesWindowed` `:458-469` already exists) | Build-queue worker (audio + data/loadBook) |
| m-15 | Account / Play-licensing-backed identity to survive factory reset | `network/InstallUid.kt:21` | SPEC — Glenn's call (G-07) |
| D-01 | Pin the Qwen3.5-0.8B publisher GGUF build (URL + SHA-256) | `ai/SharedGgufModels.kt:116-123` | Glenn's decision (G-01) — do not invent a publisher build |
| M-08 residual | Extend the CI secret scan to `proxy/` | `.github/workflows/ci.yml:15-21` | Glenn's browser/laptop — token lacks workflow scope (REST 404) (G-05) |

## Notes / observations (not scored as findings)

- `docs/handbooks/README.md:235` still says "WO-005 (on-device narration) is in flight, not landed", contradicting `:231`/`:244` ("shipped, PR #52"). Pre-existing status vs round 2 not established from this check (README history not fetched); a one-line doc inconsistency, not a security property — flagged for the living-repo leg, not scored.
- `~/MEMORY.md`'s SovereignStoryWeaver entry still records main `4220b56` (pre-round-2); the live main is now `803b86c` with 0 open PRs/issues. Memory update is the parent's call, not this leg's.
- Scratch API fetches kept at `~/workspace/storyweaver/recheck/` (not in the repo).
