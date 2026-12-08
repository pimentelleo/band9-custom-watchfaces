"""
Reproducible build script for Band 9 Active Experimental Pomodoro & Stopwatch ARMv8-M app.so.
Compiles band9_pomodoro.c -> band9_pomodoro_app.so and copies it to app/src/main/assets/.
"""

import os
import pathlib
import shutil
import subprocess


def find_ndk_bin() -> pathlib.Path:
    local_app = os.environ.get("LOCALAPPDATA", r"C:\Users\pimen\AppData\Local")
    ndk_root = pathlib.Path(local_app) / "Android" / "Sdk" / "ndk"
    for v in sorted(ndk_root.iterdir(), reverse=True):
        cand = v / "toolchains" / "llvm" / "prebuilt" / "windows-x86_64" / "bin"
        if (cand / "clang.exe").exists():
            return cand
    raise FileNotFoundError(f"Android NDK clang not found under {ndk_root}")


def build():
    here = pathlib.Path(__file__).resolve().parent
    repo = here.parent
    ndk = find_ndk_bin()

    clang   = str(ndk / "clang.exe")
    lld     = str(ndk / "ld.lld.exe")
    strip   = str(ndk / "llvm-strip.exe")
    readelf = str(ndk / "llvm-readelf.exe")

    c_src  = str(here / "band9_pomodoro.c")
    ld_scr = str(repo / "firmware_engine" / "engine.ld")
    obj    = str(here / "band9_pomodoro.o")
    so_raw = str(here / "band9_pomodoro_raw.so")
    so_out = here / "band9_pomodoro_app.so"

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

    for tmp in (obj, so_raw):
        pathlib.Path(tmp).unlink(missing_ok=True)

    dyn_out = subprocess.check_output([readelf, "-d", "-r", str(so_out)], text=True)
    assert "JUMP_SLOT" not in dyn_out, "ERROR: R_ARM_JUMP_SLOT found!"
    assert "JMPREL" not in dyn_out, "ERROR: DT_JMPREL found!"
    assert "PLTGOT" not in dyn_out, "ERROR: DT_PLTGOT found!"

    size = so_out.stat().st_size
    print(f"Built {so_out.name}: {size} bytes (0x{size:x}), 0 PLT, 0 JUMP_SLOT.")

    assets_dir = repo / "app" / "src" / "main" / "assets"
    assets_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(so_out, assets_dir / "band9_pomodoro_app.so")
    print(f"Copied to {assets_dir / 'band9_pomodoro_app.so'}")


if __name__ == "__main__":
    build()
