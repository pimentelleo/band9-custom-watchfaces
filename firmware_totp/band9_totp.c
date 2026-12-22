/*
 * Band 9 Active Native ARMv8-M Offline 2FA Authenticator (RFC 6238 TOTP) v2.18.3
 * Target: Xiaomi Smart Band 9 Active (N69 / Actions ATS3085E, Cortex-M33 Thumb-2)
 * License: GPL-3.0
 *
 * Uses ONLY the 42 hardware-verified Band 9 Active RTOS/AMS/LVGL symbols:
 *   - Single-screen lazy LVGL allocation (only 1 screen lives in RAM at a time!):
 *       * MODE_COVER  (VAULT LOCKED): ~11 widgets, 4 callbacks, 0 timers -> carousel "dial" safe!
 *       * MODE_KEYPAD (Full-screen 3x4 54x69 keys): 0 full-screen bitmaps, SCROLLABLE/SCROLL_CHAIN
 *         cleared, instant LV_EVENT_PRESSED digit entry, opaque 4px press indicator (0 alpha-blend),
 *         1s last-digit echo, DEL on empty returns to VAULT LOCKED cover!
 *       * MODE_TOTP   (Stacked 2x CRT Verde P1): ~51 widgets (lighter than Pomodoro), normal swipes
 *         & long-press to carousel, manual [LCK] header button.
 *   - Deferred 1-shot timer (20ms) handles GUI_ObjClean screen transitions safely outside LVGL input
 *     callbacks (zero use-after-free).
 *   - Optional PIN Vault Protection (4..8 digits):
 *       * PBKDF2-HMAC-SHA256 (2048 iters, RFC 2898 ipad/opad midstate cache) + HMAC-SHA256 CTR
 *         + Encrypt-then-MAC; PIN never stored on band; volatile RAM wipe on lock/stop/destroy.
 *       * Configurable RTC auto-lock timeout (0s = lock on screen sleep, or 30s..600s).
 *   - Pure C RFC 6238 TOTP with HMAC-SHA1 (algo=0) and HMAC-SHA256 (algo=1).
 *   - Strict alignment (-mno-unaligned-access), static .bss crypto scratch, 0 PLT, 0 JUMP_SLOT.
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
    uint32_t words[8];     /* Extra margin for border + bg + radius + pad LVGL style props */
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
extern const void    *APP_GetFont(uint32_t font_id);

extern void          *lv_obj_create(void *parent);
extern void           GUI_ObjClean(void *obj);
extern void           lv_obj_set_pos(void *obj, int32_t x, int32_t y);
extern void           lv_obj_set_size(void *obj, int32_t w, int32_t h);
extern void           lv_obj_set_width(void *obj, int32_t w);
extern void           lv_obj_align(void *obj, uint32_t align, int32_t x_ofs, int32_t y_ofs);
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
extern void          *lv_label_create(void *parent);
extern void           lv_label_set_text_fmt(void *label, const char *fmt, ...);
extern void           lv_obj_set_style_text_color(void *obj, uint32_t rgb565, uint32_t selector);
extern void           lv_obj_set_style_text_font(void *obj, const void *font, uint32_t selector);
extern void           lv_obj_set_style_text_align(void *obj, uint32_t align, uint32_t selector);
extern void           lv_style_init(void *style);
extern void           lv_style_reset(void *style);
extern void           lv_style_set_bg_color(void *style, uint32_t rgb565);
extern void           lv_style_set_bg_opa(void *style, uint32_t opa);
extern void           lv_style_set_border_color(void *style, uint32_t rgb565);
extern void           lv_style_set_border_opa(void *style, uint32_t opa);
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
 * 58 Hybrid CRT Micro-Sprites (ZERO fullscreen bitmaps, ZERO full-key bitmaps!)
 * ============================================================================ */

extern const uint8_t tp_preview_map[];
extern const uint8_t tp_big_0_map[],  tp_big_1_map[],  tp_big_2_map[],  tp_big_3_map[],  tp_big_4_map[];
extern const uint8_t tp_big_5_map[],  tp_big_6_map[],  tp_big_7_map[],  tp_big_8_map[],  tp_big_9_map[];
extern const uint8_t tp_warn_0_map[], tp_warn_1_map[], tp_warn_2_map[], tp_warn_3_map[], tp_warn_4_map[];
extern const uint8_t tp_warn_5_map[], tp_warn_6_map[], tp_warn_7_map[], tp_warn_8_map[], tp_warn_9_map[];
extern const uint8_t tp_sm_0_map[],   tp_sm_1_map[],   tp_sm_2_map[],   tp_sm_3_map[],   tp_sm_4_map[];
extern const uint8_t tp_sm_5_map[],   tp_sm_6_map[],   tp_sm_7_map[],   tp_sm_8_map[],   tp_sm_9_map[];
extern const uint8_t tp_batt_0_map[], tp_batt_1_map[], tp_batt_2_map[];
extern const uint8_t tp_padlock_map[];
extern const uint8_t tp_cover_lbl_map[];
extern const uint8_t tp_unlock_lbl_map[];
extern const uint8_t tp_kdig_0_map[], tp_kdig_1_map[], tp_kdig_2_map[], tp_kdig_3_map[], tp_kdig_4_map[];
extern const uint8_t tp_kdig_5_map[], tp_kdig_6_map[], tp_kdig_7_map[], tp_kdig_8_map[], tp_kdig_9_map[];
extern const uint8_t tp_kdel_lbl_map[];
extern const uint8_t tp_kok_lbl_map[];
extern const uint8_t tp_pin_msg_prompt_map[];
extern const uint8_t tp_pin_msg_err_map[];
extern const uint8_t tp_pin_msg_wait_map[];
extern const uint8_t tp_lck_lbl_map[];
extern const uint8_t tp_totp_tag_map[];
extern const uint8_t tp_next_lbl_map[];
extern const uint8_t tp_nav_prev_map[];
extern const uint8_t tp_nav_next_map[];
extern const uint8_t tp_s_lbl_map[];

enum {
    IMG_PREVIEW        = 0,   /* 124x222 carousel thumbnail */
    IMG_BIG_0          = 1,   /* 1..10  (36x52) CRT green stacked phosphor digits */
    IMG_WARN_0         = 11,  /* 11..20 (36x52) CRT crimson <=5s stacked digits */
    IMG_SM_0           = 21,  /* 21..30 (9x13)  small CRT clock/batt/rem/next/echo digits */
    IMG_BATT_0         = 31,  /* 31..33 (22x12) CRT battery icons (low/mid/hi) */
    IMG_PADLOCK        = 34,  /* 48x58  geometric CRT padlock icon */
    IMG_COVER_LBL      = 35,  /* 136x48 VAULT LOCKED + *** *** CRT block */
    IMG_UNLOCK_LBL     = 36,  /* 132x22 [ DESBLOQUEAR ] CRT label */
    IMG_KDIG_0         = 37,  /* 37..46 (20x28) crisp CRT keypad digit glyphs 0..9 */
    IMG_KDEL_LBL       = 47,  /* 38x14  CRT DEL glyph */
    IMG_KOK_LBL        = 48,  /* 28x14  CRT OK glyph */
    IMG_PIN_MSG_PROMPT = 49,  /* 156x16 > DIGITE PIN (4-8) */
    IMG_PIN_MSG_ERR    = 50,  /* 156x16 ERR: PIN INVALIDO */
    IMG_PIN_MSG_WAIT   = 51,  /* 104x16 AGUARDE: */
    IMG_LCK_LBL        = 52,  /* 34x12  [LCK] */
    IMG_TOTP_TAG       = 53,  /* 56x10  TOTP 2X */
    IMG_NEXT_LBL       = 54,  /* 46x14  NEXT> */
    IMG_NAV_PREV       = 55,  /* 44x16  [ < ] */
    IMG_NAV_NEXT       = 56,  /* 44x16  [ > ] */
    IMG_S_LBL          = 57,  /* 7x10   's' suffix */
    IMG_COUNT          = 58
};

#define LV_IMG_HDR(w, h)  (25U | ((uint32_t)(w) << 10) | ((uint32_t)(h) << 21))

typedef struct {
    uint32_t     magic;       /* "IDT9" = 0x39544449 */
    uint32_t     count;       /* 58 */
    lv_img_dsc_t dsc[IMG_COUNT];
} tp_img_table_t;

__attribute__((aligned(4), used, visibility("hidden")))
const tp_img_table_t g_imgs = {
    .magic = 0x39544449U,
    .count = IMG_COUNT,
    .dsc = {
        { LV_IMG_HDR(124, 222), 0U, tp_preview_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_0_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_1_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_2_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_3_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_4_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_5_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_6_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_7_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_8_map },
        { LV_IMG_HDR(36,   52), 0U, tp_big_9_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_0_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_1_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_2_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_3_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_4_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_5_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_6_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_7_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_8_map },
        { LV_IMG_HDR(36,   52), 0U, tp_warn_9_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_0_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_1_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_2_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_3_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_4_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_5_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_6_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_7_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_8_map },
        { LV_IMG_HDR(9,    13), 0U, tp_sm_9_map },
        { LV_IMG_HDR(22,   12), 0U, tp_batt_0_map },
        { LV_IMG_HDR(22,   12), 0U, tp_batt_1_map },
        { LV_IMG_HDR(22,   12), 0U, tp_batt_2_map },
        { LV_IMG_HDR(48,   58), 0U, tp_padlock_map },
        { LV_IMG_HDR(136,  48), 0U, tp_cover_lbl_map },
        { LV_IMG_HDR(132,  22), 0U, tp_unlock_lbl_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_0_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_1_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_2_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_3_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_4_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_5_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_6_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_7_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_8_map },
        { LV_IMG_HDR(20,   28), 0U, tp_kdig_9_map },
        { LV_IMG_HDR(38,   14), 0U, tp_kdel_lbl_map },
        { LV_IMG_HDR(28,   14), 0U, tp_kok_lbl_map },
        { LV_IMG_HDR(156,  16), 0U, tp_pin_msg_prompt_map },
        { LV_IMG_HDR(156,  16), 0U, tp_pin_msg_err_map },
        { LV_IMG_HDR(104,  16), 0U, tp_pin_msg_wait_map },
        { LV_IMG_HDR(34,   12), 0U, tp_lck_lbl_map },
        { LV_IMG_HDR(56,   10), 0U, tp_totp_tag_map },
        { LV_IMG_HDR(46,   14), 0U, tp_next_lbl_map },
        { LV_IMG_HDR(44,   16), 0U, tp_nav_prev_map },
        { LV_IMG_HDR(44,   16), 0U, tp_nav_next_map },
        { LV_IMG_HDR(7,    10), 0U, tp_s_lbl_map },
    }
};

