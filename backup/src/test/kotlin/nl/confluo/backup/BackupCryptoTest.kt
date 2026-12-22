package nl.confluo.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BackupCryptoTest {
    private val data = "geheime berichten".repeat(50).toByteArray()

    @Test fun roundTrip() {
        val file = BackupCrypto.encrypt(data, "correct paard".toCharArray())
        assertFalse(String(file).contains("geheime"))
        assertArrayEquals(data, BackupCrypto.decrypt(file, "correct paard".toCharArray()))
    }

    @Test(expected = IllegalArgumentException::class) fun wrongPassphraseFails() {
        BackupCrypto.decrypt(BackupCrypto.encrypt(data, "correct paard".toCharArray()), "verkeerd paard".toCharArray())
    }
}
