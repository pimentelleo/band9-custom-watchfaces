"""
Strict Cortex-M33 Unicorn simulator for Band 9 Active Offline 2FA (TOTP) ARMv8-M mini-app v2.
Verifies:
  1. Official RFC 6238 Appendix B SHA-1 & SHA-256 test vectors in real Cortex-M33 machine code!
  2. Terminal Hacker CRT Layout B (stacked 2x 36x52 digits at y=80 and y=142) + <=5s warn + rollover!
  3. Real-world 2026 UTC-3 / UTC+9 across all 4 RTC year encodings (full/tm1900/short2000/broken0)!
  4. PBKDF2-HMAC-SHA256 + HMAC-SHA256 CTR + Encrypt-then-MAC PIN vault (4, 6, and 8-digit PINs):
       * Zero plaintext secret bytes in the compiled .bin
       * Zero live timers & zero TOTP widgets visible while locked (0% battery drain)
       * Wrong PIN rejected + progressive cooldown (2s -> 4s) + auto-stop cooldown timer
       * Correct PIN decrypts into RAM, reveals exact RFC 6238 codes, resets fail count
       * Configurable auto-lock timeout: auto_lock_sec=0 locks on on_stop; auto_lock_sec=60
         keeps unlocked within 30s sleep and auto-locks + wipes RAM on expiry (>=60s)
       * Manual [LCK] header tap locks & wipes RAM immediately
       * Long-press anywhere opens "dial" without triggering click; 0 unaligned & 0 leaks!
"""

import datetime
import hashlib
import hmac
import pathlib
import struct
import sys

from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_MODE_MCLASS, UC_HOOK_CODE, UC_HOOK_MEM_READ, UC_HOOK_MEM_WRITE
from unicorn.arm_const import (
    UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3,
    UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_PC,
)

REPO = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO / "firmware_engine"))
import verify_engine as ve  # noqa: E402

SPRITE_SPECS = [
    ("tp_preview", 124, 222),
    *[(f"tp_big_{d}", 36, 52) for d in range(10)],
    *[(f"tp_warn_{d}", 36, 52) for d in range(10)],
    *[(f"tp_sm_{d}", 9, 13) for d in range(10)],
    *[(f"tp_batt_{b}", 22, 12) for b in range(3)],
    ("tp_padlock", 48, 58),
    ("tp_cover_lbl", 136, 48),
    ("tp_unlock_lbl", 132, 22),
    *[(f"tp_kdig_{d}", 20, 28) for d in range(10)],
    ("tp_kdel_lbl", 38, 14),
    ("tp_kok_lbl", 28, 14),
    ("tp_pin_msg_prompt", 156, 16),
    ("tp_pin_msg_err", 156, 16),
    ("tp_pin_msg_wait", 104, 16),
    ("tp_lck_lbl", 34, 12),
    ("tp_totp_tag", 56, 10),
    ("tp_next_lbl", 46, 14),
    ("tp_nav_prev", 44, 16),
    ("tp_nav_next", 44, 16),
    ("tp_s_lbl", 7, 10),
]
assert len(SPRITE_SPECS) == 58

MAGIC_WFT9 = 0x39544657
MAGIC_IDT9 = 0x39544449
VAULT_PAYLOAD_BYTES = 8 * 88  # 704B = 22 * 32B (includes encrypted 20B ASCII label per account!)

KEY_COORDS = {
    "1": (2, 31),  "2": (59, 31),  "3": (116, 31),
    "4": (2, 103), "5": (59, 103), "6": (116, 103),
    "7": (2, 175), "8": (59, 175), "9": (116, 175),
    "DEL": (2, 247), "0": (59, 247), "OK": (116, 247),
}
UNLOCK_CTA_COORD = (10, 198)
LOCK_HDR_COORD = (56, 2)


def py_totp(secret: bytes, unix_utc: int, period: int = 30, algo: str = "sha1") -> int:
    counter = unix_utc // period
    msg = struct.pack(">Q", counter)
    h = hmac.new(secret, msg, hashlib.sha256 if algo == "sha256" else hashlib.sha1).digest()
    off = h[-1] & 0x0F
    code = struct.unpack(">I", h[off:off + 4])[0] & 0x7FFFFFFF
    return code % 1_000_000


