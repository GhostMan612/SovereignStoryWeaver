# WO-001: Phase 1 — Seed-First Vertical Slice & Early Compile Gate

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)  
**Goal:** Establish a compiling native Kotlin/Compose Android app backed by real two-database SQLite storage, a deterministic seed book fixture, a verified SQL spoiler-barrier query, and a working minimal reader screen with the `VirtualRoomBridge` fallback.

## 1. Concrete Files, Interfaces & Invariants
1. **Databases (`app/src/main/kotlin/com/sovereign/storyweaver/data/`):**
   - Implement `BookContentDatabase` loading `schema/book_content_v1.sql` (WAL mode, `busy_timeout=5000`).
   - Implement `UserStateDatabase` loading `schema/user_state_v1.sql` (WAL mode, `allowBackup=false`).
   - **Invariant:** Never merge `book_content.db` and `user_state.db`.
2. **Seed Fixture (`app/src/main/assets/seed/`):**
   - Bundle a tiny 3-chapter (~60 sentences) public-domain fixture book (`seed_book.json` or `seed_sample.epub`) with known character facts across Chapters 1–3 so spoiler-gating can be tested deterministically.
   - Load seed book on first launch via `BookImporter` into `book_content.db` with zero hardcoded UI mocks.
3. **Spoiler-Safe RAG (`SqliteFts5RagEngine`):**
   - Implement `SpoilerSafeRagEngine.searchUpToCursor(bookId, query, currentGlobalOrder, limit)` using FTS5 joined against `book_chunks` with `WHERE c.end_order <= :currentGlobalOrder`.
   - Return immediate context (`last 5 sentences <= currentGlobalOrder`) alongside ranked hits.
4. **Minimal Distraction-Free Reader Screen (`ReaderScreen.kt`):**
   - Bind directly to real `BookContentRepository` and `UserStateRepository` via `StateFlow`.
   - Render chapters/paragraphs in a virtualized `LazyColumn` with tap-to-hide chrome, tap-paragraph-to-set-cursor, and a clean `VirtualRoomBridge` backdrop slot (using `ComposeFallbackRoomBridge` until `WO-002` mounts `GodotFragment`).
   - Persist `reading_progress` to `user_state.db` on cursor move and `onPause`.

## 2. Explicit Edge Cases
- **FTS5 Query Sanitization:** Strip punctuation/quotes from user input before `MATCH` so apostrophes or hyphens never throw `SQLiteException`.
- **Re-Import Idempotency:** Importing the same SHA-256 `book_id` twice must not duplicate rows or wipe `reading_progress`.
- **Concurrency:** Run all SQLite reads/writes on `Dispatchers.IO`; never block the Compose main thread.
- **Zero Secrets:** No API keys or hardcoded tokens anywhere in `app/`.

## 3. Objective Exit Criteria
Run from `C:\SovereignStoryWeaver` and attach logs/screenshots before marking `WO-001` done:
1. **JVM Unit Tests:** `./gradlew testDebugUnitTest` — 100% pass, including:
   - Schema init tests for both `book_content.db` and `user_state.db`
   - Monotonic `global_order` assertion on seed book import
   - **Hard Spoiler Gate Test:** Searching a Chapter 3 twist keyword with `cursor = end_of_chapter_1` MUST return 0 Chapter 2/3 chunks
   - FTS5 punctuation/injection sanitization test
2. **Debug APK Build:** `./gradlew assembleDebug` exits 0 with zero compilation errors.
3. **Physical Device Gate (Moto G 2025):**
   - `adb -s ZT4222BMWN install -r app/build/outputs/apk/debug/app-debug.apk`
   - Cold-launch `com.sovereign.storyweaver/.MainActivity`, verify seed book renders, tap a paragraph, kill & relaunch to confirm cursor persisted.
   - Capture `adb -s ZT4222BMWN logcat -d` confirming zero `FATAL EXCEPTION` or `SQLiteException`, plus 1 device screenshot of the minimal reader screen.
