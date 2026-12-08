# LAME MP3 encoder — registered separate component (NOT linked)

**Status: registered, not integrated.** No LAME code is in this repo and
nothing in the app links to it. This directory records the component
decision from REA pass 2 so a future MP3-export step starts from a
verified license instead of re-litigating it.

## Upstream

- Project: LAME (LAME Ain't an MP3 Encoder), https://lame.sourceforge.io
- Version referenced: **3.100**
- License: **GNU Library General Public License, version 2**
  (LGPL-2.0; see `COPYING` in this directory — the verbatim license
  text, fetched from the LAME source mirror 8 Dec 2026). LAME 3.100 is
  licensed LGPL-2.0-or-later per the project's licensing statement and
  the Librera `licenses.html` table REA pass 2 read live; the `COPYING`
  file itself is the LGPL-2.0 text.
- The LAME `LICENSE` file states the commercial-use terms plainly:
  link LAME as a **separate library** (`libmp3lame`), fully acknowledge
  the use with a link to the project site, and release any
  modifications to LAME itself back under the LGPL.

## Why separate, never merged

LAME is LGPL, not permissive. The REA guardrails allow it only as a
separate component: the library stays a distinct build unit (its own
CMake target / `.so`), dynamically linked, with its license notice
shipped alongside — never pasted into the app's own Kotlin/Java/C++
sources, never statically merged into the app binary in a way that
would extend LGPL terms to StoryWeaver code. Attribution lives in the
repo-root `NOTICE` (section "LAME (registered separate component)").

## Why not integrated now

- StoryWeaver's narration export (copy-B B1, `ai/LocalNarrationEngine.kt`)
  writes WAV today; pass 1 already preferred WAV / `MediaCodec` over
  adding an MP3 encoder, and nothing in the current scope needs MP3.
- Integrating LAME means: vendoring or FetchContent-pinning the LAME C
  sources as a separate CMake target, JNI glue for the encode path, a
  16 KB ELF alignment check on the resulting `libmp3lame.so` (WO-008
  gate), and an MP3-export UI decision. That is a future work item,
  not this registration.

## If a future step integrates it

1. Vendor or pin LAME 3.100 (or later) sources as a **separate**
   `third_party/lame/src/` tree with its own CMakeLists — do not move
   the sources under `app/src/main/cpp/`.
2. Build `libmp3lame.so` as its own shared library; link dynamically.
3. Keep `COPYING` + this README + the NOTICE entry with the component.
4. Verify 16 KB ELF alignment of the `.so` in the APK (CI gate).
5. Any modification to LAME itself must be released back under the
   LGPL, per the upstream LICENSE terms.
