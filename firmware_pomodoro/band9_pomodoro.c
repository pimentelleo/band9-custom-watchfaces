/*
 * Band 9 Active Experimental Native ARMv8-M Mini-App: Pomodoro & Stopwatch (GPL-3.0)
 * Target: Xiaomi Smart Band 9 Active (N69 / Actions ATS3085E, Cortex-M33 Thumb-2)
 *
 * Uses ONLY the 43 hardware-verified RTOS / AMS / LVGL firmware symbols proven on
 * Band 9 Active FW 2.4.152. Zero unverified imports, zero PLT, zero unaligned access.
 *
 * Interactive features:
 * - Real-time clock (HH:MM) + live battery icon & % pinned in top status bar
 * - 3 tactile modes: FOCUS (25:00), BREAK (05:00), STOPWATCH (00:00++)
 * - RTC-backed elapsed time: continues counting accurately across screen sleep/wake
 *   with 0% CPU wakeups while screen is off (timer deleted in app_on_stop)
 * - 12-segment colored progress bar + 4-cycle Pomodoro session pips
 * - 3 large touch buttons: Play/Pause/Next, Mode, Reset (long-press anywhere -> dial)
 */

#include <stdint.h>
#include <stddef.h>

/* ============================================================================
 * Band 9 Active Hardware-Verified RTOS / AMS / LVGL Imports
 * ============================================================================ */

typedef struct {
    int32_t sec;         /* +0x00: 0..59 */
    int32_t min;         /* +0x04: 0..59 */
    int32_t hour;        /* +0x08: 0..23 */
    int32_t wday;        /* +0x0c: 0..6 */
    int32_t mday;        /* +0x10: 1..31 */
    int32_t mon;         /* +0x14: 1..12 */
    int32_t year;        /* +0x18 */
    int32_t reserved[9]; /* 64B total: firmware writes >= 32B into ADL_GetRtcTime */
} rtc_time_t;

typedef struct {
    uint32_t pad0[3];
    const char *name; /* +0x0c */
    uint32_t pad1;
    void *root;       /* +0x14 */
} ams_app_t;

typedef struct {
    uint32_t pad0;
    uint32_t id;
    uint32_t len;
    void    *data;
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
    uint32_t data_size;
    const uint8_t *data;   /* R_ARM_ABS32 -> pm_*_map in resource.so */
} lv_img_dsc_t;

typedef struct {
    uint32_t words[4];
} pm_lv_style_t;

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
 * 34 External Sprites (exported by clean-room resource.so)
 * ============================================================================ */

extern const uint8_t pm_bg_map[];
extern const uint8_t pm_preview_map[];
extern const uint8_t pm_big_0_map[];
extern const uint8_t pm_big_1_map[];
extern const uint8_t pm_big_2_map[];
extern const uint8_t pm_big_3_map[];
extern const uint8_t pm_big_4_map[];
extern const uint8_t pm_big_5_map[];
extern const uint8_t pm_big_6_map[];
extern const uint8_t pm_big_7_map[];
extern const uint8_t pm_big_8_map[];
extern const uint8_t pm_big_9_map[];
extern const uint8_t pm_sm_0_map[];
extern const uint8_t pm_sm_1_map[];
extern const uint8_t pm_sm_2_map[];
extern const uint8_t pm_sm_3_map[];
extern const uint8_t pm_sm_4_map[];
extern const uint8_t pm_sm_5_map[];
extern const uint8_t pm_sm_6_map[];
extern const uint8_t pm_sm_7_map[];
extern const uint8_t pm_sm_8_map[];
extern const uint8_t pm_sm_9_map[];
extern const uint8_t pm_mode_0_map[];
extern const uint8_t pm_mode_1_map[];
extern const uint8_t pm_mode_2_map[];
extern const uint8_t pm_mode_3_map[];
extern const uint8_t pm_btn_play_map[];
extern const uint8_t pm_btn_pause_map[];
extern const uint8_t pm_btn_done_map[];
extern const uint8_t pm_btn_mode_map[];
extern const uint8_t pm_btn_reset_map[];
extern const uint8_t pm_batt_0_map[];
extern const uint8_t pm_batt_1_map[];
extern const uint8_t pm_batt_2_map[];

#define LV_IMG_HDR(w, h) (25U | ((uint32_t)(w) << 10) | ((uint32_t)(h) << 21))

