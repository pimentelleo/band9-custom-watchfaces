package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF

/**
 * On-device Watchface Studio renderer for Xiaomi Smart Band 9 Active (dial15_nine layout, 172x320).
 * Generates all 48 LVGL sprites (background, chamfered 7-segment time/steps/date digits,
 * segmented battery icons, STEPS/KCAL labels, and app preview) directly using Android Canvas!
 */
object RetroLcdGenerator {

    enum class ThemePreset(
        val displayName: String,
        val lcdBase: Int,
        val lcdLight: Int,
        val lcdShad1: Int,
        val lcdShad2: Int,
        val lcdGhost: Int,
        val lcdGhostSoft: Int,
        val lcdRule: Int,
        val lcdDrop: Int,
        val lcdInk: Int,
        val accentOuter: Int,
        val accentInner: Int,
        val accentBadge: Int,
    ) {
        CASIO_CLASSIC(
            displayName = "Casio F-91W",
            lcdBase = 0xFF9CA989.toInt(),
            lcdLight = 0xFFA8B496.toInt(),
            lcdShad1 = 0xFF7A876A.toInt(),
            lcdShad2 = 0xFF8B9879.toInt(),
            lcdGhost = 0xFF8E9B7D.toInt(),
            lcdGhostSoft = 0xFF93A082.toInt(),
            lcdRule = 0xFF6A765B.toInt(),
            lcdDrop = 0xFF7E8B6E.toInt(),
            lcdInk = 0xFF181F16.toInt(),
            accentOuter = 0xFF2E76BA.toInt(),
            accentInner = 0xFFCEAB52.toInt(),
            accentBadge = 0xFFC43A38.toInt(),
        ),
        INDIGLO_BLUE(
            displayName = "Indiglo Azul",
            lcdBase = 0xFF5FC6B8.toInt(),
            lcdLight = 0xFF78D8CA.toInt(),
            lcdShad1 = 0xFF3E958A.toInt(),
            lcdShad2 = 0xFF4EAE9F.toInt(),
            lcdGhost = 0xFF51B5A7.toInt(),
            lcdGhostSoft = 0xFF56BCB0.toInt(),
            lcdRule = 0xFF2E786E.toInt(),
            lcdDrop = 0xFF429D90.toInt(),
            lcdInk = 0xFF0A2422.toInt(),
            accentOuter = 0xFF38BDF8.toInt(),
            accentInner = 0xFF93C5FD.toInt(),
            accentBadge = 0xFF0284C7.toInt(),
        ),
        GAMEBOY_DMG(
            displayName = "Game Boy 89",
            lcdBase = 0xFF8BAC0F.toInt(),
            lcdLight = 0xFF9BBC0F.toInt(),
            lcdShad1 = 0xFF55730F.toInt(),
            lcdShad2 = 0xFF72910F.toInt(),
            lcdGhost = 0xFF7B9B0F.toInt(),
            lcdGhostSoft = 0xFF82A20F.toInt(),
            lcdRule = 0xFF306230.toInt(),
            lcdDrop = 0xFF668514.toInt(),
            lcdInk = 0xFF0F380F.toInt(),
            accentOuter = 0xFF8B1D5C.toInt(),
            accentInner = 0xFF9BBC0F.toInt(),
            accentBadge = 0xFF8B1D5C.toInt(),
        ),
        AMBER_VINTAGE(
            displayName = "Âmbar Retrô",
            lcdBase = 0xFF24160A.toInt(),
            lcdLight = 0xFF332010.toInt(),
            lcdShad1 = 0xFF140B04.toInt(),
            lcdShad2 = 0xFF1B1007.toInt(),
            lcdGhost = 0xFF3A2410.toInt(),
            lcdGhostSoft = 0xFF321E0D.toInt(),
            lcdRule = 0xFF7A4B16.toInt(),
            lcdDrop = 0xFF52300E.toInt(),
            lcdInk = 0xFFFFAA2B.toInt(),
            accentOuter = 0xFFFF8C1A.toInt(),
            accentInner = 0xFFFFC866.toInt(),
            accentBadge = 0xFFD9480F.toInt(),
        ),
        SILVER_LCD(
            displayName = "Prata Clássico",
            lcdBase = 0xFFB8C0C4.toInt(),
            lcdLight = 0xFFCAD2D6.toInt(),
            lcdShad1 = 0xFF8F989C.toInt(),
            lcdShad2 = 0xFFA3ACB0.toInt(),
            lcdGhost = 0xFFA7B0B4.toInt(),
            lcdGhostSoft = 0xFFAEB7BB.toInt(),
            lcdRule = 0xFF757E84.toInt(),
            lcdDrop = 0xFF949DA2.toInt(),
            lcdInk = 0xFF161A1D.toInt(),
            accentOuter = 0xFF64748B.toInt(),
            accentInner = 0xFFE2E8F0.toInt(),
            accentBadge = 0xFFDC2626.toInt(),
        ),
        STEALTH_NEG(
            displayName = "Stealth Escuro",
            lcdBase = 0xFF13171B.toInt(),
            lcdLight = 0xFF1E242A.toInt(),
            lcdShad1 = 0xFF0A0C0E.toInt(),
            lcdShad2 = 0xFF0E1114.toInt(),
            lcdGhost = 0xFF222A31.toInt(),
            lcdGhostSoft = 0xFF1D242A.toInt(),
            lcdRule = 0xFF394652.toInt(),
            lcdDrop = 0xFF090B0D.toInt(),
            lcdInk = 0xFFD9F99D.toInt(),
            accentOuter = 0xFF84CC16.toInt(),
            accentInner = 0xFF475569.toInt(),
            accentBadge = 0xFFEF4444.toInt(),
        ),
    }