static inline const tp_img_table_t *get_imgs(void) {
    const tp_img_table_t *p = &g_imgs;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Patchable Config Block "WFT9" v3 (808 bytes = 0x328, strictly 4-byte aligned)
 * Account labels live INSIDE totp_account_t so even service names are encrypted!
 * ============================================================================ */

#define TOTP_MAX_ACCOUNTS      8U
#define TOTP_ALGO_SHA1         0U
#define TOTP_ALGO_SHA256       1U
#define TOTP_FLAG_PIN_LOCKED   1U
#define TOTP_PIN_MIN_LEN       4U
#define TOTP_PIN_MAX_LEN       8U
#define TOTP_LABEL_MAX         20U
#define TOTP_PAYLOAD_BYTES     (TOTP_MAX_ACCOUNTS * 88U) /* 704B = 22 * 32B */

typedef struct {
    uint8_t  secret[64]; /* +0x00: raw secret bytes (or encrypted when FLAG_PIN_LOCKED) */
    uint8_t  secret_len; /* +0x40: 1..64 */
    uint8_t  algo;       /* +0x41: 0=SHA1, 1=SHA256 */
    uint8_t  period;     /* +0x42: 30 or 60 */
    uint8_t  digits;     /* +0x43: 6 */
    char     label[20];  /* +0x44..0x57: ASCII display title (encrypted too when PIN locked!) */
} totp_account_t;        /* 88 bytes */

typedef struct {
    uint32_t       magic;                        /* +0x00: "WFT9" = 0x39544657 */
    uint32_t       version;                      /* +0x04: 3 */
    char           ams_name[16];                 /* +0x08: "dial_78\0" */
    char           title[32];                    /* +0x18: "2FA Auth\0" */
    int32_t        utc_offset_sec;               /* +0x38: e.g. -10800 for UTC-3 */
    uint16_t       fallback_year;                /* +0x3C: e.g. 2026 */
    uint8_t        account_count;                /* +0x3E: 1..8 */
    uint8_t        flags;                        /* +0x3F: bit0 = TOTP_FLAG_PIN_LOCKED */
    uint16_t       auto_lock_sec;                /* +0x40: 0 = lock on screen sleep; else seconds */
    uint16_t       kdf_iterations;               /* +0x42: PBKDF2-HMAC-SHA256 iterations (default 2048) */
    uint8_t        reserved[4];                  /* +0x44: 0 */
    uint8_t        salt[16];                     /* +0x48: random salt */
    uint8_t        auth_tag[16];                 /* +0x58: Encrypt-then-MAC HMAC-SHA256[0..15] */
    totp_account_t accounts[TOTP_MAX_ACCOUNTS];  /* +0x68..0x327: 704 bytes (plain or encrypted) */
} totp_cfg_t;

__attribute__((aligned(4), used, visibility("hidden")))
const totp_cfg_t g_cfg = {
    .magic          = 0x39544657U,
    .version        = 3U,
    .ams_name       = "dial_78",
    .title          = "2FA Auth",
    .utc_offset_sec = -10800,
    .fallback_year  = 2026U,
    .account_count  = 1U,
    .flags          = 0U,
    .auto_lock_sec  = 60U,
    .kdf_iterations = 2048U,
    .reserved       = { 0U, 0U, 0U, 0U },
    .salt           = { 0U },
    .auth_tag       = { 0U },
    .accounts = {
        {
            .secret = {
                '1','2','3','4','5','6','7','8','9','0',
                '1','2','3','4','5','6','7','8','9','0'
            },
            .secret_len = 20U,
            .algo       = TOTP_ALGO_SHA1,
            .period     = 30U,
            .digits     = 6U,
            .label      = "DEMO 2FA",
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

enum {
    SCREEN_NONE   = 0U,
    SCREEN_COVER  = 1U,
    SCREEN_KEYPAD = 2U,
    SCREEN_TOTP   = 3U
};

typedef struct {
    uint32_t h[8];
    uint8_t  buf[64];
    uint32_t buf_len;
    uint32_t total_len;
} sha256_ctx_t;

typedef struct {
    uint32_t     w[80];
    uint8_t      block[128];
    uint8_t      inner[32];
    uint8_t      outer[32];
    sha256_ctx_t sctx;
    uint8_t      key_pad[64];
    uint8_t      master_key[32];
    uint8_t      enc_key[32];
    uint8_t      mac_key[32];
    uint8_t      u_buf[32];
    uint8_t      t_buf[32];
    uint8_t      ks_buf[32];
    uint8_t      tmp_in[24];
    uint32_t     ipad_h[8];
    uint32_t     opad_h[8];
    uint8_t      pbkdf_blk[64];
} tp_crypto_scratch_t;

typedef struct {
    uint32_t built_screen;     /* SCREEN_COVER / SCREEN_KEYPAD / SCREEN_TOTP */
    void *stage;               /* Permanent clickable child of app->root (ONLY this is cleaned at runtime!) */
    void *screen_root;         /* Fresh clickable per-screen container inside stage (zero stale flags/events!) */

    /* Header CRT widgets (pixel-perfect small CRT digits + battery icon) */
    void *clk_img[4];
    void *batt_img[3];
    void *batt_icon;

    /* SCREEN_COVER widgets */
    void *btn_unlock;

    /* SCREEN_TOTP widgets (100% CRT micro-sprites + single encrypted lv_label for account name) */
    void *btn_lock;
    void *acc_btn;
    void *acc_lbl;
    void *code_img[6];
    void *next_img[6];
    void *rem_img[2];
    void *bars_ok[12];
    void *bars_warn[12];
    void *btn_prev;
    void *btn_next;

    /* SCREEN_KEYPAD widgets (native bordered keys + CRT micro-glyphs, ZERO fullscreen bitmaps!) */
    void *pin_slots_off[TOTP_PIN_MAX_LEN];
    void *pin_dots[TOTP_PIN_MAX_LEN];
    void *pin_echo_img;
    void *pin_msg_img;
    void *cd_img[2];
    void *cd_s_img;
    void *key_bar;             /* 100% opaque 54x4 solid green bar (zero CPU alpha-blend!) */

    void *timer;               /* Single persistent timer: created ONLY in on_start, deleted ONLY in on_stop/on_destroy */

    int32_t  last_rtc_sec;
    int32_t  last_clk_min;
    int32_t  last_clk_hour;
    int32_t  last_batt;
    int32_t  last_batt_lvl;
    int32_t  last_acc;
    uint32_t last_counter;
    uint32_t have_counter;
    int32_t  last_warn;
    int32_t  last_rem;
    int32_t  last_bars;
    uint32_t cur_code;
    uint32_t next_code;
    int32_t  last_code_digits[6];
    int32_t  last_pin_msg;
    int32_t  last_cd_sec;
    int32_t  last_echo_ch;
} tp_ctx_t;

static rtc_time_t          g_rtc;
static tp_crypto_scratch_t g_crypto;
static totp_account_t      g_dec_accounts[TOTP_MAX_ACCOUNTS];
static uint32_t            g_unlocked = 0U;
static uint32_t            g_keypad_open = 0U;
static uint32_t            g_keypad_deadline_utc = 0U;
static uint32_t            g_pending_rebuild = 0U;
static uint32_t            g_unlock_start_utc = 0U;
static uint32_t            g_unlock_deadline_utc = 0U;
static uint32_t            g_selected_acc = 0U;
static uint8_t             g_pin_buf[TOTP_PIN_MAX_LEN];
static uint32_t            g_pin_len = 0U;
static uint32_t            g_pin_reveal_active = 0U;
static uint32_t            g_pin_reveal_deadline_utc = 0U;
static uint32_t            g_pin_err_flag = 0U;
static uint32_t            g_fail_count = 0U;
static uint32_t            g_cooldown_until_utc = 0U;
static tp_ctx_t           *g_ctx = NULL;
static tp_lv_style_t       g_style_bg;
static tp_lv_style_t       g_style_strip;
static tp_lv_style_t       g_style_panel;
static tp_lv_style_t       g_style_panel_hi;
static tp_lv_style_t       g_style_key;
static tp_lv_style_t       g_style_key_del;
static tp_lv_style_t       g_style_key_ok;
static tp_lv_style_t       g_style_crt_green;
static tp_lv_style_t       g_style_crt_red;
static tp_lv_style_t       g_style_pin_off;
static tp_lv_style_t       g_style_pin_on;
static uint32_t            g_styles_ready = 0U;
static uint32_t            g_suppress_click = 0U;
static uint32_t            g_last_press_key = 0U;

/* RGB565 palette matching Terminal Hacker CRT Verde P1 */
#define RGB565_BG         0x0040U /* #030A05 */
#define RGB565_STRIP      0x0081U /* #041008 */
#define RGB565_PANEL      0x00A1U /* #06160C */
#define RGB565_KEY_OK_BG  0x0922U /* #092414 */
#define RGB565_KEY_DEL_BG 0x1821U /* #19070B */
#define RGB565_BORDER     0x1306U /* #166135 */
#define RGB565_BORDER_HI  0x2D4BU /* #28A85C */
#define RGB565_BORDER_DEL 0x68E5U /* #6E1D2F */
#define RGB565_CRT_GREEN  0x3FF1U /* #39FF88 */
#define RGB565_CRT_CORE   0xDFFDU /* #D8FFE8 */
#define RGB565_CRT_DIM    0x1BC8U /* #1D7A45 */
#define RGB565_CRT_RED    0xFA2CU /* #FF4766 */
#define RGB565_CRT_PINK   0xFF1CU /* #FFE0E6 */
#define RGB565_PIN_OFF    0x0923U /* #0E2618 */

/* LVGL 8 text alignment & align enums */
#define LV_TEXT_ALIGN_LEFT   1U
#define LV_TEXT_ALIGN_CENTER 2U
#define LV_TEXT_ALIGN_RIGHT  3U
#define LV_ALIGN_CENTER      9U

/* Hardware-verified APP_GetFont IDs (0 = full ASCII ~16px; 9 = bold numerals ~28px) */
#define TP_FONT_ASCII        0U
#define TP_FONT_KEYPAD_NUM   9U

/* LVGL 8 object flag bitmasks */
#define LV_FLAG_HIDDEN           1U
#define LV_FLAG_CLICKABLE        2U
#define LV_FLAG_SCROLLABLE      16U
#define LV_FLAG_SCROLL_CHAIN   768U /* SCROLL_CHAIN_HOR (256) | SCROLL_CHAIN_VER (512) */

/* Force GOT-indirect calls (R_ARM_GLOB_DAT, zero PLT/R_ARM_JUMP_SLOT) */
#define F(fn) ({ __typeof__(&(fn)) _f = &(fn); __asm__("" : "+r"(_f)); _f; })

static void secure_zero(volatile uint8_t *p, uint32_t n) {
    while (n--) {
        *p++ = 0U;
    }
}

/* ============================================================================
 * Pure-C Cryptographic Primitives:
 *   SHA-1, Streaming SHA-256, HMAC-SHA256, PBKDF2-HMAC-SHA256,
 *   Encrypt-then-MAC Vault Decryption & RFC 6238 TOTP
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
            e = d; d = c; c = rol32(b, 30U); b = a; a = temp;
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

static void sha256_compress(sha256_ctx_t *ctx, const uint8_t p[64]) {
    uint32_t *w = g_crypto.w;
    for (uint32_t i = 0U; i < 16U; i++) {
        w[i] = load_be32(p + i * 4U);
    }
    for (uint32_t i = 16U; i < 64U; i++) {
        uint32_t s0 = ror32(w[i - 15U], 7U) ^ ror32(w[i - 15U], 18U) ^ (w[i - 15U] >> 3);
        uint32_t s1 = ror32(w[i - 2U], 17U) ^ ror32(w[i - 2U], 19U) ^ (w[i - 2U] >> 10);
        w[i] = w[i - 16U] + s0 + w[i - 7U] + s1;
    }

    uint32_t a = ctx->h[0], b = ctx->h[1], c = ctx->h[2], d = ctx->h[3];
    uint32_t e = ctx->h[4], f = ctx->h[5], g = ctx->h[6], h = ctx->h[7];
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
    ctx->h[0] += a; ctx->h[1] += b; ctx->h[2] += c; ctx->h[3] += d;
    ctx->h[4] += e; ctx->h[5] += f; ctx->h[6] += g; ctx->h[7] += h;
}

static void sha256_init(sha256_ctx_t *ctx) {
    ctx->h[0] = 0x6a09e667U; ctx->h[1] = 0xbb67ae85U;
    ctx->h[2] = 0x3c6ef372U; ctx->h[3] = 0xa54ff53aU;
    ctx->h[4] = 0x510e527fU; ctx->h[5] = 0x9b05688cU;
    ctx->h[6] = 0x1f83d9abU; ctx->h[7] = 0x5be0cd19U;
    ctx->buf_len = 0U;
    ctx->total_len = 0U;
}

static void sha256_update(sha256_ctx_t *ctx, const uint8_t *data, uint32_t len) {
    ctx->total_len += len;
    uint32_t off = 0U;
    if (ctx->buf_len > 0U) {
        while (off < len && ctx->buf_len < 64U) {
            ctx->buf[ctx->buf_len++] = data[off++];
        }
        if (ctx->buf_len == 64U) {
            sha256_compress(ctx, ctx->buf);
            ctx->buf_len = 0U;
        }
    }
    while (off + 64U <= len) {
        sha256_compress(ctx, data + off);
        off += 64U;
    }
    while (off < len) {
        ctx->buf[ctx->buf_len++] = data[off++];
    }
}

static void sha256_final(sha256_ctx_t *ctx, uint8_t out32[32]) {
    uint32_t bit_len = ctx->total_len << 3;
    ctx->buf[ctx->buf_len++] = 0x80U;
    if (ctx->buf_len > 56U) {
        while (ctx->buf_len < 64U) ctx->buf[ctx->buf_len++] = 0U;
        sha256_compress(ctx, ctx->buf);
        ctx->buf_len = 0U;
    }
    while (ctx->buf_len < 56U) ctx->buf[ctx->buf_len++] = 0U;
    store_be32(ctx->buf + 56U, 0U);
    store_be32(ctx->buf + 60U, bit_len);
    sha256_compress(ctx, ctx->buf);
    for (uint32_t i = 0U; i < 8U; i++) {
        store_be32(out32 + i * 4U, ctx->h[i]);
    }
}

static void hmac_sha256_2(
    const uint8_t *key, uint32_t key_len,
    const uint8_t *m1, uint32_t l1,
    const uint8_t *m2, uint32_t l2,
    uint8_t out32[32]
) {
    if (key_len > 64U) key_len = 64U;
    for (uint32_t i = 0U; i < 64U; i++) {
        uint8_t kb = (i < key_len) ? key[i] : 0U;
        g_crypto.key_pad[i] = (uint8_t)(kb ^ 0x36U);
    }
    sha256_init(&g_crypto.sctx);
    sha256_update(&g_crypto.sctx, g_crypto.key_pad, 64U);
    if (l1 > 0U) sha256_update(&g_crypto.sctx, m1, l1);
    if (l2 > 0U) sha256_update(&g_crypto.sctx, m2, l2);
    sha256_final(&g_crypto.sctx, g_crypto.inner);

    for (uint32_t i = 0U; i < 64U; i++) {
        uint8_t kb = (i < key_len) ? key[i] : 0U;
        g_crypto.key_pad[i] = (uint8_t)(kb ^ 0x5CU);
    }
    sha256_init(&g_crypto.sctx);
    sha256_update(&g_crypto.sctx, g_crypto.key_pad, 64U);
    sha256_update(&g_crypto.sctx, g_crypto.inner, 32U);
    sha256_final(&g_crypto.sctx, out32);
}

static void pbkdf2_hmac_sha256_32(
    const uint8_t *pwd, uint32_t pwd_len,
    const uint8_t salt[16], uint32_t iters,
    uint8_t out32[32]
) {
    if (iters < 1U) iters = 1U;
    if (iters > 16384U) iters = 16384U;
    if (pwd_len > 64U) pwd_len = 64U;

    uint32_t *ipad_h = g_crypto.ipad_h;
    uint32_t *opad_h = g_crypto.opad_h;
    uint8_t  *blk    = g_crypto.pbkdf_blk;

    for (uint32_t i = 0U; i < 64U; i++) {
        uint8_t kb = (i < pwd_len) ? pwd[i] : 0U;
        g_crypto.key_pad[i] = (uint8_t)(kb ^ 0x36U);
    }
    sha256_init(&g_crypto.sctx);
    sha256_compress(&g_crypto.sctx, g_crypto.key_pad);
    for (uint32_t i = 0U; i < 8U; i++) ipad_h[i] = g_crypto.sctx.h[i];

    for (uint32_t i = 0U; i < 64U; i++) {
        uint8_t kb = (i < pwd_len) ? pwd[i] : 0U;
        g_crypto.key_pad[i] = (uint8_t)(kb ^ 0x5CU);
    }
    sha256_init(&g_crypto.sctx);
    sha256_compress(&g_crypto.sctx, g_crypto.key_pad);
    for (uint32_t i = 0U; i < 8U; i++) opad_h[i] = g_crypto.sctx.h[i];

    for (uint32_t i = 0U; i < 16U; i++) g_crypto.tmp_in[i] = salt[i];
    store_be32(g_crypto.tmp_in + 16U, 1U);
    hmac_sha256_2(pwd, pwd_len, g_crypto.tmp_in, 20U, NULL, 0U, g_crypto.u_buf);
    for (uint32_t i = 0U; i < 32U; i++) g_crypto.t_buf[i] = g_crypto.u_buf[i];

    for (uint32_t i = 32U; i < 64U; i++) blk[i] = 0U;
    blk[32] = 0x80U;
    blk[62] = 0x03U;
    blk[63] = 0x00U;

    for (uint32_t it = 1U; it < iters; it++) {
        for (uint32_t i = 0U; i < 8U; i++) g_crypto.sctx.h[i] = ipad_h[i];
        for (uint32_t i = 0U; i < 32U; i++) blk[i] = g_crypto.u_buf[i];
        sha256_compress(&g_crypto.sctx, blk);
        for (uint32_t i = 0U; i < 8U; i++) store_be32(blk + i * 4U, g_crypto.sctx.h[i]);

        for (uint32_t i = 0U; i < 8U; i++) g_crypto.sctx.h[i] = opad_h[i];
        sha256_compress(&g_crypto.sctx, blk);
        for (uint32_t i = 0U; i < 8U; i++) store_be32(g_crypto.u_buf + i * 4U, g_crypto.sctx.h[i]);

        for (uint32_t i = 0U; i < 32U; i++) {
            g_crypto.t_buf[i] ^= g_crypto.u_buf[i];
        }
    }
    for (uint32_t i = 0U; i < 32U; i++) out32[i] = g_crypto.t_buf[i];
}

static uint32_t verify_and_decrypt_vault(const totp_cfg_t *cfg, const uint8_t *pin, uint32_t pin_len) {
    static const uint8_t lbl_enc[13] = { 'B','9','T','O','T','P','-','E','N','C','-','v','2' };
    static const uint8_t lbl_mac[13] = { 'B','9','T','O','T','P','-','M','A','C','-','v','2' };

    uint32_t iters = (uint32_t)cfg->kdf_iterations;
    if (iters < 1U) iters = 2048U;

    pbkdf2_hmac_sha256_32(pin, pin_len, cfg->salt, iters, g_crypto.master_key);
    hmac_sha256_2(g_crypto.master_key, 32U, lbl_enc, 13U, NULL, 0U, g_crypto.enc_key);
    hmac_sha256_2(g_crypto.master_key, 32U, lbl_mac, 13U, NULL, 0U, g_crypto.mac_key);

    for (uint32_t i = 0U; i < 16U; i++) g_crypto.tmp_in[i] = cfg->salt[i];
    g_crypto.tmp_in[16] = cfg->account_count;
    g_crypto.tmp_in[17] = (uint8_t)(cfg->auto_lock_sec & 0xFFU);
    g_crypto.tmp_in[18] = (uint8_t)((cfg->auto_lock_sec >> 8) & 0xFFU);
    g_crypto.tmp_in[19] = (uint8_t)(cfg->kdf_iterations & 0xFFU);
    g_crypto.tmp_in[20] = (uint8_t)((cfg->kdf_iterations >> 8) & 0xFFU);

    const uint8_t *ct = (const uint8_t *)cfg->accounts;
    hmac_sha256_2(g_crypto.mac_key, 32U, g_crypto.tmp_in, 21U, ct, TOTP_PAYLOAD_BYTES, g_crypto.outer);

    uint32_t diff = 0U;
    for (uint32_t i = 0U; i < 16U; i++) {
        diff |= (uint32_t)(g_crypto.outer[i] ^ cfg->auth_tag[i]);
    }
    if (diff != 0U) {
        secure_zero((volatile uint8_t *)&g_crypto, (uint32_t)sizeof(g_crypto));
        return 0U;
    }

    uint8_t *dst = (uint8_t *)g_dec_accounts;
    for (uint32_t blk = 0U; blk < (TOTP_PAYLOAD_BYTES / 32U); blk++) {
        for (uint32_t i = 0U; i < 16U; i++) g_crypto.tmp_in[i] = cfg->salt[i];
        store_be32(g_crypto.tmp_in + 16U, blk);
        hmac_sha256_2(g_crypto.enc_key, 32U, g_crypto.tmp_in, 20U, NULL, 0U, g_crypto.ks_buf);
        uint32_t base = blk * 32U;
        for (uint32_t j = 0U; j < 32U; j++) {
            dst[base + j] = (uint8_t)(ct[base + j] ^ g_crypto.ks_buf[j]);
        }
    }

    secure_zero((volatile uint8_t *)&g_crypto, (uint32_t)sizeof(g_crypto));
    return 1U;
}

static uint32_t compute_totp_code(const totp_account_t *acc, uint32_t counter) {
    uint32_t key_len = acc->secret_len;
    if (key_len > 64U) key_len = 64U;
    uint32_t is_sha256 = (acc->algo == TOTP_ALGO_SHA256) ? 1U : 0U;
    uint32_t digest_len = is_sha256 ? 32U : 20U;

    if (is_sha256) {
        uint8_t msg[8];
        store_be32(msg, 0U);
        store_be32(msg + 4U, counter);
        hmac_sha256_2(acc->secret, key_len, msg, 8U, NULL, 0U, g_crypto.outer);
    } else {
        for (uint32_t i = 0U; i < 64U; i++) {
            uint8_t kb = (i < key_len) ? acc->secret[i] : 0U;
            g_crypto.block[i] = (uint8_t)(kb ^ 0x36U);
        }
        store_be32(g_crypto.block + 64U, 0U);
        store_be32(g_crypto.block + 68U, counter);
        sha1_compute(72U, g_crypto.inner);

        for (uint32_t i = 0U; i < 64U; i++) {
            uint8_t kb = (i < key_len) ? acc->secret[i] : 0U;
            g_crypto.block[i] = (uint8_t)(kb ^ 0x5CU);
        }
        for (uint32_t i = 0U; i < 20U; i++) {
            g_crypto.block[64U + i] = g_crypto.inner[i];
        }
        sha1_compute(84U, g_crypto.outer);
    }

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
    if (off < 0) {
        return local_sec + (uint32_t)(-off);
    }
    uint32_t pos_off = (uint32_t)off;
    return (local_sec >= pos_off) ? (local_sec - pos_off) : 0U;
}

static inline uint32_t is_pin_protected(const totp_cfg_t *cfg) {
    return (cfg->flags & TOTP_FLAG_PIN_LOCKED) ? 1U : 0U;
}

static inline uint32_t is_vault_open(const totp_cfg_t *cfg) {
    return (!is_pin_protected(cfg) || g_unlocked != 0U) ? 1U : 0U;
}

static inline uint32_t desired_screen_mode(const totp_cfg_t *cfg) {
    if (is_vault_open(cfg)) return SCREEN_TOTP;
    return (g_keypad_open != 0U) ? SCREEN_KEYPAD : SCREEN_COVER;
}

static void stop_active_timer(void) {
    if (g_ctx && g_ctx->timer) {
        F(lv_timer_del)(g_ctx->timer);
        g_ctx->timer = NULL;
    }
}

static void on_timer_cb(void *timer);

static void request_screen_rebuild(void) {
    g_pending_rebuild = 1U;
}

#define TOTP_KEYPAD_GRACE_SEC 20U

static void wipe_keypad_state(void) {
    g_keypad_open = 0U;
    g_keypad_deadline_utc = 0U;
    g_pin_len = 0U;
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    g_pin_err_flag = 0U;
    secure_zero(g_pin_buf, TOTP_PIN_MAX_LEN);
}

static void lock_and_wipe_vault(void) {
    g_unlocked = 0U;
    g_unlock_start_utc = 0U;
    g_unlock_deadline_utc = 0U;
    wipe_keypad_state();
    secure_zero((volatile uint8_t *)g_dec_accounts, (uint32_t)sizeof(g_dec_accounts));
    secure_zero((volatile uint8_t *)&g_crypto, (uint32_t)sizeof(g_crypto));
}

/* ============================================================================
 * LVGL Style & Widget Helpers (100% Opaque Styles -> Zero CPU Alpha-Blend!)
 * ============================================================================ */

static void set_visible(void *obj, uint32_t vis) {
    if (!obj) return;
    if (vis) F(lv_obj_clear_flag)(obj, LV_FLAG_HIDDEN);
    else     F(lv_obj_add_flag)(obj, LV_FLAG_HIDDEN);
}

static void init_box_style(tp_lv_style_t *st, uint32_t bg_rgb565, int32_t radius,
                           int32_t border_w, uint32_t border_rgb565) {
    F(lv_style_init)(st);
    F(lv_style_set_bg_color)(st, bg_rgb565);
    F(lv_style_set_bg_opa)(st, 255U);
    F(lv_style_set_border_width)(st, border_w);
    if (border_w > 0) {
        F(lv_style_set_border_color)(st, border_rgb565);
        F(lv_style_set_border_opa)(st, 255U);
    }
    F(lv_style_set_radius)(st, radius);
    F(lv_style_set_pad_top)(st, 0);
    F(lv_style_set_pad_bottom)(st, 0);
    F(lv_style_set_pad_left)(st, 0);
    F(lv_style_set_pad_right)(st, 0);
}

static void init_styles(void) {
    if (g_styles_ready) return;
    init_box_style(&g_style_bg,        RGB565_BG,         0, 0, 0U);
    init_box_style(&g_style_strip,     RGB565_STRIP,      0, 0, 0U);
    init_box_style(&g_style_panel,     RGB565_PANEL,      6, 1, RGB565_BORDER);
    init_box_style(&g_style_panel_hi,  RGB565_KEY_OK_BG,  8, 2, RGB565_CRT_GREEN);
    init_box_style(&g_style_key,       RGB565_PANEL,      8, 1, RGB565_BORDER_HI);
    init_box_style(&g_style_key_del,   RGB565_KEY_DEL_BG, 8, 1, RGB565_BORDER_DEL);
    init_box_style(&g_style_key_ok,    RGB565_KEY_OK_BG,  8, 2, RGB565_CRT_GREEN);
    init_box_style(&g_style_crt_green, RGB565_CRT_GREEN,  1, 0, 0U);
    init_box_style(&g_style_crt_red,   RGB565_CRT_RED,    1, 0, 0U);
    init_box_style(&g_style_pin_off,   RGB565_PIN_OFF,    1, 0, 0U);
    init_box_style(&g_style_pin_on,    RGB565_CRT_GREEN,  2, 0, 0U);
    g_styles_ready = 1U;
}

static void deinit_styles(void) {
    if (!g_styles_ready) return;
    F(lv_style_reset)(&g_style_bg);
    F(lv_style_reset)(&g_style_strip);
    F(lv_style_reset)(&g_style_panel);
    F(lv_style_reset)(&g_style_panel_hi);
    F(lv_style_reset)(&g_style_key);
    F(lv_style_reset)(&g_style_key_del);
    F(lv_style_reset)(&g_style_key_ok);
    F(lv_style_reset)(&g_style_crt_green);
    F(lv_style_reset)(&g_style_crt_red);
    F(lv_style_reset)(&g_style_pin_off);
    F(lv_style_reset)(&g_style_pin_on);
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
    F(lv_obj_clear_flag)(obj, LV_FLAG_CLICKABLE | LV_FLAG_SCROLLABLE | LV_FLAG_SCROLL_CHAIN);
    F(lv_obj_set_pos)(obj, x, y);
    F(lv_obj_set_size)(obj, w, h);
    F(lv_obj_set_scrollbar_mode)(obj, 0U);
    return obj;
}

static void *create_label(void *parent, uint32_t font_id, uint32_t rgb565, uint32_t align,
                          int32_t x, int32_t y, int32_t w, const char *text) {
    void *lbl = F(lv_label_create)(parent);
    if (!lbl) return NULL;
    F(lv_obj_clear_flag)(lbl, LV_FLAG_CLICKABLE | LV_FLAG_SCROLLABLE | LV_FLAG_SCROLL_CHAIN);
    F(lv_obj_set_style_text_color)(lbl, rgb565, 0U);
    const void *font = F(APP_GetFont)(font_id);
    if (font) F(lv_obj_set_style_text_font)(lbl, font, 0U);
    F(lv_obj_set_style_text_align)(lbl, align, 0U);
    if (w > 0) F(lv_obj_set_width)(lbl, w);
    F(lv_obj_set_pos)(lbl, x, y);
    if (text) F(lv_label_set_text_fmt)(lbl, "%s", text);
    return lbl;
}

static void *create_crt_img_button(void *parent, tp_lv_style_t *st,
                                   int32_t x, int32_t y, int32_t w, int32_t h,
                                   uint32_t dsc_idx) {
    void *btn = F(lv_obj_create)(parent);
    if (!btn) return NULL;
    F(lv_obj_add_style)(btn, st, 0U);
    F(lv_obj_set_pos)(btn, x, y);
    F(lv_obj_set_size)(btn, w, h);
    F(lv_obj_set_scrollbar_mode)(btn, 0U);
    const lv_img_dsc_t *dsc = &get_imgs()->dsc[dsc_idx];
    uint32_t hdr = dsc->header;
    int32_t iw = (int32_t)((hdr >> 10) & 0x7FFU);
    int32_t ih = (int32_t)((hdr >> 21) & 0x7FFU);
    void *img = F(lv_img_create)(btn);
    if (img) {
        F(lv_obj_clear_flag)(img, LV_FLAG_CLICKABLE | LV_FLAG_SCROLLABLE | LV_FLAG_SCROLL_CHAIN);
        F(lv_img_set_src_cache_flag)(img, 1U);
        F(lv_img_set_src)(img, dsc);
        F(lv_obj_set_size)(img, iw, ih);
        F(lv_img_set_antialias)(img, 1U);
        F(lv_obj_align)(img, LV_ALIGN_CENTER, 0, 0);
    }
    return btn;
}

static void init_dirty_cache(tp_ctx_t *ctx) {
    ctx->last_rtc_sec  = -1;
    ctx->last_clk_min  = -1;
    ctx->last_clk_hour = -1;
    ctx->last_batt     = -1;
    ctx->last_batt_lvl = -1;
    ctx->last_acc      = -1;
    ctx->have_counter  = 0U;
    ctx->last_warn     = -1;
    ctx->last_rem      = -1;
    ctx->last_bars     = -1;
    ctx->last_pin_msg  = -1;
    ctx->last_cd_sec   = -1;
    ctx->last_echo_ch  = -1;
    for (int i = 0; i < 6; i++) {
        ctx->last_code_digits[i] = -1;
    }
}

/* ============================================================================
 * UI Refresh Helpers
 * ============================================================================ */

static void safe_img_set_src(void *obj, const lv_img_dsc_t *dsc) {
    if (obj && dsc) F(lv_img_set_src)(obj, dsc);
}

static void update_battery_ui(uint32_t pct) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->batt_icon) return; /* Not present on full-screen keypad */
    if (pct > 100U) pct = 100U;
    if ((int32_t)pct == ctx->last_batt) return;
    ctx->last_batt = (int32_t)pct;

    const tp_img_table_t *imgs = get_imgs();
    uint32_t d0 = pct / 100U;
    uint32_t rem = pct - d0 * 100U;
    uint32_t d1 = rem / 10U;
    uint32_t d2 = rem - d1 * 10U;

    set_visible(ctx->batt_img[0], (pct >= 100U) ? 1U : 0U);
    if (pct >= 100U) safe_img_set_src(ctx->batt_img[0], &imgs->dsc[IMG_SM_0 + d0]);
    set_visible(ctx->batt_img[1], (pct >= 10U) ? 1U : 0U);
    if (pct >= 10U)  safe_img_set_src(ctx->batt_img[1], &imgs->dsc[IMG_SM_0 + d1]);
    safe_img_set_src(ctx->batt_img[2], &imgs->dsc[IMG_SM_0 + d2]);

    uint32_t lvl = (pct <= 20U) ? 0U : ((pct <= 60U) ? 1U : 2U);
    if ((int32_t)lvl != ctx->last_batt_lvl) {
        ctx->last_batt_lvl = (int32_t)lvl;
        safe_img_set_src(ctx->batt_icon, &imgs->dsc[IMG_BATT_0 + lvl]);
    }
}

static void update_header_clock(void) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->clk_img[0]) return; /* Not present on full-screen keypad */

    uint32_t r_hour = ((uint32_t)g_rtc.hour <= 23U) ? (uint32_t)g_rtc.hour : 0U;
    uint32_t r_min  = ((uint32_t)g_rtc.min  <= 59U) ? (uint32_t)g_rtc.min  : 0U;
    if ((int32_t)r_hour != ctx->last_clk_hour || (int32_t)r_min != ctx->last_clk_min) {
        ctx->last_clk_hour = (int32_t)r_hour;
        ctx->last_clk_min  = (int32_t)r_min;
        const tp_img_table_t *imgs = get_imgs();
        const uint8_t *us = F(USER_GetState)();
        uint32_t is24h = (us && us[0x16eU] == 1U) ? 1U : 0U;
        uint32_t dh = is24h ? r_hour : F(USER_24To12Hour)(r_hour);
        if (dh > 23U) dh = 0U;
        safe_img_set_src(ctx->clk_img[0], &imgs->dsc[IMG_SM_0 + (dh / 10U)]);
        safe_img_set_src(ctx->clk_img[1], &imgs->dsc[IMG_SM_0 + (dh % 10U)]);
        safe_img_set_src(ctx->clk_img[2], &imgs->dsc[IMG_SM_0 + (r_min / 10U)]);
        safe_img_set_src(ctx->clk_img[3], &imgs->dsc[IMG_SM_0 + (r_min % 10U)]);
    }
}

