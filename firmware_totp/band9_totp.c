/*
 * Band 9 Active Native ARMv8-M Offline 2FA Authenticator (RFC 6238 TOTP) v2
 * Target: Xiaomi Smart Band 9 Active (N69 / Actions ATS3085E, Cortex-M33 Thumb-2)
 * License: GPL-3.0
 *
 * Uses ONLY the 42 hardware-verified Band 9 Active RTOS/AMS/LVGL symbols:
 *   - Terminal Hacker CRT Verde P1 visual theme with Layout B stacked 2x giant 5x9 digits (36x52)
 *   - Optional PIN Vault Protection (4..8 digits, flexible length hidden from lock screen):
 *       * Seeds encrypted in flash via PBKDF2-HMAC-SHA256 + HMAC-SHA256 CTR + Encrypt-then-MAC
 *       * PIN is NEVER stored on the band; secrets are decrypted into volatile RAM only on unlock
 *       * Zero timers & zero crypto/TOTP work while locked (0% background battery impact)
 *       * Configurable RTC auto-lock timeout (0s = immediate lock on screen sleep, or 30s..600s)
 *       * Manual [LCK] header tap + progressive wrong-PIN cooldown (2s/4s/8s/15s) + volatile RAM wipe
 *   - Pure C RFC 6238 TOTP with HMAC-SHA1 (algo=0) and HMAC-SHA256 (algo=1)
 *   - Up to 8 accounts per watchface slot (ID 78), switched via tactile [ < ] / [ > ] buttons
 *   - Self-verifying UTC timestamp from hardware RTC (normalizes year & cross-checks wday)
 *   - Pure 32-bit unsigned arithmetic, strict alignment (-mno-unaligned-access),
 *     static .bss crypto scratch (<160B stack), 0 PLT, 0 JUMP_SLOT.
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
 * 74 Resource Sprites (resolved from companion resource.so)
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
extern const uint8_t tp_pin_bg_map[];
extern const uint8_t tp_key_0_map[],  tp_key_1_map[],  tp_key_2_map[],  tp_key_3_map[],  tp_key_4_map[];
extern const uint8_t tp_key_5_map[],  tp_key_6_map[],  tp_key_7_map[],  tp_key_8_map[],  tp_key_9_map[];
extern const uint8_t tp_key_del_map[];
extern const uint8_t tp_key_ok_map[];
extern const uint8_t tp_pin_msg_prompt_map[];
extern const uint8_t tp_pin_msg_err_map[];
extern const uint8_t tp_pin_msg_wait_map[];
extern const uint8_t tp_btn_lock_map[];
extern const uint8_t tp_pdig_0_map[], tp_pdig_1_map[], tp_pdig_2_map[], tp_pdig_3_map[], tp_pdig_4_map[];
extern const uint8_t tp_pdig_5_map[], tp_pdig_6_map[], tp_pdig_7_map[], tp_pdig_8_map[], tp_pdig_9_map[];
extern const uint8_t tp_cover_bg_map[];
extern const uint8_t tp_btn_unlock_map[];

enum {
    IMG_BG             = 0,
    IMG_PREVIEW        = 1,
    IMG_BIG_0          = 2,   /* 2..11  (36x52) CRT green stacked digits */
    IMG_WARN_0         = 12,  /* 12..21 (36x52) CRT red <=5s digits */
    IMG_SM_0           = 22,  /* 22..31 (10x14) small CRT clock/batt/rem/next */
    IMG_ACC_0          = 32,  /* 32..39 (156x30) account prompt banners */
    IMG_BTN_PREV       = 40,  /* 72x40 [ < ] */
    IMG_BTN_NEXT       = 41,  /* 72x40 [ > ] */
    IMG_BATT_0         = 42,  /* low (24x14) */
    IMG_BATT_1         = 43,  /* mid (24x14) */
    IMG_BATT_2         = 44,  /* hi  (24x14) */
    IMG_PIN_BG         = 45,  /* 172x320 full-screen keypad background */
    IMG_KEY_0          = 46,  /* 46..55 (54x69) full-screen keypad digits 0..9 */
    IMG_KEY_DEL        = 56,  /* 54x69 DEL */
    IMG_KEY_OK         = 57,  /* 54x69 OK */
    IMG_PIN_MSG_PROMPT = 58,  /* 156x16 DIGITE PIN (4-8) */
    IMG_PIN_MSG_ERR    = 59,  /* 156x16 ERR: PIN INVALIDO */
    IMG_PIN_MSG_WAIT   = 60,  /* 156x16 AGUARDE: */
    IMG_BTN_LOCK       = 61,  /* 36x19 [LCK] manual lock button */
    IMG_PDIG_0         = 62,  /* 62..71 (14x22) crisp last-typed PIN digit echo */
    IMG_COVER_BG       = 72,  /* 172x320 VAULT LOCKED idle cover background */
    IMG_BTN_UNLOCK     = 73,  /* 152x64 [ DESBLOQUEAR ] CTA button */
    IMG_COUNT          = 74
};

#define LV_IMG_HDR(w, h)  (25U | ((uint32_t)(w) << 10) | ((uint32_t)(h) << 21))

typedef struct {
    uint32_t     magic;       /* "IDT9" = 0x39544449 */
    uint32_t     count;       /* 74 */
    lv_img_dsc_t dsc[IMG_COUNT];
} tp_img_table_t;

