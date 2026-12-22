"""
Reproducible build script for Band 9 Active Offline 2FA (TOTP) ARMv8-M app.so.
Compiles band9_totp.c -> band9_totp_app.so, verifies strict ABI (0 PLT, 0 JUMP_SLOT,
only hardware-verified firmware imports + tp_*_map sprites), and copies to app/src/main/assets/.
"""

import os
import pathlib
import re
import shutil
import subprocess

ALLOWED_FW_IMPORTS = {
    "AMS_AppRegister", "AMS_AppUninstall", "AMS_Malloc", "AMS_FreeMem",
    "AMS_GetCurApp", "AMS_SwitchRunApp", "AMS_SwitchRunApp4",
    "UX_DialWfGetName", "UX_DialWfGetTitle", "UX_DialWfGetThumbnail",
    "ADL_GetRtcTime", "USER_GetState", "USER_24To12Hour",
    "USER_PreferencesCarpalDetachmentLockState",
    "lv_obj_create", "GUI_ObjClean", "lv_obj_set_pos", "lv_obj_set_size",
    "lv_obj_set_width", "lv_obj_align",
    "lv_obj_add_style", "lv_obj_add_flag", "lv_obj_clear_flag",
    "lv_obj_set_scrollbar_mode", "lv_obj_add_event_cb", "lv_event_get_code",
    "lv_img_create", "lv_img_set_src", "lv_img_set_src_cache_flag",
    "lv_img_set_antialias",
    "APP_GetFont", "lv_label_create", "lv_label_set_text_fmt",
    "lv_obj_set_style_text_color", "lv_obj_set_style_text_font", "lv_obj_set_style_text_align",
    "lv_style_init", "lv_style_reset",
    "lv_style_set_bg_color", "lv_style_set_bg_opa",
    "lv_style_set_border_color", "lv_style_set_border_opa", "lv_style_set_border_width",
    "lv_style_set_radius", "lv_style_set_pad_top", "lv_style_set_pad_bottom",
    "lv_style_set_pad_left", "lv_style_set_pad_right",
    "lv_timer_create", "lv_timer_del", "memset", "strcmp",
}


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

    c_src  = str(here / "band9_totp.c")
    ld_scr = str(repo / "firmware_engine" / "engine.ld")
    obj    = str(here / "band9_totp.o")
    so_raw = str(here / "band9_totp_raw.so")
    so_out = here / "band9_totp_app.so"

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

    dyn_out = subprocess.check_output([readelf, "-d", "-r", "--dyn-syms", str(so_out)], text=True)
    assert "JUMP_SLOT" not in dyn_out, "ERROR: R_ARM_JUMP_SLOT found!"
    assert "JMPREL" not in dyn_out, "ERROR: DT_JMPREL found!"
    assert "PLTGOT" not in dyn_out, "ERROR: DT_PLTGOT found!"

    # Verify exact required Actions RTOS dlmodule exports!
    assert " dlmodule_init" in dyn_out, "ERROR: missing dlmodule_init export!"
    assert " dlmodule_cleanup" in dyn_out, "ERROR: missing dlmodule_cleanup export!"
    assert " dlmodule_exit" not in dyn_out, "ERROR: wrong export name dlmodule_exit!"

    # Verify every UND symbol is strictly in hardware-verified whitelist or tp_*_map sprite!
    und_syms = []
    for line in dyn_out.splitlines():
        m = re.search(r"\bUND\s+([A-Za-z_][A-Za-z0-9_]*)\s*$", line)
        if not m:
            continue
        sym = m.group(1)
        und_syms.append(sym)
        if sym.startswith("tp_") and sym.endswith("_map"):
            continue
        assert sym in ALLOWED_FW_IMPORTS, f"FORBIDDEN/UNVERIFIED IMPORT SYMBOL: {sym}"

    size = so_out.stat().st_size
    print(f"Built {so_out.name}: {size} bytes (0x{size:x}), 0 PLT, 0 JUMP_SLOT, {len(und_syms)} verified UND syms.")

    assets_dir = repo / "app" / "src" / "main" / "assets"
    assets_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(so_out, assets_dir / "band9_totp_app.so")
    print(f"Copied to {assets_dir / 'band9_totp_app.so'}")


if __name__ == "__main__":
    build()
