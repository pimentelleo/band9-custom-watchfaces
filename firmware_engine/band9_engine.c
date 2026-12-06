/*
 * Band 9 Active Clean-Room ARMv8-M Watchface Engine (GPL-3.0)
 * Target: Xiaomi Smart Band 9 Active (N69 / Actions ATS3085E, Cortex-M33 Thumb-2)
 *
 * 100% clean-room open-source C engine compiled as ET_DYN ELF32 (app.so).
 * Zero proprietary Xiaomi code; eliminates dial15_nine.bin dependency completely.
 *
 * Efficiency highlights:
 * - Full dirty-tracking across every widget (hour, minute, second, date, weekday,
 *   24h indicator, chronograph bars, battery %, battery icon, steps, kcal, anim).
 * - Zero redundant LVGL invalidations or SPI LCD redraws when values don't change.
 * - Adaptive timer period (500ms when seconds/colon/anim active, 1000ms static).
 * - Zero CPU wakeups while screen is off (timer deleted in APP_OnStop).
 * - Strictly 4-byte aligned data & -mno-unaligned-access (Cortex-M33 UNALIGN_TRP=1 safe).
 */

#include <stdint.h>
#include <stddef.h>

/* ============================================================================
 * Band 9 Active RTOS / AMS / LVGL Firmware Imports (resolved by watch dlmodule)
 * ============================================================================ */

typedef struct {
    int32_t sec;         /* +0x00: 0..59 */
    int32_t min;         /* +0x04: 0..59 */
    int32_t hour;        /* +0x08: 0..23 */
    int32_t wday;        /* +0x0c: 0=Sun..6=Sat */
    int32_t mday;        /* +0x10: 1..31 */
    int32_t mon;         /* +0x14: 1..12 */
    int32_t year;        /* +0x18 */
    int32_t reserved[9]; /* +0x1c..0x3f: Firmware writes >=32B (0x20); 64B total prevents any overflow */
} rtc_time_t;

typedef struct {
    uint32_t pad0[3];
    const char *name; /* +0x0c */
    uint32_t pad1;
    void *root;       /* +0x14 */
} ams_app_t;

typedef struct {
    uint32_t pad0;    /* +0x00 */
    uint32_t id;      /* +0x04 */
    uint32_t len;     /* +0x08 */
    void    *data;    /* +0x0c */
} ams_event_t;

typedef struct {
    void  (*on_prepare)(ams_app_t *app);
    void *(*on_create)(ams_app_t *app);
    void  (*on_start)(ams_app_t *app);
    void *reserved;
    void  (*on_stop)(ams_app_t *app);
    void *(*on_destroy)(ams_app_t *app);
    int   (*on_event)(ams_event_t *evt);
    void  (*on_gesture)(uint32_t *code);
} ams_app_ops_t;

typedef struct {
    uint32_t reserved0[3];
    const char *name;
    uint32_t attr;
    uint32_t reserved1[3];
    const ams_app_ops_t *ops;
} ams_app_info_t;

typedef struct {
    uint32_t header;       /* cf | (w << 10) | (h << 21) */
    uint32_t data_size;    /* exact byte size of pixel map in resource.so */
    const uint8_t *data;   /* R_ARM_ABS32 -> wf_*_map in resource.so */
} lv_img_dsc_t;

typedef struct {
    uint32_t words[4];     /* Firmware lv_style_t is 8B; 16B provides safety margin */
} wf_lv_style_t;

/* AMS & system imports */
extern int            AMS_AppRegister(const ams_app_info_t *info);
extern int            AMS_AppUninstall(const ams_app_info_t *info);
extern void          *AMS_Malloc(uint32_t size);
extern void           AMS_FreeMem(void *ptr);
extern ams_app_t     *AMS_GetCurApp(void);
extern void           AMS_SwitchRunApp(const char *name, uint32_t mode);
extern void           AMS_SwitchRunApp4(const char *name, uint32_t a1, uint32_t a2,
                                        uint32_t a3, uint32_t a4, const char *from);
extern void           UX_DialWfGetName(const char *name);
extern void           UX_DialWfGetTitle(const char *title);
extern void           UX_DialWfGetThumbnail(const lv_img_dsc_t *dsc);
extern void           ADL_GetRtcTime(rtc_time_t *out);
extern const uint8_t *USER_GetState(void);
extern uint32_t       USER_24To12Hour(uint32_t h24);
extern uint32_t       USER_PreferencesCarpalDetachmentLockState(uint32_t a, uint32_t b);
extern const uint8_t *UX_VitalityGetCurAppData(void);

