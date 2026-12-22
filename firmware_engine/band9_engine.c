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
extern uint32_t       ADL_WeatherClimateData(void);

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
extern void           lv_img_set_pivot(void *img, int32_t x, int32_t y);
extern void           lv_img_set_angle(void *img, int32_t angle);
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
extern const uint8_t wf_wday_0_map[];
extern const uint8_t wf_wday_1_map[];
extern const uint8_t wf_wday_2_map[];
extern const uint8_t wf_wday_3_map[];
extern const uint8_t wf_wday_4_map[];
extern const uint8_t wf_wday_5_map[];
extern const uint8_t wf_wday_6_map[];
extern const uint8_t wf_gif_1_map[];
extern const uint8_t wf_gif_2_map[];
extern const uint8_t wf_gif_3_map[];
extern const uint8_t wf_gif_4_map[];
extern const uint8_t wf_gif_5_map[];
extern const uint8_t wf_gif_6_map[];
extern const uint8_t wf_gif_7_map[];
extern const uint8_t wf_gif_8_map[];
extern const uint8_t wf_gif_9_map[];
extern const uint8_t wf_gif_10_map[];
extern const uint8_t wf_gif_11_map[];
extern const uint8_t wf_wx_0_map[];
extern const uint8_t wf_wx_1_map[];
extern const uint8_t wf_wx_2_map[];
extern const uint8_t wf_wx_3_map[];
extern const uint8_t wf_wx_4_map[];
extern const uint8_t wf_wx_5_map[];
extern const uint8_t wf_wx_6_map[];
extern const uint8_t wf_hand_h_map[];
extern const uint8_t wf_hand_m_map[];
extern const uint8_t wf_hand_s_map[];

#define LV_IMG_HDR(w, h) (25U | ((uint32_t)(w) << 10) | ((uint32_t)(h) << 21))
#define WF_MAX_GIF_FRAMES 12U

enum {
    IMG_BG        = 0,
    IMG_PREVIEW   = 1,
    IMG_TIME_0    = 2,   /* 2..11  */
    IMG_STEPS_0   = 12,  /* 12..21 */
    IMG_DATE_0    = 22,  /* 22..31 */
    IMG_BATT_0    = 32,  /* 32..42 */
    IMG_LBL_STEPS = 43,
    IMG_LBL_KCAL  = 44,
    IMG_WDAY_0    = 45,  /* 45..51 (DOM..SAB) */
    IMG_GIF_1     = 52,  /* 52..62 (optional GIF frames 1..11; frame 0 is IMG_BG) */
    IMG_WX_0      = 63,  /* 63..69 (Sun, Moon, PartlyCloudy, Cloudy, Rain, Storm, Snow) */
    IMG_HAND_H    = 70,  /* Analog hour hand (optional) */
    IMG_HAND_M    = 71,  /* Analog minute hand (optional) */
    IMG_HAND_S    = 72,  /* Analog second hand (optional) */
    IMG_COUNT     = 73
};

typedef struct {
    uint32_t     magic;            /* 0x39424449 = "IDB9" */
    uint32_t     count;            /* 52 */
    lv_img_dsc_t dsc[IMG_COUNT];
} wf_img_table_t;

__attribute__((aligned(4), used, visibility("hidden")))
const wf_img_table_t g_imgs = {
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
        { LV_IMG_HDR(38,  14),  0U, wf_wday_0_map },
        { LV_IMG_HDR(38,  14),  0U, wf_wday_1_map },
        { LV_IMG_HDR(38,  14),  0U, wf_wday_2_map },
        { LV_IMG_HDR(38,  14),  0U, wf_wday_3_map },
        { LV_IMG_HDR(38,  14),  0U, wf_wday_4_map },
        { LV_IMG_HDR(38,  14),  0U, wf_wday_5_map },
        { LV_IMG_HDR(38,  14),  0U, wf_wday_6_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_1_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_2_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_3_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_4_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_5_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_6_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_7_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_8_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_9_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_10_map },
        { LV_IMG_HDR(2,   2),   0U, wf_gif_11_map },
        { LV_IMG_HDR(2,   2),   0U, wf_wx_0_map },
        { LV_IMG_HDR(2,   2),   0U, wf_wx_1_map },
        { LV_IMG_HDR(2,   2),   0U, wf_wx_2_map },
        { LV_IMG_HDR(2,   2),   0U, wf_wx_3_map },
        { LV_IMG_HDR(2,   2),   0U, wf_wx_4_map },
        { LV_IMG_HDR(2,   2),   0U, wf_wx_5_map },
        { LV_IMG_HDR(2,   2),   0U, wf_wx_6_map },
        { LV_IMG_HDR(2,   2),   0U, wf_hand_h_map },
        { LV_IMG_HDR(2,   2),   0U, wf_hand_m_map },
        { LV_IMG_HDR(2,   2),   0U, wf_hand_s_map },
    }
};

