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
 * Pure-Kotlin packager for the Band 9 Active Offline 2FA (TOTP) ARMv8-M mini-app
 * (`assets/band9_totp_app.so`, compiled from `firmware_totp/band9_totp.c`).
 *
 * Uses ONLY the 42 hardware-verified Band 9 Active RTOS/LVGL symbols (0 PLT, 0 JUMP_SLOT)
 * and packages into a standard N69 `.bin` container at carousel slot ID 78 (coexists cleanly
 * alongside Pomodoro on ID 79).
 */
object TotpAppBuilder {

    const val ASSET_NAME = "band9_totp_app.so"
    const val DEFAULT_FACE_ID = 78
    const val SPRITE_COUNT = 45

    private const val MAGIC_WFT9 = 0x39544657 // "WFT9"
    private const val MAGIC_IDT9 = 0x39544449 // "IDT9"

    data class Spec(val name: String, val w: Int, val h: Int, val maxColors: Int)

    val SPRITE_SPECS: List<Spec> = buildList {
        add(Spec("tp_bg", 172, 320, 64))
        add(Spec("tp_preview", 124, 222, 128))
        for (d in 0..9) add(Spec("tp_big_$d", 24, 54, 32))
        for (d in 0..9) add(Spec("tp_warn_$d", 24, 54, 32))
        for (d in 0..9) add(Spec("tp_sm_$d", 10, 14, 16))
        for (i in 0 until TotpVault.MAX_ACCOUNTS) add(Spec("tp_acc_$i", 156, 44, 48))
        add(Spec("tp_btn_prev", 70, 48, 32))
        add(Spec("tp_btn_next", 70, 48, 32))
        for (b in 0..2) add(Spec("tp_batt_$b", 24, 14, 16))
    }

    data class PackedAccount(
        val secret: ByteArray,
        val algo: Int = TotpVault.ALGO_SHA1,
        val period: Int = 30,
    )

