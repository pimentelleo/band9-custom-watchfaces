package com.pimentel.band9uploader.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import com.pimentel.band9uploader.protocol.XiaomiCrypto
import com.pimentel.band9uploader.protocol.XiaomiProto
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Loads installed Android app icons and encodes them into the exact pixel format requested
 * by Xiaomi Band 8/9/9 Active via PREPARE_APP_ICON (type=7, subtype=15) & MASS_DATA_TYPE_APP_ICON (50).
 *
 * Rendering pipeline:
 * - Clones & mutates drawables to avoid shared-state bounds corruption with PackageManager/UI.
 * - Supersamples at 2x and renders AdaptiveIconDrawable background + foreground at the exact
 *   Android 108dp -> 72dp safe viewport, then applies a smooth anti-aliased circular mask so
 *   uploaded icons match Band 9 Active's native circular ROM icons (WhatsApp, Teams, etc.).
 * - Preserves aspect ratio for legacy non-adaptive drawables and circularly masks opaque squares.
 */
object NotificationIconEncoder {

    // wear_common.proto ImageFormat
    const val FMT_RGB_565_LE = 0
    const val FMT_RGB_565_BE = 1
    const val FMT_XRGB_8888_LE = 2
    const val FMT_ARGB_8888_LE = 3
    const val FMT_RGB_888 = 4
    const val FMT_JPEG = 5
    const val FMT_PNG = 6
    const val FMT_ARGB_8565_LE = 7
    const val FMT_ABGR_8565_LE = 8

    // Band 9 Active (N69) firmware caps notify_icon_head package keys at 28-31 bytes (32B with NUL)
    const val MAX_WIRE_APP_ID_LEN = 28
    /** Virtual Band 9 Active package IDs for PC Bridge notifications (rendered as crisp 28px circular badges). */
    const val VIRTUAL_PC_GITHUB_PKG = "b9.pc.github"
    const val VIRTUAL_PC_WINDOWS_PKG = "b9.pc.win"
    /**
     * Default icon cache epoch starts at 2 so upgrading past the v2.15.0 two-part upload bug
     * automatically gives every non-ROM app a clean flash slot on Band 9 Active without a factory reset.
     */
    const val DEFAULT_ICON_CACHE_EPOCH = 2

    private val BUILT_IN_ROM_PACKAGES = setOf(
        "phone",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.microsoft.teams",
        "com.instagram.android",
        "com.google.android.youtube",
        "com.twitter.android",
        "jp.naver.line.android",
        "tv.twitch.android.app",
        "com.facebook.orca",
        "com.facebook.katana",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.discord",
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        "com.snapchat.android",
        "com.skype.raider",
        "com.viber.voip",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
    )

    fun isBuiltInRomPackage(packageName: String): Boolean =
        packageName in BUILT_IN_ROM_PACKAGES || packageName.startsWith("b9.nav.") || packageName.startsWith("b9.pc.")

    /**
     * Maps an Android package name to a deterministic <=28-char wire `app_id` for Band 9 Active.
     *
     * Built-in ROM apps keep their exact package name so the watch renders its native ROM icons.
     * Non-ROM apps incorporate [epoch] so stale/corrupted flash icon slots can be cleanly bypassed
     * without factory-resetting the watch or invoking N69's broken unsolicited PREPARE_APP_ICON path.
     */
    fun wireAppId(packageName: String, epoch: Int): String {
        val clean = packageName.trim()
        if (clean.isEmpty() || epoch <= 1 || isBuiltInRomPackage(clean)) return clean
        val prefix = "i$epoch."
        val direct = prefix + clean
        if (direct.length <= MAX_WIRE_APP_ID_LEN) return direct
        val hash6 = String.format(Locale.ROOT, "%06x", XiaomiCrypto.crc32(clean.toByteArray(Charsets.UTF_8)) and 0xFFFFFF)
        val head = "$prefix$hash6."
        val tailLen = (MAX_WIRE_APP_ID_LEN - head.length).coerceAtLeast(1)
        return head + clean.takeLast(tailLen)
    }

