package com.pimentel.band9uploader.features

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * RFC 6238 TOTP engine + Base32 / otpauth:// parser + Android Keystore AES-256-GCM local vault
 * + PBKDF2-HMAC-SHA256 / Encrypt-then-MAC Band 9 Active flash encryption.
 *
 * Security notes:
 * - Stored in a dedicated private SharedPreferences file (`band9_totp_vault_enc`) encrypted with
 *   a non-exportable Android Keystore AES-256-GCM key (`band9_totp_vault_v1`).
 * - Deliberately excluded from `ConfigBackup` so sharing/exporting settings never leaks 2FA seeds.
 */
object TotpVault {

    const val MAX_ACCOUNTS = 8
    const val ALGO_SHA1 = 0
    const val ALGO_SHA256 = 1
    const val PIN_MIN_LEN = 4
    const val PIN_MAX_LEN = 8
    const val DEFAULT_AUTO_LOCK_SEC = 60
    const val DEFAULT_KDF_ITERATIONS = 2048
    const val ACCOUNT_RECORD_BYTES = 88 // 64B secret + 4B meta + 20B ASCII label
    const val VAULT_PAYLOAD_BYTES = MAX_ACCOUNTS * ACCOUNT_RECORD_BYTES // 704B = 22 * 32B

    val AUTO_LOCK_PRESETS: List<Pair<Int, String>> = listOf(
        0 to "Ao apagar tela",
        30 to "30 seg",
        60 to "1 min",
        120 to "2 min",
        300 to "5 min",
        600 to "10 min",
    )

    private const val PREFS_NAME = "band9_totp_vault_enc"
    private const val KEY_PAYLOAD = "vault_gcm_v1"
    private const val KEY_LOCK_SETTINGS = "vault_lock_gcm_v1"
    private const val KEYSTORE_ALIAS = "band9_totp_vault_v1"

    data class LockSettings(
        val pin: String = "",
        val autoLockSec: Int = DEFAULT_AUTO_LOCK_SEC,
        val kdfIterations: Int = DEFAULT_KDF_ITERATIONS,
    ) {
        val isPinEnabled: Boolean get() = pin.isNotEmpty()
    }

    data class Account(
        val id: String,
        val issuer: String,
        val label: String,
        val secretBase32: String,
        val algo: Int = ALGO_SHA1,
        val period: Int = 30,
    ) {
        fun decodedSecret(): ByteArray = decodeBase32(secretBase32)

        /** RFC 2104 key normalization: keys > 64 bytes are hashed with H(K) first. */
        fun normalizedSecretForHmac(): ByteArray {
            val raw = decodedSecret()
            if (raw.size <= 64) return raw
            val md = MessageDigest.getInstance(if (algo == ALGO_SHA256) "SHA-256" else "SHA-1")
            return md.digest(raw)
        }

        fun displayTitle(): String = issuer.ifBlank { label.ifBlank { "Conta 2FA" } }

        fun displaySubtitle(): String = when {
            issuer.isNotBlank() && label.isNotBlank() && !label.equals(issuer, ignoreCase = true) -> label
            else -> if (algo == ALGO_SHA256) "SHA-256 · ${period}s" else "TOTP · ${period}s"
        }
    }

    /** Official RFC 6238 SHA-1 test secret ("12345678901234567890") for instant 1-tap verification. */
    fun createDemoAccount(): Account = Account(
        id = "demo_rfc6238",
        issuer = "Demo 2FA",
        label = "RFC 6238 Teste",
        secretBase32 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
        algo = ALGO_SHA1,
        period = 30,
    )

