# WO-003 push — NOT done (6 Dec 2026, 22:24 CST)

Glenn tapped "Push it to the repo as docs/work_orders/WO-003" in the
StoryWeaver 2 chat. I checked live first and did NOT push, because the
other StoryWeaver chat had already landed WO-003.

## Verified live (GitHub API, 22:24 CST)

- Main is `cc125a8` (4 commits). WO-003 LANDED on main at 21:38 CST as a
  direct commit: "WO-003: SAF EPUB/CBZ import, library switching, zero-OOM
  comic viewport" — SafBookImporter, EpubParser, CbzParser, LibraryScreen,
  ComicViewport (24 MB LRU), 28/28 JVM tests, B160V device gate.
  Its doc is already in the repo:
  `docs/work_orders/WO-003_SAF_Epub_Cbz_Library_Comic_Viewport.md`.
- Pushing my draft would have created a second, conflicting WO-003 doc.
  My draft (`~/workspace/storyweaver/WO-003-draft.md`, written 21:17 CST
  against main `04daf9f`) is marked SUPERSEDED in its own header.
- Open PRs: only #1, draft handbook placement (Ebook Reader, base
  `cc125a8`). No WO-004 GGUF PR is up yet.

## What my draft's halves map to now

- Import half (EPUB/CBZ via SAF, Library): shipped in `cc125a8`. Drop it.
- Mixer half (Media3 3-bus shell + MediaSessionService): the landed
  WO-003 doc reserves WO-004 for exactly this. It can be re-scoped as a
  WO-004 draft, grounded in the landed code (which already has
  `LibraryScreen`, `importParsedBook`/`importComic`, `ComicViewport`).
- My draft's GGUF footer is stale twice over: GGUF is not WO-004 (see
  above), and the root path was reversed — Glenn, main chat 22:13 CST:
  "Stop, keep Documents." Canonical parent is `Documents/.Sovereign_GGUFs`
  again. GGUF / on-device narration is WO-005 (renumber sent to its
  builder, unconfirmed at 22:24 CST).

## Memory note

`~/MEMORY.md` could not be updated — it is 634 KB against a 20 KB budget,
and the runtime refuses edits until it is reconciled. This file is the
record instead.