enum {
    IMG_BG        = 0,
    IMG_PREVIEW   = 1,
    IMG_BIG_0     = 2,   /* 2..11  (34x70 timer digits) */
    IMG_SM_0      = 12,  /* 12..21 (10x14 top clock & batt digits) */
    IMG_MODE_0    = 22,  /* 22=FOCO 25M, 23=PAUSA 05M, 24=CRONO, 25=CONCLUIDO */
    IMG_BTN_PLAY  = 26,  /* 148x54 */
    IMG_BTN_PAUSE = 27,  /* 148x54 */
    IMG_BTN_DONE  = 28,  /* 148x54 */
    IMG_BTN_MODE  = 29,  /* 70x48 */
    IMG_BTN_RESET = 30,  /* 70x48 */
    IMG_BATT_0    = 31,  /* low (24x14) */
    IMG_BATT_1    = 32,  /* mid (24x14) */
    IMG_BATT_2    = 33,  /* hi  (24x14) */
    IMG_COUNT     = 34
};

typedef struct {
    uint32_t magic;        /* 0x39504449 ("IDP9") */
    uint32_t count;        /* 34 */
    lv_img_dsc_t dsc[IMG_COUNT];
} pm_img_table_t;

__attribute__((aligned(4), used, visibility("hidden")))
const pm_img_table_t g_imgs = {
    .magic = 0x39504449U,
    .count = IMG_COUNT,
    .dsc = {
        { LV_IMG_HDR(172, 320), 0U, pm_bg_map },
        { LV_IMG_HDR(124, 222), 0U, pm_preview_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_0_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_1_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_2_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_3_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_4_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_5_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_6_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_7_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_8_map },
        { LV_IMG_HDR(34,  70),  0U, pm_big_9_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_0_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_1_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_2_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_3_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_4_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_5_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_6_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_7_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_8_map },
        { LV_IMG_HDR(10,  14),  0U, pm_sm_9_map },
        { LV_IMG_HDR(148, 24),  0U, pm_mode_0_map },
        { LV_IMG_HDR(148, 24),  0U, pm_mode_1_map },
        { LV_IMG_HDR(148, 24),  0U, pm_mode_2_map },
        { LV_IMG_HDR(148, 24),  0U, pm_mode_3_map },
        { LV_IMG_HDR(148, 54),  0U, pm_btn_play_map },
        { LV_IMG_HDR(148, 54),  0U, pm_btn_pause_map },
        { LV_IMG_HDR(148, 54),  0U, pm_btn_done_map },
        { LV_IMG_HDR(70,  48),  0U, pm_btn_mode_map },
        { LV_IMG_HDR(70,  48),  0U, pm_btn_reset_map },
        { LV_IMG_HDR(24,  14),  0U, pm_batt_0_map },
        { LV_IMG_HDR(24,  14),  0U, pm_batt_1_map },
        { LV_IMG_HDR(24,  14),  0U, pm_batt_2_map },
    }
};

