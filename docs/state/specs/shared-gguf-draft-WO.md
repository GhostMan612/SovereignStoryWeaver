# SovereignStoryWeaver — Shared GGUF Store (WO-004 DRAFT, not yet in repo)

Status: READY TO BUILD 6 Dec 2026, 21:20 CST — path decided (root,
§2) and purpose decided (on-device narration, §4 Q2). WO-003 is already
drafted separately (EPUB/CBZ import + 3-bus audio mixer shell,
~/workspace/storyweaver/WO-003-draft.md, 21:17 CST) — this is WO-004.
Do not renumber WO-003.

## 0. What Glenn said

> "It will need to [be] updated to understand that we're putting GGUFs into a
> shared folder at 'C:/. Sovereign_GGGUFs'"

Then, after Phoenix flagged the `C:/` / three-Gs / space problems and offered
Android-spec vs Windows-only vs Both, Glenn first tapped **Both**, that turn
was interrupted/cancelled, and he then said (21:12 CST, this chat):

> "Android per the spec - /storage/emulated/0/.Sovereign_GGUFs"

Taken as: **Android only** (the Both tap is superseded — no Windows `C:\`
folder work), folder `.Sovereign_GGUFs` at the internal-storage root,
absolute path **`/storage/emulated/0/.Sovereign_GGUFs`**.

## 1. Checked facts (verified 6 Dec 2026)

- **StoryWeaver has zero GGUF code today.** GitHub code search for
  `GGUF` / `llama` / `model` in GhostMan612/SovereignStoryWeaver returns 0 hits.
  Main is `04daf9f` (Phase 0 + WO-001 + WO-002 Godot room, checked 21:00 CST).
- **The blueprint has no on-device LLM.** `docs/ARCHITECTURE_BLUEPRINT.md` §2
  routes Narration and Director through the FastAPI proxy, and spoiler-safe Q&A
  through `SqliteFts5RagEngine`. There is no local-model interface to retarget —
  this is a new capability, not a retarget like HuntingDog/LexiForge/MemoirForge.
- **The cross-repo shared store already exists as a spec:**
  `~/workspace/shared-gguf-store/SPEC.md` (v1, Glenn-approved 6 Dec 2026).
  Folder name decided: **`.Sovereign_GGUFs`** (exact, case-sensitive, dot-prefixed,
  two Gs). Location D2: inside a user-picked parent via SAF, canonical parent
  **Documents**, fallback Download. Access D3: SAF only — no
  `MANAGE_EXTERNAL_STORAGE`, no `android/data/<package>` sharing.
  Trust D4: SHA-256 before first load. Loader D5: llama.cpp via fd
  (`/proc/self/fd/<n>`). Index D7: `models.json` in the folder.
  Scope in the spec: HuntingDog, LexiForge, IndiOSINT, Recovery-for-All,
  MemoirForge. StoryWeaver is NOT in scope yet — this WO would add it as #6.
- **Reference implementation:** HuntingDog
  `app/src/main/java/com/huntingdog/core/ai/SharedGgufStore.kt` (+
  `SharedGgufModels.kt` — `SHARED_GGUF_FOLDER_NAME = ".Sovereign_GGUFs"`,
  `GgufHeaderParser.kt`, `SharedGgufIndex.kt`, `SharedGgufGrantStore.kt`,
  `SharedGgufLoader.kt`, `SharedGgufMigration.kt`) and MemoirForge's port.
  StoryWeaver would port the same seven files to
  `com.sovereign.storyweaver.ai`, not reinvent them.

## 2. Path — DECIDED: root

- **Decided path:** `/storage/emulated/0/.Sovereign_GGUFs` — folder at the
  **internal-storage root**. Confirmed by Glenn's tap 21:14 CST.
- **SPEC v1 D2 + every shipped implementation:** `.Sovereign_GGUFs` inside
  **Documents** — i.e. `/storage/emulated/0/Documents/.Sovereign_GGUFs`.
  Verified in code: HuntingDog `SharedGgufStore.kt` ("Canonical parent is
  Documents"), MemoirForge `SharedGgufStore.kt:59`
  ("Documents/.Sovereign_GGUFs").

Consequence, recorded not hidden: root and Documents are two different
folders. If StoryWeaver adopts root while HuntingDog/LexiForge/MemoirForge
keep using Documents, StoryWeaver will NOT see their models. Glenn pasted
the same root path into the Recovery-for-All chat at 21:13 CST, which
suggests root is his canonical location across apps — i.e. SPEC D2's
Documents parent is likely wrong for all apps and needs correcting in the
spec (and in the other apps' onboarding copy), not just here. That correction
is a separate decision for the main chat; this WO records StoryWeaver at
root and flags the cross-repo mismatch.

SAF note: the app never hard-codes an absolute path — it stores the SAF tree
URI the user picks and adopts/creates `.Sovereign_GGUFs` inside it. So the
"path" here really means **which parent the onboarding tells the user to
pick**: internal-storage root (`/storage/emulated/0`). Onboarding copy,
Settings display, and device-test fixture all follow from that.

## 3. Proposed work (path + purpose confirmed — ready to build)

Android adoption, per SPEC v1 — port SPEC §13 acceptance criteria to
StoryWeaver, mirroring HuntingDog's file set under
`app/src/main/kotlin/com/sovereign/storyweaver/ai/`:

- `SharedGgufModels.kt` — `SHARED_GGUF_FOLDER_NAME`, `ModelInfo`, catalog
  (Qwen3.5-0.8B / LFM3-1.7B; never 3B+ on the 4 GB Moto G).
- `SharedGgufStore.kt` — SAF onboarding (pick **internal-storage root** →
  create/adopt `.Sovereign_GGUFs` at `/storage/emulated/0/.Sovereign_GGUFs`),
  persist grant, scanner. Onboarding copy must say root, NOT Documents —
  that is the decided path (§2).
- `GgufHeaderParser.kt`, `SharedGgufIndex.kt` (`models.json`, atomic write),
  `SharedGgufGrantStore.kt`, `SharedGgufLoader.kt` (fd → llama.cpp),
  `SharedGgufMigration.kt` — no legacy dir in StoryWeaver, so migration is a
  no-op stub (record that, don't fake one).
- Suggester — device-fit rules from SPEC §6 (Moto G: 0.8B or 1.7B only).
- Settings → Models screen: folder, scanned models + verified state,
  suggestion, download, Change folder, Rescan.
- Purpose — **on-device narration** (decided 21:20 CST): wire the loaded
  local model behind `NarrationEngine` in
  `com.sovereign.storyweaver.domain.Contracts` (currently
  `FakeSineNarrationEngine` / `AndroidTtsFallback` MVP, proxy neural TTS in
  production). **Honest boundary, do not blur it in the build:** a GGUF LLM
  generates *text*, not speech — it cannot by itself narrate aloud. The WO
  must state exactly what the local model does in the narration path
  (e.g. expressive phrasing/direction for the TTS voice, offline fallback
  narration) and what still speaks (Android TTS fallback or a local TTS
  voice), or the builder will try to make llama.cpp speak. Blueprint §2
  gains a row for the local narration engine.
- Tests: unit (header parse, fit math, index merge); device (fd load,
  grant loss). Moto G fd-load leg is a laptop/phone step, specced not claimed.
- Docs: `docs/ARCHITECTURE_BLUEPRINT.md` §1 gains an invariant (shared store,
  SHA-256 before load, never copy into app-private storage); README gains a
  Models section; SPEC.md §12 gains a StoryWeaver row.
- Draft PR, CI green + MERGEABLE/CLEAN, squash-merge under the standing mandate.

Windows side: NONE — Glenn's 21:12 message supersedes the Both tap; no
`C:\` folder work in this WO.

## 4. Open questions (Glenn's, not to be decided in a PR)

1. ~~Root vs Documents~~ — DECIDED 21:14 CST: root,
   `/storage/emulated/0/.Sovereign_GGUFs`. Cross-repo follow-up (not this
   WO): SPEC D2's Documents parent likely needs correcting for all apps —
   Glenn pasted the same root path into Recovery-for-All at 21:13 CST.
2. ~~What is the on-device GGUF *for*?~~ — DECIDED 21:20 CST: **on-device
   narration**. See §3 for the honest boundary: a GGUF LLM is text, not
   speech — the WO-004 build must define what the local model does in the
   narration path vs what actually speaks.
3. Which models in StoryWeaver's catalog? Default: Qwen3.5-0.8B + LFM3-1.7B
   per SPEC §1/§6, unless Glenn wants a different set for a reader.