__attribute__((aligned(4), used, visibility("hidden")))
const tp_img_table_t g_imgs = {
    .magic = 0x39544449U,
    .count = IMG_COUNT,
    .dsc = {
        { LV_IMG_HDR(172, 320), 0U, tp_bg_map },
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
        { LV_IMG_HDR(156,  30), 0U, tp_acc_0_map },
        { LV_IMG_HDR(156,  30), 0U, tp_acc_1_map },
        { LV_IMG_HDR(156,  30), 0U, tp_acc_2_map },
        { LV_IMG_HDR(156,  30), 0U, tp_acc_3_map },
        { LV_IMG_HDR(156,  30), 0U, tp_acc_4_map },
        { LV_IMG_HDR(156,  30), 0U, tp_acc_5_map },
        { LV_IMG_HDR(156,  30), 0U, tp_acc_6_map },
        { LV_IMG_HDR(156,  30), 0U, tp_acc_7_map },
        { LV_IMG_HDR(72,   40), 0U, tp_btn_prev_map },
        { LV_IMG_HDR(72,   40), 0U, tp_btn_next_map },
        { LV_IMG_HDR(24,   14), 0U, tp_batt_0_map },
        { LV_IMG_HDR(24,   14), 0U, tp_batt_1_map },
        { LV_IMG_HDR(24,   14), 0U, tp_batt_2_map },
        { LV_IMG_HDR(172, 320), 0U, tp_pin_bg_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_0_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_1_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_2_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_3_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_4_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_5_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_6_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_7_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_8_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_9_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_del_map },
        { LV_IMG_HDR(54,   69), 0U, tp_key_ok_map },
        { LV_IMG_HDR(156,  16), 0U, tp_pin_msg_prompt_map },
        { LV_IMG_HDR(156,  16), 0U, tp_pin_msg_err_map },
        { LV_IMG_HDR(156,  16), 0U, tp_pin_msg_wait_map },
        { LV_IMG_HDR(36,   19), 0U, tp_btn_lock_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_0_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_1_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_2_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_3_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_4_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_5_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_6_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_7_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_8_map },
        { LV_IMG_HDR(14,   22), 0U, tp_pdig_9_map },
        { LV_IMG_HDR(172, 320), 0U, tp_cover_bg_map },
        { LV_IMG_HDR(152,  64), 0U, tp_btn_unlock_map },
    }
};

static inline const tp_img_table_t *get_imgs(void) {
    const tp_img_table_t *p = &g_imgs;
    __asm__("" : "+r"(p));
    return p;
}

/* ============================================================================
 * Patchable Config Block "WFT9" v2 (648 bytes = 0x288, strictly 4-byte aligned)
 * ============================================================================ */

#define TOTP_MAX_ACCOUNTS      8U
#define TOTP_ALGO_SHA1         0U
#define TOTP_ALGO_SHA256       1U
#define TOTP_FLAG_PIN_LOCKED   1U
#define TOTP_PIN_MIN_LEN       4U
#define TOTP_PIN_MAX_LEN       8U
#define TOTP_PAYLOAD_BYTES     (TOTP_MAX_ACCOUNTS * 68U) /* 544B = 17 * 32B */

typedef struct {
    uint8_t  secret[64]; /* +0x00: raw secret bytes (or encrypted when FLAG_PIN_LOCKED) */
    uint8_t  secret_len; /* +0x40: 1..64 */
    uint8_t  algo;       /* +0x41: 0=SHA1, 1=SHA256 */
    uint8_t  period;     /* +0x42: 30 or 60 */
    uint8_t  digits;     /* +0x43: 6 */
} totp_account_t;        /* 68 bytes */

typedef struct {
    uint32_t       magic;                        /* +0x00: "WFT9" = 0x39544657 */
    uint32_t       version;                      /* +0x04: 2 */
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
    totp_account_t accounts[TOTP_MAX_ACCOUNTS];  /* +0x68..0x287: 544 bytes (plain or encrypted) */
} totp_cfg_t;

__attribute__((aligned(4), used, visibility("hidden")))
const totp_cfg_t g_cfg = {
    .magic          = 0x39544657U,
    .version        = 2U,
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
    uint32_t h[8];
    uint8_t  buf[64];
    uint32_t buf_len;
    uint32_t total_len;
} sha256_ctx_t;

typedef struct {
    uint32_t     w[80];
    uint8_t      block[128];   /* single-shot SHA-1 / HMAC-SHA1/256 scratch */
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
} tp_crypto_scratch_t;

typedef struct {
    void *root_cont;
    void *totp_layer;
    void *cover_layer;         /* VAULT LOCKED idle cover + [ DESBLOQUEAR ] CTA */
    void *pin_layer;           /* Full-screen 3x4 keypad (54x69 keys) */

    /* Shared header widgets (visible on cover_layer & totp_layer; hidden during full-screen keypad) */
    void *clk_img[4];
    void *batt_img[3];
    void *batt_icon;

    /* TOTP unlocked layer widgets */
    void *bg_img;
    void *btn_lock;
    void *acc_img;
    void *code_img[6];
    void *next_img[6];
    void *rem_img[2];
    void *bars_ok[12];
    void *bars_warn[12];
    void *btn_prev;
    void *btn_next;

    /* VAULT LOCKED cover layer widgets */
    void *cover_bg;
    void *btn_unlock;

    /* Full-screen PIN keypad layer widgets */
    void *pin_bg;
    void *pin_slots_off[TOTP_PIN_MAX_LEN];
    void *pin_dots[TOTP_PIN_MAX_LEN];
    void *pin_echo_img;        /* 14x22 crisp last-typed digit preview in top strip */
    void *pin_msg_img;
    void *cd_img[2];
    void *key_flash;           /* translucent bright phosphor highlight on pressed key */

    void *timer;

    int32_t  last_clk_min;
    int32_t  last_clk_hour;
    int32_t  last_batt;
    uint32_t header_vis;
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
    int32_t  last_pin_msg;
    int32_t  last_cd_sec;
} tp_ctx_t;

static rtc_time_t          g_rtc;
static tp_crypto_scratch_t g_crypto;
static totp_account_t      g_dec_accounts[TOTP_MAX_ACCOUNTS]; /* decrypted ONLY in RAM while unlocked */
static uint32_t            g_unlocked = 0U;
static uint32_t            g_keypad_open = 0U;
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
static tp_lv_style_t       g_style_crt_green;
static tp_lv_style_t       g_style_crt_red;
static tp_lv_style_t       g_style_pin_off;
static tp_lv_style_t       g_style_pin_on;
static tp_lv_style_t       g_style_key_flash;
static uint32_t            g_styles_ready = 0U;
static uint32_t            g_suppress_click = 0U;

