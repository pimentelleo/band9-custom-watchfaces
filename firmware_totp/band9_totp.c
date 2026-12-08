/*
 * Band 9 Active Native ARMv8-M Offline 2FA Authenticator (RFC 6238 TOTP)
 * Target: Xiaomi Smart Band 9 Active (N69 / Actions ATS3085E, Cortex-M33 Thumb-2)
 * License: GPL-3.0
 *
 * Uses ONLY the 42 hardware-verified Band 9 Active RTOS/AMS/LVGL symbols:
 *   - Pure C RFC 6238 TOTP with HMAC-SHA1 (algo=0) and HMAC-SHA256 (algo=1)
 *   - Up to 8 accounts per watchface slot (ID 78), switched via tactile buttons
 *   - Giant 6-digit code (24x54) that turns coral-red in the final 5 seconds
 *   - Live 30s/60s 12-segment countdown bar + exact remaining seconds
 *   - Next-window TOTP preview ("PROX XXX XXX") so you never wait on 2s left
 *   - Self-verifying UTC timestamp from hardware RTC (normalizes year & cross-checks wday)
 *   - Pure 32-bit unsigned arithmetic (zero libgcc __aeabi_uldivmod calls, valid to year 2106)
 *   - Strict alignment (-mno-unaligned-access), static .bss crypto scratch (<128B stack),
 *     0 PLT, 0 JUMP_SLOT, long-press anywhere safely opens "dial" carousel.
 */

#include <stdint.h>
#include <stddef.h>

/* ============================================================================
 * Band 9 Active RTOS / AMS / LVGL Firmware Imports (42 hardware-verified symbols)
 * ============================================================================ */

typedef struct {
    int32_t sec;         /* +0x00: 0..59 */
    int32_t min;         /* +0x04: 0..59 */
    int32_t hour;        /* +0x08: 0..23 */
    int32_t wday;        /* +0x0c: 0=Sun..6=Sat */
    int32_t mday;        /* +0x10: 1..31 */
    int32_t mon;         /* +0x14: 1..12 */
    int32_t year;        /* +0x18 */
    int32_t reserved[9]; /* 64B total: firmware writes >= 32B into ADL_GetRtcTime */
} rtc_time_t;

typedef struct {
    uint32_t pad0[3];
    const char *name;
    uint32_t pad1;
    void *root;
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
    uint32_t header;
    uint32_t data_size;
    const uint8_t *data;
} lv_img_dsc_t;

typedef struct {
    uint32_t words[4];
} tp_lv_style_t;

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
extern void          *memset(void *dst, int val, uint32_t n);
extern int            strcmp(const char *a, const char *b);

/* ============================================================================
 * 45 Resource Sprites (resolved from companion resource.so)
 * ============================================================================ */

extern const uint8_t tp_bg_map[];
extern const uint8_t tp_preview_map[];
extern const uint8_t tp_big_0_map[],  tp_big_1_map[],  tp_big_2_map[],  tp_big_3_map[],  tp_big_4_map[];
extern const uint8_t tp_big_5_map[],  tp_big_6_map[],  tp_big_7_map[],  tp_big_8_map[],  tp_big_9_map[];
extern const uint8_t tp_warn_0_map[], tp_warn_1_map[], tp_warn_2_map[], tp_warn_3_map[], tp_warn_4_map[];
extern const uint8_t tp_warn_5_map[], tp_warn_6_map[], tp_warn_7_map[], tp_warn_8_map[], tp_warn_9_map[];
extern const uint8_t tp_sm_0_map[],   tp_sm_1_map[],   tp_sm_2_map[],   tp_sm_3_map[],   tp_sm_4_map[];
extern const uint8_t tp_sm_5_map[],   tp_sm_6_map[],   tp_sm_7_map[],   tp_sm_8_map[],   tp_sm_9_map[];
extern const uint8_t tp_acc_0_map[],  tp_acc_1_map[],  tp_acc_2_map[],  tp_acc_3_map[];
extern const uint8_t tp_acc_4_map[],  tp_acc_5_map[],  tp_acc_6_map[],  tp_acc_7_map[];
extern const uint8_t tp_btn_prev_map[];
extern const uint8_t tp_btn_next_map[];
extern const uint8_t tp_batt_0_map[], tp_batt_1_map[], tp_batt_2_map[];

enum {
    IMG_BG        = 0,
    IMG_PREVIEW   = 1,
    IMG_BIG_0     = 2,   /* 2..11  (24x54) normal code digits */
    IMG_WARN_0    = 12,  /* 12..21 (24x54) urgent <=5s coral digits */
    IMG_SM_0      = 22,  /* 22..31 (10x14) small clock/batt/countdown/next */
    IMG_ACC_0     = 32,  /* 32..39 (156x44) pre-rendered account banners */
    IMG_BTN_PREV  = 40,  /* 70x48 */
    IMG_BTN_NEXT  = 41,  /* 70x48 */
    IMG_BATT_0    = 42,  /* low (24x14) */
    IMG_BATT_1    = 43,  /* mid (24x14) */
    IMG_BATT_2    = 44,  /* hi  (24x14) */
    IMG_COUNT     = 45
};

#define LV_IMG_HDR(w, h)  (25U | ((uint32_t)(w) << 10) | ((uint32_t)(h) << 21))

typedef struct {
    uint32_t     magic;       /* "IDT9" = 0x39544449 */
    uint32_t     count;       /* 45 */
    lv_img_dsc_t dsc[IMG_COUNT];
} tp_img_table_t;