    data class Config(
        val preset: ThemePreset = ThemePreset.CASIO_CLASSIC,
        val title: String = "LCD-91",
        val subtitle: String = "CHRONO LIVE",
        val showGhosts: Boolean = true,
        val liveArmMode: Boolean = true,
        val customPhoto: Bitmap? = null,
    )

    data class GeneratedPack(
        val frames: Map<String, Bitmap>,
        val preview: Bitmap,
    )

    private const val CASE_DARK = 0xFF111315.toInt()
    private const val CASE_MID = 0xFF1C1F23.toInt()
    private const val CASE_BEVEL = 0xFF383D44.toInt()
    private const val CASE_GROOVE = 0xFF090B0C.toInt()
    private const val TEXT_SILVER = 0xFFD6DCE2.toInt()
    private const val TEXT_MUTED = 0xFF8E9AA6.toInt()

    private val SEG_MAP = mapOf(
        0 to "ABCDEF",
        1 to "BC",
        2 to "ABDEG",
        3 to "ABCDG",
        4 to "BCFG",
        5 to "ACDFG",
        6 to "ACDEFG",
        7 to "ABC",
        8 to "ABCDEFG",
        9 to "ABCDFG",
    )

    private val FONT_5X7 = mapOf(
        'A' to listOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'B' to listOf("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        'C' to listOf("01110", "10001", "10000", "10000", "10000", "10001", "01110"),
        'D' to listOf("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
        'E' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'F' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
        'G' to listOf("01110", "10001", "10000", "10111", "10001", "10001", "01110"),
        'H' to listOf("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
        'I' to listOf("01110", "00100", "00100", "00100", "00100", "00100", "01110"),
        'J' to listOf("00111", "00010", "00010", "00010", "10010", "10010", "01100"),
        'K' to listOf("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
        'L' to listOf("10000", "10000", "10000", "10000", "10000", "10000", "11111"),
        'M' to listOf("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
        'N' to listOf("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
        'O' to listOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'P' to listOf("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        'Q' to listOf("01110", "10001", "10001", "10001", "10101", "10010", "01101"),
        'R' to listOf("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        'S' to listOf("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'T' to listOf("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'U' to listOf("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
        'V' to listOf("10001", "10001", "10001", "10001", "10001", "01010", "00100"),
        'W' to listOf("10001", "10001", "10001", "10101", "10101", "11011", "10001"),
        'X' to listOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
        'Y' to listOf("10001", "10001", "01010", "00100", "00100", "00100", "00100"),
        'Z' to listOf("11111", "00001", "00010", "00100", "01000", "10000", "11111"),
        '0' to listOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to listOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to listOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        '3' to listOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        '4' to listOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to listOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to listOf("01110", "10000", "11110", "10001", "10001", "10001", "01110"),
        '7' to listOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to listOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to listOf("01110", "10001", "10001", "01111", "00001", "00001", "01110"),
        '-' to listOf("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        '.' to listOf("00000", "00000", "00000", "00000", "00000", "01100", "01100"),
        '/' to listOf("00001", "00010", "00010", "00100", "01000", "01000", "10000"),
        '%' to listOf("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
        ' ' to listOf("000", "000", "000", "000", "000", "000", "000"),
    )

    private val FONT_3X5 = mapOf(
        'A' to listOf("010", "101", "111", "101", "101"),
        'B' to listOf("110", "101", "110", "101", "110"),
        'C' to listOf("011", "100", "100", "100", "011"),
        'D' to listOf("110", "101", "101", "101", "110"),
        'E' to listOf("111", "100", "110", "100", "111"),
        'F' to listOf("111", "100", "110", "100", "100"),
        'G' to listOf("011", "100", "101", "101", "011"),
        'H' to listOf("101", "101", "111", "101", "101"),
        'I' to listOf("111", "010", "010", "010", "111"),
        'J' to listOf("001", "001", "001", "101", "010"),
        'K' to listOf("101", "101", "110", "101", "101"),
        'L' to listOf("100", "100", "100", "100", "111"),
        'M' to listOf("10001", "11011", "10101", "10001", "10001"),
        'N' to listOf("1001", "1101", "1011", "1001", "1001"),
        'O' to listOf("010", "101", "101", "101", "010"),
        'P' to listOf("110", "101", "110", "100", "100"),
        'Q' to listOf("010", "101", "101", "111", "011"),
        'R' to listOf("110", "101", "110", "101", "101"),
        'S' to listOf("011", "100", "010", "001", "110"),
        'T' to listOf("111", "010", "010", "010", "010"),
        'U' to listOf("101", "101", "101", "101", "111"),
        'V' to listOf("101", "101", "101", "101", "010"),
        'W' to listOf("10001", "10001", "10101", "11011", "10001"),
        'X' to listOf("101", "101", "010", "101", "101"),
        'Y' to listOf("101", "101", "010", "010", "010"),
        'Z' to listOf("111", "001", "010", "100", "111"),
        '0' to listOf("111", "101", "101", "101", "111"),
        '1' to listOf("010", "110", "010", "010", "111"),
        '2' to listOf("110", "001", "010", "100", "111"),
        '3' to listOf("110", "001", "010", "001", "110"),
        '4' to listOf("101", "101", "111", "001", "001"),
        '5' to listOf("111", "100", "110", "001", "110"),
        '6' to listOf("011", "100", "111", "101", "111"),
        '7' to listOf("111", "001", "010", "010", "010"),
        '8' to listOf("111", "101", "111", "101", "111"),
        '9' to listOf("111", "101", "111", "001", "110"),
        '-' to listOf("000", "000", "111", "000", "000"),
        '.' to listOf("000", "000", "000", "000", "010"),
        ' ' to listOf("00", "00", "00", "00", "00"),
        '<' to listOf("001", "011", "111", "011", "001"),
        '>' to listOf("100", "110", "111", "110", "100"),
    )

    fun generate(cfg: Config): GeneratedPack {
        val p = cfg.preset
        val frames = LinkedHashMap<String, Bitmap>()

        val inkColor = if (cfg.customPhoto != null) Color.WHITE else p.lcdInk
        val dropColor = if (cfg.customPhoto != null) 0xFF14181C.toInt() else p.lcdDrop
        val ghostColor = if (cfg.customPhoto != null) 0xFF333C46.toInt() else p.lcdGhost

        val bg = renderBackground(cfg, inkColor, dropColor)
        frames["dl15_bg"] = bg

        for (d in 0..9) {
            frames["dl15_time_$d"] = renderTimeDigit(d, inkColor, dropColor, ghostAll = false)
            frames["dl15_steps_$d"] = renderStepsDigit(d, inkColor, dropColor, ghostAll = false)
            frames["dl15_date_$d"] = renderDateDigit(d, inkColor, dropColor, ghostAll = false)
        }
        frames["dl15_date_10"] = renderDateSlash(inkColor, dropColor)

        for (lvl in 0..10) {
            frames["dl15_battery_icon_$lvl"] = renderBatteryIcon(lvl, inkColor, dropColor, ghostColor)
        }

        val lblSteps = renderLabelSteps(inkColor, dropColor)
        val lblKcal = renderLabelKcal(inkColor, dropColor)
        frames["dl15_steps_en"] = lblSteps
        frames["dl15_steps_zh"] = lblSteps
        frames["dl15_kcal_en"] = lblKcal
        frames["dl15_kcal_zh"] = lblKcal

        // Compose realistic 172x320 preview
        val preview = bg.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(preview)
        "08420".forEachIndexed { idx, ch -> c.drawBitmap(frames["dl15_steps_$ch"]!!, (13 + idx * 12).toFloat(), 16f, null) }
        c.drawBitmap(lblSteps, 18f, 47f, null)
        "0345".forEachIndexed { idx, ch -> c.drawBitmap(frames["dl15_steps_$ch"]!!, (112 + idx * 12).toFloat(), 16f, null) }
        c.drawBitmap(lblKcal, 118f, 45f, null)
        listOf(12, 47, 93, 128).zip("1035".toList()).forEach { (tx, ch) ->
            c.drawBitmap(frames["dl15_time_$ch"]!!, tx.toFloat(), 204f, null)
        }
        listOf(14, 24, 40, 50).zip("1204".toList()).forEach { (dx, ch) ->
            c.drawBitmap(frames["dl15_date_$ch"]!!, dx.toFloat(), 293f, null)
        }
        listOf(89, 99, 109).zip("085".toList()).forEach { (bx, ch) ->
            c.drawBitmap(frames["dl15_date_$ch"]!!, bx.toFloat(), 293f, null)
        }
        c.drawBitmap(frames["dl15_battery_icon_8"]!!, 134f, 293f, null)

        // Simulate the live ARMv8-M widgets in the preview (sec=28 -> 7 blocks, wday=3 'Q', 24H ON, colon ON)
        if (cfg.liveArmMode && cfg.customPhoto == null) {
            val livePaint = Paint().apply { isAntiAlias = false; color = inkColor }
            for (i in 0 until 7) {
                val bx = 19 + i * 9
                c.drawRect(bx.toFloat(), 168f, (bx + 7).toFloat(), 179f, livePaint)
            }
            c.drawBitmap(frames["dl15_date_2"]!!, 134f, 134f, null)
            c.drawBitmap(frames["dl15_date_8"]!!, 145f, 134f, null)
            val wdayX = 14 + 3 * 12
            c.drawRect(wdayX.toFloat(), 144f, (wdayX + 9).toFloat(), 148f, livePaint)
            c.drawRect(102f, 144f, 120f, 148f, livePaint)
            c.drawRect(83f, 223f, 89f, 231f, livePaint)
            c.drawRect(83f, 251f, 89f, 259f, livePaint)
        }

        frames["dl15_preview"] = Bitmap.createScaledBitmap(preview, 124, 222, true)
        return GeneratedPack(frames, preview)
    }

    private fun renderBackground(cfg: Config, inkColor: Int, dropColor: Int): Bitmap {
        val p = cfg.preset
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        val isLive = cfg.liveArmMode && cfg.customPhoto == null

        if (cfg.customPhoto != null) {
            drawCenterCropPhoto(canvas, cfg.customPhoto, 172, 320)
            // Subtle dark translucent glass bands behind telemetry & clock so digits pop cleanly
            paint.color = 0xAA0E1216.toInt()
            canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 12f, 12f, paint)
            canvas.drawRoundRect(RectF(6f, 194f, 166f, 312f), 14f, 14f, paint)
        } else {
            canvas.drawColor(CASE_DARK)
            paint.style = Paint.Style.STROKE
            paint.color = CASE_MID
            canvas.drawRoundRect(RectF(1f, 1f, 170f, 318f), 22f, 22f, paint)
            paint.style = Paint.Style.FILL

            // 1. Top LCD panel (Real STEPS + Real KCAL)
            drawLcdPanel(bmp, 7, 8, 164, 70, p)
            paint.color = p.lcdRule
            canvas.drawLine(92f, 14f, 92f, 66f, paint)
            for (ty in intArrayOf(20, 32, 44, 56)) {
                canvas.drawLine(91f, ty.toFloat(), 94f, ty.toFloat(), paint)
            }

            // 2. Slim clean Retro faceplate (y=76..115) — zero fake ALM/SIG/DST/SYNC badges!
            paint.style = Paint.Style.FILL
            paint.color = CASE_MID
            canvas.drawRoundRect(RectF(6f, 76f, 165f, 115f), 5f, 5f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = p.accentOuter
            canvas.drawRoundRect(RectF(6f, 76f, 165f, 115f), 5f, 5f, paint)

            paint.style = Paint.Style.FILL
            paint.color = CASE_DARK
            canvas.drawRoundRect(RectF(8f, 78f, 163f, 113f), 4f, 4f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = p.accentInner
            canvas.drawRoundRect(RectF(8f, 78f, 163f, 113f), 4f, 4f, paint)
            paint.style = Paint.Style.FILL

            val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { "LCD-91" }
            val cleanSub = cfg.subtitle.trim().uppercase().take(22)
            val tw = textWidth(cleanTitle, FONT_5X7, spacing = 2)
            drawPixelText(bmp, cleanTitle, (172 - tw) / 2, 85, TEXT_SILVER, FONT_5X7, spacing = 2)
            if (cleanSub.isNotBlank()) {
                val sw = textWidth(cleanSub, FONT_3X5)
                drawPixelText(bmp, cleanSub, (172 - sw) / 2, 99, p.accentInner, FONT_3X5)
            }

            // 3. Expanded main reflective LCD panel (y=121..312) — 100% REAL FUNCTIONAL WIDGETS!
            drawLcdPanel(bmp, 7, 121, 164, 312, p)

            if (isLive) {
                // Row 1 (y=132..155): Real D S T Q Q S S weekday bar + Real 24H + Real SEC (00..59)
                val days = charArrayOf('D', 'S', 'T', 'Q', 'Q', 'S', 'S')
                for (d in days.indices) {
                    val bx = 14 + d * 12
                    drawPixelText(bmp, days[d].toString(), bx + 2, 133, p.lcdInk, FONT_5X7, spacing = 0)
                    paint.color = p.lcdGhost
                    canvas.drawRect(bx.toFloat(), 144f, (bx + 9).toFloat(), 148f, paint)
                }

                drawPixelText(bmp, "24H", 105, 135, p.lcdRule, FONT_3X5)
                paint.color = p.lcdGhost
                canvas.drawRect(102f, 144f, 120f, 148f, paint)

                if (cfg.showGhosts) {
                    val ghostSec = renderDateDigit(8, p.lcdGhostSoft, null, ghostAll = true)
                    canvas.drawBitmap(ghostSec, 134f, 134f, null)
                    canvas.drawBitmap(ghostSec, 145f, 134f, null)
                }
                drawPixelText(bmp, "SEC", 139, 150, p.lcdRule, FONT_3X5)

                paint.color = p.lcdRule
                canvas.drawLine(13f, 157f, 159f, 157f, paint)

                // Row 2 (y=159..187): Real 60-second chronograph bar (15 unlit ghost blocks at 19+i*9, 168, 7x11)
                for ((idx, lbl) in listOf(0 to "0", 3 to "15", 7 to "30", 11 to "45", 14 to "60")) {
                    val bx = 19 + idx * 9 + 3
                    drawPixelText(bmp, lbl, bx - textWidth(lbl, FONT_3X5) / 2, 160, p.lcdRule, FONT_3X5)
                }
                for (i in 0 until 15) {
                    val bx = 19 + i * 9
                    paint.color = p.lcdGhost
                    canvas.drawRect(bx.toFloat(), 168f, (bx + 7).toFloat(), 179f, paint)
                    paint.color = p.lcdRule
                    val tickH = if (i == 0 || i == 4 || i == 7 || i == 11 || i == 14) 3 else 2
                    canvas.drawLine((bx + 3).toFloat(), 181f, (bx + 3).toFloat(), (181 + tickH).toFloat(), paint)
                }
            } else {
                // Static non-ARM clean sub-header (honest model spec, zero fake active indicators)
                val info = "BAND 9 ACTIVE · 5ATM"
                drawPixelText(bmp, info, (172 - textWidth(info, FONT_3X5)) / 2, 154, p.lcdRule, FONT_3X5)
            }

            paint.color = p.lcdRule
            canvas.drawLine(13f, 189f, 159f, 189f, paint)
            canvas.drawLine(13f, 286f, 159f, 286f, paint)
            canvas.drawLine(74f, 290f, 74f, 308f, paint)
            paint.color = p.lcdLight
            canvas.drawLine(13f, 190f, 159f, 190f, paint)
            canvas.drawLine(13f, 287f, 159f, 287f, paint)
        }

        // Ghosted 88 segments (when enabled and not using custom photo)
        if (cfg.showGhosts && cfg.customPhoto == null) {
            val ghostStep = renderStepsDigit(8, p.lcdGhost, null, ghostAll = true)
            for (sx in intArrayOf(13, 25, 37, 49, 61, 112, 124, 136, 148)) {
                canvas.drawBitmap(ghostStep, sx.toFloat(), 16f, null)
            }
            val ghostTime = renderTimeDigit(8, p.lcdGhost, null, ghostAll = true)
            for (tx in intArrayOf(12, 47, 93, 128)) {
                canvas.drawBitmap(ghostTime, tx.toFloat(), 204f, null)
            }
            val ghostDate = renderDateDigit(8, p.lcdGhostSoft, null, ghostAll = true)
            for (dx in intArrayOf(14, 24, 40, 50, 89, 99, 109)) {
                canvas.drawBitmap(ghostDate, dx.toFloat(), 293f, null)
            }
        }

        // Colon ':' between HH and MM (x=83..88): ghosted in Live ARM mode (blinks via ARM code!), solid otherwise
        for (cy in intArrayOf(223, 251)) {
            if (isLive) {
                paint.color = p.lcdGhost
                canvas.drawRect(83f, cy.toFloat(), 89f, (cy + 8).toFloat(), paint)
            } else {
                paint.color = dropColor
                canvas.drawRect(85f, (cy + 2).toFloat(), 91f, (cy + 10).toFloat(), paint)
                paint.color = inkColor
                canvas.drawRect(83f, cy.toFloat(), 89f, (cy + 8).toFloat(), paint)
            }
        }

        // Date slash '/' in gap x=34..39
        val slashPts = listOf(38 to 294, 38 to 295, 37 to 296, 37 to 297, 36 to 298, 36 to 299, 35 to 300, 35 to 301, 34 to 302, 34 to 303)
        for ((sx, sy) in slashPts) {
            bmp.setPixel(sx + 1, sy + 1, dropColor)
            bmp.setPixel(sx + 2, sy + 1, dropColor)
        }
        for ((sx, sy) in slashPts) {
            bmp.setPixel(sx, sy, inkColor)
            bmp.setPixel(sx + 1, sy, inkColor)
        }

        // Battery '%' sign at x=122, y=296
        drawPixelText(bmp, "%", 122, 296, inkColor, FONT_5X7, shadow = dropColor)

        return bmp
    }

    private fun drawCenterCropPhoto(canvas: Canvas, src: Bitmap, dstW: Int, dstH: Int) {
        val scale = maxOf(dstW.toFloat() / src.width, dstH.toFloat() / src.height)
        val sw = (dstW / scale).toInt().coerceAtMost(src.width)
        val sh = (dstH / scale).toInt().coerceAtMost(src.height)
        val sx = (src.width - sw) / 2
        val sy = (src.height - sh) / 2
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, dstW, dstH), paint)
    }

    private fun drawLcdPanel(bmp: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int, p: ThemePreset) {
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        paint.color = CASE_BEVEL
        c.drawRoundRect(RectF((x0 - 3).toFloat(), (y0 - 3).toFloat(), (x1 + 4).toFloat(), (y1 + 4).toFloat()), 12f, 12f, paint)
        paint.color = CASE_GROOVE
        c.drawRoundRect(RectF((x0 - 2).toFloat(), (y0 - 2).toFloat(), (x1 + 3).toFloat(), (y1 + 3).toFloat()), 11f, 11f, paint)
        paint.color = p.lcdShad1
        c.drawRoundRect(RectF(x0.toFloat(), y0.toFloat(), (x1 + 1).toFloat(), (y1 + 1).toFloat()), 9f, 9f, paint)
        paint.color = p.lcdShad2
        c.drawRoundRect(RectF((x0 + 2).toFloat(), (y0 + 2).toFloat(), (x1 + 1).toFloat(), (y1 + 1).toFloat()), 8f, 8f, paint)
        paint.color = p.lcdBase
        c.drawRoundRect(RectF((x0 + 4).toFloat(), (y0 + 4).toFloat(), x1.toFloat(), y1.toFloat()), 7f, 7f, paint)
    }

    private fun timeSegmentPolys(): Map<Char, List<Pair<Float, Float>>> {
        val x0 = 2f; val x1 = 29f
        val y0 = 3f; val ym = 37f; val y1 = 71f
        val t = 6f; val h = 3f
        return mapOf(
            'A' to listOf(x0 + 2 to y0, x1 - 2 to y0, x1 - t - 1 to y0 + t, x0 + t + 1 to y0 + t),
            'D' to listOf(x0 + t + 1 to y1 - t, x1 - t - 1 to y1 - t, x1 - 2 to y1, x0 + 2 to y1),
            'G' to listOf(x0 + h + 1 to ym, x0 + t + 1 to ym - h, x1 - t - 1 to ym - h, x1 - h - 1 to ym, x1 - t - 1 to ym + h, x0 + t + 1 to ym + h),
            'F' to listOf(x0 to y0 + 2, x0 + t to y0 + t + 2, x0 + t to ym - h - 2, x0 + h - 1 to ym - 1, x0 to ym - h),
            'B' to listOf(x1 to y0 + 2, x1 to ym - h, x1 - h + 1 to ym - 1, x1 - t to ym - h - 2, x1 - t to y0 + t + 2),
            'E' to listOf(x0 to ym + h, x0 + h - 1 to ym + 1, x0 + t to ym + h + 2, x0 + t to y1 - t - 2, x0 to y1 - 2),
            'C' to listOf(x1 to ym + h, x1 to y1 - 2, x1 - t to y1 - t - 2, x1 - t to ym + h + 2, x1 - h + 1 to ym + 1),
        )
    }

    private fun drawPoly(canvas: Canvas, pts: List<Pair<Float, Float>>, dx: Float, dy: Float, paint: Paint) {
        val path = Path()
        pts.forEachIndexed { idx, (px, py) ->
            if (idx == 0) path.moveTo(px + dx, py + dy) else path.lineTo(px + dx, py + dy)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun renderTimeDigit(d: Int, color: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val segs = timeSegmentPolys()
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!
        if (shadow != null) {
            paint.color = shadow
            for (ch in active) drawPoly(c, segs[ch]!!, 2f, 2f, paint)
        }
        paint.color = color
        for (ch in active) drawPoly(c, segs[ch]!!, 0f, 0f, paint)
        return bmp
    }

    private fun renderStepsDigit(d: Int, color: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(12, 28, Bitmap.Config.ARGB_8888)
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!
        val map = mapOf(
            'A' to ((2..8).map { it to 3 } + (3..7).map { it to 4 }),
            'D' to ((3..7).map { it to 22 } + (2..8).map { it to 23 }),
            'G' to ((3..7).map { it to 12 } + (2..8).map { it to 13 } + (3..7).map { it to 14 }),
            'F' to ((4..11).map { 1 to it } + (5..11).map { 2 to it }),
            'B' to ((4..11).map { 9 to it } + (5..11).map { 8 to it }),
            'E' to ((15..22).map { 1 to it } + (15..21).map { 2 to it }),
            'C' to ((15..22).map { 9 to it } + (15..21).map { 8 to it }),
        )
        val coords = HashSet<Pair<Int, Int>>()
        for (ch in active) coords.addAll(map[ch]!!)
        if (shadow != null) {
            for ((x, y) in coords) if (x + 1 < 12 && y + 1 < 28) bmp.setPixel(x + 1, y + 1, shadow)
        }
        for ((x, y) in coords) bmp.setPixel(x, y, color)
        return bmp
    }

    private fun renderDateDigit(d: Int, color: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(10, 14, Bitmap.Config.ARGB_8888)
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!
        val map = mapOf(
            'A' to ((2..6).map { it to 1 } + (3..5).map { it to 2 }),
            'D' to ((2..6).map { it to 11 } + (3..5).map { it to 10 }),
            'G' to (2..6).map { it to 6 },
            'F' to ((2..5).map { 1 to it } + (3..5).map { 2 to it }),
            'B' to ((2..5).map { 7 to it } + (3..5).map { 6 to it }),
            'E' to ((7..10).map { 1 to it } + (7..9).map { 2 to it }),
            'C' to ((7..10).map { 7 to it } + (7..9).map { 6 to it }),
        )
        val coords = HashSet<Pair<Int, Int>>()
        for (ch in active) coords.addAll(map[ch]!!)
        if (shadow != null) {
            for ((x, y) in coords) if (x + 1 < 10 && y + 1 < 14) bmp.setPixel(x + 1, y + 1, shadow)
        }
        for ((x, y) in coords) bmp.setPixel(x, y, color)
        return bmp
    }

    private fun renderDateSlash(color: Int, shadow: Int): Bitmap {
        val bmp = Bitmap.createBitmap(14, 14, Bitmap.Config.ARGB_8888)
        drawPixelText(bmp, "/", 4, 3, color, FONT_5X7, shadow = shadow)
        return bmp
    }

    private fun renderBatteryIcon(level: Int, ink: Int, drop: Int, ghost: Int): Bitmap {
        val bmp = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        paint.style = Paint.Style.STROKE; paint.color = drop
        c.drawRect(2f, 3f, 20f, 12f, paint)
        paint.style = Paint.Style.FILL
        c.drawRect(21f, 5f, 24f, 11f, paint)
        paint.style = Paint.Style.STROKE; paint.color = ink
        c.drawRect(1f, 2f, 19f, 11f, paint)
        paint.style = Paint.Style.FILL
        c.drawRect(20f, 4f, 23f, 10f, paint)

        val barsX = intArrayOf(3, 6, 9, 12, 15)
        paint.color = ghost
        for (bx in barsX) c.drawRect(bx.toFloat(), 4f, (bx + 2).toFloat(), 10f, paint)
        paint.color = ink
        var col = 0
        for (bx in barsX) {
            for (dx in 0..1) {
                if (col < level) c.drawLine((bx + dx).toFloat(), 4f, (bx + dx).toFloat(), 10f, paint)
                col++
            }
        }
        return bmp
    }

    private fun renderLabelSteps(ink: Int, drop: Int): Bitmap {
        val bmp = Bitmap.createBitmap(50, 20, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.STROKE }
        paint.color = drop; c.drawRect(2f, 3f, 47f, 15f, paint)
        paint.color = ink; c.drawRect(1f, 2f, 46f, 14f, paint)
        val tw = textWidth("STEPS", FONT_5X7)
        drawPixelText(bmp, "STEPS", 1 + (46 - tw) / 2, 5, ink, FONT_5X7, shadow = drop)
        return bmp
    }

    private fun renderLabelKcal(ink: Int, drop: Int): Bitmap {
        val bmp = Bitmap.createBitmap(36, 20, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.STROKE }
        paint.color = drop; c.drawRect(2f, 5f, 34f, 17f, paint)
        paint.color = ink; c.drawRect(1f, 4f, 33f, 16f, paint)
        val tw = textWidth("KCAL", FONT_5X7)
        drawPixelText(bmp, "KCAL", 1 + (33 - tw) / 2, 7, ink, FONT_5X7, shadow = drop)
        return bmp
    }

    private fun textWidth(text: String, font: Map<Char, List<String>>, spacing: Int = 1): Int {
        if (text.isEmpty()) return 0
        return text.sumOf { (font[it]?.firstOrNull()?.length ?: 3) + spacing } - spacing
    }

    private fun drawPixelText(
        bmp: Bitmap,
        text: String,
        x: Int,
        y: Int,
        color: Int,
        font: Map<Char, List<String>>,
        spacing: Int = 1,
        shadow: Int? = null,
    ) {
        val w = bmp.width; val h = bmp.height
        if (shadow != null) {
            var cx = x
            for (ch in text) {
                val g = font[ch] ?: font[' ']!!
                for (r in g.indices) {
                    val row = g[r]
                    for (k in row.indices) {
                        if (row[k] == '1') {
                            val tx = cx + k + 1; val ty = y + r + 1
                            if (tx in 0 until w && ty in 0 until h) bmp.setPixel(tx, ty, shadow)
                        }
                    }
                }
                cx += g[0].length + spacing
            }
        }
        var cx = x
        for (ch in text) {
            val g = font[ch] ?: font[' ']!!
            for (r in g.indices) {
                val row = g[r]
                for (k in row.indices) {
                    if (row[k] == '1') {
                        val tx = cx + k; val ty = y + r
                        if (tx in 0 until w && ty in 0 until h) bmp.setPixel(tx, ty, color)
                    }
                }
            }
            cx += g[0].length + spacing
        }
    }
}
