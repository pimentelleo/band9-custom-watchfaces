package com.pimentel.band9uploader

import com.pimentel.band9uploader.n69.Dial15LiveHook
import com.pimentel.band9uploader.n69.GifFrameExtractor
import com.pimentel.band9uploader.n69.N69CleanRoomBuilder
import com.pimentel.band9uploader.n69.N69ElfFace
import com.pimentel.band9uploader.n69.N69Watchface
import com.pimentel.band9uploader.n69.PhotoLayoutConfig
import com.pimentel.band9uploader.n69.WatchfaceThemes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class N69CleanRoomBuilderTest {

    private fun loadEngineAsset(): ByteArray {
        val candidates = listOf(
            File("src/main/assets/${N69CleanRoomBuilder.ENGINE_ASSET_NAME}"),
            File("app/src/main/assets/${N69CleanRoomBuilder.ENGINE_ASSET_NAME}"),
        )
        val f = candidates.firstOrNull { it.exists() }
            ?: error("Asset ${N69CleanRoomBuilder.ENGINE_ASSET_NAME} not found from ${File(".").absolutePath}")
        return f.readBytes()
    }

    private fun makeEncodedSprites(
        timeW: Int = 32,
        timeH: Int = 76,
        gifFrames: Int = 0,
        gifW: Int = 172,
        gifH: Int = 320,
        wxSize: Int = 0,
        analogHands: Boolean = false,
        hideTimeDigits: Boolean = false,
    ): List<N69CleanRoomBuilder.EncodedSprite> =
        N69CleanRoomBuilder.spriteSpecs(
            timeW = timeW,
            timeH = timeH,
            gifFrames = gifFrames,
            gifW = gifW,
            gifH = gifH,
            wxSize = wxSize,
            analogHands = analogHands,
            hideTimeDigits = hideTimeDigits,
        ).mapIndexed { idx, spec ->
            val pixels = IntArray(spec.width * spec.height) { p ->
                if ((p + idx) % 5 == 0) 0 else (0xFF000000.toInt() or ((idx * 37) and 0xFF shl 16) or ((p * 13) and 0xFF shl 8) or 0xAA)
            }
            val blob = N69ElfFace.encodeIndexedCf25(pixels, maxColors = minOf(spec.maxColors, 16), padTo = 2)
            N69CleanRoomBuilder.EncodedSprite(spec.engineName, spec.width, spec.height, blob)
        }

    @Test
    fun cleanRoomContainerAndBothElfsMeetExactBand9HardwareAbi() {
        val engineTemplate = loadEngineAsset()
        val layout = WatchfaceThemes.LayoutMode.ASYMMETRIC_EDITORIAL
        val sprites = makeEncodedSprites(layout.timeW, layout.timeH)

        val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
            engineTemplate = engineTemplate,
            sprites = sprites,
            faceId = 87,
            displayTitle = "Chrono Atelier",
            inkArgb = 0xFFFF0000.toInt(),
            animArgb = 0xFF00FF00.toInt(),
            warnArgb = 0xFFFFA500.toInt(),
            layout = layout,
            wdayMode = WatchfaceThemes.WdayMode.PTBR_SPRITE,
            barMode = WatchfaceThemes.BarMode.BATTERY,
            animMode = 0,
            blinkColon = false,
            dateDmy = true,
            hideSteps = true,
            hideKcal = true,
            hideLeadingZeros = true,
            versionStamp = "ver-2026/04/16 12:00:00",
        )

        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)

        // 1. Container header & footer
        assertEquals(0x1234ABCD, bb.getInt(0x00))
        assertEquals(0x1000, bb.getInt(0x04))
        assertEquals(0x80, bb.getInt(0x08))
        assertEquals(2, bb.getInt(0x70))
        assertEquals(87, bb.getInt(0x74))

        val appCrc = bb.getInt(0x100)
        val appOff = bb.getInt(0x104)
        val appSz = bb.getInt(0x108)
        val resCrc = bb.getInt(0x14C)
        val resOff = bb.getInt(0x150)
        val resSz = bb.getInt(0x154)

        assertEquals(0x1000, appOff)
        assertEquals(appOff + appSz, resOff)
        assertEquals(appSz + resSz, bb.getInt(0x6C))
        assertEquals(0x1000 + appSz + resSz + 0x80, bin.size)

        val appSo = bin.copyOfRange(appOff, appOff + appSz)
        val resSo = bin.copyOfRange(resOff, resOff + resSz)
        assertEquals(Dial15LiveHook.crc16Xmodem(appSo), appCrc)
        assertEquals(Dial15LiveHook.crc16Xmodem(resSo), resCrc)

        // Trailing 128-byte A5 A5 A5 A5 version footer
        val footOff = resOff + resSz
        assertArrayEquals(
            byteArrayOf(0xA5.toByte(), 0xA5.toByte(), 0xA5.toByte(), 0xA5.toByte()),
            bin.copyOfRange(footOff, footOff + 4),
        )
        assertTrue(String(bin, footOff + 4, 23, Charsets.US_ASCII).startsWith("ver-2026/04/16"))

        // 2. Verify app.so ELF32 header, PHDR alignments, patched WFB9 v4 & IDB9 (73 sprites) blocks
        verifyElf32Abi(appSo, expectedPhdrCount = 3)
        val appBb = ByteBuffer.wrap(appSo).order(ByteOrder.LITTLE_ENDIAN)
        val cfgOff = findU32(appSo, 0x39424657)
        assertTrue("WFB9 v4 config block must exist", cfgOff >= 0)
        assertEquals(4, appBb.getInt(cfgOff + 0x04))
        assertEquals("dial_87", readCString(appSo, cfgOff + 0x08))
        assertEquals("Chrono Atelier", readCString(appSo, cfgOff + 0x18))
        assertEquals(0xF800.toShort(), appBb.getShort(cfgOff + 0x38))
        assertEquals(0x07E0.toShort(), appBb.getShort(cfgOff + 0x3A))
        assertEquals(Dial15LiveHook.argbToRgb565(0xFFFFA500.toInt()).toShort(), appBb.getShort(cfgOff + 0x3C))
        // Vertical bar dx=0, dy=-11, count=10
        assertEquals(0, appSo[cfgOff + 0x82].toInt())
        assertEquals(-11, appSo[cfgOff + 0x83].toInt())
        assertEquals(10, appSo[cfgOff + 0x84].toInt() and 0xFF)
        // Flags: HIDE_STEPS(2) | HIDE_KCAL(4) | DATE_DMY(8) | HIDE_LEAD_ZEROS(16) = 0x1E
        assertEquals(0x1E, appSo[cfgOff + 0x8B].toInt() and 0xFF)
        assertEquals(2, appSo[cfgOff + 0x8C].toInt() and 0xFF) // PTBR_SPRITE
        assertEquals(3, appSo[cfgOff + 0x8D].toInt() and 0xFF) // BATTERY
        assertEquals(0, appSo[cfgOff + 0x8E].toInt() and 0xFF) // anim=0
        assertEquals(0, appSo[cfgOff + 0x8F].toInt() and 0xFF) // gif_frames=0

        val idbOff = findU32(appSo, 0x39424449)
        assertTrue("IDB9 table must exist", idbOff >= 0)
        assertEquals(73, appBb.getInt(idbOff + 4))
        for (i in sprites.indices) {
            val expectedHdr = 25 or (sprites[i].width shl 10) or (sprites[i].height shl 21)
            assertEquals(expectedHdr, appBb.getInt(idbOff + 8 + i * 12))
            assertEquals(sprites[i].cf25Blob.size, appBb.getInt(idbOff + 8 + i * 12 + 4))
        }

        // 3. Verify resource.so ELF32 header, PHDRs, and SysV DT_HASH lookup for ALL 126 symbols
        verifyElf32Abi(resSo, expectedPhdrCount = 3)
        verifyResourceSysVHash(resSo, sprites)

        // 4. Verify standard N69Watchface parser recognizes the clean-room .bin cleanly
        val parsedMeta = N69Watchface.parse("clean.bin", bin)
        assertEquals(N69Watchface.Format.N69_CDAB3412, parsedMeta.format)
        assertEquals(87L, parsedMeta.faceId)
        assertTrue(parsedMeta.embeddedName.startsWith("N69_id_87_0057_"))

        System.getenv("BAND9_DUMP_BIN")?.takeIf { it.isNotBlank() }?.let { dumpPath ->
            File(dumpPath).writeBytes(bin)
        }
    }

    @Test
    fun gifFrameExtractorDecodesMultiFrameGif89aWithDisposalTransparencyAndDelays() {
        assertFalse(GifFrameExtractor.isGif(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))

        // Build a valid 3-frame 4x4 GIF89a:
        // Palette: 0=Black, 1=Red, 2=Green, 3=Blue
        // Frame 0 (delay 150ms, disposal=1 keep): full 4x4 Red
        // Frame 1 (delay 200ms, disposal=2 restore bg): 2x2 Green at (1,1) with index 0 transparent -> corners stay Red, center becomes Green!
        // Frame 2 (delay 250ms, disposal=1): 2x2 Blue at (0,0) -> (1,1) was restored to Black by Frame 1's disposal=2, (3,3) still Red!
        val gifBytes = buildSynthetic3FrameGif89a()
        assertTrue(GifFrameExtractor.isGif(gifBytes))

        val decoded = GifFrameExtractor.decode(gifBytes, maxCapturedFrames = 12, maxEdgePx = 64)
        assertEquals(4, decoded.sourceWidth)
        assertEquals(4, decoded.sourceHeight)
        assertEquals(3, decoded.sourceFrameCount)
        assertEquals(600, decoded.totalDurationMs)
        assertTrue(decoded.isAnimated)
        assertEquals(3, decoded.frames.size)

        val red   = 0xFFFF0000.toInt()
        val green = 0xFF00FF00.toInt()
        val blue  = 0xFF0000FF.toInt()
        val clear = 0x00000000

        // Frame 0: all Red
        assertEquals(red, decoded.frames[0].argb[0])
        assertEquals(red, decoded.frames[0].argb[1 * 4 + 1])
        assertEquals(150, decoded.frames[0].delayMs)

        // Frame 1: (0,0)=Red (preserved), (1,1)=Green, (2,2)=Red (index 0 was transparent so kept Red!)
        assertEquals(red, decoded.frames[1].argb[0])
        assertEquals(green, decoded.frames[1].argb[1 * 4 + 1])
        assertEquals(red, decoded.frames[1].argb[2 * 4 + 2])
        assertEquals(200, decoded.frames[1].delayMs)

        // Frame 2: (0,0)=Blue, (1,1)=Blue, (2,2)=Transparent (0x00000000 restored by Frame 1's disposal=2!), (3,3)=Red
        assertEquals(blue, decoded.frames[2].argb[0])
        assertEquals(blue, decoded.frames[2].argb[1 * 4 + 1])
        assertEquals(clear, decoded.frames[2].argb[2 * 4 + 2])
        assertEquals(red, decoded.frames[2].argb[3 * 4 + 3])
        assertEquals(250, decoded.frames[2].delayMs)

        // Downscaled transparent GIF keeps straight-alpha (transparent pixels remain 0x00000000, no black halo!)
        val downscaled = GifFrameExtractor.downsampleCanvas(decoded.frames[2].argb, 4, 4, 2, 2)
        // Bottom-right 2x2 quadrant has 1 transparent pixel + 3 opaque red pixels -> pure red with ~75% alpha (no black tint!)
        val brPx = downscaled[3]
        assertTrue("Expected translucent alpha on mixed edge pixel, got 0x${brPx.toUInt().toString(16)}", ((brPx ushr 24) and 0xFF) in 180..210)
        assertEquals(0xFF, (brPx ushr 16) and 0xFF)
        assertEquals(0x00, (brPx ushr 8) and 0xFF)
        assertEquals(0x00, brPx and 0xFF)
        // Fully transparent 4x4 block downscales to 0x00000000 (never solid black!)
        val allClear = GifFrameExtractor.downsampleCanvas(IntArray(16) { 0 }, 4, 4, 2, 2)
        assertTrue(allClear.all { it == 0 })

        // Sampling & suggested period
        assertEquals(2, decoded.sampleFrames(2).size)
        assertEquals(3, decoded.sampleFrames(8).size) // clamped to available frames
        assertEquals(200, decoded.suggestedPeriodMs(3))
    }

    @Test
    fun engineV3AnimatedGifBinaryPacks12CroppedStageFramesUnderSafeLimitAndPassesAbi() {
        val engineTemplate = loadEngineAsset()
        val pl = PhotoLayoutConfig.forPreset(PhotoLayoutConfig.Preset.BOTTOM)
            .copy(fitMode = PhotoLayoutConfig.FitMode.STAGE)
        val spec = pl.toLayoutSpec()
        val vp = GifFrameExtractor.computeViewport(480, 480, PhotoLayoutConfig.FitMode.STAGE)
        assertEquals(GifFrameExtractor.GifViewport(0, 12, 172, 184), vp)

        // Verify hardware-safe frame caps: FILL <= 8q, STAGE = 12q, FIT 1:1 = 12q, FIT 16:9 = 12q
        assertEquals(8, N69CleanRoomBuilder.maxSafeGifFrames(172, 320))
        assertEquals(12, N69CleanRoomBuilder.maxSafeGifFrames(vp.width, vp.height))
        val fitSquare = GifFrameExtractor.computeViewport(500, 500, PhotoLayoutConfig.FitMode.FIT)
        assertEquals(172, fitSquare.width)
        assertEquals(172, fitSquare.height)
        assertEquals(12, N69CleanRoomBuilder.maxSafeGifFrames(fitSquare.width, fitSquare.height))
        val fitWide = GifFrameExtractor.computeViewport(640, 360, PhotoLayoutConfig.FitMode.FIT)
        assertEquals(172, fitWide.width)
        assertTrue(fitWide.height in 96..98)
        assertEquals(12, N69CleanRoomBuilder.maxSafeGifFrames(fitWide.width, fitWide.height))

        val gifFrames = 12
        val gifPeriod = 80
        val sprites = makeEncodedSprites(spec.timeW, spec.timeH, gifFrames = gifFrames, gifW = vp.width, gifH = vp.height)
        assertEquals(73, sprites.size)
        for (idx in 1 until gifFrames) {
            val sp = sprites[51 + idx]
            assertEquals("wf_gif_$idx", sp.name)
            assertEquals(172, sp.width)
            assertEquals(184, sp.height)
        }

        val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
            engineTemplate = engineTemplate,
            sprites = sprites,
            faceId = 89,
            displayTitle = "GIF Stage",
            inkArgb = 0xFFFFFFFF.toInt(),
            layoutSpec = spec,
            wdayMode = WatchfaceThemes.WdayMode.PTBR_SPRITE,
            barMode = WatchfaceThemes.BarMode.OFF,
            animMode = 0,
            blinkColon = false,
            dateDmy = true,
            hideSteps = true,
            hideKcal = true,
            hideLeadingZeros = true,
            hideBattNum = true,
            gifFrames = gifFrames,
            gifPeriodMs = gifPeriod,
            gifX = vp.x,
            gifY = vp.y,
        )

        // 12-frame cropped Stage GIF MUST stay strictly inside Band 9 Active's proven ~535 KB ceiling!
        assertTrue(
            "12-frame stage GIF (${bin.size} B) must fit under ${N69CleanRoomBuilder.MAX_SAFE_BIN_BYTES} B",
            bin.size <= N69CleanRoomBuilder.MAX_SAFE_BIN_BYTES,
        )

        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appSo = bin.copyOfRange(bb.getInt(0x104), bb.getInt(0x104) + bb.getInt(0x108))
        val resSo = bin.copyOfRange(bb.getInt(0x150), bb.getInt(0x150) + bb.getInt(0x154))
        verifyElf32Abi(appSo, expectedPhdrCount = 3)
        verifyElf32Abi(resSo, expectedPhdrCount = 3)
        verifyResourceSysVHash(resSo, sprites)

        val appBb = ByteBuffer.wrap(appSo).order(ByteOrder.LITTLE_ENDIAN)
        val cfgOff = findU32(appSo, 0x39424657)
        assertEquals(4, appBb.getInt(cfgOff + 0x04))
        assertEquals(gifPeriod, appBb.getShort(cfgOff + 0x6A).toInt() and 0xFFFF)
        assertEquals(gifFrames, appSo[cfgOff + 0x8F].toInt() and 0xFF)
        assertEquals(vp.x or (vp.y shl 16), appBb.getInt(cfgOff + 0x90))

        System.getenv("BAND9_DUMP_GIF_BIN")?.takeIf { it.isNotBlank() }?.let { dumpPath ->
            File(dumpPath).writeBytes(bin)
        }
    }

    @Test
    fun offlineTotpVaultAndN69BinaryMatchRfc6238AndHardwareAbi() {
        // 1. Base32 + otpauth:// URI parsing
        val parsed = com.pimentel.band9uploader.features.TotpVault.parseOtpAuthUri(
            "otpauth://totp/GitHub:pimentelleo?secret=GEZD%20GNBV-GY3T%20QOJQ%20GEZD%20GNBV%20GY3T%20QOJQ&issuer=GitHub&algorithm=SHA1&digits=6&period=30"
        )
        assertEquals("GitHub", parsed.issuer)
        assertEquals("pimentelleo", parsed.label)
        assertEquals(com.pimentel.band9uploader.features.TotpVault.ALGO_SHA1, parsed.algo)
        assertEquals(30, parsed.period)
        assertEquals("12345678901234567890", String(parsed.decodedSecret(), Charsets.US_ASCII))

        // 2. Official RFC 6238 Appendix B SHA-1 & SHA-256 vectors on JVM
        val sha1Secret = "12345678901234567890".toByteArray(Charsets.US_ASCII)
        val sha256Secret = "12345678901234567890123456789012".toByteArray(Charsets.US_ASCII)
        assertEquals("287082", com.pimentel.band9uploader.features.TotpVault.generateCode(sha1Secret, 59L, 30, 0))
        assertEquals("081804", com.pimentel.band9uploader.features.TotpVault.generateCode(sha1Secret, 1111111109L, 30, 0))
        assertEquals("005924", com.pimentel.band9uploader.features.TotpVault.generateCode(sha1Secret, 1234567890L, 30, 0))
        assertEquals("119246", com.pimentel.band9uploader.features.TotpVault.generateCode(sha256Secret, 59L, 30, 1))
        assertEquals("819424", com.pimentel.band9uploader.features.TotpVault.generateCode(sha256Secret, 1234567890L, 30, 1))

        // 3. Build N69 .bin via TotpAppBuilder and verify ELF32 ABI + SysV hash + Unicorn dump
        val candidates = listOf(
            File("src/main/assets/${com.pimentel.band9uploader.n69.TotpAppBuilder.ASSET_NAME}"),
            File("app/src/main/assets/${com.pimentel.band9uploader.n69.TotpAppBuilder.ASSET_NAME}"),
        )
        val tpl = candidates.firstOrNull { it.exists() }?.readBytes()
            ?: error("Asset ${com.pimentel.band9uploader.n69.TotpAppBuilder.ASSET_NAME} not found")
        val sprites = com.pimentel.band9uploader.n69.TotpAppBuilder.SPRITE_SPECS.mapIndexed { idx, sp ->
            val px = IntArray(sp.w * sp.h) { p -> if ((p + idx) % 4 == 0) 0 else 0xFF2DD4BF.toInt() }
            val blob = N69ElfFace.encodeIndexedCf25(px, maxColors = minOf(sp.maxColors, 16), padTo = 2)
            N69CleanRoomBuilder.EncodedSprite(sp.name, sp.w, sp.h, blob)
        }
        val bin = com.pimentel.band9uploader.n69.TotpAppBuilder.buildFromEncodedSprites(
            template = tpl,
            sprites = sprites,
            accounts = listOf(
                com.pimentel.band9uploader.n69.TotpAppBuilder.PackedAccount(sha1Secret, algo = 0, period = 30),
                com.pimentel.band9uploader.n69.TotpAppBuilder.PackedAccount(sha256Secret, algo = 1, period = 30),
            ),
            utcOffsetSec = -10800,
            fallbackYear = 2026,
            faceId = 78,
        )
        val parsedBin = N69Watchface.parse("totp2fa.bin", bin)
        assertEquals(N69Watchface.Format.N69_CDAB3412, parsedBin.format)
        assertEquals(78L, parsedBin.faceId)
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appSo = bin.copyOfRange(bb.getInt(0x104), bb.getInt(0x104) + bb.getInt(0x108))
        val resSo = bin.copyOfRange(bb.getInt(0x150), bb.getInt(0x150) + bb.getInt(0x154))
        verifyElf32Abi(appSo, expectedPhdrCount = 3)
        verifyElf32Abi(resSo, expectedPhdrCount = 3)
        verifyResourceSysVHash(resSo, sprites)
        System.getenv("BAND9_DUMP_TOTP_BIN")?.takeIf { it.isNotBlank() }?.let { dumpPath ->
            File(dumpPath).writeBytes(bin)
        }

        // 4. Build PIN-encrypted N69 .bin via TotpAppBuilder and verify zero plaintext secrets leak!
        val pinLock = com.pimentel.band9uploader.features.TotpVault.LockSettings(
            pin = "482917",
            autoLockSec = 60,
            kdfIterations = 2048,
        )
        val salt16 = ByteArray(16) { (0x10 + it).toByte() }
        val encBin = com.pimentel.band9uploader.n69.TotpAppBuilder.buildFromEncodedSprites(
            template = tpl,
            sprites = sprites,
            accounts = listOf(
                com.pimentel.band9uploader.n69.TotpAppBuilder.PackedAccount(sha1Secret, algo = 0, period = 30, label = "GITHUB_SECRET"),
                com.pimentel.band9uploader.n69.TotpAppBuilder.PackedAccount(sha256Secret, algo = 1, period = 30, label = "GOOGLE_VAULT"),
            ),
            utcOffsetSec = -10800,
            fallbackYear = 2026,
            faceId = 78,
            lockSettings = pinLock,
            explicitSalt16 = salt16,
        )
        val encStr = String(encBin, Charsets.ISO_8859_1)
        assertFalse("Plaintext TOTP secret must NEVER appear in PIN-encrypted .bin", encStr.contains("1234567890"))
        assertFalse("Plaintext account label must NEVER appear in PIN-encrypted .bin", encStr.contains("GITHUB_SECRET"))
        assertFalse("Plaintext account label must NEVER appear in PIN-encrypted .bin", encStr.contains("GOOGLE_VAULT"))
        val encBb = ByteBuffer.wrap(encBin).order(ByteOrder.LITTLE_ENDIAN)
        val encAppSo = encBin.copyOfRange(encBb.getInt(0x104), encBb.getInt(0x104) + encBb.getInt(0x108))
        val encResSo = encBin.copyOfRange(encBb.getInt(0x150), encBb.getInt(0x150) + encBb.getInt(0x154))
        verifyElf32Abi(encAppSo, expectedPhdrCount = 3)
        verifyElf32Abi(encResSo, expectedPhdrCount = 3)
        verifyResourceSysVHash(encResSo, sprites)
        System.getenv("BAND9_DUMP_TOTP_PIN_BIN")?.takeIf { it.isNotBlank() }?.let { dumpPath ->
            File(dumpPath).writeBytes(encBin)
        }
    }

    /** Encodes a tiny valid GIF89a with uncompressed-style LZW (clear code + literal symbols + EOI) for deterministic JVM testing. */
    private fun buildSynthetic3FrameGif89a(): ByteArray {
        val out = ByteArrayOutputStream()
        // Header + Logical Screen Descriptor (4x4, GCT=4 colors, bg=0)
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(4, 0, 4, 0, 0x91.toByte(), 0, 0))
        // GCT: 0=Black, 1=Red, 2=Green, 3=Blue
        out.write(byteArrayOf(
            0, 0, 0,
            255.toByte(), 0, 0,
            0, 255.toByte(), 0,
            0, 0, 255.toByte(),
        ))

        fun emitFrame(left: Int, top: Int, w: Int, h: Int, delayCs: Int, disposal: Int, transIdx: Int?, pixels: IntArray) {
            // GCE
            val gceFlags = ((disposal and 0x07) shl 2) or (if (transIdx != null) 1 else 0)
            out.write(byteArrayOf(
                0x21, 0xF9.toByte(), 0x04,
                gceFlags.toByte(),
                (delayCs and 0xFF).toByte(), ((delayCs ushr 8) and 0xFF).toByte(),
                (transIdx ?: 0).toByte(),
                0x00,
            ))
            // Image Descriptor
            out.write(byteArrayOf(
                0x2C,
                left.toByte(), 0, top.toByte(), 0,
                w.toByte(), 0, h.toByte(), 0,
                0x00,
            ))
            // LZW minCodeSize = 2 (clear=4, eoi=5, 3 bits per code; re-emit clear before every pixel so table never grows!)
            out.write(2)
            val lzw = ByteArrayOutputStream()
            var bitBuf = 0
            var bits = 0
            fun writeCode(c: Int) {
                bitBuf = bitBuf or (c shl bits)
                bits += 3
                while (bits >= 8) {
                    lzw.write(bitBuf and 0xFF)
                    bitBuf = bitBuf ushr 8
                    bits -= 8
                }
            }
            writeCode(4) // clear
            for (px in pixels) {
                writeCode(px and 3)
                writeCode(4) // keep code width pinned at 3 bits
            }
            writeCode(5) // EOI
            if (bits > 0) lzw.write(bitBuf and 0xFF)
            val payload = lzw.toByteArray()
            out.write(payload.size)
            out.write(payload)
            out.write(0) // block terminator
        }

        // Frame 0: 4x4 all Red (index 1), 150ms, disposal=1
        emitFrame(0, 0, 4, 4, delayCs = 15, disposal = 1, transIdx = null, pixels = IntArray(16) { 1 })
        // Frame 1: 2x2 at (1,1) [2,2,2,0] with trans=0, 200ms, disposal=2 (restore bg)
        emitFrame(1, 1, 2, 2, delayCs = 20, disposal = 2, transIdx = 0, pixels = intArrayOf(2, 2, 2, 0))
        // Frame 2: 2x2 at (0,0) all Blue (index 3), 250ms, disposal=1
        emitFrame(0, 0, 2, 2, delayCs = 25, disposal = 1, transIdx = null, pixels = IntArray(4) { 3 })
        out.write(0x3B) // Trailer
        return out.toByteArray()
    }

    @Test
    fun studioCustomizationsZoomPanClockSizesProgressBarDateMdyAndFavoritesRoundTrip() {
        // 1. All 18 native digit fonts have readable PT-BR labels
        assertEquals(18, WatchfaceThemes.DigitStyle.entries.size)
        for (st in WatchfaceThemes.DigitStyle.entries) {
            assertTrue("Missing displayName for $st", st.displayName.isNotBlank())
        }

        // 2. All 4 photo clock sizes + progress bar + MM/DD + custom ink stay strictly in bounds
        val engineTemplate = loadEngineAsset()
        for (cs in PhotoLayoutConfig.ClockStyle.entries) {
            val pl = PhotoLayoutConfig(
                clockStyle = cs,
                clockX = 999,
                clockY = 999,
                showDate = true,
                showWday = true,
                dateDmy = false,
                barMode = PhotoLayoutConfig.PhotoBarMode.STEPS_GOAL,
                barX = 999,
                barY = 999,
                captionText = "Léo · São Paulo!",
                captionY = 999,
                inkStyle = PhotoLayoutConfig.InkStyle.CUSTOM,
                customInkArgb = 0xFF22D3EE.toInt(),
                textEffect = PhotoLayoutConfig.TextEffect.OUTLINE,
            )
            val spec = pl.toLayoutSpec()
            for (i in 0 until 4) {
                assertTrue("$cs time[$i] X out of bounds", spec.timeX[i] in 0..(172 - spec.timeW))
                assertTrue("$cs time[$i] Y out of bounds", spec.timeY[i] in 0..(320 - spec.timeH))
            }
            assertEquals(12, spec.barCount)
            assertTrue("bar right edge out of bounds", spec.barX + 11 * spec.barDx + spec.barW <= 172)
            assertTrue("bar bottom edge out of bounds", spec.barY + spec.barH <= 320)
            assertTrue("captionY out of bounds", pl.resolvedCaptionY() in 6..306)
            assertEquals(0xFF22D3EE.toInt(), pl.resolveColors(WatchfaceThemes.ThemeStyle.CHRONO_ATELIER.palettes.first()).ink)

            val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
                engineTemplate = engineTemplate,
                sprites = makeEncodedSprites(spec.timeW, spec.timeH),
                faceId = 90,
                displayTitle = "Custom $cs",
                inkArgb = pl.resolveColors(WatchfaceThemes.ThemeStyle.CHRONO_ATELIER.palettes.first()).accent,
                layoutSpec = spec,
                wdayMode = WatchfaceThemes.WdayMode.PTBR_SPRITE,
                barMode = pl.barMode.engineBarMode,
                dateDmy = pl.dateDmy,
                hideSteps = true,
                hideKcal = true,
            )
            val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
            val appSo = bin.copyOfRange(bb.getInt(0x104), bb.getInt(0x104) + bb.getInt(0x108))
            val cfgOff = findU32(appSo, 0x39424657)
            // DATE_DMY bit (0x08) MUST be cleared for MM/DD!
            assertEquals(0, appSo[cfgOff + 0x8B].toInt() and 0x08)
            assertEquals(WatchfaceThemes.BarMode.STEPS_GOAL.wireCode, appSo[cfgOff + 0x8D].toInt() and 0xFF)
        }

        // Verify SEC60 progress bar option maps cleanly to Engine v3 WF_BAR_SEC60 (wireCode = 1)
        val secPl = PhotoLayoutConfig(barMode = PhotoLayoutConfig.PhotoBarMode.SEC60)
        assertEquals(WatchfaceThemes.BarMode.SEC60, secPl.barMode.engineBarMode)
        assertEquals(12, secPl.toLayoutSpec().barCount)

        // 3. Caption accent normalization
        assertEquals("LEO  SAO PAULO!", com.pimentel.band9uploader.n69.RetroLcdGenerator.sanitizeCaption("  Léo · São Paulo!  "))

        // 4. Free Pan & Zoom (0.5x..2.5x) works in BOTH X and Y even at zoom = 1.0x!
        // Portrait image in FILL at 1.0x still pans freely horizontally
        val portCenter = GifFrameExtractor.computeMediaTransform(172, 320, PhotoLayoutConfig.FitMode.FILL, zoom = 1.0f, panX = 0, panY = 0)
        val portRight = GifFrameExtractor.computeMediaTransform(172, 320, PhotoLayoutConfig.FitMode.FILL, zoom = 1.0f, panX = 100, panY = 0)
        val portLeft = GifFrameExtractor.computeMediaTransform(172, 320, PhotoLayoutConfig.FitMode.FILL, zoom = 1.0f, panX = -100, panY = 0)
        assertEquals(0, portCenter.drawLeft)
        assertTrue("Portrait FILL must pan right at zoom=1.0x", portRight.drawLeft > 40)
        assertTrue("Portrait FILL must pan left at zoom=1.0x", portLeft.drawLeft < -40)
        assertTrue("Shifted viewport must shrink cleanly inside screen", portRight.visibleViewport.x == portRight.drawLeft && portRight.visibleViewport.x + portRight.visibleViewport.width == 172)

        // Square GIF in FIT at 1.0x pans freely both horizontally AND vertically
        val fitCenter = GifFrameExtractor.computeMediaTransform(400, 400, PhotoLayoutConfig.FitMode.FIT, zoom = 1.0f, panX = 0, panY = 0)
        val fitShifted = GifFrameExtractor.computeMediaTransform(400, 400, PhotoLayoutConfig.FitMode.FIT, zoom = 1.0f, panX = 50, panY = -80)
        assertEquals(0, fitCenter.drawLeft)
        assertEquals(74, fitCenter.drawTop)
        assertTrue("FIT must pan horizontally at 1.0x", fitShifted.drawLeft > 0)
        assertTrue("FIT must pan vertically up at 1.0x", fitShifted.drawTop < fitCenter.drawTop)

        // Zoom out to 0.5x shrinks the viewport and stays centered
        val zoomedOut = GifFrameExtractor.computeMediaTransform(400, 400, PhotoLayoutConfig.FitMode.FIT, zoom = 0.5f, panX = 0, panY = 0)
        assertEquals(86, zoomedOut.drawWidth)
        assertEquals(86, zoomedOut.drawHeight)
        assertEquals(GifFrameExtractor.GifViewport(43, 117, 86, 86), zoomedOut.visibleViewport)

        // Border color auto-detection returns exact #000000 for pure black-bg GIFs (no dark-gray seam!)
        val blackBg = IntArray(32 * 32) { 0xFF000000.toInt() }
        for (y in 8..23) for (x in 8..23) blackBg[y * 32 + x] = 0xFFFF2244.toInt()
        assertEquals(0xFF000000.toInt(), GifFrameExtractor.detectBorderBackdropArgb(blackBg, 32, 32))

        val tealBg = IntArray(32 * 32) { 0xFF0D9488.toInt() }
        for (y in 8..23) for (x in 8..23) tealBg[y * 32 + x] = 0xFFFFFFFF.toInt()
        assertEquals(0xFF0D9488.toInt(), GifFrameExtractor.detectBorderBackdropArgb(tealBg, 32, 32))

        // Transparent sticker whose feet touch bottom edge still auto-detects clean #000000 instead of shoe color
        val sticker = IntArray(32 * 32) { 0x00000000 }
        for (x in 10..21) sticker[31 * 32 + x] = 0xFF0088FF.toInt()
        assertEquals(0xFF000000.toInt(), GifFrameExtractor.detectBorderBackdropArgb(sticker, 32, 32))

        // Explicit backdrop resolution
        val pal0 = WatchfaceThemes.ThemeStyle.CHRONO_ATELIER.palettes.first()
        assertEquals(null, PhotoLayoutConfig(backdropMode = PhotoLayoutConfig.BackdropMode.AUTO).resolveExplicitBackdropArgb(pal0))
        assertEquals(0xFF000000.toInt(), PhotoLayoutConfig(backdropMode = PhotoLayoutConfig.BackdropMode.BLACK).resolveExplicitBackdropArgb(pal0))
        assertEquals(0xFFFFFFFF.toInt(), PhotoLayoutConfig(backdropMode = PhotoLayoutConfig.BackdropMode.WHITE).resolveExplicitBackdropArgb(pal0))
        assertEquals(pal0.bgOuter, PhotoLayoutConfig(backdropMode = PhotoLayoutConfig.BackdropMode.THEME).resolveExplicitBackdropArgb(pal0))
        assertEquals(0xFF123456.toInt(), PhotoLayoutConfig(backdropMode = PhotoLayoutConfig.BackdropMode.CUSTOM, customBackdropArgb = 0xFF123456.toInt()).resolveExplicitBackdropArgb(pal0))

        // 5. StudioFavorite backwards-compatible JSON round-trip with font/ink/effect/dateDmy
        val fav = com.pimentel.band9uploader.features.ConfigBackup.StudioFavorite(
            id = "test_fav",
            themeName = "CHRONO_ATELIER",
            paletteId = "atelier_obsidian",
            title = "MEU TEMA",
            subtitle = "SUB",
            liveArm = false,
            anim = false,
            ghosts = true,
            fontOverride = "NIXIE_TUBE",
            inkOverride = 0xFF34D399.toInt(),
            effectOverride = "OUTLINE",
            dateDmy = false,
        )
        val encoded = com.pimentel.band9uploader.features.ConfigBackup.encodeFavorites(listOf(fav))
        val decoded = com.pimentel.band9uploader.features.ConfigBackup.decodeFavorites(encoded)
        assertEquals(1, decoded.size)
        assertEquals(fav, decoded[0])

        // Legacy favorite without new fields still decodes cleanly with safe defaults
        val legacyJson = """[{"id":"old","theme":"RETRO_LCD","palette":"lcd_classic","title":"T","subtitle":"S","liveArm":true,"anim":false,"ghosts":true}]"""
        val legacy = com.pimentel.band9uploader.features.ConfigBackup.decodeFavorites(legacyJson)
        assertEquals(1, legacy.size)
        assertEquals("", legacy[0].fontOverride)
        assertEquals(0, legacy[0].inkOverride)
        assertTrue(legacy[0].dateDmy)

        // 6. StudioLibrary full GIF watchface metadata round-trip (positions, zoom, pan, backdrop, custom font, bar, caption)
        val savedGif = com.pimentel.band9uploader.features.StudioLibrary.SavedWatchface(
            id = "wf_1765000000_ab12cd",
            name = "Goku SSJ \"Black\"",
            kind = com.pimentel.band9uploader.features.StudioLibrary.Kind.GIF,
            createdAtMs = 1765000000123L,
            themeName = "CHRONO_ATELIER",
            paletteId = "atelier_obsidian",
            title = "GOKU",
            subtitle = "LIVE",
            liveArm = false,
            anim = false,
            ghosts = false,
            showStepsKcal = true,
            dateDmy = false,
            fontOverride = "",
            customFontFileName = "font.ttf",
            customFontDisplayName = "Orbitron-Bold.ttf",
            inkOverride = 0xFFFBBF24.toInt(),
            effectOverride = "OUTLINE",
            mediaFileName = "media.gif",
            gifTargetFrames = 12,
            gifPeriodMs = 80,
            photoLayout = PhotoLayoutConfig(
                clockStyle = PhotoLayoutConfig.ClockStyle.LARGE,
                clockX = 12,
                clockY = 218,
                showDate = true,
                showWday = true,
                dateDmy = false,
                dateX = 14,
                dateY = 294,
                showBattery = true,
                showBattPercent = true,
                battX = 96,
                battY = 294,
                showSteps = true,
                showKcal = false,
                stepsX = 48,
                stepsY = 140,
                barMode = PhotoLayoutConfig.PhotoBarMode.STEPS_GOAL,
                barX = 24,
                barY = 204,
                captionText = "SUPER SAIYAN",
                captionY = 8,
                inkStyle = PhotoLayoutConfig.InkStyle.CUSTOM,
                customInkArgb = 0xFFFBBF24.toInt(),
                textEffect = PhotoLayoutConfig.TextEffect.OUTLINE,
                scrimStyle = PhotoLayoutConfig.ScrimStyle.NONE,
                fitMode = PhotoLayoutConfig.FitMode.FIT,
                backdropMode = PhotoLayoutConfig.BackdropMode.BLACK,
                customBackdropArgb = 0xFF000000.toInt(),
                mediaZoom = 0.8f,
                mediaPanX = -25,
                mediaPanY = -60,
            ),
        )
        val metaJson = com.pimentel.band9uploader.features.StudioLibrary.encodeMeta(savedGif)
        val decodedSaved = com.pimentel.band9uploader.features.StudioLibrary.decodeMeta(metaJson)
        assertEquals(savedGif, decodedSaved)
        assertEquals("wf_safe_id", com.pimentel.band9uploader.features.StudioLibrary.sanitizeId("../../wf/safe id").replace(Regex("_+"), "_").trim('_'))

        // 7. GifOnlineClient BYOK URL builders & JSON parsers (GIPHY + KLIPY Stickers & GIFs)
        val giphySearchUrl = com.pimentel.band9uploader.features.GifOnlineClient.buildGiphyUrl(
            apiKey = "test_key_123",
            query = "pixel cat",
            kind = com.pimentel.band9uploader.features.GifOnlineClient.MediaKind.STICKERS,
            page = 3,
        )
        assertTrue(giphySearchUrl.startsWith("https://api.giphy.com/v1/stickers/search?"))
        assertTrue(giphySearchUrl.contains("api_key=test_key_123"))
        assertTrue(giphySearchUrl.contains("q=pixel+cat"))
        assertTrue(giphySearchUrl.contains("offset=48"))

        val giphyTrendingUrl = com.pimentel.band9uploader.features.GifOnlineClient.buildGiphyUrl(
            apiKey = "test_key_123",
            query = "",
            kind = com.pimentel.band9uploader.features.GifOnlineClient.MediaKind.GIFS,
            page = 2,
        )
        assertTrue(giphyTrendingUrl.startsWith("https://api.giphy.com/v1/gifs/trending?"))
        assertTrue(giphyTrendingUrl.contains("offset=24"))

        val klipySearchUrl = com.pimentel.band9uploader.features.GifOnlineClient.buildKlipyUrl(
            apiKey = "klipy_app_99",
            query = "anime",
            kind = com.pimentel.band9uploader.features.GifOnlineClient.MediaKind.STICKERS,
            page = 4,
        )
        assertTrue(klipySearchUrl.startsWith("https://api.klipy.com/api/v1/klipy_app_99/stickers/search?"))
        assertTrue(klipySearchUrl.contains("page=4"))
        assertTrue(klipySearchUrl.contains("q=anime"))

        val giphyJson = """
            {
              "data": [
                {
                  "id": "abc123",
                  "title": "Pixel Cat Sticker",
                  "images": {
                    "fixed_width_small_still": {"url": "https://media.giphy.com/small_still.gif"},
                    "downsized_medium": {"url": "https://media.giphy.com/medium.gif", "width": "320", "height": "320", "size": "240000"},
                    "original": {"url": "https://media.giphy.com/orig.gif", "width": "800", "height": "800", "size": "9500000"}
                  }
                }
              ],
              "pagination": {"total_count": 120, "count": 24, "offset": 0}
            }
        """.trimIndent()
        val giphyPage = com.pimentel.band9uploader.features.GifOnlineClient.parseGiphyPage(giphyJson, page = 1, limit = 24)
        assertTrue(giphyPage.hasMore)
        assertEquals(2, giphyPage.nextPage)
        assertEquals(1, giphyPage.items.size)
        assertEquals("Pixel Cat Sticker", giphyPage.items[0].title)
        assertEquals("https://media.giphy.com/small_still.gif", giphyPage.items[0].previewUrl)
        assertEquals("https://media.giphy.com/medium.gif", giphyPage.items[0].gifUrl)
        assertEquals(320, giphyPage.items[0].width)

        val klipyJson = """
            {
              "result": true,
              "data": {
                "has_next": true,
                "data": [
                  {
                    "id": 8041071659142944,
                    "title": "Neon Ghost",
                    "file": {
                      "hd": {"gif": {"url": "https://static.klipy.com/hd.gif", "width": 498, "height": 498}},
                      "md": {"gif": {"url": "https://static.klipy.com/md.gif", "width": 320, "height": 300}},
                      "sm": {"webp": {"url": "https://static.klipy.com/sm.webp"}}
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val klipyPage = com.pimentel.band9uploader.features.GifOnlineClient.parseKlipyPage(klipyJson, page = 2, limit = 24)
        assertTrue(klipyPage.hasMore)
        assertEquals(3, klipyPage.nextPage)
        assertEquals(1, klipyPage.items.size)
        assertEquals("Neon Ghost", klipyPage.items[0].title)
        assertEquals("https://static.klipy.com/sm.webp", klipyPage.items[0].previewUrl)
        assertEquals("https://static.klipy.com/md.gif", klipyPage.items[0].gifUrl)
        assertEquals(320, klipyPage.items[0].width)
        assertEquals(300, klipyPage.items[0].height)
    }

    @Test
    fun staticPhotoCleanModePacksCompactDigitsAndZeroStepsClutter() {
        val engineTemplate = loadEngineAsset()
        val layout = WatchfaceThemes.LayoutMode.PHOTO_CLEAN
        val sprites = makeEncodedSprites(layout.timeW, layout.timeH)
        val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
            engineTemplate = engineTemplate,
            sprites = sprites,
            faceId = 91,
            displayTitle = "Foto Limpa",
            inkArgb = 0xFFFFFFFF.toInt(),
            layout = layout,
            wdayMode = WatchfaceThemes.WdayMode.PTBR_SPRITE,
            barMode = WatchfaceThemes.BarMode.OFF,
            animMode = 0,
            blinkColon = false,
            dateDmy = true,
            hideSteps = true,
            hideKcal = true,
            hideLeadingZeros = true,
            hideBattNum = true,
        )
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appSo = bin.copyOfRange(bb.getInt(0x104), bb.getInt(0x104) + bb.getInt(0x108))
        val cfgOff = findU32(appSo, 0x39424657)
        // Flags: HIDE_STEPS(2) | HIDE_KCAL(4) | DATE_DMY(8) | HIDE_LEAD_ZEROS(16) | HIDE_BATT_NUM(64) = 0x5E
        assertEquals(0x5E, appSo[cfgOff + 0x8B].toInt() and 0xFF)
        assertEquals(2, appSo[cfgOff + 0x8C].toInt() and 0xFF)
        assertEquals(0, appSo[cfgOff + 0x8D].toInt() and 0xFF)
    }

    @Test
    fun photoLayoutConfigStaysInBoundsAcrossAllPresetsAndExtremeSliderPositions() {
        val engineTemplate = loadEngineAsset()
        val cases = listOf(
            com.pimentel.band9uploader.n69.PhotoLayoutConfig.forPreset(com.pimentel.band9uploader.n69.PhotoLayoutConfig.Preset.BOTTOM),
            com.pimentel.band9uploader.n69.PhotoLayoutConfig.forPreset(com.pimentel.band9uploader.n69.PhotoLayoutConfig.Preset.TOP),
            com.pimentel.band9uploader.n69.PhotoLayoutConfig.forPreset(com.pimentel.band9uploader.n69.PhotoLayoutConfig.Preset.EDITORIAL),
            com.pimentel.band9uploader.n69.PhotoLayoutConfig.forPreset(com.pimentel.band9uploader.n69.PhotoLayoutConfig.Preset.CENTER),
            // Extreme upper-right / lower-left sliders + all widgets enabled (including % and KCAL)
            com.pimentel.band9uploader.n69.PhotoLayoutConfig(
                clockStyle = com.pimentel.band9uploader.n69.PhotoLayoutConfig.ClockStyle.STACKED_XXL,
                clockX = 999, clockY = 999,
                showDate = true, showWday = true, dateX = 999, dateY = 999,
                showBattery = true, showBattPercent = true, battX = 999, battY = 0,
                showSteps = true, showKcal = true, stepsX = 999, stepsY = 999,
                inkStyle = com.pimentel.band9uploader.n69.PhotoLayoutConfig.InkStyle.DARK,
                scrimStyle = com.pimentel.band9uploader.n69.PhotoLayoutConfig.ScrimStyle.CARD,
            ),
            // Minimal clock-only photo (hide date, wday, battery, steps)
            com.pimentel.band9uploader.n69.PhotoLayoutConfig(
                clockStyle = com.pimentel.band9uploader.n69.PhotoLayoutConfig.ClockStyle.HORIZONTAL,
                clockX = -50, clockY = -50,
                showDate = false, showWday = false,
                showBattery = false, showSteps = false,
                inkStyle = com.pimentel.band9uploader.n69.PhotoLayoutConfig.InkStyle.THEME,
                scrimStyle = com.pimentel.band9uploader.n69.PhotoLayoutConfig.ScrimStyle.NONE,
            ),
        )

        cases.forEachIndexed { idx, pl ->
            val spec = pl.toLayoutSpec()
            for (i in 0 until 4) {
                assertTrue("case $idx time[$i] x out of bounds", spec.timeX[i] in 0..(172 - spec.timeW))
                assertTrue("case $idx time[$i] y out of bounds", spec.timeY[i] in 0..(320 - spec.timeH))
            }
            if (pl.showDate) {
                for (i in 0 until 4) {
                    assertTrue("case $idx date[$i] x out of bounds", spec.dateX[i] in 0..(172 - 9))
                    assertTrue("case $idx date[$i] y out of bounds", spec.dateYArr[i] in 0..(320 - 14))
                }
            }
            if (pl.showWday) {
                assertTrue("case $idx wday x out of bounds", spec.wdaySpriteX in 0..(172 - 38))
                assertTrue("case $idx wday y out of bounds", spec.wdaySpriteY in 0..(320 - 14))
            }
            if (pl.showBattery) {
                assertTrue("case $idx battIcon x out of bounds", spec.battIconX in 0..(172 - 24))
                assertTrue("case $idx battIcon y out of bounds", spec.battIconY in 0..(320 - 14))
                if (pl.showBattPercent) {
                    assertTrue("case $idx battPct x out of bounds", spec.battX[2] + 13 <= 164)
                }
            } else {
                assertEquals(0, spec.warnW)
                assertEquals(0, spec.warnH)
            }
            if (pl.showSteps) {
                assertTrue("case $idx steps x out of bounds", spec.stepsX in 0..(172 - 60))
                assertTrue("case $idx steps y out of bounds", spec.stepsY in 0..(320 - 48))
            }

            // Build an actual clean-room N69 binary for this custom photo layout
            val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
                engineTemplate = engineTemplate,
                sprites = makeEncodedSprites(spec.timeW, spec.timeH),
                faceId = 92 + idx,
                displayTitle = "Foto Custom $idx",
                inkArgb = pl.resolveColors(WatchfaceThemes.ThemeStyle.CHRONO_ATELIER.palettes.first()).accent,
                layoutSpec = spec,
                wdayMode = if (pl.showWday) WatchfaceThemes.WdayMode.PTBR_SPRITE else WatchfaceThemes.WdayMode.OFF,
                barMode = WatchfaceThemes.BarMode.OFF,
                animMode = 0,
                blinkColon = false,
                dateDmy = true,
                hideSteps = !pl.showSteps,
                hideKcal = !(pl.showSteps && pl.showKcal),
                hideDate = !pl.showDate,
                hideLeadingZeros = true,
                hideBattNum = !pl.showBattery || !pl.showBattPercent,
                hideBattIcon = !pl.showBattery,
            )
            val parsed = N69Watchface.parse("photo_$idx.bin", bin)
            assertEquals(N69Watchface.Format.N69_CDAB3412, parsed.format)
            if (!pl.showDate && !pl.showBattery && !pl.showSteps) {
                val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
                val appSo = bin.copyOfRange(bb.getInt(0x104), bb.getInt(0x104) + bb.getInt(0x108))
                val cfgOff = findU32(appSo, 0x39424657)
                // HIDE_STEPS(2)|HIDE_KCAL(4)|DATE_DMY(8)|HIDE_LZ(16)|HIDE_DATE(32)|HIDE_BATT_NUM(64)|HIDE_BATT_ICON(128) = 0xFE
                assertEquals(0xFE, appSo[cfgOff + 0x8B].toInt() and 0xFF)
                assertEquals(0, appSo[cfgOff + 0x8C].toInt() and 0xFF) // WDAY_OFF
            }
        }
    }

    @Test
    fun all44ThemesHaveBespokeInBoundsLayoutSpecsAndBuildValidN69() {
        val engineTemplate = loadEngineAsset()
        val themes = WatchfaceThemes.ThemeStyle.values()
        assertEquals(44, themes.size)

        val seenLabels = mutableSetOf<String>()
        for ((idx, theme) in themes.withIndex()) {
            val spec = theme.layoutSpec
            assertTrue(
                "${theme.name} must have a bespoke layoutSpec, not generic LayoutMode preset '${theme.layoutMode.label}'",
                spec.label != theme.layoutMode.label,
            )
            assertTrue("${theme.name} bespoke label '${spec.label}' must be unique", seenLabels.add(spec.label))

            fun checkRect(tag: String, x: Int, y: Int, w: Int, h: Int) {
                assertTrue("${theme.name} $tag x=$x < 0", x >= 0)
                assertTrue("${theme.name} $tag y=$y < 0", y >= 0)
                assertTrue("${theme.name} $tag right=${x + w} > 172", x + w <= 172)
                assertTrue("${theme.name} $tag bottom=${y + h} > 320", y + h <= 320)
            }

            // Time 4 digits (skipped when pure analog hides digital time!)
            assertEquals(4, spec.timeX.size)
            assertEquals(4, spec.timeY.size)
            if (!spec.hideTimeDigits) {
                for (i in 0 until 4) {
                    checkRect("time[$i]", spec.timeX[i], spec.timeY[i], spec.timeW, spec.timeH)
                }
            }
            if (theme.defaultShowWeather) {
                checkRect("weather", spec.weatherX, spec.weatherY, spec.weatherSize, spec.weatherSize)
            }
            if (spec.analogHands) {
                assertTrue("${theme.name} analogCx out of bounds", spec.analogCx in 40..132)
                assertTrue("${theme.name} analogCy out of bounds", spec.analogCy in 60..240)
            }
            if (spec.showColon) {
                checkRect("colon0", spec.colonX, spec.colonY0, spec.colonW, spec.colonH)
                checkRect("colon1", spec.colonX, spec.colonY1, spec.colonW, spec.colonH)
            }
            // Date 4 digits
            assertEquals(4, spec.dateX.size)
            assertEquals(4, spec.dateYArr.size)
            for (i in 0 until 4) {
                checkRect("date[$i]", spec.dateX[i], spec.dateYArr[i], 9, 14)
            }
            // Battery digits + icon
            if (!spec.hideBattNum) {
                for (i in 0 until 3) {
                    checkRect("batt[$i]", spec.battX[i], spec.battY, 9, 14)
                }
            }
            checkRect("battIcon", spec.battIconX, spec.battIconY, 24, 12)
            // Weekday sprite when using PTBR_SPRITE
            if (theme.defaultWdayMode == WatchfaceThemes.WdayMode.PTBR_SPRITE) {
                checkRect("wdaySprite", spec.wdaySpriteX, spec.wdaySpriteY, 36, 14)
            }
            // Progress bar segments
            if (theme.defaultBarMode != WatchfaceThemes.BarMode.OFF && spec.barCount > 0) {
                for (i in 0 until spec.barCount) {
                    checkRect("bar[$i]", spec.barX + i * spec.barDx, spec.barY + i * spec.barDy, spec.barW, spec.barH)
                }
            }
            // Low-battery warn indicator
            checkRect("warn", spec.warnX, spec.warnY, spec.warnW, spec.warnH)
            // Steps & Kcal area (when supported by this theme)
            if (spec.hasStepsArea) {
                checkRect("steps", spec.stepsX, spec.stepsY, 5 * 12, 20)
                checkRect("stepsLbl", spec.stepsLblX, spec.stepsLblY, 48, 12)
                if (!spec.singleStepsColumn) {
                    checkRect("kcal", spec.kcalX, spec.kcalY, 4 * 12, 20)
                    checkRect("kcalLbl", spec.kcalLblX, spec.kcalLblY, 35, 12)
                }
            }
            // Animated custom rects (all 9 animated themes!)
            if (theme.animMode != 0) {
                assertEquals("${theme.name} animated theme must declare 5 customAnimRects", 5, theme.customAnimRects.size)
                theme.customAnimRects.forEachIndexed { rIdx, r ->
                    checkRect("animRect[$rIdx]", r.x, r.y, r.w, r.h)
                }
            }

            // Pairwise zero-overlap check between major foreground widget groups!
            data class Box(val name: String, val x0: Int, val y0: Int, val x1: Int, val y1: Int)
            val boxes = mutableListOf<Box>()
            if (!spec.hideTimeDigits) {
                for (i in 0 until 4) boxes += Box("time[$i]", spec.timeX[i], spec.timeY[i], spec.timeX[i] + spec.timeW, spec.timeY[i] + spec.timeH)
            }
            if (theme.defaultShowWeather) {
                boxes += Box("weather", spec.weatherX, spec.weatherY, spec.weatherX + spec.weatherSize, spec.weatherY + spec.weatherSize)
            }
            if (spec.showColon) {
                boxes += Box("colon0", spec.colonX, spec.colonY0, spec.colonX + spec.colonW, spec.colonY0 + spec.colonH)
                boxes += Box("colon1", spec.colonX, spec.colonY1, spec.colonX + spec.colonW, spec.colonY1 + spec.colonH)
            }
            for (i in 0 until 4) boxes += Box("date[$i]", spec.dateX[i], spec.dateYArr[i], spec.dateX[i] + 9, spec.dateYArr[i] + 14)
            if (!spec.hideBattNum) {
                for (i in 0 until 3) boxes += Box("batt[$i]", spec.battX[i], spec.battY, spec.battX[i] + 9, spec.battY + 14)
                val pctX = (spec.battX[2] + 13).coerceAtMost(164)
                val pctW = if (spec.compactPctFont) 3 else 5
                boxes += Box("battPct", pctX, spec.battY + 3, pctX + pctW, spec.battY + 10)
            }
            boxes += Box("battIcon", spec.battIconX, spec.battIconY, spec.battIconX + 24, spec.battIconY + 12)
            if (theme.defaultWdayMode == WatchfaceThemes.WdayMode.PTBR_SPRITE) {
                boxes += Box("wdaySprite", spec.wdaySpriteX, spec.wdaySpriteY, spec.wdaySpriteX + 36, spec.wdaySpriteY + 14)
                if (theme.defaultBarMode != WatchfaceThemes.BarMode.OFF && spec.showBarCaption) {
                    boxes += Box("barCaption", 118, spec.wdaySpriteY + 4, 156, spec.wdaySpriteY + 9)
                }
            }
            if (theme.defaultWdayMode == WatchfaceThemes.WdayMode.CASIO_RULER) {
                boxes += Box("casioWday", spec.wdayX, spec.wdayY - 11, spec.wdayX + 7 * 12 - 3, spec.wdayY + 4)
                boxes += Box("casio24h", spec.ind24X, spec.ind24Y - 9, spec.ind24X + 18, spec.ind24Y + 4)
                boxes += Box("casioSec", spec.secX, spec.secY, spec.secX + 20, spec.secY + 14)
            }
            if (theme.defaultBarMode != WatchfaceThemes.BarMode.OFF && spec.barCount > 0) {
                val bx0 = minOf(spec.barX, spec.barX + (spec.barCount - 1) * spec.barDx)
                val by0 = minOf(spec.barY, spec.barY + (spec.barCount - 1) * spec.barDy)
                val bx1 = maxOf(spec.barX, spec.barX + (spec.barCount - 1) * spec.barDx) + spec.barW
                val by1 = maxOf(spec.barY, spec.barY + (spec.barCount - 1) * spec.barDy) + spec.barH
                boxes += Box("bar", bx0, by0, bx1, by1)
            }
            if (spec.hasStepsArea) {
                boxes += Box("steps", spec.stepsX, spec.stepsY, spec.stepsX + 5 * 12, spec.stepsY + 20)
                boxes += Box("stepsLbl", spec.stepsLblX, spec.stepsLblY, spec.stepsLblX + 48, spec.stepsLblY + 14)
                if (!spec.singleStepsColumn) {
                    boxes += Box("kcal", spec.kcalX, spec.kcalY, spec.kcalX + 4 * 12, spec.kcalY + 20)
                    boxes += Box("kcalLbl", spec.kcalLblX, spec.kcalLblY, spec.kcalLblX + 35, spec.kcalLblY + 14)
                }
            }
            for (a in boxes.indices) {
                for (b in a + 1 until boxes.size) {
                    val ba = boxes[a]
                    val bb2 = boxes[b]
                    val overlaps = ba.x0 < bb2.x1 && ba.x1 > bb2.x0 && ba.y0 < bb2.y1 && ba.y1 > bb2.y0
                    assertTrue(
                        "${theme.name} OVERLAP: ${ba.name}(${ba.x0},${ba.y0}..${ba.x1},${ba.y1}) vs ${bb2.name}(${bb2.x0},${bb2.y0}..${bb2.x1},${bb2.y1})",
                        !overlaps,
                    )
                }
            }

            // Build an actual clean-room N69 binary for this theme!
            for (pal in theme.palettes) {
                fun relLum(argb: Int): Double {
                    fun ch(v: Int): Double {
                        val s = v / 255.0
                        return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
                    }
                    return 0.2126 * ch((argb ushr 16) and 0xFF) + 0.7152 * ch((argb ushr 8) and 0xFF) + 0.0722 * ch(argb and 0xFF)
                }
                fun contrast(c1: Int, c2: Int): Double {
                    val l1 = relLum(c1); val l2 = relLum(c2)
                    return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
                }
                val cBase = contrast(pal.ink, pal.panelBase)
                val cAlt = contrast(pal.ink, pal.panelAlt)
                assertTrue("${theme.name}/${pal.id}: low ink vs panelBase contrast ($cBase)", cBase >= 2.5)
                assertTrue("${theme.name}/${pal.id}: low ink vs panelAlt contrast ($cAlt)", cAlt >= 2.2)
            }
            val p = theme.palettes.first()
            val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
                engineTemplate = engineTemplate,
                sprites = makeEncodedSprites(
                    timeW = spec.timeW,
                    timeH = spec.timeH,
                    wxSize = if (theme.defaultShowWeather) spec.weatherSize else 0,
                    analogHands = spec.analogHands,
                    hideTimeDigits = spec.hideTimeDigits,
                ),
                faceId = 50 + idx,
                displayTitle = theme.displayName,
                inkArgb = p.ink,
                animArgb = p.inkCore,
                warnArgb = 0xFFFF6B35.toInt(),
                layoutSpec = spec,
                wdayMode = theme.defaultWdayMode,
                barMode = theme.defaultBarMode,
                animMode = theme.animMode,
                customAnimRects = theme.customAnimRects.takeIf { it.size == 5 },
                blinkColon = spec.showColon,
                dateDmy = true,
                hideSteps = !spec.hasStepsArea || theme.defaultHideStepsKcal,
                hideKcal = !spec.hasStepsArea || theme.defaultHideStepsKcal || spec.singleStepsColumn,
                hideLeadingZeros = true,
                hideBattNum = spec.hideBattNum,
                showWeather = theme.defaultShowWeather,
                analogHands = spec.analogHands,
                analogShowSec = spec.analogShowSec,
                hideTimeDigits = spec.hideTimeDigits,
            )
            assertTrue("${theme.name} N69 binary too small", bin.size > 0x1000)
            val parsed = N69Watchface.parse("${theme.name}.bin", bin)
            assertEquals(N69Watchface.Format.N69_CDAB3412, parsed.format)
            assertEquals((50 + idx).toLong(), parsed.faceId)
        }
    }

    @Test
    fun engineV4LiveWeatherAndAnalogHandsPatchExactAbiAndCanRunInUnicorn() {
        val engineTemplate = loadEngineAsset()
        val theme = WatchfaceThemes.ThemeStyle.CHRONO_ANALOG
        val spec = theme.layoutSpec
        val sprites = makeEncodedSprites(
            timeW = spec.timeW,
            timeH = spec.timeH,
            wxSize = spec.weatherSize,
            analogHands = true,
            hideTimeDigits = true,
        )
        val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
            engineTemplate = engineTemplate,
            sprites = sprites,
            faceId = 91,
            displayTitle = "Chrono Analog",
            inkArgb = theme.palettes.first().ink,
            layoutSpec = spec,
            wdayMode = WatchfaceThemes.WdayMode.PTBR_SPRITE,
            barMode = WatchfaceThemes.BarMode.OFF,
            blinkColon = false,
            dateDmy = true,
            hideSteps = true,
            hideKcal = true,
            hideBattNum = true,
            showWeather = true,
            analogHands = true,
            analogShowSec = true,
            hideTimeDigits = true,
        )
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appOff = bb.getInt(0x104)
        val appSz = bb.getInt(0x108)
        val appSo = bin.copyOfRange(appOff, appOff + appSz)
        val appBb = ByteBuffer.wrap(appSo).order(ByteOrder.LITTLE_ENDIAN)
        val cfgOff = findU32(appSo, 0x39424657)
        assertEquals(4, appBb.getInt(cfgOff + 0x04))
        assertEquals(spec.weatherY.toShort(), appBb.getShort(cfgOff + 0xA4))
        assertEquals(spec.analogCy.toShort(), appBb.getShort(cfgOff + 0xA6))
        assertEquals(spec.weatherX, appSo[cfgOff + 0xA8].toInt() and 0xFF)
        assertEquals(spec.analogCx, appSo[cfgOff + 0xA9].toInt() and 0xFF)
        // flags2 = SHOW_WEATHER(1) | ANALOG_HANDS(2) | ANALOG_SEC(4) | HIDE_TIME(8) = 0x0F
        assertEquals(0x0F, appSo[cfgOff + 0xAA].toInt() and 0xFF)
        assertEquals(spec.handPx[0], appSo[cfgOff + 0xAC].toInt() and 0xFF)
        assertEquals(spec.handPx[1], appSo[cfgOff + 0xAD].toInt() and 0xFF)
        assertEquals(spec.handPx[2], appSo[cfgOff + 0xAE].toInt() and 0xFF)
        assertEquals(spec.handPy[0], appSo[cfgOff + 0xB0].toInt() and 0xFF)
        assertEquals(spec.handPy[1], appSo[cfgOff + 0xB1].toInt() and 0xFF)
        assertEquals(spec.handPy[2], appSo[cfgOff + 0xB2].toInt() and 0xFF)

        System.getenv("BAND9_DUMP_ANALOG_BIN")?.takeIf { it.isNotBlank() }?.let { dumpPath ->
            File(dumpPath).writeBytes(bin)
        }
    }

    @Test
    fun weatherIconAutoStyleAndSmartPositionStayNearClockWithoutOverlaps() {
        // 1. Every DigitStyle resolves AUTO to a concrete art style matching its aesthetic
        for (ds in WatchfaceThemes.DigitStyle.entries) {
            val resolved = WatchfaceThemes.WeatherIconStyle.AUTO.resolveFor(ds)
            assertNotEquals("AUTO must resolve concretely for ${ds.name}", WatchfaceThemes.WeatherIconStyle.AUTO, resolved)
        }
        assertEquals(WatchfaceThemes.WeatherIconStyle.PIXEL, WatchfaceThemes.WeatherIconStyle.AUTO.resolveFor(WatchfaceThemes.DigitStyle.PIXEL_8BIT))
        assertEquals(WatchfaceThemes.WeatherIconStyle.DOT_MATRIX, WatchfaceThemes.WeatherIconStyle.AUTO.resolveFor(WatchfaceThemes.DigitStyle.DOT_MATRIX))
        assertEquals(WatchfaceThemes.WeatherIconStyle.LINE_NEON, WatchfaceThemes.WeatherIconStyle.AUTO.resolveFor(WatchfaceThemes.DigitStyle.CYBER_ANGULAR))
        assertEquals(WatchfaceThemes.WeatherIconStyle.SOLID, WatchfaceThemes.WeatherIconStyle.AUTO.resolveFor(WatchfaceThemes.DigitStyle.BAUHAUS_SANS))

        // 2. Default GIF Rodapé (clock at bottom y=214) tucks weather cleanly between Date & Battery under the clock!
        val bottomDefault = PhotoLayoutConfig.forPreset(PhotoLayoutConfig.Preset.BOTTOM).copy(showWeather = true)
        val (bx, by) = bottomDefault.resolvedWeatherPos()
        assertTrue("Bottom preset weather X=$bx should sit between date(106) and batt(134)", bx in 106..112)
        assertTrue("Bottom preset weather Y=$by should sit near bottom clock (>=276), not top-right corner", by >= 276)

        // 3. Bottom preset with large 32px icon or Batt% hugs directly above clock (never stranded at y=12!)
        val bottomLarge = bottomDefault.copy(weatherSize = WatchfaceThemes.WeatherSizePreset.LARGE, showBattPercent = true, battX = 98)
        val (_, byLarge) = bottomLarge.resolvedWeatherPos()
        assertTrue("Bottom large weather Y=$byLarge should hug directly above clock (~178)", byLarge in 170..190)

        // 4. Exhaustive collision-free verification across all presets, sizes & manual override
        val configs = buildList {
            for (preset in PhotoLayoutConfig.Preset.entries) {
                for (sz in WatchfaceThemes.WeatherSizePreset.entries) {
                    add(PhotoLayoutConfig.forPreset(preset).copy(showWeather = true, weatherSize = sz))
                    add(PhotoLayoutConfig.forPreset(preset).copy(showWeather = true, weatherSize = sz, showBattPercent = true, battX = 98))
                    add(PhotoLayoutConfig.forPreset(preset).copy(showWeather = true, weatherSize = sz, barMode = PhotoLayoutConfig.PhotoBarMode.BATTERY))
                }
            }
            add(PhotoLayoutConfig(clockStyle = PhotoLayoutConfig.ClockStyle.COMPACT, clockX = 16, clockY = 214, showWeather = true))
        }
        for (pl in configs) {
            val (wx, wy) = pl.resolvedWeatherPos()
            val sz = pl.weatherSize.px
            assertTrue("Weather X out of bounds: $wx..${wx + sz}", wx >= 6 && wx + sz <= 166)
            assertTrue("Weather Y out of bounds: $wy..${wy + sz}", wy >= 6 && wy + sz <= 314)
            // Must never overlap the clock block!
            val cx = pl.resolvedClockX()
            val cy = pl.resolvedClockY()
            val overlapsClock = wx < cx + pl.clockStyle.blockW && wx + sz > cx && wy < cy + pl.clockStyle.blockH && wy + sz > cy
            assertFalse("Weather ($wx,$wy ${sz}px) overlapped clock ($cx,$cy) in $pl", overlapsClock)
        }

        // 5. Manual mode respects user-chosen X/Y and clamps safely inside 172x320
        val manual = bottomDefault.copy(weatherAutoPos = false, weatherX = 24, weatherY = 180)
        assertEquals(24 to 180, manual.resolvedWeatherPos())

        // 6. StudioLibrary JSON round-trip preserves all weather style/color/size/position fields
        val saved = com.pimentel.band9uploader.features.StudioLibrary.SavedWatchface(
            id = "wx_test_1",
            name = "GIF Clima Pixel",
            kind = com.pimentel.band9uploader.features.StudioLibrary.Kind.GIF,
            createdAtMs = 123456L,
            themeName = WatchfaceThemes.ThemeStyle.PIXEL_ARCADE.name,
            paletteId = WatchfaceThemes.ThemeStyle.PIXEL_ARCADE.palettes.first().id,
            showWeather = true,
            weatherStyle = WatchfaceThemes.WeatherIconStyle.PIXEL.name,
            weatherColor = WatchfaceThemes.WeatherColorMode.MONO_INK.name,
            photoLayout = manual.copy(
                weatherSize = WatchfaceThemes.WeatherSizePreset.SMALL,
                weatherIconStyle = WatchfaceThemes.WeatherIconStyle.LINE_NEON,
                weatherColorMode = WatchfaceThemes.WeatherColorMode.MONO_INK,
            ),
        )
        val decoded = com.pimentel.band9uploader.features.StudioLibrary.decodeMeta(
            com.pimentel.band9uploader.features.StudioLibrary.encodeMeta(saved),
        )!!
        assertTrue(decoded.showWeather)
        assertEquals(WatchfaceThemes.WeatherIconStyle.PIXEL.name, decoded.weatherStyle)
        assertEquals(WatchfaceThemes.WeatherColorMode.MONO_INK.name, decoded.weatherColor)
        assertTrue(decoded.photoLayout.showWeather)
        assertFalse(decoded.photoLayout.weatherAutoPos)
        assertEquals(24, decoded.photoLayout.weatherX)
        assertEquals(180, decoded.photoLayout.weatherY)
        assertEquals(WatchfaceThemes.WeatherSizePreset.SMALL, decoded.photoLayout.weatherSize)
        assertEquals(WatchfaceThemes.WeatherIconStyle.LINE_NEON, decoded.photoLayout.weatherIconStyle)
        assertEquals(WatchfaceThemes.WeatherColorMode.MONO_INK, decoded.photoLayout.weatherColorMode)
    }

    private fun verifyElf32Abi(elf: ByteArray, expectedPhdrCount: Int) {
        val bb = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x7F.toByte(), elf[0])
        assertEquals('E'.code.toByte(), elf[1])
        assertEquals('L'.code.toByte(), elf[2])
        assertEquals('F'.code.toByte(), elf[3])
        assertEquals(3.toShort(), bb.getShort(16))         // ET_DYN
        assertEquals(40.toShort(), bb.getShort(18))        // EM_ARM
        assertEquals(0x05000400, bb.getInt(36))            // EABI5 + HardFP
        val phoff = bb.getInt(28)
        val phnum = bb.getShort(44).toInt()
        assertEquals(expectedPhdrCount, phnum)
        for (i in 0 until phnum) {
            val align = bb.getInt(phoff + i * 32 + 28)
            assertEquals("PT[$i] must have p_align=4 for Cortex-M33 SRAM", 4, align)
        }
    }

    private fun verifyResourceSysVHash(resSo: ByteArray, sprites: List<N69CleanRoomBuilder.EncodedSprite>) {
        val bb = ByteBuffer.wrap(resSo).order(ByteOrder.LITTLE_ENDIAN)
        val hashOff = 0x94
        val nbucket = bb.getInt(hashOff)
        val nchain = bb.getInt(hashOff + 4)
        assertEquals(1 + 2 * sprites.size, nchain)

        val dynsymOff = hashOff + (2 + nbucket + nchain) * 4
        val dynstrOff = dynsymOff + nchain * 16

        fun lookup(target: String): Int {
            var h = 0
            for (ch in target) {
                h = (h shl 4) + (ch.code and 0xFF)
                val g = h and 0xF0000000.toInt()
                if (g != 0) h = h xor (g ushr 24)
                h = h and g.inv()
            }
            val b = ((h.toLong() and 0xFFFFFFFFL) % nbucket.toLong()).toInt()
            var symIdx = bb.getInt(hashOff + 8 + b * 4)
            while (symIdx != 0) {
                val stName = bb.getInt(dynsymOff + symIdx * 16)
                if (readCString(resSo, dynstrOff + stName) == target) return symIdx
                symIdx = bb.getInt(hashOff + 8 + (nbucket + symIdx) * 4)
            }
            return 0
        }

        for (sp in sprites) {
            assertNotEquals("Missing ${sp.name}_map in SysV hash", 0, lookup("${sp.name}_map"))
            assertNotEquals("Missing ${sp.name} in SysV hash", 0, lookup(sp.name))
        }
    }

    private fun findU32(buf: ByteArray, value: Int): Int {
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        var off = 0
        while (off + 4 <= buf.size) {
            if (bb.getInt(off) == value) return off
            off += 4
        }
        return -1
    }

    private fun readCString(buf: ByteArray, start: Int): String {
        var end = start
        while (end < buf.size && buf[end] != 0.toByte()) end++
        return String(buf, start, end - start, Charsets.US_ASCII)
    }
}
