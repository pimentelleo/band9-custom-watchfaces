#include <stdint.h>

typedef struct {
    int32_t sec;
    int32_t min;
    int32_t hour;
    int32_t wday;
    int32_t mday;
    int32_t mon;
    int32_t year;
} rtc_time_t;

typedef struct {
    void *obj_unused;        // 0x00
    void *bg;                // 0x04
    uint8_t orig_rest[0x64]; // 0x08..0x6b (timer at 0x68)
    // Extension fields (allocated via AMS_Malloc(0xe0)):
    void *sec_bars[15];      // 0x6c..0xa7
    void *sec_img[2];        // 0xa8..0xaf
    void *wday_bars[7];      // 0xb0..0xcb
    void *colon[2];          // 0xcc..0xd3
    void *ind_24h;           // 0xd4..0xd7
    int32_t last_sec;        // 0xd8..0xdb
} ext_ctx_t;

typedef void *(*fn_obj_create_t)(void *);
typedef void (*fn_obj_set_xy_t)(void *, int32_t, int32_t);
typedef void (*fn_obj_add_style_t)(void *, void *, uint32_t);
typedef void (*fn_obj_flag_t)(void *, uint32_t);
typedef void (*fn_obj_vis_t)(void *, int32_t);
typedef void (*fn_img_set_src_t)(void *, const void *);
typedef void (*fn_style_init_t)(void *);
typedef void (*fn_style_u16_t)(void *, uint16_t);
typedef void (*fn_style_u8_t)(void *, uint8_t);
typedef void (*fn_style_i32_t)(void *, int32_t);
typedef uint8_t *(*fn_user_state_t)(void);
typedef void (*fn_get_rtc_t)(rtc_time_t *);
typedef void *(*fn_memset_t)(void *, int, uint32_t);
typedef void (*fn_void_t)(void);

// Exact GOT base & offsets verified from dial15_nine.bin app.so
#define GOT_BASE                    0x78acU
#define GOT_LV_IMG_SET_CACHE_FLAG   0x00cU
#define GOT_USER_GET_STATE          0x014U
#define GOT_LV_STYLE_SET_BG_OPA     0x038U
#define GOT_LV_STYLE_INIT           0x04cU
#define GOT_LV_OBJ_SET_POS          0x054U
#define GOT_DL_OBJ_SET_VISIBLE      0x058U
#define GOT_LV_STYLE_SET_RADIUS     0x060U
#define GOT_DL_STYLE_2              0x064U
#define GOT_LV_STYLE_SET_BG_COLOR   0x070U
#define GOT_ADL_GET_RTC_TIME        0x0bcU
#define GOT_LV_STYLE_SET_BORDER_W   0x0ccU
#define GOT_MEMSET                  0x0dcU
#define GOT_DL_STYLE_BG             0x0ecU
#define GOT_LV_OBJ_SET_SIZE         0x0f8U
#define GOT_LV_OBJ_ADD_STYLE        0x0fcU
#define GOT_LV_STYLE_SET_BORDER_OPA 0x110U
#define GOT_LV_OBJ_CREATE           0x12cU
#define GOT_LV_IMG_SET_SRC          0x13cU
#define GOT_LV_IMG_CREATE           0x148U

#define VADDR_ORIG_UPDATE           0x4bd1U
#define VADDR_STYLE_PAD_ZERO        0x5a19U
#define VADDR_DATE_IMG_TBL          0x7248U
#define VADDR_G_RTC                 0x7a14U
#define VADDR_G_CTX_PTR             0x7a34U
#define VADDR_STYLES_START          0x7a38U
#define VADDR_CFG_INK_RGB565        0x5ea8U

#define GOT_FN(base, off, fn_type)  ((fn_type)(*(void **)((base) + GOT_BASE + (off))))
#define GOT_PTR(base, off)          (*(void **)((base) + GOT_BASE + (off)))

// Position-independent helper returning the exact runtime ELF load base B.
__attribute__((naked, noinline, aligned(4), section(".text.get_base")))
static uintptr_t get_elf_base(void) {
    __asm__ volatile(
        "ldr r0, 2f\n"
        "1: add r0, pc\n"
        "bx lr\n"
        ".align 2\n"
        "2: .word _elf_base - (1b + 4)\n"
    );
}

// Configurable RGB565 ink color pinned at EXACT vaddr 0x5ea8 so Android presets can patch 2 bytes!
__attribute__((section(".rodata.hook_cfg"), used))
const uint16_t g_live_ink_rgb565 = 0x18E2U; // #181F16 classic Casio dark LCD ink