/* RGB565 palette matching Terminal Hacker CRT Verde P1 */
#define RGB565_BG         0x0040U /* #030A05 */
#define RGB565_CRT_GREEN  0x3FF1U /* #39FF88 */
#define RGB565_CRT_RED    0xFA2CU /* #FF4766 */
#define RGB565_PIN_OFF    0x0923U /* #0E2618 */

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

/* Streaming HMAC-SHA256 for keys <= 64 bytes with up to 2 message chunks */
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

/* PBKDF2-HMAC-SHA256 (dkLen = 32 bytes -> block index 1 only) with RFC 2898 ipad/opad midstate cache (2x faster!) */
static void pbkdf2_hmac_sha256_32(
    const uint8_t *pwd, uint32_t pwd_len,
    const uint8_t salt[16], uint32_t iters,
    uint8_t out32[32]
) {
    if (iters < 1U) iters = 1U;
    if (iters > 16384U) iters = 16384U;
    if (pwd_len > 64U) pwd_len = 64U;

    /* Precompute SHA-256 midstates after compressing 64B ipad and 64B opad ONCE */
    uint32_t ipad_h[8], opad_h[8];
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

    /* U_1 = HMAC(pwd, salt[16] || be32(1)) */
    for (uint32_t i = 0U; i < 16U; i++) g_crypto.tmp_in[i] = salt[i];
    store_be32(g_crypto.tmp_in + 16U, 1U);
    hmac_sha256_2(pwd, pwd_len, g_crypto.tmp_in, 20U, NULL, 0U, g_crypto.u_buf);
    for (uint32_t i = 0U; i < 32U; i++) g_crypto.t_buf[i] = g_crypto.u_buf[i];

    /* Pre-pad constant 32-byte tail block (total_len = 64 + 32 = 96B = 768 bits) */
    uint8_t blk[64];
    for (uint32_t i = 32U; i < 64U; i++) blk[i] = 0U;
    blk[32] = 0x80U;
    blk[62] = 0x03U; /* 768 = 0x0300 */
    blk[63] = 0x00U;

    for (uint32_t it = 1U; it < iters; it++) {
        /* Inner: ipad_h + u_buf[32] */
        for (uint32_t i = 0U; i < 8U; i++) g_crypto.sctx.h[i] = ipad_h[i];
        for (uint32_t i = 0U; i < 32U; i++) blk[i] = g_crypto.u_buf[i];
        sha256_compress(&g_crypto.sctx, blk);
        for (uint32_t i = 0U; i < 8U; i++) store_be32(blk + i * 4U, g_crypto.sctx.h[i]);

        /* Outer: opad_h + inner[32] */
        for (uint32_t i = 0U; i < 8U; i++) g_crypto.sctx.h[i] = opad_h[i];
        sha256_compress(&g_crypto.sctx, blk);
        for (uint32_t i = 0U; i < 8U; i++) store_be32(g_crypto.u_buf + i * 4U, g_crypto.sctx.h[i]);

        for (uint32_t i = 0U; i < 32U; i++) {
            g_crypto.t_buf[i] ^= g_crypto.u_buf[i];
        }
    }
    for (uint32_t i = 0U; i < 32U; i++) out32[i] = g_crypto.t_buf[i];
    secure_zero((volatile uint8_t *)ipad_h, (uint32_t)sizeof(ipad_h));
    secure_zero((volatile uint8_t *)opad_h, (uint32_t)sizeof(opad_h));
    secure_zero((volatile uint8_t *)blk, (uint32_t)sizeof(blk));
}

/*
 * Verifies PIN via Encrypt-then-MAC (constant-time 16-byte tag check) and decrypts all 544B
 * of account data into g_dec_accounts in RAM only. Always wipes intermediate keys from .bss.
 */