/* Prevent compile-time constant folding of patched g_imgs descriptor headers */
static inline const wf_img_table_t *get_imgs(void) {
    const wf_img_table_t *p = &g_imgs;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Patchable Watchface Configuration Block v4 (184 bytes = 0xB8, 4-byte aligned)
 * ============================================================================ */

#define WF_FLAG_COLON             (1U << 0)
#define WF_FLAG_HIDE_STEPS        (1U << 1)
#define WF_FLAG_HIDE_KCAL         (1U << 2)
#define WF_FLAG_DATE_DMY          (1U << 3)
#define WF_FLAG_HIDE_LEAD_ZEROS   (1U << 4)
#define WF_FLAG_HIDE_DATE         (1U << 5)
#define WF_FLAG_HIDE_BATT_NUM     (1U << 6)
#define WF_FLAG_HIDE_BATT_ICON    (1U << 7)

#define WF_FLAG2_SHOW_WEATHER     (1U << 0)
#define WF_FLAG2_ANALOG_HANDS     (1U << 1)
#define WF_FLAG2_ANALOG_SEC       (1U << 2)
#define WF_FLAG2_HIDE_TIME        (1U << 3)

#define WF_WDAY_OFF               0U
#define WF_WDAY_CASIO_RULER       1U
#define WF_WDAY_PTBR_SPRITE       2U

#define WF_BAR_OFF                0U
#define WF_BAR_SEC60              1U
#define WF_BAR_STEPS_GOAL         2U
#define WF_BAR_BATTERY            3U

#define PACK_RECT(x, y, w, h, anim) \
    ((uint32_t)(x) | ((uint32_t)(y) << 8) | ((uint32_t)(w) << 16) | \
     (((uint32_t)(h) | ((uint32_t)(anim) << 7)) << 24))

typedef struct {
    uint32_t magic;          /* +0x00: 0x39424657 ("WFB9") */
    uint32_t version;        /* +0x04: 4 */
    char     ams_name[16];   /* +0x08: "dial_15\0" */
    char     title[32];      /* +0x18: Carousel title (ASCII, NUL-terminated) */
    uint16_t ink_rgb565;     /* +0x38: Primary live bar / colon / weekday color */
    uint16_t anim_rgb565;    /* +0x3a: Secondary animation color */
    uint16_t warn_rgb565;    /* +0x3c: Low-battery (<=20%) warning color */
    uint16_t steps_goal;     /* +0x3e: Daily step goal for WF_BAR_STEPS_GOAL */
    uint16_t time_y[4];      /* +0x40..0x47: H1, H2, M1, M2 Y */
    uint16_t date_y[4];      /* +0x48..0x4f: D0, D1, D2, D3 Y (supports stacked DD/MM!) */
    uint16_t batt_y;         /* +0x50: Battery % digits Y */
    uint16_t batt_icon_y;    /* +0x52: Battery icon sprite Y */
    uint16_t steps_y;        /* +0x54: Steps 5 digits Y */
    uint16_t steps_lbl_y;    /* +0x56: STEPS label sprite Y */
    uint16_t kcal_y;         /* +0x58: Kcal 4 digits Y */
    uint16_t kcal_lbl_y;     /* +0x5a: KCAL label sprite Y */
    uint16_t wday_y;         /* +0x5c: Weekday underline OR PT-BR sprite Y */
    uint16_t sec_y;          /* +0x5e: Live :SS digits Y (Casio ruler mode) */
    uint16_t ind24_y;        /* +0x60: 24H indicator bar Y (Casio ruler mode) */
    uint16_t bar_y;          /* +0x62: Progress bar origin Y */
    uint16_t colon_y0;       /* +0x64: Top colon dot Y */
    uint16_t colon_y1;       /* +0x66: Bottom colon dot Y */
    uint16_t warn_y;         /* +0x68: Dedicated low-battery warning strip Y */
    uint16_t gif_period_ms;  /* +0x6a: GIF background frame interval in ms (80..2000, 0=off) */
    uint8_t  time_x[4];      /* +0x6c..0x6f: H1, H2, M1, M2 X */
    uint8_t  date_x[4];      /* +0x70..0x73: D0, D1, D2, D3 X */
    uint8_t  batt_x[3];      /* +0x74..0x76: B100, B10, B1 X */
    uint8_t  batt_icon_x;    /* +0x77: Battery icon sprite X */
    uint8_t  steps_x;        /* +0x78: Steps 5 digits origin X (pitch 12) */
    uint8_t  steps_lbl_x;    /* +0x79: STEPS label X */
    uint8_t  kcal_x;         /* +0x7a: Kcal 4 digits origin X (pitch 12) */
    uint8_t  kcal_lbl_x;     /* +0x7b: KCAL label X */
    uint8_t  wday_x;         /* +0x7c: Weekday origin X */
    uint8_t  sec_x;          /* +0x7d: Live :SS origin X */
    uint8_t  ind24_x;        /* +0x7e: 24H indicator bar X */
    uint8_t  bar_x;          /* +0x7f: Progress bar origin X */
    uint8_t  bar_w;          /* +0x80: Bar segment width */
    uint8_t  bar_h;          /* +0x81: Bar segment height */
    int8_t   bar_dx;         /* +0x82: Bar X step per segment */
    int8_t   bar_dy;         /* +0x83: Bar Y step per segment (negative = vertical up!) */
    uint8_t  bar_count;      /* +0x84: Number of bar segments (1..15) */
    uint8_t  colon_x;        /* +0x85: Colon X */
    uint8_t  colon_w;        /* +0x86: Colon dot width */
    uint8_t  colon_h;        /* +0x87: Colon dot height */
    uint8_t  warn_x;         /* +0x88: Low-battery strip X */
    uint8_t  warn_w;         /* +0x89: Low-battery strip width (0 = disabled) */
    uint8_t  warn_h;         /* +0x8a: Low-battery strip height */
    uint8_t  flags;          /* +0x8b: WF_FLAG_* bitmask */
    uint8_t  wday_mode;      /* +0x8c: WF_WDAY_* */
    uint8_t  bar_mode;       /* +0x8d: WF_BAR_* */
    uint8_t  anim_mode;      /* +0x8e: 0=off, 1=blink_bot, 2=5rect_alternating */
    uint8_t  gif_frames;     /* +0x8f: 0..1=static bg, 2..12=animated GIF frame count */
    uint32_t anim_rects[5];  /* +0x90..0xa3: 5 x packed {x, y, w, h | (anim<<7)} */
    uint16_t weather_y;      /* +0xa4: Live weather icon Y (0..319) */
    uint16_t analog_cy;      /* +0xa6: Analog dial center Y (0..319) */
    uint8_t  weather_x;      /* +0xa8: Live weather icon X (0..171) */
    uint8_t  analog_cx;      /* +0xa9: Analog dial center X (0..171) */
    uint8_t  flags2;         /* +0xaa: WF_FLAG2_* bitmask */
    uint8_t  reserved_v4;    /* +0xab: 0 */
    uint8_t  hand_px[3];     /* +0xac..0xae: pivot X inside [H, M, S] sprites */
    uint8_t  reserved_v4b;   /* +0xaf: 0 */
    uint8_t  hand_py[3];     /* +0xb0..0xb2: pivot Y inside [H, M, S] sprites */
    uint8_t  reserved_v4c;   /* +0xb3: 0 */
    uint32_t reserved_v4d;   /* +0xb4..0xb7: 0 */
} wf_engine_cfg_t;

_Static_assert(sizeof(wf_engine_cfg_t) == 0xB8U, "wf_engine_cfg_t size mismatch");

__attribute__((aligned(4), used, visibility("hidden")))
const wf_engine_cfg_t g_cfg = {
    .magic        = 0x39424657U,
    .version      = 4U,
    .ams_name     = "dial_15",
    .title        = "Band9 Studio",
    .ink_rgb565   = 0x18E2U,
    .anim_rgb565  = 0xC77BU,
    .warn_rgb565  = 0xF800U,
    .steps_goal   = 8000U,
    .time_y       = { 204U, 204U, 204U, 204U },
    .date_y       = { 293U, 293U, 293U, 293U },
    .batt_y       = 293U,
    .batt_icon_y  = 293U,
    .steps_y      = 16U,
    .steps_lbl_y  = 46U,
    .kcal_y       = 16U,
    .kcal_lbl_y   = 46U,
    .wday_y       = 144U,
    .sec_y        = 134U,
    .ind24_y      = 144U,
    .bar_y        = 168U,
    .colon_y0     = 223U,
    .colon_y1     = 251U,
    .warn_y       = 309U,
    .gif_period_ms = 0U,
    .time_x       = { 12U, 47U, 93U, 128U },
    .date_x       = { 14U, 24U, 40U, 50U },
    .batt_x       = { 89U, 99U, 109U },
    .batt_icon_x  = 134U,
    .steps_x      = 13U,
    .steps_lbl_x  = 18U,
    .kcal_x       = 112U,
    .kcal_lbl_x   = 118U,
    .wday_x       = 14U,
    .sec_x        = 134U,
    .ind24_x      = 102U,
    .bar_x        = 19U,
    .bar_w        = 7U,
    .bar_h        = 11U,
    .bar_dx       = 9,
    .bar_dy       = 0,
    .bar_count    = 15U,
    .colon_x      = 83U,
    .colon_w      = 6U,
    .colon_h      = 8U,
    .warn_x       = 134U,
    .warn_w       = 24U,
    .warn_h       = 3U,
    .flags        = WF_FLAG_COLON | WF_FLAG_DATE_DMY,
    .wday_mode    = WF_WDAY_CASIO_RULER,
    .bar_mode     = WF_BAR_SEC60,
    .anim_mode    = 0U,
    .gif_frames   = 0U,
    .anim_rects   = {
        PACK_RECT(42,  136, 20, 18, 1),
        PACK_RECT(110, 136, 20, 18, 1),
        PACK_RECT(44,  144, 16,  4, 0),
        PACK_RECT(112, 144, 16,  4, 0),
        PACK_RECT(76,  166, 20,  4, 0),
    },
    .weather_y    = 0U,
    .analog_cy    = 140U,
    .weather_x    = 0U,
    .analog_cx    = 86U,
    .flags2       = 0U,
    .reserved_v4  = 0U,
    .hand_px      = { 6U, 5U, 3U },
    .reserved_v4b = 0U,
    .hand_py      = { 44U, 62U, 68U },
    .reserved_v4c = 0U,
    .reserved_v4d = 0U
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
    void *bars[15];        /* Unified progress bar segments (60s, steps, or battery) */
    void *bar_warn[3];     /* Low-battery <=20% red/amber overlay on bars[0..2] */
    void *warn_strip;      /* Dedicated low-battery warning strip under battery icon */
    void *sec_img[2];      /* Casio :SS digits */
    void *wday_bars[7];    /* Casio D S T Q Q S S underline rects */
    void *wday_img;        /* Single PT-BR themed weekday sprite (DOM..SAB) */
    void *colon[2];
    void *ind_24h;
    void *anim[5];
    void *wx_img;          /* Live weather condition icon (Sun/Moon/Partly/Cloud/Rain/Storm/Snow) */
    void *hand_h;          /* Rotating analog hour hand */
    void *hand_m;          /* Rotating analog minute hand */
    void *hand_s;          /* Rotating analog second hand */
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
    int32_t  last_bar_warn;
    int32_t  last_colon_on;
    int32_t  last_batt;
    int32_t  last_batt_lvl;
    int32_t  last_steps;
    int32_t  last_steps_cnt;
    int32_t  last_kcal;
    int32_t  last_kcal_cnt;
    int32_t  last_wx_idx;
    int32_t  last_h_ang;
    int32_t  last_m_ang;
    int32_t  last_s_ang;
    uint32_t last_anim_mask;
    void    *gif_img;
    uint32_t gif_idx;
} wf_ctx_t;

static rtc_time_t    g_rtc;
static wf_ctx_t     *g_ctx = NULL;
static wf_lv_style_t g_style_bg;
static wf_lv_style_t g_style_ink;
static wf_lv_style_t g_style_anim;
static wf_lv_style_t g_style_warn;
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

static uint32_t needs_fast_timer(const wf_engine_cfg_t *cfg) {
    return (cfg->anim_mode != 0U ||
            cfg->bar_mode == WF_BAR_SEC60 ||
            cfg->wday_mode == WF_WDAY_CASIO_RULER ||
            (cfg->flags & WF_FLAG_COLON) != 0U ||
            (cfg->flags2 & WF_FLAG2_ANALOG_SEC) != 0U) ? 1U : 0U;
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

    F(lv_style_init)(&g_style_warn);
    F(lv_style_set_radius)(&g_style_warn, 0);
    F(lv_style_set_bg_color)(&g_style_warn, cfg->warn_rgb565);
    F(lv_style_set_bg_opa)(&g_style_warn, 255U);
    F(lv_style_set_border_width)(&g_style_warn, 0);

    g_styles_ready = 1U;
}

static void deinit_styles(void) {
    if (!g_styles_ready) return;
    F(lv_style_reset)(&g_style_bg);
    F(lv_style_reset)(&g_style_ink);
    F(lv_style_reset)(&g_style_anim);
    F(lv_style_reset)(&g_style_warn);
    g_styles_ready = 0U;
}

/* Auto-sizes LVGL image widget directly from patched lv_img_dsc_t header! */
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

static void *create_hand_img(void *parent, uint32_t dsc_idx,
                             int32_t cx, int32_t cy, int32_t px, int32_t py) {
    const lv_img_dsc_t *dsc = &get_imgs()->dsc[dsc_idx];
    void *o = F(lv_img_create)(parent);
    if (!o) return NULL;
    F(lv_img_set_src_cache_flag)(o, 1U);
    F(lv_img_set_src)(o, dsc);
    F(lv_obj_set_pos)(o, cx - px, cy - py);
    F(lv_img_set_pivot)(o, px, py);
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
    ctx->last_bar_warn  = -1;
    ctx->last_colon_on  = -1;
    ctx->last_batt      = -1;
    ctx->last_batt_lvl  = -1;
    ctx->last_steps     = -1;
    ctx->last_steps_cnt = -1;
    ctx->last_kcal      = -1;
    ctx->last_kcal_cnt  = -1;
    ctx->last_wx_idx    = -1;
    ctx->last_h_ang     = -1;
    ctx->last_m_ang     = -1;
    ctx->last_s_ang     = -1;
    ctx->last_anim_mask = 0xFFFFFFFFU;
    ctx->gif_idx        = 0U;
}

/*
 * Maps Band 9 Active firmware ADL_WeatherClimateData() (0..20) + day/night hour
 * to 7 simple, crisp icon slots:
 *   0=Sun, 1=Moon, 2=PartlyCloudy, 3=Cloudy, 4=Rain, 5=Storm, 6=Snow.
 */
static uint32_t map_weather_icon(uint32_t code, uint32_t hour) {
    uint32_t is_night = (hour < 5U || hour >= 20U) ? 1U : 0U;
    switch (code) {
        case 0U:  return is_night ? 1U : 0U; /* Clear day / clear night */
        case 16U: return 1U;                 /* Clear night (explicit) */
        case 1U:
        case 17U: return 2U;                 /* Partly cloudy */
        case 3U:
        case 5U:
        case 6U:
        case 7U:
        case 8U:
        case 19U: return 4U;                 /* Rain / showers / freezing rain */
        case 4U:  return 5U;                 /* Thunderstorm */
        case 9U:
        case 10U:
        case 11U:
        case 15U: return 6U;                 /* Snow / sleet */
        default:  return 3U;                 /* Cloudy / overcast / fog / wind / unknown */
    }
}

static void update_weather(uint32_t hour) {
    wf_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->wx_img) return;
    const wf_engine_cfg_t *cfg = get_cfg();
    if ((cfg->flags2 & WF_FLAG2_SHOW_WEATHER) == 0U) return;
    uint32_t code = F(ADL_WeatherClimateData)();
    uint32_t idx  = map_weather_icon(code, hour);
    if ((int32_t)idx == ctx->last_wx_idx) return;
    ctx->last_wx_idx = (int32_t)idx;
    F(lv_img_set_src)(ctx->wx_img, &get_imgs()->dsc[IMG_WX_0 + idx]);
}

