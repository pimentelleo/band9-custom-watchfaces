#include <stdint.h>

typedef struct {
    int32_t sec, min, hour, wday, mday, mon, year;
} rtc_time_t;

// Naturally aligned 32-byte layout & animation config pinned at dead .rodata 0x6750..0x676f!
typedef struct {
    uint16_t ink_rgb565;     // +0x00
    uint16_t anim_rgb565;    // +0x02
    uint16_t time_y[4];      // +0x04..0x0b: H1, H2, M1, M2 Y
    uint16_t colon_y0;       // +0x0c
    uint16_t colon_y1;       // +0x0e
    uint16_t steps_y;        // +0x10: Y for STEPS & KCAL digits
    uint16_t date_y;         // +0x12: Y for MM/DD + BAT% + Battery icon
    uint16_t wday_y;         // +0x14: Y for D S T Q Q S S & 24H bars (SEC at wday_y - 10)
    uint16_t bar_y;          // +0x16: Y for 15-block 0..60 chronograph bar
    uint8_t  time_x[4];      // +0x18..0x1b: H1, H2, M1, M2 X
    uint8_t  colon_x;        // +0x1c
    uint8_t  flags;          // +0x1d: bit0=show_colon, bit1=show_live_chrono, bit2=hide_steps_kcal
    uint8_t  anim_mode;      // +0x1e: 0=off, 1=Pocket Bot blink+smile, 2=Virtual Pet hop+heart
    uint8_t  reserved;       // +0x1f
} hook_cfg_t;

typedef struct {
    void *raw[27];                // 0x00..0x6b (bg=1, time=3..6, date+batt=7..14, kcal+steps=15..25, timer=26)
    // Extension (AMS_Malloc(0xf8) = 248 bytes):
    void *sec_bars[15];           // 0x6c..0xa7
    void *sec_img[2];             // 0xa8..0xaf
    void *wday_bars[7];           // 0xb0..0xcb
    void *colon[2];               // 0xcc..0xd3
    void *ind_24h;                // 0xd4..0xd7
    int32_t last_sec;             // 0xd8..0xdb
    void *anim[5];                // 0xdc..0xef
} ext_ctx_t;

typedef void *(*fn_p1_t)(void *);
typedef void (*fn_v1_t)(void *);
typedef void (*fn_v2u_t)(void *, uint32_t);
typedef void (*fn_v2i_t)(void *, int32_t);
typedef void (*fn_v2p_t)(void *, const void *);
typedef void (*fn_v3i_t)(void *, int32_t, int32_t);
typedef void (*fn_v3p_t)(void *, void *, uint32_t);
typedef uint8_t *(*fn_u8p_t)(void);
typedef void *(*fn_mem_t)(void *, int, uint32_t);
typedef void (*fn_v0_t)(void);

#define GOT_BASE         0x78acU
#define G_IMG_CACHE      (0x00cU >> 2)
#define G_USER_STATE     (0x014U >> 2)
#define G_ST_BG_OPA      (0x038U >> 2)
#define G_ST_INIT        (0x04cU >> 2)
#define G_OBJ_POS        (0x054U >> 2)
#define G_OBJ_VIS        (0x058U >> 2)
#define G_ST_RADIUS      (0x060U >> 2)
#define G_STYLE_2        (0x064U >> 2)
#define G_ST_BG_COL      (0x070U >> 2)
#define G_STYLE_CONT     (0x0acU >> 2)
#define G_GET_RTC        (0x0bcU >> 2)
#define G_ST_BDR_W       (0x0ccU >> 2)
#define G_MEMSET         (0x0dcU >> 2)
#define G_STYLE_BG       (0x0ecU >> 2)
#define G_OBJ_SIZE       (0x0f8U >> 2)
#define G_OBJ_ADD_ST     (0x0fcU >> 2)
#define G_OBJ_CREATE     (0x12cU >> 2)
#define G_IMG_SRC        (0x13cU >> 2)
#define G_IMG_CREATE     (0x148U >> 2)

#define VADDR_ORIG_UPDATE    0x4bd1U
#define VADDR_PAD_ZERO       0x5a19U
#define VADDR_DATE_TBL       0x7248U
#define VADDR_G_RTC          0x7a14U
#define VADDR_G_CTX_PTR      0x7a34U
#define VADDR_STYLES_START   0x7a38U
#define VADDR_TBL            0x6708U
#define VADDR_CFG            0x6750U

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

