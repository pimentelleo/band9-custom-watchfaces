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
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * RFC 6238 TOTP engine + Base32 / otpauth:// parser + Android Keystore AES-256-GCM local vault.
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

    private const val PREFS_NAME = "band9_totp_vault_enc"
    private const val KEY_PAYLOAD = "vault_gcm_v1"
    private const val KEYSTORE_ALIAS = "band9_totp_vault_v1"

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
    // Android Keystore AES-256-GCM Encrypted Persistence
    // =========================================================================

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

    fun extractUriFromSharedText(text: String): String? {
        val idx = text.indexOf("otpauth://", ignoreCase = true)
        if (idx < 0) return null
        val end = text.indexOfAny(charArrayOf(' ', '\n', '\r', '\t'), idx)
        return if (end < 0) text.substring(idx).trim() else text.substring(idx, end).trim()
    }
}