    /**
     * Computes the MASS upload slice size.
     *
     * CRITICAL N69 firmware invariant (verified at 0x100e2010 -> 0x100f546c -> 0x100355ac):
     * For MASS_DATA_TYPE_APP_ICON (50), Band 9 Active erases the 4KB icon flash sector and writes
     * 2352 bytes on EVERY received slice without reassembling multi-part chunks. Sending an app icon
     * in 2 parts overwrites the entire icon with Part 2 (330B) + 2022B of freed heap memory!
     * Therefore app icons MUST be sent in a single contiguous slice whenever they fit inside the
     * peer's SAR V2 max packet size (32 KB on N69).
     */
    fun resolveUploadChunkSize(
        dataType: Int,
        negotiatedChunkSize: Int,
        payloadSize: Int,
        peerMaxPacketSize: Int = 32_768,
    ): Int {
        if (dataType == XiaomiProto.MASS_DATA_TYPE_APP_ICON) {
            val maxSlice = (peerMaxPacketSize - 16).coerceAtLeast(4096)
            val neededForSingleSlice = payloadSize + 4
            if (neededForSingleSlice <= maxSlice) {
                return maxOf(negotiatedChunkSize, neededForSingleSlice)
            }
            return if (negotiatedChunkSize > 4) negotiatedChunkSize else maxSlice
        }
        return if (negotiatedChunkSize > 4) negotiatedChunkSize else 2048
    }

    fun formatName(fmt: Int): String = when (fmt) {
        FMT_RGB_565_LE -> "RGB565_LE"
        FMT_RGB_565_BE -> "RGB565_BE"
        FMT_XRGB_8888_LE -> "XRGB8888_LE"
        FMT_ARGB_8888_LE -> "ARGB8888_LE"
        FMT_RGB_888 -> "RGB888"
        FMT_JPEG -> "JPEG"
        FMT_PNG -> "PNG"
        FMT_ARGB_8565_LE -> "ARGB8565_LE"
        FMT_ABGR_8565_LE -> "ABGR8565_LE"
        else -> "FMT($fmt)"
    }

    /**
     * Loads the app's original high-resolution icon directly from its APK resources so OEM
     * launcher icon packs / Material You monochrome themes never replace the real app logo.
     */
    fun loadAppIcon(context: Context, packageName: String): Drawable? {
        if (packageName.isBlank()) return null
        if (packageName == VIRTUAL_PC_GITHUB_PKG || packageName == VIRTUAL_PC_WINDOWS_PKG) {
            return BitmapDrawable(context.resources, renderVirtualPcBadge(112, isGithub = packageName == VIRTUAL_PC_GITHUB_PKG))
        }
        val pm = context.packageManager
        try {
            val appInfo = pm.getApplicationInfo(packageName, 0)
            if (appInfo.icon != 0) {
                val res = pm.getResourcesForApplication(appInfo)
                val apkIcon = res.getDrawableForDensity(appInfo.icon, DisplayMetrics.DENSITY_XXXHIGH, null)
                if (apkIcon != null) return apkIcon
            }
        } catch (_: Exception) {
            // Fall back to PackageManager.getApplicationIcon below
        }
        return try {
            pm.getApplicationIcon(packageName)
        } catch (_: Exception) {
            null
        }
    }

    fun encodeAppIcon(context: Context, packageName: String, pixelFormat: Int, sizePx: Int): ByteArray? {
        val drawable = loadAppIcon(context, packageName) ?: return null
        val safeSize = sizePx.coerceIn(16, 128)
        val bmp = renderDrawable(drawable, safeSize)
        return try {
            when (pixelFormat) {
                FMT_PNG -> {
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
                FMT_JPEG -> {
                    val opaque = flattenOnBlack(bmp)
                    val out = ByteArrayOutputStream()
                    opaque.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    opaque.recycle()
                    out.toByteArray()
                }
                else -> {
                    val pixels = IntArray(safeSize * safeSize)
                    bmp.getPixels(pixels, 0, safeSize, 0, 0, safeSize, safeSize)
                    encodePixels(pixels, pixelFormat)
                }
            }
        } finally {
            bmp.recycle()
        }
    }

    /** Pure-JVM pixel encoder (unit-tested without Android Bitmap runtime). */
    fun encodePixels(pixels: IntArray, pixelFormat: Int): ByteArray? = when (pixelFormat) {
        FMT_RGB_565_LE -> encodeRgb565(pixels, littleEndian = true)
        FMT_RGB_565_BE -> encodeRgb565(pixels, littleEndian = false)
        FMT_XRGB_8888_LE, FMT_ARGB_8888_LE -> encodeArgb8888(pixels)
        FMT_RGB_888 -> encodeRgb888(pixels)
        FMT_ARGB_8565_LE -> encodeArgb8565(pixels, swapRedBlue = false)
        FMT_ABGR_8565_LE -> encodeArgb8565(pixels, swapRedBlue = true)
        else -> null
    }

    /**
     * Pure-JVM detector for unmasked legacy square icons: returns true when all 4 corner pixels
     * (1px inset from edges) are fully opaque (alpha >= 240).
     */
    internal fun hasOpaqueSquareCorners(pixels: IntArray, width: Int, height: Int): Boolean {
        if (width < 4 || height < 4 || pixels.size < width * height) return false
        val m = 1
        val corners = intArrayOf(
            pixels[m * width + m],
            pixels[m * width + (width - 1 - m)],
            pixels[(height - 1 - m) * width + m],
            pixels[(height - 1 - m) * width + (width - 1 - m)],
        )
        return corners.all { ((it ushr 24) and 0xFF) >= 240 }
    }

    /**
     * Pure-JVM anti-aliased circular badge mask matching Xiaomi Band 9 Active native ROM icons.
     * Pixels outside the inscribed circle become 0x00000000; boundary pixels smoothly anti-alias.
     */
    internal fun applyCircularMaskToPixels(pixels: IntArray, width: Int, height: Int): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return pixels.copyOf()
        val out = IntArray(width * height)
        val cx = width / 2.0
        val cy = height / 2.0
        val radius = minOf(width, height) / 2.0 - 0.5
        for (y in 0 until height) {
            val dy = (y + 0.5) - cy
            val rowOff = y * width
            for (x in 0 until width) {
                val p = pixels[rowOff + x]
                val srcA = (p ushr 24) and 0xFF
                if (srcA == 0) {
                    out[rowOff + x] = 0
                    continue
                }
                val dist = hypot((x + 0.5) - cx, dy)
                val cov = (radius + 0.5 - dist).coerceIn(0.0, 1.0)
                val outA = (srcA * cov).roundToInt().coerceIn(0, 255)
                out[rowOff + x] = if (outA == 0) 0 else ((outA shl 24) or (p and 0x00FFFFFF))
            }
        }
        return out
    }

