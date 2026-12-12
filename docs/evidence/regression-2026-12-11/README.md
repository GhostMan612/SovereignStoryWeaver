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

