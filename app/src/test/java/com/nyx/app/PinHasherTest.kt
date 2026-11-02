package com.nyx.app

import com.nyx.app.security.PinHasher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTest {
    @Test
    fun correctPinVerifiesAndWrongPinFails() {
        val salt = PinHasher.newSalt()
        val saltB64 = PinHasher.encode(salt)
        val hashB64 = PinHasher.encode(PinHasher.hash("1234", salt))
        assertTrue(PinHasher.verify("1234", saltB64, hashB64))
        assertFalse(PinHasher.verify("1235", saltB64, hashB64))
    }

    @Test
    fun differentSaltsGiveDifferentHashes() {
        val a = PinHasher.encode(PinHasher.hash("1234", PinHasher.newSalt()))
        val b = PinHasher.encode(PinHasher.hash("1234", PinHasher.newSalt()))
        assertNotEquals(a, b)
    }
}
