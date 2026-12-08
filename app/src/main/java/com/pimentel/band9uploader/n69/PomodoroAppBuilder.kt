package com.pimentel.band9uploader.n69

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Pure-Kotlin packager for the experimental native ARMv8-M Pomodoro & Stopwatch mini-app
 * (`assets/band9_pomodoro_app.so`, compiled from `firmware_pomodoro/band9_pomodoro.c`).
 *
 * Uses ONLY the 42 hardware-verified Band 9 Active RTOS/LVGL symbols (0 PLT, 0 JUMP_SLOT)
 * and packages into a standard N69 `.bin` container for safe carousel installation (ID 79).
 */
object PomodoroAppBuilder {

    const val ASSET_NAME = "band9_pomodoro_app.so"
    const val DEFAULT_FACE_ID = 79
    const val SPRITE_COUNT = 34

    private const val MAGIC_WFP9 = 0x39504657 // "WFP9"
    private const val MAGIC_IDP9 = 0x39504449 // "IDP9"

    data class Spec(val name: String, val w: Int, val h: Int, val maxColors: Int)

    val SPRITE_SPECS: List<Spec> = buildList {
        add(Spec("pm_bg", 172, 320, 64))
        add(Spec("pm_preview", 124, 222, 128))
        for (d in 0..9) add(Spec("pm_big_$d", 34, 70, 32))
        for (d in 0..9) add(Spec("pm_sm_$d", 10, 14, 16))
        for (m in 0..3) add(Spec("pm_mode_$m", 148, 24, 32))
        add(Spec("pm_btn_play", 148, 54, 48))
        add(Spec("pm_btn_pause", 148, 54, 48))
        add(Spec("pm_btn_done", 148, 54, 48))
        add(Spec("pm_btn_mode", 70, 48, 32))
        add(Spec("pm_btn_reset", 70, 48, 32))
        for (b in 0..2) add(Spec("pm_batt_$b", 24, 14, 16))
    }

