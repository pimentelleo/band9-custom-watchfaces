"""
Strict Cortex-M33 Unicorn E2E verification for Band 9 Active Experimental Pomodoro & Stopwatch app.so.
Verifies:
- Zero unverified firmware imports (strict whitelist = hardware-proven Band 9 Active symbols only!)
- Zero PLT/JUMP_SLOT, 0 unaligned accesses, 0 stack misalignments, 0 memory/style/timer leaks
- Interactive button taps (Play/Pause, Mode switch, Reset), RTC catch-up across sleep/wake,
  countdown completion -> session pip increment -> auto-advance to Break, and long-press -> dial!
"""

import pathlib
import struct
import sys

repo = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(repo / "firmware_engine"))
import verify_engine as ve  # reuse strict ELF loader & container builders

from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_MODE_MCLASS, UC_HOOK_MEM_READ, UC_HOOK_MEM_WRITE, UC_HOOK_CODE
from unicorn.arm_const import (
    UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3,
    UC_ARM_REG_R4, UC_ARM_REG_R5, UC_ARM_REG_R6, UC_ARM_REG_R7,
    UC_ARM_REG_R8, UC_ARM_REG_R9, UC_ARM_REG_R10, UC_ARM_REG_R11,
    UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_PC,
)

POMO_SPECS = [
    ("pm_bg",        172, 320),
    ("pm_preview",   124, 222),
    *[(f"pm_big_{d}", 34,  70) for d in range(10)],
    *[(f"pm_sm_{d}",  10,  14) for d in range(10)],
    *[(f"pm_mode_{m}", 148, 24) for m in range(4)],
    ("pm_btn_play",  148,  54),
    ("pm_btn_pause", 148,  54),
    ("pm_btn_done",  148,  54),
    ("pm_btn_mode",   70,  48),
    ("pm_btn_reset",  70,  48),
    *[(f"pm_batt_{i}", 24, 14) for i in range(3)],
]
assert len(POMO_SPECS) == 34


def patch_pomo_app_so(tpl: bytes, sprites: list[tuple[str, int, int, bytes]], face_id: int = 79) -> bytes:
    buf = bytearray(tpl)
    cfg_off = buf.index(struct.pack('<II', 0x39504657, 1))
    buf[cfg_off + 0x08:cfg_off + 0x18] = f"dial_{face_id:02d}".encode('ascii').ljust(16, b'\x00')
    buf[cfg_off + 0x18:cfg_off + 0x38] = b"Pomodoro".ljust(32, b'\x00')
    idb_off = buf.index(struct.pack('<II', 0x39504449, 34))
    dsc_base = idb_off + 8
    for i, (_, w, h, blob) in enumerate(sprites):
        hdr = 25 | (w << 10) | (h << 21)
        struct.pack_into('<II', buf, dsc_base + i * 12, hdr, len(blob))
    return bytes(buf)


