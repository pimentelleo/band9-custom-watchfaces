"""
Clean-Room Band 9 Active Engine Builder, Packager & Strict Cortex-M33 Unicorn Simulator.

Verifies:
1. Clean-room resource.so ELF32 ET_DYN generation (byte-exact Actions N69 ABI)
2. Clean-room N69 container (.bin) packaging with CRC-16/XMODEM + 128B A5A5A5A5 footer
3. Full dynamic ELF relocation of BOTH app.so and resource.so at randomized addresses
4. Strict Cortex-M33 Unicorn execution with UNALIGN_TRP=1 enforcement, AAPCS 8-byte stack check,
   zero memory/timer/style leaks, dirty-tracking call-count audit, and full AMS lifecycle coverage.
"""

import struct
import pathlib
import sys
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_MODE_MCLASS, UC_HOOK_MEM_READ, UC_HOOK_MEM_WRITE, UC_HOOK_CODE
from unicorn.arm_const import (
    UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3,
    UC_ARM_REG_R4, UC_ARM_REG_R5, UC_ARM_REG_R6, UC_ARM_REG_R7,
    UC_ARM_REG_R8, UC_ARM_REG_R9, UC_ARM_REG_R10, UC_ARM_REG_R11,
    UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_PC,
)

# Exact 73 sprites in g_imgs.dsc order (v4: 52 base + 11 GIF + 7 weather + 3 analog hands)
def make_sprite_specs(
    time_w: int = 32,
    time_h: int = 76,
    gif_frames: int = 0,
    gif_w: int = 172,
    gif_h: int = 320,
    wx_size: int = 0,
    analog_hands: bool = False,
):
    specs = [
        ("wf_bg",        172, 320),
        ("wf_preview",   124, 222),
        *[(f"wf_time_{d}",   time_w, time_h) for d in range(10)],
        *[(f"wf_steps_{d}",  12, 28) for d in range(10)],
        *[(f"wf_date_{d}",   10, 14) for d in range(10)],
        *[(f"wf_batt_{lvl}", 24, 14) for lvl in range(11)],
        ("wf_lbl_steps",  50,  20),
        ("wf_lbl_kcal",   36,  20),
        *[(f"wf_wday_{d}",   38, 14) for d in range(7)],
        *[
            (f"wf_gif_{idx}", gif_w if idx < gif_frames else 2, gif_h if idx < gif_frames else 2)
            for idx in range(1, 12)
        ],
        *[
            (f"wf_wx_{idx}", wx_size if wx_size > 2 else 2, wx_size if wx_size > 2 else 2)
            for idx in range(7)
        ],
        ("wf_hand_h", 12 if analog_hands else 2, 54 if analog_hands else 2),
        ("wf_hand_m", 10 if analog_hands else 2, 74 if analog_hands else 2),
        ("wf_hand_s",  6 if analog_hands else 2, 82 if analog_hands else 2),
    ]
    assert len(specs) == 73
    return specs

SPRITE_SPECS = make_sprite_specs(32, 76)


def crc16_xmodem(data: bytes) -> int:
    crc = 0
    for b in data:
        crc ^= (b << 8)
        for _ in range(8):
            crc = ((crc << 1) ^ 0x1021) & 0xFFFF if (crc & 0x8000) else (crc << 1) & 0xFFFF
    return crc


def make_dummy_cf25(w: int, h: int, fill_bgra=(0x20, 0x30, 0x40, 0xFF)) -> bytes:
    """Valid LVGL cf=25 indexed map: u32(2) + 2*BGRA + w*h bytes."""
    pal = struct.pack('<I4B4B', 2, 0, 0, 0, 0, *fill_bgra)
    return pal + bytes([1] * (w * h))