// Strictly 4-byte aligned static table pinned at dead .rodata 0x6708..0x6744 (60 bytes):
// [0..7]   date+batt X coords (raw[7..14])
// [8..18]  kcal+steps X coords (raw[15..25])
// [19]     0 pad -> byte 20 (0x671c) is 4-BYTE ALIGNED!
// [20..59] 10 x 4-byte aligned anim entries: {x, y, w, h | (use_anim_style << 7)}
//          Mode 1 (Pocket Bot): offset 20 (0..4), Mode 2 (Virtual Pet): offset 40 (5..9)
__attribute__((aligned(4), section(".rodata.tbl"), used))
const uint8_t g_static_tbl[60] = {
    14, 24, 40, 50, 134, 89, 99, 109,
    112, 124, 136, 148, 118, 13, 25, 37, 49, 61, 18, 0,
    // Mode 1 (Pocket Bot): 2 eyelid masks (style=1) + 2 blink lines (style=0) + happy smile gleam (style=0)
    42, 136, 20, 18 | 0x80,   110, 136, 20, 18 | 0x80,
    44, 144, 16,  4,          112, 144, 16,  4,
    76, 166, 20,  4,
    // Mode 2 (Virtual Pet): 4 hopping ear/paw pixels (style=0) + 1 pulsing heart (style=1)
    54, 134, 10,  8,          108, 134, 10,  8,
    58, 138,  8,  6,          106, 138,  8,  6,
   128, 128, 12, 10 | 0x80,
};

// Default CLASSIC_SPLIT Casio config pinned at dead .rodata 0x6750..0x676f (32 bytes, 4-byte aligned)
__attribute__((aligned(4), section(".rodata.hook_cfg"), used))
const hook_cfg_t g_hook_cfg = {
    .ink_rgb565  = 0x18E2U,
    .anim_rgb565 = 0xC77BU,
    .time_y      = { 204, 204, 204, 204 },
    .colon_y0    = 223,
    .colon_y1    = 251,
    .steps_y     = 16,
    .date_y      = 293,
    .wday_y      = 144,
    .bar_y       = 168,
    .time_x      = { 12, 47, 93, 128 },
    .colon_x     = 83,
    .flags       = 0x03U,
    .anim_mode   = 0x00U,
    .reserved    = 0,
};

// Unified widget creator: wh_m = w | (h << 8) | (mode << 16):
// mode 0 = rect(ink), mode 1 = rect(anim), mode 2 = lv_img(cached)
__attribute__((noinline, section(".text.helpers")))
static void *mk(void **got, int32_t x, int32_t y, uint32_t wh_m) {
    ext_ctx_t *ctx = *(ext_ctx_t **)((uint8_t *)got + (VADDR_G_CTX_PTR - GOT_BASE));
    uint32_t m = wh_m >> 16;
    void *o = ((fn_p1_t)got[m == 2U ? G_IMG_CREATE : G_OBJ_CREATE])(ctx->raw[1]);
    if (o) {
        if (m == 2U) ((fn_v2u_t)got[G_IMG_CACHE])(o, 1U);
        else ((fn_v3p_t)got[G_OBJ_ADD_ST])(o, got[m ? G_STYLE_CONT : G_STYLE_2], 0U);
        ((fn_v3i_t)got[G_OBJ_POS])(o, x, y);
        ((fn_v3i_t)got[G_OBJ_SIZE])(o, (int32_t)(wh_m & 0xFFU), (int32_t)((wh_m >> 8) & 0xFFU));
    }
    return o;
}

#define WH(w, h, m) ((uint32_t)(w) | ((uint32_t)(h) << 8) | ((uint32_t)(m) << 16))

__attribute__((section(".text.entry_style_init"), used))
void DL_UserStyleInit_ext(void) {
    uintptr_t base = get_elf_base();
    void **got = (void **)(base + GOT_BASE);
    const hook_cfg_t *cfg = (const hook_cfg_t *)(base + VADDR_CFG);

    for (int i = 0; i < 9; i++) {
        ((fn_v1_t)got[G_ST_INIT])((void *)(base + VADDR_STYLES_START + (uintptr_t)(i * 8)));
    }
    ((fn_v1_t)(base + VADDR_PAD_ZERO))(got[G_STYLE_BG]);
    for (int k = 0; k < 3; k++) {
        void *s = got[k == 0 ? G_STYLE_BG : (k == 1 ? G_STYLE_2 : G_STYLE_CONT)];
        ((fn_v2i_t)got[G_ST_RADIUS])(s, 0);
        ((fn_v2u_t)got[G_ST_BG_COL])(s, k == 0 ? 0U : (k == 1 ? cfg->ink_rgb565 : cfg->anim_rgb565));
        ((fn_v2u_t)got[G_ST_BG_OPA])(s, 0xFFU);
        ((fn_v2i_t)got[G_ST_BDR_W])(s, 0);
    }
}