static inline const pm_img_table_t *get_imgs(void) {
    const pm_img_table_t *p = &g_imgs;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Patchable Config Block (WFP9 v1, 64 bytes = 0x40)
 * ============================================================================ */

typedef struct {
    uint32_t magic;         /* +0x00: 0x39504657 ("WFP9") */
    uint32_t version;       /* +0x04: 1 */
    char     ams_name[16];  /* +0x08: "dial_79\0" */
    char     title[32];     /* +0x18: "Pomodoro\0" */
    uint16_t focus_sec;     /* +0x38: default 1500 (25m) */
    uint16_t break_sec;     /* +0x3a: default 300 (5m) */
    uint32_t reserved;      /* +0x3c */
} pm_cfg_t;

_Static_assert(sizeof(pm_cfg_t) == 0x40U, "pm_cfg_t size mismatch");

__attribute__((aligned(4), used, visibility("hidden")))
const pm_cfg_t g_cfg = {
    .magic     = 0x39504657U,
    .version   = 1U,
    .ams_name  = "dial_79",
    .title     = "Pomodoro",
    .focus_sec = 1500U,
    .break_sec = 300U,
    .reserved  = 0U,
};

static inline const pm_cfg_t *get_cfg(void) {
    const pm_cfg_t *p = &g_cfg;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Persistent Pomodoro State (.bss — survives screen sleep/wake!) & UI Context
 * ============================================================================ */

enum {
    MODE_FOCUS     = 0U,
    MODE_BREAK     = 1U,
    MODE_STOPWATCH = 2U
};

typedef struct {
    uint32_t mode;          /* 0=FOCUS, 1=BREAK, 2=STOPWATCH */
    uint32_t running;       /* 0=paused, 1=running */
    uint32_t done;          /* 1 when countdown reached 00:00 */
    uint32_t remaining_sec; /* countdown seconds left */
    uint32_t elapsed_sec;   /* stopwatch seconds elapsed */
    uint32_t last_tod;      /* last RTC second-of-day (0..86399) */
    uint32_t sessions;      /* completed focus cycles (0..4) */
    uint32_t blink_phase;   /* 0/1 visual pulse */
} pm_state_t;

typedef struct {
    void *root_cont;
    void *bg_img;
    void *clk_img[4];     /* Top HH:MM */
    void *batt_img[3];    /* Top battery % */
    void *batt_icon;
    void *mode_img;       /* Mode header badge */
    void *pips[4];        /* 4 completed-cycle indicator dots */
    void *big_img[4];     /* Giant MM:SS timer digits */
    void *colon[2];       /* Timer blinking colon */
    void *bars_focus[12]; /* 12-segment coral progress bar */
    void *bars_break[12]; /* 12-segment mint progress bar */
    void *bars_crono[12]; /* 12-segment amber progress bar */
    void *done_flash;     /* Pulsing completion banner bar */
    void *btn_play;       /* Primary Start/Pause/Next tactile button */
    void *btn_mode;       /* Mode switch tactile button */
    void *btn_reset;      /* Reset tactile button */
    void *timer;

    /* Dirty-tracking cache */
    int32_t  last_clk_min;
    int32_t  last_clk_h;
    int32_t  last_is24h;
    int32_t  last_batt;
    int32_t  last_disp_val; /* MM*100 + SS */
    int32_t  last_mode_img;
    int32_t  last_btn_img;
    int32_t  last_bar_lit;
    int32_t  last_bar_color;
    int32_t  last_sessions;
    int32_t  last_colon_on;
    int32_t  last_flash_on;
} pm_ctx_t;

static rtc_time_t    g_rtc;
static pm_state_t    g_pomo;
static pm_ctx_t     *g_ctx = NULL;
static pm_lv_style_t g_style_bg;
static pm_lv_style_t g_style_coral;
static pm_lv_style_t g_style_mint;
static pm_lv_style_t g_style_amber;
static pm_lv_style_t g_style_white;
static uint8_t       g_styles_ready = 0U;
static uint8_t       g_suppress_click = 0U;

/* RGB565 Chrono Atelier colors */
#define COL_BLACK  0x0000U
#define COL_CORAL  0xF1EBU  /* #F43F5E */
#define COL_MINT   0x3693U  /* #34D399 */
#define COL_AMBER  0xFDE4U  /* #FBBF24 */
#define COL_WHITE  0xFFFFU

/* Force GOT-indirect calls (R_ARM_GLOB_DAT, zero PLT/R_ARM_JUMP_SLOT) matching Actions dlmodule ABI */
#define F(fn) ({ __typeof__(&(fn)) _f = &(fn); __asm__("" : "+r"(_f)); _f; })

static void set_visible(void *obj, uint32_t vis) {
    if (!obj) return;
    if (vis) F(lv_obj_clear_flag)(obj, 1U);
    else     F(lv_obj_add_flag)(obj, 1U);
}

static void init_style_solid(pm_lv_style_t *st, uint32_t col, int32_t rad) {
    F(lv_style_init)(st);
    F(lv_style_set_pad_top)(st, 0);
    F(lv_style_set_pad_bottom)(st, 0);
    F(lv_style_set_pad_left)(st, 0);
    F(lv_style_set_pad_right)(st, 0);
    F(lv_style_set_border_width)(st, 0);
    F(lv_style_set_radius)(st, rad);
    F(lv_style_set_bg_color)(st, col);
    F(lv_style_set_bg_opa)(st, 255U);
}

static void init_styles(void) {
    if (g_styles_ready) return;
    init_style_solid(&g_style_bg,    COL_BLACK, 0);
    init_style_solid(&g_style_coral, COL_CORAL, 2);
    init_style_solid(&g_style_mint,  COL_MINT,  2);
    init_style_solid(&g_style_amber, COL_AMBER, 2);
    init_style_solid(&g_style_white, COL_WHITE, 1);
    g_styles_ready = 1U;
}

static void deinit_styles(void) {
    if (!g_styles_ready) return;
    F(lv_style_reset)(&g_style_bg);
    F(lv_style_reset)(&g_style_coral);
    F(lv_style_reset)(&g_style_mint);
    F(lv_style_reset)(&g_style_amber);
    F(lv_style_reset)(&g_style_white);
    g_styles_ready = 0U;
}

static void *create_img(void *parent, uint32_t dsc_idx, int32_t x, int32_t y) {
    const lv_img_dsc_t *dsc = &get_imgs()->dsc[dsc_idx];
    uint32_t hdr = dsc->header;
    int32_t w = (int32_t)((hdr >> 10) & 0x7FFU);
    int32_t h = (int32_t)((hdr >> 21) & 0x7FFU);
    void *o = F(lv_img_create)(parent);
    if (!o) return NULL;
    F(lv_img_set_src_cache_flag)(o, 1U);
    F(lv_img_set_src)(o, dsc);
    F(lv_obj_set_pos)(o, x, y);
    F(lv_obj_set_size)(o, w, h);
    F(lv_img_set_antialias)(o, 1U);
    return o;
}

static void *create_rect(void *parent, pm_lv_style_t *st, int32_t x, int32_t y, int32_t w, int32_t h) {
    void *o = F(lv_obj_create)(parent);
    if (!o) return NULL;
    F(lv_obj_add_style)(o, st, 0U);
    F(lv_obj_clear_flag)(o, 2U); /* Non-clickable so long-press passes through to root */
    F(lv_obj_set_pos)(o, x, y);
    F(lv_obj_set_size)(o, w, h);
    return o;
}

static uint32_t read_rtc_tod(void) {
    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t h = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 0U;
    uint32_t m = ((uint32_t)g_rtc.min  <= 59U) ? (uint32_t)g_rtc.min  : 0U;
    uint32_t s = ((uint32_t)g_rtc.sec  <= 59U) ? (uint32_t)g_rtc.sec  : 0U;
    return h * 3600U + m * 60U + s;
}

static uint32_t mode_duration_sec(uint32_t mode) {
    const pm_cfg_t *cfg = get_cfg();
    if (mode == MODE_BREAK) {
        return (cfg->break_sec >= 60U && cfg->break_sec <= 3600U) ? (uint32_t)cfg->break_sec : 300U;
    }
    return (cfg->focus_sec >= 60U && cfg->focus_sec <= 5940U) ? (uint32_t)cfg->focus_sec : 1500U;
}

static void reset_pomo_for_mode(uint32_t mode) {
    g_pomo.mode          = mode;
    g_pomo.running       = 0U;
    g_pomo.done          = 0U;
    g_pomo.remaining_sec = mode_duration_sec(mode);
    g_pomo.elapsed_sec   = 0U;
    g_pomo.blink_phase   = 0U;
    g_pomo.last_tod      = read_rtc_tod();
}

static void sync_rtc_elapsed(void) {
    uint32_t now_tod = read_rtc_tod();
    if (!g_pomo.running) {
        g_pomo.last_tod = now_tod;
        return;
    }
    int32_t delta = (int32_t)now_tod - (int32_t)g_pomo.last_tod;
    if (delta < 0) delta += 86400;
    g_pomo.last_tod = now_tod;
    if (delta <= 0 || delta > 28800) return;

    uint32_t d = (uint32_t)delta;
    if (g_pomo.mode == MODE_STOPWATCH) {
        g_pomo.elapsed_sec += d;
        if (g_pomo.elapsed_sec > 5999U) g_pomo.elapsed_sec = 5999U; /* 99:59 cap */
    } else {
        if (d >= g_pomo.remaining_sec) {
            g_pomo.remaining_sec = 0U;
            g_pomo.running = 0U;
            g_pomo.done = 1U;
            if (g_pomo.mode == MODE_FOCUS) {
                g_pomo.sessions = (g_pomo.sessions < 4U) ? (g_pomo.sessions + 1U) : 1U;
            }
        } else {
            g_pomo.remaining_sec -= d;
        }
    }
}

static void init_dirty_cache(pm_ctx_t *ctx) {
    ctx->last_clk_min   = -1;
    ctx->last_clk_h     = -1;
    ctx->last_is24h     = -1;
    ctx->last_batt      = -1;
    ctx->last_disp_val  = -1;
    ctx->last_mode_img  = -1;
    ctx->last_btn_img   = -1;
    ctx->last_bar_lit   = -1;
    ctx->last_bar_color = -1;
    ctx->last_sessions  = -1;
    ctx->last_colon_on  = -1;
    ctx->last_flash_on  = -1;
}

static void update_battery_ui(uint32_t pct) {
    pm_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->root_cont) return;
    if (pct > 100U) pct = 100U;
    if ((int32_t)pct == ctx->last_batt) return;
    ctx->last_batt = (int32_t)pct;

    const pm_img_table_t *imgs = get_imgs();
    uint32_t d100 = pct / 100U;
    uint32_t rem  = pct - d100 * 100U;
    uint32_t d10  = rem / 10U;
    uint32_t d1   = rem - d10 * 10U;

    set_visible(ctx->batt_img[0], d100 > 0U ? 1U : 0U);
    if (d100 > 0U && ctx->batt_img[0]) F(lv_img_set_src)(ctx->batt_img[0], &imgs->dsc[IMG_SM_0 + d100]);
    set_visible(ctx->batt_img[1], (pct >= 10U) ? 1U : 0U);
    if (pct >= 10U && ctx->batt_img[1]) F(lv_img_set_src)(ctx->batt_img[1], &imgs->dsc[IMG_SM_0 + d10]);
    if (ctx->batt_img[2]) F(lv_img_set_src)(ctx->batt_img[2], &imgs->dsc[IMG_SM_0 + d1]);

    uint32_t icon_idx = (pct <= 20U) ? IMG_BATT_0 : ((pct <= 60U) ? IMG_BATT_1 : IMG_BATT_2);
    if (ctx->batt_icon) F(lv_img_set_src)(ctx->batt_icon, &imgs->dsc[icon_idx]);
}

static void refresh_ui(void) {
    pm_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->root_cont) return;
    const pm_img_table_t *imgs = get_imgs();

    /* 1. Top real-time clock (dirty-tracked: 0 LVGL calls when minute unchanged!) */
    uint32_t hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 0U;
    uint32_t min  = ((uint32_t)g_rtc.min  <= 59U) ? (uint32_t)g_rtc.min  : 0U;
    if ((int32_t)min != ctx->last_clk_min || (int32_t)hour != ctx->last_clk_h || ctx->last_is24h < 0) {
        const uint8_t *us = F(USER_GetState)();
        uint32_t is24h = (us && us[0x16eU] == 1U) ? 1U : 0U;
        uint32_t disp_h = is24h ? hour : F(USER_24To12Hour)(hour);
        if (disp_h > 23U) disp_h = 0U;
        if ((int32_t)disp_h != ctx->last_clk_h || (int32_t)is24h != ctx->last_is24h) {
            ctx->last_clk_h = (int32_t)disp_h;
            ctx->last_is24h = (int32_t)is24h;
            uint32_t h10 = disp_h / 10U, h1 = disp_h - h10 * 10U;
            F(lv_img_set_src)(ctx->clk_img[0], &imgs->dsc[IMG_SM_0 + h10]);
            F(lv_img_set_src)(ctx->clk_img[1], &imgs->dsc[IMG_SM_0 + h1]);
        }
        if ((int32_t)min != ctx->last_clk_min) {
            ctx->last_clk_min = (int32_t)min;
            uint32_t m10 = min / 10U, m1 = min - m10 * 10U;
            F(lv_img_set_src)(ctx->clk_img[2], &imgs->dsc[IMG_SM_0 + m10]);
            F(lv_img_set_src)(ctx->clk_img[3], &imgs->dsc[IMG_SM_0 + m1]);
        }
    }

    /* 2. Mode badge sprite */
    int32_t mode_idx = g_pomo.done ? (int32_t)(IMG_MODE_0 + 3U) : (int32_t)(IMG_MODE_0 + g_pomo.mode);
    if (mode_idx != ctx->last_mode_img) {
        ctx->last_mode_img = mode_idx;
        F(lv_img_set_src)(ctx->mode_img, &imgs->dsc[mode_idx]);
    }

    /* 3. Completed Pomodoro session pips (0..4) */
    if ((int32_t)g_pomo.sessions != ctx->last_sessions) {
        ctx->last_sessions = (int32_t)g_pomo.sessions;
        for (int i = 0; i < 4; i++) {
            set_visible(ctx->pips[i], (uint32_t)(i < (int)g_pomo.sessions));
        }
    }

    /* 4. Primary button sprite (Play / Pause / Next cycle) */
    int32_t btn_idx = g_pomo.done ? (int32_t)IMG_BTN_DONE
        : (g_pomo.running ? (int32_t)IMG_BTN_PAUSE : (int32_t)IMG_BTN_PLAY);
    if (btn_idx != ctx->last_btn_img) {
        ctx->last_btn_img = btn_idx;
        F(lv_img_set_src)(ctx->btn_play, &imgs->dsc[btn_idx]);
    }

    /* 5. Giant MM:SS timer digits */
    uint32_t total_s = (g_pomo.mode == MODE_STOPWATCH) ? g_pomo.elapsed_sec : g_pomo.remaining_sec;
    uint32_t mm = total_s / 60U;
    uint32_t ss = total_s - mm * 60U;
    if (mm > 99U) mm = 99U;
    int32_t disp_val = (int32_t)(mm * 100U + ss);
    if (disp_val != ctx->last_disp_val) {
        ctx->last_disp_val = disp_val;
        uint32_t m10 = mm / 10U, m1 = mm - m10 * 10U;
        uint32_t s10 = ss / 10U, s1 = ss - s10 * 10U;
        F(lv_img_set_src)(ctx->big_img[0], &imgs->dsc[IMG_BIG_0 + m10]);
        F(lv_img_set_src)(ctx->big_img[1], &imgs->dsc[IMG_BIG_0 + m1]);
        F(lv_img_set_src)(ctx->big_img[2], &imgs->dsc[IMG_BIG_0 + s10]);
        F(lv_img_set_src)(ctx->big_img[3], &imgs->dsc[IMG_BIG_0 + s1]);
    }

    /* 6. Blinking colon (blinks while running, steady when paused/stopped) */
    int32_t colon_on = g_pomo.running ? (int32_t)((g_pomo.blink_phase & 1U) == 0U ? 1U : 0U) : 1;
    if (colon_on != ctx->last_colon_on) {
        ctx->last_colon_on = colon_on;
        set_visible(ctx->colon[0], (uint32_t)colon_on);
        set_visible(ctx->colon[1], (uint32_t)colon_on);
    }

    /* 7. 12-segment colored progress bar */
    int32_t lit = 0;
    if (g_pomo.done) {
        lit = 12;
    } else if (g_pomo.mode == MODE_STOPWATCH) {
        uint32_t sec_mod = g_pomo.elapsed_sec % 60U;
        lit = (int32_t)((sec_mod * 12U + 59U) / 60U);
    } else {
        uint32_t dur = mode_duration_sec(g_pomo.mode);
        uint32_t done_s = (dur > g_pomo.remaining_sec) ? (dur - g_pomo.remaining_sec) : 0U;
        lit = (int32_t)((done_s * 12U) / dur);
        if (done_s > 0U && lit == 0) lit = 1;
    }
    if (lit > 12) lit = 12;

    int32_t bar_col = g_pomo.done ? 1 : (int32_t)g_pomo.mode; /* 0=coral, 1=mint, 2=amber */
    if (lit != ctx->last_bar_lit || bar_col != ctx->last_bar_color) {
        ctx->last_bar_lit   = lit;
        ctx->last_bar_color = bar_col;
        for (int i = 0; i < 12; i++) {
            uint32_t on = (uint32_t)(i < lit);
            set_visible(ctx->bars_focus[i], (on && bar_col == 0) ? 1U : 0U);
            set_visible(ctx->bars_break[i], (on && bar_col == 1) ? 1U : 0U);
            set_visible(ctx->bars_crono[i], (on && bar_col == 2) ? 1U : 0U);
        }
    }

    /* 8. Completion visual pulse banner */
    int32_t flash_on = (g_pomo.done && ((g_pomo.blink_phase & 1U) == 0U)) ? 1 : 0;
    if (flash_on != ctx->last_flash_on) {
        ctx->last_flash_on = flash_on;
        set_visible(ctx->done_flash, (uint32_t)flash_on);
    }
}

