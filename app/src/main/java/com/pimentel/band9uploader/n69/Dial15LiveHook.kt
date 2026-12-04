package com.pimentel.band9uploader.n69

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/**
 * Hardware-verified ARMv8-M (Cortex-M33 / Star-MC1 Thumb-2) live-widget extension
 * for Xiaomi Smart Band 9 Active `dial15_nine` watchfaces.
 *
 * Reproducible C source & linker script live in `firmware_hook/dial15_live_hook.c`
 * and `firmware_hook/hook.ld` (compiled with Android NDK clang --target=thumbv8m.main-none-eabi -fPIC -Oz).
 *
 * What it replaces inside `dial15_nine`'s `app.so`:
 * - 0x43c2: AMS_Malloc(0x6c) -> AMS_Malloc(0xe0) for 27 extra LVGL widget pointers + last_sec cache
 * - 0x5800: APP_OnCreate hook -> on_create_ext (0x5b35)
 * - 0x4ea4: 500ms RTC timer tail-jump -> on_tick_ext (0x5cb9)
 * - 0x5a64..0x5eac (1,096 bytes): DL_UserStyleInit_ext + on_create_ext + on_tick_ext + helpers
 * - 0x5ea8 (2 bytes): configurable RGB565 active LCD ink color (`g_live_ink_rgb565`)
 *
 * All container CRC-16/XMODEM checksums (app.so at 0x0100, resource.so at 0x014c) are
 * recalculated after patching.
 */
object Dial15LiveHook {

    private const val EXPECTED_APP_OFF = 0x1000
    private const val EXPECTED_APP_SIZE = 0x7D6C
    private const val CAVE_OFF = 0x5A64
    private const val CAVE_SIZE = 1096
    private const val DATA_OFF = 0x6708
    private const val DATA_SIZE = 104
    private const val CFG_OFF = 0x6750               // 32-byte naturally aligned hook_cfg_t

    private const val MALLOC_OFF = 0x43C2
    private const val CREATE_LIT_OFF = 0x5800
    private const val TICK_LIT_OFF = 0x4EA4
    private const val AMS_NAME_OFF = 0x613C          // "dial_15\0" (8 bytes, referenced by UX_DialWfGetName & app_info.name)
    private const val TITLE_TABLE_OFF = 0x61DA       // 20 x 64-byte localized title slots ("dial_fifteen\0")
    private const val TITLE_SLOT_STRIDE = 64
    private const val TITLE_SLOT_COUNT = 20

    private const val ORIG_CREATE_LIT = 0xFFFFF445.toInt()
    private const val ORIG_TICK_LIT = 0xFFFFFD3B.toInt()
    private const val V1_CREATE_LIT = 0x000003A9
    private const val V1_TICK_LIT = 0x00000E23
    private const val V2_0_CREATE_LIT = 0x00000363
    private const val V2_0_TICK_LIT = 0x00000E3D
    private const val V2_1_TICK_LIT = 0x00000E49
    private const val V2_CREATE_LIT = 0x00000365
    private const val V2_TICK_LIT = 0x00000E4B

