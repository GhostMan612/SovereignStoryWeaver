# C4 — Span-anchored versioned bookmarks

- **Source:** REA pass 1 report `~/workspace/storyweaver/rea-pass-1-2026-12-07.md`
  §5 (FBReader `fbreader/book/Bookmark.java` + `SQLiteBooksDatabase.java`
  Bookmarks / DeletedBookmarkIds tombstones, GPL-2.0-or-later), ranked
  #10 in §9.
- **Reuse verdict:** IDEAS-ONLY, clean-room. No FBReader code was ported.
  Taken is the *shape* — a bookmark as a text span with a stable Uid, a
  versionUid regenerated on modification, original vs current text, and
  an IsVisible flag — plus tombstones for deleted ids.
- **StoryWeaver files:**
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/Bookmarks.kt`
    — `BookmarkSpan` (paragraph/word/char start→end), `Bookmark`
    (uid + versionUid + span + start/end `global_order` + texts +
    label + IsVisible), `BookmarkStore` (create/read/update/hide/show/
    delete + tombstones + spoiler-gated `visibleBookmarks` + Q&A
    invalidation via `answerKey` / `isAnswerStale`).
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/UserStateDatabase.kt`
    — `migrateBookmarkSpans()` for pre-existing device DBs (additive
    columns + UUID backfill; old rows become point spans at their old
    `global_order`).
  - `schema/user_state_v1.sql` (+ assets copy) — `user_bookmarks`
    reshaped to the span form + new `deleted_bookmark_ids` table.
  - `app/src/test/kotlin/com/sovereign/storyweaver/CopyCBookmarksTest.kt`
    — 10 tests.
  - `app/src/test/kotlin/com/sovereign/storyweaver/JdbcSqlExecutor.kt`
    — test-harness fix shared with C3: `execute()` now uses
    `PreparedStatement.execute()` instead of `executeUpdate()`, which
    sqlite-jdbc rejects for ALTER TABLE ADD COLUMN ("Query returns
    results"). Without it the C4 migration test cannot run; no caller
    or test asserts on the returned count.
- **Differentiator in one line:** reading positions that survive reflow,
  with a version-UUID that invalidates spoiler-gated Q&A answers when
  the text or position changes.

## What was adapted and why

- FBReader's `ZLTextFixedPosition` spans become paragraph/word/char
  pairs — the same coordinate shape as C3's `WordCursor`. This branch
  is based on main without C3, so the span carries the six fields as
  primitives; when C3 lands, the merge unifies them onto `WordCursor`
  (the fields are identical by design, noted in the file).
- Spans survive reflow where page numbers do not; `start_order` /
  `end_order` (sentence `global_order` bounds) are denormalized so the
  spoiler gate filters bookmarks in SQL without joining sentences.
- `visibleBookmarks(bookId, cursorOrder)` hides bookmarks anchored ahead
  entirely — a future bookmark leaks existence the same way an X-Ray row
  would (C2 rule, applied here).
- Any mutation (text, label, span, hide/show) regenerates the
  versionUid, FBReader-faithful and conservative: a cached Q&A answer
  keyed by the old version is stale by construction. The store holds no
  answers — the Q&A layer compares the key it cached with the store's
  current versionUid.
- Delete writes a tombstone (`deleted_bookmark_ids`, FBReader
  DeletedBookmarkIds shape) so a later sync/import can tell "deleted on
  purpose" from "never existed".
- The old `global_order` column is dropped from the fresh-install
  CREATE TABLE (`start_order` replaces it), and pre-C4 rows are
  backfilled to point spans at that order — then the table is rebuilt
  without the column, in one transaction. The rebuild is required: a
  plain ADD COLUMN cannot remove a column, and leaving `global_order`
  NOT NULL with no default would break every later INSERT from the
  store (caught by the migration test). The migration runs *before* the
  schema statements in `ensureSchema` — the new index references the
  new `start_order` column, so the statements' CREATE INDEX would fail
  on a pre-C4 DB if it ran first; the migration creates the index
  itself after the column exists.

## Deliberately NOT copied / NOT built

- FBReader's Java bookmark code and pagination engine (GPL — shape only).
- Any cloud sync of bookmarks (local-only; tombstones exist for a
  future local-first sync, not a server one).
- ReaderScreen bookmark UI (long-press / corner-tap affordance is a
  follow-up once this store lands).

## Verification (this VM)

- JVM: `~/workspace/storyweaver/copy-c4-bookmarks/jvmtest/run-c4-gate.sh`
  (kotlinc 2.2.0 + JUnit 4.13.2 + sqlite-jdbc, curated pure subset).
  Result: OK (48 tests), kotlinc exit 0 — full log `jvmtest/run-c4.log`.
- Compose rendering / full Gradle Android build / device legs are
  laptop/CI-only — never claimed here.
- Sibling note: this branch is based on main `f64781d` WITHOUT the C2
  or C3 branches. It touches `user_state_v1.sql` (bookmark tables) and
  `UserStateDatabase.ensureSchema()` (migration call) — C3 touches the
  same file (cursor columns) and the same function (its own migration
  call) on a different branch; the coordinator sequences the merges and
  keeps both lines. C4's span fields unify onto C3's `WordCursor` at
  that merge.
