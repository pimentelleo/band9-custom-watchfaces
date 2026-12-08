"""
Strict Cortex-M33 Unicorn simulator for Band 9 Active Offline 2FA (TOTP) ARMv8-M mini-app.
Verifies:
  1. Official RFC 6238 Appendix B SHA-1 & SHA-256 test vectors in real Cortex-M33 machine code!
  2. Real-world 2026 UTC-3 (Brasilia) TOTP matching Python stdlib hmac+hashlib!
  3. Self-verifying year normalizer (2026, 126, 26, AND broken year=0 via weekday inference)!
  4. Tactile < ANT / PROX > account switching, <=5s coral warning switch, PROX next-window code,
     30s window rollover, long-press-to-dial suppression, and 0 heap/timer leaks!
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
    ("tp_bg", 172, 320),
    ("tp_preview", 124, 222),
    *[(f"tp_big_{d}", 24, 54) for d in range(10)],
    *[(f"tp_warn_{d}", 24, 54) for d in range(10)],
    *[(f"tp_sm_{d}", 10, 14) for d in range(10)],
    *[(f"tp_acc_{i}", 156, 44) for i in range(8)],
    ("tp_btn_prev", 70, 48),
    ("tp_btn_next", 70, 48),
    *[(f"tp_batt_{b}", 24, 14) for b in range(3)],
]
assert len(SPRITE_SPECS) == 45

MAGIC_WFT9 = 0x39544657
MAGIC_IDT9 = 0x39544449


def py_totp(secret: bytes, unix_utc: int, period: int = 30, algo: str = "sha1") -> int:
    counter = unix_utc // period
    msg = struct.pack(">Q", counter)
    h = hmac.new(secret, msg, hashlib.sha256 if algo == "sha256" else hashlib.sha1).digest()
    off = h[-1] & 0x0F
    code = struct.unpack(">I", h[off:off + 4])[0] & 0x7FFFFFFF
    return code % 1_000_000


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
) -> tuple[bytes, bytes]:
    app = bytearray(app_so)
    cfg_off = find_u32_pair(app, MAGIC_WFT9, 1)
    ams_name = f"dial_{face_id:02d}".encode("ascii")[:15]
    app[cfg_off + 0x08:cfg_off + 0x18] = ams_name.ljust(16, b"\x00")
    struct.pack_into("<iHBB", app, cfg_off + 0x38, utc_offset_sec, fallback_year, len(accounts), 0)
    for i, (sec, algo, period) in enumerate(accounts):
        base = cfg_off + 0x40 + i * 68
        app[base:base + 64] = sec[:64].ljust(64, b"\x00")
        struct.pack_into("<BBBB", app, base + 64, len(sec), algo, period, 6)

    id_off = find_u32_pair(app, MAGIC_IDT9, 45)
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
    # Band 9 Active wday: 0=Sun..6=Sat (Python weekday(): Mon=0..Sun=6)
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


def simulate_totp_bin(bin_data: bytes, label: str, check_rfc: bool = False):
    print(f"\n================ SIMULATING 2FA TOTP: {label} ================")
    assert struct.unpack_from("<I", bin_data, 0)[0] == 0x1234ABCD
    app_crc, app_off, app_sz = struct.unpack_from("<III", bin_data, 0x100)
    res_crc, res_off, res_sz = struct.unpack_from("<III", bin_data, 0x14C)
    app_so = bin_data[app_off:app_off + app_sz]
    res_so = bin_data[res_off:res_off + res_sz]
    assert ve.crc16_xmodem(app_so) == app_crc
    assert ve.crc16_xmodem(res_so) == res_crc

    app_base = 0x20000000
    res_base = 0x20080000
    stub_base = 0x20100000
    heap_base = 0x20200000
    stack_top = 0x203FF000
    sentinel_lr = 0x201F0001

    mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB | UC_MODE_MCLASS)
    mu.mem_map(app_base,  0x00080000)
    mu.mem_map(res_base,  0x00080000)
    mu.mem_map(stub_base, 0x00100000)
    mu.mem_map(heap_base, 0x00200000)
    mu.mem_write(app_base, b"\xA5" * 0x00080000)

    # Parse WFT9 config directly from app.so so checks match whatever Kotlin baked!
    cfg_off = find_u32_pair(bytearray(app_so), MAGIC_WFT9, 1)
    utc_off, fb_year, acc_cnt, _ = struct.unpack_from("<iHBB", app_so, cfg_off + 0x38)
    baked_accounts = []
    for i in range(acc_cnt):
        b = cfg_off + 0x40 + i * 68
        sec_len, algo, period, digits = struct.unpack_from("<BBBB", app_so, b + 64)
        baked_accounts.append((app_so[b:b + sec_len], algo, period))

    id_off = find_u32_pair(bytearray(app_so), MAGIC_IDT9, 45)
    dsc_base_vaddr = app_base + id_off + 8
    dsc_addr_to_idx = {dsc_base_vaddr + i * 12: i for i in range(45)}

    fw_names = [
        "AMS_AppRegister", "AMS_AppUninstall", "AMS_Malloc", "AMS_FreeMem",
        "AMS_GetCurApp", "AMS_SwitchRunApp", "AMS_SwitchRunApp4",
        "UX_DialWfGetName", "UX_DialWfGetTitle", "UX_DialWfGetThumbnail",
        "ADL_GetRtcTime", "USER_GetState", "USER_24To12Hour",
        "USER_PreferencesCarpalDetachmentLockState",
        "lv_obj_create", "GUI_ObjClean", "lv_obj_set_pos", "lv_obj_set_size",
        "lv_obj_add_style", "lv_obj_add_flag", "lv_obj_clear_flag",
        "lv_obj_set_scrollbar_mode", "lv_obj_add_event_cb", "lv_event_get_code",
        "lv_img_create", "lv_img_set_src", "lv_img_set_src_cache_flag",
        "lv_img_set_antialias", "lv_style_init", "lv_style_reset",
        "lv_style_set_bg_color", "lv_style_set_bg_opa", "lv_style_set_border_width",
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
    assert len(res_syms) == 90, f"Expected 90 symbols in totp resource.so, got {len(res_syms)}"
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
        elif nm in ("lv_obj_create", "lv_img_create"):
            oid = state["next_obj_id"]
            state["next_obj_id"] += 4
            state["objs"][oid] = {"pos": (0, 0), "src": 0, "hidden": False, "cbs": []}
            uc.reg_write(UC_ARM_REG_R0, oid)
        elif nm == "GUI_ObjClean":
            state["objs"].clear()
        elif nm == "lv_obj_set_pos":
            if r0 in state["objs"]:
                state["objs"][r0]["pos"] = (r1, r2)
        elif nm == "lv_obj_add_flag":
            if r0 in state["objs"] and (r1 & 1):
                state["objs"][r0]["hidden"] = True
        elif nm == "lv_obj_clear_flag":
            if r0 in state["objs"] and (r1 & 1):
                state["objs"][r0]["hidden"] = False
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
            tid = 0x5000 + len(state["live_timers"]) * 4
            state["live_timers"][tid] = (r0, r1)
            uc.reg_write(UC_ARM_REG_R0, tid)
        elif nm == "lv_timer_del":
            state["live_timers"].pop(r0, None)
        elif nm == "memset":
            uc.mem_write(r0, bytes([r1 & 0xFF]) * r2)
            uc.reg_write(UC_ARM_REG_R0, r0)
        elif nm == "strcmp":
            a, b = read_cstr(uc, r0), read_cstr(uc, r1)
            uc.reg_write(UC_ARM_REG_R0, 0 if a == b else 1)

    mu.hook_add(UC_HOOK_CODE, hook_code)

    def call(fn_addr, *args):
        for idx, val in enumerate(args):
            mu.reg_write([UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3][idx], val & 0xFFFFFFFF)
        mu.reg_write(UC_ARM_REG_SP, stack_top)
        mu.reg_write(UC_ARM_REG_LR, sentinel_lr)
        mu.emu_start(fn_addr | 1, sentinel_lr & ~1, count=400_000)
        return mu.reg_read(UC_ARM_REG_R0)

    def tick_at(unix_utc: int, year_mode: str = "full"):
        state["rtc"] = make_rtc_from_utc(unix_utc, utc_off, year_mode)
        for tid, (cb, _) in list(state["live_timers"].items()):
            call(cb, tid)

    def read_displayed_code() -> tuple[str, bool, str, str, int]:
        code_xs = (8, 34, 60, 88, 114, 140)
        next_xs = (62, 73, 84, 102, 113, 124)
        rem_xs  = (134, 145)
        cd = ["?"] * 6
        is_warn = False
        nd = ["?"] * 6
        rd = ["?"] * 2
        acc_idx = -1
        for o in state["objs"].values():
            idx = dsc_addr_to_idx.get(o["src"], -1)
            if idx < 0:
                continue
            x, y = o["pos"]
            if y == 120 and x in code_xs:
                pos = code_xs.index(x)
                if 2 <= idx <= 11:
                    cd[pos] = str(idx - 2)
                elif 12 <= idx <= 21:
                    cd[pos] = str(idx - 12)
                    is_warn = True
            elif y == 223 and x in next_xs and 22 <= idx <= 31:
                nd[next_xs.index(x)] = str(idx - 22)
            elif y == 197 and x in rem_xs and 22 <= idx <= 31:
                rd[rem_xs.index(x)] = str(idx - 22)
            elif y == 42 and x == 8 and 32 <= idx <= 39:
                acc_idx = idx - 32
        return "".join(cd), is_warn, "".join(nd), "".join(rd), acc_idx

    def tap_button_at(x_pos, y_pos, long_press=False):
        target = None
        for o in state["objs"].values():
            if o["pos"] == (x_pos, y_pos) and o["cbs"]:
                target = o
                break
        assert target is not None, f"Button at ({x_pos},{y_pos}) not found"
        for cb, flt in target["cbs"]:
            if flt == 1:
                state["evt_code"] = 1
                call(cb, 0xCAFE)
        if long_press:
            for cb, flt in target["cbs"]:
                if flt == 5:
                    state["evt_code"] = 5
                    call(cb, 0xCAFE)
        for cb, flt in target["cbs"]:
            if flt == 7:
                state["evt_code"] = 7
                call(cb, 0xCAFE)

    # Boot AMS lifecycle
    assert "dlmodule_init" in app_syms and "dlmodule_cleanup" in app_syms, (
        f"Missing required Actions dlmodule exports: {list(app_syms.keys())}"
    )
    dl_init = app_syms["dlmodule_init"]
    dl_cleanup = app_syms["dlmodule_cleanup"]
    assert call(dl_init) == 0
    ops_ptr = struct.unpack("<I", mu.mem_read(state["app_info_ptr"] + 32, 4))[0]
    on_prepare, on_create, on_start, _, on_stop, on_destroy, on_event, _ = struct.unpack(
        "<8I", mu.mem_read(ops_ptr, 32)
    )
    app_struct = state["cur_app_ptr"]
    call(on_prepare, app_struct)

    # Stress-test: fire battery event 0x0203 BEFORE on_create -> must NOT dereference NULL widgets!
    evt_addr = heap_base + 0x500
    evt_payload = heap_base + 0x540
    mu.mem_write(evt_payload, bytes([0, 0, 0, 0, 77]))
    mu.mem_write(evt_addr, struct.pack("<IIII", 0, 0x0203, 5, evt_payload))
    call(on_event, evt_addr)

    call(on_create, app_struct)
    call(on_start, app_struct)
    # Stress-test: calling on_create while timer is live must delete old timer (0 timer leaks)!
    call(on_create, app_struct)
    assert len(state["live_timers"]) == 0, f"Timer leaked across re-create: {state['live_timers']}"
    call(on_start, app_struct)
    assert len(state["live_timers"]) == 1
    call(on_event, evt_addr)

    if check_rfc:
        # 1. Official RFC 6238 Appendix B SHA-1 test vectors (Account 0 = "12345678901234567890")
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
        print("  [OK] RFC 6238 Appendix B SHA-1 test vectors (5/5 exact + next-window preview!)")

        # 2. Switch to Account 1 (SHA-256) via tactile PROX > button!
        tap_button_at(90, 254)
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

        # Tap < ANT back to Account 0
        tap_button_at(12, 254)
        _, _, _, _, acc_i = read_displayed_code()
        assert acc_i == 0

    # 3. Verify real 2026 timestamp across ALL 4 RTC year encodings (full/tm1900/short2000/broken0)
    # AND verify <=5s coral warning + 30s rollover + UTC offset!
    ts_2026_ok   = 1_796_742_010  # rem = 20s (not warn)
    ts_2026_warn = 1_796_742_026  # rem = 4s  (warn = coral-red!)
    ts_2026_roll = 1_796_742_030  # rolled to next window!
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

    # 4. Long-press on PROX > opens "dial" via AMS_SwitchRunApp("dial", 5) WITHOUT switching account!
    tap_button_at(90, 254, long_press=True)
    assert state["switched_apps"] == [("dial", 5)], f"Expected [('dial', 5)], got {state['switched_apps']}"
    _, _, _, _, acc_after_lp = read_displayed_code()
    assert acc_after_lp == 0, "Long press must NOT trigger button click!"

    # 5. Clean teardown: 0 heap leaks, 0 timer leaks, 0 unaligned accesses
    call(on_stop, app_struct)
    assert len(state["live_timers"]) == 0
    call(on_destroy, app_struct)
    assert len(state["live_allocs"]) == 0
    assert call(dl_cleanup) == 0
    assert len(unaligned) == 0, f"UNALIGNED ACCESSES DETECTED: {unaligned[:5]}"
    print(f"  PASS! RFC 6238 SHA-1/256, 2026 UTC offset ({utc_off}s), 4 year modes, <=5s warn, rollover, long-press, 0 unaligned & 0 leaks verified!")


def main():
    if len(sys.argv) > 1:
        p = pathlib.Path(sys.argv[1])
        simulate_totp_bin(p.read_bytes(), f"KOTLIN-BUILT ({p.name})", check_rfc=False)
        return

    app_so = (REPO / "app" / "src" / "main" / "assets" / "band9_totp_app.so").read_bytes()
    # Test 1: UTC+0 with official RFC 6238 SHA-1 + SHA-256 vectors
    a0, r0 = patch_totp_app_so(
        app_so,
        accounts=[
            (b"12345678901234567890", 0, 30),
            (b"12345678901234567890123456789012", 1, 30),
        ],
        utc_offset_sec=0,
        fallback_year=2026,
    )
    simulate_totp_bin(ve.build_n69_container(a0, r0, 78), "RFC 6238 SHA-1 + SHA-256 (UTC+0)", check_rfc=True)

    # Test 2: Real-world Brasilia UTC-3 (-10800s) and Tokyo UTC+9 (+32400s)
    for tz_label, tz_off in [("Sao Paulo UTC-3", -10800), ("Tokyo UTC+9", +32400)]:
        a1, r1 = patch_totp_app_so(
            app_so,
            accounts=[(b"Hello!DeadBeef2FAKey", 0, 30), (b"SecondAccountSecretKey12345", 1, 30)],
            utc_offset_sec=tz_off,
            fallback_year=2026,
        )
        simulate_totp_bin(ve.build_n69_container(a1, r1, 78), tz_label, check_rfc=False)


if __name__ == "__main__":
    main()
