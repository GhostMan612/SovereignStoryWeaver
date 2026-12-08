#!/usr/bin/env python3
"""Derive the JVM-compilable main subset for run-jvm-tests.sh (L-04).

A main .kt file is JVM-compilable iff:
  1. every import is either stub-covered (see STUB_OK below) or from a
     library the harness actually provides (ALLOWED below: Kotlin
     stdlib, kotlinx-coroutines, the JDK, org.json, JUnit/Hamcrest,
     the project itself). Anything else is a Gradle-only dependency
     (jsoup, Guava, ML Kit, Godot, AndroidX, ...) and excludes the
     file — this is what caught the #60 jsoup rewrite of EpubParser,
     whose org.jsoup imports the old android-prefix blocklist let
     through, and which then hard-failed the compile instead of being
     excluded with a reason.
  2. every top-level name it references that is declared somewhere in main
     is declared in a file that is itself JVM-compilable (fixpoint: a pure
     file referencing a class that lives in an Android-only file, e.g.
     SharedGgufGrantStore -> SharedGgufStoreLogic in SharedGgufStore.kt,
     is not compilable here).

Cross-package references need an import; same-package references do not.
Names not declared anywhere in main (stdlib, kotlinx, stubs) are ignored.
Comments and string literals are stripped before scanning so KDoc mentions
do not create false edges.

Prints the included files (one per line) to stdout; excluded files with
reasons go to stderr.
"""
import re
import sys
from pathlib import Path

STUB_OK = re.compile(
    r"^import (android\.content\.(Context|ContentResolver)"
    r"|android\.database\.Cursor"
    r"|android\.net\.Uri"
    r"|android\.os\.ParcelFileDescriptor"
    r"|android\.provider\.OpenableColumns"
    r"|android\.system\.(Os|OsConstants)"
    r"|android\.util\.Log"
    r"|me\.zhanghai\.android\.libarchive\.)"
)
ALLOWED = re.compile(
    r"^(kotlin|kotlinx|java|javax|org\.json|org\.junit|org\.hamcrest"
    r"|com\.sovereign\.storyweaver)\."
)

DECL = re.compile(
    r"(?:^|[ \t])(?:(?:public|internal|private|protected|open|abstract|sealed|data"
    r"|enum|value|annotation|inner|suspend|inline|tailrec|operator|infix"
    r"|const|lateinit|vararg|actual|expect)\s+)*"
    r"(?:class|object|interface|fun|typealias|val|var)\s+([A-Za-z_][A-Za-z0-9_]*)(?![\w.<])"
)


def top_level_decls(code: str) -> set[str]:
    """Top-level declarations only: a declaration counts when its line starts
    at brace depth 0 AND paren depth 0. Constructor/data-class properties
    (``class Foo(\\n private val x``) sit at paren depth 1, and members
    inside a class/object/function body sit at brace depth > 0. Extension
    receivers (``fun Map<..>.longAt``, ``fun String.normalize``) are not
    declarations: the name must not be followed by ``.`` or ``<``."""
    decls: set[str] = set()
    braces = 0
    parens = 0
    for line in code.splitlines():
        stripped = line.strip()
        if braces == 0 and parens == 0 and stripped:
            # Scan only up to the first '(': a single-line class header
            # (``class Foo(private val context: Context)``) puts its
            # constructor params after the '(' — they are not top-level
            # declarations, but the class name before it is.
            for m in DECL.finditer(line.split("(", 1)[0]):
                decls.add(m.group(1))
        braces += line.count("{") - line.count("}")
        parens += line.count("(") - line.count(")")
        if braces < 0:
            braces = 0
        if parens < 0:
            parens = 0
    return decls
PACKAGE = re.compile(r"^package\s+([\w.]+)", re.M)
IMPORT = re.compile(r"^import\s+([\w.]+)", re.M)
IDENT = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")


def strip_code(text: str) -> str:
    text = re.sub(r"/\*.*?\*/", " ", text, flags=re.S)
    text = re.sub(r"//[^\n]*", " ", text)
    text = re.sub(r'"""(?:.|\n)*?"""', '""', text)
    text = re.sub(r'"(?:\\.|[^"\\])*"', '""', text)
    text = re.sub(r"'(?:\\.|[^'\\])'", "' '", text)
    return text


def main() -> int:
    root = Path(sys.argv[1])
    files = sorted(root.rglob("*.kt"))
    pkg_of: dict[Path, str] = {}
    imports_of: dict[Path, list[str]] = {}
    decls_of: dict[Path, set[str]] = {}
    refs_of: dict[Path, set[str]] = {}
    for f in files:
        raw = f.read_text(errors="replace")
        pkg = PACKAGE.search(raw)
        pkg_of[f] = pkg.group(1) if pkg else ""
        imports_of[f] = IMPORT.findall(raw)
        code = strip_code(raw)
        decls_of[f] = top_level_decls(code)
        # References exclude the package/import header: an import of an
        # excluded class is already handled by the import filter, and an
        # unused import must not create a dependency edge.
        body = "\n".join(
            line for line in code.splitlines()
            if not line.strip().startswith(("package ", "import "))
        )
        refs_of[f] = set(IDENT.findall(body))

    # name -> {package -> [files]} for top-level declarations
    index: dict[str, dict[str, list[Path]]] = {}
    for f, names in decls_of.items():
        for name in names:
            index.setdefault(name, {}).setdefault(pkg_of[f], []).append(f)

    def import_not_available(f: Path) -> str | None:
        """First import the JVM harness cannot provide, or None."""
        for imp in imports_of[f]:
            if STUB_OK.match("import " + imp):
                continue
            if ALLOWED.match(imp):
                continue
            return imp
        return None

    included: set[Path] = set()
    excluded_reason: dict[Path, str] = {}
    for f in files:
        missing = import_not_available(f)
        if missing is None:
            included.add(f)
        else:
            excluded_reason[f] = f"import {missing} not available on JVM harness"

    def resolve_target(f: Path, ref: str) -> Path | None:
        """The file that must be included for f's reference to ref, or None
        when the name is not declared in main (stdlib/external/stub)."""
        pkgs = index.get(ref)
        if not pkgs:
            return None
        # Explicit import wins: import a.b.C -> package a.b
        for imp in imports_of[f]:
            if imp.split(".")[-1] == ref and imp.rsplit(".", 1)[0] in pkgs:
                return pkgs[imp.rsplit(".", 1)[0]][0]
        # Same-package declaration.
        if pkg_of[f] in pkgs:
            return pkgs[pkg_of[f]][0]
        # Declared only in another package without an import: unresolvable
        # from f (would not compile) — treat the first declaration as the
        # target so the fixpoint excludes f.
        return next(iter(pkgs.values()))[0]

    changed = True
    while changed:
        changed = False
        for f in sorted(included):
            for ref in refs_of[f]:
                if ref in decls_of[f]:
                    continue
                target = resolve_target(f, ref)
                if target is not None and target not in included and target != f:
                    included.discard(f)
                    excluded_reason[f] = (
                        f"references {ref} from excluded "
                        f"{target.relative_to(root)}"
                    )
                    changed = True
                    break

    for f in sorted(included):
        print(f)
    for f, reason in sorted(excluded_reason.items()):
        print(f"EXCLUDED {f.relative_to(root)}: {reason}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