    /** Decodes RFC 4648 Base32 (case-insensitive, ignores spaces, hyphens, and '=' padding). */
    fun decodeBase32(input: String): ByteArray {
        val cleaned = buildString(input.length) {
            for (ch in input) {
                when {
                    ch in 'A'..'Z' -> append(ch)
                    ch in 'a'..'z' -> append(ch.uppercaseChar())
                    ch in '2'..'7' -> append(ch)
                    ch == ' ' || ch == '-' || ch == '=' || ch == '\n' || ch == '\r' || ch == '\t' -> Unit
                    else -> throw IllegalArgumentException("Caractere Base32 inválido: '$ch'")
                }
            }
        }
        require(cleaned.isNotEmpty()) { "Chave secreta Base32 vazia." }
        val out = ByteArray((cleaned.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        var outIdx = 0
        for (ch in cleaned) {
            val v = if (ch in 'A'..'Z') (ch - 'A') else (ch - '2' + 26)
            buffer = (buffer shl 5) or v
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out[outIdx++] = ((buffer ushr bitsLeft) and 0xFF).toByte()
            }
        }
        require(outIdx > 0) { "Chave secreta muito curta." }
        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Encodes raw secret bytes into unpadded RFC 4648 uppercase Base32. */
    fun encodeBase32(bytes: ByteArray): String {
        require(bytes.isNotEmpty()) { "Chave secreta vazia." }
        val sb = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                sb.append(BASE32_ALPHABET[(buffer ushr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) {
            sb.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return sb.toString()
    }

    /**
     * Parses a standard `otpauth://totp/...` URI (pure JVM, no Android Uri dependency required).
     * Example: `otpauth://totp/GitHub:pimentelleo?secret=JBSWY3DPEHPK3PXP&issuer=GitHub`
     */
    fun parseOtpAuthUri(rawUri: String): Account {
        val trimmed = rawUri.trim()
        require(trimmed.startsWith("otpauth://", ignoreCase = true)) {
            "URI deve começar com otpauth://totp/..."
        }
        val afterScheme = trimmed.substring("otpauth://".length)
        val slashIdx = afterScheme.indexOf('/')
        require(slashIdx > 0) { "URI otpauth inválido." }
        val type = afterScheme.substring(0, slashIdx).lowercase(Locale.ROOT)
        require(type == "totp") { "Apenas TOTP (baseado em tempo) é suportado; recebido '$type'." }

        val rest = afterScheme.substring(slashIdx + 1)
        val qIdx = rest.indexOf('?')
        val rawPath = if (qIdx >= 0) rest.substring(0, qIdx) else rest
        val rawQuery = if (qIdx >= 0) rest.substring(qIdx + 1) else ""

        val decodedPath = URLDecoder.decode(rawPath, "UTF-8").trim()
        val params = LinkedHashMap<String, String>()
        if (rawQuery.isNotEmpty()) {
            for (pair in rawQuery.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = URLDecoder.decode(pair.substring(0, eq), "UTF-8").lowercase(Locale.ROOT)
                    val v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                    params[k] = v
                }
            }
        }

        val secret = params["secret"]?.trim().orEmpty()
        require(secret.isNotEmpty()) { "Parâmetro 'secret' ausente na URI otpauth." }
        // Validate Base32 immediately
        decodeBase32(secret)

        val digits = params["digits"]?.toIntOrNull() ?: 6
        require(digits == 6) { "Apenas códigos de 6 dígitos são suportados (recebido $digits)." }

        val period = (params["period"]?.toIntOrNull() ?: 30).also {
            require(it == 30 || it == 60) { "Período suportado: 30s ou 60s (recebido ${it}s)." }
        }

        val algoStr = params["algorithm"]?.uppercase(Locale.ROOT) ?: "SHA1"
        val algo = when (algoStr) {
            "SHA1", "SHA-1" -> ALGO_SHA1
            "SHA256", "SHA-256" -> ALGO_SHA256
            else -> throw IllegalArgumentException("Algoritmo não suportado: $algoStr (use SHA1 ou SHA256).")
        }

        val colonIdx = decodedPath.indexOf(':')
        val pathIssuer = if (colonIdx > 0) decodedPath.substring(0, colonIdx).trim() else ""
        val pathLabel = if (colonIdx >= 0) decodedPath.substring(colonIdx + 1).trim() else decodedPath
        val issuer = params["issuer"]?.trim().orEmpty().ifBlank { pathIssuer }
        val cleanSecret = secret.uppercase(Locale.ROOT).replace(" ", "").replace("-", "")

        return Account(
            id = "acc_${System.currentTimeMillis()}_${cleanSecret.hashCode().and(0xFFFF)}",
            issuer = issuer.ifBlank { pathLabel.ifBlank { "Conta 2FA" } },
            label = if (issuer.isNotBlank()) pathLabel else "",
            secretBase32 = cleanSecret,
            algo = algo,
            period = period,
        )
    }

    /** Generates a 6-digit RFC 6238 TOTP code matching the Cortex-M33 C engine bit-for-bit. */
    fun generateCode(
        secretBytes: ByteArray,
        unixSec: Long = System.currentTimeMillis() / 1000L,
        period: Int = 30,
        algo: Int = ALGO_SHA1,
    ): String {
        val safePeriod = if (period in 15..120) period.toLong() else 30L
        val counter = unixSec / safePeriod
        return generateCodeForCounter(secretBytes, counter, algo)
    }

    fun generateCodeForCounter(
        secretBytes: ByteArray,
        counter: Long,
        algo: Int = ALGO_SHA1,
    ): String {
        val jcaAlgo = if (algo == ALGO_SHA256) "HmacSHA256" else "HmacSHA1"
        val mac = Mac.getInstance(jcaAlgo)
        mac.init(SecretKeySpec(secretBytes, jcaAlgo))
        val msg = ByteBuffer.allocate(8).putLong(counter).array()
        val digest = mac.doFinal(msg)
        val off = digest[digest.size - 1].toInt() and 0x0F
        val bin = ((digest[off].toInt() and 0x7F) shl 24) or
            ((digest[off + 1].toInt() and 0xFF) shl 16) or
            ((digest[off + 2].toInt() and 0xFF) shl 8) or
            (digest[off + 3].toInt() and 0xFF)
        return String.format(Locale.ROOT, "%06d", bin % 1_000_000)
    }

    fun remainingSeconds(unixSec: Long = System.currentTimeMillis() / 1000L, period: Int = 30): Int {
        val p = if (period in 15..120) period else 30
        val elapsed = ((unixSec % p) + p) % p
        return (p - elapsed).toInt()
    }

    fun formatCodeSpaced(code6: String): String =
        if (code6.length == 6) "${code6.substring(0, 3)} ${code6.substring(3)}" else code6

    // =========================================================================
    // Band 9 Active Flash Vault Encryption (PBKDF2-HMAC-SHA256 + Encrypt-then-MAC)
    // Matches firmware_totp/band9_totp.c bit-for-bit!
    // =========================================================================

    fun isValidPin(pin: String): Boolean =
        pin.isEmpty() || (pin.length in PIN_MIN_LEN..PIN_MAX_LEN && pin.all { it in '0'..'9' })

    fun normalizeAutoLockSec(sec: Int): Int = when {
        sec <= 0 -> 0
        sec > 3600 -> 3600
        else -> sec
    }

    fun generateRandomSalt16(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    internal fun hmacSha256(key: ByteArray, vararg chunks: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        for (c in chunks) mac.update(c)
        return mac.doFinal()
    }

    /** RFC 2898 PBKDF2-HMAC-SHA256 (dkLen = 32 bytes -> block index 1 only). */
    fun pbkdf2HmacSha256(password: ByteArray, salt16: ByteArray, iterations: Int): ByteArray {
        require(password.isNotEmpty()) { "PIN vazio." }
        require(salt16.size == 16) { "Salt deve ter 16 bytes." }
        val iters = iterations.coerceIn(1, 16384)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))

        val initBlock = ByteArray(20)
        System.arraycopy(salt16, 0, initBlock, 0, 16)
        initBlock[19] = 1
        var u = mac.doFinal(initBlock)
        val t = u.copyOf()
        for (i in 1 until iters) {
            u = mac.doFinal(u)
            for (j in 0 until 32) {
                t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
        }
        return t
    }

    data class EncryptedVaultPayload(
        val ciphertext: ByteArray,
        val authTag16: ByteArray,
    )

    private fun buildVaultAad(salt16: ByteArray, accountCount: Int, autoLockSec: Int, kdfIterations: Int): ByteArray {
        val aad = ByteArray(21)
        System.arraycopy(salt16, 0, aad, 0, 16)
        aad[16] = (accountCount and 0xFF).toByte()
        aad[17] = (autoLockSec and 0xFF).toByte()
        aad[18] = ((autoLockSec ushr 8) and 0xFF).toByte()
        aad[19] = (kdfIterations and 0xFF).toByte()
        aad[20] = ((kdfIterations ushr 8) and 0xFF).toByte()
        return aad
    }

    fun encryptVaultPayload(
        plaintext544: ByteArray,
        pin: String,
        salt16: ByteArray,
        accountCount: Int,
        autoLockSec: Int,
        kdfIterations: Int = DEFAULT_KDF_ITERATIONS,
    ): EncryptedVaultPayload {
        require(plaintext544.size == VAULT_PAYLOAD_BYTES) { "Payload deve ter $VAULT_PAYLOAD_BYTES bytes." }
        require(pin.isNotEmpty() && isValidPin(pin)) { "PIN deve ter entre $PIN_MIN_LEN e $PIN_MAX_LEN dígitos." }
        require(salt16.size == 16) { "Salt deve ter 16 bytes." }
        val safeAutoLock = normalizeAutoLockSec(autoLockSec)
        val safeIters = kdfIterations.coerceIn(1, 16384)

        val masterKey = pbkdf2HmacSha256(pin.toByteArray(Charsets.US_ASCII), salt16, safeIters)
        val encKey = hmacSha256(masterKey, "B9TOTP-ENC-v2".toByteArray(Charsets.US_ASCII))
        val macKey = hmacSha256(masterKey, "B9TOTP-MAC-v2".toByteArray(Charsets.US_ASCII))

        val ct = ByteArray(VAULT_PAYLOAD_BYTES)
        val ctrIn = ByteArray(20)
        System.arraycopy(salt16, 0, ctrIn, 0, 16)
        for (blk in 0 until (VAULT_PAYLOAD_BYTES / 32)) {
            ctrIn[16] = ((blk ushr 24) and 0xFF).toByte()
            ctrIn[17] = ((blk ushr 16) and 0xFF).toByte()
            ctrIn[18] = ((blk ushr 8) and 0xFF).toByte()
            ctrIn[19] = (blk and 0xFF).toByte()
            val ks = hmacSha256(encKey, ctrIn)
            val base = blk * 32
            for (j in 0 until 32) {
                ct[base + j] = (plaintext544[base + j].toInt() xor ks[j].toInt()).toByte()
            }
        }
        val aad = buildVaultAad(salt16, accountCount, safeAutoLock, safeIters)
        val tag16 = hmacSha256(macKey, aad, ct).copyOf(16)
        return EncryptedVaultPayload(ct, tag16)
    }

    /** Pure-JVM decrypt & MAC verifier matching the Cortex-M33 firmware (returns null on wrong PIN/tamper). */
    fun decryptVaultPayload(
        ciphertext544: ByteArray,
        authTag16: ByteArray,
        pin: String,
        salt16: ByteArray,
        accountCount: Int,
        autoLockSec: Int,
        kdfIterations: Int = DEFAULT_KDF_ITERATIONS,
    ): ByteArray? {
        if (ciphertext544.size != VAULT_PAYLOAD_BYTES || authTag16.size != 16 || salt16.size != 16) return null
        if (pin.isEmpty() || !isValidPin(pin)) return null
        val safeAutoLock = normalizeAutoLockSec(autoLockSec)
        val safeIters = kdfIterations.coerceIn(1, 16384)

        val masterKey = pbkdf2HmacSha256(pin.toByteArray(Charsets.US_ASCII), salt16, safeIters)
        val encKey = hmacSha256(masterKey, "B9TOTP-ENC-v2".toByteArray(Charsets.US_ASCII))
        val macKey = hmacSha256(masterKey, "B9TOTP-MAC-v2".toByteArray(Charsets.US_ASCII))

        val aad = buildVaultAad(salt16, accountCount, safeAutoLock, safeIters)
        val expectedTag = hmacSha256(macKey, aad, ciphertext544).copyOf(16)
        var diff = 0
        for (i in 0 until 16) {
            diff = diff or (expectedTag[i].toInt() xor authTag16[i].toInt())
        }
        if (diff != 0) return null

        val plain = ByteArray(VAULT_PAYLOAD_BYTES)
        val ctrIn = ByteArray(20)
        System.arraycopy(salt16, 0, ctrIn, 0, 16)
        for (blk in 0 until (VAULT_PAYLOAD_BYTES / 32)) {
            ctrIn[16] = ((blk ushr 24) and 0xFF).toByte()
            ctrIn[17] = ((blk ushr 16) and 0xFF).toByte()
            ctrIn[18] = ((blk ushr 8) and 0xFF).toByte()
            ctrIn[19] = (blk and 0xFF).toByte()
            val ks = hmacSha256(encKey, ctrIn)
            val base = blk * 32
            for (j in 0 until 32) {
                plain[base + j] = (ciphertext544[base + j].toInt() xor ks[j].toInt()).toByte()
            }
        }
        return plain
    }

    // =========================================================================
    // Android Keystore AES-256-GCM Encrypted Persistence
    // =========================================================================

    fun loadLockSettings(context: Context): LockSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val blob = prefs.getString(KEY_LOCK_SETTINGS, null) ?: return LockSettings()
        return try {
            val o = JSONObject(decryptFromKeystore(blob))
            val pin = o.optString("pin", "").let { if (isValidPin(it)) it else "" }
            val autoLock = normalizeAutoLockSec(o.optInt("autoLockSec", DEFAULT_AUTO_LOCK_SEC))
            val iters = o.optInt("kdfIterations", DEFAULT_KDF_ITERATIONS).coerceIn(1, 16384)
            LockSettings(pin = pin, autoLockSec = autoLock, kdfIterations = iters)
        } catch (_: Exception) {
            LockSettings()
        }
    }

    fun saveLockSettings(context: Context, settings: LockSettings) {
        require(isValidPin(settings.pin)) { "PIN inválido." }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = JSONObject()
            .put("pin", settings.pin)
            .put("autoLockSec", normalizeAutoLockSec(settings.autoLockSec))
            .put("kdfIterations", settings.kdfIterations.coerceIn(1, 16384))
            .toString()
        prefs.edit().putString(KEY_LOCK_SETTINGS, encryptWithKeystore(json)).apply()
    }

    fun loadAccounts(context: Context): MutableList<Account> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val blob = prefs.getString(KEY_PAYLOAD, null) ?: return mutableListOf()
        return try {
            val jsonStr = decryptFromKeystore(blob)
            deserializeAccounts(jsonStr)
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveAccounts(context: Context, accounts: List<Account>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (accounts.isEmpty()) {
            prefs.edit().remove(KEY_PAYLOAD).apply()
            return
        }
        val jsonStr = serializeAccounts(accounts.take(MAX_ACCOUNTS))
        val encrypted = encryptWithKeystore(jsonStr)
        prefs.edit().putString(KEY_PAYLOAD, encrypted).apply()
    }

    internal fun serializeAccounts(accounts: List<Account>): String {
        val arr = JSONArray()
        for (a in accounts) {
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("issuer", a.issuer)
                    .put("label", a.label)
                    .put("secret", a.secretBase32)
                    .put("algo", a.algo)
                    .put("period", a.period)
            )
        }
        return arr.toString()
    }

    internal fun deserializeAccounts(jsonStr: String): MutableList<Account> {
        val arr = JSONArray(jsonStr)
        val out = mutableListOf<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sec = o.optString("secret", "")
            if (sec.isBlank()) continue
            out.add(
                Account(
                    id = o.optString("id", "acc_$i"),
                    issuer = o.optString("issuer", ""),
                    label = o.optString("label", ""),
                    secretBase32 = sec,
                    algo = o.optInt("algo", ALGO_SHA1),
                    period = o.optInt("period", 30).let { if (it == 60) 60 else 30 },
                )
            )
        }
        return out
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encryptWithKeystore(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decryptFromKeystore(encoded: String): String {
        val parts = encoded.split(':')
        require(parts.size == 2) { "Payload cifrado inválido." }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    /** Convenience helper for Android Uri strings or pasted text. */
    fun looksLikeOtpAuthUri(text: String): Boolean =
        text.trim().startsWith("otpauth://", ignoreCase = true)

    fun looksLikeOtpAuthMigrationUri(text: String): Boolean =
        text.trim().startsWith("otpauth-migration://", ignoreCase = true)

    /** Unified QR code / pasted URI parser supporting both `otpauth://totp/...` and Google Authenticator `otpauth-migration://`. */
    fun parseQrCodePayload(rawText: String): List<Account> {
        val trimmed = rawText.trim()
        return when {
            looksLikeOtpAuthMigrationUri(trimmed) -> parseGoogleAuthMigrationUri(trimmed)
            looksLikeOtpAuthUri(trimmed) -> listOf(parseOtpAuthUri(trimmed))
            else -> throw IllegalArgumentException(
                "QR Code não é uma conta 2FA válida (esperado otpauth://totp/... ou exportação do Google Authenticator)."
            )
        }
    }

    /**
     * Pure-JVM decoder for Google Authenticator batch export QR codes (`otpauth-migration://offline?data=...`).
     * Extracts all compatible 6-digit TOTP (SHA-1 / SHA-256) accounts without external Protobuf dependencies.
     */
    fun parseGoogleAuthMigrationUri(rawUri: String): List<Account> {
        val trimmed = rawUri.trim()
        require(looksLikeOtpAuthMigrationUri(trimmed)) { "URI de migração inválida." }
        val qIdx = trimmed.indexOf('?')
        require(qIdx >= 0) { "Parâmetro 'data' ausente na URI de migração." }
        var rawData = ""
        for (pair in trimmed.substring(qIdx + 1).split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq).equals("data", ignoreCase = true)) {
                rawData = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                break
            }
        }
        require(rawData.isNotBlank()) { "Parâmetro 'data' ausente na URI de migração." }
        // Normalize URL-safe Base64 and '+' converted to spaces by URLDecoder
        val normalizedB64 = rawData.trim().replace(' ', '+').replace('-', '+').replace('_', '/')
        val padLen = (4 - (normalizedB64.length % 4)) % 4
        val payload = try {
            java.util.Base64.getDecoder().decode(normalizedB64 + "=".repeat(padLen))
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Payload Base64 de migração inválido.")
        }

        val out = mutableListOf<Account>()
        var pos = 0
        var idx = 0
        while (pos < payload.size) {
            val (tag, afterTag) = readProtoVarint(payload, pos)
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            if (fieldNum == 1 && wireType == 2) {
                val (lenLong, start) = readProtoVarint(payload, afterTag)
                val len = lenLong.toInt()
                require(len >= 0 && start + len <= payload.size) { "Payload Protobuf truncado." }
                parseMigrationOtpEntry(payload.copyOfRange(start, start + len), idx++)?.let { out.add(it) }
                pos = start + len
            } else {
                pos = skipProtoField(payload, afterTag, wireType)
            }
        }
        require(out.isNotEmpty()) {
            "Nenhuma conta TOTP de 6 dígitos (SHA-1/SHA-256) encontrada neste QR de exportação."
        }
        return out
    }

    private fun parseMigrationOtpEntry(buf: ByteArray, index: Int): Account? {
        var secret = ByteArray(0)
        var name = ""
        var issuer = ""
        var algorithm = 0
        var digits = 0
        var type = 0
        var pos = 0
        while (pos < buf.size) {
            val (tag, afterTag) = readProtoVarint(buf, pos)
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when {
                fieldNum == 1 && wireType == 2 -> {
                    val (lenLong, start) = readProtoVarint(buf, afterTag)
                    val len = lenLong.toInt()
                    require(len >= 0 && start + len <= buf.size) { "Segredo Protobuf truncado." }
                    secret = buf.copyOfRange(start, start + len)
                    pos = start + len
                }
                fieldNum == 2 && wireType == 2 -> {
                    val (lenLong, start) = readProtoVarint(buf, afterTag)
                    val len = lenLong.toInt()
                    require(len >= 0 && start + len <= buf.size) { "Nome Protobuf truncado." }
                    name = String(buf, start, len, Charsets.UTF_8).trim()
                    pos = start + len
                }
                fieldNum == 3 && wireType == 2 -> {
                    val (lenLong, start) = readProtoVarint(buf, afterTag)
                    val len = lenLong.toInt()
                    require(len >= 0 && start + len <= buf.size) { "Emissor Protobuf truncado." }
                    issuer = String(buf, start, len, Charsets.UTF_8).trim()
                    pos = start + len
                }
                fieldNum == 4 && wireType == 0 -> {
                    val (v, next) = readProtoVarint(buf, afterTag)
                    algorithm = v.toInt()
                    pos = next
                }
                fieldNum == 5 && wireType == 0 -> {
                    val (v, next) = readProtoVarint(buf, afterTag)
                    digits = v.toInt()
                    pos = next
                }
                fieldNum == 6 && wireType == 0 -> {
                    val (v, next) = readProtoVarint(buf, afterTag)
                    type = v.toInt()
                    pos = next
                }
                else -> pos = skipProtoField(buf, afterTag, wireType)
            }
        }
        if (secret.isEmpty()) return null
        if (type != 0 && type != 2) return null // Skip HOTP (type == 1)
        if (digits != 0 && digits != 1) return null // Only 6-digit codes (0=unspecified, 1=SIX)
        val algo = when (algorithm) {
            0, 1 -> ALGO_SHA1
            2 -> ALGO_SHA256
            else -> return null // Skip SHA512 / MD5
        }
        val finalIssuer: String
        val finalLabel: String
        if (issuer.isEmpty()) {
            val colon = name.indexOf(':')
            if (colon > 0) {
                finalIssuer = name.substring(0, colon).trim()
                finalLabel = name.substring(colon + 1).trim()
            } else {
                finalIssuer = name.ifBlank { "Conta 2FA" }
                finalLabel = ""
            }
        } else {
            finalIssuer = issuer
            val prefix = "$issuer:"
            finalLabel = if (name.startsWith(prefix, ignoreCase = true)) {
                name.substring(prefix.length).trim()
            } else {
                name
            }
        }
        val b32 = encodeBase32(secret)
        return Account(
            id = "mig_${System.currentTimeMillis()}_${index}_${b32.hashCode().and(0xFFFF)}",
            issuer = finalIssuer,
            label = finalLabel,
            secretBase32 = b32,
            algo = algo,
            period = 30,
        )
    }

    private fun readProtoVarint(buf: ByteArray, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var pos = start
        while (pos < buf.size && shift < 64) {
            val b = buf[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
        }
        throw IllegalArgumentException("Varint Protobuf inválido.")
    }

    private fun skipProtoField(buf: ByteArray, pos: Int, wireType: Int): Int = when (wireType) {
        0 -> readProtoVarint(buf, pos).second
        1 -> {
            require(pos + 8 <= buf.size) { "Campo Protobuf de 64 bits truncado." }
            pos + 8
        }
        2 -> {
            val (lenLong, start) = readProtoVarint(buf, pos)
            val len = lenLong.toInt()
            require(len >= 0 && start + len <= buf.size) { "Campo Protobuf truncado." }
            start + len
        }
        5 -> {
            require(pos + 4 <= buf.size) { "Campo Protobuf de 32 bits truncado." }
            pos + 4
        }
        else -> throw IllegalArgumentException("Tipo de campo Protobuf desconhecido: $wireType")
    }

    fun extractUriFromSharedText(text: String): String? {
        val idx = text.indexOf("otpauth://", ignoreCase = true)
        if (idx < 0) return null
        val end = text.indexOfAny(charArrayOf(' ', '\n', '\r', '\t'), idx)
        return if (end < 0) text.substring(idx).trim() else text.substring(idx, end).trim()
    }
}
