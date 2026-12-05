/*
 * Linker script for Band 9 Active Clean-Room ARMv8-M Watchface Engine (ET_DYN app.so)
 * Mirrors Xiaomi/Actions N69 ELF32 layout:
 * - PH[0]: PT_LOAD RX (align 4): headers, .hash, .dynsym, .dynstr, .rel.dyn, .text, .rodata
 * - PH[1]: PT_LOAD RW (align 4): .data.rel.ro, .dynamic, .got, .data, .bss
 * - PH[2]: PT_DYNAMIC (align 4): .dynamic
 */

PHDRS {
    text    PT_LOAD    FILEHDR PHDRS FLAGS(5); /* R | X */
    data    PT_LOAD    FLAGS(6);               /* R | W */
    dynamic PT_DYNAMIC FLAGS(6);               /* R | W */
}

SECTIONS {
    . = SIZEOF_HEADERS;

    .hash        : ALIGN(4) { *(.hash) } :text
    .dynsym      : ALIGN(4) { *(.dynsym) } :text
    .dynstr      : ALIGN(1) { *(.dynstr) } :text
    .rel.dyn     : ALIGN(4) { *(.rel.dyn) *(.rel.*) } :text

    .text        : ALIGN(4) SUBALIGN(4) {
        *(.text .text.*)
    } :text

    .rodata      : ALIGN(4) SUBALIGN(4) {
        *(.rodata .rodata.*)
        . = ALIGN(4);
    } :text

    . = ALIGN(4);

    .data.rel.ro : ALIGN(4) SUBALIGN(4) {
        *(.data.rel.ro .data.rel.ro.*)
    } :data

    .dynamic     : ALIGN(4) {
        *(.dynamic)
    } :data :dynamic

    .got         : ALIGN(4) {
        *(.got) *(.got.plt)
    } :data

    .data        : ALIGN(4) SUBALIGN(4) {
        *(.data .data.*)
    } :data

    .bss         : ALIGN(4) SUBALIGN(4) {
        *(.bss .bss.* COMMON)
    } :data

    /DISCARD/ : {
        *(.ARM.exidx*)
        *(.ARM.extab*)
        *(.gnu.hash)
        *(.eh_frame*)
        *(.note*)
        *(.plt)
        *(.rel.plt)
    }
}