    private fun renderDrawable(drawable: Drawable, size: Int): Bitmap {
        val cloned = (drawable.constantState?.newDrawable() ?: drawable).mutate()
        val ss = (size * 4).coerceAtMost(256) // 4x supersampling for crisp 28x28 vector curves & circular edge
        val raw = Bitmap.createBitmap(ss, ss, Bitmap.Config.ARGB_8888)
        val shouldMask: Boolean

        try {
            val canvas = Canvas(raw)
            if (cloned is AdaptiveIconDrawable) {
                // Exact Android 108dp -> 72dp adaptive viewport: overhang is 18dp per side = 18/72 = 25% of viewport
                val inset = (ss * 0.25f).roundToInt()
                cloned.background?.let { bg ->
                    bg.setBounds(-inset, -inset, ss + inset, ss + inset)
                    bg.draw(canvas)
                }
                cloned.foreground?.let { fg ->
                    fg.setBounds(-inset, -inset, ss + inset, ss + inset)
                    fg.draw(canvas)
                }
                shouldMask = true
            } else {
                val iw = cloned.intrinsicWidth
                val ih = cloned.intrinsicHeight
                if (iw > 0 && ih > 0 && iw != ih) {
                    val scale = minOf(ss.toFloat() / iw, ss.toFloat() / ih)
                    val dw = (iw * scale).roundToInt().coerceIn(1, ss)
                    val dh = (ih * scale).roundToInt().coerceIn(1, ss)
                    val left = (ss - dw) / 2
                    val top = (ss - dh) / 2
                    cloned.setBounds(left, top, left + dw, top + dh)
                } else {
                    cloned.setBounds(0, 0, ss, ss)
                }
                cloned.draw(canvas)
                val ssPixels = IntArray(ss * ss)
                raw.getPixels(ssPixels, 0, ss, 0, 0, ss, ss)
                shouldMask = hasOpaqueSquareCorners(ssPixels, ss, ss)
            }

            val prepared = if (shouldMask) applyCircularMaskBitmap(raw) else raw
            return try {
                Bitmap.createScaledBitmap(prepared, size, size, true)
            } finally {
                if (prepared !== raw) prepared.recycle()
            }
        } finally {
            raw.recycle()
        }
    }

