package com.nyx.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerCatalogTest {
    @Test
    fun adds87OpenMojiGraphicStickers() {
        assertEquals(87, StickerCatalog.openMoji.size)
    }

    @Test
    fun allStickerIdsAreUniqueAndRoundTripThroughMessages() {
        assertEquals(StickerCatalog.all.size, StickerCatalog.all.map { it.id }.distinct().size)
        StickerCatalog.all.forEach { sticker ->
            val decoded = StickerCatalog.decode(StickerCatalog.encode(sticker))
            assertNotNull(decoded)
            assertEquals(sticker.id, decoded?.id)
        }
    }

    @Test
    fun everyOpenMojiStickerHasAValidPinnedAssetCode() {
        StickerCatalog.openMoji.forEach { sticker ->
            val code = sticker.openMojiCode
            assertNotNull(code)
            assertTrue(
                "Invalid OpenMoji asset code: $code",
                code!!.matches(Regex("^[0-9A-F]{4,6}(?:-[0-9A-F]{4,6})*$")),
            )
        }
    }

    @Test
    fun oldStickerIdsRemainDecodable() {
        assertEquals("happy", StickerCatalog.decode("NYX_STICKER:happy")?.id)
        assertEquals("cat", StickerCatalog.decode("NYX_STICKER:cat")?.id)
    }
}
