# SovereignStoryWeaver — Adversarial Audit (read-only)

- **Date:** 7 Dec 2026 ~09:00 CST
- **Base:** remote main `8eab380` — verified live via `gh api` (WO-006 head commit,
  `2026-12-07T13:25:14Z`; CI check-run `gates` on the push event:
  completed/success). Default branch `main`.
- **Method:** read-only. API-only reads (`gh api` GETs; full source mirror
  fetched to `~/workspace/storyweaver/audit-src/` for grep — the local clone at
  `~/workspace/repos/SovereignStoryWeaver` was NOT touched). No PRs, no
  branches, no repo writes, no Drive writes. Lens read first:
  `~/workspace/storyweaver/brain-gap-audit-2026-12-06.md` (base `cc125a8`) and
  `~/workspace/storyweaver/rea-pass-1-2026-12-07.md` (base `8eab380`, §11/§12).
- **In flight (NOT audited as main, noted only):** draft PRs #7 (WO-005 GGUF,
  head `fd68cb1`), #9 (Godot 4 handbook, `eb83f73`), #10 (copy-A1 strip
  decoding, `29859c3`), #11 (copy-D1 tap zones, `4d65b72`). All four have green
  CI on their heads.
- **Counts: 1 BLOCKER, 9 MAJOR, 15 MINOR, 1 decision owed.** No live
  user-visible spoiler leak was found on main — the SQL gate, the in-code
  filter, the cited-order check, and the zero-evidence refusal all hold (see
  "Verified clean"). The BLOCKER is silent data corruption, not a spoiler
  leak.

## Top 5

1. **BLOCKER B-01** — PDF/CBR (and any non-ZIP file) silently imports as
   garbage TXT, then can never be fixed (`SafBookImporters.kt:113-117`).
2. **MAJOR M-01** — Voice Q&A speech input can never work: no `RECORD_AUDIO`
   anywhere in manifest or code (`AndroidManifest.xml:4-7`).
3. **MAJOR M-02** — Proxy has zero auth; anyone can POST RTDN `SUBSCRIBED`
   and mint PREMIUM (`proxy/app/main.py`, `/v1/webhooks/play-rtdn`).
4. **MAJOR M-03** — "Authoritative" entitlement store is in-memory only;
   a proxy restart resets every trial, quota, and RTDN dedupe
   (`proxy/app/entitlements.py:70`).
5. **MAJOR M-05** — Release proxy URL is a dead `.invalid` domain AND the
   cloud TTS adapter is an unimplemented stub: premium narration can only
   ever return mock sine tones (`app/build.gradle.kts:32`,
   `proxy/app/main.py:123-133`).

---

## BLOCKER

### B-01 — PDF / CBR / any non-ZIP file silently imports as garbage TXT, then is unfixable

**Evidence.** `SafBookImporters.kt:113-117`:

```kotlin
private fun importFromTempFile(tempFile: File, bookId: String, sourceUri: String, title: String): String {
    val zip = runCatching { ZipFile(tempFile) }.getOrNull()
    if (zip == null) {
        // Not a zip at all → plain-text book.
        return txtImporter.import(tempFile.readText(Charsets.UTF_8), title, bookId, sourceUri)
    }
```

A PDF is not a ZIP, a CBR (RAR) is not a ZIP, a `.mobi`/`.docx` is not a
ZIP — all fall into the TXT branch. `readText()` replaces undecodable bytes
with U+FFFD instead of throwing, so binary junk becomes non-empty
"paragraphs" and `TxtBookImporter` happily persists them as sentences and
FTS chunks. The README product model promises exactly these formats
(`README.md` Product Model: "Ebook (EPUB, TXT, PDF) and Comic/Manga (CBZ,
CBR, PDF)"), and the schema accepts them (`BookFormat` has `PDF_TEXT`,
`PDF_COMIC`, `CBR`), but no PDF or RAR reader exists anywhere in the tree.

**Why unfixable:** `BookContentDatabase.kt:55` — `if (bookExists(bookId))
return totalSentences(bookId)`. The book_id is the SHA-256 of the file, so
re-importing the same PDF after a future PDF reader lands returns the
garbage rows. The only recovery is clearing app data (which also wipes
`user_state.db` progress/bookmarks/notes). Same trap in `importComic`
(`:125`).

**FIX (buildable from this VM):** in `importFromTempFile`, sniff content
before the TXT fallback — accept TXT only when the bytes decode as clean
UTF-8 text (e.g. reject on a U+FFFD ratio threshold or on a NUL byte); any
other non-ZIP file must throw `IllegalArgumentException("Unsupported file:
PDF/CBR support not built yet")` instead of importing. Add a JVM test in
`Wo003ImportTest.kt`: a fake-PDF byte blob (starts `%PDF-`, contains NULs)
must throw and insert zero rows. Follow-up SPEC (WO-007 / REA copy-B):
PDF text extraction and CBR via libarchive belong to the import WO, not to
this fix — but the guard must land first so no more garbage rows are
created. Files to touch: `app/src/main/kotlin/com/sovereign/storyweaver/data/SafBookImporters.kt`,
`app/src/test/.../Wo003ImportTest.kt`.

---

## MAJOR

### M-01 — Voice Q&A speech input can never work: `RECORD_AUDIO` is missing entirely