static uint32_t verify_and_decrypt_vault(const totp_cfg_t *cfg, const uint8_t *pin, uint32_t pin_len) {
    static const uint8_t lbl_enc[13] = { 'B','9','T','O','T','P','-','E','N','C','-','v','2' };
    static const uint8_t lbl_mac[13] = { 'B','9','T','O','T','P','-','M','A','C','-','v','2' };

    uint32_t iters = (uint32_t)cfg->kdf_iterations;
    if (iters < 1U) iters = 2048U;

    pbkdf2_hmac_sha256_32(pin, pin_len, cfg->salt, iters, g_crypto.master_key);
    hmac_sha256_2(g_crypto.master_key, 32U, lbl_enc, 13U, NULL, 0U, g_crypto.enc_key);
    hmac_sha256_2(g_crypto.master_key, 32U, lbl_mac, 13U, NULL, 0U, g_crypto.mac_key);

    /* AAD = salt[16] || account_count[1] || auto_lock_sec_le[2] || kdf_iterations_le[2] (21B) */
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

    /* Decrypt 544B (17 * 32B) into g_dec_accounts via HMAC-SHA256 CTR stream */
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

static void stop_active_timer(void) {
    if (g_ctx && g_ctx->timer) {
        F(lv_timer_del)(g_ctx->timer);
        g_ctx->timer = NULL;
    }
}

static void on_timer_cb(void *timer);

static void ensure_timer_running(void) {
    if (g_ctx && !g_ctx->timer) {
        g_ctx->timer = F(lv_timer_create)(on_timer_cb, 1000U, NULL);
    }
}

static void lock_and_wipe_vault(void) {
    g_unlocked = 0U;
    g_keypad_open = 0U;
    g_unlock_start_utc = 0U;
    g_unlock_deadline_utc = 0U;
    g_pin_len = 0U;
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    secure_zero(g_pin_buf, TOTP_PIN_MAX_LEN);
    secure_zero((volatile uint8_t *)g_dec_accounts, (uint32_t)sizeof(g_dec_accounts));
    secure_zero((volatile uint8_t *)&g_crypto, (uint32_t)sizeof(g_crypto));
}

/* ============================================================================
 * LVGL Style & Widget Helpers
 * ============================================================================ */

static void set_visible(void *obj, uint32_t vis) {
    if (!obj) return;
    if (vis) F(lv_obj_clear_flag)(obj, 1U);
    else     F(lv_obj_add_flag)(obj, 1U);
}

static void init_rect_style_opa(tp_lv_style_t *st, uint32_t rgb565, uint32_t opa, int32_t radius) {
    F(lv_style_init)(st);
    F(lv_style_set_bg_color)(st, rgb565);
    F(lv_style_set_bg_opa)(st, opa);
    F(lv_style_set_border_width)(st, 0);
    F(lv_style_set_radius)(st, radius);
    F(lv_style_set_pad_top)(st, 0);
    F(lv_style_set_pad_bottom)(st, 0);
    F(lv_style_set_pad_left)(st, 0);
    F(lv_style_set_pad_right)(st, 0);
}

static void init_styles(void) {
    if (g_styles_ready) return;
    init_rect_style_opa(&g_style_bg,        RGB565_BG,        255U, 0);
    init_rect_style_opa(&g_style_crt_green, RGB565_CRT_GREEN, 255U, 1);
    init_rect_style_opa(&g_style_crt_red,   RGB565_CRT_RED,   255U, 1);
    init_rect_style_opa(&g_style_pin_off,   RGB565_PIN_OFF,   255U, 1);
    init_rect_style_opa(&g_style_pin_on,    RGB565_CRT_GREEN, 255U, 2);
    init_rect_style_opa(&g_style_key_flash, RGB565_CRT_GREEN, 150U, 8);
    g_styles_ready = 1U;
}

static void deinit_styles(void) {
    if (!g_styles_ready) return;
    F(lv_style_reset)(&g_style_bg);
    F(lv_style_reset)(&g_style_crt_green);
    F(lv_style_reset)(&g_style_crt_red);
    F(lv_style_reset)(&g_style_pin_off);
    F(lv_style_reset)(&g_style_pin_on);
    F(lv_style_reset)(&g_style_key_flash);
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
    F(lv_obj_clear_flag)(obj, 2U); /* Non-clickable so long-press passes through */
    F(lv_obj_set_pos)(obj, x, y);
    F(lv_obj_set_size)(obj, w, h);
    F(lv_obj_set_scrollbar_mode)(obj, 0U);
    return obj;
}

static void init_dirty_cache(tp_ctx_t *ctx) {
    ctx->last_clk_min  = -1;
    ctx->last_clk_hour = -1;
    ctx->last_batt     = -1;
    ctx->header_vis    = 1U;
    ctx->last_acc      = -1;
    ctx->have_counter  = 0U;
    ctx->last_warn     = -1;
    ctx->last_rem      = -1;
    ctx->last_bars     = -1;
    ctx->last_pin_msg  = -1;
    ctx->last_cd_sec   = -1;
    for (int i = 0; i < 6; i++) {
        ctx->last_code_digits[i] = -1;
        ctx->last_next_digits[i] = -1;
    }
    ctx->last_rem_digits[0] = -1;
    ctx->last_rem_digits[1] = -1;
}

/* ============================================================================
 * UI Refresh: Header, Locked PIN Screen & Unlocked Stacked CRT TOTP Screen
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

    uint32_t hv = ctx->header_vis;
    set_visible(ctx->batt_img[0], (hv && b100 != 0U) ? 1U : 0U);
    if (b100 != 0U) safe_img_set_src(ctx->batt_img[0], &imgs->dsc[IMG_SM_0 + b100]);
    set_visible(ctx->batt_img[1], (hv && pct >= 10U) ? 1U : 0U);
    if (pct >= 10U) safe_img_set_src(ctx->batt_img[1], &imgs->dsc[IMG_SM_0 + b10]);
    set_visible(ctx->batt_img[2], hv);
    safe_img_set_src(ctx->batt_img[2], &imgs->dsc[IMG_SM_0 + b1]);

    uint32_t icon_idx = (pct <= 20U) ? IMG_BATT_0 : ((pct <= 60U) ? IMG_BATT_1 : IMG_BATT_2);
    set_visible(ctx->batt_icon, hv);
    safe_img_set_src(ctx->batt_icon, &imgs->dsc[icon_idx]);
}

static void set_header_visible(uint32_t vis) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->root_cont) return;
    if (ctx->header_vis == vis) return;
    ctx->header_vis = vis;
    for (int i = 0; i < 4; i++) {
        set_visible(ctx->clk_img[i], vis);
    }
    if (!vis) {
        for (int i = 0; i < 3; i++) set_visible(ctx->batt_img[i], 0U);
        set_visible(ctx->batt_icon, 0U);
    } else {
        int32_t prev = ctx->last_batt;
        ctx->last_batt = -1;
        if (prev >= 0) {
            update_battery_ui((uint32_t)prev);
        } else {
            const uint8_t *us = F(USER_GetState)();
            if (us) update_battery_ui((uint32_t)us[0x3eU]);
        }
    }
}

static void update_header_clock(void) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->root_cont) return;
    const tp_img_table_t *imgs = get_imgs();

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
    /* Guard against backwards RTC adjustment */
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

static void refresh_pin_ui(uint32_t now_utc) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->pin_layer) return;
    const tp_img_table_t *imgs = get_imgs();

    /* Expire last-digit reveal after ~1s (or if RTC jumped backwards) */
    if (g_pin_reveal_active != 0U) {
        if (g_pin_len == 0U || now_utc >= g_pin_reveal_deadline_utc || now_utc + 10U < g_pin_reveal_deadline_utc) {
            g_pin_reveal_active = 0U;
            g_pin_reveal_deadline_utc = 0U;
        }
    }

    uint32_t cd = cooldown_remaining_sec(now_utc);
    uint32_t typing_mode = (cd == 0U && g_pin_err_flag == 0U && g_pin_len > 0U) ? 1U : 0U;
    uint32_t show_echo   = (typing_mode != 0U && g_pin_reveal_active != 0U) ? 1U : 0U;
    uint32_t echo_idx    = show_echo ? (g_pin_len - 1U) : TOTP_PIN_MAX_LEN;

    for (uint32_t i = 0U; i < TOTP_PIN_MAX_LEN; i++) {
        set_visible(ctx->pin_slots_off[i], typing_mode);
        uint32_t show_dot = (typing_mode && i < g_pin_len && i != echo_idx) ? 1U : 0U;
        set_visible(ctx->pin_dots[i], show_dot);
    }

    if (show_echo && ctx->pin_echo_img) {
        uint8_t ch = g_pin_buf[echo_idx];
        uint32_t dig = (ch >= '0' && ch <= '9') ? (uint32_t)(ch - '0') : 0U;
        int32_t ex = 12 + (int32_t)(echo_idx * 19U);
        F(lv_obj_set_pos)(ctx->pin_echo_img, ex, 3);
        safe_img_set_src(ctx->pin_echo_img, &imgs->dsc[IMG_PDIG_0 + dig]);
        set_visible(ctx->pin_echo_img, 1U);
    } else if (ctx->pin_echo_img) {
        set_visible(ctx->pin_echo_img, 0U);
    }

    if (typing_mode) {
        set_visible(ctx->pin_msg_img, 0U);
        ctx->last_cd_sec = -1;
        set_visible(ctx->cd_img[0], 0U);
        set_visible(ctx->cd_img[1], 0U);
    } else {
        set_visible(ctx->pin_msg_img, 1U);
        int32_t msg_idx;
        if (cd > 0U) {
            msg_idx = (int32_t)IMG_PIN_MSG_WAIT;
        } else if (g_pin_err_flag != 0U) {
            msg_idx = (int32_t)IMG_PIN_MSG_ERR;
        } else {
            msg_idx = (int32_t)IMG_PIN_MSG_PROMPT;
        }
        if (msg_idx != ctx->last_pin_msg) {
            ctx->last_pin_msg = msg_idx;
            safe_img_set_src(ctx->pin_msg_img, &imgs->dsc[msg_idx]);
        }
        if (cd > 0U) {
            if (cd > 99U) cd = 99U;
            if ((int32_t)cd != ctx->last_cd_sec) {
                ctx->last_cd_sec = (int32_t)cd;
                safe_img_set_src(ctx->cd_img[0], &imgs->dsc[IMG_SM_0 + (cd / 10U)]);
                safe_img_set_src(ctx->cd_img[1], &imgs->dsc[IMG_SM_0 + (cd % 10U)]);
            }
            set_visible(ctx->cd_img[0], 1U);
            set_visible(ctx->cd_img[1], 1U);
        } else {
            ctx->last_cd_sec = -1;
            set_visible(ctx->cd_img[0], 0U);
            set_visible(ctx->cd_img[1], 0U);
        }
    }

    if (cd > 0U || show_echo) {
        ensure_timer_running();
    } else {
        /* Zero timers while locked and idle (0% background battery drain!) */
        stop_active_timer();
    }
}