static void extract_6_digits(uint32_t code, uint32_t out[6]) {
    uint32_t v = code % 1000000U;
    for (int i = 5; i >= 0; i--) {
        out[i] = v % 10U;
        v /= 10U;
    }
}

static uint32_t cooldown_remaining_sec(uint32_t now_utc) {
    if (g_cooldown_until_utc == 0U) return 0U;
    if (now_utc + 60U < g_cooldown_until_utc) {
        g_cooldown_until_utc = 0U;
        return 0U;
    }
    if (now_utc >= g_cooldown_until_utc) {
        g_cooldown_until_utc = 0U;
        return 0U;
    }
    return g_cooldown_until_utc - now_utc;
}

static void check_auto_lock_expired(const totp_cfg_t *cfg, uint32_t now_utc) {
    if (!is_pin_protected(cfg) || g_unlocked == 0U) return;
    if (cfg->auto_lock_sec == 0U) return;
    if (now_utc >= g_unlock_deadline_utc || now_utc < g_unlock_start_utc) {
        g_pin_err_flag = 0U;
        lock_and_wipe_vault();
    }
}

static void check_keypad_grace_expired(const totp_cfg_t *cfg, uint32_t now_utc) {
    if (!is_pin_protected(cfg) || g_keypad_open == 0U) return;
    if (cfg->auto_lock_sec == 0U ||
        now_utc >= g_keypad_deadline_utc ||
        now_utc + 60U < g_keypad_deadline_utc) {
        wipe_keypad_state();
    }
}

