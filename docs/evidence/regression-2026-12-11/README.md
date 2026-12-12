# Device regression (11 Dec 2026, B160V `7040016025040287`)

WO-008-exit-criteria-style smoke on the current debug build.

| Leg | Result |
|---|---|
| Cold launch (no crash) | PASS |
| Free reading without sign-in | PASS |
| Comic guided panel view | PASS - Panel 6 of 8, Page 3 (`b160v_comic_guided.png`) |
| 3-bus narration (play/pause, NARRATING state) | PASS |
| Clean logcat | PASS - see `logcat_findings.txt` |
| Godot room mount | NOT RUN - B160V is the Compose-fallback device; Moto G not attached |
| Spoiler-safe Q&A via proxy | NOT RUN - proxy requires a Google ID token on device (no OAuth client id configured) |


## Moto G 2025 (`ZT4222BMWN`) - added later

| Leg | Result |
|---|---|
| Godot 4 room mount | PASS - reader status line shows `Room: sci_fi_deck (Godot 4 room)`, then `cozy_hearth (Godot 4 room)` after the preset switch (`moto_g_godot_sci_fi_deck.png`, `moto_g_godot_cozy_hearth.png`) |
| Preset switch | PASS - sci_fi_deck -> cozy_hearth via the Room sheet |
| Authenticated Q&A via proxy | NOT RUN - needs a Google ID token on device (OAuth client id not configured) |