/* ============================================================================
 * Touch & Timer Callbacks (hardware-verified LVGL event codes: 1, 5, 7)
 * ============================================================================ */

static void on_timer_cb(void *timer) {
    (void)timer;
    if (!g_ctx) return;
    if (g_pomo.running || g_pomo.done) {
        g_pomo.blink_phase ^= 1U;
    }
    sync_rtc_elapsed();
    refresh_ui();
}

static void on_btn_press(void *evt) {
    (void)evt;
    g_suppress_click = 0U;
}

static void on_root_long_press(void *evt) {
    uint32_t code = F(lv_event_get_code)(evt);
    if (code == 5U) {
        g_suppress_click = 1U;
        ams_app_t *cur = F(AMS_GetCurApp)();
        if (cur && cur->name && F(strcmp)(cur->name, "home") == 0) {
            F(AMS_SwitchRunApp)("dial", 5U);
        }
    } else if (code == 1U || code == 2U || code == 7U || code == 8U) {
        if (F(USER_PreferencesCarpalDetachmentLockState)(0U, 0U) != 0U) {
            ams_app_t *cur = F(AMS_GetCurApp)();
            F(AMS_SwitchRunApp4)("password", 8U, 100U, 4U, 0U, cur ? cur->name : "");
        }
    }
}