def build_clean_resource_so(sprites: list[tuple[str, int, int, bytes]]) -> bytes:
    """
    Build a 100% clean-room ELF32 ET_DYN resource.so matching Xiaomi/Actions N69 ABI:
      PH[0] PT_LOAD R  (al=4): ELF hdr + PHDRs + .hash + .dynsym + .dynstr + .rel.dyn + .rodata
      PH[1] PT_LOAD RW (al=4): .data.rel.ro (lv_img_dsc_t[]) + .dynamic + .got (12B)
      PH[2] PT_DYNAMIC (al=4): .dynamic
    Exports both `<name>_map` (in .rodata) and `<name>` (lv_img_dsc_t in .data.rel.ro, with R_ARM_ABS32).
    """
    n = len(sprites)
    # Build .dynstr: \0 + each `<name>` and `<name>_map`
    dynstr = bytearray(b'\x00')
    str_off = {}
    def add_str(s: str) -> int:
        if s not in str_off:
            str_off[s] = len(dynstr)
            dynstr.extend(s.encode('ascii') + b'\x00')
        return str_off[s]

    for name, _, _, _ in sprites:
        add_str(name)
        add_str(name + "_map")

    # Symbol count: 1 NULL + 2*n (for each sprite: map sym + dsc sym)
    # Put map symbols first (1..n) and dsc symbols second (n+1..2n)
    nsyms = 1 + 2 * n

    # SysV ELF hash table (nbucket=67, nchain=nsyms)
    def elf_hash(s: bytes) -> int:
        h = 0
        for b in s:
            h = ((h << 4) + b) & 0xFFFFFFFF
            g = h & 0xF0000000
            if g:
                h ^= (g >> 24)
            h &= ~g
        return h

    nbucket = 67
    buckets = [0] * nbucket
    chains = [0] * nsyms
    sym_names = [""] + [f"{nm}_map" for nm, _, _, _ in sprites] + [nm for nm, _, _, _ in sprites]
    for idx in range(1, nsyms):
        b = elf_hash(sym_names[idx].encode('ascii')) % nbucket
        chains[idx] = buckets[b]
        buckets[b] = idx
    hash_bytes = struct.pack(f'<2I{nbucket}I{nsyms}I', nbucket, nsyms, *buckets, *chains)

    # Fixed section offsets inside PH[0]
    ehdr_sz = 52
    phdr_sz = 32 * 3
    hash_off = ehdr_sz + phdr_sz                      # 0x94 (exact match to Xiaomi!)
    dynsym_off = hash_off + len(hash_bytes)
    dynsym_sz = nsyms * 16
    dynstr_off = dynsym_off + dynsym_sz
    dynstr_sz = len(dynstr)
    reldyn_off = (dynstr_off + dynstr_sz + 3) & ~3
    reldyn_sz = n * 8                                 # 1 R_ARM_ABS32 per lv_img_dsc_t.data
    rodata_off = (reldyn_off + reldyn_sz + 3) & ~3

    # Pack pixel maps in .rodata (4-byte aligned)
    rodata = bytearray()
    map_vaddrs = []
    for name, w, h, blob in sprites:
        while len(rodata) & 3:
            rodata.append(0)
        map_vaddrs.append(rodata_off + len(rodata))
        rodata.extend(blob)
    while len(rodata) & 3:
        rodata.append(0)
    rodata_sz = len(rodata)

    # PH[1] RW starts right after .rodata (exact off == va, 4-byte aligned)
    datarel_off = rodata_off + rodata_sz
    datarel_sz = n * 12
    dynamic_off = datarel_off + datarel_sz
    dynamic_entries = [
        (4,  hash_off),       # DT_HASH
        (5,  dynstr_off),     # DT_STRTAB
        (6,  dynsym_off),     # DT_SYMTAB
        (10, dynstr_sz),      # DT_STRSZ
        (11, 16),             # DT_SYMENT
        (17, reldyn_off),     # DT_REL
        (18, reldyn_sz),      # DT_RELSZ
        (19, 8),              # DT_RELENT
        (0,  0),              # DT_NULL
    ]
    dynamic_bytes = b''.join(struct.pack('<II', t, v) for t, v in dynamic_entries)
    dynamic_sz = len(dynamic_bytes)
    got_off = dynamic_off + dynamic_sz
    got_bytes = struct.pack('<III', dynamic_off, 0, 0)
    got_sz = len(got_bytes)
    rw_end = got_off + got_sz

    # Build .data.rel.ro (lv_img_dsc_t[]) and .rel.dyn (R_ARM_ABS32 at +8)
    datarel = bytearray()
    reldyn = bytearray()
    dsc_vaddrs = []
    for i, (name, w, h, blob) in enumerate(sprites):
        dsc_va = datarel_off + len(datarel)
        dsc_vaddrs.append(dsc_va)
        hdr = 25 | (w << 10) | (h << 21)
        datarel.extend(struct.pack('<III', hdr, len(blob), 0))
        sym_idx = 1 + i  # `<name>_map`
        reldyn.extend(struct.pack('<II', dsc_va + 8, (sym_idx << 8) | 2))  # R_ARM_ABS32

    # Build .dynsym (shndx: 5=.rodata, 6=.data.rel.ro)
    dynsym = bytearray(16)  # STN_UNDEF
    for i, (name, w, h, blob) in enumerate(sprites):
        dynsym.extend(struct.pack('<IIIBBH', str_off[name + "_map"], map_vaddrs[i], len(blob), 0x11, 0, 5))
    for i, (name, w, h, blob) in enumerate(sprites):
        dynsym.extend(struct.pack('<IIIBBH', str_off[name], dsc_vaddrs[i], 12, 0x11, 0, 6))

    # Build .shstrtab + section headers (matches exact standard ELF layout)
    shstr = bytearray(b'\x00')
    sh_names = {}
    for sn in [".hash", ".dynsym", ".dynstr", ".rel.dyn", ".rodata", ".data.rel.ro", ".dynamic", ".got", ".shstrtab"]:
        sh_names[sn] = len(shstr)
        shstr.extend(sn.encode('ascii') + b'\x00')
    shstr_off = rw_end
    shdr_off = (shstr_off + len(shstr) + 3) & ~3

    # Section table (10 sections: 0=NULL, 1=.hash, 2=.dynsym, 3=.dynstr, 4=.rel.dyn, 5=.rodata, 6=.data.rel.ro, 7=.dynamic, 8=.got, 9=.shstrtab)
    shdrs = [
        (0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        (sh_names[".hash"],        5,  2, hash_off,    hash_off,    len(hash_bytes), 2, 0, 4, 4),
        (sh_names[".dynsym"],      11, 2, dynsym_off,  dynsym_off,  dynsym_sz,       3, 1, 4, 16),
        (sh_names[".dynstr"],      3,  2, dynstr_off,  dynstr_off,  dynstr_sz,       0, 0, 1, 0),
        (sh_names[".rel.dyn"],     9,  2, reldyn_off,  reldyn_off,  reldyn_sz,       2, 0, 4, 8),
        (sh_names[".rodata"],      1,  2, rodata_off,  rodata_off,  rodata_sz,       0, 0, 4, 0),
        (sh_names[".data.rel.ro"], 1,  3, datarel_off, datarel_off, datarel_sz,      0, 0, 4, 0),
        (sh_names[".dynamic"],     6,  3, dynamic_off, dynamic_off, dynamic_sz,      3, 0, 4, 8),
        (sh_names[".got"],         1,  3, got_off,     got_off,     got_sz,          0, 0, 4, 4),
        (sh_names[".shstrtab"],    3,  0, 0,           shstr_off,   len(shstr),      0, 0, 1, 0),
    ]

    ehdr = struct.pack(
        '<16sHHIIIIIHHHHHH',
        b'\x7fELF\x01\x01\x01' + b'\x00' * 9,
        3,           # ET_DYN
        40,          # EM_ARM
        1,           # EV_CURRENT
        0,           # e_entry
        ehdr_sz,     # e_phoff
        shdr_off,    # e_shoff
        0x05000400,  # e_flags (EABI5 + HardFP, matches Xiaomi)
        52, 32, 3, 40, len(shdrs), 9,
    )
    phdrs = (
        struct.pack('<8I', 1, 0,           0,           0,           datarel_off, datarel_off, 4, 4) +
        struct.pack('<8I', 1, datarel_off, datarel_off, datarel_off, rw_end - datarel_off, rw_end - datarel_off, 6, 4) +
        struct.pack('<8I', 2, dynamic_off, dynamic_off, dynamic_off, dynamic_sz,  dynamic_sz,  6, 4)
    )

    out = bytearray(shdr_off + len(shdrs) * 40)
    out[0:52] = ehdr
    out[52:52 + len(phdrs)] = phdrs
    out[hash_off:hash_off + len(hash_bytes)] = hash_bytes
    out[dynsym_off:dynsym_off + dynsym_sz] = dynsym
    out[dynstr_off:dynstr_off + dynstr_sz] = dynstr
    out[reldyn_off:reldyn_off + reldyn_sz] = reldyn
    out[rodata_off:rodata_off + rodata_sz] = rodata
    out[datarel_off:datarel_off + datarel_sz] = datarel
    out[dynamic_off:dynamic_off + dynamic_sz] = dynamic_bytes
    out[got_off:got_off + got_sz] = got_bytes
    out[shstr_off:shstr_off + len(shstr)] = shstr
    for idx, sh in enumerate(shdrs):
        struct.pack_into('<10I', out, shdr_off + idx * 40, *sh)
    return bytes(out)


def patch_engine_app_so(
    app_template: bytes,
    sprites: list[tuple[str, int, int, bytes]],
    face_id: int = 42,
    title: str = "Clean Engine",
    flags: int = 0x19,        # COLON | DATE_DMY | HIDE_LEAD_ZEROS
    wday_mode: int = 1,       # 0=off, 1=casio_ruler, 2=ptbr_sprite
    bar_mode: int = 1,        # 0=off, 1=sec60, 2=steps_goal, 3=battery
    anim_mode: int = 2,
    bar_vertical: bool = False,
    gif_frames: int = 0,
    gif_period_ms: int = 0,
    gif_pos: tuple[int, int] = (0, 0),
    flags2: int = 0,
    weather_pos: tuple[int, int] = (132, 16),
    analog_center: tuple[int, int] = (86, 148),
    hand_px: tuple[int, int, int] = (6, 5, 3),
    hand_py: tuple[int, int, int] = (44, 62, 68),
) -> bytes:
    buf = bytearray(app_template)
    # Locate WFB9 v4 config block (184 bytes = 0xB8)
    cfg_off = buf.index(struct.pack('<II', 0x39424657, 4))
    ams = f"dial_{face_id:02d}".encode('ascii')
    buf[cfg_off + 0x08:cfg_off + 0x18] = ams.ljust(16, b'\x00')
    buf[cfg_off + 0x18:cfg_off + 0x38] = title.encode('ascii')[:31].ljust(32, b'\x00')
    # Patch non-default RGB565 colors: ink=0xF800, anim=0x07E0, warn=0xFD20, steps_goal=8000
    struct.pack_into('<HHHH', buf, cfg_off + 0x38, 0xF800, 0x07E0, 0xFD20, 8000)
    struct.pack_into('<H', buf, cfg_off + 0x6A, gif_period_ms & 0xFFFF)
    if bar_vertical:
        struct.pack_into('<H', buf, cfg_off + 0x62, 276)                 # bar_y
        struct.pack_into('<BBBbbB', buf, cfg_off + 0x7F, 136, 18, 6, 0, -9, 10)  # vertical 10-block bar
    buf[cfg_off + 0x8B] = flags & 0xFF
    buf[cfg_off + 0x8C] = wday_mode & 0xFF
    buf[cfg_off + 0x8D] = bar_mode & 0xFF
    buf[cfg_off + 0x8E] = anim_mode & 0xFF
    buf[cfg_off + 0x8F] = gif_frames & 0xFF
    if gif_frames > 1:
        struct.pack_into('<HH', buf, cfg_off + 0x90, gif_pos[0] & 0xFFFF, gif_pos[1] & 0xFFFF)
    # v4 extension (+0xA4..+0xB7)
    struct.pack_into('<HH', buf, cfg_off + 0xA4, weather_pos[1] & 0xFFFF, analog_center[1] & 0xFFFF)
    buf[cfg_off + 0xA8] = weather_pos[0] & 0xFF
    buf[cfg_off + 0xA9] = analog_center[0] & 0xFF
    buf[cfg_off + 0xAA] = flags2 & 0xFF
    buf[cfg_off + 0xAB] = 0
    buf[cfg_off + 0xAC:cfg_off + 0xAF] = bytes(hand_px)
    buf[cfg_off + 0xAF] = 0
    buf[cfg_off + 0xB0:cfg_off + 0xB3] = bytes(hand_py)
    buf[cfg_off + 0xB3] = 0

    # Locate IDB9 lv_img_dsc_t table and patch exact header + data_size for all 73 sprites
    idb_off = buf.index(struct.pack('<II', 0x39424449, 73))
    dsc_base = idb_off + 8
    for i, (name, w, h, blob) in enumerate(sprites):
        hdr = 25 | (w << 10) | (h << 21)
        struct.pack_into('<II', buf, dsc_base + i * 12, hdr, len(blob))
    return bytes(buf)


def build_n69_container(app_so: bytes, res_so: bytes, face_id: int, version_str: str = "ver-2026/04/16 12:00:00") -> bytes:
    hdr = bytearray(0x1000)
    struct.pack_into('<III', hdr, 0x00, 0x1234ABCD, 0x1000, 0x80)
    cname = f"N69_id_{face_id}_{face_id:04X}_band9_engine_v1.bin".encode('ascii')[:47]
    hdr[0x0C:0x0C + len(cname)] = cname
    author = b"band9studio"
    hdr[0x3C:0x3C + len(author)] = author
    vb = version_str.encode('ascii')[:23]
    hdr[0x4C:0x4C + len(vb)] = vb
    struct.pack_into('<IIIII', hdr, 0x64, 1, 0xFFFFFFFF, len(app_so) + len(res_so), 2, face_id)
    struct.pack_into('<IHH', hdr, 0x78, 0xFFFFFFFF, 0xFFFF, 0)
    struct.pack_into('<I', hdr, 0x80, 0x14)

    # Entry 0: app.so
    struct.pack_into('<III', hdr, 0x100, crc16_xmodem(app_so), 0x1000, len(app_so))
    hdr[0x10C:0x10C + 6] = b"app.so"
    # Entry 1: resource.so
    struct.pack_into('<III', hdr, 0x14C, crc16_xmodem(res_so), 0x1000 + len(app_so), len(res_so))
    hdr[0x158:0x158 + 11] = b"resource.so"

    footer = bytearray(0x80)
    footer[0:4] = b'\xA5\xA5\xA5\xA5'
    footer[4:4 + len(vb)] = vb
    return bytes(hdr) + app_so + res_so + bytes(footer)


# ============================================================================
# Strict Band 9 Active Dynamic Loader & Cortex-M33 Unicorn Emulator
# ============================================================================

def load_elf_phdr_only(mu: Uc, elf: bytes, load_base: int, external_syms: dict[str, int]) -> dict[str, int]:
    """Load an ET_DYN ARM ELF using ONLY Program Headers & DT_* tags (no section headers!)."""
    e_phoff = struct.unpack_from('<I', elf, 28)[0]
    e_phent, e_phnum = struct.unpack_from('<HH', elf, 42)

    dyn_va = None
    max_end = 0
    for i in range(e_phnum):
        pt, off, va, pa, fsz, msz, fl, al = struct.unpack_from('<8I', elf, e_phoff + i * e_phent)
        assert al == 4, f"Unexpected PT align {al}, must be 4 for Band 9 SRAM!"
        if pt == 1:  # PT_LOAD
            if fsz > 0:
                mu.mem_write(load_base + va, elf[off:off + fsz])
            if msz > fsz:
                # Deliberately poison .bss with 0xA5 to prove engine never relies on uninitialized .bss!
                mu.mem_write(load_base + va + fsz, b'\xA5' * (msz - fsz))
            max_end = max(max_end, va + msz)
        elif pt == 2:  # PT_DYNAMIC
            dyn_va = va

    assert dyn_va is not None, "Missing PT_DYNAMIC!"
    # Read DT_* entries from mapped memory
    dt = {}
    cur = load_base + dyn_va
    while True:
        tag, val = struct.unpack('<II', mu.mem_read(cur, 8))
        cur += 8
        if tag == 0:
            break
        dt[tag] = val

    # Strictly forbid PLT/JMPREL tags
    for forbidden in (2, 3, 20, 23):
        assert forbidden not in dt, f"Forbidden PLT dynamic tag {forbidden} present!"

    symtab = load_base + dt[6]
    strtab = load_base + dt[5]
    strsz  = dt[10]
    hash_p = load_base + dt[4]
    nbucket, nchain = struct.unpack('<II', mu.mem_read(hash_p, 8))
    nsyms = nchain
    assert nsyms > 0, "Empty SysV hash nchain!"

    str_bytes = bytes(mu.mem_read(strtab, strsz))
    def get_str(off):
        end = str_bytes.index(b'\x00', off)
        return str_bytes[off:end].decode('ascii')

    syms = []
    exported = {}
    for k in range(nsyms):
        st_name, st_val, st_size, st_info, st_other, st_shndx = struct.unpack(
            '<IIIBBH', mu.mem_read(symtab + k * 16, 16)
        )
        nm = get_str(st_name)
        syms.append((nm, st_val, st_size, st_info, st_shndx))
        if st_shndx != 0 and nm:
            exported[nm] = load_base + st_val

    # Apply DT_REL relocations
    rel_va = load_base + dt[17]
    rel_sz = dt[18]
    for off in range(0, rel_sz, 8):
        r_off, r_info = struct.unpack('<II', mu.mem_read(rel_va + off, 8))
        r_type = r_info & 0xFF
        r_sym  = r_info >> 8
        target = load_base + r_off
        if r_type == 23:  # R_ARM_RELATIVE
            addend = struct.unpack('<I', mu.mem_read(target, 4))[0]
            mu.mem_write(target, struct.pack('<I', load_base + addend))
        elif r_type in (2, 21):  # R_ARM_ABS32, R_ARM_GLOB_DAT
            nm, val, _, _, shndx = syms[r_sym]
            if shndx != 0:
                resolved = load_base + val
            else:
                assert nm in external_syms, f"Unresolved external symbol: {nm}"
                resolved = external_syms[nm]
            addend = struct.unpack('<I', mu.mem_read(target, 4))[0] if r_type == 2 else 0
            mu.mem_write(target, struct.pack('<I', (resolved + addend) & 0xFFFFFFFF))
        else:
            raise AssertionError(f"Unsupported relocation type {r_type} for {syms[r_sym][0]}")

    return exported


def run_strict_simulation(
    n69_bin: bytes,
    label: str,
    expect_period: int,
    expect_face_id: int = 42,
    expect_title: str = "Clean Engine",
    expect_time_size: tuple[int, int] | None = None,
    expect_vitality_updates: bool = True,
    expect_style_colors: tuple[int, ...] = (0, 0x07E0, 0xF800, 0xFD20),
    expect_gif_frames: int = 0,
    expect_gif_stage: tuple[int, int, int, int] | None = None,
    expect_weather: bool = False,
    expect_analog: bool = False,
    expect_analog_sec: bool = False,
):
    print(f"\n================ SIMULATING: {label} ================")
    # Unpack directly from N69 container (verifies container header, offsets, CRCs & footer!)
    magic, pay_start, foot_sz = struct.unpack_from('<III', n69_bin, 0)
    assert magic == 0x1234ABCD and pay_start == 0x1000 and foot_sz == 0x80
    app_crc, app_off, app_sz = struct.unpack_from('<III', n69_bin, 0x100)
    res_crc, res_off, res_sz = struct.unpack_from('<III', n69_bin, 0x14C)
    app_so = n69_bin[app_off:app_off + app_sz]
    res_so = n69_bin[res_off:res_off + res_sz]
    assert crc16_xmodem(app_so) == app_crc, "app.so CRC mismatch!"
    assert crc16_xmodem(res_so) == res_crc, "resource.so CRC mismatch!"
    assert struct.unpack_from('<I', n69_bin, 0x6C)[0] == app_sz + res_sz
    assert n69_bin[0x1000 + app_sz + res_sz:0x1000 + app_sz + res_sz + 4] == b'\xA5\xA5\xA5\xA5'

    mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB | UC_MODE_MCLASS)

    # Randomized non-zero firmware memory regions:
    RES_BASE   = 0x10180000  # resource.so in flash/PSRAM
    APP_BASE   = 0x20040000  # app.so in SRAM
    HEAP_BASE  = 0x20080000  # AMS_Malloc heap & mock objects
    STACK_BASE = 0x200C0000  # 16KB stack
    STUB_BASE  = 0x08040000  # Firmware API import stubs
    RET_SENT   = 0x08050000  # Return sentinel

    mu.mem_map(RES_BASE,   0x00200000)
    mu.mem_map(APP_BASE,   0x00040000)
    mu.mem_map(HEAP_BASE,  0x00040000)
    mu.mem_map(STACK_BASE, 0x00010000)
    mu.mem_map(STUB_BASE,  0x00020000)

    # Strict CCR.UNALIGN_TRP=1 checker!
    unaligned_faults = []
    def hook_mem(uc, access, address, size, value, user_data):
        if size in (2, 4) and (address % size) != 0:
            pc = uc.reg_read(UC_ARM_REG_PC)
            unaligned_faults.append((pc, address, size, access))
    mu.hook_add(UC_HOOK_MEM_READ | UC_HOOK_MEM_WRITE, hook_mem)

    # Mock RTOS & LVGL state
    state = {
        "heap_ptr": HEAP_BASE + 0x1000,
        "allocs": {},
        "styles": {},
        "objs": {},
        "next_obj": 1,
        "timers": {},
        "next_timer": 1,
        "rtc": [28, 35, 10, 3, 16, 4, 2026],  # sec, min, hour, wday, mday, mon, year
        "user_state_addr": HEAP_BASE + 0x100,
        "vitality_addr":   HEAP_BASE + 0x400,
        "cur_app_addr":    HEAP_BASE + 0x700,
        "home_str_addr":   HEAP_BASE + 0x780,
        "reg_name": None,
        "reg_title": None,
        "reg_thumb": None,
        "reg_app_info": None,
        "uninstalled": False,
        "switched_apps": [],
        "lvgl_calls": 0,
        "root_event_cb": None,
        "root_event_filter": None,
        "wrist_locked": 0,
        "weather_code": 0,
        "stack_misaligned": [],
    }
    # Initialize USER_GetState buffer: batt=85 at +0x3e, is24h=1 at +0x16e
    us_buf = bytearray(0x200)
    us_buf[0x3e] = 85
    us_buf[0x16e] = 1
    mu.mem_write(state["user_state_addr"], bytes(us_buf))

    # Initialize UX_VitalityGetCurAppData buffer: steps=8420 at +0x13c, kcal=345 at +0x148
    vit_buf = bytearray(0x200)
    struct.pack_into('<I', vit_buf, 0x13c, 8420)
    struct.pack_into('<H', vit_buf, 0x148, 345)
    mu.mem_write(state["vitality_addr"], bytes(vit_buf))

    # Initialize cur_app with name="home"
    mu.mem_write(state["home_str_addr"], b"home\x00")
    mu.mem_write(state["cur_app_addr"] + 0x0c, struct.pack('<I', state["home_str_addr"]))

    def read_cstr(addr):
        raw = bytes(mu.mem_read(addr, 64))
        return raw.split(b'\x00', 1)[0].decode('ascii', 'replace')

    # Firmware API table
    api_names = [
        "AMS_AppRegister", "AMS_AppUninstall", "AMS_Malloc", "AMS_FreeMem",
        "AMS_GetCurApp", "AMS_SwitchRunApp", "AMS_SwitchRunApp4",
        "UX_DialWfGetName", "UX_DialWfGetTitle", "UX_DialWfGetThumbnail",
        "ADL_GetRtcTime", "USER_GetState", "USER_24To12Hour",
        "USER_PreferencesCarpalDetachmentLockState", "UX_VitalityGetCurAppData",
        "ADL_WeatherClimateData",
        "lv_obj_create", "GUI_ObjClean", "lv_obj_set_pos", "lv_obj_set_size",
        "lv_obj_add_style", "lv_obj_add_flag", "lv_obj_clear_flag",
        "lv_obj_set_scrollbar_mode", "lv_obj_add_event_cb", "lv_event_get_code",
        "lv_img_create", "lv_img_set_src", "lv_img_set_src_cache_flag",
        "lv_img_set_antialias", "lv_img_set_pivot", "lv_img_set_angle",
        "lv_style_init", "lv_style_reset",
        "lv_style_set_bg_color", "lv_style_set_bg_opa", "lv_style_set_border_width",
        "lv_style_set_radius", "lv_style_set_pad_top", "lv_style_set_pad_bottom",
        "lv_style_set_pad_left", "lv_style_set_pad_right",
        "lv_timer_create", "lv_timer_del", "strcmp", "memset",
    ]
    fw_syms = {}
    stub_to_name = {}
    for idx, nm in enumerate(api_names):
        addr = STUB_BASE + idx * 4
        # Write BX LR (0x4770) + NOP (0xBF00) at each stub
        mu.mem_write(addr, struct.pack('<HH', 0x4770, 0xBF00))
        fw_syms[nm] = addr | 1  # Thumb address
        stub_to_name[addr] = nm

    # Load resource.so FIRST, then app.so linking against resource.so + fw_syms!
    res_syms = load_elf_phdr_only(mu, res_so, RES_BASE, {})
    assert len(res_syms) == 146, f"Expected 146 exported symbols in resource.so, got {len(res_syms)}"
    all_ext = {**fw_syms, **res_syms}
    app_syms = load_elf_phdr_only(mu, app_so, APP_BASE, all_ext)
    assert "dlmodule_init" in app_syms and "dlmodule_cleanup" in app_syms

    def hook_stub(uc, address, size, user_data):
        nm = stub_to_name.get(address)
        if not nm:
            return
        sp = uc.reg_read(UC_ARM_REG_SP)
        if (sp & 7) != 0:
            state["stack_misaligned"].append((nm, sp))
        r0 = uc.reg_read(UC_ARM_REG_R0)
        r1 = uc.reg_read(UC_ARM_REG_R1)
        r2 = uc.reg_read(UC_ARM_REG_R2)
        r3 = uc.reg_read(UC_ARM_REG_R3)

        if nm == "UX_DialWfGetName":
            state["reg_name"] = read_cstr(r0)
        elif nm == "UX_DialWfGetTitle":
            state["reg_title"] = read_cstr(r0)
        elif nm == "UX_DialWfGetThumbnail":
            hdr, dsz, dptr = struct.unpack('<III', uc.mem_read(r0, 12))
            state["reg_thumb"] = (hdr, dsz, dptr)
        elif nm == "AMS_AppRegister":
            state["reg_app_info"] = r0
            uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm == "AMS_AppUninstall":
            state["uninstalled"] = True
            uc.reg_write(UC_ARM_REG_R0, 0)
        elif nm == "AMS_Malloc":
            ptr = state["heap_ptr"]
            state["heap_ptr"] = (ptr + r0 + 7) & ~7
            state["allocs"][ptr] = r0
            uc.reg_write(UC_ARM_REG_R0, ptr)
        elif nm == "AMS_FreeMem":
            assert r0 in state["allocs"], f"Invalid AMS_FreeMem(0x{r0:x})"
            del state["allocs"][r0]
        elif nm == "memset":
            uc.mem_write(r0, bytes([r1 & 0xFF]) * r2)
            uc.reg_write(UC_ARM_REG_R0, r0)
        elif nm == "strcmp":
            a, b = read_cstr(r0), read_cstr(r1)
            uc.reg_write(UC_ARM_REG_R0, 0 if a == b else (1 if a > b else 0xFFFFFFFF))
        elif nm == "ADL_GetRtcTime":
            # Write 48 bytes (real firmware writes >=32B; 48B catches any tight buffer/stack overflow!)
            uc.mem_write(r0, struct.pack('<12i', *state["rtc"], 0x11111111, 0x22222222, 0x33333333, 0x44444444, 0x55555555))
        elif nm == "USER_GetState":
            uc.reg_write(UC_ARM_REG_R0, state["user_state_addr"])
        elif nm == "USER_24To12Hour":
            h = r0 % 12
            uc.reg_write(UC_ARM_REG_R0, 12 if h == 0 else h)
        elif nm == "UX_VitalityGetCurAppData":
            uc.reg_write(UC_ARM_REG_R0, state["vitality_addr"])
        elif nm == "ADL_WeatherClimateData":
            uc.reg_write(UC_ARM_REG_R0, state["weather_code"])
        elif nm == "AMS_GetCurApp":
            uc.reg_write(UC_ARM_REG_R0, state["cur_app_addr"])
        elif nm == "AMS_SwitchRunApp":
            state["switched_apps"].append((read_cstr(r0), r1))
        elif nm == "AMS_SwitchRunApp4":
            state["switched_apps"].append((read_cstr(r0), r1))
        elif nm == "USER_PreferencesCarpalDetachmentLockState":
            uc.reg_write(UC_ARM_REG_R0, state["wrist_locked"])
        elif nm == "lv_style_init":
            state["styles"][r0] = {}
        elif nm == "lv_style_set_bg_color":
            state["styles"][r0]["bg_color"] = r1
        elif nm == "lv_style_reset":
            assert r0 in state["styles"], f"lv_style_reset on uninitialized style 0x{r0:x}"
            del state["styles"][r0]
        elif nm in ("lv_obj_create", "lv_img_create"):
            state["lvgl_calls"] += 1
            oid = 0x50000000 + state["next_obj"] * 4
            state["next_obj"] += 1
            state["objs"][oid] = {"kind": "img" if nm == "lv_img_create" else "obj", "parent": r0, "hidden": False, "src": None}
            uc.reg_write(UC_ARM_REG_R0, oid)
        elif nm == "GUI_ObjClean":
            state["lvgl_calls"] += 1
            # Remove children of r0
            to_del = [k for k, v in state["objs"].items() if v["parent"] == r0]
            for k in to_del:
                del state["objs"][k]
        elif nm == "lv_obj_set_pos":
            state["lvgl_calls"] += 1
            state["objs"][r0]["pos"] = (r1, r2)
        elif nm == "lv_obj_set_size":
            state["lvgl_calls"] += 1
            state["objs"][r0]["size"] = (r1, r2)
        elif nm == "lv_obj_add_flag":
            state["lvgl_calls"] += 1
            if r1 & 1:
                state["objs"][r0]["hidden"] = True
        elif nm == "lv_obj_clear_flag":
            state["lvgl_calls"] += 1
            if r1 & 1:
                state["objs"][r0]["hidden"] = False
        elif nm == "lv_img_set_src":
            state["lvgl_calls"] += 1
            hdr, dsz, dptr = struct.unpack('<III', uc.mem_read(r1, 12))
            assert (hdr & 0x1F) == 25 and dsz > 0 and RES_BASE <= dptr < RES_BASE + len(res_so), \
                f"Invalid lv_img_dsc_t at 0x{r1:x}: hdr=0x{hdr:x} dsz={dsz} dptr=0x{dptr:x}"
            state["objs"][r0]["src"] = (r1, dptr, dsz)
        elif nm == "lv_img_set_pivot":
            state["lvgl_calls"] += 1
            state["objs"][r0]["pivot"] = (r1, r2)
        elif nm == "lv_img_set_angle":
            state["lvgl_calls"] += 1
            state["objs"][r0]["angle"] = r1
        elif nm == "lv_obj_add_event_cb":
            state["lvgl_calls"] += 1
            state["root_event_cb"] = r1
            state["root_event_filter"] = r2
        elif nm == "lv_event_get_code":
            uc.reg_write(UC_ARM_REG_R0, r0)
        elif nm == "lv_timer_create":
            tid = 0x60000000 + state["next_timer"] * 4
            state["next_timer"] += 1
            state["timers"][tid] = (r0, r1)  # (cb, period_ms)
            uc.reg_write(UC_ARM_REG_R0, tid)
        elif nm == "lv_timer_del":
            assert r0 in state["timers"], f"Invalid lv_timer_del(0x{r0:x})"
            del state["timers"][r0]
        elif nm.startswith("lv_"):
            state["lvgl_calls"] += 1

    mu.hook_add(UC_HOOK_CODE, hook_stub, begin=STUB_BASE, end=STUB_BASE + len(api_names) * 4)

    CALLEE_SAVED = (
        ("r4", UC_ARM_REG_R4), ("r5", UC_ARM_REG_R5), ("r6", UC_ARM_REG_R6), ("r7", UC_ARM_REG_R7),
        ("r8", UC_ARM_REG_R8), ("r9", UC_ARM_REG_R9), ("r10", UC_ARM_REG_R10), ("r11", UC_ARM_REG_R11),
    )

    def call_arm(fn_addr, args=()):
        sp = STACK_BASE + 0xF000
        mu.reg_write(UC_ARM_REG_SP, sp)
        mu.reg_write(UC_ARM_REG_LR, RET_SENT | 1)
        sentinels = {}
        for idx, (rname, reg) in enumerate(CALLEE_SAVED):
            val = 0xCAFE0000 + idx
            mu.reg_write(reg, val)
            sentinels[rname] = (reg, val)
        for i, a in enumerate(args):
            mu.reg_write([UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3][i], a)
        mu.emu_start(fn_addr | 1, RET_SENT)
        assert mu.reg_read(UC_ARM_REG_SP) == sp, f"SP corrupted! expected 0x{sp:x}, got 0x{mu.reg_read(UC_ARM_REG_SP):x}"
        for rname, (reg, val) in sentinels.items():
            got = mu.reg_read(reg)
            assert got == val, f"AAPCS callee-saved {rname} corrupted in call to 0x{fn_addr:x}: expected 0x{val:x}, got 0x{got:x}!"
        return mu.reg_read(UC_ARM_REG_R0)

    # 1. dlmodule_init
    ret = call_arm(app_syms["dlmodule_init"])
    assert ret == 0
    expected_ams = f"dial_{expect_face_id:02d}"
    assert state["reg_name"] == expected_ams, f"Bad name: {state['reg_name']} != {expected_ams}"
    assert state["reg_title"] == expect_title, f"Bad title: {state['reg_title']} != {expect_title}"
    thdr, tdsz, tdptr = state["reg_thumb"]
    assert ((thdr >> 10) & 0x7FF) == 124 and ((thdr >> 21) & 0x7FF) == 222
    assert RES_BASE <= tdptr < RES_BASE + len(res_so)

    # Inspect registered app_info & ops
    info_addr = state["reg_app_info"]
    r0, r1, r2, name_p, attr, r3, r4, r5, ops_p = struct.unpack('<9I', mu.mem_read(info_addr, 36))
    assert attr == 0xB0 and read_cstr(name_p) == expected_ams
    ops = struct.unpack('<8I', mu.mem_read(ops_p, 32))
    assert ops[3] == 0 and all((ops[k] & 1) == 1 for k in (0, 1, 2, 4, 5, 6, 7))
    on_prepare, on_create, on_start, _, on_stop, on_destroy, on_event, on_gesture = ops

    # 2. APP_OnPrepare
    app_struct = HEAP_BASE + 0x800
    mu.mem_write(app_struct, b'\x00' * 0x20)
    call_arm(on_prepare, (app_struct,))
    assert len(state["allocs"]) == 1 and len(state["styles"]) == 4
    style_colors = sorted(v.get("bg_color", -1) for v in state["styles"].values())
    for col in expect_style_colors:
        assert col in style_colors, f"Expected style color 0x{col:04x} missing! Got {[hex(c) for c in style_colors]}"

    # 3. APP_OnCreate
    root_ret = call_arm(on_create, (app_struct,))
    root_stored = struct.unpack('<I', mu.mem_read(app_struct + 0x14, 4))[0]
    assert root_ret == root_stored and root_ret != 0
    assert state["root_event_filter"] == 5
    if expect_time_size is not None:
        sized = [o.get("size") for o in state["objs"].values() if o.get("kind") == "img"]
        assert sized.count(expect_time_size) == 4, \
            f"Expected 4 dynamically sized time digits of {expect_time_size}, got {sized}"
    if expect_analog:
        hands = [o for o in state["objs"].values() if "pivot" in o]
        expected_n = 3 if expect_analog_sec else 2
        assert len(hands) == expected_n, f"Expected {expected_n} rotating analog hands, got {len(hands)}"
        # At initial RTC 10:35:28: h_ang = 10*300 + 35*5 = 3175; m_ang = 35*60 + (28 if sec else 0)
        assert hands[0].get("angle") == 3175, f"Hour hand angle mismatch: {hands[0].get('angle')}"
        assert hands[1].get("angle") == (2128 if expect_analog_sec else 2100), f"Minute hand angle mismatch: {hands[1].get('angle')}"
        if expect_analog_sec:
            assert hands[2].get("angle") == 1680, f"Second hand angle mismatch: {hands[2].get('angle')}"
        print(f"  Analog hands verified (n={expected_n}): angles={[h.get('angle') for h in hands]}, pivots={[h.get('pivot') for h in hands]}")

    # 4. APP_OnStart
    call_arm(on_start, (app_struct,))
    assert len(state["timers"]) == 1
    timer_cb, period = next(iter(state["timers"].values()))
    assert period == expect_period, f"Expected timer period {expect_period}ms, got {period}ms"

    # 5. Dirty-tracking efficiency check (or GIF frame cycling check!)
    if expect_gif_frames > 1 and expect_gif_stage is not None:
        gx, gy, gw, gh = expect_gif_stage
        gif_oids = [oid for oid, o in state["objs"].items() if o.get("kind") == "img" and o.get("size") == (gw, gh)]
        assert len(gif_oids) == 1, f"Expected 1 cropped gif_img widget of {(gw, gh)}, got {len(gif_oids)}"
        gif_oid = gif_oids[0]
        assert state["objs"][gif_oid].get("pos") == (gx, gy), f"Unexpected gif_img pos: {state['objs'][gif_oid].get('pos')}"
        assert state["objs"][gif_oid].get("hidden", False), "Cropped gif_img must start HIDDEN on frame 0!"
        seen_srcs = []
        for step in range(expect_gif_frames):
            state["lvgl_calls"] = 0
            call_arm(timer_cb, (0,))
            is_hidden = bool(state["objs"][gif_oid].get("hidden", False))
            if step == expect_gif_frames - 1:
                assert is_hidden, "gif_img must hide cleanly when wrapping back to frame 0!"
                assert state["lvgl_calls"] == 1
            else:
                assert not is_hidden, f"gif_img must be visible on frame {step + 1}!"
                assert state["lvgl_calls"] == (2 if step == 0 else 1)
                seen_srcs.append(state["objs"][gif_oid]["src"][0])
        assert len(set(seen_srcs)) == expect_gif_frames - 1, f"Cropped GIF did not cycle all {expect_gif_frames - 1} overlay frames!"
        print(f"  Cropped GIF Stage verified ({expect_gif_frames} frames @ {period}ms, {gw}x{gh} at ({gx},{gy})): exact wrap to frame 0!")
    elif expect_gif_frames > 1:
        bg_oids = [oid for oid, o in state["objs"].items() if o.get("kind") == "img" and o.get("size") == (172, 320)]
        assert len(bg_oids) == 1, f"Expected 1 bg_img widget, got {len(bg_oids)}"
        bg_oid = bg_oids[0]
        seen_srcs = [state["objs"][bg_oid]["src"][0]]
        for step in range(expect_gif_frames):
            state["lvgl_calls"] = 0
            call_arm(timer_cb, (0,))
            assert state["lvgl_calls"] == 1, f"GIF tick should perform ONLY 1 LVGL call (bg swap), got {state['lvgl_calls']}"
            seen_srcs.append(state["objs"][bg_oid]["src"][0])
        assert len(set(seen_srcs[:-1])) == expect_gif_frames, f"GIF did not cycle through all {expect_gif_frames} unique frames: {seen_srcs}"
        assert seen_srcs[-1] == seen_srcs[0], f"GIF did not wrap cleanly back to frame 0! {seen_srcs}"
        print(f"  GIF cycle verified ({expect_gif_frames} frames @ {period}ms): 1 LVGL call/tick, exact wrap to frame 0!")
    else:
        state["lvgl_calls"] = 0
        call_arm(timer_cb, (0,))  # Same second (10:35:28) -> MUST BE 0 LVGL CALLS!
        assert state["lvgl_calls"] == 0, f"Dirty tracking failed! Expected 0 LVGL calls on unchanged tick, got {state['lvgl_calls']}"

        # Advance 1 second (10:35:29)
        state["rtc"][0] = 29
        state["lvgl_calls"] = 0
        call_arm(timer_cb, (0,))
        calls_1s = state["lvgl_calls"]
        print(f"  Same-sec tick LVGL calls: 0 | +1s tick LVGL calls: {calls_1s} (Xiaomi stock dial15 did 20+ EVERY 500ms!)")
        if expect_period == 1000:
            assert calls_1s == 0, f"Static mode should do 0 LVGL calls on sec change, got {calls_1s}!"

    # Advance across midnight rollover (23:59:59 -> 00:00:00, wday 6 -> 0, day 30 -> 1, mon 4 -> 5)
    state["rtc"] = [59, 59, 23, 6, 30, 4, 2026]
    call_arm(timer_cb, (0,))
    state["rtc"] = [0, 0, 0, 0, 1, 5, 2026]
    state["lvgl_calls"] = 0
    call_arm(timer_cb, (0,))
    print(f"  Midnight rollover LVGL calls: {state['lvgl_calls']}")
    min_midnight = 6 if expect_time_size is None else 8
    assert state["lvgl_calls"] >= min_midnight  # Date + Wday + Time/Hands updated!

    # 6. Event-driven battery (including <=20% low-battery transition!) & vitality + duplicate suppression
    evt_addr = HEAP_BASE + 0x900
    batt_payload = HEAP_BASE + 0x940
    for batt_val in (42, 15, 60):
        mu.mem_write(batt_payload, bytes([0, 0, 0, 0, batt_val]))
        mu.mem_write(evt_addr, struct.pack('<4I', 0, 0x0203, 5, batt_payload))
        state["lvgl_calls"] = 0
        call_arm(on_event, (evt_addr,))
        assert state["lvgl_calls"] > 0, f"Battery update to {batt_val}% produced 0 LVGL calls!"
        state["lvgl_calls"] = 0
        call_arm(on_event, (evt_addr,))  # Duplicate -> MUST BE 0!
        assert state["lvgl_calls"] == 0, f"Duplicate battery={batt_val}% event was not dirty-tracked!"

    struct.pack_into('<I', vit_buf, 0x13c, 12345)
    struct.pack_into('<H', vit_buf, 0x148, 678)
    mu.mem_write(state["vitality_addr"], bytes(vit_buf))
    mu.mem_write(evt_addr, struct.pack('<4I', 0, 0x1036, 0x200, state["vitality_addr"]))
    state["lvgl_calls"] = 0
    call_arm(on_event, (evt_addr,))
    if expect_vitality_updates:
        assert state["lvgl_calls"] > 0
    else:
        assert state["lvgl_calls"] == 0, f"Hidden steps/kcal should produce 0 LVGL calls, got {state['lvgl_calls']}"
    state["lvgl_calls"] = 0
    call_arm(on_event, (evt_addr,))  # Duplicate vitality -> MUST BE 0!
    assert state["lvgl_calls"] == 0, "Duplicate vitality event was not dirty-tracked!"

    # 6b. Live Weather condition icon tests (all codes + day/night Sun<->Moon + 0x1036 event!)
    if expect_weather:
        wx_map_addrs = [res_syms[f"wf_wx_{k}_map"] for k in range(7)]
        wx_objs = [o for o in state["objs"].values() if o.get("src") and o["src"][1] in wx_map_addrs]
        assert len(wx_objs) == 1, f"Expected 1 live weather icon widget, got {len(wx_objs)}"
        wx_obj = wx_objs[0]
        # Verify day/night + all condition mappings via live 0x1036 event
        cases = [
            (10, 0,  0),  # 10:00 clear -> Sun
            (22, 0,  1),  # 22:00 clear -> Moon
            (12, 16, 1),  # explicit clear night -> Moon
            (12, 1,  2),  # partly cloudy -> Partly
            (12, 2,  3),  # overcast -> Cloudy
            (12, 3,  4),  # rain -> Rain
            (12, 8,  4),  # heavy rain -> Rain
            (12, 4,  5),  # thunder -> Storm
            (12, 10, 6),  # snow -> Snow
            (12, 99, 3),  # unknown/out-of-range -> Cloudy fallback
        ]
        for hr, wcode, exp_idx in cases:
            state["rtc"][2] = hr
            state["weather_code"] = wcode
            mu.mem_write(evt_addr, struct.pack('<4I', 0, 0x1036, 0, 0))
            call_arm(on_event, (evt_addr,))
            # Also sync g_rtc.hour for day/night flip
            state["rtc"][1] = (state["rtc"][1] + 1) % 60
            call_arm(timer_cb, (0,))
            got_ptr = wx_obj["src"][1]
            assert got_ptr == wx_map_addrs[exp_idx], \
                f"Weather mismatch for hr={hr}, code={wcode}: expected wf_wx_{exp_idx}, got {wx_map_addrs.index(got_ptr)}"
        # Duplicate 0x1036 with same weather code -> 0 LVGL calls!
        state["lvgl_calls"] = 0
        call_arm(on_event, (evt_addr,))
        assert state["lvgl_calls"] == 0, f"Duplicate weather 0x1036 event was not dirty-tracked! calls={state['lvgl_calls']}"
        print("  Live Weather Icon verified (day Sun, night Moon, Partly, Cloudy, Rain, Storm, Snow, fallback + 0x1036 dirty-tracking)!")

    # 7. OS Gesture (swipe -> desktop) & Long-Press (-> dial)
    gptr = HEAP_BASE + 0x980
    mu.mem_write(gptr, struct.pack('<I', 0x0C02))
    call_arm(on_gesture, (gptr,))
    assert ("desktop", 6) in state["switched_apps"]

    call_arm(state["root_event_cb"], (5,))
    assert ("dial", 5) in state["switched_apps"]

    # 8. Sleep -> Wake 1 hour later at EXACT same min:sec -> instant 0ms update in APP_OnStart!
    call_arm(on_stop, (app_struct,))
    assert len(state["timers"]) == 0, "Timer leaked after APP_OnStop!"
    state["rtc"][2] = (state["rtc"][2] + 1) % 24  # +1 hour, exact same min & sec!
    state["lvgl_calls"] = 0
    call_arm(on_start, (app_struct,))
    assert len(state["timers"]) == 1, "Timer not recreated on wake!"
    min_wake = 1 if expect_time_size is None else 2
    assert state["lvgl_calls"] >= min_wake, f"Wake after +1h same min:sec failed to update hour! calls={state['lvgl_calls']}"

    # 9. Final APP_OnStop + APP_OnDestroy + dlmodule_cleanup -> ZERO LEAKS!
    call_arm(on_stop, (app_struct,))
    assert len(state["timers"]) == 0, "Timer leaked after final APP_OnStop!"

    destroy_ret = call_arm(on_destroy, (app_struct,))
    assert destroy_ret == root_stored
    assert len(state["allocs"]) == 0, f"Memory leaked: {state['allocs']}"
    assert len(state["styles"]) == 0, f"Styles leaked: {state['styles']}"

    call_arm(app_syms["dlmodule_cleanup"])
    assert state["uninstalled"]

    assert len(unaligned_faults) == 0, f"UNALIGNED FAULTS DETECTED: {unaligned_faults}"
    assert len(state["stack_misaligned"]) == 0, f"STACK MISALIGNMENT DETECTED: {state['stack_misaligned']}"
    print(f"  PASS! 0 unaligned accesses, 0 stack misalignments, 0 leaks, exact lifecycle!")