__attribute__((aligned(4), used, visibility("hidden")))
const tp_img_table_t g_imgs = {
    .magic = 0x39544449U,
    .count = IMG_COUNT,
    .dsc = {
        { LV_IMG_HDR(172, 320), 0U, tp_bg_map },
        { LV_IMG_HDR(124, 222), 0U, tp_preview_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_0_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_1_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_2_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_3_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_4_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_5_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_6_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_7_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_8_map },
        { LV_IMG_HDR(24,   54), 0U, tp_big_9_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_0_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_1_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_2_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_3_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_4_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_5_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_6_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_7_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_8_map },
        { LV_IMG_HDR(24,   54), 0U, tp_warn_9_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_0_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_1_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_2_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_3_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_4_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_5_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_6_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_7_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_8_map },
        { LV_IMG_HDR(10,   14), 0U, tp_sm_9_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_0_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_1_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_2_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_3_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_4_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_5_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_6_map },
        { LV_IMG_HDR(156,  44), 0U, tp_acc_7_map },
        { LV_IMG_HDR(70,   48), 0U, tp_btn_prev_map },
        { LV_IMG_HDR(70,   48), 0U, tp_btn_next_map },
        { LV_IMG_HDR(24,   14), 0U, tp_batt_0_map },
        { LV_IMG_HDR(24,   14), 0U, tp_batt_1_map },
        { LV_IMG_HDR(24,   14), 0U, tp_batt_2_map },
    }
};

static inline const tp_img_table_t *get_imgs(void) {
    const tp_img_table_t *p = &g_imgs;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Patchable Config Block "WFT9" v1 (608 bytes = 0x260, strictly 4-byte aligned)
 * ============================================================================ */

#define TOTP_MAX_ACCOUNTS   8U
#define TOTP_ALGO_SHA1      0U
#define TOTP_ALGO_SHA256    1U

typedef struct {
    uint8_t  secret[64]; /* +0x00: raw secret bytes (already hashed if >64B) */
    uint8_t  secret_len; /* +0x40: 1..64 */
    uint8_t  algo;       /* +0x41: 0=SHA1, 1=SHA256 */
    uint8_t  period;     /* +0x42: 30 or 60 */
    uint8_t  digits;     /* +0x43: 6 */
} totp_account_t;        /* 68 bytes */

typedef struct {
    uint32_t       magic;                        /* +0x00: "WFT9" = 0x39544657 */
    uint32_t       version;                      /* +0x04: 1 */
    char           ams_name[16];                 /* +0x08: "dial_78\0" */
    char           title[32];                    /* +0x18: "2FA Auth\0" */
    int32_t        utc_offset_sec;               /* +0x38: e.g. -10800 for UTC-3 */
    uint16_t       fallback_year;                /* +0x3C: e.g. 2026 */
    uint8_t        account_count;                /* +0x3E: 1..8 */
    uint8_t        reserved;                     /* +0x3F: 0 */
    totp_account_t accounts[TOTP_MAX_ACCOUNTS];  /* +0x40..0x25F: 544 bytes */
} totp_cfg_t;

__attribute__((aligned(4), used, visibility("hidden")))
const totp_cfg_t g_cfg = {
    .magic          = 0x39544657U,
    .version        = 1U,
    .ams_name       = "dial_78",
    .title          = "2FA Auth",
    .utc_offset_sec = -10800,
    .fallback_year  = 2026U,
    .account_count  = 1U,
    .reserved       = 0U,
    .accounts = {
        {
            /* Default RFC 6238 SHA-1 test secret "12345678901234567890" */
            .secret = {
                '1','2','3','4','5','6','7','8','9','0',
                '1','2','3','4','5','6','7','8','9','0'
            },
            .secret_len = 20U,
            .algo       = TOTP_ALGO_SHA1,
            .period     = 30U,
            .digits     = 6U,
        }
    }
};

static inline const totp_cfg_t *get_cfg(void) {
    const totp_cfg_t *p = &g_cfg;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Runtime State & Static Crypto Scratch (in .bss -> minimal RTOS stack usage!)
 * ============================================================================ */

typedef struct {
    uint32_t w[80];
    uint8_t  block[128];  /* max HMAC input = 64 + 32 = 96B, padded to 128B (2 blocks) */
    uint8_t  inner[32];   /* inner SHA-1 (20B) or SHA-256 (32B) digest */
    uint8_t  outer[32];   /* final HMAC digest */
} tp_crypto_scratch_t;

typedef struct {
    void *root_cont;
    void *bg_img;
    void *clk_img[4];          /* top HH:MM */
    void *batt_img[3];         /* top battery % */
    void *batt_icon;
    void *acc_img;             /* account banner (156x44) */
    void *dot_objs[8];         /* account indicator dots */
    void *code_img[6];         /* giant 6-digit TOTP code */
    void *next_img[6];         /* small 6-digit next-window TOTP preview */
    void *rem_img[2];          /* 2-digit remaining seconds */
    void *bars_ok[12];         /* emerald/cyan progress segments */
    void *bars_warn[12];       /* coral-red <=5s warning segments */
    void *btn_prev;            /* tactile < ANT */
    void *btn_next;            /* tactile PROX > */
    void *timer;

    int32_t  last_clk_min;
    int32_t  last_clk_hour;
    int32_t  last_is24h;
    int32_t  last_batt;
    int32_t  last_acc;
    uint32_t last_counter;
    uint32_t have_counter;
    int32_t  last_warn;
    int32_t  last_rem;
    int32_t  last_bars;
    uint32_t cur_code;
    uint32_t next_code;
    int32_t  last_code_digits[6];
    int32_t  last_next_digits[6];
    int32_t  last_rem_digits[2];
} tp_ctx_t;

static rtc_time_t          g_rtc;
static tp_crypto_scratch_t g_crypto;
static uint32_t            g_selected_acc = 0U; /* persists across screen sleep/wake */
static tp_ctx_t           *g_ctx = NULL;
static tp_lv_style_t       g_style_bg;
static tp_lv_style_t       g_style_emerald;
static tp_lv_style_t       g_style_coral;
static tp_lv_style_t       g_style_dot_on;
static tp_lv_style_t       g_style_dot_off;
static uint32_t            g_styles_ready = 0U;
static uint32_t            g_suppress_click = 0U;

/* RGB565 palette matching Chrono Vault theme */
#define RGB565_BG       0x0862U /* #0A0D12 */
#define RGB565_EMERALD  0x2693U /* #2DD49A */
#define RGB565_CORAL    0xF1EBU /* #F43F5E */
#define RGB565_DOT_ON   0x36DBU /* #38DBDA */
#define RGB565_DOT_OFF  0x2145U /* #22292E */

/* Force GOT-indirect calls (R_ARM_GLOB_DAT, zero PLT/R_ARM_JUMP_SLOT) */
#define F(fn) ({ __typeof__(&(fn)) _f = &(fn); __asm__("" : "+r"(_f)); _f; })

/* ============================================================================
 * Pure-C Cryptographic Primitives: SHA-1, SHA-256, HMAC & RFC 6238 TOTP
 * ============================================================================ */

static inline uint32_t rol32(uint32_t x, uint32_t n) {
    return (x << n) | (x >> (32U - n));
}

static inline uint32_t ror32(uint32_t x, uint32_t n) {
    return (x >> n) | (x << (32U - n));
}

static inline uint32_t load_be32(const uint8_t *p) {
    return ((uint32_t)p[0] << 24) |
           ((uint32_t)p[1] << 16) |
           ((uint32_t)p[2] << 8)  |
           ((uint32_t)p[3]);
}

static inline void store_be32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)(v >> 24);
    p[1] = (uint8_t)(v >> 16);
    p[2] = (uint8_t)(v >> 8);
    p[3] = (uint8_t)(v & 0xFFU);
}

