package com.pimentel.band9uploader.n69

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.pimentel.band9uploader.features.TotpVault
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-Kotlin packager for the Band 9 Active Offline 2FA (TOTP) ARMv8-M mini-app v2
 * (`assets/band9_totp_app.so`, compiled from `firmware_totp/band9_totp.c`).
 *
 * Visual identity: Terminal Hacker CRT Verde P1 (#39FF88) with Layout B stacked 2x giant 5x9 digits,
 * interactive 3x4 terminal PIN keypad, manual [LCK] header action, and a leak-free VAULT LOCKED
 * carousel thumbnail (124x222) whenever PIN encryption is active.
 */
object TotpAppBuilder {

    const val ASSET_NAME = "band9_totp_app.so"
    const val DEFAULT_FACE_ID = 78
    const val SPRITE_COUNT = 74

    private const val MAGIC_WFT9 = 0x39544657 // "WFT9"
    private const val WFT9_VERSION = 2
    private const val WFT9_SIZE = 0x288
    private const val MAGIC_IDT9 = 0x39544449 // "IDT9"

    // Terminal Hacker CRT Verde P1 palette
    private const val COL_BG = 0xFF030A05.toInt()
    private const val COL_SCANLINE = 0xFF020603.toInt()
    private const val COL_PANEL = 0xFF06160C.toInt()
    private const val COL_BORDER = 0xFF166135.toInt()
    private const val COL_BORDER_HI = 0xFF28A85C.toInt()
    private const val COL_INK = 0xFF39FF88.toInt()
    private const val COL_CORE = 0xFFD8FFE8.toInt()
    private const val COL_GLOW = 0xFF0B4222.toInt()
    private const val COL_DIM = 0xFF1D7A45.toInt()
    private const val COL_SLOT_OFF = 0xFF0E2618.toInt()
    private const val COL_WARN_INK = 0xFFFF4766.toInt()
    private const val COL_WARN_CORE = 0xFFFFE0E6.toInt()
    private const val COL_WARN_GLOW = 0xFF4C0519.toInt()

    data class Spec(val name: String, val w: Int, val h: Int, val maxColors: Int)

    val SPRITE_SPECS: List<Spec> = buildList {
        add(Spec("tp_bg", 172, 320, 32))
        add(Spec("tp_preview", 124, 222, 64))
        for (d in 0..9) add(Spec("tp_big_$d", 36, 52, 16))
        for (d in 0..9) add(Spec("tp_warn_$d", 36, 52, 16))
        for (d in 0..9) add(Spec("tp_sm_$d", 10, 14, 16))
        for (i in 0 until TotpVault.MAX_ACCOUNTS) add(Spec("tp_acc_$i", 156, 30, 32))
        add(Spec("tp_btn_prev", 72, 40, 16))
        add(Spec("tp_btn_next", 72, 40, 16))
        for (b in 0..2) add(Spec("tp_batt_$b", 24, 14, 16))
        add(Spec("tp_pin_bg", 172, 320, 32))
        for (d in 0..9) add(Spec("tp_key_$d", 54, 69, 16))
        add(Spec("tp_key_del", 54, 69, 16))
        add(Spec("tp_key_ok", 54, 69, 16))
        add(Spec("tp_pin_msg_prompt", 156, 16, 16))
        add(Spec("tp_pin_msg_err", 156, 16, 16))
        add(Spec("tp_pin_msg_wait", 156, 16, 16))
        add(Spec("tp_btn_lock", 36, 19, 16))
        for (d in 0..9) add(Spec("tp_pdig_$d", 14, 22, 16))
        add(Spec("tp_cover_bg", 172, 320, 32))
        add(Spec("tp_btn_unlock", 152, 64, 16))
    }

    data class PackedAccount(
        val secret: ByteArray,
        val algo: Int = TotpVault.ALGO_SHA1,
        val period: Int = 30,
    )

    private val FONT_5X7 = mapOf(
        'A' to listOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'B' to listOf("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        'C' to listOf("01111", "10000", "10000", "10000", "10000", "10000", "01111"),
        'D' to listOf("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
        'E' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'F' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
        'G' to listOf("01111", "10000", "10000", "10111", "10001", "10001", "01110"),
        'H' to listOf("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
        'I' to listOf("11111", "00100", "00100", "00100", "00100", "00100", "11111"),
        'K' to listOf("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
        'L' to listOf("10000", "10000", "10000", "10000", "10000", "10000", "11111"),
        'M' to listOf("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
        'N' to listOf("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
        'O' to listOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'P' to listOf("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        'R' to listOf("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        'S' to listOf("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'T' to listOf("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'U' to listOf("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
        'V' to listOf("10001", "10001", "10001", "10001", "10001", "01010", "00100"),
        'W' to listOf("10001", "10001", "10001", "10101", "10101", "11011", "10001"),
        'X' to listOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
        'Y' to listOf("10001", "10001", "01010", "00100", "00100", "00100", "00100"),
        '0' to listOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to listOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to listOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        '4' to listOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '8' to listOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '<' to listOf("00010", "00100", "01000", "10000", "01000", "00100", "00010"),
        '>' to listOf("01000", "00100", "00010", "00001", "00010", "00100", "01000"),
        '[' to listOf("01110", "01000", "01000", "01000", "01000", "01000", "01110"),
        ']' to listOf("01110", "00010", "00010", "00010", "00010", "00010", "01110"),
        '(' to listOf("00010", "00100", "01000", "01000", "01000", "00100", "00010"),
        ')' to listOf("01000", "00100", "00010", "00010", "00010", "00100", "01000"),
        '%' to listOf("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
        ':' to listOf("00", "00", "11", "00", "11", "00", "00"),
        '-' to listOf("0000", "0000", "0000", "1111", "0000", "0000", "0000"),
        '_' to listOf("00000", "00000", "00000", "00000", "00000", "00000", "11111"),
        '*' to listOf("00000", "10101", "01110", "11111", "01110", "10101", "00000"),
        ' ' to listOf("000", "000", "000", "000", "000", "000", "000"),
    )

    /** Builds a complete N69 `.bin` for the user's configured TOTP accounts & PIN lock settings. */
    fun buildBinary(
        context: Context,
        accounts: List<TotpVault.Account>,
        lockSettings: TotpVault.LockSettings = TotpVault.LockSettings(),
        faceId: Int = DEFAULT_FACE_ID,
        timeZone: TimeZone = TimeZone.getDefault(),
        nowMs: Long = System.currentTimeMillis(),
    ): ByteArray {
        require(accounts.isNotEmpty()) { "Adicione ao menos 1 conta 2FA antes de instalar." }
        require(TotpVault.isValidPin(lockSettings.pin)) {
            "PIN deve ter entre ${TotpVault.PIN_MIN_LEN} e ${TotpVault.PIN_MAX_LEN} dígitos."
        }
        val activeAccounts = accounts.take(TotpVault.MAX_ACCOUNTS)
        val template = context.assets.open(ASSET_NAME).use { it.readBytes() }
        val bitmaps = renderAllBitmaps(activeAccounts, lockSettings.isPinEnabled, nowMs)

        // Unused account banner slots and (when unlocked) unused PIN sprites become tiny 2x2 blobs!
        val placeholderBlob = N69ElfFace.encodeIndexedCf25(IntArray(4), maxColors = 2, padTo = 2)
        val encoded = SPRITE_SPECS.map { spec ->
            val bmp = bitmaps[spec.name]
            if (bmp == null) {
                N69CleanRoomBuilder.EncodedSprite(spec.name, 2, 2, placeholderBlob)
            } else {
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                val blob = N69ElfFace.encodeIndexedCf25(px, maxColors = spec.maxColors, padTo = 2)
                N69CleanRoomBuilder.EncodedSprite(spec.name, bmp.width, bmp.height, blob)
            }
        }
        bitmaps.values.forEach { if (!it.isRecycled) it.recycle() }

        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        val utcOffsetSec = timeZone.getOffset(nowMs) / 1000
        val fallbackYear = cal.get(Calendar.YEAR)

        val packed = activeAccounts.map { acc ->
            PackedAccount(
                secret = acc.normalizedSecretForHmac(),
                algo = acc.algo,
                period = acc.period,
            )
        }
        return buildFromEncodedSprites(
            template = template,
            sprites = encoded,
            accounts = packed,
            utcOffsetSec = utcOffsetSec,
            fallbackYear = fallbackYear,
            faceId = faceId,
            lockSettings = lockSettings,
        )
    }

    /** Pure-JVM testable packager (zero Android dependencies). */
    fun buildFromEncodedSprites(
        template: ByteArray,
        sprites: List<N69CleanRoomBuilder.EncodedSprite>,
        accounts: List<PackedAccount>,
        utcOffsetSec: Int,
        fallbackYear: Int = 2026,
        faceId: Int = DEFAULT_FACE_ID,
        title: String = "2FA Auth",
        lockSettings: TotpVault.LockSettings = TotpVault.LockSettings(),
        explicitSalt16: ByteArray? = null,
    ): ByteArray {
        require(sprites.size == SPRITE_COUNT) {
            "Esperados $SPRITE_COUNT sprites no 2FA, recebidos ${sprites.size}."
        }
        require(accounts.isNotEmpty() && accounts.size <= TotpVault.MAX_ACCOUNTS) {
            "Número de contas 2FA deve estar entre 1 e ${TotpVault.MAX_ACCOUNTS}."
        }
        require(TotpVault.isValidPin(lockSettings.pin)) {
            "PIN deve ter entre ${TotpVault.PIN_MIN_LEN} e ${TotpVault.PIN_MAX_LEN} dígitos."
        }
        val safeFaceId = faceId.coerceIn(10, 99)
        val out = template.copyOf()
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        // 1. Patch WFT9 v2 config block (0x288 bytes)
        val cfgOff = findAlignedU32Pair(out, MAGIC_WFT9, WFT9_VERSION)
        require(cfgOff >= 0 && cfgOff + WFT9_SIZE <= out.size) {
            "Bloco WFT9 v$WFT9_VERSION não encontrado em $ASSET_NAME."
        }
        val amsBytes = String.format(Locale.ROOT, "dial_%02d", safeFaceId).toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x08, cfgOff + 0x18)
        System.arraycopy(amsBytes, 0, out, cfgOff + 0x08, minOf(amsBytes.size, 15))

        val titleBytes = title.take(31).toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x18, cfgOff + 0x38)
        System.arraycopy(titleBytes, 0, out, cfgOff + 0x18, titleBytes.size)

        val pinEnabled = lockSettings.isPinEnabled
        val safeAutoLock = if (pinEnabled) TotpVault.normalizeAutoLockSec(lockSettings.autoLockSec) else 0
        val safeKdfIters = if (pinEnabled) lockSettings.kdfIterations.coerceIn(1, 16384) else 0

        bb.putInt(cfgOff + 0x38, utcOffsetSec)
        bb.putShort(cfgOff + 0x3C, fallbackYear.coerceIn(2020, 2099).toShort())
        out[cfgOff + 0x3E] = accounts.size.toByte()
        out[cfgOff + 0x3F] = (if (pinEnabled) 1 else 0).toByte()
        bb.putShort(cfgOff + 0x40, safeAutoLock.toShort())
        bb.putShort(cfgOff + 0x42, safeKdfIters.toShort())
        out.fill(0, cfgOff + 0x44, cfgOff + 0x48)

        // Assemble canonical 544B accounts payload
        val payload = ByteArray(TotpVault.VAULT_PAYLOAD_BYTES)
        for (i in accounts.indices) {
            val acc = accounts[i]
            require(acc.secret.isNotEmpty() && acc.secret.size <= 64) {
                "Tamanho de segredo inválido na conta #$i: ${acc.secret.size}B"
            }
            val base = i * 68
            System.arraycopy(acc.secret, 0, payload, base, acc.secret.size)
            payload[base + 64] = acc.secret.size.toByte()
            payload[base + 65] = (if (acc.algo == TotpVault.ALGO_SHA256) 1 else 0).toByte()
            payload[base + 66] = (if (acc.period == 60) 60 else 30).toByte()
            payload[base + 67] = 6
        }

        if (pinEnabled) {
            val salt = explicitSalt16 ?: TotpVault.generateRandomSalt16()
            require(salt.size == 16) { "Salt deve ter 16 bytes." }
            val enc = TotpVault.encryptVaultPayload(
                plaintext544 = payload,
                pin = lockSettings.pin,
                salt16 = salt,
                accountCount = accounts.size,
                autoLockSec = safeAutoLock,
                kdfIterations = safeKdfIters,
            )
            System.arraycopy(salt, 0, out, cfgOff + 0x48, 16)
            System.arraycopy(enc.authTag16, 0, out, cfgOff + 0x58, 16)
            System.arraycopy(enc.ciphertext, 0, out, cfgOff + 0x68, TotpVault.VAULT_PAYLOAD_BYTES)
        } else {
            out.fill(0, cfgOff + 0x48, cfgOff + 0x68)
            System.arraycopy(payload, 0, out, cfgOff + 0x68, TotpVault.VAULT_PAYLOAD_BYTES)
        }

        // 2. Patch IDT9 62-entry LVGL descriptor table
        val idbOff = findAlignedU32Pair(out, MAGIC_IDT9, SPRITE_COUNT)
        require(idbOff >= 0 && idbOff + 8 + SPRITE_COUNT * 12 <= out.size) {
            "Tabela IDT9 ($SPRITE_COUNT sprites) não encontrada em $ASSET_NAME."
        }
        val dscBase = idbOff + 8
        for (i in sprites.indices) {
            val sp = sprites[i]
            val hdr = 25 or (sp.width shl 10) or (sp.height shl 21)
            bb.putInt(dscBase + i * 12, hdr)
            bb.putInt(dscBase + i * 12 + 4, sp.cf25Blob.size)
        }

        val resSo = N69CleanRoomBuilder.buildCleanResourceSo(sprites)
        return N69CleanRoomBuilder.buildN69Container(out, resSo, safeFaceId)
    }

    // =========================================================================
    // Terminal Hacker CRT Verde P1 Sprite Renderers (172x320)
    // =========================================================================

    private fun renderAllBitmaps(
        accounts: List<TotpVault.Account>,
        pinEnabled: Boolean,
        nowMs: Long,
    ): Map<String, Bitmap> {
        val map = LinkedHashMap<String, Bitmap>()
        val bg = renderUnlockedBackground()
        map["tp_bg"] = bg

        for (d in 0..9) {
            map["tp_big_$d"] = DigitRenderers.renderTimeDigit(
                style = WatchfaceThemes.DigitStyle.CRT_MONO,
                digit = d,
                ink = COL_INK,
                inkCore = COL_CORE,
                shadow = COL_GLOW,
                ghostAll = false,
                width = 36,
                height = 52,
            )
            map["tp_warn_$d"] = DigitRenderers.renderTimeDigit(
                style = WatchfaceThemes.DigitStyle.CRT_MONO,
                digit = d,
                ink = COL_WARN_INK,
                inkCore = COL_WARN_CORE,
                shadow = COL_WARN_GLOW,
                ghostAll = false,
                width = 36,
                height = 52,
            )
            map["tp_sm_$d"] = DigitRenderers.renderDateDigit(
                style = WatchfaceThemes.DigitStyle.CRT_MONO,
                digit = d,
                ink = COL_INK,
                shadow = COL_GLOW,
            )
        }

        for (i in accounts.indices) {
            map["tp_acc_$i"] = renderAccountBanner(accounts[i], i, accounts.size)
        }

        map["tp_btn_prev"] = renderCrtNavButton("[ < ]")
        map["tp_btn_next"] = renderCrtNavButton("[ > ]")
        map["tp_batt_0"] = renderBattIcon(level = 2, fillCol = COL_WARN_INK)
        map["tp_batt_1"] = renderBattIcon(level = 5, fillCol = 0xFFFFB000.toInt())
        map["tp_batt_2"] = renderBattIcon(level = 9, fillCol = COL_INK)

        if (pinEnabled) {
            map["tp_pin_bg"] = renderPinBackground()
            for (d in 0..9) {
                map["tp_key_$d"] = renderPinKey(d.toString(), keyStyle = 0)
                map["tp_pdig_$d"] = renderPinEchoDigit(d)
            }
            map["tp_key_del"] = renderPinKey("DEL", keyStyle = 1)
            map["tp_key_ok"] = renderPinKey("OK", keyStyle = 2)
            map["tp_pin_msg_prompt"] = renderPinMsgBanner("DIGITE PIN (4-8)", COL_DIM)
            map["tp_pin_msg_err"] = renderPinMsgBanner("ERR: PIN INVALIDO", COL_WARN_INK)
            map["tp_pin_msg_wait"] = renderPinMsgBanner("AGUARDE:", COL_WARN_INK, alignLeft = true)
            map["tp_btn_lock"] = renderLockHeaderButton()
            map["tp_cover_bg"] = renderLockCoverBackground()
            map["tp_btn_unlock"] = renderUnlockCoverButton()
            map["tp_preview"] = renderLockedCarouselPreview()
        } else {
            map["tp_preview"] = renderUnlockedCarouselPreview(bg, map, accounts[0], nowMs)
        }

        return map
    }

    private fun drawCrtBaseWithHeader(bmp: Bitmap, showLockedLabel: Boolean) {
        val c = Canvas(bmp)
        c.drawColor(COL_BG)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        // Subtle CRT horizontal scanlines every 4px
        p.color = COL_SCANLINE
        var y = 2
        while (y < bmp.height) {
            c.drawRect(0f, y.toFloat(), bmp.width.toFloat(), (y + 2).toFloat(), p)
            y += 4
        }

        // Compact top header bar (y=0..24) + phosphor bottom rule
        p.color = 0xFF05120A.toInt()
        c.drawRect(0f, 0f, 172f, 23f, p)
        p.color = COL_BORDER
        c.drawRect(6f, 23f, 166f, 24f, p)

        // Clock colon (between x=22..32 and x=36..46 at y=6..20) + '%' (x=128)
        p.color = COL_INK
        c.drawRect(33f, 9f, 35f, 11f, p)
        c.drawRect(33f, 15f, 35f, 17f, p)
        drawPixelText(bmp, "%", 128, 9, COL_DIM, scale = 1)

        if (showLockedLabel) {
            drawPixelText(bmp, "LOCK", 64, 9, COL_DIM, scale = 1)
        }
    }

    private fun renderUnlockedBackground(): Bitmap {
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        drawCrtBaseWithHeader(bmp, showLockedLabel = false)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        // Bordered CRT code frame (x=6..166, y=70..202) for stacked 2x giant digits
        p.color = COL_PANEL
        c.drawRoundRect(RectF(6f, 70f, 166f, 202f), 5f, 5f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = COL_BORDER
        c.drawRoundRect(RectF(6.5f, 70.5f, 165.5f, 201.5f), 5f, 5f, p)

        // Embedded frame tag "TOTP 2X" cutting top border
        p.style = Paint.Style.FILL
        p.color = COL_BG
        c.drawRect(14f, 66f, 64f, 75f, p)
        drawPixelText(bmp, "TOTP 2X", 17, 67, COL_DIM, scale = 1)

        // ASCII progress bar brackets '[' and ']' + 12 dim slots (x=14 + i*10, y=212, 7x9)
        drawPixelText(bmp, "[", 6, 213, COL_DIM, scale = 1)
        p.color = COL_SLOT_OFF
        for (i in 0 until 12) {
            val bx = 14 + i * 10
            c.drawRect(bx.toFloat(), 212f, (bx + 7).toFloat(), 221f, p)
        }
        drawPixelText(bmp, "]", 131, 213, COL_DIM, scale = 1)
        drawPixelText(bmp, "S", 160, 214, COL_DIM, scale = 1)

        // NEXT> strip (x=8..164, y=232..256) with left phosphor accent bar
        p.color = COL_PANEL
        c.drawRect(8f, 232f, 164f, 256f, p)
        p.color = COL_INK
        c.drawRect(8f, 232f, 10f, 256f, p)
        drawPixelText(bmp, "NEXT>", 16, 241, COL_DIM, scale = 1)

        return bmp
    }

    /** Full-screen keypad background: slim 29px top PIN strip + 291px dark CRT canvas for 54x69 keys. */
    private fun renderPinBackground(): Bitmap {
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(COL_BG)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        // Subtle CRT scanlines
        p.color = COL_SCANLINE
        var y = 2
        while (y < bmp.height) {
            c.drawRect(0f, y.toFloat(), bmp.width.toFloat(), (y + 2).toFloat(), p)
            y += 4
        }

        // Top PIN/status strip (y=0..28)
        p.color = 0xFF041008.toInt()
        c.drawRect(0f, 0f, 172f, 28f, p)
        p.color = COL_BORDER_HI
        c.drawRect(0f, 28f, 172f, 29f, p)
        return bmp
    }

    /** Clean VAULT LOCKED idle cover shown until the user taps [ DESBLOQUEAR ] (zero accidental key presses). */
    private fun renderLockCoverBackground(): Bitmap {
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        drawCrtBaseWithHeader(bmp, showLockedLabel = true)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        // Centered terminal vault frame (x=10..162, y=42..220)
        p.color = COL_PANEL
        c.drawRoundRect(RectF(10f, 42f, 162f, 220f), 8f, 8f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.5f
        p.color = COL_BORDER_HI
        c.drawRoundRect(RectF(10.75f, 42.75f, 161.25f, 219.25f), 8f, 8f, p)

        // Glowing geometric padlock
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = COL_INK
        c.drawArc(RectF(68f, 64f, 104f, 102f), 180f, 180f, false, p)
        c.drawLine(68f, 82f, 68f, 94f, p)
        c.drawLine(104f, 82f, 104f, 94f, p)
        p.style = Paint.Style.FILL
        p.color = 0xFF0A2414.toInt()
        c.drawRoundRect(RectF(56f, 94f, 116f, 134f), 5f, 5f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = COL_INK
        c.drawRoundRect(RectF(56f, 94f, 116f, 134f), 5f, 5f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(86f, 113f, 5f, p)

        val t1 = "VAULT LOCKED"
        drawPixelText(bmp, t1, (172 - textWidth(t1, 1)) / 2, 152, COL_INK, scale = 1)
        val t2 = "PBKDF2 - 2FA"
        drawPixelText(bmp, t2, (172 - textWidth(t2, 1)) / 2, 174, COL_DIM, scale = 1)
        val t3 = "*** ***"
        drawPixelText(bmp, t3, (172 - textWidth(t3, 1)) / 2, 194, COL_CORE, scale = 1)
        return bmp
    }

    /** Big 152x64 [ DESBLOQUEAR ] CTA button on the VAULT LOCKED cover. */
    private fun renderUnlockCoverButton(): Bitmap {
        val bmp = Bitmap.createBitmap(152, 64, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL; color = 0xFF0E341D.toInt() }
        c.drawRoundRect(RectF(0f, 0f, 152f, 64f), 10f, 10f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = COL_INK
        c.drawRoundRect(RectF(1f, 1f, 151f, 63f), 9f, 9f, p)

        val tp = Paint().apply {
            isAntiAlias = true
            color = COL_CORE
            textSize = 15f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = tp.fontMetrics
        val baseline = 32f - (fm.ascent + fm.descent) / 2f
        c.drawText("DESBLOQUEAR", 76f, baseline, tp)
        return bmp
    }

    private fun renderAccountBanner(account: TotpVault.Account, idx: Int, total: Int): Bitmap {
        val bmp = Bitmap.createBitmap(156, 30, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(COL_BG)

        val namePaint = Paint().apply {
            isAntiAlias = true
            color = COL_INK
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val tagPaint = Paint().apply {
            isAntiAlias = true
            color = COL_DIM
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        val pageTag = "[${idx + 1}/$total]"
        val rawLabel = "$ " + account.displayTitle().lowercase(Locale.ROOT)
        val label = ellipsize(rawLabel, namePaint, 114f)
        c.drawText(label, 2f, 20f, namePaint)
        c.drawText(pageTag, 154f, 19f, tagPaint)

        // Crisp terminal block cursor right after account name
        val curX = (2f + namePaint.measureText(label) + 3f).coerceAtMost(118f)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = COL_INK }
        c.drawRect(curX, 9f, curX + 5f, 21f, p)
        return bmp
    }

    private fun renderCrtNavButton(label: String): Bitmap {
        val bmp = Bitmap.createBitmap(72, 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = COL_PANEL }
        c.drawRoundRect(RectF(0f, 0f, 72f, 40f), 4f, 4f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.5f
        p.color = COL_BORDER_HI
        c.drawRoundRect(RectF(1f, 1f, 71f, 39f), 4f, 4f, p)

        val tp = Paint().apply {
            isAntiAlias = true
            color = COL_INK
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = tp.fontMetrics
        val baseline = 20f - (fm.ascent + fm.descent) / 2f
        c.drawText(label, 36f, baseline, tp)
        return bmp
    }

    /** Full-screen 54x69 keypad key (keyStyle: 0=digit, 1=DEL, 2=OK). */
    private fun renderPinKey(label: String, keyStyle: Int): Bitmap {
        val bmp = Bitmap.createBitmap(54, 69, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val fillCol = when (keyStyle) {
            2 -> 0xFF0E341D.toInt()
            1 -> 0xFF1F0C12.toInt()
            else -> 0xFF071B0F.toInt()
        }
        val strokeCol = when (keyStyle) {
            2 -> COL_INK
            1 -> 0xFF9F2D45.toInt()
            else -> COL_BORDER_HI
        }
        val textCol = when (keyStyle) {
            2 -> COL_CORE
            1 -> 0xFFFDA4AF.toInt()
            else -> COL_CORE
        }
        val p = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL; color = fillCol }
        c.drawRoundRect(RectF(0f, 0f, 54f, 69f), 9f, 9f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = if (keyStyle == 2) 2f else 1.5f
        p.color = strokeCol
        c.drawRoundRect(RectF(1f, 1f, 53f, 68f), 8f, 8f, p)

        val tp = Paint().apply {
            isAntiAlias = true
            color = textCol
            textSize = if (keyStyle == 0) 34f else 17f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = tp.fontMetrics
        val baseline = 34.5f - (fm.ascent + fm.descent) / 2f
        c.drawText(label, 27f, baseline, tp)
        return bmp
    }

    /** Crisp 14x22 bright white-green digit shown briefly in the top strip right after tapping a key. */
    private fun renderPinEchoDigit(d: Int): Bitmap {
        val bmp = Bitmap.createBitmap(14, 22, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF041008.toInt())
        val tp = Paint().apply {
            isAntiAlias = true
            color = COL_CORE
            textSize = 20f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = tp.fontMetrics
        val baseline = 11f - (fm.ascent + fm.descent) / 2f
        c.drawText(d.toString(), 7f, baseline, tp)
        return bmp
    }

    private fun renderPinMsgBanner(text: String, color: Int, alignLeft: Boolean = false): Bitmap {
        val bmp = Bitmap.createBitmap(156, 16, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF041008.toInt())
        val tw = textWidth(text, 1)
        val x = if (alignLeft) 4 else ((156 - tw) / 2).coerceAtLeast(2)
        drawPixelText(bmp, text, x, 4, color, scale = 1)
        return bmp
    }

    private fun renderLockHeaderButton(): Bitmap {
        val bmp = Bitmap.createBitmap(36, 19, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = COL_PANEL }
        c.drawRoundRect(RectF(0f, 0f, 36f, 19f), 3f, 3f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = COL_BORDER_HI
        c.drawRoundRect(RectF(0.5f, 0.5f, 35.5f, 18.5f), 3f, 3f, p)
        val tw = textWidth("LCK", 1)
        drawPixelText(bmp, "LCK", (36 - tw) / 2, 6, COL_INK, scale = 1)
        return bmp
    }

    /** Leak-free 124x222 carousel thumbnail shown whenever PIN protection is active (zero accounts/codes!). */
    private fun renderLockedCarouselPreview(): Bitmap {
        val full = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        drawCrtBaseWithHeader(full, showLockedLabel = true)
        val c = Canvas(full)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        drawPixelText(full, "> 2FA_VAULT", 14, 48, COL_DIM, scale = 1)

        // Centered terminal lock frame
        p.color = COL_PANEL
        c.drawRoundRect(RectF(14f, 76f, 158f, 244f), 6f, 6f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.5f
        p.color = COL_BORDER_HI
        c.drawRoundRect(RectF(14.5f, 76.5f, 157.5f, 243.5f), 6f, 6f, p)

        // Crisp geometric padlock icon
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = COL_INK
        c.drawArc(RectF(68f, 96f, 104f, 134f), 180f, 180f, false, p)
        c.drawLine(68f, 114f, 68f, 126f, p)
        c.drawLine(104f, 114f, 104f, 126f, p)
        p.style = Paint.Style.FILL
        p.color = 0xFF0A2414.toInt()
        c.drawRoundRect(RectF(56f, 126f, 116f, 166f), 5f, 5f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = COL_INK
        c.drawRoundRect(RectF(56f, 126f, 116f, 166f), 5f, 5f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(86f, 145f, 5f, p)

        val t1 = "VAULT LOCKED"
        drawPixelText(full, t1, (172 - textWidth(t1, 1)) / 2, 182, COL_INK, scale = 1)
        val t2 = "*** ***"
        drawPixelText(full, t2, (172 - textWidth(t2, 2)) / 2, 204, COL_CORE, scale = 2)
        val t3 = "[ TAP TO AUTH ]"
        drawPixelText(full, t3, (172 - textWidth(t3, 1)) / 2, 274, COL_DIM, scale = 1)

        val thumb = Bitmap.createScaledBitmap(full, 124, 222, true)
        full.recycle()
        return thumb
    }

    private fun renderUnlockedCarouselPreview(
        bg: Bitmap,
        map: Map<String, Bitmap>,
        firstAccount: TotpVault.Account,
        nowMs: Long,
    ): Bitmap {
        val full = bg.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(full)
        val clkXs = intArrayOf(12, 22, 36, 46)
        "0938".forEachIndexed { idx, ch -> c.drawBitmap(map["tp_sm_$ch"]!!, clkXs[idx].toFloat(), 6f, null) }
        c.drawBitmap(map["tp_sm_8"]!!, 106f, 6f, null)
        c.drawBitmap(map["tp_sm_8"]!!, 116f, 6f, null)
        c.drawBitmap(map["tp_batt_2"]!!, 138f, 6f, null)
        map["tp_acc_0"]?.let { c.drawBitmap(it, 8f, 35f, null) }

        val sampleCode = runCatching {
            TotpVault.generateCode(firstAccount.normalizedSecretForHmac(), nowMs / 1000L, firstAccount.period, firstAccount.algo)
        }.getOrDefault("482917")
        val codeXs = intArrayOf(18, 68, 118, 18, 68, 118)
        val codeYs = intArrayOf(80, 80, 80, 142, 142, 142)
        sampleCode.forEachIndexed { idx, ch ->
            c.drawBitmap(map["tp_big_$ch"]!!, codeXs[idx].toFloat(), codeYs[idx].toFloat(), null)
        }
        val barP = Paint().apply { color = COL_INK; style = Paint.Style.FILL }
        for (i in 0 until 9) {
            c.drawRect((14 + i * 10).toFloat(), 212f, (21 + i * 10).toFloat(), 221f, barP)
        }
        c.drawBitmap(map["tp_sm_2"]!!, 137f, 210f, null)
        c.drawBitmap(map["tp_sm_4"]!!, 148f, 210f, null)
        val nextXs = intArrayOf(64, 75, 86, 104, 115, 126)
        "731042".forEachIndexed { idx, ch -> c.drawBitmap(map["tp_sm_$ch"]!!, nextXs[idx].toFloat(), 237f, null) }
        c.drawBitmap(map["tp_btn_prev"]!!, 10f, 266f, null)
        c.drawBitmap(map["tp_btn_next"]!!, 90f, 266f, null)

        val thumb = Bitmap.createScaledBitmap(full, 124, 222, true)
        full.recycle()
        return thumb
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun renderBattIcon(level: Int, fillCol: Int): Bitmap {
        val bmp = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.STROKE; strokeWidth = 1.5f; color = COL_DIM }
        c.drawRect(1f, 2f, 20f, 12f, p)
        p.style = Paint.Style.FILL
        c.drawRect(21f, 5f, 23f, 9f, p)
        p.color = fillCol
        val fw = (level.coerceIn(1, 10) * 15) / 10
        c.drawRect(3f, 4f, (3 + fw).toFloat(), 10f, p)
        return bmp
    }

    private fun textWidth(text: String, scale: Int): Int {
        var w = 0
        for (i in text.indices) {
            val g = FONT_5X7[text[i]] ?: FONT_5X7[' ']!!
            w += g[0].length * scale
            if (i < text.lastIndex) w += scale
        }
        return w
    }

    private fun drawPixelText(bmp: Bitmap, text: String, x: Int, y: Int, color: Int, scale: Int) {
        var cx = x
        val w = bmp.width; val h = bmp.height
        for (ch in text) {
            val g = FONT_5X7[ch] ?: FONT_5X7[' ']!!
            for (r in g.indices) {
                val row = g[r]
                for (col in row.indices) {
                    if (row[col] != '1') continue
                    for (sy in 0 until scale) {
                        for (sx in 0 until scale) {
                            val px = cx + col * scale + sx
                            val py = y + r * scale + sy
                            if (px in 0 until w && py in 0 until h) bmp.setPixel(px, py, color)
                        }
                    }
                }
            }
            cx += (g[0].length + 1) * scale
        }
    }

    private fun findAlignedU32Pair(buf: ByteArray, v0: Int, v1: Int): Int {
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        var off = 0
        while (off + 8 <= buf.size) {
            if (bb.getInt(off) == v0 && bb.getInt(off + 4) == v1) return off
            off += 4
        }
        return -1
    }
}