static void on_play_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    sync_rtc_elapsed();
    if (g_pomo.done) {
        /* Auto-advance: Focus done -> start Break; Break done -> start Focus */
        uint32_t next_mode = (g_pomo.mode == MODE_FOCUS) ? MODE_BREAK : MODE_FOCUS;
        reset_pomo_for_mode(next_mode);
        g_pomo.running = 1U;
    } else if (g_pomo.running) {
        g_pomo.running = 0U;
    } else {
        g_pomo.last_tod = read_rtc_tod();
        g_pomo.running = 1U;
    }
    refresh_ui();
}

static void on_mode_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    uint32_t next_mode = (g_pomo.mode + 1U) % 3U;
    reset_pomo_for_mode(next_mode);
    refresh_ui();
}

static void on_reset_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    if (!g_pomo.running && !g_pomo.done && g_pomo.mode == MODE_FOCUS &&
        g_pomo.remaining_sec == mode_duration_sec(MODE_FOCUS)) {
        g_pomo.sessions = 0U;
    }
    reset_pomo_for_mode(g_pomo.mode);
    refresh_ui();
}

static void wire_tactile_button(void *btn, void (*click_cb)(void *)) {
    if (!btn) return;
    F(lv_obj_add_flag)(btn, 2U); /* LV_OBJ_FLAG_CLICKABLE */
    F(lv_obj_add_event_cb)(btn, on_btn_press, 1U, NULL);       /* LV_EVENT_PRESSED */
    F(lv_obj_add_event_cb)(btn, on_root_long_press, 5U, NULL); /* LV_EVENT_LONG_PRESSED -> dial */
    F(lv_obj_add_event_cb)(btn, click_cb, 7U, NULL);           /* LV_EVENT_CLICKED */
}