__attribute__((noinline, section(".text.helpers")))
static void *make_lcd_rect(uintptr_t base, void *parent, void *style, int32_t x, int32_t y, int32_t w, int32_t h) {
    void *obj = GOT_FN(base, GOT_LV_OBJ_CREATE, fn_obj_create_t)(parent);
    if (!obj) return 0;
    GOT_FN(base, GOT_LV_OBJ_ADD_STYLE, fn_obj_add_style_t)(obj, style, 0U);
    GOT_FN(base, GOT_LV_OBJ_SET_POS, fn_obj_set_xy_t)(obj, x, y);
    GOT_FN(base, GOT_LV_OBJ_SET_SIZE, fn_obj_set_xy_t)(obj, w, h);
    return obj;
}

// Placed at EXACT 0x5a64 (replaces DL_UserStyleInit!)
__attribute__((section(".text.entry_style_init"), used))
void DL_UserStyleInit_ext(void) {
    uintptr_t base = get_elf_base();
    fn_style_init_t style_init = GOT_FN(base, GOT_LV_STYLE_INIT, fn_style_init_t);
    fn_style_init_t pad_zero = (fn_style_init_t)(base + VADDR_STYLE_PAD_ZERO);
    fn_style_u16_t set_bg = GOT_FN(base, GOT_LV_STYLE_SET_BG_COLOR, fn_style_u16_t);
    fn_style_u8_t set_opa = GOT_FN(base, GOT_LV_STYLE_SET_BG_OPA, fn_style_u8_t);
    fn_style_i32_t set_bw = GOT_FN(base, GOT_LV_STYLE_SET_BORDER_W, fn_style_i32_t);
    fn_style_u8_t set_bopa = GOT_FN(base, GOT_LV_STYLE_SET_BORDER_OPA, fn_style_u8_t);
    fn_style_i32_t set_rad = GOT_FN(base, GOT_LV_STYLE_SET_RADIUS, fn_style_i32_t);

    // Init all 9 .bss lv_style_t entries so DL_UserStyleDeinit stays 100% happy
    for (int i = 0; i < 9; i++) {
        style_init((void *)(base + VADDR_STYLES_START + (uintptr_t)(i * 8)));
    }

    // Configure dl_style_bg (black) and dl_style_2 (live LCD ink)
    void *styles[2] = { GOT_PTR(base, GOT_DL_STYLE_BG), GOT_PTR(base, GOT_DL_STYLE_2) };
    uint16_t colors[2] = { 0x0000U, *(const uint16_t *)(base + VADDR_CFG_INK_RGB565) };
    for (int k = 0; k < 2; k++) {
        void *s = styles[k];
        pad_zero(s);
        set_rad(s, 0);
        set_bg(s, colors[k]);
        set_opa(s, 0xFFU);
        set_bw(s, 0);
        set_bopa(s, 0);
    }
}

// Called every 500ms from the timer callback (0x4e7c) AND once right after on_create_ext
__attribute__((section(".text.on_tick_ext"), used))
void on_tick_ext(void) {
    uintptr_t base = get_elf_base();

    // 1. Run original dial15 time & date update (updates HH:MM, MM/DD, labels)
    ((fn_void_t)(base + VADDR_ORIG_UPDATE))();

    ext_ctx_t *ctx = *(ext_ctx_t **)(base + VADDR_G_CTX_PTR);
    if (!ctx) return;

    rtc_time_t *rtc = (rtc_time_t *)(base + VADDR_G_RTC);
    int32_t sec = rtc->sec;
    if (sec < 0) sec = 0;
    if (sec > 59) sec = 59;

    // Skip redundant LVGL invalidations if second didn't change (500ms timer ticks 2x/sec!)
    if (ctx->last_sec == sec) return;
    ctx->last_sec = sec;

    fn_obj_vis_t set_vis = GOT_FN(base, GOT_DL_OBJ_SET_VISIBLE, fn_obj_vis_t);

    // 2. Update 15-block chronograph seconds bar (0..60s -> 0..15 blocks)
    int32_t lit = (sec + 3) >> 2;
    if (lit > 15) lit = 15;
    for (int i = 0; i < 15; i++) {
        set_vis(ctx->sec_bars[i], i < lit);
    }

    // 3. Update live digital seconds (00..59) reusing img_dl15_date_0..9
    void **date_tbl = (void **)(base + VADDR_DATE_IMG_TBL);
    int32_t s10 = sec / 10;
    int32_t s1 = sec - s10 * 10;
    fn_img_set_src_t img_set_src = GOT_FN(base, GOT_LV_IMG_SET_SRC, fn_img_set_src_t);
    if (ctx->sec_img[0]) img_set_src(ctx->sec_img[0], date_tbl[s10]);
    if (ctx->sec_img[1]) img_set_src(ctx->sec_img[1], date_tbl[s1]);

    // 4. Blinking colon ':' between HH and MM (toggles cleanly every second!)
    int32_t colon_on = (sec & 1) == 0;
    set_vis(ctx->colon[0], colon_on);
    set_vis(ctx->colon[1], colon_on);

    // 5. Real weekday bar (D S T Q Q S S, 0=Sunday..6=Saturday)
    int32_t wday = rtc->wday;
    if (wday < 0 || wday > 6) wday = 0;
    for (int d = 0; d < 7; d++) {
        set_vis(ctx->wday_bars[d], d == wday);
    }

    // 6. Real 24H indicator (USER_GetState()[0x16e] == 1)
    uint8_t *ustate = GOT_FN(base, GOT_USER_GET_STATE, fn_user_state_t)();
    set_vis(ctx->ind_24h, (ustate && ustate[0x16e] == 1) ? 1 : 0);
}