static void update_analog_hands(uint32_t hour, uint32_t min, uint32_t sec) {
    wf_ctx_t *ctx = g_ctx;
    if (!ctx) return;
    const wf_engine_cfg_t *cfg = get_cfg();
    if ((cfg->flags2 & WF_FLAG2_ANALOG_HANDS) == 0U) return;

    uint32_t h12 = hour % 12U;
    int32_t h_ang = (int32_t)(h12 * 300U + min * 5U);
    if (ctx->hand_h && h_ang != ctx->last_h_ang) {
        ctx->last_h_ang = h_ang;
        F(lv_img_set_angle)(ctx->hand_h, h_ang);
    }

    uint32_t show_sec = (cfg->flags2 & WF_FLAG2_ANALOG_SEC) ? 1U : 0U;
    int32_t m_ang = (int32_t)(min * 60U + (show_sec ? sec : 0U));
    if (ctx->hand_m && m_ang != ctx->last_m_ang) {
        ctx->last_m_ang = m_ang;
        F(lv_img_set_angle)(ctx->hand_m, m_ang);
    }

    if (show_sec && ctx->hand_s) {
        int32_t s_ang = (int32_t)(sec * 60U);
        if (s_ang != ctx->last_s_ang) {
            ctx->last_s_ang = s_ang;
            F(lv_img_set_angle)(ctx->hand_s, s_ang);
        }
    }
}