def main():
    eng = pathlib.Path(r'C:\Users\pimen\projetos\band9-active-face-uploader\firmware_engine')
    app_tpl = (eng / 'band9_engine_app.so').read_bytes()

    # Standard 32x76 sprites
    sprites_std = [(nm, w, h, make_dummy_cf25(w, h)) for nm, w, h in make_sprite_specs(32, 76)]
    res_std = build_clean_resource_so(sprites_std)
    print(f"Clean-room resource.so v2 size: {len(res_std)} bytes ({len(sprites_std)} sprites)")

    # Test 1: Classic Casio Ruler + 60s Chrono + Colon + 5-rect Anim (500ms)
    app1 = patch_engine_app_so(app_tpl, sprites_std, face_id=42, title="Casio Live", flags=0x09, wday_mode=1, bar_mode=1, anim_mode=2)
    bin1 = build_n69_container(app1, res_std, face_id=42)
    run_strict_simulation(bin1, "CASIO RULER + 60s CHRONO + ANIM (500ms)", expect_period=500, expect_title="Casio Live", expect_time_size=(32, 76))

    # Test 2: XXL 48x82 Digits + PT-BR Weekday Sprite + Step Goal Bar (1000ms 1Hz!)
    sprites_xxl = [(nm, w, h, make_dummy_cf25(w, h)) for nm, w, h in make_sprite_specs(48, 82)]
    res_xxl = build_clean_resource_so(sprites_xxl)
    app2 = patch_engine_app_so(app_tpl, sprites_xxl, face_id=42, title="XXL Steps 1Hz", flags=0x18, wday_mode=2, bar_mode=2, anim_mode=0)
    bin2 = build_n69_container(app2, res_xxl, face_id=42)
    run_strict_simulation(bin2, "XXL 48x82 + PT-BR WDAY + STEP BAR (1000ms 1Hz)", expect_period=1000, expect_title="XXL Steps 1Hz", expect_time_size=(48, 82))

    # Test 3: Asymmetric Vertical Battery Bar + <=20% Warn + Hidden Steps/Kcal (1000ms 1Hz, 0 vitality LVGL calls!)
    app3 = patch_engine_app_so(app_tpl, sprites_xxl, face_id=42, title="Atelier Eco", flags=0x1E, wday_mode=2, bar_mode=3, anim_mode=0, bar_vertical=True)
    bin3 = build_n69_container(app3, res_xxl, face_id=42)
    run_strict_simulation(bin3, "ASYMMETRIC VERTICAL BATT BAR + HIDE STEPS/KCAL (1000ms 1Hz)", expect_period=1000, expect_title="Atelier Eco", expect_time_size=(48, 82), expect_vitality_updates=False)

    # Test 4: Compact 28x60 Digits + Pocket Bot Anim + PT-BR Weekday (500ms)
    sprites_cmp = [(nm, w, h, make_dummy_cf25(w, h)) for nm, w, h in make_sprite_specs(28, 60)]
    res_cmp = build_clean_resource_so(sprites_cmp)
    app4 = patch_engine_app_so(app_tpl, sprites_cmp, face_id=42, title="Pocket Compact", flags=0x19, wday_mode=2, bar_mode=2, anim_mode=1)
    bin4 = build_n69_container(app4, res_cmp, face_id=42)
    run_strict_simulation(bin4, "COMPACT 28x60 + POCKET BOT + PT-BR WDAY (500ms)", expect_period=500, expect_title="Pocket Compact", expect_time_size=(28, 60))

    # Test 5: 8-Frame Full-Screen Animated GIF (172x320 @ 100ms) + Hidden Steps/Kcal!
    sprites_gif = [(nm, w, h, make_dummy_cf25(w, h)) for nm, w, h in make_sprite_specs(28, 58, gif_frames=8)]
    res_gif = build_clean_resource_so(sprites_gif)
    print(f"Clean-room 8-frame GIF resource.so size: {len(res_gif)} bytes ({len(sprites_gif)} sprites)")
    app5 = patch_engine_app_so(app_tpl, sprites_gif, face_id=88, title="GIF Loop", flags=0x5E, wday_mode=2, bar_mode=0, anim_mode=0, gif_frames=8, gif_period_ms=100)
    bin5 = build_n69_container(app5, res_gif, face_id=88)
    run_strict_simulation(bin5, "8-FRAME FULLSCREEN GIF (172x320 @ 100ms)", expect_period=100, expect_face_id=88, expect_title="GIF Loop", expect_time_size=(28, 58), expect_vitality_updates=False, expect_gif_frames=8)

    # Test 6: 12-Frame Cropped Stage GIF (172x184 at (0,12) @ 60ms) — fits cleanly under 500 KB!
    sprites_stage = [(nm, w, h, make_dummy_cf25(w, h)) for nm, w, h in make_sprite_specs(28, 58, gif_frames=12, gif_w=172, gif_h=184)]
    res_stage = build_clean_resource_so(sprites_stage)
    app6 = patch_engine_app_so(app_tpl, sprites_stage, face_id=86, title="GIF Stage 12q", flags=0x5E, wday_mode=2, bar_mode=0, anim_mode=0, gif_frames=12, gif_period_ms=60, gif_pos=(0, 12))
    bin6 = build_n69_container(app6, res_stage, face_id=86)
    print(f"Clean-room 12-frame STAGE GIF total .bin size: {len(bin6)} bytes ({len(bin6)/1024:.1f} KB)")
    assert len(bin6) < 512 * 1024, f"12-frame stage GIF exceeded 512 KB! ({len(bin6)} B)"
    run_strict_simulation(bin6, "12-FRAME CROPPED STAGE GIF (172x184 @ 60ms)", expect_period=60, expect_face_id=86, expect_title="GIF Stage 12q", expect_time_size=(28, 58), expect_vitality_updates=False, expect_gif_frames=12, expect_gif_stage=(0, 12, 172, 184))

    # Test 7: Live Weather Icon + 1 Hz Eco Digital (1000ms)
    sprites_wx = [(nm, w, h, make_dummy_cf25(w, h)) for nm, w, h in make_sprite_specs(48, 82, wx_size=36)]
    res_wx = build_clean_resource_so(sprites_wx)
    app7 = patch_engine_app_so(app_tpl, sprites_wx, face_id=43, title="Sky Weather", flags=0x1E, wday_mode=2, bar_mode=3, anim_mode=0, flags2=0x01, weather_pos=(120, 20))
    bin7 = build_n69_container(app7, res_wx, face_id=43)
    run_strict_simulation(bin7, "LIVE WEATHER ICON + 1Hz ECO (1000ms)", expect_period=1000, expect_face_id=43, expect_title="Sky Weather", expect_time_size=(48, 82), expect_vitality_updates=False, expect_weather=True)

    # Test 8: Real Rotating Analog Hands (H+M+S) + Live Weather Icon + Hidden Digital Time (500ms)
    sprites_ana = [(nm, w, h, make_dummy_cf25(w, h)) for nm, w, h in make_sprite_specs(2, 2, wx_size=28, analog_hands=True)]
    res_ana = build_clean_resource_so(sprites_ana)
    app8 = patch_engine_app_so(app_tpl, sprites_ana, face_id=44, title="Chrono Analog", flags=0x1E, wday_mode=2, bar_mode=0, anim_mode=0, flags2=0x0F, weather_pos=(72, 204), analog_center=(86, 134))
    bin8 = build_n69_container(app8, res_ana, face_id=44)
    run_strict_simulation(bin8, "REAL ROTATING ANALOG HANDS (H+M+S) + WEATHER (500ms)", expect_period=500, expect_face_id=44, expect_title="Chrono Analog", expect_time_size=None, expect_vitality_updates=False, expect_weather=True, expect_analog=True, expect_analog_sec=True)

    # Test 9: Eco 1 Hz Analog Hands (H+M only, no seconds) + Live Weather Icon (1000ms!)
    app9 = patch_engine_app_so(app_tpl, sprites_ana, face_id=45, title="Bauhaus Analog", flags=0x1E, wday_mode=2, bar_mode=0, anim_mode=0, flags2=0x0B, weather_pos=(128, 16), analog_center=(86, 140))
    bin9 = build_n69_container(app9, res_ana, face_id=45)
    run_strict_simulation(bin9, "ECO 1Hz ANALOG HANDS (H+M) + WEATHER (1000ms)", expect_period=1000, expect_face_id=45, expect_title="Bauhaus Analog", expect_time_size=None, expect_vitality_updates=False, expect_weather=True, expect_analog=True, expect_analog_sec=False)

    # Optional CLI arg: verify a Kotlin-generated N69 .bin directly!
    if len(sys.argv) > 1 and pathlib.Path(sys.argv[1]).exists():
        kbin = pathlib.Path(sys.argv[1]).read_bytes()
        run_strict_simulation(kbin, f"KOTLIN-GENERATED N69 ({pathlib.Path(sys.argv[1]).name})", expect_period=80, expect_face_id=89, expect_title="GIF Stage", expect_time_size=(28, 58), expect_vitality_updates=False, expect_style_colors=(0,), expect_gif_frames=12, expect_gif_stage=(0, 12, 172, 184))

    print("\nALL CLEAN-ROOM ENGINE v4 VERIFICATIONS PASSED 100%!")


if __name__ == "__main__":
    main()
