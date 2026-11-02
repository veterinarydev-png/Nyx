package com.nyx.app

import com.nyx.app.domain.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    @Test
    fun usernameRules() {
        assertTrue(Rules.isValidUsername("nyx_01"))
        assertTrue(Rules.isValidUsername("abc"))
        assertFalse(Rules.isValidUsername("ab"))
        assertFalse(Rules.isValidUsername("has space"))
        assertFalse(Rules.isValidUsername("a".repeat(21)))
        assertFalse(Rules.isValidUsername("اسم_عربي"))
    }

    @Test
    fun displayNameRules() {
        assertTrue(Rules.isValidDisplayName("Sara"))
        assertFalse(Rules.isValidDisplayName("   "))
        assertFalse(Rules.isValidDisplayName("x".repeat(51)))
    }

    @Test
    fun pinRules() {
        assertTrue(Rules.isValidPin("1234"))
        assertTrue(Rules.isValidPin("12345678"))
        assertFalse(Rules.isValidPin("123"))
        assertFalse(Rules.isValidPin("123456789"))
        assertFalse(Rules.isValidPin("12a4"))
    }

    @Test
    fun editWindowIs15Minutes() {
        val t = 1_000_000L
        assertTrue(Rules.canEdit(t, t))
        assertTrue(Rules.canEdit(t, t + Rules.EDIT_WINDOW_MS))
        assertFalse(Rules.canEdit(t, t + Rules.EDIT_WINDOW_MS + 1))
        assertFalse(Rules.canEdit(t, t - 1))
    }

    @Test
    fun deleteForEveryoneWindowIs2d12h() {
        val t = 5_000_000L
        assertEquals(216_000_000L, Rules.DELETE_FOR_ALL_WINDOW_MS)
        assertTrue(Rules.canDeleteForEveryone(t, t + Rules.DELETE_FOR_ALL_WINDOW_MS))
        assertFalse(Rules.canDeleteForEveryone(t, t + Rules.DELETE_FOR_ALL_WINDOW_MS + 1))
    }

    @Test
    fun previewIsSingleLineAndTruncated() {
        assertEquals("a b", Rules.previewOf("a\nb"))
        val long = "x".repeat(200)
        val p = Rules.previewOf(long, 80)
        assertEquals(81, p.length)
        assertTrue(p.endsWith("…"))
    }

    @Test
    fun serverUrlRules() {
        assertTrue(Rules.isValidServerUrl("https://nyx-server.me.workers.dev"))
        assertTrue(Rules.isValidServerUrl("  https://nyx-server.me.workers.dev/  "))
        assertEquals("https://x.example.com", Rules.normalizeServerUrl(" https://x.example.com/ "))
        assertFalse(Rules.isValidServerUrl("http://nyx.example.com"))
        assertFalse(Rules.isValidServerUrl("https://"))
        assertFalse(Rules.isValidServerUrl("https://a b.com"))
    }

    @Test
    fun chatDataScopesAreStableAndSeparatedByServerAndAccount() {
        val first = Rules.chatDataScope("https://nyx.example.workers.dev/", "Alice")
        val same = Rules.chatDataScope(" https://nyx.example.workers.dev ", "alice")
        val otherUser = Rules.chatDataScope("https://nyx.example.workers.dev", "bob")
        val otherServer = Rules.chatDataScope("https://other.example.workers.dev", "alice")

        assertEquals(first, same)
        assertFalse(first == otherUser)
        assertFalse(first == otherServer)
        assertTrue(first.startsWith("account_"))
        assertEquals(72, first.length)
    }

    @Test
    fun passwordRules() {
        assertTrue(Rules.isValidPassword("12345678"))
        assertFalse(Rules.isValidPassword("1234567"))
        assertFalse(Rules.isValidPassword("x".repeat(129)))
    }
}