static void enforce_background_lock(void) {
    const totp_cfg_t *cfg = get_cfg();
    if (!is_pin_protected(cfg)) return;
    if (cfg->auto_lock_sec == 0U) {
        lock_and_wipe_vault();
        return;
    }
    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    check_auto_lock_expired(cfg, now_utc);
    check_keypad_grace_expired(cfg, now_utc);
}

static void refresh_pin_ui(uint32_t now_utc) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || ctx->built_screen != SCREEN_KEYPAD) return;

    if (g_pin_reveal_active != 0U) {
        if (g_pin_len == 0U || now_utc >= g_pin_reveal_deadline_utc || now_utc + 10U < g_pin_reveal_deadline_utc) {
            g_pin_reveal_active = 0U;
            g_pin_reveal_deadline_utc = 0U;
            set_visible(ctx->key_bar, 0U);
        }
    }

    uint32_t cd = cooldown_remaining_sec(now_utc);
    uint32_t typing_mode = (cd == 0U && g_pin_err_flag == 0U && g_pin_len > 0U) ? 1U : 0U;
    uint32_t show_echo   = (typing_mode != 0U && g_pin_reveal_active != 0U) ? 1U : 0U;
    uint32_t echo_idx    = show_echo ? (g_pin_len - 1U) : TOTP_PIN_MAX_LEN;

    const tp_img_table_t *imgs = get_imgs();

    for (uint32_t i = 0U; i < TOTP_PIN_MAX_LEN; i++) {
        set_visible(ctx->pin_slots_off[i], typing_mode);
        uint32_t show_dot = (typing_mode && i < g_pin_len && i != echo_idx) ? 1U : 0U;
        set_visible(ctx->pin_dots[i], show_dot);
    }

    if (show_echo && ctx->pin_echo_img) {
        uint8_t ch = g_pin_buf[echo_idx];
        int32_t dig = (ch >= '0' && ch <= '9') ? (int32_t)(ch - '0') : 0;
        int32_t ex = 13 + (int32_t)(echo_idx * 19U);
        F(lv_obj_set_pos)(ctx->pin_echo_img, ex, 7);
        if (dig != ctx->last_echo_ch) {
            ctx->last_echo_ch = dig;
            safe_img_set_src(ctx->pin_echo_img, &imgs->dsc[IMG_SM_0 + (uint32_t)dig]);
        }
        set_visible(ctx->pin_echo_img, 1U);
    } else if (ctx->pin_echo_img) {
        ctx->last_echo_ch = -1;
        set_visible(ctx->pin_echo_img, 0U);
    }

    if (typing_mode) {
        set_visible(ctx->pin_msg_img, 0U);
        set_visible(ctx->cd_img[0], 0U);
        set_visible(ctx->cd_img[1], 0U);
        set_visible(ctx->cd_s_img, 0U);
        ctx->last_pin_msg = -1;
        ctx->last_cd_sec = -1;
    } else if (ctx->pin_msg_img) {
        set_visible(ctx->pin_msg_img, 1U);
        if (cd > 0U) {
            if (cd > 99U) cd = 99U;
            if (ctx->last_pin_msg != 2) {
                ctx->last_pin_msg = 2;
                F(lv_obj_set_pos)(ctx->pin_msg_img, 12, 6);
                safe_img_set_src(ctx->pin_msg_img, &imgs->dsc[IMG_PIN_MSG_WAIT]);
            }
            if ((int32_t)cd != ctx->last_cd_sec) {
                ctx->last_cd_sec = (int32_t)cd;
                safe_img_set_src(ctx->cd_img[0], &imgs->dsc[IMG_SM_0 + (cd / 10U)]);
                safe_img_set_src(ctx->cd_img[1], &imgs->dsc[IMG_SM_0 + (cd % 10U)]);
            }
            set_visible(ctx->cd_img[0], 1U);
            set_visible(ctx->cd_img[1], 1U);
            set_visible(ctx->cd_s_img, 1U);
        } else {
            set_visible(ctx->cd_img[0], 0U);
            set_visible(ctx->cd_img[1], 0U);
            set_visible(ctx->cd_s_img, 0U);
            ctx->last_cd_sec = -1;
            int32_t want_msg = (g_pin_err_flag != 0U) ? 1 : 0;
            if (want_msg != ctx->last_pin_msg) {
                ctx->last_pin_msg = want_msg;
                F(lv_obj_set_pos)(ctx->pin_msg_img, 8, 6);
                safe_img_set_src(ctx->pin_msg_img, &imgs->dsc[want_msg ? IMG_PIN_MSG_ERR : IMG_PIN_MSG_PROMPT]);
            }
        }
    }
}