    // Exact 1,096-byte Thumb-2 PIC binary compiled from firmware_hook/dial15_live_hook.c
    // (v2.2: strict SUBALIGN(4) + -falign-functions=4 + -mno-unaligned-access + 4B-aligned anim table,
    //  verified 0 faults + exact LVGL widget types/sizes/literal pools in Unicorn)
    private const val HOOK_CODE_BASE64 =
        "LenwQQDwGvoERkf2OCAAJiUYRvJQcATrAAhH9qwAJxhILgTQ+WyoGYhHCDb450X2GSAhGNf47ACIRwAm" +
        "Ay4Iv73o8IErIAEuCL8ZIAAuCL87IFf4IEA6bgAhACUgRpBHJrFARgEuGL8CMAWIOm8gRilGkEe6ayBG" +
        "/yGQR9f4zCAgRgAhkEcBNtjn1NQt6fBPh7AA8NP5R/Y0IUNYACt40EbyaHED8QwGT/AACAFEBpFG8gRx" +
        "AUQFkUbyCHEBRACRRvJQcQDrAQub+B0Qu/gQoAHwBAIBIYHqkgEEkUf2rAECkEUY1ekVkAOQAZO48RcP" +
        "LdBW+ChwP7O48QMPBtgGmBD4CEAL60gAgoga4LjxCw8F2AWYu/gSIBD4CEAR4AWY3ekDIRD4CEA4RpBH" +
        "UkYK8R4AuPEWDwi/Aka48RAPCL8CRjhGIUbIRwjxAQjO5934BIDV+NwwACGEIgjxbAc4RphHT/D/MMj4" +
        "2ACb+B0AgQc91bv4FJATJJosDdC7+BYgKEYhRkD2BzMA8B75AccJNPLnB7C96PCPN0gI8agGqfEKBIYn" +
        "gkacLwjQKEY5RiJGU0YA8An5AcYLN/TnCPGwBg4kKEZiLAjQIUZKRkDyCUMA8Pr4AcYMNPPnZiFKRkDy" +
        "EkMA8PH4yPjUAJv4HQDABxXQu/gMIJv4HBAoRkD2BgMA8OL4m/gcELv4DiDI+MwAKEZA9gYDAPDX+Mj4" +
        "0ACb+B4A6LEoIQjx3AZP9IA4ASgIvxQhAJgAJ0QYBS8Q0FT4JwAI6tAxwPMOQlMYwbLA8wciKEYA8Lj4" +
        "RvgnAAE37OcCmUf2FCAIRNX4vBCIRwewvejwTwDwArgKDgIALen+TwDw3PgERkT20TAgRIBHR/Y0IFT4" +
        "ALC78QAPDNBH9hQgVPgAkLnxOw+Iv0/wAAnb+NgQSUUB0b3o/o8gRAvxbAVP8AAKy/jYkAGQRvJQcCBE" +
        "ApBH9qwAIEQHRoZtCfEDAE/qkAi68Q8PCdAAIcJFOL8BIVX4KgCwRwrxAQry59v4qAC4RqCxCiHY+Dxx" +
        "ufvx9UfySCEMRFT4JRC4RwXrhQBAQgTrwABQ+CkQ2/isALhHAZgL8bAExWgGLYi/ACUAJwcvCNDpG1T4" +
        "JwCx+oHxSQmwRwE39OfY+BQAgEeQ+G4B2/jUIAE4sPqA8EEJEEawRwnwAQXb+MwAhfABBCFGsEfb+NAA" +
        "IUawRwKYgH8BKAjRCfADACkBAygIvw8xgfAQBAPgEyQALQi/DCQL8dwFACcFLz/0gK8k+gfxVfgnAAHw" +
        "AQGwRwE38+ct6fhDBUZP9v9wiUYcRpBGI+oAB0/0lnC39QA/CL9P9KRwKVjV+IgBQGiIRwZG8LG39QA/" +
        "BNHqaDBGASGQRwrgrCC09YA/OL9kIClY1fj8MDBGACKYR2ttMEZJRkJGmEfV+Pgw4bLE8wciMEaYRzBG" +
        "vej4gwFIeERwRwC/WqH//w=="

    // 104-byte strictly 4-byte-aligned static table (0x6708..0x6744) + default hook_cfg_t (0x6750..0x676f)
    private const val HOOK_DATA_BASE64 =
        "DhgoMoZZY21wfIiUdg0ZJTE9EgAqiBSSbogUkiyQEARwkBAETKYUBDaGCghshgoIOooIBmqKCAaAgAyK" +
        "AAAAAAAAAAAAAAAA4hh7x8wAzADMAMwA3wD7ABAAJQGQAKgADC9dgFMDAAA="

    private val hookCodeTemplate: ByteArray by lazy {
        val raw = Base64.getDecoder().decode(HOOK_CODE_BASE64)
        require(raw.size == CAVE_SIZE) { "Invalid hook code template size: ${raw.size}" }
        raw
    }

    private val hookDataTemplate: ByteArray by lazy {
        val raw = Base64.getDecoder().decode(HOOK_DATA_BASE64)
        require(raw.size == DATA_SIZE) { "Invalid hook data template size: ${raw.size}" }
        raw
    }

    /** Convert Android ARGB int to LVGL 16-bit RGB565. */
    fun argbToRgb565(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return ((r ushr 3) shl 11) or ((g ushr 2) shl 5) or (b ushr 3)
    }