// Called from APP_OnCreate right after original 24 widgets are created (replaces call to 0x4bd1 at 0x5786)
__attribute__((section(".text.on_create_ext"), used))
void on_create_ext(void) {
    uintptr_t base = get_elf_base();
    ext_ctx_t *ctx = *(ext_ctx_t **)(base + VADDR_G_CTX_PTR);
    if (!ctx || !ctx->bg) {
        ((fn_void_t)(base + VADDR_ORIG_UPDATE))();
        return;
    }

    // Zero extension area (0x6c..0xdf)
    GOT_FN(base, GOT_MEMSET, fn_memset_t)(&ctx->sec_bars[0], 0, 0x74U);
    ctx->last_sec = -1;

    void *parent = ctx->bg;
    void *style_ink = GOT_PTR(base, GOT_DL_STYLE_2);

    // 1. 15 chronograph seconds bar blocks: x = 19 + i*9, y = 168, w = 7, h = 11
    for (int i = 0; i < 15; i++) {
        ctx->sec_bars[i] = make_lcd_rect(base, parent, style_ink, 19 + i * 9, 168, 7, 11);
    }

    // 2. 2 digital seconds img widgets: (134, 134) and (145, 134), 10x14
    fn_obj_create_t img_create = GOT_FN(base, GOT_LV_IMG_CREATE, fn_obj_create_t);
    fn_obj_flag_t img_cache = GOT_FN(base, GOT_LV_IMG_SET_CACHE_FLAG, fn_obj_flag_t);
    fn_obj_set_xy_t obj_pos = GOT_FN(base, GOT_LV_OBJ_SET_POS, fn_obj_set_xy_t);
    fn_obj_set_xy_t obj_size = GOT_FN(base, GOT_LV_OBJ_SET_SIZE, fn_obj_set_xy_t);

    for (int k = 0; k < 2; k++) {
        void *im = img_create(parent);
        if (im) {
            img_cache(im, 1U);
            obj_pos(im, 134 + k * 11, 134);
            obj_size(im, 10, 14);
        }
        ctx->sec_img[k] = im;
    }

    // 3. 7 weekday underline bars (D S T Q Q S S): x = 14 + d*12, y = 144, w = 9, h = 4
    for (int d = 0; d < 7; d++) {
        ctx->wday_bars[d] = make_lcd_rect(base, parent, style_ink, 14 + d * 12, 144, 9, 4);
    }

    // 4. 2 blinking colon dots between HH and MM: (83, 223) and (83, 251), 6x8
    ctx->colon[0] = make_lcd_rect(base, parent, style_ink, 83, 223, 6, 8);
    ctx->colon[1] = make_lcd_rect(base, parent, style_ink, 83, 251, 6, 8);

    // 5. Real 24H indicator bar: (102, 144), 18x4
    ctx->ind_24h = make_lcd_rect(base, parent, style_ink, 102, 144, 18, 4);

    // Ensure g_rtc is populated on frame 0 before painting
    GOT_FN(base, GOT_ADL_GET_RTC_TIME, fn_get_rtc_t)((rtc_time_t *)(base + VADDR_G_RTC));

    // Perform initial paint immediately (also calls orig 0x4bd1!)
    on_tick_ext();
}

