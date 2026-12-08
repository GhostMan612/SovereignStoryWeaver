# WO-008 Remediation Evidence

Hostile audit: `docs/audit/HOSTILE_AUDIT_REPORT.md` (H1, M1–M4, L1–L4).
This file records the re-verification of every fix on the merged tree.

## Gates (local, merged tree)

| Gate | Result |
|---|---|
| `pytest proxy/tests/` | 19 passed |
| `./gradlew testDebugUnitTest` | 378/378 (incl. 3 new WO-008 negatives) |
| `./gradlew assembleDebug` | BUILD SUCCESSFUL |
| `./gradlew assembleRelease` | BUILD SUCCESSFUL (R8 minify) |
| ELF/pck (`scripts/check_elf_alignment.py`, both APKs) | 12/12 `.so` LOAD ≥ 0x4000; pck STORED; 0 failures |
| Release DEX scan | `requestVoiceTurn` present (H1 fixed); secret patterns clean |
| Repo/dex secret scan | clean (source `app/`+`godot_room/`, debug+release dex) |
| Network config | release: cleartext=false only; debug: + loopback (aapt2-verified) |

## Fixes landed

- **H1** `app/proguard-rules.pro`: keeps for `StoryWeaverGodotPlugin` /
  `StoryWeaverGodotFragment` (`@UsedByGodot` members), `StoryPlaybackService`,
  bundled-SQLite JNI names.
- **M1/L2** `FileComicPageStore.storePage`: extension whitelist
  (`CbzParser.IMAGE_EXTENSIONS`), `.tmp` staging + atomic rename publish.
- **M2** caps: SAF temp copy ≤ 512 MB; CBZ ≤ 2000 pages, ≤ 64 MB/page,
  ≤ 1 GB extracted (EPUB/TXT caps pre-existing via m-05).
- **M3** CI: JDK 21 + `testDebugUnitTest` + `assembleDebug` + committed
  `scripts/check_elf_alignment.py` (ELF + pck-STORED).
- **M4** README + blueprint reconciled to shipped code (formats, handbooks
  in `docs/handbooks/`, ML Kit not LiteRT, sqlite-vec marked roadmap).
- **L1** network config split: strict main (release), loopback debug
  override under `app/src/debug/res/xml/`.
- **L3/L4** accepted as documented in the audit (in-memory entitlement
  store seam; hashed-uid access log note).

## Device leg

- B160V (`7040016025040287`): debug + signed-release smoke — cold launch,
  folder sheet dismissed, reader renders, Library → `panelcomic` guided
  panel renders (release: Panel 6 of 8 · Page 3, persisted state), Room
  sheet opens, zero `FATAL EXCEPTION` / `UnsatisfiedLinkError` in logcat.
  Screenshots: `b160v_release_room.png`, `b160v_release_comic.png`.
- Moto G 2025 (`ZT4222BMWN`): **not attached** — leg flagged missing per
  handset protocol (prior WO gates cover this device).
