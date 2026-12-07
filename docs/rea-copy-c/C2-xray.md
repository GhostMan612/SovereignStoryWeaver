# C2 — X-Ray entity index, position-aware

- **Source:** REA pass 1 report `~/workspace/storyweaver/rea-pass-1-2026-12-07.md`
  §8 C1–C4 (Kindle X-Ray, proprietary), ranked #5 in §9.
- **Reuse verdict:** IDEAS-ONLY, clean-room. No Kindle code exists publicly
  to port. Taken is the *shape* — entity index + mention timeline +
  jump-to-mention — plus StoryWeaver's own inversion of the spoiler
  default, which Kindle gets backwards.
- **StoryWeaver files:**
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/EntityIndex.kt`
    — `EntityKind`, `XRayEntity`/`EntityMention`/`XRayDescription`,
    `EntityIndex.extract` (capitalised multi-word spans ≥2×, alias-merge
    by shared surname, ~500-mention cap), `EntityIndexStore` (SQL gate),
    `XRayPreferencesStore` (hideUnread default TRUE, unconfirmed opt-out
    refused), `EntityPopup`/`MentionJump` models.
  - `app/src/main/kotlin/com/sovereign/storyweaver/ui/XRayPanel.kt`
    — panel (visible entities only), `EntityPopupCard` (≤280 chars +
    "Open X-Ray"), `MentionReturnBar` ("Mention N of M — Back to page N").
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/BookContentDatabase.kt`
    — extraction at import, inside the import transaction.
  - `schema/book_content_v1.sql` (+ assets copy) — `xray_entities` +
    `xray_mentions`; `schema/user_state_v1.sql` (+ assets copy) —
    `xray_preferences`. Additive `IF NOT EXISTS`.
  - `app/src/test/kotlin/com/sovereign/storyweaver/CopyCXRayTest.kt`
    — 13 tests.
- **Differentiator in one line:** the structured substrate for spoiler-safe
  Q&A — "who is X?" answered from the X-Ray entry *as of the reader's
  position*, instead of an unfiltered whole-book RAG pass.

## What was adapted and why

- Kindle's X-Ray is per-book, offline, and description + mention list +
  jump. StoryWeaver builds the index at import on-device for *every*
  imported book (Kindle only ships it for Amazon-bought books).
- Kindle's "Hide Unread Clips" is an opt-in buried in a menu; default is
  *not* spoiler-safe. StoryWeaver inverts it: `hideUnread` defaults to
  true, opt-out needs an explicit per-book confirm dialog, and the store
  refuses an unconfirmed opt-out rather than silently allowing it.
- Kindle's descriptions are written by Amazon; StoryWeaver's are generated
  only from text up to the reader's current position — local GGUF model if
  loaded (injected lambda; model resolved only from
  `Documents/.Sovereign_GGUFs`), else the first-mention excerpt verbatim —
  with `describedUpTo {chapter, offset}` stamped on the field. The
  first-mention position is the stamp in both cases: the model only
  rewords the excerpt, it never draws on later text.
- An entity whose first mention is ahead is hidden entirely (not shown
  with an empty timeline — an empty row leaks existence). Mention counts
  shown are visible counts only.
- The mention index lives in structured tables in book_content.db, never
  as an unfiltered concordance in the FTS5 content DB: extraction writes
  no rows to `book_chunks`/`chunks_fts` (asserted by test), and every
  query carries the same position predicate as the FTS5 spoiler barrier
  (SQL first, in-code filter second). The two-database split is preserved:
  book content + structured metadata in book_content.db, user state
  (including the per-book X-Ray preference) in user_state.db.

## Deliberately NOT copied / NOT built

- Kindle's description corpus and any Amazon-side data (proprietary).
- Whole-book entity descriptions (spoiler vector) — descriptions are
  position-stamped by construction.
- ReaderScreen long-press hit-test wiring (long-press a word → popup):
  pending until copy-D D1 tap-zone ownership settles; the popup and jump
  models in this PR are the contract it will call.
- GGUF description model itself (the store accepts an injected
  generator; model choice is Glenn's call, WO-005's narration split).

## Verification (this VM)

- JVM: `~/workspace/storyweaver/copy-c-panel-xray/jvmtest/run-jvm-tests.sh`
  (kotlinc 2.2.0 + JUnit 4.13.2 + sqlite-jdbc, curated pure subset).
  Result: TBD in PR.
- First full gate run (retry worker): 51 tests, 2 failures — both fixed
  here, not waived: (1) `extract` filtered to frequent spans *before*
  alias-merging, so a once-occurring long form ("Lord Eddard Stark")
  never became an alias of the frequent short form — merge now runs over
  all spans and the ≥2 threshold applies to the group's total mentions;
  (2) the opt-out mention-count assert expected 2 for Jon Snow, who has
  3 mentions (orders 1, 5, 6) — the test miscounted, the store was
  right; assert corrected to 3.
- Second gate run (after the fixes): kotlinc exit 0, JUnit **OK (51 tests)**,
  including all 13 `CopyCXRayTest` tests. Log:
  `~/workspace/storyweaver/copy-c-panel-xray/jvmtest/run-c2-retry.log`.
- Compose rendering / full Gradle Android build / device legs are
  laptop/CI-only — never claimed here.