def encrypt_vault_payload(
    plaintext704: bytes,
    pin: str,
    salt16: bytes,
    account_count: int,
    auto_lock_sec: int,
    kdf_iterations: int,
) -> tuple[bytes, bytes]:
    assert len(plaintext704) == VAULT_PAYLOAD_BYTES and len(salt16) == 16
    master = hashlib.pbkdf2_hmac("sha256", pin.encode("ascii"), salt16, kdf_iterations, dklen=32)
    enc_key = hmac.new(master, b"B9TOTP-ENC-v2", hashlib.sha256).digest()
    mac_key = hmac.new(master, b"B9TOTP-MAC-v2", hashlib.sha256).digest()

    ct = bytearray(VAULT_PAYLOAD_BYTES)
    for blk in range(VAULT_PAYLOAD_BYTES // 32):
        ks = hmac.new(enc_key, salt16 + struct.pack(">I", blk), hashlib.sha256).digest()
        base = blk * 32
        for j in range(32):
            ct[base + j] = plaintext704[base + j] ^ ks[j]

    aad = salt16 + struct.pack("<BHH", account_count, auto_lock_sec, kdf_iterations)
    tag = hmac.new(mac_key, aad + bytes(ct), hashlib.sha256).digest()[:16]
    return bytes(ct), tag


def find_u32_pair(buf: bytearray, a: int, b: int) -> int:
    for off in range(0, len(buf) - 8, 4):
        v0, v1 = struct.unpack_from("<II", buf, off)
        if v0 == a and v1 == b:
            return off
    raise RuntimeError(f"Pair ({hex(a)}, {hex(b)}) not found")


def patch_totp_app_so(
    app_so: bytes,
    accounts: list[tuple[bytes, int, int]],
    utc_offset_sec: int = 0,
    fallback_year: int = 2026,
    face_id: int = 78,
    pin: str | None = None,
    auto_lock_sec: int = 60,
    kdf_iterations: int = 2048,
    salt16: bytes = b"\x11\x22\x33\x44\x55\x66\x77\x88\x99\xAA\xBB\xCC\xDD\xEE\xFF\x01",
    labels: list[str] | None = None,
) -> tuple[bytes, bytes]:
    app = bytearray(app_so)
    cfg_off = find_u32_pair(app, MAGIC_WFT9, 3)
    ams_name = f"dial_{face_id:02d}".encode("ascii")[:15]
    app[cfg_off + 0x08:cfg_off + 0x18] = ams_name.ljust(16, b"\x00")

    flags = 1 if pin else 0
    struct.pack_into(
        "<iHBBHH",
        app, cfg_off + 0x38,
        utc_offset_sec, fallback_year, len(accounts), flags,
        auto_lock_sec, kdf_iterations if pin else 0,
    )
    app[cfg_off + 0x44:cfg_off + 0x48] = b"\x00" * 4

    plain = bytearray(VAULT_PAYLOAD_BYTES)
    for i, (sec, algo, period) in enumerate(accounts):
        base = i * 88
        plain[base:base + 64] = sec[:64].ljust(64, b"\x00")
        struct.pack_into("<BBBB", plain, base + 64, len(sec), algo, period, 6)
        lbl = (labels[i] if labels and i < len(labels) else f"ACC{i+1}").encode("ascii")[:19]
        plain[base + 68:base + 88] = lbl.ljust(20, b"\x00")

    if pin:
        ct, tag = encrypt_vault_payload(bytes(plain), pin, salt16, len(accounts), auto_lock_sec, kdf_iterations)
        app[cfg_off + 0x48:cfg_off + 0x58] = salt16
        app[cfg_off + 0x58:cfg_off + 0x68] = tag
        app[cfg_off + 0x68:cfg_off + 0x68 + VAULT_PAYLOAD_BYTES] = ct
    else:
        app[cfg_off + 0x48:cfg_off + 0x68] = b"\x00" * 32
        app[cfg_off + 0x68:cfg_off + 0x68 + VAULT_PAYLOAD_BYTES] = plain

    id_off = find_u32_pair(app, MAGIC_IDT9, len(SPRITE_SPECS))
    sprites = []
    for i, (name, w, h) in enumerate(SPRITE_SPECS):
        blob = bytes([0xAA, 0xBB, 0xCC, 0xDD]) * 4
        hdr = 25 | (w << 10) | (h << 21)
        struct.pack_into("<II", app, id_off + 8 + i * 12, hdr, len(blob))
        sprites.append((name, w, h, blob))
    res_so = ve.build_clean_resource_so(sprites)
    return bytes(app), res_so


def make_rtc_from_utc(unix_utc: int, utc_offset_sec: int, year_mode: str = "full") -> tuple:
    dt = datetime.datetime.fromtimestamp(unix_utc + utc_offset_sec, tz=datetime.timezone.utc)
    wday = (dt.weekday() + 1) % 7
    if year_mode == "full":
        y = dt.year
    elif year_mode == "tm1900":
        y = dt.year - 1900
    elif year_mode == "short2000":
        y = dt.year - 2000
    elif year_mode == "broken0":
        y = 0
    else:
        raise ValueError(year_mode)
    return (dt.second, dt.minute, dt.hour, wday, dt.day, dt.month, y)


def simulate_totp_bin(
    bin_data: bytes,
    label: str,
    check_rfc: bool = False,
    expected_pin: str | None = None,
    expected_accounts: list[tuple[bytes, int, int]] | None = None,
):
    print(f"\n================ SIMULATING 2FA TOTP v2: {label} ================")
    assert struct.unpack_from("<I", bin_data, 0)[0] == 0x1234ABCD
    app_crc, app_off, app_sz = struct.unpack_from("<III", bin_data, 0x100)
    res_crc, res_off, res_sz = struct.unpack_from("<III", bin_data, 0x14C)
    app_so = bin_data[app_off:app_off + app_sz]
    res_so = bin_data[res_off:res_off + res_sz]
    assert ve.crc16_xmodem(app_so) == app_crc
    assert ve.crc16_xmodem(res_so) == res_crc

    cfg_off = find_u32_pair(bytearray(app_so), MAGIC_WFT9, 3)
    utc_off, fb_year, acc_cnt, flags, auto_lock_sec, kdf_iters = struct.unpack_from("<iHBBHH", app_so, cfg_off + 0x38)
    pin_protected = (flags & 1) != 0

    if pin_protected:
        assert expected_pin is not None and expected_accounts is not None
        for sec, _, _ in expected_accounts:
            assert sec[:10] not in bin_data, "SECURITY FAILURE: Plaintext TOTP secret leaked into .bin!"
        baked_accounts = expected_accounts
    else:
        baked_accounts = []
        for i in range(acc_cnt):
            b = cfg_off + 0x68 + i * 88
            sec_len, algo, period, digits = struct.unpack_from("<BBBB", app_so, b + 64)
            baked_accounts.append((app_so[b:b + sec_len], algo, period))

    # Work around Unicorn 2.x QEMU TCG bug where UC_HOOK_MEM_* skips the instruction after a
    # 32-bit Thumb-2 memory op straddling a 1 KB (0x400) page boundary (address % 0x400 == 0x3fe).
    app_map_base = 0x20000000
    app_base = app_map_base
    e_phoff = struct.unpack_from("<I", app_so, 28)[0]
    p_filesz0 = struct.unpack_from("<I", app_so, e_phoff + 16)[0]
    for shift in range(0, 0x400, 4):
        bad = False
        for off in range(0, p_filesz0 - 2, 2):
            pos = (shift + off) & 0x3FF
            hw = struct.unpack_from("<H", app_so, off)[0]
            # Avoid Unicorn/QEMU TCG 1KB TB-split bugs on 32-bit Thumb-2 insns & IT blocks
            if pos == 0x3FE and (hw & 0xF800) in (0xE800, 0xF000, 0xF800):
                bad = True
                break
            if pos >= 0x3F4 and (hw & 0xFF00) == 0xBF00 and (hw & 0x000F) != 0:
                bad = True
                break
        if not bad:
            app_base = app_map_base + shift
            break
    res_base = 0x20080000
    stub_base = 0x20100000
    heap_base = 0x20200000
    stack_top = 0x203FF000
    sentinel_lr = 0x201F0001

    mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB | UC_MODE_MCLASS)
    mu.mem_map(app_map_base, 0x00080000)
    mu.mem_map(res_base,     0x00080000)
    mu.mem_map(stub_base,    0x00100000)
    mu.mem_map(heap_base,    0x00200000)
    mu.mem_write(app_map_base, b"\xA5" * 0x00080000)

    id_off = find_u32_pair(bytearray(app_so), MAGIC_IDT9, len(SPRITE_SPECS))
    dsc_base_vaddr = app_base + id_off + 8
    dsc_addr_to_idx = {dsc_base_vaddr + i * 12: i for i in range(len(SPRITE_SPECS))}

    fw_names = [
        "AMS_AppRegister", "AMS_AppUninstall", "AMS_Malloc", "AMS_FreeMem",
        "AMS_GetCurApp", "AMS_SwitchRunApp", "AMS_SwitchRunApp4",
        "UX_DialWfGetName", "UX_DialWfGetTitle", "UX_DialWfGetThumbnail",
        "ADL_GetRtcTime", "USER_GetState", "USER_24To12Hour",
        "USER_PreferencesCarpalDetachmentLockState", "APP_GetFont",
        "lv_obj_create", "GUI_ObjClean", "lv_obj_set_pos", "lv_obj_set_size",
        "lv_obj_set_width", "lv_obj_align",
        "lv_obj_add_style", "lv_obj_add_flag", "lv_obj_clear_flag",
        "lv_obj_set_scrollbar_mode", "lv_obj_add_event_cb", "lv_event_get_code",
        "lv_img_create", "lv_img_set_src", "lv_img_set_src_cache_flag",
        "lv_img_set_antialias",
        "lv_label_create", "lv_label_set_text_fmt",
        "lv_obj_set_style_text_color", "lv_obj_set_style_text_font", "lv_obj_set_style_text_align",
        "lv_style_init", "lv_style_reset",
        "lv_style_set_bg_color", "lv_style_set_bg_opa",
        "lv_style_set_border_color", "lv_style_set_border_opa", "lv_style_set_border_width",
        "lv_style_set_radius", "lv_style_set_pad_top", "lv_style_set_pad_bottom",
        "lv_style_set_pad_left", "lv_style_set_pad_right",
        "lv_timer_create", "lv_timer_del", "memset", "strcmp",
    ]
    stubs = {}
    stub_to_name = {}
    for i, nm in enumerate(fw_names):
        addr = stub_base + i * 4
        mu.mem_write(addr, b"\x70\x47\x00\xbf")
        stubs[nm] = addr | 1
        stub_to_name[addr] = nm
    mu.mem_write(sentinel_lr & ~1, b"\x00\xbf\x00\xbf")

    res_syms = ve.load_elf_phdr_only(mu, res_so, res_base, {})
    assert len(res_syms) == len(SPRITE_SPECS) * 2, f"Expected {len(SPRITE_SPECS)*2} symbols in resource.so, got {len(res_syms)}"
    app_syms = ve.load_elf_phdr_only(mu, app_so, app_base, {**res_syms, **stubs})

    unaligned = []
    def mem_hook(uc, access, address, size, value, _):
        if size > 1 and (address % size) != 0:
            unaligned.append((hex(uc.reg_read(UC_ARM_REG_PC)), hex(address), size))
    mu.hook_add(UC_HOOK_MEM_READ | UC_HOOK_MEM_WRITE, mem_hook)

    state = {
        "heap_ptr": heap_base + 0x1000,
        "live_allocs": set(),
        "live_timers": {},
        "objs": {},
        "next_obj_id": 0x100,
        "app_info_ptr": 0,
        "cur_app_ptr": heap_base + 0x100,
        "user_state_addr": heap_base + 0x200,
        "rtc": make_rtc_from_utc(1_796_742_005, utc_off, "full"),
        "evt_code": 0,
        "switched_apps": [],
        "insns": 0,
        "in_timer_cb": False,
        "app_root_oid": 0,
        "runtime_app_root_cleans": 0,
    }
    home_str = heap_base + 0x80
    mu.mem_write(home_str, b"home\x00")
    mu.mem_write(state["cur_app_ptr"] + 0x0C, struct.pack("<I", home_str))
    mu.mem_write(state["user_state_addr"] + 0x3e, bytes([88]))
    mu.mem_write(state["user_state_addr"] + 0x16e, bytes([1]))

    def read_cstr(uc, addr):
        out = bytearray()
        while len(out) < 128:
            b = uc.mem_read(addr + len(out), 1)[0]
            if b == 0:
                break
            out.append(b)
        return out.decode("ascii", "replace")

    def hook_code(uc, addr, size, _):
        state["insns"] += 1
        if addr == (sentinel_lr & ~1):
            uc.emu_stop()
            return
        if addr not in stub_to_name:
            return
        nm = stub_to_name[addr]
        r0 = uc.reg_read(UC_ARM_REG_R0)
        r1 = uc.reg_read(UC_ARM_REG_R1)
        r2 = uc.reg_read(UC_ARM_REG_R2)
        if nm == "AMS_AppRegister":
            state["app_info_ptr"] = r0
            uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm == "AMS_AppUninstall":
            uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm == "AMS_Malloc":
            p = state["heap_ptr"]
            state["heap_ptr"] = (p + r0 + 15) & ~15
            state["live_allocs"].add(p)
            uc.reg_write(UC_ARM_REG_R0, p)
        elif nm == "AMS_FreeMem":
            state["live_allocs"].discard(r0)
        elif nm == "AMS_GetCurApp":
            uc.reg_write(UC_ARM_REG_R0, state["cur_app_ptr"])
        elif nm == "AMS_SwitchRunApp":
            state["switched_apps"].append((read_cstr(uc, r0), r1))
        elif nm == "ADL_GetRtcTime":
            mu.mem_write(r0, struct.pack("<7i", *state["rtc"]) + b"\x5A" * 20)
        elif nm == "USER_GetState":
            uc.reg_write(UC_ARM_REG_R0, state["user_state_addr"])
        elif nm == "USER_24To12Hour":
            h = r0 % 12
            uc.reg_write(UC_ARM_REG_R0, 12 if h == 0 else h)
        elif nm == "USER_PreferencesCarpalDetachmentLockState":
            uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm == "APP_GetFont":
            assert r0 in (0, 1, 9), f"Unverified APP_GetFont({r0}) font ID!"
            uc.reg_write(UC_ARM_REG_R0, 0x20180000 + r0 * 16)
        elif nm in ("lv_obj_create", "lv_img_create", "lv_label_create"):
            oid = state["next_obj_id"]
            state["next_obj_id"] += 4
            # Real LVGL 8 defaults: lv_obj is CLICKABLE|SCROLLABLE|SCROLL_CHAIN; lv_img/lv_label have 0
            default_flags = (2 | 16 | 768) if nm == "lv_obj_create" else 0
            state["objs"][oid] = {
                "kind": nm,
                "parent": r0,
                "children": [],
                "pos": (0, 0),
                "size": (172, 320) if r0 == 0 else (0, 0),
                "src": 0,
                "text": "",
                "flags": default_flags,
                "cbs": [],
            }
            if r0 in state["objs"]:
                state["objs"][r0]["children"].append(oid)
            uc.reg_write(UC_ARM_REG_R0, oid)
        elif nm == "lv_label_set_text_fmt":
            fmt = read_cstr(uc, r1)
            r3 = uc.reg_read(UC_ARM_REG_R3)
            sp = uc.reg_read(UC_ARM_REG_SP)
            va_args = [r2, r3] + list(struct.unpack("<4I", bytes(uc.mem_read(sp, 16))))
            out_s = []
            ai = 0
            i = 0
            while i < len(fmt):
                if fmt[i] == "%" and i + 1 < len(fmt):
                    if fmt[i + 1] == "%":
                        out_s.append("%")
                        i += 2
                        continue
                    j = i + 1
                    while j < len(fmt) and fmt[j] in "0123456789.-+":
                        j += 1
                    spec = fmt[i:j + 1]
                    ch = fmt[j]
                    val = va_args[ai]
                    ai += 1
                    if ch == "s":
                        out_s.append(read_cstr(uc, val))
                    elif ch in ("d", "i", "u"):
                        ival = val if val < 0x80000000 else val - 0x100000000
                        out_s.append(spec.replace("u", "d") % ival)
                    else:
                        out_s.append(spec)
                    i = j + 1
                else:
                    out_s.append(fmt[i])
                    i += 1
            if r0 in state["objs"]:
                state["objs"][r0]["text"] = "".join(out_s)
        elif nm == "lv_obj_set_width":
            if r0 in state["objs"]:
                _, h = state["objs"][r0]["size"]
                state["objs"][r0]["size"] = (r1, h if h > 0 else 18)
        elif nm == "GUI_ObjClean":
            if state["in_timer_cb"] and r0 == state["app_root_oid"]:
                state["runtime_app_root_cleans"] += 1
            # Delete ONLY descendants of r0 (not r0 itself or unrelated siblings!)
            to_del = set()
            changed = True
            while changed:
                changed = False
                for oid, o in list(state["objs"].items()):
                    if oid not in to_del and (o["parent"] == r0 or o["parent"] in to_del):
                        to_del.add(oid)
                        changed = True
            for oid in to_del:
                state["objs"].pop(oid, None)
            if r0 in state["objs"]:
                state["objs"][r0]["children"] = [c for c in state["objs"][r0]["children"] if c not in to_del]
        elif nm == "lv_obj_set_pos":
            if r0 in state["objs"]:
                state["objs"][r0]["pos"] = (r1, r2)
        elif nm == "lv_obj_set_size":
            if r0 in state["objs"]:
                state["objs"][r0]["size"] = (r1, r2)
        elif nm == "lv_obj_add_flag":
            if r0 in state["objs"]:
                state["objs"][r0]["flags"] |= r1
        elif nm == "lv_obj_clear_flag":
            if r0 in state["objs"]:
                state["objs"][r0]["flags"] &= ~r1
        elif nm == "lv_obj_add_event_cb":
            if r0 in state["objs"]:
                state["objs"][r0]["cbs"].append((r1, r2))
        elif nm == "lv_event_get_code":
            uc.reg_write(UC_ARM_REG_R0, state["evt_code"])
        elif nm == "lv_img_set_src":
            assert r0 != 0 and r1 != 0, f"NULL pointer passed to lv_img_set_src({hex(r0)}, {hex(r1)})!"
            if r0 in state["objs"]:
                state["objs"][r0]["src"] = r1
        elif nm == "lv_timer_create":
            assert not state["in_timer_cb"], "SAFETY VIOLATION: lv_timer_create called inside timer callback!"
            tid = 0x5000 + len(state["live_timers"]) * 4
            state["live_timers"][tid] = (r0, r1)
            uc.reg_write(UC_ARM_REG_R0, tid)
        elif nm == "lv_timer_del":
            assert not state["in_timer_cb"], "SAFETY VIOLATION: lv_timer_del called inside timer callback!"
            state["live_timers"].pop(r0, None)
        elif nm == "memset":
            uc.mem_write(r0, bytes([r1 & 0xFF]) * r2)
            uc.reg_write(UC_ARM_REG_R0, r0)
        elif nm == "strcmp":
            a, b = read_cstr(uc, r0), read_cstr(uc, r1)
            uc.reg_write(UC_ARM_REG_R0, 0 if a == b else 1)

    mu.hook_add(UC_HOOK_CODE, hook_code)

    def call(fn_addr, *args, max_insns=2_000_000):
        for idx, val in enumerate(args):
            mu.reg_write([UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3][idx], val & 0xFFFFFFFF)
        mu.reg_write(UC_ARM_REG_SP, stack_top)
        mu.reg_write(UC_ARM_REG_LR, sentinel_lr)
        before = state["insns"]
        mu.emu_start(fn_addr | 1, sentinel_lr & ~1, count=max_insns)
        assert mu.reg_read(UC_ARM_REG_PC) == (sentinel_lr & ~1), (
            f"Call {hex(fn_addr)} hit instruction cap ({max_insns}) at PC={hex(mu.reg_read(UC_ARM_REG_PC))}"
        )
        return mu.reg_read(UC_ARM_REG_R0), state["insns"] - before

    def is_obj_effectively_visible(oid: int) -> bool:
        cur = oid
        while cur in state["objs"]:
            o = state["objs"][cur]
            if o["flags"] & 1:  # LV_OBJ_FLAG_HIDDEN
                return False
            cur = o["parent"]
        return True

    def hit_test_point(px: int, py: int, oid: int | None = None, ox: int = 0, oy: int = 0) -> int | None:
        """Real z-order + bounding-box + CLICKABLE ancestor hit-test matching Band 9 Active LVGL."""
        if oid is None:
            oid = state["app_root_oid"]
        if oid not in state["objs"]:
            return None
        o = state["objs"][oid]
        if o["flags"] & 1:  # HIDDEN
            return None
        # Band 9 Active LVGL prunes touch hit-testing on non-clickable container ancestors!
        if oid != state["app_root_oid"] and o["kind"] == "lv_obj_create" and not (o["flags"] & 2):
            return None
        ax = ox + o["pos"][0]
        ay = oy + o["pos"][1]
        w, h = o["size"]
        if not (ax <= px < ax + w and ay <= py < ay + h):
            return None
        for child in reversed(o["children"]):
            hit = hit_test_point(px, py, child, ax, ay)
            if hit is not None:
                return hit
        if o["flags"] & 2:  # LV_OBJ_FLAG_CLICKABLE
            return oid
        return None

    def flush_rebuild_timers():
        state["in_timer_cb"] = True
        try:
            for tid, (cb, _) in list(state["live_timers"].items()):
                call(cb, tid)
        finally:
            state["in_timer_cb"] = False

    def tick_at(unix_utc: int, year_mode: str = "full"):
        state["rtc"] = make_rtc_from_utc(unix_utc, utc_off, year_mode)
        flush_rebuild_timers()

    def active_screen_mode() -> str:
        cover_vis = False
        pin_vis = False
        totp_vis = False
        for oid, o in state["objs"].items():
            if not is_obj_effectively_visible(oid):
                continue
            if o["pos"] == UNLOCK_CTA_COORD and o["cbs"]:
                cover_vis = True
            if o["pos"] == KEY_COORDS["1"] and o["cbs"]:
                pin_vis = True
            if o["pos"] == (18, 79) and o["kind"] == "lv_img_create":
                totp_vis = True
        active = [nm for nm, v in (("cover", cover_vis), ("keypad", pin_vis), ("totp", totp_vis)) if v]
        assert len(active) == 1, f"Expected exactly 1 active screen, got {active}"
        return active[0]

    def count_screen_footprint() -> tuple[int, int, int]:
        n_objs = len(state["objs"])
        n_cbs = sum(len(o["cbs"]) for o in state["objs"].values())
        n_imgs = sum(1 for o in state["objs"].values() if o["kind"] == "lv_img_create")
        return n_objs, n_cbs, n_imgs

    def read_pin_ui() -> tuple[int, str, str, str]:
        dots = 0
        echo_dig = ""
        msg_txt = ""
        cd = ["", ""]
        for oid, o in state["objs"].items():
            if not is_obj_effectively_visible(oid):
                continue
            x, y = o["pos"]
            if o["kind"] == "lv_obj_create" and y == 9 and o["size"] == (10, 10):
                dots += 1
            elif o["kind"] == "lv_img_create":
                idx = dsc_addr_to_idx.get(o["src"], -1)
                if y == 7 and 21 <= idx <= 30:
                    if x == 122:
                        cd[0] = str(idx - 21)
                    elif x == 133:
                        cd[1] = str(idx - 21)
                    else:
                        echo_dig = str(idx - 21)
                elif y == 6 and idx == 49:
                    msg_txt = "DIGITE PIN (4-8)"
                elif y == 6 and idx == 50:
                    msg_txt = "PIN INVALIDO"
                elif y == 6 and idx == 51:
                    msg_txt = "AGUARDE"
        cd_str = "".join(cd)
        if msg_txt == "AGUARDE" and len(cd_str) == 2:
            msg_txt = f"AGUARDE {cd_str}s"
        return dots, echo_dig, msg_txt, cd_str

    def read_displayed_code() -> tuple[str, bool, str, str, int]:
        code_coords = ((18, 79), (68, 79), (118, 79), (18, 141), (68, 141), (118, 141))
        next_coords = ((76, 236), (87, 236), (98, 236), (116, 236), (127, 236), (138, 236))
        rem_coords  = ((135, 209), (145, 209))
        cd = ["?"] * 6
        is_warn = False
        nxt = ["?"] * 6
        rem = ["?"] * 2
        acc_idx = -1
        for oid, o in state["objs"].items():
            if not is_obj_effectively_visible(oid):
                continue
            x, y = o["pos"]
            if o["kind"] == "lv_img_create":
                idx = dsc_addr_to_idx.get(o["src"], -1)
                if (x, y) in code_coords:
                    pos = code_coords.index((x, y))
                    if 1 <= idx <= 10:
                        cd[pos] = str(idx - 1)
                    elif 11 <= idx <= 20:
                        cd[pos] = str(idx - 11)
                        is_warn = True
                elif (x, y) in next_coords and 21 <= idx <= 30:
                    nxt[next_coords.index((x, y))] = str(idx - 21)
                elif (x, y) in rem_coords and 21 <= idx <= 30:
                    rem[rem_coords.index((x, y))] = str(idx - 21)
            elif o["kind"] == "lv_label_create":
                txt = o["text"]
                if txt.startswith("["):
                    slash = txt.find("/")
                    if slash > 1:
                        acc_idx = int(txt[1:slash]) - 1
        return "".join(cd), is_warn, "".join(nxt), "".join(rem), acc_idx

    def tap_button_at(x_pos, y_pos, long_press=False, max_insns=2_000_000, event_mode="both"):
        # Hit-test using real screen point (center of expected target) through Band 9 LVGL z-order & flags!
        expected = None
        for oid, o in state["objs"].items():
            if o["pos"] == (x_pos, y_pos) and o["cbs"] and is_obj_effectively_visible(oid):
                expected = (oid, o)
                break
        assert expected is not None, f"Visible button at ({x_pos},{y_pos}) not found"
        exp_oid, exp_o = expected
        cx = x_pos + max(1, exp_o["size"][0] // 2)
        cy = y_pos + max(1, exp_o["size"][1] // 2)
        hit_oid = hit_test_point(cx, cy)
        assert hit_oid == exp_oid, (
            f"TOUCH HIT-TEST FAILED at ({cx},{cy}) for button ({x_pos},{y_pos}) oid={hex(exp_oid)}: "
            f"hit={hex(hit_oid) if hit_oid else None} (check CLICKABLE flag on button & parent containers!)"
        )
        target = state["objs"][hit_oid]
        # Verify keypad keys & their container have SCROLLABLE (16) and SCROLL_CHAIN (768) cleared!
        if (x_pos, y_pos) in KEY_COORDS.values():
            assert (target["flags"] & (16 | 768)) == 0, f"Key at ({x_pos},{y_pos}) still scrollable/chained: flags={hex(target['flags'])}"
            par = state["objs"].get(target["parent"])
            assert par and (par["flags"] & (16 | 768)) == 0, f"Keypad parent still scrollable/chained: flags={hex(par['flags']) if par else None}"
        total_insns = 0
        if event_mode in ("both", "press_only"):
            for cb, flt in target["cbs"]:
                if flt == 1:
                    state["evt_code"] = 1
                    _, ins = call(cb, 0xCAFE, max_insns=max_insns)
                    total_insns += ins
        if long_press:
            for cb, flt in target["cbs"]:
                if flt == 5:
                    state["evt_code"] = 5
                    _, ins = call(cb, 0xCAFE, max_insns=max_insns)
                    total_insns += ins
        if event_mode in ("both", "click_only"):
            for cb, flt in target["cbs"]:
                if flt == 7:
                    state["evt_code"] = 7
                    _, ins = call(cb, 0xCAFE, max_insns=max_insns)
                    total_insns += ins
        flush_rebuild_timers()
        return total_insns

    def enter_pin_and_ok(pin_str: str, now_utc: int, event_mode: str = "both") -> int:
        state["rtc"] = make_rtc_from_utc(now_utc, utc_off, "full")
        if active_screen_mode() == "cover":
            tap_button_at(*UNLOCK_CTA_COORD, event_mode=event_mode)
            assert active_screen_mode() == "keypad"
        for ch in pin_str:
            tap_button_at(*KEY_COORDS[ch], event_mode=event_mode)
        return tap_button_at(*KEY_COORDS["OK"], max_insns=25_000_000, event_mode=event_mode)

    def assert_secrets_wiped_in_ram():
        ram = bytes(mu.mem_read(app_base, 0x00010000))
        for sec, _, _ in baked_accounts:
            assert sec[:10] not in ram, "SECURITY FAILURE: Decrypted secret lingered in RAM after lock/wipe!"

    # Boot AMS lifecycle
    assert "dlmodule_init" in app_syms and "dlmodule_cleanup" in app_syms
    dl_init = app_syms["dlmodule_init"]
    dl_cleanup = app_syms["dlmodule_cleanup"]
    ret, _ = call(dl_init)
    assert ret == 0
    ops_ptr = struct.unpack("<I", mu.mem_read(state["app_info_ptr"] + 32, 4))[0]
    on_prepare, on_create, on_start, _, on_stop, on_destroy, on_event, _ = struct.unpack(
        "<8I", mu.mem_read(ops_ptr, 32)
    )
    app_struct = state["cur_app_ptr"]
    call(on_prepare, app_struct)

    # Stress-test: battery event 0x0203 BEFORE on_create -> must not dereference NULL
    evt_addr = heap_base + 0x500
    evt_payload = heap_base + 0x540
    mu.mem_write(evt_payload, bytes([0, 0, 0, 0, 77]))
    mu.mem_write(evt_addr, struct.pack("<IIII", 0, 0x0203, 5, evt_payload))
    call(on_event, evt_addr)

    base_ts = 1_796_742_010  # rem = 20s
    state["rtc"] = make_rtc_from_utc(base_ts, utc_off, "full")
    root_ret, _ = call(on_create, app_struct)
    state["app_root_oid"] = root_ret
    assert len(state["live_timers"]) == 0
    call(on_start, app_struct)
    assert len(state["live_timers"]) == 1, "Single persistent timer must start on app_on_start"

    if pin_protected:
        # 1. Locked on boot: polished CRT VAULT LOCKED cover (0 fullscreen bitmaps!)
        assert active_screen_mode() == "cover", "PIN-protected vault must start on VAULT LOCKED cover!"
        n_obj_c, n_cb_c, n_img_c = count_screen_footprint()
        assert n_obj_c <= 24 and n_cb_c <= 5 and n_img_c <= 12, f"Cover too heavy: objs={n_obj_c} cbs={n_cb_c} imgs={n_img_c}"
        assert_secrets_wiped_in_ram()

        # Tap centered [ DESBLOQUEAR ] with click_only (7U ONLY, no 1U!) -> must work on VERY FIRST tap!
        tap_button_at(*UNLOCK_CTA_COORD, event_mode="click_only")
        assert active_screen_mode() == "keypad"
        n_obj_k, n_cb_k, n_img_k = count_screen_footprint()
        assert n_obj_k <= 54 and n_cb_k <= 27 and n_img_k <= 18, f"Keypad too heavy: objs={n_obj_k} cbs={n_cb_k} imgs={n_img_k}"
        dots, echo, msg, cd = read_pin_ui()
        assert dots == 0 and echo == "" and msg == "DIGITE PIN (4-8)" and cd == ""

        # Tap DEL when empty in click_only (7U) -> returns cleanly to VAULT LOCKED cover!
        tap_button_at(*KEY_COORDS["DEL"], event_mode="click_only")
        assert active_screen_mode() == "cover"
        tap_button_at(*UNLOCK_CTA_COORD, event_mode="both")
        assert active_screen_mode() == "keypad"
        # Tap DEL when empty in press_only (1U) -> ALSO returns cleanly to VAULT LOCKED cover!
        tap_button_at(*KEY_COORDS["DEL"], event_mode="press_only")
        assert active_screen_mode() == "cover"
        tap_button_at(*UNLOCK_CTA_COORD, event_mode="both")
        assert active_screen_mode() == "keypad"
        # Hold DEL (5U) mid-entry -> clears digits and returns cleanly to VAULT LOCKED cover!
        tap_button_at(*KEY_COORDS["3"], event_mode="both")
        tap_button_at(*KEY_COORDS["DEL"], long_press=True, event_mode="click_only")
        assert active_screen_mode() == "cover"
        tap_button_at(*UNLOCK_CTA_COORD, event_mode="both")
        assert active_screen_mode() == "keypad"
        print(f"  [OK] Ultra-lean native LVGL budgets verified: cover=({n_obj_c} objs,{n_cb_c} cbs,{n_img_c} imgs), keypad=({n_obj_k} objs,{n_cb_k} cbs,{n_img_k} imgs)!")

        # 2. Test BOTH (1U+7U dedup -> ZERO double-entry!), click_only (7U), press_only (1U), repeat digit, echo & DEL
        tap_button_at(*KEY_COORDS["1"], event_mode="both")
        dots, echo, _, _ = read_pin_ui()
        assert dots == 0 and echo == "1", f"1U+7U dedup failed (double-entry?): dots={dots} echo={echo}"
        tap_button_at(*KEY_COORDS["1"], event_mode="both")  # Repeated same digit with 1U+7U!
        dots, echo, _, _ = read_pin_ui()
        assert dots == 1 and echo == "1", f"Repeated digit 1U+7U dedup failed: dots={dots} echo={echo}"
        tap_button_at(*KEY_COORDS["2"], event_mode="click_only")  # 7U ONLY!
        dots, echo, _, _ = read_pin_ui()
        assert dots == 2 and echo == "2", f"7U-only digit entry failed: dots={dots} echo={echo}"
        tick_at(base_ts + 1, "full")
        dots, echo, _, _ = read_pin_ui()
        assert dots == 3 and echo == "", f"Echo should auto-mask after 1s, got dots={dots} echo={echo}"
        assert len(state["live_timers"]) == 1, "Single persistent timer remains alive (never self-deleted!)"

        tap_button_at(*KEY_COORDS["DEL"], event_mode="click_only")
        dots, echo, _, _ = read_pin_ui()
        assert dots == 2 and echo == ""
        tap_button_at(*KEY_COORDS["DEL"], event_mode="both")
        dots, echo, _, _ = read_pin_ui()
        assert dots == 1 and echo == ""
        tap_button_at(*KEY_COORDS["OK"], event_mode="click_only")
        assert active_screen_mode() == "keypad"
        _, _, msg, _ = read_pin_ui()
        assert msg == "PIN INVALIDO", f"Expected PIN INVALIDO, got {msg!r}"
        tap_button_at(*KEY_COORDS["DEL"], event_mode="press_only")

        # 3. Test wrong PIN via 7U-only -> rejected + 2s cooldown!
        wrong = "0000" if expected_pin != "0000" else "9999"
        insns_wrong = enter_pin_and_ok(wrong, base_ts, event_mode="click_only")
        assert active_screen_mode() == "keypad", "Wrong PIN must stay locked on keypad!"
        assert_secrets_wiped_in_ram()
        dots, echo, msg, cd = read_pin_ui()
        assert dots == 0 and echo == "" and msg == "AGUARDE 02s" and cd == "02", f"Expected 2s cooldown, got msg={msg!r} cd={cd!r}"

        # Input during cooldown must be ignored
        tap_button_at(*KEY_COORDS["5"], event_mode="both")
        dots, echo, _, _ = read_pin_ui()
        assert dots == 0 and echo == "", "Digits must be ignored during active cooldown"

        # Advance 2s -> cooldown ends!
        tick_at(base_ts + 2, "full")

        # 4. Second wrong PIN via 1U+7U -> progressive 4s cooldown!
        enter_pin_and_ok(wrong, base_ts + 2, event_mode="both")
        _, _, msg, cd = read_pin_ui()
        assert msg == "AGUARDE 04s" and cd == "04", f"Expected progressive 4s cooldown, got msg={msg!r} cd={cd!r}"
        tick_at(base_ts + 6, "full")

        # 5. Correct PIN via 7U-only (proves Band 9 Active works even if 1U never fires!) -> unlocks!
        unlock_ts = base_ts + 6
        insns_ok = enter_pin_and_ok(expected_pin, unlock_ts, event_mode="click_only")
        assert active_screen_mode() == "totp", "Correct PIN (7U-only) must unlock vault!"
        _, _, n_img_t = count_screen_footprint()
        assert n_img_t <= 32, f"SCREEN_TOTP too many lv_img widgets: {n_img_t}"
        assert len(state["live_timers"]) == 1
        print(f"  [OK] PBKDF2-HMAC-SHA256 ({kdf_iters} iters) unlock in {insns_ok:,} ARM insns (~{insns_ok/96_000:.1f}ms @ 96MHz); TOTP screen uses {n_img_t} lightweight CRT micro-sprites!")

        # 6. Verify auto-lock behavior (AND 0 timers when screen sleeps!)
        if auto_lock_sec == 0:
            call(on_stop, app_struct)
            assert len(state["live_timers"]) == 0, "0 timers while screen off!"
            assert_secrets_wiped_in_ram()
            state["rtc"] = make_rtc_from_utc(unlock_ts + 1, utc_off, "full")
            call(on_start, app_struct)
            assert active_screen_mode() == "cover", "auto_lock_sec=0 must lock back to cover on screen sleep!"
            assert len(state["live_timers"]) == 1
            enter_pin_and_ok(expected_pin, unlock_ts + 2)
            assert active_screen_mode() == "totp"
            print("  [OK] auto_lock_sec=0 immediately locked & wiped RAM on screen off!")
        else:
            call(on_stop, app_struct)
            assert len(state["live_timers"]) == 0, "0 timers while screen off!"
            state["rtc"] = make_rtc_from_utc(unlock_ts + auto_lock_sec // 3, utc_off, "full")
            call(on_start, app_struct)
            assert active_screen_mode() == "totp", "Must remain unlocked before auto_lock_sec deadline!"
            assert len(state["live_timers"]) == 1

            # Simulate incoming notification destroying & recreating watchface UI before auto_lock_sec expires!
            state["rtc"] = make_rtc_from_utc(unlock_ts + auto_lock_sec // 2, utc_off, "full")
            call(on_stop, app_struct)
            call(on_destroy, app_struct)
            assert len(state["live_allocs"]) == 0 and len(state["live_timers"]) == 0
            call(on_prepare, app_struct)
            root_ret2, _ = call(on_create, app_struct)
            state["app_root_oid"] = root_ret2
            call(on_start, app_struct)
            assert active_screen_mode() == "totp", "Unlocked vault must survive notification on_destroy before timeout!"
            assert len(state["live_timers"]) == 1

            # Also verify IN-SESSION live auto-lock via timer tick (no self-delete, no app->root clean!)
            tick_at(unlock_ts + auto_lock_sec, "full")
            assert active_screen_mode() == "cover", "Live timer auto-lock must transition back to cover!"
            assert len(state["live_timers"]) == 1
            assert_secrets_wiped_in_ram()

            # Simulate notification arriving mid-PIN-entry within 20s grace window -> preserves partial PIN!
            mid_ts = unlock_ts + auto_lock_sec + 1
            state["rtc"] = make_rtc_from_utc(mid_ts, utc_off, "full")
            tap_button_at(*UNLOCK_CTA_COORD)
            assert active_screen_mode() == "keypad"
            tap_button_at(*KEY_COORDS[expected_pin[0]], event_mode="both")
            tap_button_at(*KEY_COORDS[expected_pin[1]], event_mode="both")
            state["rtc"] = make_rtc_from_utc(mid_ts + 5, utc_off, "full")
            call(on_stop, app_struct)
            call(on_destroy, app_struct)
            call(on_prepare, app_struct)
            root_ret3, _ = call(on_create, app_struct)
            state["app_root_oid"] = root_ret3
            call(on_start, app_struct)
            assert active_screen_mode() == "keypad", "Mid-PIN entry must survive notification within 20s grace!"
            dots, echo, _, _ = read_pin_ui()
            assert dots == 2 and echo == "", f"Expected 2 masked dots preserved after notification, got dots={dots} echo={echo}"
            # Finish typing remaining digits -> unlocks seamlessly!
            for ch in expected_pin[2:]:
                tap_button_at(*KEY_COORDS[ch], event_mode="both")
            tap_button_at(*KEY_COORDS["OK"], max_insns=25_000_000, event_mode="both")
            assert active_screen_mode() == "totp", "Finishing PIN after notification interruption must unlock!"

            # Test manual [LCK] header button (x=68, y=2)
            tap_button_at(*LOCK_HDR_COORD)
            assert active_screen_mode() == "cover", "Manual [LCK] tap must lock back to cover immediately!"
            assert_secrets_wiped_in_ram()

            # Simulate abandoned keypad >20s later -> partial PIN wiped and returns cleanly to cover!
            abandoned_ts = mid_ts + 10
            state["rtc"] = make_rtc_from_utc(abandoned_ts, utc_off, "full")
            tap_button_at(*UNLOCK_CTA_COORD)
            tap_button_at(*KEY_COORDS["1"], event_mode="both")
            call(on_stop, app_struct)
            state["rtc"] = make_rtc_from_utc(abandoned_ts + 25, utc_off, "full")
            call(on_start, app_struct)
            assert active_screen_mode() == "cover", "Abandoned keypad >20s must wipe partial PIN & return to cover!"

            # Re-unlock for RFC / 2026 TOTP verification below
            enter_pin_and_ok(expected_pin, base_ts)
            assert active_screen_mode() == "totp"
            print(f"  [OK] auto_lock_sec={auto_lock_sec}s notification survival (vault + mid-PIN 20s grace), expiry, manual [LCK] & 0 leaks verified!")
    else:
        assert active_screen_mode() == "totp"
        # Re-create while timer is live must NOT leak timer
        call(on_create, app_struct)
        assert len(state["live_timers"]) == 0
        call(on_start, app_struct)
        assert len(state["live_timers"]) == 1

    assert state["runtime_app_root_cleans"] == 0, "NEVER call GUI_ObjClean(app->root) at runtime!"

    call(on_event, evt_addr)

    if check_rfc and not pin_protected:
        rfc_sha1 = [
            (59,         "287082"),
            (1111111109, "081804"),
            (1111111111, "050471"),
            (1234567890, "005924"),
            (2000000000, "279037"),
        ]
        for ts, expected in rfc_sha1:
            tick_at(ts, "full")
            got, warn, nxt, rem, acc_i = read_displayed_code()
            assert acc_i == 0
            assert got == expected, f"RFC 6238 SHA-1 fail @ {ts}: got {got}, expected {expected}"
            exp_nxt = f"{py_totp(baked_accounts[0][0], ts + 30, 30, 'sha1'):06d}"
            assert nxt == exp_nxt, f"Next-window code fail @ {ts}: got {nxt}, expected {exp_nxt}"
        print("  [OK] RFC 6238 Appendix B SHA-1 test vectors (5/5 exact in stacked Layout B!)")

        tap_button_at(90, 264)
        rfc_sha256 = [
            (59,         "119246"),
            (1111111109, "084774"),
            (1234567890, "819424"),
            (2000000000, "698825"),
        ]
        for ts, expected in rfc_sha256:
            tick_at(ts, "full")
            got, _, _, _, acc_i = read_displayed_code()
            assert acc_i == 1
            assert got == expected, f"RFC 6238 SHA-256 fail @ {ts}: got {got}, expected {expected}"
        print("  [OK] RFC 6238 Appendix B SHA-256 test vectors (4/4 exact!)")

        tap_button_at(8, 264)
        _, _, _, _, acc_i = read_displayed_code()
        assert acc_i == 0

    # Verify real 2026 timestamp across ALL 4 RTC year encodings + <=5s warn + 30s rollover!
    ts_2026_ok   = base_ts         # rem = 20s
    ts_2026_warn = base_ts + 16    # rem = 4s
    ts_2026_roll = base_ts + 20    # rem = 30s (rolled!)
    sec0, algo0, per0 = baked_accounts[0]
    algo_nm = "sha256" if algo0 == 1 else "sha1"
    exp_ok = f"{py_totp(sec0, ts_2026_ok, per0, algo_nm):06d}"
    exp_next = f"{py_totp(sec0, ts_2026_roll, per0, algo_nm):06d}"

    for ym in ("full", "tm1900", "short2000", "broken0"):
        tick_at(ts_2026_ok, ym)
        got, warn, nxt, rem, _ = read_displayed_code()
        assert got == exp_ok, f"2026 year_mode={ym} fail: got {got}, expected {exp_ok}"
        assert not warn, f"Should not warn at rem={rem}"
        assert nxt == exp_next, f"Next code mismatch: got {nxt}, expected {exp_next}"

    tick_at(ts_2026_warn, "full")
    got_w, warn_w, _, rem_w, _ = read_displayed_code()
    assert got_w == exp_ok and warn_w and rem_w == "04", f"Warn state fail: {got_w} warn={warn_w} rem={rem_w}"

    tick_at(ts_2026_roll, "full")
    got_r, warn_r, _, rem_r, _ = read_displayed_code()
    assert got_r == exp_next and not warn_r and rem_r == "30", f"Rollover fail: {got_r} rem={rem_r}"

    # Verify account switching in PIN mode too (Account 1 SHA-256!)
    if len(baked_accounts) >= 2:
        tap_button_at(90, 264)
        sec1, algo1, per1 = baked_accounts[1]
        exp1 = f"{py_totp(sec1, ts_2026_roll, per1, 'sha256' if algo1 == 1 else 'sha1'):06d}"
        got1, _, _, _, acc_i1 = read_displayed_code()
        assert acc_i1 == 1 and got1 == exp1, f"Account 1 fail: acc={acc_i1} got={got1} exp={exp1}"
        tap_button_at(8, 264)

    # Long-press on [ > ] opens "dial" WITHOUT switching account!
    tap_button_at(90, 264, long_press=True)
    assert state["switched_apps"] == [("dial", 5)], f"Expected [('dial', 5)], got {state['switched_apps']}"
    _, _, _, _, acc_after_lp = read_displayed_code()
    assert acc_after_lp == 0, "Long press must NOT trigger button click!"

    # Clean teardown: 0 heap leaks, 0 timer leaks, 0 unaligned accesses; dl_cleanup ALWAYS wipes RAM!
    call(on_stop, app_struct)
    assert len(state["live_timers"]) == 0
    call(on_destroy, app_struct)
    assert len(state["live_allocs"]) == 0
    if pin_protected and auto_lock_sec == 0:
        assert_secrets_wiped_in_ram()
    ret, _ = call(dl_cleanup)
    assert ret == 0
    if pin_protected:
        assert_secrets_wiped_in_ram()
    assert len(unaligned) == 0, f"UNALIGNED ACCESSES DETECTED: {unaligned[:5]}"
    print(f"  PASS! Layout B CRT, UTC offset ({utc_off}s), 4 year modes, <=5s warn, rollover, long-press, 0 unaligned & 0 leaks verified!")


def main():
    if len(sys.argv) > 1:
        p = pathlib.Path(sys.argv[1])
        pin_arg = sys.argv[2] if len(sys.argv) > 2 else None
        accts = None
        if pin_arg:
            accts = [
                (b"12345678901234567890", 0, 30),
                (b"12345678901234567890123456789012", 1, 30),
            ]
        simulate_totp_bin(p.read_bytes(), f"KOTLIN-BUILT ({p.name})", check_rfc=False, expected_pin=pin_arg, expected_accounts=accts)
        return

    app_so = (REPO / "app" / "src" / "main" / "assets" / "band9_totp_app.so").read_bytes()
    rfc_accts = [
        (b"12345678901234567890", 0, 30),
        (b"12345678901234567890123456789012", 1, 30),
    ]

    # 1. Unencrypted RFC 6238 SHA-1 + SHA-256 (UTC+0)
    a0, r0 = patch_totp_app_so(app_so, accounts=rfc_accts, utc_offset_sec=0)
    simulate_totp_bin(ve.build_n69_container(a0, r0, 78), "Unencrypted RFC 6238 SHA-1 + SHA-256 (UTC+0)", check_rfc=True)

    # 2. PIN-Encrypted 6-digit PIN + 60s auto-lock (Brasilia UTC-3)
    a1, r1 = patch_totp_app_so(app_so, accounts=rfc_accts, utc_offset_sec=-10800, pin="482917", auto_lock_sec=60, kdf_iterations=2048)
    simulate_totp_bin(ve.build_n69_container(a1, r1, 78), "PIN-Encrypted 6-digit + 60s Auto-Lock (UTC-3)", expected_pin="482917", expected_accounts=rfc_accts)

    # 3. PIN-Encrypted 8-digit PIN + 0s lock-on-screen-sleep (Tokyo UTC+9)
    a2, r2 = patch_totp_app_so(app_so, accounts=rfc_accts, utc_offset_sec=+32400, pin="90415827", auto_lock_sec=0, kdf_iterations=2048)
    simulate_totp_bin(ve.build_n69_container(a2, r2, 78), "PIN-Encrypted 8-digit + Lock-on-Sleep 0s (UTC+9)", expected_pin="90415827", expected_accounts=rfc_accts)

    # 4. PIN-Encrypted 4-digit PIN + 120s auto-lock
    a3, r3 = patch_totp_app_so(app_so, accounts=rfc_accts, utc_offset_sec=-10800, pin="1234", auto_lock_sec=120, kdf_iterations=2048)
    simulate_totp_bin(ve.build_n69_container(a3, r3, 78), "PIN-Encrypted 4-digit + 120s Auto-Lock (UTC-3)", expected_pin="1234", expected_accounts=rfc_accts)


if __name__ == "__main__":
    main()