/* SHA-1 over data in g_crypto.block[0..len-1] (len <= 96 bytes -> always <= 2 blocks) */
static void sha1_compute(uint32_t len, uint8_t out20[20]) {
    uint8_t *buf = g_crypto.block;
    uint32_t total_blocks = (len + 9U <= 64U) ? 1U : 2U;
    uint32_t padded_len = total_blocks * 64U;

    buf[len] = 0x80U;
    for (uint32_t i = len + 1U; i < padded_len - 8U; i++) {
        buf[i] = 0U;
    }
    store_be32(buf + padded_len - 8U, 0U);
    store_be32(buf + padded_len - 4U, len << 3);

    uint32_t h0 = 0x67452301U;
    uint32_t h1 = 0xEFCDAB89U;
    uint32_t h2 = 0x98BADCFEU;
    uint32_t h3 = 0x10325476U;
    uint32_t h4 = 0xC3D2E1F0U;
    uint32_t *w = g_crypto.w;

    for (uint32_t blk = 0U; blk < total_blocks; blk++) {
        const uint8_t *p = buf + blk * 64U;
        for (uint32_t i = 0U; i < 16U; i++) {
            w[i] = load_be32(p + i * 4U);
        }
        for (uint32_t i = 16U; i < 80U; i++) {
            w[i] = rol32(w[i - 3U] ^ w[i - 8U] ^ w[i - 14U] ^ w[i - 16U], 1U);
        }

        uint32_t a = h0, b = h1, c = h2, d = h3, e = h4;
        for (uint32_t i = 0U; i < 80U; i++) {
            uint32_t f, k;
            if (i < 20U) {
                f = (b & c) | ((~b) & d);
                k = 0x5A827999U;
            } else if (i < 40U) {
                f = b ^ c ^ d;
                k = 0x6ED9EBA1U;
            } else if (i < 60U) {
                f = (b & c) | (b & d) | (c & d);
                k = 0x8F1BBCDCU;
            } else {
                f = b ^ c ^ d;
                k = 0xCA62C1D6U;
            }
            uint32_t temp = rol32(a, 5U) + f + e + k + w[i];
            e = d;
            d = c;
            c = rol32(b, 30U);
            b = a;
            a = temp;
        }
        h0 += a; h1 += b; h2 += c; h3 += d; h4 += e;
    }

    store_be32(out20 +  0, h0);
    store_be32(out20 +  4, h1);
    store_be32(out20 +  8, h2);
    store_be32(out20 + 12, h3);
    store_be32(out20 + 16, h4);
}