/* LVGL imports */
extern void          *lv_obj_create(void *parent);
extern void           GUI_ObjClean(void *obj);
extern void           lv_obj_set_pos(void *obj, int32_t x, int32_t y);
extern void           lv_obj_set_size(void *obj, int32_t w, int32_t h);
extern void           lv_obj_add_style(void *obj, void *style, uint32_t selector);
extern void           lv_obj_add_flag(void *obj, uint32_t flag);
extern void           lv_obj_clear_flag(void *obj, uint32_t flag);
extern void           lv_obj_set_scrollbar_mode(void *obj, uint32_t mode);
extern void           lv_obj_add_event_cb(void *obj, void (*cb)(void *), uint32_t filter, void *ud);
extern uint32_t       lv_event_get_code(void *evt);
extern void          *lv_img_create(void *parent);
extern void           lv_img_set_src(void *img, const void *src);
extern void           lv_img_set_src_cache_flag(void *img, uint32_t flag);
extern void           lv_img_set_antialias(void *img, uint32_t en);
extern void           lv_style_init(void *style);
extern void           lv_style_reset(void *style);
extern void           lv_style_set_bg_color(void *style, uint32_t rgb565);
extern void           lv_style_set_bg_opa(void *style, uint32_t opa);
extern void           lv_style_set_border_width(void *style, int32_t w);
extern void           lv_style_set_radius(void *style, int32_t r);
extern void           lv_style_set_pad_top(void *style, int32_t v);
extern void           lv_style_set_pad_bottom(void *style, int32_t v);
extern void           lv_style_set_pad_left(void *style, int32_t v);
extern void           lv_style_set_pad_right(void *style, int32_t v);
extern void          *lv_timer_create(void (*cb)(void *), uint32_t period_ms, void *ud);
extern void           lv_timer_del(void *timer);
extern int            strcmp(const char *a, const char *b);
extern void          *memset(void *dst, int c, uint32_t n);

/* ============================================================================
 * External Image Pixel Maps (exported by clean-room resource.so)
 * ============================================================================ */

extern const uint8_t wf_bg_map[];
extern const uint8_t wf_preview_map[];
extern const uint8_t wf_time_0_map[];
extern const uint8_t wf_time_1_map[];
extern const uint8_t wf_time_2_map[];
extern const uint8_t wf_time_3_map[];
extern const uint8_t wf_time_4_map[];
extern const uint8_t wf_time_5_map[];
extern const uint8_t wf_time_6_map[];
extern const uint8_t wf_time_7_map[];
extern const uint8_t wf_time_8_map[];
extern const uint8_t wf_time_9_map[];
extern const uint8_t wf_steps_0_map[];
extern const uint8_t wf_steps_1_map[];
extern const uint8_t wf_steps_2_map[];
extern const uint8_t wf_steps_3_map[];
extern const uint8_t wf_steps_4_map[];
extern const uint8_t wf_steps_5_map[];
extern const uint8_t wf_steps_6_map[];
extern const uint8_t wf_steps_7_map[];
extern const uint8_t wf_steps_8_map[];
extern const uint8_t wf_steps_9_map[];
extern const uint8_t wf_date_0_map[];
extern const uint8_t wf_date_1_map[];
extern const uint8_t wf_date_2_map[];
extern const uint8_t wf_date_3_map[];
extern const uint8_t wf_date_4_map[];
extern const uint8_t wf_date_5_map[];
extern const uint8_t wf_date_6_map[];
extern const uint8_t wf_date_7_map[];
extern const uint8_t wf_date_8_map[];
extern const uint8_t wf_date_9_map[];
extern const uint8_t wf_batt_0_map[];
extern const uint8_t wf_batt_1_map[];
extern const uint8_t wf_batt_2_map[];
extern const uint8_t wf_batt_3_map[];
extern const uint8_t wf_batt_4_map[];
extern const uint8_t wf_batt_5_map[];
extern const uint8_t wf_batt_6_map[];
extern const uint8_t wf_batt_7_map[];
extern const uint8_t wf_batt_8_map[];
extern const uint8_t wf_batt_9_map[];
extern const uint8_t wf_batt_10_map[];
extern const uint8_t wf_lbl_steps_map[];
extern const uint8_t wf_lbl_kcal_map[];

#define LV_IMG_HDR(w, h) (25U | ((uint32_t)(w) << 10) | ((uint32_t)(h) << 21))

enum {
    IMG_BG        = 0,
    IMG_PREVIEW   = 1,
    IMG_TIME_0    = 2,   /* 2..11  */
    IMG_STEPS_0   = 12,  /* 12..21 */
    IMG_DATE_0    = 22,  /* 22..31 */
    IMG_BATT_0    = 32,  /* 32..42 */
    IMG_LBL_STEPS = 43,
    IMG_LBL_KCAL  = 44,
    IMG_COUNT     = 45
};

/*
 * Magic-prefixed contiguous LVGL image descriptor block in .data.rel.ro.
 * Android's N69CleanRoomBuilder locates "IDB9" and updates each entry's
 * header & data_size to match the freshly quantized cf=25 maps in resource.so,
 * while the ELF R_ARM_ABS32 relocations at +8 resolve directly into resource.so.
 */
typedef struct {
    uint32_t     magic;            /* 0x39424449 = "IDB9" */
    uint32_t     count;            /* 45 */
    lv_img_dsc_t dsc[IMG_COUNT];
} wf_img_table_t;

__attribute__((aligned(4), used, visibility("hidden")))
static const wf_img_table_t g_imgs = {
    .magic = 0x39424449U,
    .count = IMG_COUNT,
    .dsc = {
        { LV_IMG_HDR(172, 320), 0U, wf_bg_map },
        { LV_IMG_HDR(124, 222), 0U, wf_preview_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_0_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_1_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_2_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_3_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_4_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_5_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_6_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_7_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_8_map },
        { LV_IMG_HDR(32,  76),  0U, wf_time_9_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_0_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_1_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_2_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_3_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_4_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_5_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_6_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_7_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_8_map },
        { LV_IMG_HDR(12,  28),  0U, wf_steps_9_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_0_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_1_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_2_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_3_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_4_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_5_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_6_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_7_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_8_map },
        { LV_IMG_HDR(10,  14),  0U, wf_date_9_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_0_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_1_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_2_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_3_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_4_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_5_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_6_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_7_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_8_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_9_map },
        { LV_IMG_HDR(24,  14),  0U, wf_batt_10_map },
        { LV_IMG_HDR(50,  20),  0U, wf_lbl_steps_map },
        { LV_IMG_HDR(36,  20),  0U, wf_lbl_kcal_map },
    }
};