    private val FONT_5X7 = mapOf(
        'A' to listOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'C' to listOf("01110", "10001", "10000", "10000", "10000", "10001", "01110"),
        'D' to listOf("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
        'E' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'F' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
        'I' to listOf("01110", "00100", "00100", "00100", "00100", "00100", "01110"),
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
        'X' to listOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
        'Z' to listOf("11111", "00001", "00010", "00100", "01000", "10000", "11111"),
        '0' to listOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '2' to listOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        '5' to listOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '!' to listOf("00100", "00100", "00100", "00100", "00100", "00000", "00100"),
        '%' to listOf("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
        '·' to listOf("000", "000", "000", "010", "000", "000", "000"),
        ' ' to listOf("000", "000", "000", "000", "000", "000", "000"),
    )

    /** Builds a complete N69 `.bin` for the Pomodoro & Stopwatch mini-app on Android. */
    fun buildBinary(
        context: Context,
        faceId: Int = DEFAULT_FACE_ID,
        focusMinutes: Int = 25,
        breakMinutes: Int = 5,
    ): ByteArray {
        val template = context.assets.open(ASSET_NAME).use { it.readBytes() }
        val bitmaps = renderAllBitmaps(focusMinutes, breakMinutes)
        val encoded = SPRITE_SPECS.map { spec ->
            val bmp = bitmaps[spec.name] ?: error("Sprite ausente no Pomodoro: ${spec.name}")
            val px = IntArray(spec.w * spec.h)
            bmp.getPixels(px, 0, spec.w, 0, 0, spec.w, spec.h)
            val blob = N69ElfFace.encodeIndexedCf25(px, maxColors = spec.maxColors, padTo = 2)
            N69CleanRoomBuilder.EncodedSprite(spec.name, spec.w, spec.h, blob)
        }
        return buildFromEncodedSprites(
            template = template,
            sprites = encoded,
            faceId = faceId,
            focusSec = focusMinutes.coerceIn(1, 90) * 60,
            breakSec = breakMinutes.coerceIn(1, 30) * 60,
        )
    }

    /** Pure-JVM testable packager (zero Android dependencies). */
    fun buildFromEncodedSprites(
        template: ByteArray,
        sprites: List<N69CleanRoomBuilder.EncodedSprite>,
        faceId: Int = DEFAULT_FACE_ID,
        title: String = "Pomodoro",
        focusSec: Int = 1500,
        breakSec: Int = 300,
    ): ByteArray {
        require(sprites.size == SPRITE_COUNT) {
            "Esperados $SPRITE_COUNT sprites no Pomodoro, recebidos ${sprites.size}."
        }
        val safeFaceId = faceId.coerceIn(10, 99)
        val out = template.copyOf()
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        // 1. Patch WFP9 config block (0x40 bytes)
        val cfgOff = findAlignedU32Pair(out, MAGIC_WFP9, 1)
        require(cfgOff >= 0 && cfgOff + 0x40 <= out.size) {
            "Bloco WFP9 v1 não encontrado em $ASSET_NAME."
        }
        val amsBytes = String.format(Locale.ROOT, "dial_%02d", safeFaceId).toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x08, cfgOff + 0x18)
        System.arraycopy(amsBytes, 0, out, cfgOff + 0x08, minOf(amsBytes.size, 15))

        val titleBytes = title.take(31).toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x18, cfgOff + 0x38)
        System.arraycopy(titleBytes, 0, out, cfgOff + 0x18, titleBytes.size)

        bb.putShort(cfgOff + 0x38, focusSec.coerceIn(60, 5940).toShort())
        bb.putShort(cfgOff + 0x3A, breakSec.coerceIn(60, 3600).toShort())

        // 2. Patch IDP9 34-entry LVGL descriptor table
        val idbOff = findAlignedU32Pair(out, MAGIC_IDP9, SPRITE_COUNT)
        require(idbOff >= 0 && idbOff + 8 + SPRITE_COUNT * 12 <= out.size) {
            "Tabela IDP9 ($SPRITE_COUNT sprites) não encontrada em $ASSET_NAME."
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

    private fun renderAllBitmaps(focusMin: Int, breakMin: Int): Map<String, Bitmap> {
        val map = LinkedHashMap<String, Bitmap>()
        val bg = renderBackground()
        map["pm_bg"] = bg

        for (d in 0..9) {
            map["pm_big_$d"] = DigitRenderers.renderTimeDigit(
                style = WatchfaceThemes.DigitStyle.BAUHAUS_SANS,
                digit = d,
                ink = 0xFFF8FAFC.toInt(),
                inkCore = 0xFFFFFFFF.toInt(),
                shadow = 0xFF020408.toInt(),
                ghostAll = false,
                width = 34,
                height = 70,
            )
            map["pm_sm_$d"] = DigitRenderers.renderDateDigit(
                style = WatchfaceThemes.DigitStyle.BAUHAUS_SANS,
                digit = d,
                ink = 0xFFCBD5E1.toInt(),
                shadow = null,
            )
        }

        val fLbl = String.format(Locale.ROOT, "FOCO · %02d MIN", focusMin.coerceIn(1, 90))
        val bLbl = String.format(Locale.ROOT, "PAUSA · %02d MIN", breakMin.coerceIn(1, 30))
        map["pm_mode_0"] = renderModePill(fLbl, fill = 0xFF33111A.toInt(), stroke = 0xFFF43F5E.toInt(), textCol = 0xFFFDA4AF.toInt())
        map["pm_mode_1"] = renderModePill(bLbl, fill = 0xFF0E2B22.toInt(), stroke = 0xFF34D399.toInt(), textCol = 0xFF6EE7B7.toInt())
        map["pm_mode_2"] = renderModePill("CRONOMETRO", fill = 0xFF2E2209.toInt(), stroke = 0xFFFBBF24.toInt(), textCol = 0xFFFDE68A.toInt())
        map["pm_mode_3"] = renderModePill("CONCLUIDO!", fill = 0xFF134E3A.toInt(), stroke = 0xFF5CE08C.toInt(), textCol = 0xFFFFFFFF.toInt())

        map["pm_btn_play"] = renderPrimaryButton("INICIAR", icon = 0, fill = 0xFF15803D.toInt(), topGlow = 0xFF22C55E.toInt(), stroke = 0xFF4ADE80.toInt())
        map["pm_btn_pause"] = renderPrimaryButton("PAUSAR", icon = 1, fill = 0xFFB45309.toInt(), topGlow = 0xFFF59E0B.toInt(), stroke = 0xFFFCD34D.toInt())
        map["pm_btn_done"] = renderPrimaryButton("PROXIMO", icon = 0, fill = 0xFF047857.toInt(), topGlow = 0xFF10B981.toInt(), stroke = 0xFF6EE7B7.toInt())
        map["pm_btn_mode"] = renderSecondaryButton("MODO", fill = 0xFF18222F.toInt(), stroke = 0xFF334155.toInt(), textCol = 0xFFE2E8F0.toInt())
        map["pm_btn_reset"] = renderSecondaryButton("ZERAR", fill = 0xFF1E1A24.toInt(), stroke = 0xFF473854.toInt(), textCol = 0xFFFCA5A5.toInt())

        map["pm_batt_0"] = renderBattIcon(level = 2, fillCol = 0xFFEF4444.toInt())
        map["pm_batt_1"] = renderBattIcon(level = 5, fillCol = 0xFFF59E0B.toInt())
        map["pm_batt_2"] = renderBattIcon(level = 9, fillCol = 0xFF34D399.toInt())

        // Compose crisp 172x320 preview -> scale to 124x222 for the watchface carousel
        val fullPreview = bg.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(fullPreview)
        "1035".forEachIndexed { idx, ch ->
            val xs = intArrayOf(14, 24, 40, 50)
            c.drawBitmap(map["pm_sm_$ch"]!!, xs[idx].toFloat(), 12f, null)
        }
        c.drawBitmap(map["pm_sm_8"]!!, 102f, 12f, null)
        c.drawBitmap(map["pm_sm_5"]!!, 112f, 12f, null)
        c.drawBitmap(map["pm_batt_2"]!!, 134f, 12f, null)
        c.drawBitmap(map["pm_mode_0"]!!, 12f, 42f, null)
        val pipP = Paint().apply { color = 0xFFF43F5E.toInt(); style = Paint.Style.FILL }
        c.drawRoundRect(RectF(62f, 71f, 70f, 77f), 2f, 2f, pipP)
        c.drawRoundRect(RectF(76f, 71f, 84f, 77f), 2f, 2f, pipP)
        val digits = String.format(Locale.ROOT, "%02d00", focusMin.coerceIn(1, 90))
        val bigXs = intArrayOf(8, 44, 94, 130)
        digits.forEachIndexed { idx, ch ->
            c.drawBitmap(map["pm_big_$ch"]!!, bigXs[idx].toFloat(), 84f, null)
        }
        val colonP = Paint().apply { color = 0xFFFFFFFF.toInt() }
        c.drawRect(83f, 104f, 89f, 112f, colonP)
        c.drawRect(83f, 128f, 89f, 136f, colonP)
        for (i in 0 until 6) {
            c.drawRoundRect(RectF((15 + i * 12).toFloat(), 166f, (24 + i * 12).toFloat(), 176f), 2f, 2f, pipP)
        }
        c.drawBitmap(map["pm_btn_play"]!!, 12f, 192f, null)
        c.drawBitmap(map["pm_btn_mode"]!!, 12f, 256f, null)
        c.drawBitmap(map["pm_btn_reset"]!!, 90f, 256f, null)
        map["pm_preview"] = Bitmap.createScaledBitmap(fullPreview, 124, 222, true)
        fullPreview.recycle()
        return map
    }

    private fun renderBackground(): Bitmap {
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF0A0D12.toInt())

        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        // Subtle header strip
        p.color = 0xFF11161F.toInt()
        c.drawRect(0f, 0f, 172f, 34f, p)
        p.color = 0xFF1E293B.toInt()
        c.drawRect(0f, 34f, 172f, 35f, p)

        // Top HH:MM colon + battery '%'
        p.color = 0xFF94A3B8.toInt()
        c.drawRect(36f, 15f, 38f, 17f, p)
        c.drawRect(36f, 21f, 38f, 23f, p)
        drawPixelText(bmp, "%", 124, 15, 0xFF94A3B8.toInt(), scale = 1)

        // Empty 4 Pomodoro cycle pip slots (y=71)
        p.color = 0xFF1F2937.toInt()
        for (i in 0 until 4) {
            c.drawRoundRect(RectF((62 + i * 14).toFloat(), 71f, (70 + i * 14).toFloat(), 77f), 2f, 2f, p)
        }

        // Recessed timer stage frame
        p.color = 0xFF0F141D.toInt()
        c.drawRoundRect(RectF(4f, 80f, 168f, 159f), 10f, 10f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = 0xFF1F2A3A.toInt()
        c.drawRoundRect(RectF(4.5f, 80.5f, 167.5f, 158.5f), 10f, 10f, p)

        // 12 unlit progress bar slots
        p.style = Paint.Style.FILL; p.color = 0xFF1A2230.toInt()
        for (i in 0 until 12) {
            c.drawRoundRect(RectF((15 + i * 12).toFloat(), 166f, (24 + i * 12).toFloat(), 176f), 2f, 2f, p)
        }
        return bmp
    }

    private fun renderModePill(label: String, fill: Int, stroke: Int, textCol: Int): Bitmap {
        val bmp = Bitmap.createBitmap(148, 24, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = fill }
        c.drawRoundRect(RectF(0f, 0f, 148f, 24f), 12f, 12f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = stroke
        c.drawRoundRect(RectF(1f, 1f, 147f, 23f), 11f, 11f, p)
        val tw = textWidth(label, scale = 1)
        drawPixelText(bmp, label, (148 - tw) / 2, 9, textCol, scale = 1)
        return bmp
    }

    private fun renderPrimaryButton(label: String, icon: Int, fill: Int, topGlow: Int, stroke: Int): Bitmap {
        val bmp = Bitmap.createBitmap(148, 54, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = fill }
        c.drawRoundRect(RectF(0f, 0f, 148f, 54f), 14f, 14f, p)
        // Subtle top bevel highlight
        p.color = topGlow
        c.drawRoundRect(RectF(2f, 2f, 146f, 25f), 12f, 12f, p)
        p.color = fill
        c.drawRect(2f, 14f, 146f, 28f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = stroke
        c.drawRoundRect(RectF(1f, 1f, 147f, 53f), 13f, 13f, p)

        val iconW = 14
        val textW = textWidth(label, scale = 2)
        val totalW = iconW + 8 + textW
        val x0 = ((148 - totalW) / 2).coerceAtLeast(10)
        val pIcon = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = 0xFFFFFFFF.toInt() }
        if (icon == 0) {
            val tri = Path().apply {
                moveTo(x0.toFloat(), 19f)
                lineTo((x0 + 12).toFloat(), 27f)
                lineTo(x0.toFloat(), 35f)
                close()
            }
            c.drawPath(tri, pIcon)
        } else {
            c.drawRect(x0.toFloat(), 19f, (x0 + 4).toFloat(), 35f, pIcon)
            c.drawRect((x0 + 8).toFloat(), 19f, (x0 + 12).toFloat(), 35f, pIcon)
        }
        drawPixelText(bmp, label, x0 + iconW + 8, 20, 0xFFFFFFFF.toInt(), scale = 2)
        return bmp
    }

    private fun renderSecondaryButton(label: String, fill: Int, stroke: Int, textCol: Int): Bitmap {
        val bmp = Bitmap.createBitmap(70, 48, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = fill }
        c.drawRoundRect(RectF(0f, 0f, 70f, 48f), 12f, 12f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = stroke
        c.drawRoundRect(RectF(1f, 1f, 69f, 47f), 11f, 11f, p)
        val tw = textWidth(label, scale = 2)
        drawPixelText(bmp, label, (70 - tw) / 2, 17, textCol, scale = 2)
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