**Evidence.** `AndroidManifest.xml:4-7` declares exactly four permissions —
`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `INTERNET`,
`POST_NOTIFICATIONS`. A repo-wide search for `RECORD_AUDIO` returns **zero**
hits in app code or manifest (the only mention anywhere is the handbooks
README noting its absence, and `godot_room/export_presets.cfg` sets
`permissions/record_audio=false`). No runtime request exists either:
`MainActivity.kt:221` requests only `POST_NOTIFICATIONS`.

`SpeechRecognizer` requires `RECORD_AUDIO`; without it
`SpeechCapturer.kt:34` (`createSpeechRecognizer`) / `:66-70`
(`startListening(intent)`) throws `SecurityException`, which the surrounding
`runCatching` swallows into `resume(null)` — and `MainActivity.kt:723`
(`question = speechCapturer.captureOnce() ?: latestAskTextField…`) then
silently falls back to the typed Ask bar. So the WO-006 "orb tap → LISTENING"
flow has never actually listened on any device; the WO-006 device evidence
("grounded Ch.1 QA answered") necessarily ran through the typed fallback.
The failure is invisible to the user (no error, no permission prompt).

**FIX (buildable from this VM):** add
`<uses-permission android:name="android.permission.RECORD_AUDIO" />` to
`AndroidManifest.xml`; add a `RequestPermission` launcher in `MainActivity`
for `RECORD_AUDIO` invoked from the orb/TalkBack trigger before
`captureOnce()`; if denied, show the typed Ask bar explicitly instead of a
silent fallback. Add a JVM/robolectric-adjacent check or a CI grep gate
asserting the permission exists while `SpeechCapturer` is referenced.
Files: `app/src/main/AndroidManifest.xml`,
`app/src/main/kotlin/com/sovereign/storyweaver/MainActivity.kt`,
`app/src/main/kotlin/com/sovereign/storyweaver/qa/SpeechCapturer.kt`
(document the permission precondition in the KDoc).

### M-02 — Proxy has zero auth; RTDN webhook is unsigned — anyone can mint PREMIUM

**Evidence.** `proxy/app/main.py` — every endpoint (`/v1/entitlement`,
`/v1/narrate/stream`, `/v1/qa`, `/v1/webhooks/play-rtdn`) takes a
client-supplied `uid` with no token, no signature, no allowlist. In
particular `play_rtdn` (lines ~335-345) calls
`store.apply_rtdn(req.uid, req.message_id, req.event)` and
`entitlements.py: apply_rtdn` treats any event string in
`("SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIBED", "RENEWED", "ACTIVE")` as
PREMIUM. There is no Google Play RTDN signature verification anywhere in
`proxy/` (no `google-auth`, no signature field on `RtdnWebhook` at all —
`main.py:175-179`). Anyone who can reach the proxy can POST
`{"message_id": "x", "uid": "<target uid_hash input>", "event": "SUBSCRIBED"}`
and grant any install PREMIUM, and can stream narration / ask Q&A as any
uid, burning that uid's quota.

**Caveat (why MAJOR, not BLOCKER):** nothing is deployed — the release
endpoint is `.invalid` (M-05), so this is latent until a real deployment
exists. It must still gate deployment, not follow it.

**SPEC (deployment-gated, Glenn's call on the hosting/auth shape):** before
any production deploy, add (a) RTDN signature verification per Google's
Play Developer API (verify the signed JWT / `developerNotification`
signature; reject unsigned webhooks), (b) per-client auth on
`/v1/narrate/stream` + `/v1/qa` (at minimum a shared proxy secret issued
per install at first entitlement fetch, rotated server-side), (c) tests in
`proxy/tests/test_proxy.py`: unsigned RTDN → 401/403, forged uid → rejected.
Files: `proxy/app/main.py`, `proxy/app/entitlements.py`,
`proxy/tests/test_proxy.py`, `proxy/requirements.txt`.

### M-03 — "Authoritative" entitlement store is in-memory only: restart resets trials, quotas, RTDN dedupe

**Evidence.** `proxy/app/entitlements.py:70` — `self._records: dict[str,
EntitlementRecord] = {}`; the module docstring (lines 9-10) admits it:
"This store is in-memory by design for the metered-proxy skeleton (single
replica dev/CI); the interface is the seam for a durable backing store."
Consequences, all verified from the code: a proxy restart gives every uid a
fresh 10-day trial (`_record()` sets `trial_started_at=self._clock()` on
first sight, `:77-87`); daily narration/Q&A usage resets to zero; and
`seen_message_ids` is wiped, so a replayed RTDN message re-applies
(`apply_rtdn` dedupes only against the in-memory set). The README
("authoritative entitlement state machine", `README.md` WO-006 section) and
the WO-006 doc ("Authoritative server-side states") overstate this: the
state machine is authoritative only within one process lifetime.

**FIX/SPEC:** FIX the wording now (README + WO-006 doc: "in-memory skeleton,
not durable"), and SPEC the durable backing store (SQLite/Postgres + a
migration for `EntitlementRecord`, with RTDN dedupe persisted) as the
pre-deployment WO. No VM code change is useful without Glenn's hosting
decision, so this is SPEC with a doc FIX. Files for the doc fix:
`README.md`, `docs/work_orders/WO-006_Thin_Proxy_Trial_And_Voice_QA.md`.

### M-04 — Offline PREMIUM/GRACE never expires: persisted tier is trusted verbatim with no expiry

**Evidence.** `ProxyEntitlementProvider.kt:73-100` (`applyLocalTrialMath`):

```kotlin
EntitlementTier.PREMIUM_ACTIVE,
EntitlementTier.GRACE_PERIOD -> {
    _tier.value = persistedTier
    _trialDaysRemaining.value = 0
}
```

The tier is persisted as a bare string in the generic prefs table
(`KEY_TIER = "entitlement_tier"`, `:112`, via `userStateDb.setPreference`,
`:51`). No `grace_until` is ever persisted — the server's `GRACE_DAYS = 3`
(`entitlements.py`) has no client-side counterpart — so once a single
server snapshot has said PREMIUM (or GRACE), the app stays premium forever
while offline. The trial path does have an expiry check (client clock +
`TRIAL_WINDOW_MS`), but the premium/grace path has none. Combined with
M-02/M-03 this is a second, client-side entitlement bypass that needs no
server at all after one snapshot.

**FIX (buildable from this VM):** persist `premium_until_ms` /
`grace_until_ms` alongside the tier on every successful fetch
(`refreshEntitlement`, `:39-58`), and in `applyLocalTrialMath` demote
PREMIUM/GRACE to FREE_READER when the persisted deadline has passed (and
when no deadline is persisted, treat a stale persisted PREMIUM as expired
after a bounded offline window, e.g. 7 days, and force a refresh attempt).
Add JVM tests in `Wo006QaTest.kt` with a fake clock: persisted PREMIUM with
an expired deadline → FREE_READER offline. Files:
`app/src/main/kotlin/com/sovereign/storyweaver/network/ProxyEntitlementProvider.kt`,
`app/src/test/.../Wo006QaTest.kt`.

### M-05 — Release proxy endpoint is a dead `.invalid` domain AND the cloud TTS adapter is an unimplemented stub

**Evidence.** `app/build.gradle.kts:32` (release):

```kotlin
buildConfigField("String", "PROXY_BASE_URL", "\"https://proxy.sovereignstoryweaver.invalid\"")
```

`.invalid` is RFC 2606 reserved — it can never resolve. Every release-build
proxy call fails DNS → `ProxyClient` returns null/failure → entitlement
refresh fails → offline trial math (M-09) → FREE_READER. Separately,
`proxy/app/main.py:123-133`:

```kotlin
class EnvCloudTtsAdapter:
    """Cloud adapter seam: configured purely by env, never by client keys.
    Ships unconfigured (503) until a real upstream URL + vendor SDK land."""
    def stream_pcm(self, text, voice_profile_id, style):
        if not self.upstream_url:
            raise RuntimeError("cloud TTS upstream not configured")
        raise RuntimeError("cloud TTS adapter not implemented in this build")
