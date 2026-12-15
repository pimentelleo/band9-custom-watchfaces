package com.pimentel.band9uploader.features

import com.pimentel.band9uploader.protocol.XiaomiProto
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure-JVM local-LAN client for Band 9 PC Bridge (Windows tray agent).
 *
 * Security & battery invariants:
 * - Zero background sockets or polling: speaks to the PC ONLY when the user opens Music on
 *   the Band 9 Active, presses a Music control button, or taps Discover/Test in the app.
 * - Uses raw TCP Socket HTTP/1.1 (no global Android cleartext flag needed) and strictly restricts
 *   requests to private RFC1918 LAN IPs / loopback / `.local` hostnames so the pairing PIN can
 *   never leak to the public internet.
 */
object PcBridgeClient {

    const val DEFAULT_PORT = 8942
    const val DISCOVERY_PORT = 8943
    const val DISCOVERY_MAGIC = "BAND9_DISCOVER_V1"

    enum class Mode(val prefValue: String, val label: String) {
        AUTO("AUTO", "Auto (Chamada PC)"),
        PC_MIC("PC_MIC", "PC · Mic"),
        PC_MEDIA("PC_MEDIA", "PC · Mídia"),
        ;

        companion object {
            fun fromPref(raw: String?): Mode =
                entries.firstOrNull { it.prefValue.equals(raw, ignoreCase = true) } ?: AUTO
        }
    }

    data class DiscoveredPc(
        val ip: String,
        val host: String,
        val port: Int,
        val version: String,
        val mac: String = "",
        val macs: List<String> = emptyList(),
    ) {
        fun matchesMac(targetMac: String): Boolean {
            val want = normalizeMac(targetMac)
            if (want.isEmpty()) return false
            if (normalizeMac(mac) == want) return true
            return macs.any { normalizeMac(it) == want }
        }
    }

    data class PairingPayload(
        val host: String,
        val port: Int,
        val pin: String,
        val mac: String,
        val name: String,
    )

    data class PcNotification(
        val id: Long,
        val appId: String,
        val appName: String,
        val title: String,
        val body: String,
        val timestampMs: Long,
        val action: String = "add",
    )

    sealed class StreamExit {
        data object Closed : StreamExit()
        data class Error(val reason: String, val unauthorized: Boolean = false) : StreamExit()
    }

    data class PcStatus(
        val host: String,
        val version: String,
        val micMuted: Boolean,
        val volumePercent: Int,
        val teamsConnected: Boolean,
        val teamsInMeeting: Boolean,
        val teamsMuted: Boolean,
        val teamsHandRaised: Boolean,
        val activeSource: String,
        val effectiveMuted: Boolean,
        val message: String,
        val micInUse: Boolean = false,
        val activeApp: String = "",
        val activeMicCount: Int = 0,
        val totalMicCount: Int = 0,
        val mac: String = "",
        val macs: List<String> = emptyList(),
    ) {
        val hasActivePcCall: Boolean
            get() = teamsInMeeting || micInUse
    }

    sealed class Result<out T> {
        data class Ok<T>(val value: T) : Result<T>()
        data class Error(val reason: String, val unauthorized: Boolean = false) : Result<Nothing>()
    }