/* ============================================================================
 * Patchable Watchface Configuration Block (108 bytes, strictly 4-byte aligned)
 * ============================================================================ */

#define WF_FLAG_COLON             (1U << 0)
#define WF_FLAG_LIVE_CHRONO       (1U << 1)
#define WF_FLAG_HIDE_STEPS_KCAL   (1U << 2)
#define WF_FLAG_DATE_DMY          (1U << 3)
#define WF_FLAG_HIDE_LEAD_ZEROS   (1U << 4)

#define PACK_RECT(x, y, w, h, anim) \
    ((uint32_t)(x) | ((uint32_t)(y) << 8) | ((uint32_t)(w) << 16) | \
     (((uint32_t)(h) | ((uint32_t)(anim) << 7)) << 24))

typedef struct {
    uint32_t magic;          /* +0x00: 0x39424657 ("WFB9") */
    uint32_t version;        /* +0x04: 1 */
    char     ams_name[16];   /* +0x08: "dial_15\0" (patched to "dial_%02d") */
    char     title[32];      /* +0x18: Carousel title (ASCII, NUL-terminated) */
    uint16_t ink_rgb565;     /* +0x38: Active live bars / colon / weekday color */
    uint16_t anim_rgb565;    /* +0x3a: Secondary animation color */
    uint16_t time_y[4];      /* +0x3c..0x43: H1, H2, M1, M2 Y */
    uint16_t colon_y0;       /* +0x44 */
    uint16_t colon_y1;       /* +0x46 */
    uint16_t steps_y;        /* +0x48 */
    uint16_t date_y;         /* +0x4a */
    uint16_t wday_y;         /* +0x4c */
    uint16_t bar_y;          /* +0x4e */
    uint8_t  time_x[4];      /* +0x50..0x53: H1, H2, M1, M2 X */
    uint8_t  colon_x;        /* +0x54 */
    uint8_t  flags;          /* +0x55: WF_FLAG_* bitmask */
    uint8_t  anim_mode;      /* +0x56: 0=off, 1=blink_bot, 2=5rect_alternating */
    uint8_t  reserved;       /* +0x57 */
    uint32_t anim_rects[5];  /* +0x58..0x6b: 5 x packed {x, y, w, h | (anim<<7)} */
} wf_engine_cfg_t;

__attribute__((aligned(4), used, visibility("hidden")))
const wf_engine_cfg_t g_cfg = {
    .magic       = 0x39424657U,
    .version     = 1U,
    .ams_name    = "dial_15",
    .title       = "Band9 Studio",
    .ink_rgb565  = 0x18E2U,
    .anim_rgb565 = 0xC77BU,
    .time_y      = { 204U, 204U, 204U, 204U },
    .colon_y0    = 223U,
    .colon_y1    = 251U,
    .steps_y     = 16U,
    .date_y      = 293U,
    .wday_y      = 144U,
    .bar_y       = 168U,
    .time_x      = { 12U, 47U, 93U, 128U },
    .colon_x     = 83U,
    .flags       = WF_FLAG_COLON | WF_FLAG_LIVE_CHRONO,
    .anim_mode   = 0U,
    .reserved    = 0U,
    .anim_rects  = {
        PACK_RECT(42,  136, 20, 18, 1),
        PACK_RECT(110, 136, 20, 18, 1),
        PACK_RECT(44,  144, 16,  4, 0),
        PACK_RECT(112, 144, 16,  4, 0),
        PACK_RECT(76,  166, 20,  4, 0),
    }
};