```

The only working upstream is `LocalMockTtsAdapter` (deterministic sine
tones). So even with a deployed proxy, "Premium expressive natural AI
narration" would be fake sine audio; there is no real TTS upstream in any
build. WO-006 is "DONE" as a metered skeleton, not as a shippable premium
path.

**SPEC (Glenn's decision — vendor + domain + hosting):** pick the real
upstream (vendor, voice ids, key custody — keys live server-side only, never
in the APK), provision the real `https` domain, implement
`EnvCloudTtsAdapter.stream_pcm` against it, and replace the `.invalid`
placeholder in `app/build.gradle.kts`. Until then, README/WO-006 must say
the proxy returns mock audio. Files: `app/build.gradle.kts`,
`proxy/app/main.py`, `proxy/README.md`, `README.md`.

### M-06 — Server never verifies excerpts against `cursor_order`: the spoiler gate is client-only at the trust boundary

**Evidence.** `proxy/app/main.py:303-331` (`qa()`): the handler checks the
10k-char excerpt cap and the tier/quota, then calls
`_extractive_answer(req.question, req.excerpts)` (`:181-196`) — which never
looks at `req.cursor_order` (accepted as a field at `:172` and then ignored)
and never checks `excerpt.end_order <= cursor_order`. Likewise
`/v1/narrate/stream` (`:241-`) accepts arbitrary `text` with no cursor
concept at all. Today the client holds the line (`VoiceQaCoordinator`
builds excerpts only from `searchUpToCursor` hits; `SpoilerVerifier` checks
cited orders), so there is **no live leak on main** — but the proxy is the
trust boundary, and the moment the mock is replaced by a real LLM upstream
(M-05), the same endpoint will answer from any excerpts a client sends
(buggy, tampered, or future client). The blueprint invariant ("Post-generation
output verification checks that no cited order exceeds currentGlobalOrder")
is enforced only in the Android client, not where the model runs.

**FIX (buildable from this VM):** in `qa()`, reject with 400 any excerpt
with `end_order > req.cursor_order` (and any `start_order > end_order`),
before charging quota; in `narrate/stream`, no cursor exists — document
that narration text is trusted from the authenticated client (see M-02) and
revisit when the upstream becomes real. Add pytest cases in
`proxy/tests/test_proxy.py`: future excerpt → 400 + zero quota charged.
Files: `proxy/app/main.py`, `proxy/tests/test_proxy.py`.

### M-07 — `entity_facts` has no writer: the unseen-entity spoiler trap is vacuous in production

**Evidence.** Repo-wide search for `entity_facts` finds exactly three kinds
of hits: the schema DDL (`schema/book_content_v1.sql:88-98`), the read in
`BookContentDatabase.kt:203-215` (`futureEntityNames`: `SELECT entity_key,
display_name FROM entity_facts WHERE book_id = ? AND source_order > ?`),
and tests. **Zero** `INSERT INTO entity_facts` anywhere in `app/` or
`proxy/`. No importer, parser, or job populates the table, so it is always
empty in production, so `futureEntities` (wired correctly in
`MainActivity.kt:148-150`) always returns `emptySet()`, so the second half
of `SpoilerVerifier.verifyNoSpoilerLeak`
(`VoiceQaCoordinator.kt:64-72`, the unseen-future-proper-noun check) can
never fire. The only live spoiler defenses are the SQL gate and the
cited-order check — the defense-in-depth layer the WO-006 doc promises
("any proper noun from `unseenFutureEntities`") is dead code in practice.
Tests pass only because they inject `setOf("Clementine", "emberglass")`
by hand (`Wo006QaTest.kt:170`).

**FIX (buildable from this VM, import-side):** populate `entity_facts` at
import: extract capitalised multi-word spans occurring ≥2× from imported
text with their first `source_order` (the REA Kindle X-Ray pattern, §C1 —
clean-room spec, not a copy), or at minimum insert the seed book's known
entities so the trap is live on the seed path; add a JVM test asserting
`futureEntityNames` is non-empty after a seed import and that a reply
containing one is refused. Alternative SPEC: defer to the WO-007 entity/X-Ray
work and mark the trap "dormant until the entity index lands" in the WO-006
doc. Files: `app/src/main/kotlin/com/sovereign/storyweaver/data/BookContentDatabase.kt`
(new `insertEntityFacts`), `SafBookImporters.kt`/`EpubParser.kt` or a new
`data/EntityIndex.kt`, `app/src/test/.../Wo006QaTest.kt`.

### M-08 — README still overstates CI: "unit tests, APK" — CI runs neither, so "CI green" never covers the 46 JVM tests

**Evidence — both sides quoted.** `README.md:29`:

```
└── .github/workflows/ci.yml               # CI gates (secret scan, schema, unit tests, APK)
```

`.github/workflows/ci.yml` (whole file, 3 jobs in one `gates` job) runs only:
(1) `Zero-Key APK Secret Scan` — grep for `sk-…|xi-api-key|AIza…` in `app/`
`godot_room/` only (not `proxy/`); (2) `Proxy Test Suite (pytest)` — added
by WO-006, this part is now true; (3) `Validate SQLite Schemas & JSON
Manifests` — python sqlite3 executescript + json.load. There is **no**
`./gradlew testDebugUnitTest` job and **no** `assembleDebug`/APK job. This
is the same flag the 6 Dec brain-gap audit raised (flag 2, then against a
CI without pytest); the pytest leg was fixed, the unit-test/APK legs were
not.

Why this is MAJOR, not a doc nit: the standing merge rule gates merges on
"CI verified green on the PR head" — but CI never executes the app's own
test suite, so a PR can be green while the 46 JVM tests fail. (Test counts
themselves check out: 46 `@Test` in `app/src/test/` matches README's
"46/46"; pytest is 11 test functions = 12 cases via the parametrize at
`proxy/tests/test_proxy.py:89-90`, matching "12/12". The tests exist; CI
just doesn't run the JVM half.)

**FIX (buildable from this VM, needs only the workflow file — note the
token here cannot touch `.github/workflows/*`, so this is a Glenn-browser
step or a workflow-scope token step):** add a `testDebugUnitTest` job
(JDK 17/21, `TMPDIR` under the workspace per the flutter/tmp lesson —
Gradle daemon + test JVM need a writable temp) and an `assembleDebug` job
(or fold both into `gates`), and fix the README line to match whatever CI
actually runs. Also extend the secret scan to `proxy/` (defense in depth;
keys would live there as env config, never committed). Files:
`.github/workflows/ci.yml` (Glenn's browser/laptop), `README.md:29`.

### M-09 — Trial storage only half-closed: no dedicated trial table; trial clock never starts offline

**Evidence — the direct answer to the "no trial storage" flag.** The flag
is closed on-device only in the weakest form: `user_state_v1.sql` has **no**
trial/entitlement table at all. Trial state persists as two bare rows in
the generic `audio_preferences` KV table —
`ProxyEntitlementProvider.kt:112-113` (`KEY_TIER = "entitlement_tier"`,
`KEY_TRIAL_STARTED_AT = "trial_started_at_ms"`), written via
`UserStateDatabase.setPreference` (`UserStateDatabase.kt`, upsert into
`audio_preferences`). Consequences:

1. `refreshEntitlement()` (`:39-58`) sets `KEY_TRIAL_STARTED_AT` from the
   **client clock** (`clockMs()`, `:53`) on the first successful server
   fetch — the client clock, not the server clock, anchors the offline
   trial; device clock manipulation moves the trial.
2. If the server is unreachable on first launch, `applyLocalTrialMath()`
   (`:73-100`) finds no persisted start and falls through to FREE_READER —
   an offline-first user never gets a trial, and no trial start is recorded
   for later.
3. The server-side anchor is also volatile (M-03): the client's persisted
   start can disagree with the server's `trial_started_at` after any proxy
   restart, and nothing reconciles the two.

**FIX (buildable from this VM):** add a dedicated `trial_state` table to
`user_state_v1.sql` (trial_started_at_ms, tier, premium/grace deadline,
server snapshot time — with a migration path, since `ensureSchema` replays
`IF NOT EXISTS` DDL on every launch) and move the provider off the generic
prefs table; anchor the offline trial start at first app launch, not first
server contact, and record the server's `trial_days_remaining` on each
fetch so client/server drift is visible. Files:
`schema/user_state_v1.sql` (+ `app/src/main/assets/schema/` byte-identical
copy — parity is guarded by `SchemaInitTest`), `UserStateDatabase.kt`,
`ProxyEntitlementProvider.kt`, `Wo006QaTest.kt`.

---

## MINOR

### m-01 — Prefetch sends cursor+1/+2 sentences to the metered proxy before the user reads them, and burns quota on unheard audio

**Evidence.** `StoryPlaybackService.kt:163` —
`prefetchQueue = PrefetchNarrationQueue(narrationEngine, scope)` where
`narrationEngine` is `ProxyNarrationEngine` (`:156-161`); the queue
pre-renders 2 sentences ahead (`PrefetchNarrationQueue.kt`,
`PREFETCH_DEPTH = 2`). Every prefetched sentence's full text is POSTed to
`/v1/narrate/stream` (and server-charged `len(text)/15` seconds,
`main.py` charge step) before the user has reached it; a seek or pause
(`pauseFlush`) drops the buffered sentences after they were already
charged. The proxy promises zero prose persistence, so this is not a
user-visible spoiler leak — but unread text leaves the device ahead of the
cursor, and metered quota is spent on audio the user never hears.

**FIX:** prefetch through the proxy only the sentence at the cursor and
prefetch ahead only via the local TTS engine, or charge quota on playback
rather than on stream; at minimum document the trade-off in
`ProxyNarrationEngine.kt` / the WO-006 doc. Files:
`StoryPlaybackService.kt`, `PrefetchNarrationQueue.kt`,
`proxy/app/main.py`.

### m-02 — Exported service accepts unauthenticated custom actions from any app

**Evidence.** `AndroidManifest.xml:26` — `StoryPlaybackService` is
`android:exported="true"` (required for the `MediaSessionService`
intent-filter), but `StoryPlaybackService.kt:187-227` (`onStartCommand`)
dispatches custom actions with no caller check: `ACTION_SPEAK_TEXT`
(`:212-219`, speaks arbitrary `EXTRA_TEXT` through the mixer),
`ACTION_LOAD_BOOK`, `ACTION_SEEK_ORDER`. Any app on the device can start
the service with these actions and make StoryWeaver speak arbitrary text
or jump narration. (Attacker-supplied text only — this does not extract
book text — hence MINOR.)

**FIX:** verify the caller in `onStartCommand` (require
`callingUid == Process.myUid()` / `Binder.getCallingUid()`, or guard the
custom actions behind an explicit in-process-only path and leave only the
`MediaSessionService` surface exported). Files:
`app/src/main/AndroidManifest.xml`,
`app/src/main/kotlin/com/sovereign/storyweaver/audio/StoryPlaybackService.kt`.

### m-03 — Cast voices are dead: `book_cast_overrides` never read, voice hardcoded to one narrator

**Evidence.** Repo-wide search for `book_cast_overrides` / `cast_overrides` /
`voice_profiles` in `app/src/main/` returns **zero** readers — the table
exists in `user_state_v1.sql` and the JSON exists in
`manifests/voice_profiles.json` (read server-side only, by
`proxy/app/main.py: load_voice_profile_ids`), but no client code ever reads
either. `StoryPlaybackService.kt:272` (and `:441` for QA replies) hardcodes
`voiceProfileId = "narrator_warm_baritone"` for every sentence, and import
hardcodes `speaker_key='narrator'`, `style_hint='CALM'` for every sentence
(`BookContentDatabase.kt: importParsedBook` INSERT). Per-character voices
cannot work until import extracts speaker/style and playback resolves the
cast table.

**SPEC (WO-005 precondition):** the GGUF-direction WO must (a) extract
speaker/style at import, (b) resolve `voiceProfileId` per sentence from
`book_cast_overrides` with a narrator default in `loadBook`, (c) add a cast
UI. Files: `BookContentDatabase.kt`, `StoryPlaybackService.kt`,
`UserStateDatabase.kt` (cast read), `ui/SettingsSheet.kt`.

### m-04 — Import drops language and reading direction: every book stored `'LTR', 'en'`

**Evidence.** `BookContentDatabase.kt:66` (and `:138` for comics) —
`VALUES (?, ?, ?, ?, 'LTR', 'en', …)` — hardcoded, although the schema has
`reading_direction` and `language_tag` columns and `ParsedBook` carries
neither field. `EpubParser` never reads `dc:language` or OPF
`page-progression-direction="rtl"`. RTL books (manga-adjacent novels,
Arabic/Hebrew) always render/narrate as LTR English; `prepareLanguage`
(`AndroidLocalTtsNarrationEngine.kt`) is likewise hardcoded to
`Locale.US`/`ENGLISH`.

**FIX:** add `languageTag`/`readingDirection` to `ParsedBook`, parse them
from OPF metadata in `EpubParser`, persist them in `importParsedBook`, and
pass the book language to the TTS engine. Files: `ParsedBook.kt`,
`EpubParser.kt`, `BookContentDatabase.kt`,
`AndroidLocalTtsNarrationEngine.kt`.

### m-05 — Unbounded whole-file reads on the import path (zero-OOM gap)

**Evidence.** `SafBookImporters.kt:117` — `tempFile.readText(Charsets.UTF_8)`
loads the entire picked file into RAM for the TXT path; `EpubParser.kt:107`
(`readEntryText`) — `input.readBytes()` loads a whole XHTML entry. A
large TXT (or a single huge XHTML chapter) can OOM the import; the
WO-003 zero-OOM story (streamed copy, 64 KB buffer in `copyUriToTemp`)
stops at the parse step.

**FIX:** stream TXT in bounded chunks through the sentence splitter, and
cap `readEntryText` (reject entries over a sane bound, e.g. 8 MB, with a
clear error). Files: `SafBookImporters.kt`, `EpubParser.kt`.

### m-06 — FTS5 triggers cover INSERT/DELETE but not UPDATE

**Evidence.** `schema/book_content_v1.sql:80-86` — `trg_book_chunks_ai` and
`trg_book_chunks_ad` only. No `AFTER UPDATE` trigger, so any future code
path that UPDATEs `book_chunks.text` would silently desync `chunks_fts`
(the spoiler gate would then search stale text). No UPDATE path exists
today (imports are insert-only; re-import early-returns), so this is
robustness, not a live bug.

**FIX:** add the `AFTER UPDATE` trigger (`delete` + re-insert into
`chunks_fts`, same pattern as the existing two) to both schema copies.
Files: `schema/book_content_v1.sql`,
`app/src/main/assets/schema/book_content_v1.sql`.

### m-07 — Proxy narration cache is bounded per item but unbounded in count

**Evidence.** `proxy/app/main.py: narration_cache: dict[str, bytes] = {}` and
the store step (`:271`): `if len(pcm) <= 6_000_000: narration_cache[cache_key]
= pcm` — each entry is capped at ~2 min of audio, but the number of entries
is not. Distinct texts accumulate forever in process memory.

**FIX:** bound the cache (e.g. `functools.lru_cache`-style LRU with a max
count / total-bytes cap + eviction). Files: `proxy/app/main.py`.

### m-08 — Narration quota check-then-charge is racy (TOCTOU overshoot)

**Evidence.** `main.py: narrate_stream` snapshots quota, generates audio,
then calls `store.charge_narration` (`entitlements.py:138-145`, whose
docstring says "caller checks the cap before calling"); `charge_narration`
itself enforces no cap. Parallel requests each see quota OK and all charge
afterwards — the 60 min/day cap can be overshot by concurrent streams.
(`try_charge_qa` is atomic by contrast — it checks-and-charges under the
lock.)

**FIX:** make narration charging atomic like `try_charge_qa` (reserve the
estimated seconds under the lock before generation, refund the unused
delta after). Files: `proxy/app/main.py`, `proxy/app/entitlements.py`,
`proxy/tests/test_proxy.py`.

### m-09 — `/v1/qa` charges a turn even when the mock refuses

**Evidence.** `main.py: qa()` calls `store.try_charge_qa(req.uid)` before
`_extractive_answer`; when no sentence matches, the mock returns
`REFUSAL_TEXT` with zero citations — but the turn is already spent. The
client-side zero-evidence refusal usually prevents this, but any question
that passes the client and scores zero server-side still costs one of the
25 daily turns.

**FIX:** only charge when the answer is not the refusal (or charge after
computing the answer). Files: `proxy/app/main.py`,
`proxy/tests/test_proxy.py`.

### m-10 — Director look-ahead window of 5 sentences telegraphs mood before the text is heard

**Evidence.** `StoryPlaybackService.kt:726-728` —
`DIRECTOR_WINDOW = 5`; `onSentenceStarted` (`:378-382`) calls
`director.directWindow(bookId, sentences.subList(item.index, windowEnd))`
with `windowEnd = item.index + 5`, and immediately applies the resulting
room preset + ambience bed. A storm/sci-fi keyword up to 5 sentences ahead
switches the room lighting and ambience before the user hears the sentence
containing it — a mood spoiler, not a text leak (no text is surfaced).

**FIX:** clamp the director window to the current sentence (or to
already-played sentences) for mood decisions, or document the 5-sentence
look-ahead as an accepted trade-off in the WO-004 doc. Files:
`StoryPlaybackService.kt`, `docs/work_orders/WO-004_Three_Bus_Audio_Mixer_And_MediaSession.md`.

### m-11 — `loadBook` loads the whole book into memory (sentences + cues + durations)

**Evidence.** `StoryPlaybackService.kt: loadBook` — `sentences(id)` returns
the full `List<CanonicalSentence>` (all text), then builds a
`DirectedSentence` cue and a duration entry for every sentence up front.
For a large novel this is the whole book text plus two parallel lists held
for the entire playback session.

**FIX:** page sentences in windows around the playback index (or keep the
list but build cues/durations lazily per window). Files:
`StoryPlaybackService.kt`, `BookContentDatabase.kt` (windowed query).

### m-12 — Doc staleness bundle (handbooks README, README, WO-006 doc, blueprint)

- `docs/handbooks/README.md:92` and `:240` still list the **WO-004 numbering
  collision as "open"** — it is resolved in fact (mixer = WO-004, landed
  `63f74cf`; GGUF = WO-005, PR #7 open). Same file `:227` says "main has 0
  PRs" — there are 4 open draft PRs (#7, #9, #10, #11).
- `README.md` has **no WO-005 section** — it jumps WO-004 → WO-006, so the
  numbering gap is unexplained in the repo's own status log (the reservation
  is noted only in the WO-006 doc header).
- WO-006 doc §1 claims the proxy "streams 24 kHz PCM/OGG" — the proxy
  streams PCM only (`media_type="audio/L16"`, `main.py`); no OGG path
  exists.
- `docs/ARCHITECTURE_BLUEPRINT.md` §2 still lists stub implementations
  (`Media3StubMixer`, `LocalTrialStubProvider`) that no longer exist
  (`ThreeBusAudioMixer`, `ProxyEntitlementProvider` shipped).
- `app/build.gradle.kts` `versionName = "0.1.0-phase0"` is stale for a repo
  on WO-006.

**FIX (docs only):** one doc-sweep PR updating the five spots above. Files:
`docs/handbooks/README.md`, `README.md`,
`docs/work_orders/WO-006_Thin_Proxy_Trial_And_Voice_QA.md`,
`docs/ARCHITECTURE_BLUEPRINT.md`, `app/build.gradle.kts`.

### m-13 — `SpoilerGateContractTest` tests a hand-rolled filter, not the engine

**Evidence.** `app/src/test/.../SpoilerGateContractTest.kt` (1 test) builds
a local `List<RagChunkHit>` and filters it in the test body — it proves
nothing about `SqliteFts5RagEngine`. The real gate *is* covered at the
engine level (`SeedImportAndSpoilerGateTest.kt:112-120`, Clementine /
emberglass at Ch.1/Ch.2/Ch.3 cursors, plus FTS-injection cases at `:136-158`).

**FIX:** point the contract test at the engine (or delete it as redundant
with the seed gate test). Files:
`app/src/test/kotlin/com/sovereign/storyweaver/SpoilerGateContractTest.kt`.

### m-14 — `/v1/narrate/preview-check` doesn't validate `voice_profile_id` against the allowlist

**Evidence.** `proxy/app/main.py: narrate_preview_check` only checks
`if not req.voice_profile_id` (non-empty), while `narrate_stream`
rejects unknown voices with 400 (`unknown_voice`). Inconsistent validation
on adjacent endpoints.

**FIX:** share the `voice_ids` allowlist check in both handlers. Files:
`proxy/app/main.py`, `proxy/tests/test_proxy.py`.

### m-15 — Trial resets on factory reset (ANDROID_ID keying)

**Evidence.** `InstallUid.kt` derives the proxy uid from
`Settings.Secure.ANDROID_ID` (SHA-256, truncated to 32 hex chars). That is
stable across reinstalls (good — reinstall does not reset the trial) but
changes on factory reset, giving a fresh 10-day trial. Inherent to
device-id keying with no account; acceptable, recorded here so it is a
known property, not a surprise. No code change proposed; if Glenn wants it
closed it needs an account or a Play-licensing-backed identity (SPEC,
Glenn's call).

---

## Decision owed (not a code finding)

### D-01 — Qwen3.5-0.8B still has no pinned URL/hash on main — Glenn's decision

**Evidence.** Repo-wide search for `qwen|gguf|llama|huggingface|hf.co|0.8b`
in `app/`, `proxy/`, `schema/`, `manifests/`, `docs/`, `godot_room/`
returns **zero** code hits — the only mentions are in `docs/handbooks/README.md`
(the shared store path and the WO-005 working material) and the WO-006 doc
header (WO-005 reserved). No model URL, no SHA-256, no publisher build is
referenced anywhere in code. This is correct per the brief: **do not invent
a publisher build**. WO-005 (PR #7, draft, head `fd68cb1`) is in flight and
was not audited; the pin belongs in that WO when Glenn names the publisher
build. Recorded here as open, not as a defect.

---

## Two-TTS-paths seam (WO-004 local vs WO-005 GGUF) — verdict: unified on main, spec the third path

On main there is **one** narration path, not two: `StoryPlaybackService.kt:148-163`
builds `ttsEngine = AndroidLocalTtsNarrationEngine(...)` and then
`narrationEngine = ProxyNarrationEngine(client, entitlement, uid, fallback =
ttsEngine)`. The proxy engine falls back to local TTS on FREE/quota/offline/
upstream-failure (`ProxyNarrationEngine.kt`), and the local engine itself
falls back per-sentence to `FakeSineNarrationEngine`
(`AndroidLocalTtsNarrationEngine.kt`). No dead or duplicate TTS path exists
on main; `FakeSine` is a fallback-of-fallback, not a parallel path.

**SPEC for WO-005 unification (follow-up item):** the GGUF-directed engine
must arrive as a third `NarrationEngine` implementation selected in one
place (`StoryPlaybackService.onCreate`), not as a second call site. It is
blocked on three main-side preconditions found in this audit: (a) import
must extract `speaker_key`/`style_hint` instead of hardcoding
narrator/CALM (m-03); (b) playback must resolve `voiceProfileId` per
sentence from `book_cast_overrides` instead of the hardcoded
`narrator_warm_baritone` (m-03); (c) the model must load only from
`Documents/.Sovereign_GGUFs` (canonical per Glenn 6 Dec 22:13 CST) and
degrade to local TTS with no model present. Files:
`StoryPlaybackService.kt`, `BookContentDatabase.kt`, `EpubParser.kt`,
`ProxyNarrationEngine.kt` (selection order: GGUF-directed → proxy →
local TTS → FakeSine).

---

## Verified clean (checked, no finding)

- **Spoiler gate, client side:** `SqliteFts5RagEngine.kt` enforces
  `c.end_order <= ?` in SQL plus an in-code post-filter; `immediateContext`
  uses `global_order <= ?`; engine-level tests cover Clementine/emberglass
  at Ch.1/Ch.2/Ch.3 cursors and FTS-injection strings
  (`SeedImportAndSpoilerGateTest.kt:112-158`). `VoiceQaCoordinator`
  refuses zero-evidence questions locally with no network call, caps
  sessions at 4 turns, resets after >20 sentences of cursor advance, and
  `SpoilerVerifier` replaces any reply with a cited order past the cursor.
  `futureEntities` **is** wired in production (`MainActivity.kt:148-150`
  → `BookContentDatabase.futureEntityNames`) — but see M-07: the table it
  reads is always empty.
- **No live user-visible spoiler leak** through narration, Q&A, director
  cues (mood only, m-10), library listing, or the proxy mock (closed-world
  extractive, excerpts only).
- **Two-DB split:** no `ATTACH`, no cross-DB SQL anywhere; WAL +
  `busy_timeout = 5000` + `foreign_keys = ON` on both DBs
  (`DatabaseFactory.kt: openDatabase`); schemas byte-identical between
  `schema/` and `assets/schema/` (parity guarded by `SchemaInitTest`).
- **Zero-key:** own grep for `sk-…|xi-api-key|AIza…|api_key|password|Bearer`
  across `app/` + `proxy/` returns zero hits; only endpoint in code is the
  `.invalid` placeholder (M-05). `allowBackup=false`; cleartext denied
  globally in `network_security_config.xml` except loopback
  (`127.0.0.1`/`localhost`/`10.0.2.2`); `ProxyClient` enforces
  TLS-or-loopback (`isSecureOrLoopback`).
- **SAF-only:** no `MANAGE_EXTERNAL_STORAGE`, no `Environment` external
  paths, no `/sdcard` or `/storage/emulated` references in code; imports go
  through `contentResolver` → `cacheDir` temp (deleted in `finally`) →
  `filesDir/books/<bookId>/`; CBZ pages streamed per entry.
- **GGUF path:** zero code references to any GGUF/root path; the Documents
  canonical path appears only in handbook docs, matching Glenn's call.
- **Godot room:** pin `org.godotengine:godot:4.7.2.stable`
  (`app/build.gradle.kts`); `.pck` STORED via `androidResources.noCompress
  += "pck"`; pack is 12,708 bytes at
  `app/src/main/assets/sovereign_room.pck`; `--main-pack
  res://sovereign_room.pck` (`StoryWeaverGodotFragment.kt`); single-mount
  guard (`engineInitAttempted`, process-level, reuse-not-re-add);
  `RoomModeSelector` 3 GiB threshold; GLES3, 30 FPS
  (`godot_room/project.godot`).
- **16 KB:** `useLegacyPackaging = false`, arm64-v8a only, Godot 4.7.2
  measured `0x4000` (per build comment; not re-measured in this audit —
  the APK itself was not built here).
- **Tests as claimed:** 46 `@Test` in `app/src/test/` (7+7+5+1+8+10+8)
  matches README "46/46"; pytest 11 functions = 12 cases (parametrize at
  `test_proxy.py:89-90`) matches "12/12".
- **Handbooks:** 7 of 20 placed on main (7 PDFs + index in
  `docs/handbooks/`, verified from the recursive tree).
- **Dead code / stubs:** no `TODO`/`FIXME`/`XXX` markers in `app/` or
  `proxy/`; every interface in `Contracts.kt` has a production
  implementation on main (`NarrationEngine` ×3 incl. fallback chain,
  `DirectorEngine` → `RuleBasedMoodDirector`, `AudioMixerEngine` →
  `ThreeBusAudioMixer`, `SpoilerSafeRagEngine` →
  `SqliteFts5RagEngine`, `VirtualRoomBridge` ×2, `EntitlementProvider` →
  `ProxyEntitlementProvider`, `BookImporter` → `SafBookImporter`).
  The debug trial toggle is `BuildConfig.DEBUG`-gated
  (`MainActivity.kt:606`).
- **CI status on the audited head:** `gates` check-run on push `8eab380`
  is completed/success — green, but thin (M-08).
- **Keystore fields** in `godot_room/export_presets.cfg` verified EMPTY
  (emptiness check only, no values read or reproduced).

## Out of scope / not re-verified here

- PR diffs #7/#9/#10/#11 (in-flight only; REA copy A1/D1 content lives in
  `~/workspace/storyweaver/copy-*/`, not on main).
- APK build / device legs (no Android SDK build run in this audit; README
  device claims taken as stated, except where code contradicts them — M-01).
- 16 KB ELF alignment of the built APK (build comment only, not
  re-measured).
- REA §11 invariant conflicts are adopted as constraints in this audit
  (two-DB split, FTS5 barrier, zero-key, 16 KB, SAF-only, Documents GGUF
  store); nothing in the REA not-copied list (§12) was found copied into
  main.