    /**
     * Strict RFC1918 / loopback / `.local` guard to ensure pairing PINs never leave the local LAN.
     */
    fun isPrivateLanHost(rawHost: String): Boolean {
        val h = rawHost.trim().lowercase(Locale.ROOT)
        if (h.isEmpty() || h.contains('/') || h.contains(' ') || h.contains('@')) return false
        if (h == "localhost" || h.endsWith(".local")) return true
        val parts = h.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 10 -> true
            a == 127 -> true
            a == 192 && b == 168 -> true
            a == 172 && b in 16..31 -> true
            else -> false
        }
    }

    /** Parses `"192.168.1.10"` or `"192.168.1.10:8942"` into `(host, port)`. */
    fun parseHostAndPort(raw: String, defaultPort: Int = DEFAULT_PORT): Pair<String, Int> {
        val trimmed = raw.trim().removePrefix("http://").removePrefix("https://").substringBefore('/')
        val colon = trimmed.lastIndexOf(':')
        if (colon > 0) {
            val host = trimmed.substring(0, colon).trim()
            val port = trimmed.substring(colon + 1).trim().toIntOrNull()
            return host to (if (port != null && port in 1..65535) port else defaultPort)
        }
        return trimmed to defaultPort
    }

    fun normalizePin(pin: String): String =
        pin.trim().uppercase(Locale.ROOT).replace(" ", "").replace("-", "")

    /** Normalizes any 12-hex MAC (`aabbccddeeff`, `AA-BB-CC-DD-EE-FF`, `aa:bb:...`) to `AA:BB:CC:DD:EE:FF`. */
    fun normalizeMac(raw: String): String {
        val hex = buildString(12) {
            for (ch in raw.trim()) {
                if (ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F') append(ch.uppercaseChar())
            }
        }
        if (hex.length != 12) return ""
        return buildString(17) {
            for (i in 0 until 6) {
                if (i > 0) append(':')
                append(hex, i * 2, i * 2 + 2)
            }
        }
    }

    /**
     * Parses a QR pairing URI produced by Band 9 PC Bridge (`band9pc://pair?h=...&p=...&k=...&m=...&n=...`).
     * Enforces RFC1918 private LAN IP validation and minimum PIN length.
     */
    fun parsePairingUri(raw: String): PairingPayload? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("band9pc://", ignoreCase = true)) return null
        val qIdx = trimmed.indexOf('?')
        if (qIdx < 0) return null
        val query = trimmed.substring(qIdx + 1)
        val params = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = java.net.URLDecoder.decode(pair.substring(0, eq), "UTF-8").lowercase(Locale.ROOT)
                val v = java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8").trim()
                params[k] = v
            }
        }
        val host = params["h"] ?: params["host"] ?: return null
        if (!isPrivateLanHost(host)) return null
        val port = (params["p"] ?: params["port"])?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
        val pinRaw = params["k"] ?: params["pin"] ?: params["token"] ?: return null
        val pin = normalizePin(pinRaw)
        if (pin.length < 6) return null
        val formattedPin = if (pin.length == 8) "${pin.substring(0, 4)}-${pin.substring(4)}" else pin
        val mac = normalizeMac(params["m"] ?: params["mac"] ?: "")
        val name = (params["n"] ?: params["name"] ?: "").ifBlank { host }
        return PairingPayload(host = host, port = port, pin = formattedPin, mac = mac, name = name)
    }

    /**
     * Stateless MAC-based LAN rediscovery: broadcasts once on UDP :8943 and returns the exact
     * Windows PC matching [targetMac] when DHCP changes its IPv4 address.
     */
    fun rediscoverByMac(
        targetMac: String,
        timeoutMs: Int = 550,
        discoveryPort: Int = DISCOVERY_PORT,
    ): DiscoveredPc? {
        val want = normalizeMac(targetMac)
        if (want.isEmpty()) return null
        return discoverOnLan(timeoutMs = timeoutMs, discoveryPort = discoveryPort)
            .firstOrNull { it.matchesMac(want) }
    }

    enum class WatchAction {
        TOGGLE_MIC,
        MEDIA_PLAY_PAUSE,
        MEDIA_NEXT,
        MEDIA_PREV,
        ADJUST_VOLUME,
        REFRESH_STATUS,
    }

    /**
     * Maps a Band 9 Active Music Control command to the PC Bridge action.
     *
     * In PC Mic mode (and Auto/PC Media during an active PC call), ▶/❚❚, ⏮, and ⏭ all
     * toggle the active microphone mute so the entire button row works as one large mute
     * target, while +/- controls Windows' default audio output volume.
     */
    fun resolveWatchAction(command: Int, mode: Mode, status: PcStatus?): WatchAction {
        val inMediaMode = mode == Mode.PC_MEDIA && status?.hasActivePcCall != true
        return when (command) {
            XiaomiProto.MEDIA_CMD_PLAY,
            XiaomiProto.MEDIA_CMD_PAUSE,
            XiaomiProto.MEDIA_CMD_STOP -> {
                if (inMediaMode) WatchAction.MEDIA_PLAY_PAUSE else WatchAction.TOGGLE_MIC
            }
            XiaomiProto.MEDIA_CMD_NEXT -> {
                if (inMediaMode) WatchAction.MEDIA_NEXT else WatchAction.TOGGLE_MIC
            }
            XiaomiProto.MEDIA_CMD_PREV -> {
                if (inMediaMode) WatchAction.MEDIA_PREV else WatchAction.TOGGLE_MIC
            }
            XiaomiProto.MEDIA_CMD_ADJUST_VOLUME -> WatchAction.ADJUST_VOLUME
            else -> WatchAction.REFRESH_STATUS
        }
    }

    /** Projects a PC status snapshot onto the Band 9 Active native Music Control screen. */
    fun buildWatchMediaSnapshot(status: PcStatus, mode: Mode): MediaBridge.MediaSnapshot {
        val vol = status.volumePercent.coerceIn(0, 100)
        return if (mode == Mode.PC_MEDIA && !status.hasActivePcCall) {
            MediaBridge.MediaSnapshot(
                state = XiaomiProto.MEDIA_STATE_PLAYING,
                volumePercent = vol,
                playerName = "PC",
                title = "MÍDIA PC",
                artist = "${status.host} · Vol $vol%",
                positionSec = 0,
                durationSec = 0,
            )
        } else {
            val muted = status.effectiveMuted
            val srcLabel = when {
                status.activeApp.isNotBlank() -> "${status.activeApp} PC"
                status.teamsInMeeting -> "Teams PC"
                else -> "Mic PC"
            }
            val hint = if (muted) "Falar" else "Mutar"
            MediaBridge.MediaSnapshot(
                state = if (muted) XiaomiProto.MEDIA_STATE_PAUSED else XiaomiProto.MEDIA_STATE_PLAYING,
                volumePercent = vol,
                playerName = srcLabel,
                title = if (muted) "PC: MIC MUTADO" else "PC: MIC ATIVO",
                artist = "$srcLabel · $hint",
                positionSec = 0,
                durationSec = 0,
            )
        }
    }

    /** Sends UDP broadcast `BAND9_DISCOVER_V1` on port 8943 and collects responding Windows PCs. */
    fun discoverOnLan(timeoutMs: Int = 1_200, discoveryPort: Int = DISCOVERY_PORT): List<DiscoveredPc> {
        val found = LinkedHashMap<String, DiscoveredPc>()
        val sock = DatagramSocket()
        try {
            sock.broadcast = true
            sock.soTimeout = 350
            val payload = DISCOVERY_MAGIC.toByteArray(Charsets.US_ASCII)
            val targets = listOf("255.255.255.255", "127.0.0.1")
            for (t in targets) {
                try {
                    val pkt = DatagramPacket(payload, payload.size, InetAddress.getByName(t), discoveryPort)
                    sock.send(pkt)
                } catch (_: Exception) {
                }
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(512)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val resp = DatagramPacket(buf, buf.size)
                    sock.receive(resp)
                    val ip = resp.address?.hostAddress.orEmpty()
                    if (!isPrivateLanHost(ip)) continue
                    val json = String(resp.data, resp.offset, resp.length, Charsets.UTF_8)
                    val parsed = parseDiscoveryJson(ip, json) ?: continue
                    found[ip] = parsed
                } catch (_: SocketTimeoutException) {
                    // continue until overall deadline
                }
            }
        } catch (_: Exception) {
        } finally {
            sock.close()
        }
        return found.values.toList()
    }

    fun getStatus(host: String, port: Int, pin: String, timeoutMs: Int = 650): Result<PcStatus> =
        requestStatus("GET", host, port, "/api/status", pin, timeoutMs)

    fun toggleMic(host: String, port: Int, pin: String, timeoutMs: Int = 1_200): Result<PcStatus> =
        requestStatus("POST", host, port, "/api/mic/toggle", pin, timeoutMs)

    fun toggleTeamsHand(host: String, port: Int, pin: String, timeoutMs: Int = 1_200): Result<PcStatus> =
        requestStatus("POST", host, port, "/api/teams/hand", pin, timeoutMs)

    fun setVolume(host: String, port: Int, pin: String, percent: Int, timeoutMs: Int = 1_200): Result<PcStatus> =
        requestStatus("POST", host, port, "/api/volume?percent=${percent.coerceIn(0, 100)}", pin, timeoutMs)

    fun sendMediaKey(host: String, port: Int, pin: String, action: String, timeoutMs: Int = 1_000): Result<PcStatus> =
        requestStatus("POST", host, port, "/api/media?action=$action", pin, timeoutMs)

    private fun requestStatus(
        method: String,
        rawHost: String,
        port: Int,
        path: String,
        pin: String,
        timeoutMs: Int,
    ): Result<PcStatus> {
        val (host, resolvedPort) = parseHostAndPort(rawHost, port)
        if (!isPrivateLanHost(host)) {
            return Result.Error("IP inválido: apenas rede local privada (192.168.x.x / 10.x.x.x) é permitida.")
        }
        val cleanPin = normalizePin(pin)
        if (cleanPin.length < 6) {
            return Result.Error("Informe o PIN de pareamento exibido no Band 9 PC Bridge.")
        }

        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(host, resolvedPort), timeoutMs)
            socket.soTimeout = timeoutMs
            val req = buildString {
                append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(host).append(':').append(resolvedPort).append("\r\n")
                append("X-Band9-Token: ").append(cleanPin).append("\r\n")
                append("Content-Length: 0\r\n")
                append("Connection: close\r\n\r\n")
            }
            socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()

            val rawResp = readAllBounded(BufferedInputStream(socket.getInputStream()), maxBytes = 32_768)
            parseHttpStatusResponse(rawResp)
        } catch (e: Exception) {
            Result.Error("PC inacessível ($host:$resolvedPort): ${e.message ?: "timeout"}")
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Maps a Windows notification handler PrimaryId to the best Band 9 Active package ID:
     * - Teams/WhatsApp/Discord/Telegram/Outlook reuse the watch's built-in native ROM icons
     * - GitHub/Copilot uses our crisp circular virtual badge (`b9.pc.github`)
     * - All other Windows apps use our crisp circular Windows PC badge (`b9.pc.win`)
     */
    fun mapPcAppToBandPackage(appId: String): String {
        val low = appId.trim().lowercase(Locale.ROOT)
        return when {
            low.contains("github") -> NotificationIconEncoder.VIRTUAL_PC_GITHUB_PKG
            low.contains("msteams") || low.contains("microsoft.teams") -> "com.microsoft.teams"
            low.contains("whatsapp") -> "com.whatsapp"
            low.contains("discord") -> "com.discord"
            low.contains("telegram") -> "org.telegram.messenger"
            low.contains("outlook") -> "com.microsoft.office.outlook"
            else -> NotificationIconEncoder.VIRTUAL_PC_WINDOWS_PKG
        }
    }

    /**
     * Opens a blocking local-LAN Server-Sent Events stream (`GET /api/events`) against the
     * Windows PC Bridge. Enforces the same RFC1918 LAN guard and `X-Band9-Token` PIN auth.
     * Callers close [activeSocketRef] to cancel cleanly from another thread with zero wait.
     */
    fun streamNotifications(
        rawHost: String,
        port: Int,
        pin: String,
        activeSocketRef: AtomicReference<Socket?>,
        connectTimeoutMs: Int = 2_000,
        readTimeoutMs: Int = 105_000,
        onConnected: () -> Unit = {},
        onNotification: (PcNotification) -> Unit,
    ): StreamExit {
        val (host, resolvedPort) = parseHostAndPort(rawHost, port)
        if (!isPrivateLanHost(host)) {
            return StreamExit.Error("IP inválido: apenas rede local privada (192.168.x.x / 10.x.x.x) é permitida.")
        }
        val cleanPin = normalizePin(pin)
        if (cleanPin.length < 6) {
            return StreamExit.Error("PIN inválido.", unauthorized = true)
        }

        val socket = Socket()
        activeSocketRef.set(socket)
        return try {
            socket.connect(InetSocketAddress(host, resolvedPort), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            val req = buildString {
                append("GET /api/events HTTP/1.1\r\n")
                append("Host: ").append(host).append(':').append(resolvedPort).append("\r\n")
                append("X-Band9-Token: ").append(cleanPin).append("\r\n")
                append("Accept: text/event-stream\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Connection: keep-alive\r\n\r\n")
            }
            socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()

            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val statusLine = reader.readLine()
                ?: return StreamExit.Error("Conexão encerrada pelo PC.")
            val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            if (code == 401) {
                return StreamExit.Error("PIN recusado pelo PC.", unauthorized = true)
            }
            if (code !in 200..299) {
                return StreamExit.Error("Erro HTTP $code ao abrir stream de notificações.")
            }

            // Skip HTTP response headers until blank line
            while (true) {
                val hdr = reader.readLine() ?: return StreamExit.Error("Cabeçalho HTTP incompleto.")
                if (hdr.isEmpty()) break
            }
            onConnected()

            val dataBuf = StringBuilder()
            while (true) {
                val line = reader.readLine() ?: break
                when {
                    line.startsWith(":") -> {
                        // Heartbeat comment (: ping / : connected)
                    }
                    line.startsWith("data:") -> {
                        if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                        dataBuf.append(line.substring(5).trimStart())
                    }
                    line.isEmpty() -> {
                        if (dataBuf.isNotEmpty()) {
                            parsePcNotificationJson(dataBuf.toString())?.let(onNotification)
                            dataBuf.setLength(0)
                        }
                    }
                }
            }
            StreamExit.Closed
        } catch (e: Exception) {
            StreamExit.Error(e.message ?: "stream encerrado")
        } finally {
            activeSocketRef.compareAndSet(socket, null)
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    internal fun parsePcNotificationJson(json: String): PcNotification? {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{")) return null
        val action = extractJsonString(trimmed, "action").lowercase(Locale.ROOT).ifBlank { "add" }
        val appId = extractJsonString(trimmed, "appId")
        val appName = extractJsonString(trimmed, "appName")
        val title = extractJsonString(trimmed, "title")
        val body = extractJsonString(trimmed, "body")
        val id = extractJsonLong(trimmed, "id", 0L)
        if (action == "remove") {
            if (id <= 0L) return null
            return PcNotification(
                id = id,
                appId = appId,
                appName = appName.ifBlank { "Windows PC" },
                title = "",
                body = "",
                timestampMs = 0L,
                action = "remove",
            )
        }
        if (title.isBlank() && body.isBlank()) return null
        val ts = extractJsonLong(trimmed, "timestampMs", 0L)
        return PcNotification(
            id = id,
            appId = appId,
            appName = appName.ifBlank { "Windows PC" },
            title = title.ifBlank { appName.ifBlank { "Windows PC" } },
            body = body,
            timestampMs = ts,
            action = "add",
        )
    }

    internal fun parseHttpStatusResponse(rawBytes: ByteArray): Result<PcStatus> {
        val text = String(rawBytes, Charsets.UTF_8)
        val sep = text.indexOf("\r\n\r\n")
        if (sep < 0) return Result.Error("Resposta HTTP incompleta do PC.")
        val headerBlock = text.substring(0, sep)
        val body = text.substring(sep + 4).trim()
        val statusLine = headerBlock.lineSequence().firstOrNull().orEmpty()
        val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        if (code == 401) {
            return Result.Error("PIN recusado pelo PC (verifique o PIN na bandeja do Windows).", unauthorized = true)
        }
        if (code !in 200..299) {
            return Result.Error("Erro HTTP $code do PC.")
        }
        val parsed = parseStatusJson(body) ?: return Result.Error("JSON de status inválido do PC.")
        return Result.Ok(parsed)
    }

    internal fun parseDiscoveryJson(ip: String, json: String): DiscoveredPc? {
        if (!json.contains("BAND9_PC_BRIDGE")) return null
        val host = extractJsonString(json, "host").ifBlank { ip }
        val port = extractJsonInt(json, "port", DEFAULT_PORT)
        val version = extractJsonString(json, "version")
        val mac = normalizeMac(extractJsonString(json, "mac"))
        val macs = extractJsonStringArray(json, "macs").map { normalizeMac(it) }.filter { it.isNotEmpty() }
        return DiscoveredPc(ip = ip, host = host, port = port, version = version, mac = mac, macs = macs)
    }

    internal fun parseStatusJson(json: String): PcStatus? {
        if (!json.startsWith("{")) return null
        val host = extractJsonString(json, "host")
        if (host.isEmpty() && !json.contains("\"micMuted\"")) return null
        val mac = normalizeMac(extractJsonString(json, "mac"))
        val macs = extractJsonStringArray(json, "macs").map { normalizeMac(it) }.filter { it.isNotEmpty() }
        return PcStatus(
            host = host.ifBlank { "Windows PC" },
            version = extractJsonString(json, "version"),
            micMuted = extractJsonBool(json, "micMuted", false),
            volumePercent = extractJsonInt(json, "volumePercent", 50).coerceIn(0, 100),
            teamsConnected = extractJsonBool(json, "teamsConnected", false),
            teamsInMeeting = extractJsonBool(json, "teamsInMeeting", false),
            teamsMuted = extractJsonBool(json, "teamsMuted", false),
            teamsHandRaised = extractJsonBool(json, "teamsHandRaised", false),
            activeSource = extractJsonString(json, "activeSource").ifBlank { "windows" },
            effectiveMuted = extractJsonBool(json, "effectiveMuted", false),
            message = extractJsonString(json, "message"),
            micInUse = extractJsonBool(json, "micInUse", false),
            activeApp = extractJsonString(json, "activeApp"),
            activeMicCount = extractJsonInt(json, "activeMicCount", 0),
            totalMicCount = extractJsonInt(json, "totalMicCount", 0),
            mac = mac,
            macs = macs,
        )
    }

    private fun readAllBounded(input: BufferedInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(2048)
        while (out.size() < maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes - out.size()))
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun extractJsonString(json: String, key: String): String {
        val m = Regex(""""$key"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(json) ?: return ""
        return unescapeJsonString(m.groupValues[1])
    }

    internal fun unescapeJsonString(raw: String): String {
        if (!raw.contains('\\')) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '"' -> { out.append('"'); i += 2 }
                    '\\' -> { out.append('\\'); i += 2 }
                    '/' -> { out.append('/'); i += 2 }
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'b' -> { out.append('\b'); i += 2 }
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                out.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        out.append(next); i += 2
                    }
                    else -> { out.append(next); i += 2 }
                }
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun extractJsonBool(json: String, key: String, default: Boolean): Boolean {
        val m = Regex(""""$key"\s*:\s*(true|false)""").find(json) ?: return default
        return m.groupValues[1] == "true"
    }

    private fun extractJsonInt(json: String, key: String, default: Int): Int {
        val m = Regex(""""$key"\s*:\s*(-?\d+)""").find(json) ?: return default
        return m.groupValues[1].toIntOrNull() ?: default
    }

    private fun extractJsonLong(json: String, key: String, default: Long): Long {
        val m = Regex(""""$key"\s*:\s*(-?\d+)""").find(json) ?: return default
        return m.groupValues[1].toLongOrNull() ?: default
    }

    private fun extractJsonStringArray(json: String, key: String): List<String> {
        val m = Regex(""""$key"\s*:\s*\[([^\]]*)]""").find(json) ?: return emptyList()
        return Regex(""""((?:[^"\\]|\\.)*)"""").findAll(m.groupValues[1])
            .map { it.groupValues[1] }
            .toList()
    }
}
