package com.pimentel.band9uploader.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads installed Android app icons and encodes them into the exact pixel format requested
 * by Xiaomi Band 8/9/9 Active via PREPARE_APP_ICON (type=7, subtype=15) & MASS_DATA_TYPE_APP_ICON (50).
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

    fun loadAppIcon(context: Context, packageName: String): Drawable? {
        if (packageName.isBlank()) return null
        return try {
            context.packageManager.getApplicationIcon(packageName)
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

    private fun renderDrawable(drawable: Drawable, size: Int): Bitmap {
        val origBounds = drawable.copyBounds()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        drawable.setBounds(origBounds)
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
        for (p in pixels) bb.putInt(p)
        return bb.array()
    }
}