def simulate_pomodoro_bin(n69_bin: bytes, label: str):
    print(f"\n================ SIMULATING POMODORO: {label} ================")
    magic, hsz, fsz = struct.unpack_from('<III', n69_bin, 0)
    assert magic == 0x1234ABCD and hsz == 0x1000 and fsz == 0x80
    app_crc, app_off, app_sz = struct.unpack_from('<III', n69_bin, 0x100)
    res_crc, res_off, res_sz = struct.unpack_from('<III', n69_bin, 0x14C)
    app_so = n69_bin[app_off:app_off + app_sz]
    res_so = n69_bin[res_off:res_off + res_sz]
    assert ve.crc16_xmodem(app_so) == app_crc
    assert ve.crc16_xmodem(res_so) == res_crc

    mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB | UC_MODE_MCLASS)
    RES_BASE, APP_BASE, STUB_BASE, HEAP_BASE, STACK_BASE = 0x20000000, 0x20200000, 0x20300000, 0x20400000, 0x20500000
    mu.mem_map(RES_BASE,   0x00200000)
    mu.mem_map(APP_BASE,   0x00040000)
    mu.mem_map(STUB_BASE,  0x00010000)
    mu.mem_map(HEAP_BASE,  0x00040000)
    mu.mem_map(STACK_BASE, 0x00020000)
    mu.mem_write(APP_BASE, b'\xA5' * 0x00040000)

    # STRICT whitelist of hardware-proven Band 9 Active firmware imports only!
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
        "lv_timer_create", "lv_timer_del", "strcmp", "memset",
    ]
    fw_syms = {}
    stub_map = {}
    for idx, nm in enumerate(fw_names):
        addr = STUB_BASE + idx * 4
        mu.mem_write(addr, b'\x70\x47\x00\xbf')
        fw_syms[nm] = addr | 1
        stub_map[addr] = nm

    res_syms = ve.load_elf_phdr_only(mu, res_so, RES_BASE, {})
    assert len(res_syms) == 68, f"Expected 68 symbols in pomodoro resource.so, got {len(res_syms)}"
    all_imports = {**res_syms, **fw_syms}
    app_syms = ve.load_elf_phdr_only(mu, app_so, APP_BASE, all_imports)

    # Map every lv_img_dsc_t address in g_imgs back to its sprite index (0..33)!
    idp_off = app_so.index(struct.pack('<II', 0x39504449, 34))
    dsc_addr_to_idx = {APP_BASE + idp_off + 8 + i * 12: i for i in range(34)}

    state = {
        "heap_ptr": HEAP_BASE + 0x1000,
        "allocs": {},
        "objs": {},
        "next_obj": HEAP_BASE + 0x20000,
        "styles": {},
        "timers": {},
        "next_timer": HEAP_BASE + 0x30000,
        "app_info_ptr": 0,
        "uninstalled": False,
        "rtc": [0, 0, 10, 1, 8, 12, 2026],
        "user_state_addr": HEAP_BASE + 0x200,
        "cur_app_addr": HEAP_BASE + 0x100,
        "switched_apps": [],
        "event_cbs": {},  # obj -> list[(filter, cb)]
        "stack_misaligned": [],
    }
    home_str = HEAP_BASE + 0x80
    mu.mem_write(home_str, b"home\x00")
    mu.mem_write(state["cur_app_addr"] + 12, struct.pack('<I', home_str))
    us_buf = bytearray(0x200)
    us_buf[0x3e] = 85
    us_buf[0x16e] = 1
    mu.mem_write(state["user_state_addr"], bytes(us_buf))

    unaligned = []
    def mem_hook(uc, access, address, size, value, user_data):
        if size > 1 and (address % size) != 0:
            unaligned.append((hex(uc.reg_read(UC_ARM_REG_PC)), hex(address), size))
    mu.hook_add(UC_HOOK_MEM_READ | UC_HOOK_MEM_WRITE, mem_hook)

    def read_cstr(uc, addr):
        b = bytearray()
        while len(b) < 128:
            c = uc.mem_read(addr + len(b), 1)[0]
            if c == 0: break
            b.append(c)
        return b.decode('ascii', errors='replace')

    def code_hook(uc, address, size, user_data):
        nm = stub_map.get(address)
        if nm is None:
            return
        sp = uc.reg_read(UC_ARM_REG_SP)
        if (sp & 7) != 0:
            state["stack_misaligned"].append((nm, hex(sp)))
        r0 = uc.reg_read(UC_ARM_REG_R0)
        r1 = uc.reg_read(UC_ARM_REG_R1)
        r2 = uc.reg_read(UC_ARM_REG_R2)
        if nm == "AMS_AppRegister":
            state["app_info_ptr"] = r0; uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm == "AMS_AppUninstall":
            state["uninstalled"] = True; uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm == "AMS_Malloc":
            p = (state["heap_ptr"] + 7) & ~7
            state["heap_ptr"] = p + r0 + 16
            state["allocs"][p] = r0
            uc.reg_write(UC_ARM_REG_R0, p)
        elif nm == "AMS_FreeMem":
            assert r0 in state["allocs"]; del state["allocs"][r0]
        elif nm == "AMS_GetCurApp":
            uc.reg_write(UC_ARM_REG_R0, state["cur_app_addr"])
        elif nm == "AMS_SwitchRunApp":
            state["switched_apps"].append((read_cstr(uc, r0), r1))
        elif nm == "ADL_GetRtcTime":
            mu.mem_write(r0, struct.pack('<7I', *state["rtc"]) + b'\x5A' * 20)  # 48B write!
        elif nm == "USER_GetState":
            uc.reg_write(UC_ARM_REG_R0, state["user_state_addr"])
        elif nm == "USER_24To12Hour":
            h = r0 % 12; uc.reg_write(UC_ARM_REG_R0, 12 if h == 0 else h)
        elif nm == "USER_PreferencesCarpalDetachmentLockState":
            uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm in ("lv_obj_create", "lv_img_create"):
            oid = state["next_obj"]; state["next_obj"] += 0x40
            state["objs"][oid] = {"kind": "img" if nm == "lv_img_create" else "obj", "hidden": False, "clickable": False}
            uc.reg_write(UC_ARM_REG_R0, oid)
        elif nm == "lv_obj_set_pos":
            state["objs"][r0]["pos"] = (r1, r2)
        elif nm == "lv_obj_set_size":
            state["objs"][r0]["size"] = (r1, r2)
        elif nm == "lv_obj_add_flag":
            if r1 & 1: state["objs"][r0]["hidden"] = True
            if r1 & 2: state["objs"][r0]["clickable"] = True
        elif nm == "lv_obj_clear_flag":
            if r1 & 1: state["objs"][r0]["hidden"] = False
            if r1 & 2: state["objs"][r0]["clickable"] = False
        elif nm == "lv_img_set_src":
            state["objs"][r0]["src_idx"] = dsc_addr_to_idx.get(r1, -1)
        elif nm == "lv_obj_add_event_cb":
            state["event_cbs"].setdefault(r0, []).append((r2, r1))
        elif nm == "lv_event_get_code":
            uc.reg_write(UC_ARM_REG_R0, r0)
        elif nm == "lv_style_init":
            state["styles"][r0] = True
        elif nm == "lv_style_reset":
            assert r0 in state["styles"]; del state["styles"][r0]
        elif nm == "lv_timer_create":
            tid = state["next_timer"]; state["next_timer"] += 0x20
            state["timers"][tid] = (r0, r1)
            uc.reg_write(UC_ARM_REG_R0, tid)
        elif nm == "lv_timer_del":
            assert r0 in state["timers"]; del state["timers"][r0]
        elif nm == "strcmp":
            a, b = read_cstr(uc, r0), read_cstr(uc, r1)
            uc.reg_write(UC_ARM_REG_R0, 0 if a == b else (1 if a > b else 0xFFFFFFFF))
        elif nm == "memset":
            uc.mem_write(r0, bytes([r1 & 0xFF]) * r2); uc.reg_write(UC_ARM_REG_R0, r0)
    mu.hook_add(UC_HOOK_CODE, code_hook, begin=STUB_BASE, end=STUB_BASE + len(fw_names) * 4)

    SENTINEL_LR = STACK_BASE + 0x1F000
    def call_arm(fn_addr, args=()):
        sp0 = STACK_BASE + 0x10000
        mu.reg_write(UC_ARM_REG_SP, sp0)
        mu.reg_write(UC_ARM_REG_LR, SENTINEL_LR | 1)
        for reg, val in zip((UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3), args):
            mu.reg_write(reg, val)
        saved = {r: 0x11110000 + i for i, r in enumerate((UC_ARM_REG_R4, UC_ARM_REG_R5, UC_ARM_REG_R6, UC_ARM_REG_R7, UC_ARM_REG_R8, UC_ARM_REG_R9, UC_ARM_REG_R10, UC_ARM_REG_R11))}
        for r, v in saved.items(): mu.reg_write(r, v)
        mu.emu_start(fn_addr | 1, SENTINEL_LR, timeout=2_000_000, count=200_000)
        assert mu.reg_read(UC_ARM_REG_SP) == sp0
        for r, v in saved.items(): assert mu.reg_read(r) == v
        return mu.reg_read(UC_ARM_REG_R0)

    def fire_event(oid, code):
        for flt, cb in state["event_cbs"].get(oid, []):
            if flt == 0 or flt == code:
                call_arm(cb, (code,))

    def read_big_timer():
        # 4 big_img digits positioned at y=84 ordered by x
        bigs = sorted([o for o in state["objs"].values() if o.get("kind") == "img" and o.get("pos", (0, 0))[1] == 84], key=lambda o: o["pos"][0])
        assert len(bigs) == 4
        digits = [o["src_idx"] - 2 for o in bigs]
        return f"{digits[0]}{digits[1]}:{digits[2]}{digits[3]}"

    # 1. Init & create
    call_arm(app_syms["dlmodule_init"])
    ops_ptr = struct.unpack('<I', mu.mem_read(state["app_info_ptr"] + 32, 4))[0]
    on_prepare, on_create, on_start, _, on_stop, on_destroy, on_event, on_gesture = struct.unpack('<8I', mu.mem_read(ops_ptr, 32))
    app_struct = HEAP_BASE + 0x800
    mu.mem_write(app_struct, b'\x00' * 0x20)
    call_arm(on_prepare, (app_struct,))
    call_arm(on_create, (app_struct,))
    call_arm(on_start, (app_struct,))
    timer_cb, period = next(iter(state["timers"].values()))
    assert period == 500
    assert read_big_timer() == "25:00", f"Initial focus timer must be 25:00, got {read_big_timer()}"

    # Locate the 3 clickable buttons by position
    btn_play  = next(oid for oid, o in state["objs"].items() if o.get("pos") == (12, 192))
    btn_mode  = next(oid for oid, o in state["objs"].items() if o.get("pos") == (12, 256))
    btn_reset = next(oid for oid, o in state["objs"].items() if o.get("pos") == (90, 256))
    assert state["objs"][btn_play]["clickable"] and state["objs"][btn_mode]["clickable"] and state["objs"][btn_reset]["clickable"]

    # 2. Tap PLAY -> advance RTC by 10s -> 24:50!
    fire_event(btn_play, 1); fire_event(btn_play, 7)
    assert state["objs"][btn_play]["src_idx"] == 27  # IMG_BTN_PAUSE
    state["rtc"][0] = 10
    call_arm(timer_cb, (0,))
    assert read_big_timer() == "24:50", f"Expected 24:50 after 10s, got {read_big_timer()}"

    # 3. Sleep (on_stop) -> advance 60s while screen OFF -> Wake (on_start) -> instant RTC catch-up 23:50!
    call_arm(on_stop, (app_struct,))
    assert len(state["timers"]) == 0
    state["rtc"][1] = 1  # +60s while asleep
    call_arm(on_start, (app_struct,))
    assert len(state["timers"]) == 1
    timer_cb, _ = next(iter(state["timers"].values()))
    assert read_big_timer() == "23:50", f"Sleep/wake RTC catch-up failed! Got {read_big_timer()}"

    # 4. Finish countdown (+24 min -> 00:00 -> CONCLUIDO! + 1 session pip lit!)
    state["rtc"][1] = 25
    call_arm(timer_cb, (0,))
    assert read_big_timer() == "00:00", f"Expected 00:00 on finish, got {read_big_timer()}"
    assert state["objs"][btn_play]["src_idx"] == 28  # IMG_BTN_DONE
    pips_lit = sum(1 for o in state["objs"].values() if o.get("pos", (0, 0))[1] == 71 and not o["hidden"])
    assert pips_lit == 1, f"Expected 1 completed focus pip, got {pips_lit}"

    # 5. Tap PLAY on DONE -> auto-starts BREAK (05:00) running!
    fire_event(btn_play, 1); fire_event(btn_play, 7)
    assert read_big_timer() == "05:00" and state["objs"][btn_play]["src_idx"] == 27

    # 6. Tap MODE -> switches to STOPWATCH (00:00), tap PLAY -> +5s -> 00:05!
    fire_event(btn_mode, 1); fire_event(btn_mode, 7)
    assert read_big_timer() == "00:00"
    fire_event(btn_play, 1); fire_event(btn_play, 7)
    state["rtc"][0] = 15
    call_arm(timer_cb, (0,))
    assert read_big_timer() == "00:05", f"Stopwatch failed! Got {read_big_timer()}"

    # 7. Long-press on button -> opens dial carousel AND suppresses click!
    fire_event(btn_reset, 1); fire_event(btn_reset, 5); fire_event(btn_reset, 7)
    assert ("dial", 5) in state["switched_apps"]
    assert read_big_timer() == "00:05", "Long-press must suppress button click!"

    # 8. Real short tap RESET -> back to 00:00!
    fire_event(btn_reset, 1); fire_event(btn_reset, 7)
    assert read_big_timer() == "00:00"

    # 9. Clean destroy -> ZERO leaks!
    call_arm(on_stop, (app_struct,))
    call_arm(on_destroy, (app_struct,))
    call_arm(app_syms["dlmodule_cleanup"])
    assert state["uninstalled"] and len(state["allocs"]) == 0 and len(state["styles"]) == 0 and len(state["timers"]) == 0
    assert len(unaligned) == 0 and len(state["stack_misaligned"]) == 0
    print("  PASS! Play/Pause, RTC sleep/wake catch-up, Focus->Break auto-cycle, Stopwatch, Long-Press dial & 0 leaks verified!")


def main():
    here = pathlib.Path(__file__).resolve().parent
    if len(sys.argv) > 1 and pathlib.Path(sys.argv[1]).exists():
        simulate_pomodoro_bin(pathlib.Path(sys.argv[1]).read_bytes(), f"KOTLIN-BUILT ({pathlib.Path(sys.argv[1]).name})")
        return
    tpl = (here / "band9_pomodoro_app.so").read_bytes()
    sprites = [(nm, w, h, ve.make_dummy_cf25(w, h)) for nm, w, h in POMO_SPECS]
    res_so = ve.build_clean_resource_so(sprites)
    app_so = patch_pomo_app_so(tpl, sprites, face_id=79)
    n69 = ve.build_n69_container(app_so, res_so, face_id=79)
    print(f"Pomodoro N69 .bin size: {len(n69)} bytes ({len(n69)/1024:.1f} KB)")
    simulate_pomodoro_bin(n69, "POMODORO & STOPWATCH ARMv8-M (34 sprites)")


if __name__ == "__main__":
    main()