static void build_stage_screen(void);

static void refresh_ui(void) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->stage) return;
    const totp_cfg_t *cfg = get_cfg();
    const tp_img_table_t *imgs = get_imgs();

    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t unix_utc = rtc_to_unix_utc(cfg);

    /* Enforce RTC auto-lock timeout BEFORE rendering any TOTP code */
    check_auto_lock_expired(cfg, unix_utc);

    uint32_t want = desired_screen_mode(cfg);
    if (ctx->built_screen != want) {
        build_stage_screen();
        return;
    }

    update_header_clock();

    if (want == SCREEN_COVER) {
        return;
    }
    if (want == SCREEN_KEYPAD) {
        refresh_pin_ui(unix_utc);
        return;
    }

    /* SCREEN_TOTP: compute TOTP from RAM-decrypted accounts (or plain cfg if no PIN) */
    const totp_account_t *acct_src = is_pin_protected(cfg) ? g_dec_accounts : cfg->accounts;
    uint32_t count = cfg->account_count;
    if (count < 1U) count = 1U;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;
    if (g_selected_acc >= count) g_selected_acc = 0U;

    const totp_account_t *acc = &acct_src[g_selected_acc];
    if ((int32_t)g_selected_acc != ctx->last_acc) {
        ctx->last_acc = (int32_t)g_selected_acc;
        ctx->have_counter = 0U;
        if (ctx->acc_lbl) {
            char safe_lbl[TOTP_LABEL_MAX];
            uint32_t n = 0U;
            while (n < (TOTP_LABEL_MAX - 1U) && acc->label[n] != '\0') {
                safe_lbl[n] = acc->label[n];
                n++;
            }
            safe_lbl[n] = '\0';
            if (n == 0U) {
                F(lv_label_set_text_fmt)(ctx->acc_lbl, "[%d/%d] 2FA", (int32_t)(g_selected_acc + 1U), (int32_t)count);
            } else {
                F(lv_label_set_text_fmt)(ctx->acc_lbl, "[%d/%d] %s", (int32_t)(g_selected_acc + 1U), (int32_t)count, safe_lbl);
            }
        }
    }

    uint32_t period = (acc->period >= 15U && acc->period <= 120U) ? (uint32_t)acc->period : 30U;
    uint32_t counter = unix_utc / period;
    uint32_t elapsed_in_win = unix_utc - counter * period;
    uint32_t rem = period - elapsed_in_win;
    int32_t warn = (rem <= 5U) ? 1 : 0;

    if (!ctx->have_counter || counter != ctx->last_counter) {
        ctx->have_counter = 1U;
        ctx->last_counter = counter;
        ctx->cur_code  = compute_totp_code(acc, counter);
        ctx->next_code = compute_totp_code(acc, counter + 1U);

        uint32_t nd[6];
        extract_6_digits(ctx->next_code, nd);
        for (int i = 0; i < 6; i++) {
            safe_img_set_src(ctx->next_img[i], &imgs->dsc[IMG_SM_0 + nd[i]]);
        }
        for (int i = 0; i < 6; i++) ctx->last_code_digits[i] = -1;
    }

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

    if ((int32_t)rem != ctx->last_rem || warn != ctx->last_warn) {
        ctx->last_rem = (int32_t)rem;
        safe_img_set_src(ctx->rem_img[0], &imgs->dsc[IMG_SM_0 + (rem / 10U)]);
        safe_img_set_src(ctx->rem_img[1], &imgs->dsc[IMG_SM_0 + (rem % 10U)]);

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
 * LVGL Timers, Carousel Long-Press & Instant-Response Keypad Callbacks
 * ============================================================================ */

/*
 * Single persistent 150ms timer (ONLY created in app_on_start, ONLY deleted in app_on_stop/destroy!).
 * - Screen transitions flagged by touch callbacks run safely here outside widget event dispatch (<=150ms).
 * - While idle on SCREEN_KEYPAD (no active 1s echo or wrong-PIN cooldown), returns immediately with
 *   ZERO RTC/LVGL work -> zero touch contention, ZERO lv_timer_del() inside timer callbacks!
 */
static void on_timer_cb(void *timer) {
    (void)timer;
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->stage) return;

    if (g_pending_rebuild != 0U) {
        g_pending_rebuild = 0U;
        build_stage_screen();
        return;
    }

    if (ctx->built_screen == SCREEN_KEYPAD &&
        g_pin_reveal_active == 0U &&
        g_cooldown_until_utc == 0U) {
        return;
    }

    F(ADL_GetRtcTime)(&g_rtc);
    int32_t cur_sec = g_rtc.sec;
    if (cur_sec == ctx->last_rtc_sec) {
        return;
    }
    ctx->last_rtc_sec = cur_sec;
    refresh_ui();
}