static void update_bar_segments(int32_t lit, uint32_t use_warn) {
    wf_ctx_t *ctx = g_ctx;
    const wf_engine_cfg_t *cfg = get_cfg();
    int32_t n = (int32_t)cfg->bar_count;
    if (n > 15) n = 15;
    if (lit < 0) lit = 0;
    if (lit > n) lit = n;
    if (lit == ctx->last_lit_bars && (int32_t)use_warn == ctx->last_bar_warn) return;

    int32_t prev_lit  = ctx->last_lit_bars;
    int32_t prev_warn = ctx->last_bar_warn;
    ctx->last_lit_bars = lit;
    ctx->last_bar_warn = (int32_t)use_warn;

    if (prev_lit < 0 || prev_warn != (int32_t)use_warn) {
        for (int i = 0; i < n; i++) {
            uint32_t on = (i < lit) ? 1U : 0U;
            if (i < 3 && ctx->bar_warn[i]) {
                set_visible(ctx->bars[i], (on && !use_warn) ? 1U : 0U);
                set_visible(ctx->bar_warn[i], (on && use_warn) ? 1U : 0U);
            } else {
                set_visible(ctx->bars[i], on);
            }
        }
    } else if (lit > prev_lit) {
        for (int i = prev_lit; i < lit; i++) {
            if (i < 3 && ctx->bar_warn[i] && use_warn) {
                set_visible(ctx->bar_warn[i], 1U);
            } else {
                set_visible(ctx->bars[i], 1U);
            }
        }
    } else {
        for (int i = lit; i < prev_lit; i++) {
            if (i < 3 && ctx->bar_warn[i] && use_warn) {
                set_visible(ctx->bar_warn[i], 0U);
            } else {
                set_visible(ctx->bars[i], 0U);
            }
        }
    }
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

    const wf_engine_cfg_t *cfg = get_cfg();
    const wf_img_table_t *imgs = get_imgs();
    uint32_t low_batt = (batt <= 20U) ? 1U : 0U;

    uint32_t lvl = (batt == 0U) ? 0U : ((batt + 9U) / 10U);
    if (lvl > 10U) lvl = 10U;
    if ((int32_t)lvl != ctx->last_batt_lvl) {
        ctx->last_batt_lvl = (int32_t)lvl;
        if (ctx->batt_icon) F(lv_img_set_src)(ctx->batt_icon, &imgs->dsc[IMG_BATT_0 + lvl]);
    }

    if (ctx->warn_strip) {
        set_visible(ctx->warn_strip, low_batt);
    }

    if (cfg->bar_mode == WF_BAR_BATTERY && cfg->bar_count > 0U) {
        int32_t n = (int32_t)cfg->bar_count;
        if (n > 15) n = 15;
        int32_t lit = (batt == 0U) ? 0 : (int32_t)((batt * (uint32_t)n + 99U) / 100U);
        update_bar_segments(lit, low_batt);
    }

    if ((cfg->flags & WF_FLAG_HIDE_BATT_NUM) == 0U) {
        uint32_t d0 = batt / 100U;
        uint32_t rem = batt - d0 * 100U;
        uint32_t d1 = rem / 10U;
        uint32_t d2 = rem - d1 * 10U;
        uint32_t hide_lz = (cfg->flags & WF_FLAG_HIDE_LEAD_ZEROS) != 0U;

        if (ctx->batt_img[0]) {
            uint32_t show0 = (!hide_lz) || (batt >= 100U);
            set_visible(ctx->batt_img[0], show0);
            if (show0) F(lv_img_set_src)(ctx->batt_img[0], &imgs->dsc[IMG_DATE_0 + d0]);
        }
        if (ctx->batt_img[1]) {
            uint32_t show1 = (!hide_lz) || (batt >= 10U);
            set_visible(ctx->batt_img[1], show1);
            if (show1) F(lv_img_set_src)(ctx->batt_img[1], &imgs->dsc[IMG_DATE_0 + d1]);
        }
        if (ctx->batt_img[2]) {
            F(lv_img_set_src)(ctx->batt_img[2], &imgs->dsc[IMG_DATE_0 + d2]);
        }
    }
}

