_elf_base = 0x0;

SECTIONS {
    .hook_code 0x5a64 : SUBALIGN(4) {
        KEEP(*(.text.entry_style_init))
        *(.text.on_create_ext)
        *(.text.on_tick_ext)
        *(.text.helpers)
        *(.text.get_base)
        *(.text*)
        *(.rodata.str*)
        *(.rodata.cst*)
        . = 0x5ea8;
        KEEP(*(.rodata.hook_cfg))
        . = 0x5eac;
    }
    /DISCARD/ : { *(.ARM.attributes) *(.comment) *(.note*) *(.eh_frame*) *(.ARM.exidx*) *(.got*) *(.dynamic*) }
}