__attribute__((aligned(4)))
static const uint32_t K256[64] = {
    0x428a2f98U, 0x71374491U, 0xb5c0fbcfU, 0xe9b5dba5U, 0x3956c25bU, 0x59f111f1U, 0x923f82a4U, 0xab1c5ed5U,
    0xd807aa98U, 0x12835b01U, 0x243185beU, 0x550c7dc3U, 0x72be5d74U, 0x80deb1feU, 0x9bdc06a7U, 0xc19bf174U,
    0xe49b69c1U, 0xefbe4786U, 0x0fc19dc6U, 0x240ca1ccU, 0x2de92c6fU, 0x4a7484aaU, 0x5cb0a9dcU, 0x76f988daU,
    0x983e5152U, 0xa831c66dU, 0xb00327c8U, 0xbf597fc7U, 0xc6e00bf3U, 0xd5a79147U, 0x06ca6351U, 0x14292967U,
    0x27b70a85U, 0x2e1b2138U, 0x4d2c6dfcU, 0x53380d13U, 0x650a7354U, 0x766a0abbU, 0x81c2c92eU, 0x92722c85U,
    0xa2bfe8a1U, 0xa81a664bU, 0xc24b8b70U, 0xc76c51a3U, 0xd192e819U, 0xd6990624U, 0xf40e3585U, 0x106aa070U,
    0x19a4c116U, 0x1e376c08U, 0x2748774cU, 0x34b0bcb5U, 0x391c0cb3U, 0x4ed8aa4aU, 0x5b9cca4fU, 0x682e6ff3U,
    0x748f82eeU, 0x78a5636fU, 0x84c87814U, 0x8cc70208U, 0x90befffaU, 0xa4506cebU, 0xbef9a3f7U, 0xc67178f2U
};

/* SHA-256 over data in g_crypto.block[0..len-1] (len <= 96 bytes -> always <= 2 blocks) */
static void sha256_compute(uint32_t len, uint8_t out32[32]) {
    uint8_t *buf = g_crypto.block;
    uint32_t total_blocks = (len + 9U <= 64U) ? 1U : 2U;
    uint32_t padded_len = total_blocks * 64U;

    buf[len] = 0x80U;
    for (uint32_t i = len + 1U; i < padded_len - 8U; i++) {
        buf[i] = 0U;
    }
    store_be32(buf + padded_len - 8U, 0U);
    store_be32(buf + padded_len - 4U, len << 3);

    uint32_t h0 = 0x6a09e667U, h1 = 0xbb67ae85U, h2 = 0x3c6ef372U, h3 = 0xa54ff53aU;
    uint32_t h4 = 0x510e527fU, h5 = 0x9b05688cU, h6 = 0x1f83d9abU, h7 = 0x5be0cd19U;
    uint32_t *w = g_crypto.w;

    for (uint32_t blk = 0U; blk < total_blocks; blk++) {
        const uint8_t *p = buf + blk * 64U;
        for (uint32_t i = 0U; i < 16U; i++) {
            w[i] = load_be32(p + i * 4U);
        }
        for (uint32_t i = 16U; i < 64U; i++) {
            uint32_t s0 = ror32(w[i - 15U], 7U) ^ ror32(w[i - 15U], 18U) ^ (w[i - 15U] >> 3);
            uint32_t s1 = ror32(w[i - 2U], 17U) ^ ror32(w[i - 2U], 19U) ^ (w[i - 2U] >> 10);
            w[i] = w[i - 16U] + s0 + w[i - 7U] + s1;
        }

        uint32_t a = h0, b = h1, c = h2, d = h3;
        uint32_t e = h4, f = h5, g = h6, h = h7;
        for (uint32_t i = 0U; i < 64U; i++) {
            uint32_t S1 = ror32(e, 6U) ^ ror32(e, 11U) ^ ror32(e, 25U);
            uint32_t ch = (e & f) ^ ((~e) & g);
            uint32_t temp1 = h + S1 + ch + K256[i] + w[i];
            uint32_t S0 = ror32(a, 2U) ^ ror32(a, 13U) ^ ror32(a, 22U);
            uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
            uint32_t temp2 = S0 + maj;

            h = g; g = f; f = e; e = d + temp1;
            d = c; c = b; b = a; a = temp1 + temp2;
        }
        h0 += a; h1 += b; h2 += c; h3 += d;
        h4 += e; h5 += f; h6 += g; h7 += h;
    }

    store_be32(out32 +  0, h0);
    store_be32(out32 +  4, h1);
    store_be32(out32 +  8, h2);
    store_be32(out32 + 12, h3);
    store_be32(out32 + 16, h4);
    store_be32(out32 + 20, h5);
    store_be32(out32 + 24, h6);
    store_be32(out32 + 28, h7);
}

static uint32_t compute_totp_code(const totp_account_t *acc, uint32_t counter) {
    uint32_t key_len = acc->secret_len;
    if (key_len > 64U) key_len = 64U;
    uint32_t is_sha256 = (acc->algo == TOTP_ALGO_SHA256) ? 1U : 0U;
    uint32_t digest_len = is_sha256 ? 32U : 20U;

    /* 1. Inner hash: H((K ^ ipad) || be64(counter)) */
    for (uint32_t i = 0U; i < 64U; i++) {
        uint8_t kb = (i < key_len) ? acc->secret[i] : 0U;
        g_crypto.block[i] = (uint8_t)(kb ^ 0x36U);
    }
    store_be32(g_crypto.block + 64U, 0U);
    store_be32(g_crypto.block + 68U, counter);

    if (is_sha256) {
        sha256_compute(72U, g_crypto.inner);
    } else {
        sha1_compute(72U, g_crypto.inner);
    }

    /* 2. Outer hash: H((K ^ opad) || inner_digest) */
    for (uint32_t i = 0U; i < 64U; i++) {
        uint8_t kb = (i < key_len) ? acc->secret[i] : 0U;
        g_crypto.block[i] = (uint8_t)(kb ^ 0x5CU);
    }
    for (uint32_t i = 0U; i < digest_len; i++) {
        g_crypto.block[64U + i] = g_crypto.inner[i];
    }

    if (is_sha256) {
        sha256_compute(64U + 32U, g_crypto.outer);
    } else {
        sha1_compute(64U + 20U, g_crypto.outer);
    }

    /* 3. RFC 4226 Dynamic Truncation -> 6 digits */
    uint32_t off = (uint32_t)(g_crypto.outer[digest_len - 1U] & 0x0FU);
    uint32_t bin = (((uint32_t)(g_crypto.outer[off]     & 0x7FU)) << 24) |
                   (((uint32_t) g_crypto.outer[off + 1U])         << 16) |
                   (((uint32_t) g_crypto.outer[off + 2U])         <<  8) |
                    ((uint32_t) g_crypto.outer[off + 3U]);
    return bin % 1000000U;
}

