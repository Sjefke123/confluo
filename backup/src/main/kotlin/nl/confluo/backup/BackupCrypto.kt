package nl.confluo.backup

import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** File layout: "CFLB1" | salt (16) | nonce (12) | AES-256-GCM(gzip(data)). Key: PBKDF2-HMAC-SHA256. */
object BackupCrypto {
    private val magic = "CFLB1".toByteArray()
    private const val ITERATIONS = 310_000

    private fun cipher(mode: Int, passphrase: CharArray, salt: ByteArray, nonce: ByteArray): Cipher {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(passphrase, salt, ITERATIONS, 256)).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(magic)
        }
    }

    fun encrypt(data: ByteArray, passphrase: CharArray): ByteArray {
        require(passphrase.size >= 8) { "Gebruik minimaal 8 tekens" }
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val zipped = java.io.ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()
        return magic + salt + nonce + cipher(Cipher.ENCRYPT_MODE, passphrase, salt, nonce).doFinal(zipped)
    }

    fun decrypt(file: ByteArray, passphrase: CharArray): ByteArray {
        require(file.size > 33 && file.copyOfRange(0, 5).contentEquals(magic)) { "Dit is geen Confluo-back-up" }
        val c = cipher(Cipher.DECRYPT_MODE, passphrase, file.copyOfRange(5, 21), file.copyOfRange(21, 33))
        val zipped = try {
            c.doFinal(file, 33, file.size - 33)
        } catch (e: javax.crypto.AEADBadTagException) {
            throw IllegalArgumentException("Verkeerd wachtwoord of beschadigd bestand", e)
        }
        return GZIPInputStream(zipped.inputStream()).use { it.readBytes() }
    }
}