    /** Standard CRC-16/XMODEM (poly 0x1021, init 0x0000) used by N69 container entries 0x0100 & 0x014c. */
    fun crc16Xmodem(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = 0x0000
        for (i in offset until (offset + length)) {
            crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc
    }

    /** Recalculate and write CRC-16/XMODEM checksums for app.so (0x0100) and resource.so (0x014c). */
    fun updateContainerChecksums(bin: ByteArray) {
        if (bin.size < 0x160) return
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appOff = bb.getInt(0x0104)
        val appSize = bb.getInt(0x0108)
        if (appOff >= 0 && appSize > 0 && appOff + appSize <= bin.size) {
            bb.putInt(0x0100, crc16Xmodem(bin, appOff, appSize))
        }
        val resOff = bb.getInt(0x0150)
        val resSize = bb.getInt(0x0154)
        if (resOff >= 0 && resSize > 0 && resOff + resSize <= bin.size) {
            bb.putInt(0x014C, crc16Xmodem(bin, resOff, resSize))
        }
    }

    /**
     * Returns true if `bin` has the exact `dial15_nine` app.so layout (either stock or already live-patched).
     */
    fun canPatch(bin: ByteArray): Boolean {
        if (bin.size < EXPECTED_APP_OFF + EXPECTED_APP_SIZE) return false
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appOff = bb.getInt(0x0104)
        val appSize = bb.getInt(0x0108)
        if (appOff != EXPECTED_APP_OFF || appSize != EXPECTED_APP_SIZE) return false

        val m0 = bin[appOff + MALLOC_OFF].toInt() and 0xFF
        val m1 = bin[appOff + MALLOC_OFF + 1].toInt() and 0xFF
        val cLit = bb.getInt(appOff + CREATE_LIT_OFF)
        val tLit = bb.getInt(appOff + TICK_LIT_OFF)

        val isStock = (m0 == 0x6C && m1 == 0x20 && cLit == ORIG_CREATE_LIT && tLit == ORIG_TICK_LIT)
        val isV1Patched = (m0 == 0xE0 && m1 == 0x20 && cLit == V1_CREATE_LIT && tLit == V1_TICK_LIT)
        val isV2Patched = (m0 == 0xF8 && m1 == 0x20 &&
            (cLit == V2_CREATE_LIT || cLit == V2_0_CREATE_LIT) &&
            (tLit == V2_TICK_LIT || tLit == V2_1_TICK_LIT || tLit == V2_0_TICK_LIT))
        return isStock || isV1Patched || isV2Patched
    }

    /**
     * Patches the internal `app.so` AMS app name (`"dial_15"` -> `"dial_<id>"`, 2-digit 10..99),
     * localized carousel title slots (20 x 64B at 0x61da), container faceId (0x74), and official
     * N69 container filename (`N69_id_<id>_<HEX4>_dial_nine_v1.bin` at 0x0C..0x3C) so the Band 9 Active
     * on-watch carousel can switch to this watchface directly without AMS name mismatch/collision.
     */
    fun patchDial15IdentityInPlace(bin: ByteArray, faceId: Int, displayTitle: String): Boolean {
        if (faceId !in 10..99) return false
        if (bin.size < EXPECTED_APP_OFF + EXPECTED_APP_SIZE) return false
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appOff = bb.getInt(0x0104)
        val appSize = bb.getInt(0x0108)
        if (appOff != EXPECTED_APP_OFF || appSize != EXPECTED_APP_SIZE) return false

        // Verify 0x613c currently holds "dial_XX\0"
        val curPrefix = String(bin, appOff + AMS_NAME_OFF, 5, Charsets.US_ASCII)
        if (curPrefix != "dial_") return false

        // 1. Patch app.so AMS name "dial_XX\0" (exact 8 bytes in-place, zero relocation shifts!)
        val amsName = String.format(java.util.Locale.ROOT, "dial_%02d", faceId).toByteArray(Charsets.US_ASCII)
        System.arraycopy(amsName, 0, bin, appOff + AMS_NAME_OFF, 7)
        bin[appOff + AMS_NAME_OFF + 7] = 0

        // 2. Patch all 20 localized watchface title slots (0x61da + i*64) so watch carousel shows real title
        val cleanTitle = displayTitle.trim()
            .replace(Regex("[^\\x20-\\x7E]"), "")
            .take(24)
            .ifBlank { "Studio $faceId" }
            .toByteArray(Charsets.US_ASCII)
        for (slot in 0 until TITLE_SLOT_COUNT) {
            val base = appOff + TITLE_TABLE_OFF + slot * TITLE_SLOT_STRIDE
            bin.fill(0, base, base + 32)
            System.arraycopy(cleanTitle, 0, bin, base, cleanTitle.size)
        }

        // 3. Patch container header faceId (0x74) & official N69 filename format (0x0C..0x3C)
        bb.putInt(N69Watchface.ID_OFFSET, faceId)
        val containerName = String.format(java.util.Locale.ROOT, "N69_id_%d_%04X_dial_nine_v1.bin", faceId, faceId)
            .toByteArray(Charsets.US_ASCII)
        bin.fill(0, N69Watchface.NAME_OFFSET, N69Watchface.NAME_END)
        System.arraycopy(
            containerName,
            0,
            bin,
            N69Watchface.NAME_OFFSET,
            minOf(containerName.size, N69Watchface.NAME_END - N69Watchface.NAME_OFFSET - 1),
        )

        updateContainerChecksums(bin)
        return true
    }

    data class AnimRect(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val useAnimColor: Boolean = false,
    )

    /**
     * Applies (or updates layout, colors & animation of) the verified v2 ARMv8-M hook in-place,
     * then recalculates both container CRC-16/XMODEM checksums.
     *
     * @return true if the ARM hook was applied, false if the base binary wasn't a compatible dial15_nine.
     */
    fun applyInPlace(
        bin: ByteArray,
        inkArgb: Int,
        layout: WatchfaceThemes.LayoutMode = WatchfaceThemes.LayoutMode.CLASSIC_SPLIT,
        animArgb: Int = inkArgb,
        enableLiveChrono: Boolean = true,
        animMode: Int = 0,
        hideStepsKcal: Boolean = false,
        customAnimRects: List<AnimRect>? = null,
    ): Boolean {
        if (!canPatch(bin)) return false
        val appOff = EXPECTED_APP_OFF
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)

        // 1. Expand g_ctx allocation from 0x6c (108B) -> 0xf8 (248B)
        bin[appOff + MALLOC_OFF] = 0xF8.toByte()
        bin[appOff + MALLOC_OFF + 1] = 0x20.toByte()

        // 2. Redirect APP_OnCreate & 500ms timer literals into v2 cave entry points
        bb.putInt(appOff + CREATE_LIT_OFF, V2_CREATE_LIT)
        bb.putInt(appOff + TICK_LIT_OFF, V2_TICK_LIT)

        // 3. Copy 1,096-byte Thumb-2 PIC payload into DL_UserStyleInit cave (0x5a64..0x5eac)
        System.arraycopy(hookCodeTemplate, 0, bin, appOff + CAVE_OFF, CAVE_SIZE)

        // 4. Copy 104-byte static coordinate/animation table + config template into dead .rodata (0x6708..0x6770)
        System.arraycopy(hookDataTemplate, 0, bin, appOff + DATA_OFF, DATA_SIZE)

        // 4b. Optionally customize the 5 strictly 4-byte-aligned anim slots for animMode == 2 (0x6730..0x6743)
        //     without modifying a single byte of the verified ARMv8-M machine code!
        if (animMode == 2 && customAnimRects != null && customAnimRects.size == 5) {
            val tblBase = appOff + DATA_OFF + 40
            for (i in 0 until 5) {
                val r = customAnimRects[i]
                val off = tblBase + i * 4
                bin[off] = (r.x.coerceIn(0, 171) and 0xFF).toByte()
                bin[off + 1] = (r.y.coerceIn(0, 319) and 0xFF).toByte()
                bin[off + 2] = (r.w.coerceIn(1, 172) and 0xFF).toByte()
                val hFlags = (r.h.coerceIn(1, 127) and 0x7F) or (if (r.useAnimColor) 0x80 else 0)
                bin[off + 3] = hFlags.toByte()
            }
        }

        // 5. Write naturally aligned 32-byte hook_cfg_t at 0x6750..0x676f
        val cfgBase = appOff + CFG_OFF
        bb.putShort(cfgBase + 0x00, argbToRgb565(inkArgb).toShort())
        bb.putShort(cfgBase + 0x02, argbToRgb565(animArgb).toShort())
        for (i in 0 until 4) bb.putShort(cfgBase + 0x04 + i * 2, layout.timeY[i].toShort())
        bb.putShort(cfgBase + 0x0C, layout.colonY0.toShort())
        bb.putShort(cfgBase + 0x0E, layout.colonY1.toShort())
        bb.putShort(cfgBase + 0x10, layout.stepsY.toShort())
        bb.putShort(cfgBase + 0x12, layout.dateY.toShort())
        bb.putShort(cfgBase + 0x14, layout.wdayY.toShort())
        bb.putShort(cfgBase + 0x16, layout.barY.toShort())
        for (i in 0 until 4) bin[cfgBase + 0x18 + i] = (layout.timeX[i] and 0xFF).toByte()
        bin[cfgBase + 0x1C] = (layout.colonX and 0xFF).toByte()
        var flags = 0
        if (layout.showColon && enableLiveChrono) flags = flags or 0x01
        if (enableLiveChrono) flags = flags or 0x02
        if (hideStepsKcal) flags = flags or 0x04
        bin[cfgBase + 0x1D] = flags.toByte()
        bin[cfgBase + 0x1E] = (animMode and 0xFF).toByte()
        bin[cfgBase + 0x1F] = 0

        // 6. Recalculate container CRC-16/XMODEM checksums
        updateContainerChecksums(bin)
        return true
    }
}