/* ============================================================================
 * Self-Verifying RTC Civil Date -> Unix UTC Timestamp (32-bit unsigned, to 2106)
 * ============================================================================ */

static int32_t days_from_civil(int32_t y, uint32_t m, uint32_t d) {
    if (m <= 2U) y -= 1;
    int32_t era = (y >= 0 ? y : y - 399) / 400;
    uint32_t yoe = (uint32_t)(y - era * 400);
    uint32_t mp = (m > 2U) ? (m - 3U) : (m + 9U);
    uint32_t doy = (153U * mp + 2U) / 5U + d - 1U;
    uint32_t doe = yoe * 365U + yoe / 4U - yoe / 100U + doy;
    return era * 146097 + (int32_t)doe - 719468;
}

static uint32_t weekday_from_days(int32_t z) {
    int32_t w = (z + 4) % 7;
    if (w < 0) w += 7;
    return (uint32_t)w;
}

static int32_t resolve_rtc_year(const totp_cfg_t *cfg, uint32_t mon, uint32_t mday, uint32_t wday) {
    int32_t raw_y = g_rtc.year;
    int32_t cand = 0;

    if (raw_y >= 1970 && raw_y <= 2105) {
        cand = raw_y;
    } else if (raw_y >= 70 && raw_y <= 205) {
        cand = raw_y + 1900;
    } else if (raw_y >= 0 && raw_y <= 69) {
        cand = raw_y + 2000;
    }

    if (cand >= 1970 && cand <= 2105) {
        if (wday > 6U || weekday_from_days(days_from_civil(cand, mon, mday)) == wday) {
            return cand;
        }
    }

    /* Weekday-verified fallback around install year (unique within any 5-year span) */
    int32_t base_y = (int32_t)cfg->fallback_year;
    if (base_y < 2020 || base_y > 2099) base_y = 2026;
    static const int8_t deltas[7] = { 0, 1, -1, 2, 3, 4, -2 };
    for (uint32_t i = 0U; i < 7U; i++) {
        int32_t cy = base_y + (int32_t)deltas[i];
        if (weekday_from_days(days_from_civil(cy, mon, mday)) == wday) {
            return cy;
        }
    }
    return base_y;
}

static uint32_t rtc_to_unix_utc(const totp_cfg_t *cfg) {
    uint32_t sec  = ((uint32_t)g_rtc.sec  <= 59U) ? (uint32_t)g_rtc.sec  : 0U;
    uint32_t min  = ((uint32_t)g_rtc.min  <= 59U) ? (uint32_t)g_rtc.min  : 0U;
    uint32_t hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 0U;
    uint32_t mday = ((uint32_t)g_rtc.mday >= 1U && (uint32_t)g_rtc.mday <= 31U) ? (uint32_t)g_rtc.mday : 1U;
    uint32_t mon  = ((uint32_t)g_rtc.mon  >= 1U && (uint32_t)g_rtc.mon  <= 12U) ? (uint32_t)g_rtc.mon  : 1U;
    uint32_t wday = (uint32_t)g_rtc.wday;

    int32_t y = resolve_rtc_year(cfg, mon, mday, wday);
    int32_t days = days_from_civil(y, mon, mday);
    if (days < 0) days = 0;

    uint32_t local_sec = ((uint32_t)days) * 86400U + hour * 3600U + min * 60U + sec;
    int32_t off = cfg->utc_offset_sec;
    /* T_utc = T_local - utc_offset_sec (e.g. UTC-3 -> off = -10800 -> local + 10800) */
    if (off < 0) {
        return local_sec + (uint32_t)(-off);
    }
    uint32_t pos_off = (uint32_t)off;
    return (local_sec >= pos_off) ? (local_sec - pos_off) : 0U;
}

/* ============================================================================
 * LVGL Style & Widget Helpers
 * ============================================================================ */

static void set_visible(void *obj, uint32_t vis) {
    if (!obj) return;
    if (vis) F(lv_obj_clear_flag)(obj, 1U);
    else     F(lv_obj_add_flag)(obj, 1U);
}

static void init_rect_style(tp_lv_style_t *st, uint32_t rgb565, int32_t radius) {
    F(lv_style_init)(st);
    F(lv_style_set_bg_color)(st, rgb565);
    F(lv_style_set_bg_opa)(st, 255U);
    F(lv_style_set_border_width)(st, 0);
    F(lv_style_set_radius)(st, radius);
    F(lv_style_set_pad_top)(st, 0);
    F(lv_style_set_pad_bottom)(st, 0);
    F(lv_style_set_pad_left)(st, 0);
    F(lv_style_set_pad_right)(st, 0);
}

