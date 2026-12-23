package com.example.data.backup

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupDecryptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Authenticated AES-256-GCM encryption + PBKDF2WithHmacSHA256 key derivation for local Backup archives.
 *
 * Wire format when encrypted:
 * [8 bytes magic: "AISMBAK1"] [16 bytes random salt] [12 bytes random GCM IV] [ciphertext + 16 byte GCM auth tag]
 *
 * Security properties:
 * - Any wrong passphrase or single-bit tampering fails AES-GCM authentication immediately.
 * - Unencrypted backups remain standard ZIP archives (`PK\x03\x04`) with SHA-256 manifest verification.
 */
object BackupCrypto {

    private val MAGIC_HEADER = "AISMBAK1".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_BITS = 256

    fun isEncryptedContainer(bytes: ByteArray): Boolean {
        if (bytes.size < MAGIC_HEADER.size + SALT_BYTES + IV_BYTES + 16) return false
        for (i in MAGIC_HEADER.indices) {
            if (bytes[i] != MAGIC_HEADER[i]) return false
        }
        return true
    }

    fun encrypt(plainZipBytes: ByteArray, passphrase: String): ByteArray {
        require(passphrase.length >= 6) { "Encryption passphrase must be at least 6 characters." }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).apply { random.nextBytes(this) }
        val iv = ByteArray(IV_BYTES).apply { random.nextBytes(this) }
        val secretKey = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherText = cipher.doFinal(plainZipBytes)

        val out = ByteArrayOutputStream(MAGIC_HEADER.size + SALT_BYTES + IV_BYTES + cipherText.size)
        out.write(MAGIC_HEADER)
        out.write(salt)
        out.write(iv)
        out.write(cipherText)
        return out.toByteArray()
    }

    fun decrypt(containerBytes: ByteArray, passphrase: String): ByteArray {
        if (!isEncryptedContainer(containerBytes)) {
            throw BackupDecryptionException("File is not a valid encrypted AI Studio Mobile backup container.")
        }
        if (passphrase.isEmpty()) {
            throw BackupDecryptionException("Passphrase is required to decrypt this backup file.")
        }
        val saltOffset = MAGIC_HEADER.size
        val ivOffset = saltOffset + SALT_BYTES
        val dataOffset = ivOffset + IV_BYTES

        val salt = containerBytes.copyOfRange(saltOffset, ivOffset)
        val iv = containerBytes.copyOfRange(ivOffset, dataOffset)
        val cipherText = containerBytes.copyOfRange(dataOffset, containerBytes.size)
        val secretKey = deriveKey(passphrase, salt)

        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(cipherText)
        } catch (e: AEADBadTagException) {
            throw BackupDecryptionException("Incorrect passphrase or tampered/corrupted backup file.", e)
        } catch (e: Exception) {
            throw BackupDecryptionException("Failed to decrypt backup file: ${e.message}", e)
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
