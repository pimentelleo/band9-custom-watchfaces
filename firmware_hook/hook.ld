_elf_base = 0x0;

SECTIONS {
    .hook_code 0x5a64 : SUBALIGN(2) {
        KEEP(*(.text.entry_style_init))
        *(.text.on_create_ext)
        *(.text.on_tick_ext)
        *(.text.helpers)
        . = ALIGN(4);
        *(.text.get_base)
        *(.text*)
        *(.rodata.str*)
        *(.rodata.cst*)
        . = 0x5eac;
    }
    .hook_data 0x6708 : SUBALIGN(4) {
        KEEP(*(.rodata.tbl))
        . = 0x6750;
        KEEP(*(.rodata.hook_cfg))
        . = 0x6770;
    }
    /DISCARD/ : { *(.ARM.attributes) *(.comment) *(.note*) *(.eh_frame*) *(.ARM.exidx*) *(.got*) *(.dynamic*) }
}
