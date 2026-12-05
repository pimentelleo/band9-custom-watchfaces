"""
Reproducible build script for Band 9 Active Clean-Room ARMv8-M Watchface Engine (app.so).
Compiles band9_engine.c -> band9_engine_app.so and copies it to app/src/main/assets/band9_engine_app.so.
"""

import os
import pathlib
import shutil
import subprocess
import sys


def find_ndk_bin() -> pathlib.Path:
    local_app = os.environ.get("LOCALAPPDATA", r"C:\Users\pimen\AppData\Local")
    ndk_root = pathlib.Path(local_app) / "Android" / "Sdk" / "ndk"
    versions = sorted(ndk_root.iterdir(), reverse=True)
    for v in versions:
        cand = v / "toolchains" / "llvm" / "prebuilt" / "windows-x86_64" / "bin"
        if (cand / "clang.exe").exists():
            return cand
    raise FileNotFoundError(f"Android NDK clang not found under {ndk_root}")


def build():
    eng = pathlib.Path(__file__).resolve().parent
    repo = eng.parent
    ndk = find_ndk_bin()

    clang   = str(ndk / "clang.exe")
    lld     = str(ndk / "ld.lld.exe")
    strip   = str(ndk / "llvm-strip.exe")
    readelf = str(ndk / "llvm-readelf.exe")

    c_src  = str(eng / "band9_engine.c")
    ld_scr = str(eng / "engine.ld")
    obj    = str(eng / "band9_engine.o")
    so_raw = str(eng / "band9_engine_raw.so")
    so_out = eng / "band9_engine_app.so"

    subprocess.check_call([
        clang,
        "--target=thumbv8m.main-none-eabi",
        "-mcpu=cortex-m33",
        "-mfpu=fpv5-sp-d16",
        "-mfloat-abi=hard",
        "-fPIC", "-fno-plt",
        "-mno-unaligned-access",
        "-falign-functions=4",
        "-Oz", "-fno-builtin",
        "-fno-exceptions", "-fno-asynchronous-unwind-tables", "-fno-unwind-tables",
        "-fvisibility=hidden",
        "-Wall", "-Wextra", "-Werror",
        "-c", c_src, "-o", obj,
    ])

    subprocess.check_call([
        lld, "-shared", "-T", ld_scr,
        "--hash-style=sysv",
        "-z", "max-page-size=4", "-z", "common-page-size=4",
        "-z", "combreloc", "-z", "norelro",
        "--no-undefined-version", "--allow-shlib-undefined",
        "--gc-sections", "--strip-debug",
        obj, "-o", so_raw,
    ])

    subprocess.check_call([strip, "--strip-unneeded", "-o", str(so_out), so_raw])

    # Remove intermediate artifacts
    for tmp in (obj, so_raw):
        pathlib.Path(tmp).unlink(missing_ok=True)

    # Sanity-check ELF invariants via readelf
    dyn_out = subprocess.check_output([readelf, "-d", "-r", str(so_out)], text=True)
    assert "JUMP_SLOT" not in dyn_out, "ERROR: R_ARM_JUMP_SLOT found!"
    assert "JMPREL" not in dyn_out, "ERROR: DT_JMPREL found!"
    assert "PLTGOT" not in dyn_out, "ERROR: DT_PLTGOT found!"

    size = so_out.stat().st_size
    print(f"Built {so_out.name}: {size} bytes (0x{size:x}), 0 PLT, 0 JUMP_SLOT.")

    # Copy to Android assets
    assets_dir = repo / "app" / "src" / "main" / "assets"
    assets_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(so_out, assets_dir / "band9_engine_app.so")
    print(f"Copied to {assets_dir / 'band9_engine_app.so'}")


if __name__ == "__main__":
    build()