/* ============================================================================
 * Band 9 Active AMS Lifecycle (app_ops)
 * ============================================================================ */

static void app_on_prepare(ams_app_t *app) {
    (void)app;
    if (!g_ctx) {
        g_ctx = (pm_ctx_t *)F(AMS_Malloc)((uint32_t)sizeof(pm_ctx_t));
    }
    if (g_ctx) {
        F(memset)(g_ctx, 0, (uint32_t)sizeof(pm_ctx_t));
        init_dirty_cache(g_ctx);
    }
    init_styles();
}

static void *app_on_create(ams_app_t *app) {
    if (!app) return NULL;
    if (!g_ctx) app_on_prepare(app);
    pm_ctx_t *ctx = g_ctx;
    if (!ctx) return app->root;

    if (!app->root) {
        app->root = F(lv_obj_create)(NULL);
    }
    if (ctx->timer) {
        F(lv_timer_del)(ctx->timer);
        ctx->timer = NULL;
    }
    F(GUI_ObjClean)(app->root);
    F(memset)(ctx, 0, (uint32_t)sizeof(pm_ctx_t));
    init_dirty_cache(ctx);

    void *root = F(lv_obj_create)(app->root);
    ctx->root_cont = root;
    F(lv_obj_add_style)(root, &g_style_bg, 0U);
    F(lv_obj_set_size)(root, 172, 320);
    F(lv_obj_add_flag)(root, 2U);
    F(lv_obj_set_scrollbar_mode)(root, 0U);
    F(lv_obj_add_event_cb)(root, on_root_long_press, 5U, NULL);

    /* Background */
    ctx->bg_img = create_img(root, IMG_BG, 0, 0);

    /* Top real-time clock HH:MM (y=12) */
    ctx->clk_img[0] = create_img(root, IMG_SM_0, 14, 12);
    ctx->clk_img[1] = create_img(root, IMG_SM_0, 24, 12);
    ctx->clk_img[2] = create_img(root, IMG_SM_0, 40, 12);
    ctx->clk_img[3] = create_img(root, IMG_SM_0, 50, 12);

    /* Top battery % + icon (y=12) */
    ctx->batt_img[0] = create_img(root, IMG_SM_0, 92, 12);
    ctx->batt_img[1] = create_img(root, IMG_SM_0, 102, 12);
    ctx->batt_img[2] = create_img(root, IMG_SM_0, 112, 12);
    ctx->batt_icon   = create_img(root, IMG_BATT_2, 134, 12);

    /* Mode header badge (x=12, y=42, 148x24) */
    ctx->mode_img = create_img(root, IMG_MODE_0, 12, 42);

    /* 4 completed Pomodoro session pips (y=72) */
    for (int i = 0; i < 4; i++) {
        ctx->pips[i] = create_rect(root, &g_style_coral, 62 + i * 14, 71, 8, 6);
        set_visible(ctx->pips[i], 0U);
    }

    /* Giant MM:SS digits (34x70 at y=84) + blinking colon */
    ctx->big_img[0] = create_img(root, IMG_BIG_0, 8,   84);
    ctx->big_img[1] = create_img(root, IMG_BIG_0, 44,  84);
    ctx->big_img[2] = create_img(root, IMG_BIG_0, 94,  84);
    ctx->big_img[3] = create_img(root, IMG_BIG_0, 130, 84);
    ctx->colon[0]   = create_rect(root, &g_style_white, 83, 104, 6, 8);
    ctx->colon[1]   = create_rect(root, &g_style_white, 83, 128, 6, 8);

    /* 12-segment colored progress bar (x=14..156, y=166, 9x10 pitch 12) */
    for (int i = 0; i < 12; i++) {
        int32_t bx = 15 + i * 12;
        ctx->bars_focus[i] = create_rect(root, &g_style_coral, bx, 166, 9, 10);
        ctx->bars_break[i] = create_rect(root, &g_style_mint,  bx, 166, 9, 10);
        ctx->bars_crono[i] = create_rect(root, &g_style_amber, bx, 166, 9, 10);
        set_visible(ctx->bars_focus[i], 0U);
        set_visible(ctx->bars_break[i], 0U);
        set_visible(ctx->bars_crono[i], 0U);
    }

    /* Completion flash bar */
    ctx->done_flash = create_rect(root, &g_style_mint, 12, 182, 148, 4);
    set_visible(ctx->done_flash, 0U);

    /* 3 Tactile Buttons */
    ctx->btn_play  = create_img(root, IMG_BTN_PLAY,  12, 192);
    ctx->btn_mode  = create_img(root, IMG_BTN_MODE,  12, 256);
    ctx->btn_reset = create_img(root, IMG_BTN_RESET, 90, 256);
    wire_tactile_button(ctx->btn_play,  on_play_click);
    wire_tactile_button(ctx->btn_mode,  on_mode_click);
    wire_tactile_button(ctx->btn_reset, on_reset_click);

    sync_rtc_elapsed();
    refresh_ui();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery_ui((uint32_t)us[0x3eU]);

    return app->root;
}