/* Prevent compile-time constant folding of patchable g_cfg fields */
static inline const wf_engine_cfg_t *get_cfg(void) {
    const wf_engine_cfg_t *p = &g_cfg;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Runtime Context & Dirty-Tracking State (allocated in AMS_Malloc, zero leaks)
 * ============================================================================ */

typedef struct {
    void *root_cont;
    void *bg_img;
    void *time_img[4];     /* H1, H2, M1, M2 */
    void *date_img[4];     /* D0, D1, D2, D3 */
    void *batt_icon;
    void *batt_img[3];     /* B100, B10, B1 */
    void *steps_img[5];    /* S10000..S1 */
    void *kcal_img[4];     /* K1000..K1 */
    void *lbl_steps;
    void *lbl_kcal;
    void *sec_bars[15];
    void *sec_img[2];
    void *wday_bars[7];
    void *colon[2];
    void *ind_24h;
    void *anim[5];
    void *timer;

    /* Dirty-tracking cache: only touch LVGL when a displayed value actually changes */
    int32_t  last_raw_hour;
    int32_t  last_disp_h;
    int32_t  last_min;
    int32_t  last_sec;
    int32_t  last_s10;
    int32_t  last_mon;
    int32_t  last_mday;
    int32_t  last_wday;
    int32_t  last_is24h;
    int32_t  last_lit_bars;
    int32_t  last_colon_on;
    int32_t  last_batt;
    int32_t  last_batt_lvl;
    int32_t  last_steps;
    int32_t  last_kcal;
    uint32_t last_anim_mask;
} wf_ctx_t;

static rtc_time_t    g_rtc;
static wf_ctx_t     *g_ctx = NULL;
static wf_lv_style_t g_style_bg;
static wf_lv_style_t g_style_ink;
static wf_lv_style_t g_style_anim;
static uint32_t      g_styles_ready = 0U;

/* ============================================================================
 * Helpers (strictly aligned, small Thumb-2 footprint)
 * ============================================================================ */

/* Force GOT-indirect calls (R_ARM_GLOB_DAT, zero PLT/R_ARM_JUMP_SLOT) matching Actions dlmodule ABI */
#define F(fn) ({ __typeof__(&(fn)) _f = &(fn); __asm__("" : "+r"(_f)); _f; })

static void set_visible(void *obj, uint32_t visible) {
    if (!obj) return;
    if (visible) {
        F(lv_obj_clear_flag)(obj, 1U); /* LV_OBJ_FLAG_HIDDEN */
    } else {
        F(lv_obj_add_flag)(obj, 1U);
    }
}

static void init_styles(void) {
    if (g_styles_ready) return;
    const wf_engine_cfg_t *cfg = get_cfg();

    F(lv_style_init)(&g_style_bg);
    F(lv_style_set_pad_top)(&g_style_bg, 0);
    F(lv_style_set_pad_bottom)(&g_style_bg, 0);
    F(lv_style_set_pad_left)(&g_style_bg, 0);
    F(lv_style_set_pad_right)(&g_style_bg, 0);
    F(lv_style_set_radius)(&g_style_bg, 0);
    F(lv_style_set_bg_color)(&g_style_bg, 0U);
    F(lv_style_set_bg_opa)(&g_style_bg, 255U);
    F(lv_style_set_border_width)(&g_style_bg, 0);

    F(lv_style_init)(&g_style_ink);
    F(lv_style_set_radius)(&g_style_ink, 0);
    F(lv_style_set_bg_color)(&g_style_ink, cfg->ink_rgb565);
    F(lv_style_set_bg_opa)(&g_style_ink, 255U);
    F(lv_style_set_border_width)(&g_style_ink, 0);

    F(lv_style_init)(&g_style_anim);
    F(lv_style_set_radius)(&g_style_anim, 0);
    F(lv_style_set_bg_color)(&g_style_anim, cfg->anim_rgb565);
    F(lv_style_set_bg_opa)(&g_style_anim, 255U);
    F(lv_style_set_border_width)(&g_style_anim, 0);

    g_styles_ready = 1U;
}

static void deinit_styles(void) {
    if (!g_styles_ready) return;
    F(lv_style_reset)(&g_style_bg);
    F(lv_style_reset)(&g_style_ink);
    F(lv_style_reset)(&g_style_anim);
    g_styles_ready = 0U;
}

static void *create_img(void *parent, uint32_t dsc_idx, int32_t x, int32_t y, int32_t w, int32_t h) {
    void *o = F(lv_img_create)(parent);
    if (!o) return NULL;
    F(lv_img_set_src_cache_flag)(o, 1U);
    F(lv_img_set_src)(o, &g_imgs.dsc[dsc_idx]);
    F(lv_obj_set_pos)(o, x, y);
    F(lv_obj_set_size)(o, w, h);
    F(lv_img_set_antialias)(o, 1U);
    return o;
}

static void *create_rect(void *parent, wf_lv_style_t *st, int32_t x, int32_t y, int32_t w, int32_t h) {
    void *o = F(lv_obj_create)(parent);
    if (!o) return NULL;
    F(lv_obj_add_style)(o, st, 0U);
    F(lv_obj_set_pos)(o, x, y);
    F(lv_obj_set_size)(o, w, h);
    return o;
}

static void init_dirty_cache(wf_ctx_t *ctx) {
    ctx->last_raw_hour  = -1;
    ctx->last_disp_h    = -1;
    ctx->last_min       = -1;
    ctx->last_sec       = -1;
    ctx->last_s10       = -1;
    ctx->last_mon       = -1;
    ctx->last_mday      = -1;
    ctx->last_wday      = -1;
    ctx->last_is24h     = -1;
    ctx->last_lit_bars  = -1;
    ctx->last_colon_on  = -1;
    ctx->last_batt      = -1;
    ctx->last_batt_lvl  = -1;
    ctx->last_steps     = -1;
    ctx->last_kcal      = -1;
    ctx->last_anim_mask = 0xFFFFFFFFU;
}

/* ============================================================================
 * Dirty-Tracked Updaters (zero unnecessary LVGL redraws)
 * ============================================================================ */

static void update_battery(uint32_t batt) {
    wf_ctx_t *ctx = g_ctx;
    if (!ctx) return;
    if (batt > 100U) batt = 100U;
    if ((int32_t)batt == ctx->last_batt) return;
    ctx->last_batt = (int32_t)batt;

    uint32_t lvl = (batt == 0U) ? 0U : ((batt + 9U) / 10U);
    if (lvl > 10U) lvl = 10U;
    if ((int32_t)lvl != ctx->last_batt_lvl) {
        ctx->last_batt_lvl = (int32_t)lvl;
        if (ctx->batt_icon) F(lv_img_set_src)(ctx->batt_icon, &g_imgs.dsc[IMG_BATT_0 + lvl]);
    }

    uint32_t d0 = batt / 100U;
    uint32_t rem = batt - d0 * 100U;
    uint32_t d1 = rem / 10U;
    uint32_t d2 = rem - d1 * 10U;
    uint32_t hide_lz = (get_cfg()->flags & WF_FLAG_HIDE_LEAD_ZEROS) != 0U;

    if (ctx->batt_img[0]) {
        uint32_t show0 = (!hide_lz) || (batt >= 100U);
        set_visible(ctx->batt_img[0], show0);
        if (show0) F(lv_img_set_src)(ctx->batt_img[0], &g_imgs.dsc[IMG_DATE_0 + d0]);
    }
    if (ctx->batt_img[1]) {
        uint32_t show1 = (!hide_lz) || (batt >= 10U);
        set_visible(ctx->batt_img[1], show1);
        if (show1) F(lv_img_set_src)(ctx->batt_img[1], &g_imgs.dsc[IMG_DATE_0 + d1]);
    }
    if (ctx->batt_img[2]) {
        F(lv_img_set_src)(ctx->batt_img[2], &g_imgs.dsc[IMG_DATE_0 + d2]);
    }
}

static void update_vitality(const uint8_t *vit) {
    wf_ctx_t *ctx = g_ctx;
    if (!ctx || !vit) return;
    const wf_engine_cfg_t *cfg = get_cfg();
    if (cfg->flags & WF_FLAG_HIDE_STEPS_KCAL) return;

    uint32_t hide_lz = (cfg->flags & WF_FLAG_HIDE_LEAD_ZEROS) != 0U;

    /* Steps: uint32_t at offset +0x13c (4-byte aligned), clamped to 99999 */
    uint32_t steps = *(const uint32_t *)(vit + 0x13cU);
    if (steps > 99999U) steps = 99999U;
    if ((int32_t)steps != ctx->last_steps) {
        ctx->last_steps = (int32_t)steps;
        uint32_t v = steps;
        uint32_t digs[5];
        for (int i = 4; i >= 0; i--) {
            uint32_t q = v / 10U;
            digs[i] = v - q * 10U;
            v = q;
        }
        uint32_t started = hide_lz ? 0U : 1U;
        for (int i = 0; i < 5; i++) {
            if (digs[i] != 0U || i == 4) started = 1U;
            if (ctx->steps_img[i]) {
                set_visible(ctx->steps_img[i], started);
                if (started) F(lv_img_set_src)(ctx->steps_img[i], &g_imgs.dsc[IMG_STEPS_0 + digs[i]]);
            }
        }
    }

    /* Kcal: uint16_t at offset +0x148 (2-byte aligned), clamped to 9999 */
    uint32_t kcal = (uint32_t)(*(const uint16_t *)(vit + 0x148U));
    if (kcal > 9999U) kcal = 9999U;
    if ((int32_t)kcal != ctx->last_kcal) {
        ctx->last_kcal = (int32_t)kcal;
        uint32_t v = kcal;
        uint32_t digs[4];
        for (int i = 3; i >= 0; i--) {
            uint32_t q = v / 10U;
            digs[i] = v - q * 10U;
            v = q;
        }
        uint32_t started = hide_lz ? 0U : 1U;
        for (int i = 0; i < 4; i++) {
            if (digs[i] != 0U || i == 3) started = 1U;
            if (ctx->kcal_img[i]) {
                set_visible(ctx->kcal_img[i], started);
                if (started) F(lv_img_set_src)(ctx->kcal_img[i], &g_imgs.dsc[IMG_STEPS_0 + digs[i]]);
            }
        }
    }
}

static void update_time_tick(void) {
    wf_ctx_t *ctx = g_ctx;
    if (!ctx) return;
    const wf_engine_cfg_t *cfg = get_cfg();

    F(ADL_GetRtcTime)(&g_rtc);

    uint32_t sec  = ((uint32_t)g_rtc.sec  <= 59U) ? (uint32_t)g_rtc.sec  : 0U;
    uint32_t min  = ((uint32_t)g_rtc.min  <= 59U) ? (uint32_t)g_rtc.min  : 0U;
    uint32_t hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 0U;

    /* Fast path: nothing changed since last tick -> 0 LVGL calls */
    if ((int32_t)sec == ctx->last_sec &&
        (int32_t)min == ctx->last_min &&
        (int32_t)hour == ctx->last_raw_hour &&
        (int32_t)g_rtc.mday == ctx->last_mday &&
        ctx->last_disp_h >= 0) {
        return;
    }
    ctx->last_sec = (int32_t)sec;

    /* Only check 12/24h user state, time & date when minute/hour/day changes or on first paint */
    if ((int32_t)min != ctx->last_min ||
        (int32_t)hour != ctx->last_raw_hour ||
        (int32_t)g_rtc.mday != ctx->last_mday ||
        ctx->last_is24h < 0) {
        ctx->last_raw_hour = (int32_t)hour;
        const uint8_t *us = F(USER_GetState)();
        uint32_t is24h = (us && us[0x16eU] == 1U) ? 1U : 0U;
        if ((int32_t)is24h != ctx->last_is24h) {
            ctx->last_is24h = (int32_t)is24h;
            set_visible(ctx->ind_24h, is24h);
            ctx->last_disp_h = -1; /* force hour refresh if 12/24h toggled */
        }

        uint32_t disp_h = is24h ? hour : F(USER_24To12Hour)(hour);
        if (disp_h > 23U) disp_h = 0U;
        if ((int32_t)disp_h != ctx->last_disp_h) {
            ctx->last_disp_h = (int32_t)disp_h;
            uint32_t h10 = disp_h / 10U;
            uint32_t h1  = disp_h - h10 * 10U;
            if (ctx->time_img[0]) F(lv_img_set_src)(ctx->time_img[0], &g_imgs.dsc[IMG_TIME_0 + h10]);
            if (ctx->time_img[1]) F(lv_img_set_src)(ctx->time_img[1], &g_imgs.dsc[IMG_TIME_0 + h1]);
        }

        if ((int32_t)min != ctx->last_min) {
            ctx->last_min = (int32_t)min;
            uint32_t m10 = min / 10U;
            uint32_t m1  = min - m10 * 10U;
            if (ctx->time_img[2]) F(lv_img_set_src)(ctx->time_img[2], &g_imgs.dsc[IMG_TIME_0 + m10]);
            if (ctx->time_img[3]) F(lv_img_set_src)(ctx->time_img[3], &g_imgs.dsc[IMG_TIME_0 + m1]);
        }

        /* Date & weekday (only checked on minute boundary / first paint) */
        uint32_t mon  = ((uint32_t)g_rtc.mon  >= 1U && (uint32_t)g_rtc.mon  <= 12U) ? (uint32_t)g_rtc.mon  : 1U;
        uint32_t mday = ((uint32_t)g_rtc.mday >= 1U && (uint32_t)g_rtc.mday <= 31U) ? (uint32_t)g_rtc.mday : 1U;
        if ((int32_t)mon != ctx->last_mon || (int32_t)mday != ctx->last_mday) {
            ctx->last_mon  = (int32_t)mon;
            ctx->last_mday = (int32_t)mday;
            uint32_t left  = (cfg->flags & WF_FLAG_DATE_DMY) ? mday : mon;
            uint32_t right = (cfg->flags & WF_FLAG_DATE_DMY) ? mon  : mday;
            uint32_t l10 = left / 10U,  l1 = left - l10 * 10U;
            uint32_t r10 = right / 10U, r1 = right - r10 * 10U;
            if (ctx->date_img[0]) F(lv_img_set_src)(ctx->date_img[0], &g_imgs.dsc[IMG_DATE_0 + l10]);
            if (ctx->date_img[1]) F(lv_img_set_src)(ctx->date_img[1], &g_imgs.dsc[IMG_DATE_0 + l1]);
            if (ctx->date_img[2]) F(lv_img_set_src)(ctx->date_img[2], &g_imgs.dsc[IMG_DATE_0 + r10]);
            if (ctx->date_img[3]) F(lv_img_set_src)(ctx->date_img[3], &g_imgs.dsc[IMG_DATE_0 + r1]);
        }

        uint32_t wday = ((uint32_t)g_rtc.wday <= 6U) ? (uint32_t)g_rtc.wday : 0U;
        if ((int32_t)wday != ctx->last_wday) {
            if (ctx->last_wday >= 0 && ctx->last_wday <= 6) {
                set_visible(ctx->wday_bars[ctx->last_wday], 0U);
            } else {
                for (int d = 0; d < 7; d++) set_visible(ctx->wday_bars[d], (uint32_t)(d == (int)wday));
            }
            set_visible(ctx->wday_bars[wday], 1U);
            ctx->last_wday = (int32_t)wday;
        }
    }

    /* Live chronograph bar & seconds digits (only delta bars touched!) */
    if (cfg->flags & WF_FLAG_LIVE_CHRONO) {
        int32_t lit = (int32_t)((sec + 3U) >> 2); /* 0..15 */
        if (lit != ctx->last_lit_bars) {
            if (ctx->last_lit_bars < 0) {
                for (int i = 0; i < 15; i++) set_visible(ctx->sec_bars[i], (uint32_t)(i < lit));
            } else if (lit > ctx->last_lit_bars) {
                for (int i = ctx->last_lit_bars; i < lit; i++) set_visible(ctx->sec_bars[i], 1U);
            } else {
                for (int i = lit; i < ctx->last_lit_bars; i++) set_visible(ctx->sec_bars[i], 0U);
            }
            ctx->last_lit_bars = lit;
        }

        uint32_t s10 = sec / 10U;
        uint32_t s1  = sec - s10 * 10U;
        if ((int32_t)s10 != ctx->last_s10) {
            ctx->last_s10 = (int32_t)s10;
            if (ctx->sec_img[0]) F(lv_img_set_src)(ctx->sec_img[0], &g_imgs.dsc[IMG_DATE_0 + s10]);
        }
        if (ctx->sec_img[1]) F(lv_img_set_src)(ctx->sec_img[1], &g_imgs.dsc[IMG_DATE_0 + s1]);
    }

    /* Blinking colon (1Hz) */
    uint32_t even = (sec & 1U) == 0U ? 1U : 0U;
    if ((cfg->flags & WF_FLAG_COLON) && (int32_t)even != ctx->last_colon_on) {
        ctx->last_colon_on = (int32_t)even;
        set_visible(ctx->colon[0], even);
        set_visible(ctx->colon[1], even);
    }

    /* 5-rect low-power animation (only flip rects whose state changed!) */
    if (cfg->anim_mode != 0U) {
        uint32_t mask = (cfg->anim_mode == 1U)
            ? ((((sec & 3U) == 3U) ? 0x0FU : 0U) | (even ? 0x10U : 0U))
            : (even ? 0x0CU : 0x13U);
        uint32_t diff = mask ^ ctx->last_anim_mask;
        if (diff != 0U) {
            for (int i = 0; i < 5; i++) {
                if (diff & (1U << i)) set_visible(ctx->anim[i], (mask >> i) & 1U);
            }
            ctx->last_anim_mask = mask;
        }
    }
}

/* ============================================================================
 * OS Touch / Gesture / Timer Callbacks
 * ============================================================================ */

static void on_timer_cb(void *timer) {
    (void)timer;
    update_time_tick();
}

static void on_root_event(void *evt) {
    uint32_t code = F(lv_event_get_code)(evt);
    if (code == 1U || code == 2U || code == 7U || code == 8U) {
        if (F(USER_PreferencesCarpalDetachmentLockState)(0U, 0U) != 0U) {
            ams_app_t *cur = F(AMS_GetCurApp)();
            F(AMS_SwitchRunApp4)("password", 8U, 100U, 4U, 0U, cur ? cur->name : "");
        }
    } else if (code == 5U) { /* LV_EVENT_LONG_PRESSED -> watchface carousel */
        ams_app_t *cur = F(AMS_GetCurApp)();
        if (cur && cur->name && F(strcmp)(cur->name, "home") == 0) {
            F(AMS_SwitchRunApp)("dial", 5U);
        }
    }
}

/* ============================================================================
 * Band 9 Active AMS Watchface Lifecycle (app_ops)
 * ============================================================================ */

static void app_on_prepare(ams_app_t *app) {
    (void)app;
    if (!g_ctx) {
        g_ctx = (wf_ctx_t *)F(AMS_Malloc)((uint32_t)sizeof(wf_ctx_t));
    }
    if (g_ctx) {
        F(memset)(g_ctx, 0, (uint32_t)sizeof(wf_ctx_t));
        init_dirty_cache(g_ctx);
    }
    init_styles();
}

static void *app_on_create(ams_app_t *app) {
    if (!app) return NULL;
    if (!g_ctx) app_on_prepare(app);
    wf_ctx_t *ctx = g_ctx;
    if (!ctx) return app->root;

    if (!app->root) {
        app->root = F(lv_obj_create)(NULL);
    }
    F(GUI_ObjClean)(app->root);
    F(memset)(ctx, 0, (uint32_t)sizeof(wf_ctx_t));
    init_dirty_cache(ctx);

    /* Root 172x320 screen container */
    void *root = F(lv_obj_create)(app->root);
    ctx->root_cont = root;
    F(lv_obj_add_style)(root, &g_style_bg, 0U);
    F(lv_obj_set_size)(root, 172, 320);
    F(lv_obj_add_flag)(root, 2U); /* LV_OBJ_FLAG_CLICKABLE (for OS long-press) */
    F(lv_obj_set_scrollbar_mode)(root, 0U);
    F(lv_obj_add_event_cb)(root, on_root_event, 5U, NULL);

    /* Background sprite */
    const wf_engine_cfg_t *cfg = get_cfg();
    ctx->bg_img = create_img(root, IMG_BG, 0, 0, 172, 320);

    /* 4 main time digits (32x76) */
    for (int i = 0; i < 4; i++) {
        ctx->time_img[i] = create_img(root, IMG_TIME_0,
            (int32_t)cfg->time_x[i], (int32_t)cfg->time_y[i], 32, 76);
    }

    /* Date (MM/DD or DD/MM) & Battery % + Icon at date_y */
    static const uint8_t date_x[4] = { 14U, 24U, 40U, 50U };
    static const uint8_t batt_x[3] = { 89U, 99U, 109U };
    int32_t dy = (int32_t)cfg->date_y;
    for (int i = 0; i < 4; i++) {
        ctx->date_img[i] = create_img(root, IMG_DATE_0, (int32_t)date_x[i], dy, 10, 14);
    }
    for (int i = 0; i < 3; i++) {
        ctx->batt_img[i] = create_img(root, IMG_DATE_0, (int32_t)batt_x[i], dy, 10, 14);
    }
    ctx->batt_icon = create_img(root, IMG_BATT_0, 134, dy, 24, 14);

    /* Steps (5 digits + STEPS label) & Kcal (4 digits + KCAL label) */
    if ((cfg->flags & WF_FLAG_HIDE_STEPS_KCAL) == 0U) {
        int32_t sy = (int32_t)cfg->steps_y;
        for (int i = 0; i < 5; i++) {
            ctx->steps_img[i] = create_img(root, IMG_STEPS_0, 13 + i * 12, sy, 12, 28);
        }
        ctx->lbl_steps = create_img(root, IMG_LBL_STEPS, 18, sy + 30, 50, 20);

        for (int i = 0; i < 4; i++) {
            ctx->kcal_img[i] = create_img(root, IMG_STEPS_0, 112 + i * 12, sy, 12, 28);
        }
        ctx->lbl_kcal = create_img(root, IMG_LBL_KCAL, 118, sy + 30, 36, 20);
    }

    /* Live chronograph bar + seconds + weekday underlines + 24H badge */
    if (cfg->flags & WF_FLAG_LIVE_CHRONO) {
        int32_t by = (int32_t)cfg->bar_y;
        int32_t wy = (int32_t)cfg->wday_y;
        for (int i = 0; i < 15; i++) {
            ctx->sec_bars[i] = create_rect(root, &g_style_ink, 19 + i * 9, by, 7, 11);
        }
        ctx->sec_img[0] = create_img(root, IMG_DATE_0, 134, wy - 10, 10, 14);
        ctx->sec_img[1] = create_img(root, IMG_DATE_0, 145, wy - 10, 10, 14);
        for (int d = 0; d < 7; d++) {
            ctx->wday_bars[d] = create_rect(root, &g_style_ink, 14 + d * 12, wy, 9, 4);
        }
        ctx->ind_24h = create_rect(root, &g_style_ink, 102, wy, 18, 4);
    }

    /* Blinking colon dots */
    if (cfg->flags & WF_FLAG_COLON) {
        int32_t cx = (int32_t)cfg->colon_x;
        ctx->colon[0] = create_rect(root, &g_style_ink, cx, (int32_t)cfg->colon_y0, 6, 8);
        ctx->colon[1] = create_rect(root, &g_style_ink, cx, (int32_t)cfg->colon_y1, 6, 8);
    }

    /* Optional 5-rect animation widgets */
    if (cfg->anim_mode != 0U) {
        for (int i = 0; i < 5; i++) {
            uint32_t v = cfg->anim_rects[i];
            int32_t rx = (int32_t)(v & 0xFFU);
            int32_t ry = (int32_t)((v >> 8) & 0xFFU);
            int32_t rw = (int32_t)((v >> 16) & 0xFFU);
            int32_t rh = (int32_t)((v >> 24) & 0x7FU);
            wf_lv_style_t *st = (v & 0x80000000U) ? &g_style_anim : &g_style_ink;
            ctx->anim[i] = create_rect(root, st, rx, ry, rw, rh);
        }
    }

    /* Initial synchronous paint of RTC, Battery & Vitality */
    update_time_tick();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery((uint32_t)us[0x3eU]);
    const uint8_t *vit = F(UX_VitalityGetCurAppData)();
    if (vit) update_vitality(vit);

    return app->root;
}

static void app_on_start(ams_app_t *app) {
    (void)app;
    wf_ctx_t *ctx = g_ctx;
    if (!ctx) return;

    /* Instant 0ms refresh on wrist-raise wake (dirty-tracked: 0 LVGL calls if unchanged) */
    update_time_tick();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery((uint32_t)us[0x3eU]);
    const uint8_t *vit = F(UX_VitalityGetCurAppData)();
    if (vit) update_vitality(vit);

    if (!ctx->timer) {
        const wf_engine_cfg_t *cfg = get_cfg();
        /* Adaptive period: 500ms if live seconds/colon/anim active, else 1000ms for max battery! */
        uint32_t period = (cfg->anim_mode != 0U ||
                           (cfg->flags & (WF_FLAG_COLON | WF_FLAG_LIVE_CHRONO)) != 0U)
            ? 500U : 1000U;
        ctx->timer = F(lv_timer_create)(on_timer_cb, period, NULL);
    }
}

static void app_on_stop(ams_app_t *app) {
    (void)app;
    wf_ctx_t *ctx = g_ctx;
    if (ctx && ctx->timer) {
        F(lv_timer_del)(ctx->timer);
        ctx->timer = NULL;
    }
}

static void *app_on_destroy(ams_app_t *app) {
    if (g_ctx && g_ctx->timer) {
        F(lv_timer_del)(g_ctx->timer);
        g_ctx->timer = NULL;
    }
    deinit_styles();
    if (app && app->root) {
        F(GUI_ObjClean)(app->root);
    }
    if (g_ctx) {
        F(AMS_FreeMem)(g_ctx);
        g_ctx = NULL;
    }
    return app ? app->root : NULL;
}

static int app_on_event(ams_event_t *evt) {
    if (!evt) return 0;
    if (evt->id == 0x0203U) {
        if (evt->data && evt->len != 0U) {
            update_battery((uint32_t)(((const uint8_t *)evt->data)[4]));
        }
    } else if (evt->id == 0x1036U || evt->id == 0x1038U) {
        if (evt->data) {
            update_vitality((const uint8_t *)evt->data);
        }
    }
    return 0;
}

static void app_on_gesture(uint32_t *code_ptr) {
    if (!code_ptr) return;
    uint32_t code = *code_ptr;
    if (((code >> 8) & 0xFFU) == 0x0cU && (code & 0xFFU) == 0x02U) {
        F(AMS_SwitchRunApp)("desktop", 6U);
    }
}

/* ============================================================================
 * AMS App Descriptor & dlmodule Entry Points
 * ============================================================================ */

__attribute__((aligned(4), visibility("hidden")))
static const ams_app_ops_t g_app_ops = {
    .on_prepare = app_on_prepare,
    .on_create  = app_on_create,
    .on_start   = app_on_start,
    .reserved   = NULL,
    .on_stop    = app_on_stop,
    .on_destroy = app_on_destroy,
    .on_event   = app_on_event,
    .on_gesture = app_on_gesture,
};

__attribute__((aligned(4), visibility("hidden")))
static const ams_app_info_t g_app_info = {
    .reserved0 = { 0U, 0U, 0U },
    .name      = g_cfg.ams_name,
    .attr      = 0x000000B0U,
    .reserved1 = { 0U, 0U, 0U },
    .ops       = &g_app_ops,
};

__attribute__((visibility("default"), used))
int dlmodule_init(void) {
    /* Defensively initialize runtime globals in case RTOS loader leaves .bss unzeroed */
    g_ctx = NULL;
    g_styles_ready = 0U;
    F(UX_DialWfGetName)(g_cfg.ams_name);
    F(UX_DialWfGetTitle)(g_cfg.title);
    F(UX_DialWfGetThumbnail)(&g_imgs.dsc[IMG_PREVIEW]);
    return F(AMS_AppRegister)(&g_app_info);
}

__attribute__((visibility("default"), used))
int dlmodule_cleanup(void) {
    return F(AMS_AppUninstall)(&g_app_info);
}