static void on_btn_press(void *evt) {
    (void)evt;
    g_suppress_click = 0U;
}

static void on_root_long_press(void *evt) {
    if (!evt) return;
    if (g_ctx && g_ctx->built_screen == SCREEN_KEYPAD) return;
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
    const totp_cfg_t *cfg = get_cfg();
    if (!is_vault_open(cfg)) return;
    uint32_t count = cfg->account_count;
    if (count <= 1U) return;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;
    g_selected_acc = (g_selected_acc == 0U) ? (count - 1U) : (g_selected_acc - 1U);
    refresh_ui();
}

static void on_next_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    const totp_cfg_t *cfg = get_cfg();
    if (!is_vault_open(cfg)) return;
    uint32_t count = cfg->account_count;
    if (count <= 1U) return;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;
    g_selected_acc = (g_selected_acc + 1U) % count;
    refresh_ui();
}

static void on_lock_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    const totp_cfg_t *cfg = get_cfg();
    if (!is_pin_protected(cfg)) return;
    g_pin_err_flag = 0U;
    lock_and_wipe_vault();
    request_screen_rebuild();
}

static void on_unlock_cover_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg)) return;
    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    wipe_keypad_state();
    g_keypad_open = 1U;
    g_keypad_deadline_utc = now_utc + TOTP_KEYPAD_GRACE_SEC;
    request_screen_rebuild();
}

static void show_opaque_key_bar(int32_t x, int32_t y_bottom) {
    if (g_ctx && g_ctx->key_bar) {
        F(lv_obj_set_pos)(g_ctx->key_bar, x, y_bottom);
        set_visible(g_ctx->key_bar, 1U);
    }
}

/* Deduplicates LV_EVENT_PRESSED (1U) + LV_EVENT_CLICKED (7U) per key:
 * - If firmware fires 1U: handles immediately with 0ms latency, then ignores the matching 7U on release.
 * - If firmware skips 1U and only fires 7U: handles cleanly on 7U release (same proven path as DESBLOQUEAR!). */
static uint32_t keypad_should_handle(void *evt, uint32_t key_id) {
    uint32_t code = evt ? F(lv_event_get_code)(evt) : 1U;
    if (code == 1U) {
        g_last_press_key = key_id;
        return 1U;
    }
    if (code == 7U) {
        if (g_last_press_key == key_id) {
            g_last_press_key = 0U;
            return 0U;
        }
        g_last_press_key = 0U;
        return 1U;
    }
    return 0U;
}

static void handle_pin_digit_evt(void *evt, uint32_t key_id, uint8_t ascii_digit, int32_t kx, int32_t ky_bar) {
    if (!keypad_should_handle(evt, key_id)) return;
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg) || g_keypad_open == 0U) return;

    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    if (cooldown_remaining_sec(now_utc) > 0U) {
        refresh_pin_ui(now_utc);
        return;
    }

    g_pin_err_flag = 0U;
    g_keypad_deadline_utc = now_utc + TOTP_KEYPAD_GRACE_SEC;
    if (g_pin_len < TOTP_PIN_MAX_LEN) {
        g_pin_buf[g_pin_len++] = ascii_digit;
        g_pin_reveal_active = 1U;
        g_pin_reveal_deadline_utc = now_utc + 1U;
        show_opaque_key_bar(kx, ky_bar);
    }
    refresh_pin_ui(now_utc);
}

static void on_key_1(void *e) { handle_pin_digit_evt(e,  2U, '1',   2,  96); }
static void on_key_2(void *e) { handle_pin_digit_evt(e,  3U, '2',  59,  96); }
static void on_key_3(void *e) { handle_pin_digit_evt(e,  4U, '3', 116,  96); }
static void on_key_4(void *e) { handle_pin_digit_evt(e,  5U, '4',   2, 168); }
static void on_key_5(void *e) { handle_pin_digit_evt(e,  6U, '5',  59, 168); }
static void on_key_6(void *e) { handle_pin_digit_evt(e,  7U, '6', 116, 168); }
static void on_key_7(void *e) { handle_pin_digit_evt(e,  8U, '7',   2, 240); }
static void on_key_8(void *e) { handle_pin_digit_evt(e,  9U, '8',  59, 240); }
static void on_key_9(void *e) { handle_pin_digit_evt(e, 10U, '9', 116, 240); }
static void on_key_0(void *e) { handle_pin_digit_evt(e,  1U, '0',  59, 312); }