static void init_styles(void) {
    if (g_styles_ready) return;
    init_rect_style(&g_style_bg,      RGB565_BG,      0);
    init_rect_style(&g_style_emerald, RGB565_EMERALD, 2);
    init_rect_style(&g_style_coral,   RGB565_CORAL,   2);
    init_rect_style(&g_style_dot_on,  RGB565_DOT_ON,  3);
    init_rect_style(&g_style_dot_off, RGB565_DOT_OFF, 3);
    g_styles_ready = 1U;
}

static void deinit_styles(void) {
    if (!g_styles_ready) return;
    F(lv_style_reset)(&g_style_bg);
    F(lv_style_reset)(&g_style_emerald);
    F(lv_style_reset)(&g_style_coral);
    F(lv_style_reset)(&g_style_dot_on);
    F(lv_style_reset)(&g_style_dot_off);
    g_styles_ready = 0U;
}

static void *create_img(void *parent, uint32_t idx, int32_t x, int32_t y) {
    const lv_img_dsc_t *dsc = &get_imgs()->dsc[idx];
    uint32_t hdr = dsc->header;
    int32_t w = (int32_t)((hdr >> 10) & 0x7FFU);
    int32_t h = (int32_t)((hdr >> 21) & 0x7FFU);
    void *obj = F(lv_img_create)(parent);
    if (!obj) return NULL;
    F(lv_img_set_src_cache_flag)(obj, 1U);
    F(lv_img_set_src)(obj, dsc);
    F(lv_obj_set_pos)(obj, x, y);
    F(lv_obj_set_size)(obj, w, h);
    F(lv_img_set_antialias)(obj, 1U);
    return obj;
}

static void *create_rect(void *parent, tp_lv_style_t *st, int32_t x, int32_t y, int32_t w, int32_t h) {
    void *obj = F(lv_obj_create)(parent);
    if (!obj) return NULL;
    F(lv_obj_add_style)(obj, st, 0U);
    F(lv_obj_clear_flag)(obj, 2U); /* Non-clickable so long-press passes through to root */
    F(lv_obj_set_pos)(obj, x, y);
    F(lv_obj_set_size)(obj, w, h);
    F(lv_obj_set_scrollbar_mode)(obj, 0U);
    return obj;
}

static void init_dirty_cache(tp_ctx_t *ctx) {
    ctx->last_clk_min  = -1;
    ctx->last_clk_hour = -1;
    ctx->last_is24h    = -1;
    ctx->last_batt     = -1;
    ctx->last_acc      = -1;
    ctx->have_counter  = 0U;
    ctx->last_warn     = -1;
    ctx->last_rem      = -1;
    ctx->last_bars     = -1;
    for (int i = 0; i < 6; i++) {
        ctx->last_code_digits[i] = -1;
        ctx->last_next_digits[i] = -1;
    }
    ctx->last_rem_digits[0] = -1;
    ctx->last_rem_digits[1] = -1;
}

/* ============================================================================
 * UI Refresh & Dirty-Tracked Rendering
 * ============================================================================ */

static void safe_img_set_src(void *obj, const lv_img_dsc_t *dsc) {
    if (obj && dsc) F(lv_img_set_src)(obj, dsc);
}

static void update_battery_ui(uint32_t pct) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->root_cont) return;
    if (pct > 100U) pct = 100U;
    if ((int32_t)pct == ctx->last_batt) return;
    ctx->last_batt = (int32_t)pct;

    const tp_img_table_t *imgs = get_imgs();
    uint32_t b100 = pct / 100U;
    uint32_t b10  = (pct / 10U) % 10U;
    uint32_t b1   = pct % 10U;

    set_visible(ctx->batt_img[0], b100 != 0U);
    if (b100 != 0U) safe_img_set_src(ctx->batt_img[0], &imgs->dsc[IMG_SM_0 + b100]);
    set_visible(ctx->batt_img[1], pct >= 10U);
    if (pct >= 10U) safe_img_set_src(ctx->batt_img[1], &imgs->dsc[IMG_SM_0 + b10]);
    safe_img_set_src(ctx->batt_img[2], &imgs->dsc[IMG_SM_0 + b1]);

    uint32_t icon_idx = (pct <= 20U) ? IMG_BATT_0 : ((pct <= 60U) ? IMG_BATT_1 : IMG_BATT_2);
    safe_img_set_src(ctx->batt_icon, &imgs->dsc[icon_idx]);
}

static void extract_6_digits(uint32_t code, uint32_t out[6]) {
    uint32_t v = code % 1000000U;
    for (int i = 5; i >= 0; i--) {
        out[i] = v % 10U;
        v /= 10U;
    }
}