static void update_vitality(const uint8_t *vit) {
    wf_ctx_t *ctx = g_ctx;
    if (!ctx || !vit) return;
    const wf_engine_cfg_t *cfg = get_cfg();
    const wf_img_table_t *imgs = get_imgs();
    uint32_t hide_lz = (cfg->flags & WF_FLAG_HIDE_LEAD_ZEROS) != 0U;

    /* Steps: uint32_t at offset +0x13c (4-byte aligned), clamped to 99999 */
    if ((cfg->flags & WF_FLAG_HIDE_STEPS) == 0U || cfg->bar_mode == WF_BAR_STEPS_GOAL) {
        uint32_t steps = *(const uint32_t *)(vit + 0x13cU);
        if (steps > 99999U) steps = 99999U;
        if ((int32_t)steps != ctx->last_steps) {
            ctx->last_steps = (int32_t)steps;

            if (cfg->bar_mode == WF_BAR_STEPS_GOAL && cfg->bar_count > 0U) {
                uint32_t goal = (cfg->steps_goal >= 100U) ? (uint32_t)cfg->steps_goal : 8000U;
                int32_t n = (int32_t)cfg->bar_count;
                if (n > 15) n = 15;
                int32_t lit = (steps >= goal) ? n : (int32_t)((steps * (uint32_t)n) / goal);
                if (steps > 0U && lit == 0) lit = 1;
                update_bar_segments(lit, 0U);
            }

            if ((cfg->flags & WF_FLAG_HIDE_STEPS) == 0U) {
                uint32_t v = steps;
                uint32_t digs[5];
                for (int i = 4; i >= 0; i--) {
                    uint32_t q = v / 10U;
                    digs[i] = v - q * 10U;
                    v = q;
                }
                int32_t first = 0;
                if (hide_lz) {
                    while (first < 4 && digs[first] == 0U) first++;
                }
                int32_t cnt = 5 - first;
                int32_t base_x = (int32_t)cfg->steps_x + (hide_lz ? ((5 - cnt) * 6) : 0);
                int32_t sy = (int32_t)cfg->steps_y;
                uint32_t reposition = (cnt != ctx->last_steps_cnt) ? 1U : 0U;
                ctx->last_steps_cnt = cnt;
                for (int i = 0; i < 5; i++) {
                    if (!ctx->steps_img[i]) continue;
                    if (i < cnt) {
                        set_visible(ctx->steps_img[i], 1U);
                        if (reposition) F(lv_obj_set_pos)(ctx->steps_img[i], base_x + i * 12, sy);
                        F(lv_img_set_src)(ctx->steps_img[i], &imgs->dsc[IMG_STEPS_0 + digs[first + i]]);
                    } else {
                        set_visible(ctx->steps_img[i], 0U);
                    }
                }
            }
        }
    }

    /* Kcal: uint16_t at offset +0x148 (2-byte aligned), clamped to 9999 */
    if ((cfg->flags & WF_FLAG_HIDE_KCAL) == 0U) {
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
            int32_t first = 0;
            if (hide_lz) {
                while (first < 3 && digs[first] == 0U) first++;
            }
            int32_t cnt = 4 - first;
            int32_t base_x = (int32_t)cfg->kcal_x + (hide_lz ? ((4 - cnt) * 6) : 0);
            int32_t ky = (int32_t)cfg->kcal_y;
            uint32_t reposition = (cnt != ctx->last_kcal_cnt) ? 1U : 0U;
            ctx->last_kcal_cnt = cnt;
            for (int i = 0; i < 4; i++) {
                if (!ctx->kcal_img[i]) continue;
                if (i < cnt) {
                    set_visible(ctx->kcal_img[i], 1U);
                    if (reposition) F(lv_obj_set_pos)(ctx->kcal_img[i], base_x + i * 12, ky);
                    F(lv_img_set_src)(ctx->kcal_img[i], &imgs->dsc[IMG_STEPS_0 + digs[first + i]]);
                } else {
                    set_visible(ctx->kcal_img[i], 0U);
                }
            }
        }
    }
}