/* DEL: deletes last digit immediately; when empty, exits keypad back to VAULT LOCKED cover! */
static void on_key_del(void *evt) {
    if (!keypad_should_handle(evt, 11U)) return;
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg) || g_keypad_open == 0U) return;

    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    if (g_ctx && g_ctx->key_bar) set_visible(g_ctx->key_bar, 0U);

    if (g_pin_len > 0U) {
        g_pin_len--;
        g_pin_buf[g_pin_len] = 0U;
        g_pin_err_flag = 0U;
        g_keypad_deadline_utc = now_utc + TOTP_KEYPAD_GRACE_SEC;
        refresh_pin_ui(now_utc);
    } else {
        /* Always let user escape back to VAULT LOCKED cover to switch watchface! */
        wipe_keypad_state();
        request_screen_rebuild();
    }
}

/* Holding DEL also exits directly back to VAULT LOCKED cover even mid-entry */
static void on_key_del_long(void *evt) {
    (void)evt;
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg) || g_keypad_open == 0U) return;
    g_last_press_key = 11U;
    wipe_keypad_state();
    request_screen_rebuild();
}

static void on_key_ok(void *evt) {
    if (!keypad_should_handle(evt, 12U)) return;
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg) || g_keypad_open == 0U) return;

    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    if (cooldown_remaining_sec(now_utc) > 0U) {
        refresh_pin_ui(now_utc);
        return;
    }

    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    if (g_ctx && g_ctx->key_bar) set_visible(g_ctx->key_bar, 0U);

    if (g_pin_len < TOTP_PIN_MIN_LEN) {
        g_pin_err_flag = 1U;
        g_keypad_deadline_utc = now_utc + TOTP_KEYPAD_GRACE_SEC;
        refresh_pin_ui(now_utc);
        return;
    }

    uint32_t ok = verify_and_decrypt_vault(cfg, g_pin_buf, g_pin_len);
    g_pin_len = 0U;
    secure_zero(g_pin_buf, TOTP_PIN_MAX_LEN);

    if (ok) {
        g_unlocked = 1U;
        g_keypad_open = 0U;
        g_keypad_deadline_utc = 0U;
        g_fail_count = 0U;
        g_pin_err_flag = 0U;
        g_cooldown_until_utc = 0U;
        g_unlock_start_utc = now_utc;
        g_unlock_deadline_utc = (cfg->auto_lock_sec > 0U) ? (now_utc + (uint32_t)cfg->auto_lock_sec) : 0U;
        request_screen_rebuild();
    } else {
        g_fail_count++;
        uint32_t penalty;
        if (g_fail_count == 1U)      penalty = 2U;
        else if (g_fail_count == 2U) penalty = 4U;
        else if (g_fail_count == 3U) penalty = 8U;
        else                         penalty = 15U;
        g_cooldown_until_utc = now_utc + penalty;
        g_keypad_deadline_utc = now_utc + penalty + TOTP_KEYPAD_GRACE_SEC;
        g_pin_err_flag = 1U;
        refresh_pin_ui(now_utc);
    }
}

static void wire_tactile_button(void *btn, void (*click_cb)(void *)) {
    if (!btn) return;
    F(lv_obj_clear_flag)(btn, LV_FLAG_SCROLLABLE | LV_FLAG_SCROLL_CHAIN);
    F(lv_obj_add_flag)(btn, LV_FLAG_CLICKABLE);
    F(lv_obj_add_event_cb)(btn, on_btn_press, 1U, NULL);       /* LV_EVENT_PRESSED */
    F(lv_obj_add_event_cb)(btn, on_root_long_press, 5U, NULL); /* LV_EVENT_LONG_PRESSED -> dial */
    F(lv_obj_add_event_cb)(btn, click_cb, 7U, NULL);           /* LV_EVENT_CLICKED */
}

static void wire_keypad_key(void *btn, void (*evt_cb)(void *)) {
    if (!btn) return;
    F(lv_obj_clear_flag)(btn, LV_FLAG_SCROLLABLE | LV_FLAG_SCROLL_CHAIN);
    F(lv_obj_add_flag)(btn, LV_FLAG_CLICKABLE);
    F(lv_obj_add_event_cb)(btn, evt_cb, 1U, NULL);             /* LV_EVENT_PRESSED (0ms instant) */
    F(lv_obj_add_event_cb)(btn, evt_cb, 7U, NULL);             /* LV_EVENT_CLICKED (bulletproof fallback) */
}

/* ============================================================================
 * Single-Screen Builders (Hybrid CRT Terminal — Pixel-Perfect, 0 Fullscreen Bitmaps!)
 * ============================================================================ */

static void create_header_widgets(void *root, tp_ctx_t *ctx) {
    create_rect(root, &g_style_strip, 0, 0, 172, 24);
    create_rect(root, &g_style_panel, 6, 24, 160, 1);

    /* Clock HH:MM in crisp 9x13 CRT digits (x=6..49, y=5) */
    ctx->clk_img[0] = create_img(root, IMG_SM_0,  6, 5);
    ctx->clk_img[1] = create_img(root, IMG_SM_0, 16, 5);
    create_rect(root, &g_style_crt_green, 26,  8, 2, 2);
    create_rect(root, &g_style_crt_green, 26, 14, 2, 2);
    ctx->clk_img[2] = create_img(root, IMG_SM_0, 30, 5);
    ctx->clk_img[3] = create_img(root, IMG_SM_0, 40, 5);

    /* Battery % digits (x=108..135) + CRT battery icon (x=142..164) */
    ctx->batt_img[0] = create_img(root, IMG_SM_0, 108, 5);
    ctx->batt_img[1] = create_img(root, IMG_SM_0, 117, 5);
    ctx->batt_img[2] = create_img(root, IMG_SM_0, 126, 5);
    set_visible(ctx->batt_img[0], 0U);
    ctx->batt_icon = create_img(root, IMG_BATT_0 + 2U, 142, 6);
}