__attribute__((section(".text.on_tick_ext"), used))
void on_tick_ext(void) {
    uintptr_t base = get_elf_base();
    ((fn_v0_t)(base + VADDR_ORIG_UPDATE))();

    ext_ctx_t *ctx = *(ext_ctx_t **)(base + VADDR_G_CTX_PTR);
    if (!ctx) return;

    rtc_time_t *rtc = (rtc_time_t *)(base + VADDR_G_RTC);
    uint32_t sec = (uint32_t)rtc->sec;
    if (sec > 59U) sec = 0U;
    if (ctx->last_sec == (int32_t)sec) return;
    ctx->last_sec = (int32_t)sec;

    void **got = (void **)(base + GOT_BASE);
    const hook_cfg_t *cfg = (const hook_cfg_t *)(base + VADDR_CFG);
    fn_v2i_t setv = (fn_v2i_t)got[G_OBJ_VIS];

    int32_t lit = (int32_t)((sec + 3U) >> 2);
    for (int i = 0; i < 15; i++) setv(ctx->sec_bars[i], i < lit);

    void **dtbl = (void **)(base + VADDR_DATE_TBL);
    uint32_t s10 = sec / 10U;
    fn_v2p_t isrc = (fn_v2p_t)got[G_IMG_SRC];
    if (ctx->sec_img[0]) {
        isrc(ctx->sec_img[0], dtbl[s10]);
        isrc(ctx->sec_img[1], dtbl[sec - s10 * 10U]);
    }

    uint32_t wday = (uint32_t)rtc->wday; if (wday > 6U) wday = 0U;
    for (int d = 0; d < 7; d++) setv(ctx->wday_bars[d], d == (int)wday);

    uint8_t *us = ((fn_u8p_t)got[G_USER_STATE])();
    setv(ctx->ind_24h, us[0x16e] == 1);

    int32_t even = (sec & 1U) == 0U;
    setv(ctx->colon[0], even);
    setv(ctx->colon[1], even);

    uint32_t mask = (cfg->anim_mode == 1U)
        ? ((((sec & 3U) == 3U) ? 0x0FU : 0U) | (even ? 0x10U : 0U))
        : (even ? 0x0CU : 0x13U);
    for (int i = 0; i < 5; i++) setv(ctx->anim[i], (mask >> i) & 1U);
}

__attribute__((section(".text.on_create_ext"), used))
void on_create_ext(void) {
    uintptr_t base = get_elf_base();
    ext_ctx_t *ctx = *(ext_ctx_t **)(base + VADDR_G_CTX_PTR);
    if (!ctx) return;

    void **got = (void **)(base + GOT_BASE);
    const hook_cfg_t *cfg = (const hook_cfg_t *)(base + VADDR_CFG);
    const uint8_t *tbl = (const uint8_t *)(base + VADDR_TBL);
    fn_v3i_t pos = (fn_v3i_t)got[G_OBJ_POS];
    fn_v2i_t setv = (fn_v2i_t)got[G_OBJ_VIS];

    int32_t sy = cfg->steps_y;
    int32_t sk = (cfg->flags & 4U) == 0U;
    for (int i = 0; i < 23; i++) {
        void *o = ctx->raw[3 + i];
        if (!o) continue;
        int32_t x, y;
        if (i < 4) {
            x = cfg->time_x[i]; y = cfg->time_y[i];
        } else if (i < 12) {
            x = tbl[i - 4]; y = cfg->date_y;
        } else {
            int j = i - 12;
            x = tbl[8 + j]; y = sy + ((j == 4 || j == 10) ? 30 : 0);
            setv(o, sk);
        }
        pos(o, x, y);
    }

    ((fn_mem_t)got[G_MEMSET])(&ctx->sec_bars[0], 0, 0x84U);
    ctx->last_sec = -1;

    if (cfg->flags & 2U) {
        int32_t wy = cfg->wday_y;
        for (int i = 0; i < 15; i++) ctx->sec_bars[i] = mk(got, 19 + i * 9, cfg->bar_y, WH(7, 11, 0));
        for (int k = 0; k < 2; k++) ctx->sec_img[k] = mk(got, 134 + k * 11, wy - 10, WH(10, 14, 2));
        for (int d = 0; d < 7; d++) ctx->wday_bars[d] = mk(got, 14 + d * 12, wy, WH(9, 4, 0));
        ctx->ind_24h = mk(got, 102, wy, WH(18, 4, 0));
    }

    if (cfg->flags & 1U) {
        ctx->colon[0] = mk(got, cfg->colon_x, cfg->colon_y0, WH(6, 8, 0)); ctx->colon[1] = mk(got, cfg->colon_x, cfg->colon_y1, WH(6, 8, 0));
    }

    uint32_t am = cfg->anim_mode;
    if (am) {
        // Strictly 4-byte aligned reads (offset 20 or 40)!
        const uint32_t *atbl = (const uint32_t *)(tbl + (am == 1U ? 20 : 40));
        for (int i = 0; i < 5; i++) {
            uint32_t v = atbl[i];
            ctx->anim[i] = mk(got, (int32_t)(v & 0xFFU), (int32_t)((v >> 8) & 0xFFU), WH((v >> 16) & 0xFFU, (v >> 24) & 0x7FU, v >> 31));
        }
    }

    ((fn_v1_t)got[G_GET_RTC])((void *)(base + VADDR_G_RTC));
    on_tick_ext();
}