static void refresh_ui(void) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->root_cont) return;
    const totp_cfg_t *cfg = get_cfg();
    const tp_img_table_t *imgs = get_imgs();

    F(ADL_GetRtcTime)(&g_rtc);

    /* 1. Top real-time clock HH:MM */
    uint32_t r_hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 0U;
    uint32_t r_min  = ((uint32_t)g_rtc.min  <= 59U) ? (uint32_t)g_rtc.min  : 0U;
    if ((int32_t)r_hour != ctx->last_clk_hour || (int32_t)r_min != ctx->last_clk_min) {
        ctx->last_clk_hour = (int32_t)r_hour;
        ctx->last_clk_min  = (int32_t)r_min;
        const uint8_t *us = F(USER_GetState)();
        uint32_t is24h = (us && us[0x16eU] == 1U) ? 1U : 0U;
        uint32_t dh = is24h ? r_hour : F(USER_24To12Hour)(r_hour);
        if (dh > 23U) dh = 0U;
        safe_img_set_src(ctx->clk_img[0], &imgs->dsc[IMG_SM_0 + (dh / 10U)]);
        safe_img_set_src(ctx->clk_img[1], &imgs->dsc[IMG_SM_0 + (dh % 10U)]);
        safe_img_set_src(ctx->clk_img[2], &imgs->dsc[IMG_SM_0 + (r_min / 10U)]);
        safe_img_set_src(ctx->clk_img[3], &imgs->dsc[IMG_SM_0 + (r_min % 10U)]);
    }

    /* 2. Selected account clamping & banner + dots */
    uint32_t count = cfg->account_count;
    if (count < 1U) count = 1U;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;
    if (g_selected_acc >= count) g_selected_acc = 0U;

    uint32_t acc_changed = ((int32_t)g_selected_acc != ctx->last_acc) ? 1U : 0U;
    if (acc_changed) {
        ctx->last_acc = (int32_t)g_selected_acc;
        ctx->have_counter = 0U;
        safe_img_set_src(ctx->acc_img, &imgs->dsc[IMG_ACC_0 + g_selected_acc]);
        for (uint32_t i = 0U; i < TOTP_MAX_ACCOUNTS; i++) {
            set_visible(ctx->dot_objs[i], (i < count && i == g_selected_acc) ? 1U : 0U);
        }
    }

    /* 3. Compute UTC unix timestamp -> TOTP counter & remaining seconds */
    const totp_account_t *acc = &cfg->accounts[g_selected_acc];
    uint32_t period = (acc->period >= 15U && acc->period <= 120U) ? (uint32_t)acc->period : 30U;
    uint32_t unix_utc = rtc_to_unix_utc(cfg);
    uint32_t counter = unix_utc / period;
    uint32_t elapsed_in_win = unix_utc - counter * period;
    uint32_t rem = period - elapsed_in_win; /* 1..period */
    int32_t warn = (rem <= 5U) ? 1 : 0;

    if (!ctx->have_counter || counter != ctx->last_counter) {
        ctx->have_counter = 1U;
        ctx->last_counter = counter;
        ctx->cur_code  = compute_totp_code(acc, counter);
        ctx->next_code = compute_totp_code(acc, counter + 1U);

        uint32_t nd[6];
        extract_6_digits(ctx->next_code, nd);
        for (int i = 0; i < 6; i++) {
            if ((int32_t)nd[i] != ctx->last_next_digits[i]) {
                ctx->last_next_digits[i] = (int32_t)nd[i];
                safe_img_set_src(ctx->next_img[i], &imgs->dsc[IMG_SM_0 + nd[i]]);
            }
        }
        /* Force repaint of big digits if counter rolled */
        for (int i = 0; i < 6; i++) ctx->last_code_digits[i] = -1;
    }

    /* 4. Paint big 6-digit code (switches between cyan/white and coral-red at <=5s) */
    uint32_t cd[6];
    extract_6_digits(ctx->cur_code, cd);
    uint32_t base_img = warn ? IMG_WARN_0 : IMG_BIG_0;
    for (int i = 0; i < 6; i++) {
        int32_t key = (int32_t)(cd[i] + (warn ? 10U : 0U));
        if (key != ctx->last_code_digits[i]) {
            ctx->last_code_digits[i] = key;
            safe_img_set_src(ctx->code_img[i], &imgs->dsc[base_img + cd[i]]);
        }
    }

    /* 5. Remaining seconds (2 digits) + 12-segment countdown bar */
    if ((int32_t)rem != ctx->last_rem || warn != ctx->last_warn) {
        ctx->last_rem = (int32_t)rem;
        uint32_t r10 = rem / 10U;
        uint32_t r1  = rem % 10U;
        if ((int32_t)r10 != ctx->last_rem_digits[0]) {
            ctx->last_rem_digits[0] = (int32_t)r10;
            safe_img_set_src(ctx->rem_img[0], &imgs->dsc[IMG_SM_0 + r10]);
        }
        if ((int32_t)r1 != ctx->last_rem_digits[1]) {
            ctx->last_rem_digits[1] = (int32_t)r1;
            safe_img_set_src(ctx->rem_img[1], &imgs->dsc[IMG_SM_0 + r1]);
        }

        int32_t lit = (int32_t)((rem * 12U + period - 1U) / period);
        if (lit < 1) lit = 1;
        if (lit > 12) lit = 12;
        if (lit != ctx->last_bars || warn != ctx->last_warn) {
            ctx->last_bars = lit;
            ctx->last_warn = warn;
            for (int i = 0; i < 12; i++) {
                uint32_t on = (i < lit) ? 1U : 0U;
                set_visible(ctx->bars_ok[i],   (!warn && on) ? 1U : 0U);
                set_visible(ctx->bars_warn[i], ( warn && on) ? 1U : 0U);
            }
        }
    }
}

/* ============================================================================
 * LVGL Timer & Tactile Button Callbacks
 * ============================================================================ */

static void on_timer_cb(void *timer) {
    (void)timer;
    refresh_ui();
}

static void on_btn_press(void *evt) {
    (void)evt;
    g_suppress_click = 0U;
}