static void sync_layer_visibility(const totp_cfg_t *cfg) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx) return;
    uint32_t open   = is_vault_open(cfg);
    uint32_t keypad = (!open && g_keypad_open != 0U) ? 1U : 0U;
    uint32_t cover  = (!open && !keypad) ? 1U : 0U;

    if (ctx->cover_layer) set_visible(ctx->cover_layer, cover);
    if (ctx->pin_layer)   set_visible(ctx->pin_layer,   keypad);
    if (ctx->totp_layer)  set_visible(ctx->totp_layer,  open);
    set_header_visible(keypad ? 0U : 1U);

    if (!open && ctx->totp_layer) {
        /* Reset cached digits so stale code sprites are never shown on next unlock */
        ctx->have_counter = 0U;
        ctx->last_acc = -1;
        for (int i = 0; i < 6; i++) {
            ctx->last_code_digits[i] = -1;
            ctx->last_next_digits[i] = -1;
        }
    }
}

static void check_auto_lock_expired(const totp_cfg_t *cfg, uint32_t now_utc) {
    if (!is_pin_protected(cfg) || g_unlocked == 0U) return;
    if (cfg->auto_lock_sec == 0U) return; /* 0s mode locks on app_on_stop */
    if (now_utc >= g_unlock_deadline_utc || now_utc < g_unlock_start_utc) {
        g_pin_err_flag = 0U;
        lock_and_wipe_vault();
    }
}

static void refresh_ui(void) {
    tp_ctx_t *ctx = g_ctx;
    if (!ctx || !ctx->root_cont) return;
    const totp_cfg_t *cfg = get_cfg();
    const tp_img_table_t *imgs = get_imgs();

    F(ADL_GetRtcTime)(&g_rtc);
    update_header_clock();
    uint32_t unix_utc = rtc_to_unix_utc(cfg);

    /* Enforce RTC auto-lock timeout BEFORE computing or rendering any TOTP code */
    check_auto_lock_expired(cfg, unix_utc);
    sync_layer_visibility(cfg);

    if (!is_vault_open(cfg)) {
        /* Locked state: ZERO TOTP/HMAC work; idle cover has ZERO timers! */
        if (g_keypad_open != 0U) {
            refresh_pin_ui(unix_utc);
        } else {
            stop_active_timer();
        }
        return;
    }

    /* Unlocked state: compute TOTP from RAM-decrypted accounts (or plain cfg if no PIN) */
    const totp_account_t *acct_src = is_pin_protected(cfg) ? g_dec_accounts : cfg->accounts;
    uint32_t count = cfg->account_count;
    if (count < 1U) count = 1U;
    if (count > TOTP_MAX_ACCOUNTS) count = TOTP_MAX_ACCOUNTS;
    if (g_selected_acc >= count) g_selected_acc = 0U;

    if ((int32_t)g_selected_acc != ctx->last_acc) {
        ctx->last_acc = (int32_t)g_selected_acc;
        ctx->have_counter = 0U;
        safe_img_set_src(ctx->acc_img, &imgs->dsc[IMG_ACC_0 + g_selected_acc]);
    }

    const totp_account_t *acc = &acct_src[g_selected_acc];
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
            if ((int32_t)nd[i] != ctx->last_next_digits[i]) {
                ctx->last_next_digits[i] = (int32_t)nd[i];
                safe_img_set_src(ctx->next_img[i], &imgs->dsc[IMG_SM_0 + nd[i]]);
            }
        }
        for (int i = 0; i < 6; i++) ctx->last_code_digits[i] = -1;
    }

    /* Giant stacked 2x CRT digits (switches phosphor green -> alert red at <=5s) */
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

    /* Remaining seconds + 12-segment ASCII CRT progress bar */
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
 * LVGL Timer, Tactile Navigation & PIN Keypad Callbacks
 * ============================================================================ */

