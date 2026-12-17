package com.example.smali

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class CipherMode(val label: String, val description: String) {
    XOR_UTF8("XOR (UTF-8 Key)", "Base64 or Hex ciphertext XORed byte-by-byte with ASCII/UTF-8 key"),
    XOR_HEX_KEY("XOR (Hex Key Bytes)", "Ciphertext XORed with raw hex-decoded key bytes"),
    AES_ECB_ASCII("AES-128 ECB (ASCII Key)", "AES/ECB/PKCS5Padding using 16-byte UTF-8 key"),
    AES_ECB_HEX("AES-128 ECB (Hex/MD5 Key)", "AES/ECB/PKCS5Padding using MD5(key) 16-byte digest"),
    AES_CBC_ZERO_IV("AES-128 CBC (Zero IV)", "AES/CBC/PKCS5Padding using 16-byte UTF-8 key & zero IV"),
    AES_CBC_KEY_IV("AES-128 CBC (Key as IV)", "AES/CBC/PKCS5Padding using 16-byte key for both key & IV"),
    RC4_UTF8("RC4 Stream (UTF-8 Key)", "RC4 stream cipher with UTF-8 key bytes"),
    BASE64_ONLY("Base64 Decode", "Direct Base64 UTF-8 decoding (no key)")
}

enum class InputEncoding(val label: String) {
    AUTO("Auto (Base64 / Hex)"),
    BASE64("Base64"),
    HEX("Hex"),
    RAW_UTF8("Raw Text")
}

data class DecryptionAttempt(
    val mode: CipherMode,
    val output: String,
    val printableScore: Int,
    val success: Boolean,
    val error: String? = null
)

object CipherEngine {

    fun decrypt(
        ciphertext: String,
        key: String,
        mode: CipherMode,
        encoding: InputEncoding
    ): DecryptionAttempt {
        if (ciphertext.isBlank()) {
            return DecryptionAttempt(mode, "", 0, false, "Enter ciphertext from the String Pool")
        }
        return try {
            val rawBytes = decodeInput(ciphertext.trim(), encoding)
            val keyUtf8 = key.toByteArray(StandardCharsets.UTF_8)
            val resultBytes = when (mode) {
                CipherMode.XOR_UTF8 -> xorBytes(rawBytes, keyUtf8)
                CipherMode.XOR_HEX_KEY -> {
                    val hexKey = hexToBytes(key) ?: keyUtf8
                    xorBytes(rawBytes, hexKey)
                }
                CipherMode.AES_ECB_ASCII -> aesDecrypt(rawBytes, normalizeAesKey(keyUtf8), "AES/ECB/PKCS5Padding", null)
                CipherMode.AES_ECB_HEX -> {
                    val md5Key = MessageDigest.getInstance("MD5").digest(keyUtf8)
                    aesDecrypt(rawBytes, md5Key, "AES/ECB/PKCS5Padding", null)
                }
                CipherMode.AES_CBC_ZERO_IV -> {
                    val k = normalizeAesKey(keyUtf8)
                    aesDecrypt(rawBytes, k, "AES/CBC/PKCS5Padding", ByteArray(16))
                }
                CipherMode.AES_CBC_KEY_IV -> {
                    val k = normalizeAesKey(keyUtf8)
                    aesDecrypt(rawBytes, k, "AES/CBC/PKCS5Padding", k)
                }
                CipherMode.RC4_UTF8 -> rc4(rawBytes, keyUtf8)
                CipherMode.BASE64_ONLY -> Base64.decode(ciphertext.trim(), Base64.DEFAULT)
            }
            val text = String(resultBytes, StandardCharsets.UTF_8)
            val score = computePrintableScore(text)
            DecryptionAttempt(
                mode = mode,
                output = text,
                printableScore = score,
                success = true
            )
        } catch (e: Exception) {
            DecryptionAttempt(
                mode = mode,
                output = "",
                printableScore = 0,
                success = false,
                error = e.message ?: "Decryption failed"
            )
        }
    }

    fun scanAllModes(
        ciphertext: String,
        key: String,
        encoding: InputEncoding
    ): List<DecryptionAttempt> {
        return CipherMode.entries
            .map { decrypt(ciphertext, key, it, encoding) }
            .sortedWith(compareByDescending<DecryptionAttempt> { it.success }.thenByDescending { it.printableScore })
    }

    private fun decodeInput(input: String, encoding: InputEncoding): ByteArray {
        return when (encoding) {
            InputEncoding.HEX -> hexToBytes(input) ?: error("Invalid hex input")
            InputEncoding.BASE64 -> Base64.decode(input, Base64.DEFAULT)
            InputEncoding.RAW_UTF8 -> input.toByteArray(StandardCharsets.UTF_8)
            InputEncoding.AUTO -> {
                val cleaned = input.replace("\\s+".toRegex(), "")
                if (cleaned.length % 2 == 0 && cleaned.matches(Regex("^[0-9a-fA-F]+$"))) {
                    hexToBytes(cleaned) ?: cleaned.toByteArray(StandardCharsets.UTF_8)
                } else {
                    try {
                        Base64.decode(cleaned, Base64.DEFAULT)
                    } catch (_: Exception) {
                        input.toByteArray(StandardCharsets.UTF_8)
                    }
                }
            }
        }
    }

    private fun xorBytes(data: ByteArray, key: ByteArray): ByteArray {
        if (key.isEmpty()) return data
        return ByteArray(data.size) { i ->
            (data[i].toInt() xor key[i % key.size].toInt()).toByte()
        }
    }

    private fun normalizeAesKey(key: ByteArray): ByteArray {
        return when {
            key.size == 16 || key.size == 24 || key.size == 32 -> key
            key.size > 16 -> key.copyOf(16)
            else -> ByteArray(16).also { key.copyInto(it) }
        }
    }

    private fun aesDecrypt(data: ByteArray, key: ByteArray, transformation: String, iv: ByteArray?): ByteArray {
        val cipher = Cipher.getInstance(transformation)
        val secretKey = SecretKeySpec(key, "AES")
        if (iv != null) {
            cipher.init(Cipher.DECRYPT_MODE, secretKey, IvParameterSpec(iv))
        } else {
            cipher.init(Cipher.DECRYPT_MODE, secretKey)
        }
        return cipher.doFinal(data)
    }

    private fun rc4(data: ByteArray, key: ByteArray): ByteArray {
        if (key.isEmpty()) return data
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val tmp = s[i]
            s[i] = s[j]
            s[j] = tmp
        }
        val out = ByteArray(data.size)
        var i = 0
        j = 0
        for (k in data.indices) {
            i = (i + 1) and 0xFF
            j = (j + s[i]) and 0xFF
            val tmp = s[i]
            s[i] = s[j]
            s[j] = tmp
            val t = (s[i] + s[j]) and 0xFF
            out[k] = (data[k].toInt() xor s[t]).toByte()
        }
        return out
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.replace("\\s+".toRegex(), "")
        if (clean.isEmpty() || clean.length % 2 != 0 || !clean.matches(Regex("^[0-9a-fA-F]+$"))) {
            return null
        }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun computePrintableScore(text: String): Int {
        if (text.isEmpty()) return 0
        val printable = text.count { ch ->
            ch in ' '..'~' || ch == '\n' || ch == '\r' || ch == '\t'
        }
        return ((printable.toFloat() / text.length.toFloat()) * 100f).toInt()
    }
}