static void on_root_long_press(void *evt) {
    if (!evt) return;
    uint32_t code = F(lv_event_get_code)(evt);
    if (code == 5U) { /* LV_EVENT_LONG_PRESSED -> open watchface carousel */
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

static void on_prev_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    uint32_t count = get_cfg()->account_count;
    if (count <= 1U) return;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;
    g_selected_acc = (g_selected_acc == 0U) ? (count - 1U) : (g_selected_acc - 1U);
    refresh_ui();
}

static void on_next_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    uint32_t count = get_cfg()->account_count;
    if (count <= 1U) return;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;
    g_selected_acc = (g_selected_acc + 1U) % count;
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
        g_ctx = (tp_ctx_t *)F(AMS_Malloc)((uint32_t)sizeof(tp_ctx_t));
    }
    if (g_ctx) {
        F(memset)(g_ctx, 0, (uint32_t)sizeof(tp_ctx_t));
        init_dirty_cache(g_ctx);
    }
    init_styles();
}

static void *app_on_create(ams_app_t *app) {
    if (!app) return NULL;
    if (!g_ctx) app_on_prepare(app);
    tp_ctx_t *ctx = g_ctx;
    if (!ctx) return app->root;

    if (!app->root) {
        app->root = F(lv_obj_create)(NULL);
    }
    if (ctx->timer) {
        F(lv_timer_del)(ctx->timer);
        ctx->timer = NULL;
    }
    F(GUI_ObjClean)(app->root);
    F(memset)(ctx, 0, (uint32_t)sizeof(tp_ctx_t));
    init_dirty_cache(ctx);

    const totp_cfg_t *cfg = get_cfg();
    uint32_t count = cfg->account_count;
    if (count < 1U) count = 1U;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;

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

    /* Account banner (156x44 at x=8, y=42) - tapping also advances account */
    ctx->acc_img = create_img(root, IMG_ACC_0, 8, 42);
    wire_tactile_button(ctx->acc_img, on_next_click);

    /* Centered account indicator dots (y=93) - only allocate for active accounts */
    int32_t dots_w = (int32_t)(count * 12U - 6U);
    int32_t dot_x0 = (172 - dots_w) / 2;
    for (uint32_t i = 0U; i < count; i++) {
        int32_t dx = dot_x0 + (int32_t)(i * 12U);
        create_rect(root, &g_style_dot_off, dx, 93, 6, 6);
        ctx->dot_objs[i] = create_rect(root, &g_style_dot_on, dx, 93, 6, 6);
        set_visible(ctx->dot_objs[i], 0U);
    }

    /* Giant 6-digit TOTP code (24x54 at y=120: XXX XXX) */
    static const int16_t code_xs[6] = { 8, 34, 60, 88, 114, 140 };
    for (int i = 0; i < 6; i++) {
        ctx->code_img[i] = create_img(root, IMG_BIG_0, code_xs[i], 120);
    }

    /* 12-segment countdown bar (x=10..126, y=199, 7x10 pitch 10) */
    for (int i = 0; i < 12; i++) {
        int32_t bx = 10 + i * 10;
        ctx->bars_ok[i]   = create_rect(root, &g_style_emerald, bx, 199, 7, 10);
        ctx->bars_warn[i] = create_rect(root, &g_style_coral,   bx, 199, 7, 10);
        set_visible(ctx->bars_ok[i], 0U);
        set_visible(ctx->bars_warn[i], 0U);
    }

    /* Remaining seconds digits (x=134, 145, y=197; 's' baked in bg at x=156) */
    ctx->rem_img[0] = create_img(root, IMG_SM_0, 134, 197);
    ctx->rem_img[1] = create_img(root, IMG_SM_0, 145, 197);

    /* Next-window code preview ("PROX" baked in bg at x=12, y=226) */
    static const int16_t next_xs[6] = { 62, 73, 84, 102, 113, 124 };
    for (int i = 0; i < 6; i++) {
        ctx->next_img[i] = create_img(root, IMG_SM_0, next_xs[i], 223);
    }

    /* 2 Tactile Navigation Buttons (y=254) */
    ctx->btn_prev = create_img(root, IMG_BTN_PREV, 12, 254);
    ctx->btn_next = create_img(root, IMG_BTN_NEXT, 90, 254);
    wire_tactile_button(ctx->btn_prev, on_prev_click);
    wire_tactile_button(ctx->btn_next, on_next_click);

    refresh_ui();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery_ui((uint32_t)us[0x3eU]);

    return app->root;
}

static void app_on_start(ams_app_t *app) {
    (void)app;
    tp_ctx_t *ctx = g_ctx;
    if (!ctx) return;

    refresh_ui();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery_ui((uint32_t)us[0x3eU]);

    if (!ctx->timer) {
        ctx->timer = F(lv_timer_create)(on_timer_cb, 1000U, NULL);
    }
}

static void app_on_stop(ams_app_t *app) {
    (void)app;
    tp_ctx_t *ctx = g_ctx;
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
    g_selected_acc = 0U;
    const totp_cfg_t *cfg = get_cfg();
    const tp_img_table_t *imgs = get_imgs();
    F(UX_DialWfGetName)(cfg->ams_name);
    F(UX_DialWfGetTitle)(cfg->title);
    F(UX_DialWfGetThumbnail)(&imgs->dsc[IMG_PREVIEW]);
    return F(AMS_AppRegister)(&g_app_info);
}

__attribute__((visibility("default"), used))
int dlmodule_cleanup(void) {
    return F(AMS_AppUninstall)(&g_app_info);
}