static void on_timer_cb(void *timer) {
    (void)timer;
    refresh_ui();
}

static void hide_key_flash(void) {
    if (g_ctx && g_ctx->key_flash) {
        set_visible(g_ctx->key_flash, 0U);
    }
}

static void show_key_flash_at(int32_t x, int32_t y) {
    if (g_ctx && g_ctx->key_flash) {
        F(lv_obj_set_pos)(g_ctx->key_flash, x, y);
        set_visible(g_ctx->key_flash, 1U);
    }
}

static void on_btn_press(void *evt) {
    (void)evt;
    g_suppress_click = 0U;
}

static void on_key_release(void *evt) {
    (void)evt;
    hide_key_flash();
}

static void on_root_long_press(void *evt) {
    if (!evt) return;
    uint32_t code = F(lv_event_get_code)(evt);
    if (code == 5U) { /* LV_EVENT_LONG_PRESSED -> open watchface carousel */
        g_suppress_click = 1U;
        hide_key_flash();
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
    refresh_ui();
}

static void on_unlock_cover_click(void *evt) {
    (void)evt;
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg)) return;
    g_keypad_open = 1U;
    g_pin_err_flag = 0U;
    g_pin_len = 0U;
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    secure_zero(g_pin_buf, TOTP_PIN_MAX_LEN);
    refresh_ui();
}

static void handle_pin_digit(uint8_t ascii_digit) {
    hide_key_flash();
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg) || g_keypad_open == 0U) return;

    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    if (cooldown_remaining_sec(now_utc) > 0U) {
        refresh_pin_ui(now_utc);
        return;
    }

    g_pin_err_flag = 0U;
    if (g_pin_len < TOTP_PIN_MAX_LEN) {
        g_pin_buf[g_pin_len++] = ascii_digit;
        g_pin_reveal_active = 1U;
        g_pin_reveal_deadline_utc = now_utc + 1U;
    }
    refresh_pin_ui(now_utc);
}

/* Full-screen 3x4 keypad positions: cols x=2, 59, 116 (w=54); rows y=31, 103, 175, 247 (h=69) */
static void on_press_k1(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at(  2,  31); }
static void on_press_k2(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at( 59,  31); }
static void on_press_k3(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at(116,  31); }
static void on_press_k4(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at(  2, 103); }
static void on_press_k5(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at( 59, 103); }
static void on_press_k6(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at(116, 103); }
static void on_press_k7(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at(  2, 175); }
static void on_press_k8(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at( 59, 175); }
static void on_press_k9(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at(116, 175); }
static void on_press_del(void *e)  { (void)e; g_suppress_click = 0U; show_key_flash_at(  2, 247); }
static void on_press_k0(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at( 59, 247); }
static void on_press_ok(void *e)   { (void)e; g_suppress_click = 0U; show_key_flash_at(116, 247); }

static void on_key_0(void *e) { (void)e; handle_pin_digit('0'); }
static void on_key_1(void *e) { (void)e; handle_pin_digit('1'); }
static void on_key_2(void *e) { (void)e; handle_pin_digit('2'); }
static void on_key_3(void *e) { (void)e; handle_pin_digit('3'); }
static void on_key_4(void *e) { (void)e; handle_pin_digit('4'); }
static void on_key_5(void *e) { (void)e; handle_pin_digit('5'); }
static void on_key_6(void *e) { (void)e; handle_pin_digit('6'); }
static void on_key_7(void *e) { (void)e; handle_pin_digit('7'); }
static void on_key_8(void *e) { (void)e; handle_pin_digit('8'); }
static void on_key_9(void *e) { (void)e; handle_pin_digit('9'); }

static void on_key_del(void *evt) {
    (void)evt;
    hide_key_flash();
    if (g_suppress_click) { g_suppress_click = 0U; return; }
    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg) || g_keypad_open == 0U) return;

    F(ADL_GetRtcTime)(&g_rtc);
    uint32_t now_utc = rtc_to_unix_utc(cfg);
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    if (g_pin_len > 0U) {
        g_pin_len--;
        g_pin_buf[g_pin_len] = 0U;
        g_pin_err_flag = 0U;
        refresh_pin_ui(now_utc);
    } else if (cooldown_remaining_sec(now_utc) == 0U) {
        /* DEL when empty returns cleanly to the VAULT LOCKED cover */
        g_pin_err_flag = 0U;
        g_keypad_open = 0U;
        refresh_ui();
    } else {
        refresh_pin_ui(now_utc);
    }
}

static void on_key_ok(void *evt) {
    (void)evt;
    hide_key_flash();
    if (g_suppress_click) { g_suppress_click = 0U; return; }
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
    if (g_pin_len < TOTP_PIN_MIN_LEN) {
        g_pin_err_flag = 1U;
        refresh_pin_ui(now_utc);
        return;
    }

    uint32_t ok = verify_and_decrypt_vault(cfg, g_pin_buf, g_pin_len);
    g_pin_len = 0U;
    secure_zero(g_pin_buf, TOTP_PIN_MAX_LEN);

    if (ok) {
        g_unlocked = 1U;
        g_keypad_open = 0U;
        g_fail_count = 0U;
        g_pin_err_flag = 0U;
        g_cooldown_until_utc = 0U;
        g_unlock_start_utc = now_utc;
        g_unlock_deadline_utc = (cfg->auto_lock_sec > 0U) ? (now_utc + (uint32_t)cfg->auto_lock_sec) : 0U;
        refresh_ui();
        ensure_timer_running();
    } else {
        g_fail_count++;
        uint32_t penalty;
        if (g_fail_count == 1U)      penalty = 2U;
        else if (g_fail_count == 2U) penalty = 4U;
        else if (g_fail_count == 3U) penalty = 8U;
        else                         penalty = 15U;
        g_cooldown_until_utc = now_utc + penalty;
        g_pin_err_flag = 1U;
        refresh_pin_ui(now_utc);
    }
}

