#!/usr/bin/env python3
"""WO-008 (M3): 16 KB ELF alignment + Godot pack gate over a built APK.

Every bundled .so must have all PT_LOAD segments 0x4000-aligned (Android
15+ 16 KB page invariant), and assets/sovereign_room.pck must be present
and STORED (uncompressed) so the engine can mmap it via --main-pack.

Usage: python3 scripts/check_elf_alignment.py <apk>
Exit 0 = gate green, 1 = violations found.
"""
import struct
import sys
import zipfile

REQUIRED_ALIGN = 16384  # 0x4000


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: check_elf_alignment.py <apk>")
        return 2
    apk = sys.argv[1]
    failures = 0
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        so_names = [n for n in names if n.endswith(".so")]
        if not so_names:
            print("FAIL: no .so files found in APK")
            failures += 1
        for name in sorted(so_names):
            data = z.read(name)
            if data[:4] != b"\x7fELF":
                print(f"{name}: NOT ELF")
                failures += 1
                continue
            phoff = struct.unpack_from("<Q", data, 32)[0]
            phentsize = struct.unpack_from("<H", data, 54)[0]
            phnum = struct.unpack_from("<H", data, 56)[0]
            aligns = []
            for i in range(phnum):
                off = phoff + i * phentsize
                if struct.unpack_from("<I", data, off)[0] == 1:  # PT_LOAD
                    aligns.append(struct.unpack_from("<Q", data, off + 48)[0])
            ok = bool(aligns) and all(a >= REQUIRED_ALIGN for a in aligns)
            print(f"{name}: LOAD aligns={aligns} -> {'OK-16KB' if ok else 'FAIL'}")
            if not ok:
                failures += 1
        pck = [i for i in z.infolist() if i.filename.endswith("sovereign_room.pck")]
        if not pck:
            print("FAIL: assets/sovereign_room.pck missing from APK")
            failures += 1
        for info in pck:
            stored = info.compress_type == zipfile.ZIP_STORED
            print(f"{info.filename}: compress_type={info.compress_type} -> "
                  f"{'STORED-OK' if stored else 'FAIL (must be STORED)'}")
            if not stored:
                failures += 1
    print(f"ELF/pck gate failures={failures}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
