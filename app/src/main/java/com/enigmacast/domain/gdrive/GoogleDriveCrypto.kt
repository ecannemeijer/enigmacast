package com.enigmacast.domain.gdrive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongSyncKeyException(cause: Throwable? = null) : Exception("Wrong Google Drive sync key", cause)

class CorruptSyncDataException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * End-to-end encryption for the Google Drive sync archive:
 *   GZIP(plaintext) -> AES-256-GCM with a key derived via PBKDF2WithHmacSHA256 (100,000 iterations).
 * Wire format: "ECGD1" (5 bytes) || salt (16 bytes) || iv (12 bytes) || ciphertext+tag.
 *
 * The user's sync key (either an auto-generated 16-character Crockford Base32 code such as
 * "ABCD-EFGH-JKLM-NPQR" or a custom passphrase) never leaves the device, so Google Drive only
 * ever stores opaque ciphertext.
 */
object GoogleDriveCrypto {
    private val MAGIC = byteArrayOf('E'.code.toByte(), 'C'.code.toByte(), 'G'.code.toByte(), 'D'.code.toByte(), '1'.code.toByte())
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val PBKDF2_ITERATIONS = 100_000
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    private val random = SecureRandom()

    /** Generates a 16-character (~80-bit) Crockford-style sync code formatted as XXXX-XXXX-XXXX-XXXX. */
    fun generateSyncKey(): String {
        val chars = CharArray(16) { ALPHABET[random.nextInt(ALPHABET.length)] }
        return buildString(19) {
            for (i in chars.indices) {
                if (i > 0 && i % 4 == 0) append('-')
                append(chars[i])
            }
        }
    }

    /**
     * Normalizes a sync key or passphrase:
     * - If the trimmed input (ignoring hyphens and spaces) is 16 characters from [ALPHABET],
     *   it is treated as a generated sync code (case-insensitive, hyphen-agnostic).
     * - Otherwise the trimmed string is used verbatim as a custom passphrase.
     */
    fun normalizeKey(input: String): String {
        val trimmed = input.trim()
        val stripped = trimmed.uppercase().filter { it != '-' && it != ' ' }
        return if (stripped.length == 16 && stripped.all { it in ALPHABET }) stripped else trimmed
    }

    fun isValidKey(input: String): Boolean = normalizeKey(input).length >= 6

    fun encrypt(plaintext: ByteArray, keyOrPassphrase: String): ByteArray {
        val normalized = normalizeKey(keyOrPassphrase)
        require(normalized.length >= 6) { "Sync key must be at least 6 characters" }
        val compressed = gzip(plaintext)
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val key = deriveKey(normalized, salt)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(compressed)
        return ByteArray(MAGIC.size + SALT_BYTES + IV_BYTES + ciphertext.size).apply {
            var offset = 0
            System.arraycopy(MAGIC, 0, this, offset, MAGIC.size); offset += MAGIC.size
            System.arraycopy(salt, 0, this, offset, SALT_BYTES); offset += SALT_BYTES
            System.arraycopy(iv, 0, this, offset, IV_BYTES); offset += IV_BYTES
            System.arraycopy(ciphertext, 0, this, offset, ciphertext.size)
        }
    }

    fun decrypt(blob: ByteArray, keyOrPassphrase: String): ByteArray {
        val minLen = MAGIC.size + SALT_BYTES + IV_BYTES + 16
        if (blob.size < minLen) throw CorruptSyncDataException("Encrypted blob too short: ${blob.size}")
        for (i in MAGIC.indices) {
            if (blob[i] != MAGIC[i]) throw CorruptSyncDataException("Unexpected archive header")
        }
        val normalized = normalizeKey(keyOrPassphrase)
        if (normalized.length < 6) throw WrongSyncKeyException()
        val salt = blob.copyOfRange(MAGIC.size, MAGIC.size + SALT_BYTES)
        val iv = blob.copyOfRange(MAGIC.size + SALT_BYTES, MAGIC.size + SALT_BYTES + IV_BYTES)
        val ciphertext = blob.copyOfRange(MAGIC.size + SALT_BYTES + IV_BYTES, blob.size)
        val key = deriveKey(normalized, salt)
        val compressed = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw WrongSyncKeyException(e)
        } catch (e: Exception) {
            throw CorruptSyncDataException("Decryption failed", e)
        }
        return try {
            gunzip(compressed)
        } catch (e: Exception) {
            throw CorruptSyncDataException("Decompression failed", e)
        }
    }

    private fun deriveKey(secret: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(secret.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        return try {
            val raw = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
            SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun gunzip(data: ByteArray): ByteArray =
        GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
}
