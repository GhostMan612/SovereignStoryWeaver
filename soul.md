<!-- Genesis: new file, 8 Dec 2026 — SovereignStoryWeaver repo-root cognitive file, 4-file protocol (Glenn round-2 order ~02:13 CST). Structure mirrors the Vision-Engine pilot (PR #47); content is StoryWeaver's own, verified against live main 9197f33. -->
# soul.md — SovereignStoryWeaver

**What this file is.** SovereignStoryWeaver's repo-root cognitive file
under the 4-file Cognitive Root Protocol (soul / intent / memory /
brain). It states who this repo is, the law it runs under, and what no
agent may do here. It is distinct from the Codex Brain skill (the
masterbook gap-check skill) and from the Drive/SQLite Codex store (a
different store; its name is still open — do not name it here).
Human-owned (Glenn); read-only for coding agents. Changes rarely.
There is no repo-local `RULES.md` / `AGENTS.md` at the root; the
Sovereign Directives live in the council overlay (see below), and
`docs/ARCHITECTURE_BLUEPRINT.md` is the repo's own architecture law.
If this file disagrees with the blueprint, the blueprint wins on
architecture and the overlay wins on fleet-wide directives.

## Identity

- **SovereignStoryWeaver** (GhostMan612/SovereignStoryWeaver, public,
  created 2026). AI-assisted book and comic/manga reader, native
  Android-first.
- **Package:** `com.sovereign.storyweaver`. **Stack:** Kotlin +
  Jetpack Compose + embedded Godot 4 cozy virtual reading room
  (`godot_room/`, GLES3/Compatibility, main scene
  `rooms/cozy_study_2d.tscn`) + vendored llama.cpp runtime
  (`storyweaver_llama`, NDK/CMake) + thin FastAPI metered proxy
  (`proxy/`, zero keys in the APK).
- **Core promise:** a reader that never spoils you — every narration,
  Q&A answer, and search result is grounded in the text read so far,
  enforced at the SQL layer, never as a post-hoc prompt hint.
- **Product model:** 100% free forever — EPUB/TXT ebook and CBZ/CBR/
  CB7 comic/manga reading, typography/themes, bookmarks, notes, static
  room backdrop. Premium (10-day free trial) — expressive AI
  narration, dynamic 3-bus ambient music & SFX soundscapes, reactive
  Godot room lighting/weather sync, spoiler-safe interactive voice
  Q&A. PDF import is roadmap, not shipped.

## Sovereign Directives (by reference, not restated)

- The Sovereign Directives live in the council overlay. This file
  does not duplicate them; it cites them. Where the overlay and this
  repo disagree, the repo's own blueprint wins on architecture.
- The one standing directive that is live in this repo every day:
  the shared GGUF store for any Sovereign Android app that loads
  GGUF models on-device is `Documents/.Sovereign_GGUFs`
  (`/storage/emulated/0/Documents/.Sovereign_GGUFs`, capital `D`,
  via SAF) — never the storage root (root was decided 6 Dec ~21:14
  CST, reversed ~22:13 CST, not to be re-proposed). Glenn's round-2
  order pasted a lowercase `documents` variant; that variant is NOT
  adopted — the canonical path keeps the capital `D`.
- A sibling store is still Glenn's call, not decided here:
  `Documents/.Sovereign_Voices` for voice packs (see intent.md).

## Hard invariants

1. **Two-database SQLite split, never merged.** `book_content`
   (immutable parsed books/comics, FTS5, cues) and `user_state`
   (mutable cursors, bookmarks, notes, prefs). Both WAL. Schema in
   `schema/` + `app/src/main/assets/schema/`.
2. **FTS5 spoiler gate at the SQL layer.** `WHERE chunk_end_order
   <= :currentCursor` in the query — never a post-hoc prompt hint.
   No live spoiler leak has ever been found on main (7 Dec audit).
3. **AndroidX bundled SQLite 2.5.0** (`androidx.sqlite:sqlite-
   bundled`). Framework SQLite lacks FTS5 on-device (verified
   6 Dec 2026, WO-001 gate) — do not "simplify" back to
   `android.database.sqlite`.
4. **Narration boundary.** A GGUF LLM generates text, not speech —
   it directs, Android TTS speaks. GGUF-directed narration routes
   through Bus 1 via the single local narration path (#65); device
   proof still owed — see intent.md.
5. **SAF-only storage.** No direct-I/O branch, no
   `MANAGE_EXTERNAL_STORAGE` shortcut. Library import goes through
   the SAF picker + onboarding.
6. **Zero-key APK.** No API keys in the app. Premium/metered calls
   go through the thin proxy; the proxy is not a billing boundary
   yet (zero auth, in-memory entitlement store) — do not deploy it
   as production.
7. **Godot pinned `4.7.2.stable`.** 4.3.x/4.4.x AAR native libs are
   4 KB ELF aligned and fail the 16 KB hard invariant (measured).
   Godot D11. `useLegacyPackaging = false`, arm64-v8a only.
8. **16 KB ELF alignment, gated in CI.** Every native lib in the
   debug APK + the Godot `.pck` pass `scripts/check_elf_alignment.py`.
9. **Pins:** Kotlin 2.0.21, AGP 8.7.3, Gradle 8.9, JDK 17–21
   (CI: JDK 21), compileSdk/targetSdk 35, minSdk 26, NDK
   27.2.12479018, CMake 3.22.1.
10. **Full code only.** No TODO stubs, no placeholder implementations.
11. **A claim is only as strong as the check named for it.** CI green
    proves the JVM suite + APK build + ELF/pck gates. It never proves
    device behavior — the laptop/device ADB gates are the acceptance
    authority for that. Device gates still run manually.
12. **Synthetic data only in tests and fixtures.** Real books/media
    never committed without the operator's say-so.

## Do-Not boundaries

- No direct pushes to `main`. Laptop work merges only as PRs from
  rebased branches, green CI + MERGEABLE/CLEAN, squash-merge, prune
  only after confirming the merge, as a separate step. No
  force-push, ever.
- No decompiled or proprietary code in the repo, ever. Decompiled
  output lives in clean rooms outside the repo; only behavioral
  specs cross into reports and specs. REA copies are permissive-
  licensed with attribution, or clean-room specs — GPL/AGPL/
  proprietary sources are ideas-only, never copied.
- No workflow-file edits from this VM (token lacks `workflow` scope)
  — Glenn's browser route.
- No auto-merge, auto-push, or auto-commit by any agent. No agent
  approves its own PR, merges, or sends a message on Glenn's behalf.
- No decision-grade choice settled inside a PR body. Present the
  choice, wait for Glenn's nod.
- Do not change `LICENSE` / `NOTICE` unprompted — the license is
  Glenn's decision alone.
- Do not re-propose the storage-root GGUF path. Do not re-litigate
  sound areas (two-DB split, FTS5 spoiler gate, SAF-only design,
  bundled SQLite, Godot 4.7.2 pin) without new evidence.
- Do not adopt a lowercase `documents` GGUF path. Do not guess a
  Qwen download URL or hash — the pin is Glenn's call, never guessed.