static void wire_tactile_button(void *btn, void (*click_cb)(void *)) {
    if (!btn) return;
    F(lv_obj_add_flag)(btn, 2U); /* LV_OBJ_FLAG_CLICKABLE */
    F(lv_obj_add_event_cb)(btn, on_btn_press, 1U, NULL);       /* LV_EVENT_PRESSED */
    F(lv_obj_add_event_cb)(btn, on_root_long_press, 5U, NULL); /* LV_EVENT_LONG_PRESSED -> dial */
    F(lv_obj_add_event_cb)(btn, click_cb, 7U, NULL);           /* LV_EVENT_CLICKED */
}

static void wire_pin_key(void *btn, void (*press_cb)(void *), void (*click_cb)(void *)) {
    if (!btn) return;
    F(lv_obj_add_flag)(btn, 2U); /* LV_OBJ_FLAG_CLICKABLE */
    F(lv_obj_add_event_cb)(btn, press_cb, 1U, NULL);           /* LV_EVENT_PRESSED -> instant green flash */
    F(lv_obj_add_event_cb)(btn, on_key_release, 3U, NULL);     /* LV_EVENT_PRESS_LOST */
    F(lv_obj_add_event_cb)(btn, on_root_long_press, 5U, NULL); /* LV_EVENT_LONG_PRESSED -> dial */
    F(lv_obj_add_event_cb)(btn, click_cb, 7U, NULL);           /* LV_EVENT_CLICKED */
    F(lv_obj_add_event_cb)(btn, on_key_release, 8U, NULL);     /* LV_EVENT_RELEASED */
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

static void *create_layer_container(void *parent) {
    void *layer = F(lv_obj_create)(parent);
    if (!layer) return NULL;
    F(lv_obj_add_style)(layer, &g_style_bg, 0U);
    F(lv_obj_set_pos)(layer, 0, 0);
    F(lv_obj_set_size)(layer, 172, 320);
    F(lv_obj_add_flag)(layer, 2U);
    F(lv_obj_set_scrollbar_mode)(layer, 0U);
    F(lv_obj_add_event_cb)(layer, on_root_long_press, 5U, NULL);
    return layer;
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
    F(GUI_ObjClean)(app->root);
    F(memset)(ctx, 0, (uint32_t)sizeof(tp_ctx_t));
    init_dirty_cache(ctx);

    const totp_cfg_t *cfg = get_cfg();

    void *root = F(lv_obj_create)(app->root);
    ctx->root_cont = root;
    F(lv_obj_add_style)(root, &g_style_bg, 0U);
    F(lv_obj_set_size)(root, 172, 320);
    F(lv_obj_add_flag)(root, 2U);
    F(lv_obj_set_scrollbar_mode)(root, 0U);
    F(lv_obj_add_event_cb)(root, on_root_long_press, 5U, NULL);

    /* ---------- 1. Unlocked TOTP Layer (Layout B: Stacked 2x CRT Verde P1) ---------- */
    void *tlayer = create_layer_container(root);
    ctx->totp_layer = tlayer;
    ctx->bg_img = create_img(tlayer, IMG_BG, 0, 0);

    if (is_pin_protected(cfg)) {
        ctx->btn_lock = create_img(tlayer, IMG_BTN_LOCK, 58, 3);
        wire_tactile_button(ctx->btn_lock, on_lock_click);
    }

    /* Account terminal prompt banner (156x30 at x=8, y=35) - tapping advances account */
    ctx->acc_img = create_img(tlayer, IMG_ACC_0, 8, 35);
    wire_tactile_button(ctx->acc_img, on_next_click);

    /* Giant stacked 2x CRT 5x9 digits (36x52): Row 1 y=80, Row 2 y=142 */
    static const int16_t code_xs[6] = { 18, 68, 118,  18, 68, 118 };
    static const int16_t code_ys[6] = { 80, 80,  80, 142, 142, 142 };
    for (int i = 0; i < 6; i++) {
        ctx->code_img[i] = create_img(tlayer, IMG_BIG_0, code_xs[i], code_ys[i]);
    }

    /* 12-segment ASCII CRT progress bar (x=14..131, y=212, 7x9 pitch 10) */
    for (int i = 0; i < 12; i++) {
        int32_t bx = 14 + i * 10;
        ctx->bars_ok[i]   = create_rect(tlayer, &g_style_crt_green, bx, 212, 7, 9);
        ctx->bars_warn[i] = create_rect(tlayer, &g_style_crt_red,   bx, 212, 7, 9);
        set_visible(ctx->bars_ok[i], 0U);
        set_visible(ctx->bars_warn[i], 0U);
    }

    /* Remaining seconds digits (x=137, 148, y=210; 'S' baked in bg at x=160) */
    ctx->rem_img[0] = create_img(tlayer, IMG_SM_0, 137, 210);
    ctx->rem_img[1] = create_img(tlayer, IMG_SM_0, 148, 210);

    /* Next-window code preview ("NEXT>" baked in bg at x=15, y=240) */
    static const int16_t next_xs[6] = { 64, 75, 86, 104, 115, 126 };
    for (int i = 0; i < 6; i++) {
        ctx->next_img[i] = create_img(tlayer, IMG_SM_0, next_xs[i], 237);
    }

    /* 2 Tactile Terminal Navigation Buttons (72x40 at y=266) */
    ctx->btn_prev = create_img(tlayer, IMG_BTN_PREV, 10, 266);
    ctx->btn_next = create_img(tlayer, IMG_BTN_NEXT, 90, 266);
    wire_tactile_button(ctx->btn_prev, on_prev_click);
    wire_tactile_button(ctx->btn_next, on_next_click);

    /* ---------- 2. VAULT LOCKED Idle Cover + Full-Screen 3x4 PIN Keypad (54x69 keys!) ---------- */
    if (is_pin_protected(cfg)) {
        /* 2A. Idle VAULT LOCKED cover (zero accidental keypad presses!) */
        void *clayer = create_layer_container(root);
        ctx->cover_layer = clayer;
        ctx->cover_bg    = create_img(clayer, IMG_COVER_BG, 0, 0);
        ctx->btn_unlock  = create_img(clayer, IMG_BTN_UNLOCK, 10, 236);
        wire_tactile_button(ctx->btn_unlock, on_unlock_cover_click);

        /* 2B. Full-screen 3x4 PIN keypad layer (top 29px strip + 286px giant keypad!) */
        void *player = create_layer_container(root);
        ctx->pin_layer = player;
        ctx->pin_bg = create_img(player, IMG_PIN_BG, 0, 0);

        /* 8 PIN slots inside top strip y=0..28 (pitch 19: x=12..159) */
        for (uint32_t i = 0U; i < TOTP_PIN_MAX_LEN; i++) {
            int32_t sx = 12 + (int32_t)(i * 19U);
            ctx->pin_slots_off[i] = create_rect(player, &g_style_pin_off, sx + 1, 22, 12, 2);
            ctx->pin_dots[i]      = create_rect(player, &g_style_pin_on,  sx + 1,  8, 12, 12);
            set_visible(ctx->pin_slots_off[i], 0U);
            set_visible(ctx->pin_dots[i], 0U);
        }
        ctx->pin_echo_img = create_img(player, IMG_PDIG_0, 12, 3);
        set_visible(ctx->pin_echo_img, 0U);

        /* Status message + 2-digit cooldown counter in top strip (y=6..22) */
        ctx->pin_msg_img = create_img(player, IMG_PIN_MSG_PROMPT, 8, 6);
        ctx->cd_img[0]   = create_img(player, IMG_SM_0, 134, 7);
        ctx->cd_img[1]   = create_img(player, IMG_SM_0, 145, 7);
        set_visible(ctx->cd_img[0], 0U);
        set_visible(ctx->cd_img[1], 0U);

        /* Full-screen 3x4 keypad (54x69 keys: cols x=2,59,116; rows y=31,103,175,247) */
        wire_pin_key(create_img(player, IMG_KEY_0 + 1U,   2,  31), on_press_k1,  on_key_1);
        wire_pin_key(create_img(player, IMG_KEY_0 + 2U,  59,  31), on_press_k2,  on_key_2);
        wire_pin_key(create_img(player, IMG_KEY_0 + 3U, 116,  31), on_press_k3,  on_key_3);

        wire_pin_key(create_img(player, IMG_KEY_0 + 4U,   2, 103), on_press_k4,  on_key_4);
        wire_pin_key(create_img(player, IMG_KEY_0 + 5U,  59, 103), on_press_k5,  on_key_5);
        wire_pin_key(create_img(player, IMG_KEY_0 + 6U, 116, 103), on_press_k6,  on_key_6);

        wire_pin_key(create_img(player, IMG_KEY_0 + 7U,   2, 175), on_press_k7,  on_key_7);
        wire_pin_key(create_img(player, IMG_KEY_0 + 8U,  59, 175), on_press_k8,  on_key_8);
        wire_pin_key(create_img(player, IMG_KEY_0 + 9U, 116, 175), on_press_k9,  on_key_9);

        wire_pin_key(create_img(player, IMG_KEY_DEL,      2, 247), on_press_del, on_key_del);
        wire_pin_key(create_img(player, IMG_KEY_0 + 0U,  59, 247), on_press_k0,  on_key_0);
        wire_pin_key(create_img(player, IMG_KEY_OK,     116, 247), on_press_ok,  on_key_ok);

        /* Reusable bright phosphor press highlight overlay (non-clickable, sits above keys) */
        ctx->key_flash = create_rect(player, &g_style_key_flash, 2, 31, 54, 69);
        set_visible(ctx->key_flash, 0U);
    }

    /* ---------- 3. Shared Compact Top Header Clock & Battery (y=6, above both layers) ---------- */
    ctx->clk_img[0] = create_img(root, IMG_SM_0, 12, 6);
    ctx->clk_img[1] = create_img(root, IMG_SM_0, 22, 6);
    ctx->clk_img[2] = create_img(root, IMG_SM_0, 36, 6);
    ctx->clk_img[3] = create_img(root, IMG_SM_0, 46, 6);

    ctx->batt_img[0] = create_img(root, IMG_SM_0,  96, 6);
    ctx->batt_img[1] = create_img(root, IMG_SM_0, 106, 6);
    ctx->batt_img[2] = create_img(root, IMG_SM_0, 116, 6);
    ctx->batt_icon   = create_img(root, IMG_BATT_2, 138, 6);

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

    const totp_cfg_t *cfg = get_cfg();
    if (is_vault_open(cfg)) {
        ensure_timer_running();
    }
    /* When locked (and not in active cooldown), refresh_pin_ui already guarantees 0 timers! */
}

static void app_on_stop(ams_app_t *app) {
    (void)app;
    stop_active_timer();
    hide_key_flash();
    g_keypad_open = 0U;
    g_pin_len = 0U;
    g_pin_reveal_active = 0U;
    g_pin_reveal_deadline_utc = 0U;
    secure_zero(g_pin_buf, TOTP_PIN_MAX_LEN);
    const totp_cfg_t *cfg = get_cfg();
    /* auto_lock_sec == 0 -> lock & wipe volatile RAM immediately when screen turns off! */
    if (is_pin_protected(cfg) && cfg->auto_lock_sec == 0U && g_unlocked != 0U) {
        g_pin_err_flag = 0U;
        lock_and_wipe_vault();
    }
}

static void *app_on_destroy(ams_app_t *app) {
    stop_active_timer();
    lock_and_wipe_vault();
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
