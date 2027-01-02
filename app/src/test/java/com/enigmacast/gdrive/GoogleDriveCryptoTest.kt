package com.enigmacast.gdrive

import com.enigmacast.domain.gdrive.CorruptSyncDataException
import com.enigmacast.domain.gdrive.GoogleDriveCrypto
import com.enigmacast.domain.gdrive.WrongSyncKeyException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveCryptoTest {

    @Test
    fun generatedKeyFormatAndRoundTrip() {
        val key = GoogleDriveCrypto.generateSyncKey()
        assertEquals(19, key.length)
        assertTrue(Regex("^[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{4}(-[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{4}){3}$").matches(key))
        assertTrue(GoogleDriveCrypto.isValidKey(key))

        val plain = "Hello EnigmaCast Google Drive Sync! ".repeat(50).toByteArray(Charsets.UTF_8)
        val enc1 = GoogleDriveCrypto.encrypt(plain, key)
        val enc2 = GoogleDriveCrypto.encrypt(plain, key)
        // Fresh salt & IV every time
        assertFalse(enc1.contentEquals(enc2))
        assertArrayEquals(plain, GoogleDriveCrypto.decrypt(enc1, key))
        // Case-insensitive and hyphen-agnostic for generated sync code
        val relaxed = key.lowercase().replace("-", " ")
        assertArrayEquals(plain, GoogleDriveCrypto.decrypt(enc1, relaxed))
    }

    @Test
    fun customPassphraseRoundTrip() {
        val plain = """{"profiles":[{"uuid":"u1","name":"Enrico"}]}""".toByteArray(Charsets.UTF_8)
        val enc = GoogleDriveCrypto.encrypt(plain, "MijnGeheimWachtwoord2027!")
        assertArrayEquals(plain, GoogleDriveCrypto.decrypt(enc, "MijnGeheimWachtwoord2027!"))
    }

    @Test(expected = WrongSyncKeyException::class)
    fun wrongKeyThrowsWrongSyncKeyException() {
        val enc = GoogleDriveCrypto.encrypt("secret data".toByteArray(), "ABCD-EFGH-JKLM-NPQR")
        GoogleDriveCrypto.decrypt(enc, "2345-6789-ABCD-EFGH")
    }

    @Test(expected = CorruptSyncDataException::class)
    fun badHeaderThrowsCorruptSyncDataException() {
        GoogleDriveCrypto.decrypt(ByteArray(64) { 0x42 }, "ABCD-EFGH-JKLM-NPQR")
    }
}