    private fun applyCircularMaskBitmap(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = minOf(w, h) / 2f - 0.5f
        c.drawCircle(w / 2f, h / 2f, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * Synthesizes crisp circular badges for virtual PC notification packages (`b9.pc.github` & `b9.pc.win`)
     * so Windows notifications display a clean GitHub/Copilot or PC emblem on Band 9 Active.
     */
    private fun renderVirtualPcBadge(size: Int, isGithub: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = size.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Outer circular badge
        p.color = if (isGithub) Color.rgb(24, 29, 36) else Color.rgb(20, 44, 56)
        c.drawCircle(s * 0.5f, s * 0.5f, s * 0.48f, p)

        // Subtle crisp rim
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.055f
        p.color = if (isGithub) Color.rgb(168, 213, 157) else Color.rgb(92, 224, 140)
        c.drawCircle(s * 0.5f, s * 0.5f, s * 0.45f, p)
        p.style = Paint.Style.FILL

        if (isGithub) {
            // Clean white Octocat/Copilot silhouette: rounded head + ears + visor eyes
            p.color = Color.WHITE
            // Ears
            val leftEar = Path().apply {
                moveTo(s * 0.28f, s * 0.42f)
                lineTo(s * 0.30f, s * 0.21f)
                lineTo(s * 0.45f, s * 0.31f)
                close()
            }
            val rightEar = Path().apply {
                moveTo(s * 0.72f, s * 0.42f)
                lineTo(s * 0.70f, s * 0.21f)
                lineTo(s * 0.55f, s * 0.31f)
                close()
            }
            c.drawPath(leftEar, p)
            c.drawPath(rightEar, p)
            // Head + shoulders
            c.drawOval(RectF(s * 0.24f, s * 0.28f, s * 0.76f, s * 0.70f), p)
            c.drawRoundRect(RectF(s * 0.34f, s * 0.64f, s * 0.66f, s * 0.86f), s * 0.12f, s * 0.12f, p)
            // Dark visor eyes so it reads cleanly even at 28x28
            p.color = Color.rgb(24, 29, 36)
            c.drawCircle(s * 0.41f, s * 0.49f, s * 0.055f, p)
            c.drawCircle(s * 0.59f, s * 0.49f, s * 0.055f, p)
        } else {
            // Clean white desktop monitor + stand emblem
            p.color = Color.WHITE
            c.drawRoundRect(RectF(s * 0.22f, s * 0.26f, s * 0.78f, s * 0.64f), s * 0.07f, s * 0.07f, p)
            p.color = Color.rgb(20, 44, 56)
            c.drawRoundRect(RectF(s * 0.28f, s * 0.32f, s * 0.72f, s * 0.58f), s * 0.03f, s * 0.03f, p)
            p.color = Color.rgb(92, 224, 140)
            c.drawRect(RectF(s * 0.44f, s * 0.64f, s * 0.56f, s * 0.74f), p)
            c.drawRoundRect(RectF(s * 0.34f, s * 0.72f, s * 0.66f, s * 0.79f), s * 0.03f, s * 0.03f, p)
        }
        return bmp
    }

    private fun flattenOnBlack(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)
        c.drawBitmap(src, 0f, 0f, null)
        return out
    }

    private fun premultiplyOnBlack(argb: Int): Triple<Int, Int, Int> {
        val a = (argb ushr 24) and 0xFF
        val r = (((argb ushr 16) and 0xFF) * a) / 255
        val g = (((argb ushr 8) and 0xFF) * a) / 255
        val b = ((argb and 0xFF) * a) / 255
        return Triple(r, g, b)
    }

    private fun encodeRgb565(pixels: IntArray, littleEndian: Boolean): ByteArray {
        val bb = ByteBuffer.allocate(pixels.size * 2)
            .order(if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        for (p in pixels) {
            val (r, g, b) = premultiplyOnBlack(p)
            val v = ((r and 0xF8) shl 8) or ((g and 0xFC) shl 3) or ((b and 0xF8) ushr 3)
            bb.putShort(v.toShort())
        }
        return bb.array()
    }

    private fun encodeRgb888(pixels: IntArray): ByteArray {
        val out = ByteArray(pixels.size * 3)
        var i = 0
        for (p in pixels) {
            val (r, g, b) = premultiplyOnBlack(p)
            out[i++] = r.toByte()
            out[i++] = g.toByte()
            out[i++] = b.toByte()
        }
        return out
    }

    private fun encodeArgb8565(pixels: IntArray, swapRedBlue: Boolean): ByteArray {
        val bb = ByteBuffer.allocate(pixels.size * 3).order(ByteOrder.LITTLE_ENDIAN)
        for (p in pixels) {
            val a = (p ushr 24) and 0xFF
            if (a == 0) {
                bb.putShort(0)
                bb.put(0)
                continue
            }
            val r = (p ushr 19) and 0x1F
            val g = (p ushr 10) and 0x3F
            val b = (p ushr 3) and 0x1F
            val c565 = if (swapRedBlue) ((b shl 11) or (g shl 5) or r) else ((r shl 11) or (g shl 5) or b)
            bb.putShort(c565.toShort())
            bb.put(a.toByte())
        }
        return bb.array()
    }

    private fun encodeArgb8888(pixels: IntArray): ByteArray {
        val bb = ByteBuffer.allocate(pixels.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (p in pixels) {
            bb.putInt(if ((p ushr 24) == 0) 0 else p)
        }
        return bb.array()
    }
}