/* Rebuilds a fresh clickable per-screen container inside ctx->stage (NEVER cleans app->root at runtime!) */
static void build_stage_screen(void) {
    if (!g_ctx || !g_ctx->stage) return;
    tp_ctx_t *ctx = g_ctx;
    const totp_cfg_t *cfg = get_cfg();

    /* Preserve persistent handles across widget-pointer zeroing */
    void *saved_stage = ctx->stage;
    void *saved_timer = ctx->timer;

    /* Enforce RTC auto-lock BEFORE deciding which single screen to build */
    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    check_auto_lock_expired(cfg, now_utc);
    uint32_t mode = desired_screen_mode(cfg);

    F(GUI_ObjClean)(saved_stage);
    F(memset)(ctx, 0, (uint32_t)sizeof(tp_ctx_t));
    ctx->stage = saved_stage;
    ctx->timer = saved_timer;
    init_dirty_cache(ctx);
    ctx->built_screen = mode;
    g_suppress_click = 0U; /* Allow immediate first-tap CLICKED on newly built screen */
    g_last_press_key = 0U;

    /* Fresh per-screen root inside clickable stage: zero stale flags, zero stale callbacks! */
    void *root = F(lv_obj_create)(saved_stage);
    ctx->screen_root = root;
    F(lv_obj_add_style)(root, &g_style_bg, 0U);
    F(lv_obj_set_pos)(root, 0, 0);
    F(lv_obj_set_size)(root, 172, 320);
    F(lv_obj_set_scrollbar_mode)(root, 0U);

    if (mode == SCREEN_COVER) {
        /* Polished CRT VAULT LOCKED cover: geometric padlock + CRT vault card + [ DESBLOQUEAR ] */
        F(lv_obj_clear_flag)(root, LV_FLAG_SCROLLABLE);
        F(lv_obj_add_flag)(root, LV_FLAG_CLICKABLE);
        F(lv_obj_add_event_cb)(root, on_root_long_press, 5U, NULL);

        create_header_widgets(root, ctx);

        /* Top CRT vault card (x=10..162, y=38..180) with geometric CRT padlock + VAULT LOCKED */
        create_rect(root, &g_style_panel, 10, 38, 152, 142);
        create_rect(root, &g_style_crt_green, 10, 38, 152, 2);
        create_img(root, IMG_PADLOCK,   62,  48);
        create_img(root, IMG_COVER_LBL, 18, 118);

        /* Prominent CRT unlock CTA (x=10..162, y=198..262) */
        ctx->btn_unlock = create_crt_img_button(root, &g_style_panel_hi, 10, 198, 152, 64, IMG_UNLOCK_LBL);
        wire_tactile_button(ctx->btn_unlock, on_unlock_cover_click);
    } else if (mode == SCREEN_KEYPAD) {
        /* Full-screen 3x4 CRT keypad: native bordered keys + crisp CRT micro-glyphs! */
        F(lv_obj_clear_flag)(root, LV_FLAG_SCROLLABLE | LV_FLAG_SCROLL_CHAIN);
        F(lv_obj_add_flag)(root, LV_FLAG_CLICKABLE);

        /* Top 28px strip + 1px green rule via 2 lightweight opaque rects */
        create_rect(root, &g_style_strip,     0,  0, 172, 28);
        create_rect(root, &g_style_crt_green, 0, 28, 172,  1);

        /* 8 PIN slots inside top strip (pitch 19: x=12..159) */
        for (uint32_t i = 0U; i < TOTP_PIN_MAX_LEN; i++) {
            int32_t sx = 12 + (int32_t)(i * 19U);
            ctx->pin_slots_off[i] = create_rect(root, &g_style_pin_off, sx + 1, 22, 12, 2);
            ctx->pin_dots[i]      = create_rect(root, &g_style_pin_on,  sx + 2,  9, 10, 10);
            set_visible(ctx->pin_slots_off[i], 0U);
            set_visible(ctx->pin_dots[i], 0U);
        }
        ctx->pin_echo_img = create_img(root, IMG_SM_0, 13, 7);
        set_visible(ctx->pin_echo_img, 0U);

        ctx->pin_msg_img = create_img(root, IMG_PIN_MSG_PROMPT, 8, 6);
        ctx->cd_img[0]   = create_img(root, IMG_SM_0, 122, 7);
        ctx->cd_img[1]   = create_img(root, IMG_SM_0, 133, 7);
        ctx->cd_s_img    = create_img(root, IMG_S_LBL, 144, 10);
        set_visible(ctx->cd_img[0], 0U);
        set_visible(ctx->cd_img[1], 0U);
        set_visible(ctx->cd_s_img, 0U);

        /* 12 giant 54x69 CRT keys (native LVGL frames + centered 20x28 CRT phosphor glyphs!) */
        wire_keypad_key(create_crt_img_button(root, &g_style_key,   2,  31, 54, 69, IMG_KDIG_0 + 1U), on_key_1);
        wire_keypad_key(create_crt_img_button(root, &g_style_key,  59,  31, 54, 69, IMG_KDIG_0 + 2U), on_key_2);
        wire_keypad_key(create_crt_img_button(root, &g_style_key, 116,  31, 54, 69, IMG_KDIG_0 + 3U), on_key_3);

        wire_keypad_key(create_crt_img_button(root, &g_style_key,   2, 103, 54, 69, IMG_KDIG_0 + 4U), on_key_4);
        wire_keypad_key(create_crt_img_button(root, &g_style_key,  59, 103, 54, 69, IMG_KDIG_0 + 5U), on_key_5);
        wire_keypad_key(create_crt_img_button(root, &g_style_key, 116, 103, 54, 69, IMG_KDIG_0 + 6U), on_key_6);

        wire_keypad_key(create_crt_img_button(root, &g_style_key,   2, 175, 54, 69, IMG_KDIG_0 + 7U), on_key_7);
        wire_keypad_key(create_crt_img_button(root, &g_style_key,  59, 175, 54, 69, IMG_KDIG_0 + 8U), on_key_8);
        wire_keypad_key(create_crt_img_button(root, &g_style_key, 116, 175, 54, 69, IMG_KDIG_0 + 9U), on_key_9);

        void *kdel = create_crt_img_button(root, &g_style_key_del,  2, 247, 54, 69, IMG_KDEL_LBL);
        wire_keypad_key(kdel, on_key_del);
        if (kdel) F(lv_obj_add_event_cb)(kdel, on_key_del_long, 5U, NULL);

        wire_keypad_key(create_crt_img_button(root, &g_style_key,     59, 247, 54, 69, IMG_KDIG_0), on_key_0);
        wire_keypad_key(create_crt_img_button(root, &g_style_key_ok, 116, 247, 54, 69, IMG_KOK_LBL), on_key_ok);

        /* 100% opaque 54x4 solid phosphor indicator bar (zero CPU alpha-blend!) */
        ctx->key_bar = create_rect(root, &g_style_crt_green, 2, 96, 54, 4);
        set_visible(ctx->key_bar, 0U);
    } else {
        /* SCREEN_TOTP: Stacked 2x CRT Verde P1 — pixel-perfect CRT digits + encrypted account label! */
        F(lv_obj_clear_flag)(root, LV_FLAG_SCROLLABLE);
        F(lv_obj_add_flag)(root, LV_FLAG_CLICKABLE);
        F(lv_obj_add_event_cb)(root, on_root_long_press, 5U, NULL);

        create_header_widgets(root, ctx);
        if (is_pin_protected(cfg)) {
            ctx->btn_lock = create_crt_img_button(root, &g_style_panel, 56, 2, 44, 20, IMG_LCK_LBL);
            wire_tactile_button(ctx->btn_lock, on_lock_click);
        }

        /* Account banner button (y=29..61, generous 32px height, left phosphor bar, centered label!) */
        ctx->acc_btn = F(lv_obj_create)(root);
        if (ctx->acc_btn) {
            F(lv_obj_add_style)(ctx->acc_btn, &g_style_panel, 0U);
            F(lv_obj_set_pos)(ctx->acc_btn, 6, 29);
            F(lv_obj_set_size)(ctx->acc_btn, 160, 32);
            F(lv_obj_set_scrollbar_mode)(ctx->acc_btn, 0U);
            create_rect(ctx->acc_btn, &g_style_crt_green, 0, 0, 3, 32);
            ctx->acc_lbl = create_label(ctx->acc_btn, TP_FONT_ASCII, RGB565_CRT_CORE, LV_TEXT_ALIGN_LEFT, 8, 0, 146, "2FA");
            if (ctx->acc_lbl) F(lv_obj_align)(ctx->acc_lbl, LV_ALIGN_CENTER, 4, 0);
            wire_tactile_button(ctx->acc_btn, on_next_click);
        }

        /* Bordered CRT code frame (x=6..166, y=69..201) + embedded TOTP 2X tag */
        create_rect(root, &g_style_panel, 6, 69, 160, 132);
        create_img(root, IMG_TOTP_TAG, 16, 64);

        static const int16_t code_xs[6] = { 18, 68, 118,  18, 68, 118 };
        static const int16_t code_ys[6] = { 79, 79,  79, 141, 141, 141 };
        for (int i = 0; i < 6; i++) {
            ctx->code_img[i] = create_img(root, IMG_BIG_0, code_xs[i], code_ys[i]);
        }

        /* 12-segment CRT countdown bar + pixel-perfect CRT remaining seconds (e.g. 30s) */
        for (int i = 0; i < 12; i++) {
            int32_t bx = 10 + i * 10;
            create_rect(root, &g_style_pin_off, bx, 211, 7, 9);
            ctx->bars_ok[i]   = create_rect(root, &g_style_crt_green, bx, 211, 7, 9);
            ctx->bars_warn[i] = create_rect(root, &g_style_crt_red,   bx, 211, 7, 9);
            set_visible(ctx->bars_ok[i], 0U);
            set_visible(ctx->bars_warn[i], 0U);
        }
        ctx->rem_img[0] = create_img(root, IMG_SM_0, 135, 209);
        ctx->rem_img[1] = create_img(root, IMG_SM_0, 145, 209);
        create_img(root, IMG_S_LBL, 156, 212);

        /* NEXT> preview strip (x=6..166, y=230..256) with ALL 6 CRT digits pixel-aligned! */
        create_rect(root, &g_style_panel,     6, 230, 160, 26);
        create_rect(root, &g_style_crt_green, 6, 230,   3, 26);
        create_img(root, IMG_NEXT_LBL, 14, 236);
        static const int16_t next_xs[6] = { 76, 87, 98, 116, 127, 138 };
        for (int i = 0; i < 6; i++) {
            ctx->next_img[i] = create_img(root, IMG_SM_0, next_xs[i], 236);
        }

        /* Bottom CRT navigation buttons [ < ] and [ > ] (y=264..306) */
        ctx->btn_prev = create_crt_img_button(root, &g_style_key,  8, 264, 74, 42, IMG_NAV_PREV);
        ctx->btn_next = create_crt_img_button(root, &g_style_key, 90, 264, 74, 42, IMG_NAV_NEXT);
        wire_tactile_button(ctx->btn_prev, on_prev_click);
        wire_tactile_button(ctx->btn_next, on_next_click);
    }

    refresh_ui();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery_ui((uint32_t)us[0x3eU]);
}

/* ============================================================================
 * Band 9 Active AMS Lifecycle (app_ops) — matches band9_pomodoro.c exactly!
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
    stop_active_timer();
    g_pending_rebuild = 0U;
    F(GUI_ObjClean)(app->root);
    F(memset)(ctx, 0, (uint32_t)sizeof(tp_ctx_t));
    init_dirty_cache(ctx);

    /* Permanent immutable clickable stage inside app->root (NEVER mutated or given callbacks at runtime!) */
    void *stage = F(lv_obj_create)(app->root);
    ctx->stage = stage;
    F(lv_obj_add_style)(stage, &g_style_bg, 0U);
    F(lv_obj_set_pos)(stage, 0, 0);
    F(lv_obj_set_size)(stage, 172, 320);
    F(lv_obj_clear_flag)(stage, LV_FLAG_SCROLLABLE);
    F(lv_obj_add_flag)(stage, LV_FLAG_CLICKABLE);
    F(lv_obj_set_scrollbar_mode)(stage, 0U);

    /* Enforce keypad grace expiry on re-entry after notification/screen-off */
    const totp_cfg_t *cfg = get_cfg();
    F(ADL_GetRtcTime)(&g_rtc);
    check_keypad_grace_expired(cfg, rtc_to_unix_utc(cfg));

    build_stage_screen();
    return app->root;
}

static void app_on_start(ams_app_t *app) {
    (void)app;
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->stage) return;

    g_pending_rebuild = 0U;
    const totp_cfg_t *cfg = get_cfg();
    F(ADL_GetRtcTime)(&g_rtc);
    check_keypad_grace_expired(cfg, rtc_to_unix_utc(cfg));
    refresh_ui();
    const uint8_t *us = F(USER_GetState)();
    if (us) update_battery_ui((uint32_t)us[0x3eU]);

    if (!ctx->timer) {
        ctx->timer = F(lv_timer_create)(on_timer_cb, 150U, NULL);
    }
}

static void app_on_stop(ams_app_t *app) {
    (void)app;
    stop_active_timer();
    g_pending_rebuild = 0U;
    g_last_press_key = 0U;
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    enforce_background_lock();
}

static void *app_on_destroy(ams_app_t *app) {
    stop_active_timer();
    g_pending_rebuild = 0U;
    g_last_press_key = 0U;
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    /* Preserve unlocked session across notification overlays while auto_lock_sec > 0 and unexpired!
     * Always wipes immediately when auto_lock_sec == 0, deadline expired, or dlmodule_cleanup() runs. */
    enforce_background_lock();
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
    g_last_press_key = 0U;
    g_pending_rebuild = 0U;
    g_selected_acc = 0U;
    g_fail_count = 0U;
    g_cooldown_until_utc = 0U;
    g_pin_err_flag = 0U;
    lock_and_wipe_vault();
    const totp_cfg_t *cfg = get_cfg();
    const tp_img_table_t *imgs = get_imgs();
    F(UX_DialWfGetName)(cfg->ams_name);
    F(UX_DialWfGetTitle)(cfg->title);
    F(UX_DialWfGetThumbnail)(&imgs->dsc[IMG_PREVIEW]);
    return F(AMS_AppRegister)(&g_app_info);
}

__attribute__((visibility("default"), used))
int dlmodule_cleanup(void) {
    lock_and_wipe_vault();
    return F(AMS_AppUninstall)(&g_app_info);
}