static void update_time_tick(void) {
    wf_ctx_t *ctx = g_ctx;
    if (!ctx) return;
    const wf_engine_cfg_t *cfg = get_cfg();
    const wf_img_table_t *imgs = get_imgs();
    uint32_t fast = needs_fast_timer(cfg);

    F(ADL_GetRtcTime)(&g_rtc);

    uint32_t sec  = ((uint32_t)g_rtc.sec  <= 59U) ? (uint32_t)g_rtc.sec  : 0U;
    uint32_t min  = ((uint32_t)g_rtc.min  <= 59U) ? (uint32_t)g_rtc.min  : 0U;
    uint32_t hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 0U;

    /* Ultra-efficient 1 Hz static fast-path: 0 LVGL calls for 59 out of 60 seconds! */
    if (!fast &&
        (int32_t)min == ctx->last_min &&
        (int32_t)hour == ctx->last_raw_hour &&
        (int32_t)g_rtc.mday == ctx->last_mday &&
        ctx->last_disp_h >= 0) {
        return;
    }

    /* Fast-timer same-second fast-path: 0 LVGL calls on duplicate 500ms tick */
    if (fast &&
        (int32_t)sec == ctx->last_sec &&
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
            ctx->last_disp_h = -1;
        }

        uint32_t disp_h = is24h ? hour : F(USER_24To12Hour)(hour);
        if (disp_h > 23U) disp_h = 0U;
        if ((int32_t)disp_h != ctx->last_disp_h) {
            ctx->last_disp_h = (int32_t)disp_h;
            uint32_t h10 = disp_h / 10U;
            uint32_t h1  = disp_h - h10 * 10U;
            if (ctx->time_img[0]) F(lv_img_set_src)(ctx->time_img[0], &imgs->dsc[IMG_TIME_0 + h10]);
            if (ctx->time_img[1]) F(lv_img_set_src)(ctx->time_img[1], &imgs->dsc[IMG_TIME_0 + h1]);
        }

        if ((int32_t)min != ctx->last_min) {
            ctx->last_min = (int32_t)min;
            uint32_t m10 = min / 10U;
            uint32_t m1  = min - m10 * 10U;
            if (ctx->time_img[2]) F(lv_img_set_src)(ctx->time_img[2], &imgs->dsc[IMG_TIME_0 + m10]);
            if (ctx->time_img[3]) F(lv_img_set_src)(ctx->time_img[3], &imgs->dsc[IMG_TIME_0 + m1]);
        }

        if ((cfg->flags & WF_FLAG_HIDE_DATE) == 0U) {
            uint32_t mon  = ((uint32_t)g_rtc.mon  >= 1U && (uint32_t)g_rtc.mon  <= 12U) ? (uint32_t)g_rtc.mon  : 1U;
            uint32_t mday = ((uint32_t)g_rtc.mday >= 1U && (uint32_t)g_rtc.mday <= 31U) ? (uint32_t)g_rtc.mday : 1U;
            if ((int32_t)mon != ctx->last_mon || (int32_t)mday != ctx->last_mday) {
                ctx->last_mon  = (int32_t)mon;
                ctx->last_mday = (int32_t)mday;
                uint32_t left  = (cfg->flags & WF_FLAG_DATE_DMY) ? mday : mon;
                uint32_t right = (cfg->flags & WF_FLAG_DATE_DMY) ? mon  : mday;
                uint32_t l10 = left / 10U,  l1 = left - l10 * 10U;
                uint32_t r10 = right / 10U, r1 = right - r10 * 10U;
                if (ctx->date_img[0]) F(lv_img_set_src)(ctx->date_img[0], &imgs->dsc[IMG_DATE_0 + l10]);
                if (ctx->date_img[1]) F(lv_img_set_src)(ctx->date_img[1], &imgs->dsc[IMG_DATE_0 + l1]);
                if (ctx->date_img[2]) F(lv_img_set_src)(ctx->date_img[2], &imgs->dsc[IMG_DATE_0 + r10]);
                if (ctx->date_img[3]) F(lv_img_set_src)(ctx->date_img[3], &imgs->dsc[IMG_DATE_0 + r1]);
            }
        }

        uint32_t wday = ((uint32_t)g_rtc.wday <= 6U) ? (uint32_t)g_rtc.wday : 0U;
        if ((int32_t)wday != ctx->last_wday) {
            if (cfg->wday_mode == WF_WDAY_CASIO_RULER) {
                if (ctx->last_wday >= 0 && ctx->last_wday <= 6) {
                    set_visible(ctx->wday_bars[ctx->last_wday], 0U);
                } else {
                    for (int d = 0; d < 7; d++) set_visible(ctx->wday_bars[d], (uint32_t)(d == (int)wday));
                }
                set_visible(ctx->wday_bars[wday], 1U);
            } else if (cfg->wday_mode == WF_WDAY_PTBR_SPRITE && ctx->wday_img) {
                F(lv_img_set_src)(ctx->wday_img, &imgs->dsc[IMG_WDAY_0 + wday]);
            }
            ctx->last_wday = (int32_t)wday;
        }

        if (cfg->flags2 & WF_FLAG2_SHOW_WEATHER) {
            update_weather(hour);
        }
        if ((cfg->flags2 & WF_FLAG2_ANALOG_HANDS) && ((cfg->flags2 & WF_FLAG2_ANALOG_SEC) == 0U)) {
            update_analog_hands(hour, min, 0U);
        }
    }

    if (!fast) return;

    /* Rotating analog hands with live second sweep (dirty-tracked per hand) */
    if (cfg->flags2 & WF_FLAG2_ANALOG_HANDS) {
        update_analog_hands(hour, min, sec);
    }

    /* 60-second chronograph bar (only in WF_BAR_SEC60 mode) */
    if (cfg->bar_mode == WF_BAR_SEC60 && cfg->bar_count > 0U) {
        int32_t n = (int32_t)cfg->bar_count;
        if (n > 15) n = 15;
        int32_t lit = (n == 15) ? (int32_t)((sec + 3U) >> 2) : (int32_t)((sec * (uint32_t)n + 59U) / 60U);
        update_bar_segments(lit, 0U);
    }

    /* Live :SS digits (only in Casio ruler mode) */
    if (cfg->wday_mode == WF_WDAY_CASIO_RULER) {
        uint32_t s10 = sec / 10U;
        uint32_t s1  = sec - s10 * 10U;
        if ((int32_t)s10 != ctx->last_s10) {
            ctx->last_s10 = (int32_t)s10;
            if (ctx->sec_img[0]) F(lv_img_set_src)(ctx->sec_img[0], &imgs->dsc[IMG_DATE_0 + s10]);
        }
        if (ctx->sec_img[1]) F(lv_img_set_src)(ctx->sec_img[1], &imgs->dsc[IMG_DATE_0 + s1]);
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
    wf_ctx_t *ctx = g_ctx;
    if (!ctx) return;
    const wf_engine_cfg_t *cfg = get_cfg();
    if (cfg->gif_frames > 1U) {
        uint32_t total = (uint32_t)cfg->gif_frames;
        if (total > WF_MAX_GIF_FRAMES) total = WF_MAX_GIF_FRAMES;
        uint32_t next = ctx->gif_idx + 1U;
        if (next >= total) next = 0U;
        ctx->gif_idx = next;
        if (ctx->gif_img) {
            if (next == 0U) {
                set_visible(ctx->gif_img, 0U);
            } else {
                F(lv_img_set_src)(ctx->gif_img, &get_imgs()->dsc[IMG_GIF_1 + (next - 1U)]);
                if (next == 1U) set_visible(ctx->gif_img, 1U);
            }
        } else if (ctx->bg_img) {
            uint32_t dsc_idx = (next == 0U) ? IMG_BG : (IMG_GIF_1 + (next - 1U));
            F(lv_img_set_src)(ctx->bg_img, &get_imgs()->dsc[dsc_idx]);
        }
    }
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

    /* Background sprite (+ optional cropped GIF stage overlay below clock/widgets!) */
    const wf_engine_cfg_t *cfg = get_cfg();
    ctx->bg_img = create_img(root, IMG_BG, 0, 0);
    if (cfg->gif_frames > 1U) {
        uint32_t ghdr = get_imgs()->dsc[IMG_GIF_1].header;
        uint32_t gw = (ghdr >> 10) & 0x7FFU;
        uint32_t gh = (ghdr >> 21) & 0x7FFU;
        if ((gw < 172U || gh < 320U) && gw > 2U && gh > 2U) {
            uint32_t packed = cfg->anim_rects[0];
            int32_t gx = (int32_t)(packed & 0xFFFFU);
            int32_t gy = (int32_t)((packed >> 16) & 0xFFFFU);
            if (gx > 170) gx = 0;
            if (gy > 318) gy = 0;
            ctx->gif_img = create_img(root, IMG_GIF_1, gx, gy);
            set_visible(ctx->gif_img, 0U);
        }
    }

    /* 4 main time digits (omitted in pure analog faces when WF_FLAG2_HIDE_TIME is set) */
    if ((cfg->flags2 & WF_FLAG2_HIDE_TIME) == 0U) {
        for (int i = 0; i < 4; i++) {
            ctx->time_img[i] = create_img(root, IMG_TIME_0,
                (int32_t)cfg->time_x[i], (int32_t)cfg->time_y[i]);
        }
    }

    /* Date digits (horizontal or stacked vertical) */
    if ((cfg->flags & WF_FLAG_HIDE_DATE) == 0U) {
        for (int i = 0; i < 4; i++) {
            ctx->date_img[i] = create_img(root, IMG_DATE_0,
                (int32_t)cfg->date_x[i], (int32_t)cfg->date_y[i]);
        }
    }

    /* Battery % digits, icon, and optional <=20% warning strip */
    if ((cfg->flags & WF_FLAG_HIDE_BATT_NUM) == 0U) {
        int32_t by = (int32_t)cfg->batt_y;
        for (int i = 0; i < 3; i++) {
            ctx->batt_img[i] = create_img(root, IMG_DATE_0, (int32_t)cfg->batt_x[i], by);
        }
    }
    if ((cfg->flags & WF_FLAG_HIDE_BATT_ICON) == 0U) {
        ctx->batt_icon = create_img(root, IMG_BATT_0, (int32_t)cfg->batt_icon_x, (int32_t)cfg->batt_icon_y);
    }
    if (cfg->warn_w > 0U && cfg->warn_h > 0U) {
        ctx->warn_strip = create_rect(root, &g_style_warn,
            (int32_t)cfg->warn_x, (int32_t)cfg->warn_y,
            (int32_t)cfg->warn_w, (int32_t)cfg->warn_h);
        set_visible(ctx->warn_strip, 0U);
    }

    /* Steps (5 digits + STEPS label) — zero allocation if hidden! */
    if ((cfg->flags & WF_FLAG_HIDE_STEPS) == 0U) {
        int32_t sx = (int32_t)cfg->steps_x;
        int32_t sy = (int32_t)cfg->steps_y;
        for (int i = 0; i < 5; i++) {
            ctx->steps_img[i] = create_img(root, IMG_STEPS_0, sx + i * 12, sy);
        }
        ctx->lbl_steps = create_img(root, IMG_LBL_STEPS, (int32_t)cfg->steps_lbl_x, (int32_t)cfg->steps_lbl_y);
    }

    /* Kcal (4 digits + KCAL label) — zero allocation if hidden! */
    if ((cfg->flags & WF_FLAG_HIDE_KCAL) == 0U) {
        int32_t kx = (int32_t)cfg->kcal_x;
        int32_t ky = (int32_t)cfg->kcal_y;
        for (int i = 0; i < 4; i++) {
            ctx->kcal_img[i] = create_img(root, IMG_STEPS_0, kx + i * 12, ky);
        }
        ctx->lbl_kcal = create_img(root, IMG_LBL_KCAL, (int32_t)cfg->kcal_lbl_x, (int32_t)cfg->kcal_lbl_y);
    }

    /* Unified progress bar (60s chrono, daily steps goal, or battery level — horizontal or vertical!) */
    if (cfg->bar_mode != WF_BAR_OFF && cfg->bar_count > 0U) {
        int32_t n = (int32_t)cfg->bar_count;
        if (n > 15) n = 15;
        int32_t bx = (int32_t)cfg->bar_x;
        int32_t by = (int32_t)cfg->bar_y;
        int32_t bw = (int32_t)cfg->bar_w;
        int32_t bh = (int32_t)cfg->bar_h;
        int32_t dx = (int32_t)cfg->bar_dx;
        int32_t dy = (int32_t)cfg->bar_dy;
        for (int i = 0; i < n; i++) {
            int32_t px = bx + i * dx;
            int32_t py = by + i * dy;
            ctx->bars[i] = create_rect(root, &g_style_ink, px, py, bw, bh);
            set_visible(ctx->bars[i], 0U);
            if (cfg->bar_mode == WF_BAR_BATTERY && i < 3) {
                ctx->bar_warn[i] = create_rect(root, &g_style_warn, px, py, bw, bh);
                set_visible(ctx->bar_warn[i], 0U);
            }
        }
    }

    /* Weekday mode: Casio ruler (7 underlines + 24H + :SS) OR single themed PT-BR sprite (DOM..SAB) */
    if (cfg->wday_mode == WF_WDAY_CASIO_RULER) {
        int32_t wx = (int32_t)cfg->wday_x;
        int32_t wy = (int32_t)cfg->wday_y;
        for (int d = 0; d < 7; d++) {
            ctx->wday_bars[d] = create_rect(root, &g_style_ink, wx + d * 12, wy, 9, 4);
        }
        ctx->sec_img[0] = create_img(root, IMG_DATE_0, (int32_t)cfg->sec_x, (int32_t)cfg->sec_y);
        ctx->sec_img[1] = create_img(root, IMG_DATE_0, (int32_t)cfg->sec_x + 11, (int32_t)cfg->sec_y);
        ctx->ind_24h = create_rect(root, &g_style_ink, (int32_t)cfg->ind24_x, (int32_t)cfg->ind24_y, 18, 4);
    } else if (cfg->wday_mode == WF_WDAY_PTBR_SPRITE) {
        ctx->wday_img = create_img(root, IMG_WDAY_0, (int32_t)cfg->wday_x, (int32_t)cfg->wday_y);
    }

    /* Blinking colon dots (dynamic colon_w x colon_h) */
    if (cfg->flags & WF_FLAG_COLON) {
        int32_t cx = (int32_t)cfg->colon_x;
        int32_t cw = (cfg->colon_w > 0U) ? (int32_t)cfg->colon_w : 6;
        int32_t ch = (cfg->colon_h > 0U) ? (int32_t)cfg->colon_h : 8;
        ctx->colon[0] = create_rect(root, &g_style_ink, cx, (int32_t)cfg->colon_y0, cw, ch);
        ctx->colon[1] = create_rect(root, &g_style_ink, cx, (int32_t)cfg->colon_y1, cw, ch);
    }

    /* Optional live weather condition icon (drawn below analog hands!) */
    if (cfg->flags2 & WF_FLAG2_SHOW_WEATHER) {
        ctx->wx_img = create_img(root, IMG_WX_0, (int32_t)cfg->weather_x, (int32_t)cfg->weather_y);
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

    /* Optional real rotating analog hands (top-most z-order: hour -> minute -> second) */
    if (cfg->flags2 & WF_FLAG2_ANALOG_HANDS) {
        int32_t cx = (int32_t)cfg->analog_cx;
        int32_t cy = (int32_t)cfg->analog_cy;
        ctx->hand_h = create_hand_img(root, IMG_HAND_H, cx, cy, (int32_t)cfg->hand_px[0], (int32_t)cfg->hand_py[0]);
        ctx->hand_m = create_hand_img(root, IMG_HAND_M, cx, cy, (int32_t)cfg->hand_px[1], (int32_t)cfg->hand_py[1]);
        if (cfg->flags2 & WF_FLAG2_ANALOG_SEC) {
            ctx->hand_s = create_hand_img(root, IMG_HAND_S, cx, cy, (int32_t)cfg->hand_px[2], (int32_t)cfg->hand_py[2]);
        }
    }

    /* Initial synchronous paint of RTC, Weather, Analog Hands, Battery & Vitality */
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
    const wf_engine_cfg_t *cfg = get_cfg();
    if (cfg->flags2 & WF_FLAG2_SHOW_WEATHER) {
        uint32_t hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 12U;
        update_weather(hour);
    }
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery((uint32_t)us[0x3eU]);
    const uint8_t *vit = F(UX_VitalityGetCurAppData)();
    if (vit) update_vitality(vit);

    if (!ctx->timer) {
        uint32_t period;
        if (cfg->gif_frames > 1U) {
            period = (cfg->gif_period_ms >= 60U && cfg->gif_period_ms <= 2000U)
                ? (uint32_t)cfg->gif_period_ms : 180U;
        } else {
            period = needs_fast_timer(cfg) ? 500U : 1000U;
        }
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
        if (evt->data && evt->len >= 0x14AU) {
            update_vitality((const uint8_t *)evt->data);
        } else {
            const uint8_t *vit = F(UX_VitalityGetCurAppData)();
            if (vit) update_vitality(vit);
        }
        const wf_engine_cfg_t *cfg = get_cfg();
        if (cfg->flags2 & WF_FLAG2_SHOW_WEATHER) {
            uint32_t hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 12U;
            update_weather(hour);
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
    F(UX_DialWfGetThumbnail)(&get_imgs()->dsc[IMG_PREVIEW]);
    return F(AMS_AppRegister)(&g_app_info);
}

__attribute__((visibility("default"), used))
int dlmodule_cleanup(void) {
    return F(AMS_AppUninstall)(&g_app_info);
}