    private val FONT_5X7 = mapOf(
        'A' to listOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'N' to listOf("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
        'O' to listOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'P' to listOf("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        'R' to listOf("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        'S' to listOf("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'T' to listOf("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'X' to listOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
        '<' to listOf("00010", "00100", "01000", "10000", "01000", "00100", "00010"),
        '>' to listOf("01000", "00100", "00010", "00001", "00010", "00100", "01000"),
        '%' to listOf("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
        ':' to listOf("00", "00", "11", "00", "11", "00", "00"),
        ' ' to listOf("000", "000", "000", "000", "000", "000", "000"),
    )

    private val FALLBACK_ACCENTS = intArrayOf(
        0xFF2DD4BF.toInt(), // teal
        0xFF60A5FA.toInt(), // sky blue
        0xFFA78BFA.toInt(), // violet
        0xFFFBBF24.toInt(), // amber
        0xFF34D399.toInt(), // emerald
        0xFFF472B6.toInt(), // rose
        0xFF38BDF8.toInt(), // cyan
        0xFFFB923C.toInt(), // orange
    )

    /** Builds a complete N69 `.bin` for the user's configured TOTP accounts on Android. */
    fun buildBinary(
        context: Context,
        accounts: List<TotpVault.Account>,
        faceId: Int = DEFAULT_FACE_ID,
        timeZone: TimeZone = TimeZone.getDefault(),
        nowMs: Long = System.currentTimeMillis(),
    ): ByteArray {
        require(accounts.isNotEmpty()) { "Adicione ao menos 1 conta 2FA antes de instalar." }
        val activeAccounts = accounts.take(TotpVault.MAX_ACCOUNTS)
        val template = context.assets.open(ASSET_NAME).use { it.readBytes() }
        val bitmaps = renderAllBitmaps(activeAccounts, nowMs)

        // Encode sprites; unused account banner slots (i >= activeAccounts.size) become tiny 2x2 blobs!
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
    ): ByteArray {
        require(sprites.size == SPRITE_COUNT) {
            "Esperados $SPRITE_COUNT sprites no 2FA, recebidos ${sprites.size}."
        }
        require(accounts.isNotEmpty() && accounts.size <= TotpVault.MAX_ACCOUNTS) {
            "Número de contas 2FA deve estar entre 1 e ${TotpVault.MAX_ACCOUNTS}."
        }
        val safeFaceId = faceId.coerceIn(10, 99)
        val out = template.copyOf()
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        // 1. Patch WFT9 v1 config block (0x260 bytes)
        val cfgOff = findAlignedU32Pair(out, MAGIC_WFT9, 1)
        require(cfgOff >= 0 && cfgOff + 0x260 <= out.size) {
            "Bloco WFT9 v1 não encontrado em $ASSET_NAME."
        }
        val amsBytes = String.format(Locale.ROOT, "dial_%02d", safeFaceId).toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x08, cfgOff + 0x18)
        System.arraycopy(amsBytes, 0, out, cfgOff + 0x08, minOf(amsBytes.size, 15))

        val titleBytes = title.take(31).toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x18, cfgOff + 0x38)
        System.arraycopy(titleBytes, 0, out, cfgOff + 0x18, titleBytes.size)

        bb.putInt(cfgOff + 0x38, utcOffsetSec)
        bb.putShort(cfgOff + 0x3C, fallbackYear.coerceIn(2020, 2099).toShort())
        out[cfgOff + 0x3E] = accounts.size.toByte()
        out[cfgOff + 0x3F] = 0

        // Zero all 8 account slots first, then write active accounts
        out.fill(0, cfgOff + 0x40, cfgOff + 0x260)
        for (i in accounts.indices) {
            val acc = accounts[i]
            require(acc.secret.isNotEmpty() && acc.secret.size <= 64) {
                "Tamanho de segredo inválido na conta #$i: ${acc.secret.size}B"
            }
            val base = cfgOff + 0x40 + i * 68
            System.arraycopy(acc.secret, 0, out, base, acc.secret.size)
            out[base + 64] = acc.secret.size.toByte()
            out[base + 65] = (if (acc.algo == TotpVault.ALGO_SHA256) 1 else 0).toByte()
            out[base + 66] = (if (acc.period == 60) 60 else 30).toByte()
            out[base + 67] = 6
        }

        // 2. Patch IDT9 45-entry LVGL descriptor table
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

    private fun renderAllBitmaps(accounts: List<TotpVault.Account>, nowMs: Long): Map<String, Bitmap> {
        val map = LinkedHashMap<String, Bitmap>()
        val bg = renderBackground()
        map["tp_bg"] = bg

        for (d in 0..9) {
            map["tp_big_$d"] = DigitRenderers.renderTimeDigit(
                style = WatchfaceThemes.DigitStyle.BAUHAUS_SANS,
                digit = d,
                ink = 0xFFE6FFFA.toInt(),
                inkCore = 0xFFFFFFFF.toInt(),
                shadow = 0xFF042F2E.toInt(),
                ghostAll = false,
                width = 24,
                height = 54,
            )
            map["tp_warn_$d"] = DigitRenderers.renderTimeDigit(
                style = WatchfaceThemes.DigitStyle.BAUHAUS_SANS,
                digit = d,
                ink = 0xFFFDA4AF.toInt(),
                inkCore = 0xFFFFE4E6.toInt(),
                shadow = 0xFF4C0519.toInt(),
                ghostAll = false,
                width = 24,
                height = 54,
            )
            map["tp_sm_$d"] = DigitRenderers.renderDateDigit(
                style = WatchfaceThemes.DigitStyle.BAUHAUS_SANS,
                digit = d,
                ink = 0xFFCBD5E1.toInt(),
                shadow = null,
            )
        }

        for (i in accounts.indices) {
            map["tp_acc_$i"] = renderAccountBanner(accounts[i], i, accounts.size)
        }

        map["tp_btn_prev"] = renderNavButton("< ANT", fill = 0xFF141E2B.toInt(), stroke = 0xFF2D425A.toInt())
        map["tp_btn_next"] = renderNavButton("PROX >", fill = 0xFF132927.toInt(), stroke = 0xFF2DD4BF.toInt())
        map["tp_batt_0"] = renderBattIcon(level = 2, fillCol = 0xFFEF4444.toInt())
        map["tp_batt_1"] = renderBattIcon(level = 5, fillCol = 0xFFF59E0B.toInt())
        map["tp_batt_2"] = renderBattIcon(level = 9, fillCol = 0xFF34D399.toInt())

        // Compose carousel thumbnail (172x320 -> 124x222) showing first real account + sample code
        val fullPreview = bg.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(fullPreview)
        val clkXs = intArrayOf(14, 24, 40, 50)
        "1205".forEachIndexed { idx, ch -> c.drawBitmap(map["tp_sm_$ch"]!!, clkXs[idx].toFloat(), 12f, null) }
        c.drawBitmap(map["tp_sm_8"]!!, 102f, 12f, null)
        c.drawBitmap(map["tp_sm_8"]!!, 112f, 12f, null)
        c.drawBitmap(map["tp_batt_2"]!!, 134f, 12f, null)
        map["tp_acc_0"]?.let { c.drawBitmap(it, 8f, 42f, null) }

        val dotP = Paint().apply { color = 0xFF38DBDA.toInt(); style = Paint.Style.FILL }
        c.drawRoundRect(RectF(83f, 93f, 89f, 99f), 3f, 3f, dotP)

        val sampleCode = runCatching {
            TotpVault.generateCode(accounts[0].normalizedSecretForHmac(), nowMs / 1000L, accounts[0].period, accounts[0].algo)
        }.getOrDefault("482917")
        val codeXs = intArrayOf(8, 34, 60, 88, 114, 140)
        sampleCode.forEachIndexed { idx, ch ->
            c.drawBitmap(map["tp_big_$ch"]!!, codeXs[idx].toFloat(), 120f, null)
        }
        val barP = Paint().apply { color = 0xFF2DD49A.toInt(); style = Paint.Style.FILL }
        for (i in 0 until 9) {
            c.drawRoundRect(RectF((10 + i * 10).toFloat(), 199f, (17 + i * 10).toFloat(), 209f), 2f, 2f, barP)
        }
        c.drawBitmap(map["tp_sm_2"]!!, 134f, 197f, null)
        c.drawBitmap(map["tp_sm_4"]!!, 145f, 197f, null)
        val nextXs = intArrayOf(62, 73, 84, 102, 113, 124)
        "731042".forEachIndexed { idx, ch -> c.drawBitmap(map["tp_sm_$ch"]!!, nextXs[idx].toFloat(), 223f, null) }
        c.drawBitmap(map["tp_btn_prev"]!!, 12f, 254f, null)
        c.drawBitmap(map["tp_btn_next"]!!, 90f, 254f, null)

        map["tp_preview"] = Bitmap.createScaledBitmap(fullPreview, 124, 222, true)
        fullPreview.recycle()
        return map
    }

    private fun renderBackground(): Bitmap {
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF0A0D12.toInt())

        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        // Header strip
        p.color = 0xFF101620.toInt()
        c.drawRect(0f, 0f, 172f, 34f, p)
        p.color = 0xFF1E293B.toInt()
        c.drawRect(0f, 34f, 172f, 35f, p)

        // Clock colon + '%'
        p.color = 0xFF94A3B8.toInt()
        c.drawRect(36f, 15f, 38f, 17f, p)
        c.drawRect(36f, 21f, 38f, 23f, p)
        drawPixelText(bmp, "%", 124, 15, 0xFF94A3B8.toInt(), scale = 1)

        // Recessed 6-digit vault code stage (x=4..168, y=108..186)
        p.color = 0xFF0E1621.toInt()
        c.drawRoundRect(RectF(4f, 108f, 168f, 186f), 12f, 12f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = 0xFF1F3647.toInt()
        c.drawRoundRect(RectF(4.5f, 108.5f, 167.5f, 185.5f), 11f, 11f, p)

        // Subtle center divider dot between XXX and XXX
        p.style = Paint.Style.FILL; p.color = 0xFF334155.toInt()
        c.drawRect(85f, 145f, 87f, 149f, p)

        // 12 unlit countdown bar slots (x=10..126, y=199, 7x10 pitch 10)
        p.color = 0xFF1A2433.toInt()
        for (i in 0 until 12) {
            c.drawRoundRect(RectF((10 + i * 10).toFloat(), 199f, (17 + i * 10).toFloat(), 209f), 2f, 2f, p)
        }
        // 'S' unit right after 2-digit remaining seconds
        drawPixelText(bmp, "S", 158, 201, 0xFF64748B.toInt(), scale = 1)

        // Subtle next-code strip ("PROX" + separator line)
        p.color = 0xFF131B26.toInt()
        c.drawRoundRect(RectF(8f, 218f, 164f, 242f), 8f, 8f, p)
        drawPixelText(bmp, "PROX:", 15, 226, 0xFF64748B.toInt(), scale = 1)
        return bmp
    }

    private fun renderAccountBanner(account: TotpVault.Account, idx: Int, total: Int): Bitmap {
        val bmp = Bitmap.createBitmap(156, 44, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val accent = brandAccentColor(account.displayTitle(), idx)

        val pBg = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL; color = 0xFF131B27.toInt() }
        c.drawRoundRect(RectF(0f, 0f, 156f, 44f), 10f, 10f, pBg)

        // Left colored brand accent bar
        val pBar = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL; color = accent }
        c.drawRoundRect(RectF(4f, 6f, 9f, 38f), 3f, 3f, pBar)

        val pStroke = Paint().apply { isAntiAlias = true; style = Paint.Style.STROKE; strokeWidth = 1.5f; color = 0xFF263549.toInt() }
        c.drawRoundRect(RectF(0.75f, 0.75f, 155.25f, 43.25f), 10f, 10f, pStroke)

        val titlePaint = Paint().apply {
            isAntiAlias = true
            color = 0xFFF8FAFC.toInt()
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint().apply {
            isAntiAlias = true
            color = 0xFF94A3B8.toInt()
            textSize = 11f
            typeface = Typeface.SANS_SERIF
        }
        val badgePaint = Paint().apply {
            isAntiAlias = true
            color = accent
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        val pageTag = "${idx + 1}/$total"
        val title = ellipsize(account.displayTitle(), titlePaint, 114f)
        val sub = ellipsize(account.displaySubtitle(), subPaint, 136f)
        c.drawText(title, 15f, 20f, titlePaint)
        c.drawText(pageTag, 149f, 18f, badgePaint)
        c.drawText(sub, 15f, 35f, subPaint)
        return bmp
    }

    private fun brandAccentColor(name: String, idx: Int): Int {
        val low = name.lowercase(Locale.ROOT)
        return when {
            "github" in low -> 0xFFA78BFA.toInt()
            "google" in low || "gmail" in low -> 0xFF60A5FA.toInt()
            "microsoft" in low || "azure" in low || "outlook" in low -> 0xFF38BDF8.toInt()
            "nubank" in low -> 0xFFC084FC.toInt()
            "discord" in low -> 0xFF818CF8.toInt()
            "aws" in low || "amazon" in low -> 0xFFFB923C.toInt()
            "cloudflare" in low -> 0xFFF97316.toInt()
            "mercad" in low -> 0xFFFACC15.toInt()
            "steam" in low -> 0xFF38BDF8.toInt()
            "bitwarden" in low -> 0xFF3B82F6.toInt()
            "proton" in low -> 0xFF8B5CF6.toInt()
            "binance" in low -> 0xFFFBBF24.toInt()
            else -> FALLBACK_ACCENTS[idx % FALLBACK_ACCENTS.size]
        }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun renderNavButton(label: String, fill: Int, stroke: Int): Bitmap {
        val bmp = Bitmap.createBitmap(70, 48, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL; color = fill }
        c.drawRoundRect(RectF(0f, 0f, 70f, 48f), 12f, 12f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = stroke
        c.drawRoundRect(RectF(1f, 1f, 69f, 47f), 11f, 11f, p)
        val tp = Paint().apply {
            isAntiAlias = true
            color = 0xFFF1F5F9.toInt()
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = tp.fontMetrics
        val baseline = 24f - (fm.ascent + fm.descent) / 2f
        c.drawText(label, 35f, baseline, tp)
        return bmp
    }

    private fun renderBattIcon(level: Int, fillCol: Int): Bitmap {
        val bmp = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.STROKE; strokeWidth = 1.5f; color = 0xFF94A3B8.toInt() }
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