static void app_on_start(ams_app_t *app) {
    (void)app;
    pm_ctx_t *ctx = g_ctx;
    if (!ctx) return;

    sync_rtc_elapsed();
    refresh_ui();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery_ui((uint32_t)us[0x3eU]);

    if (!ctx->timer) {
        ctx->timer = F(lv_timer_create)(on_timer_cb, 500U, NULL);
    }
}

static void app_on_stop(ams_app_t *app) {
    (void)app;
    pm_ctx_t *ctx = g_ctx;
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
    if (app && app->root) {
        F(GUI_ObjClean)(app->root);
    }
    deinit_styles();
    if (g_ctx) {
        F(AMS_FreeMem)(g_ctx);
        g_ctx = NULL;
    }
    return app ? app->root : NULL;
}

static int app_on_event(ams_event_t *evt) {
    if (!evt) return 0;
    if (evt->id == 0x0203U && evt->data && evt->len != 0U) {
        update_battery_ui((uint32_t)(((const uint8_t *)evt->data)[4]));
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
 * AMS Descriptor & dlmodule Entry Points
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
    g_ctx = NULL;
    g_styles_ready = 0U;
    g_suppress_click = 0U;
    F(memset)(&g_pomo, 0, (uint32_t)sizeof(g_pomo));
    g_pomo.mode = MODE_FOCUS;
    g_pomo.remaining_sec = mode_duration_sec(MODE_FOCUS);
    F(UX_DialWfGetName)(g_cfg.ams_name);
    F(UX_DialWfGetTitle)(g_cfg.title);
    F(UX_DialWfGetThumbnail)(&get_imgs()->dsc[IMG_PREVIEW]);
    return F(AMS_AppRegister)(&g_app_info);
}

__attribute__((visibility("default"), used))
int dlmodule_cleanup(void) {
    return F(AMS_AppUninstall)(&g_app_info);
}
