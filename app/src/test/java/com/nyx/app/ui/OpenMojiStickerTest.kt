package com.nyx.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenMojiStickerTest {
    @Test
    fun adds87OpenMojiGraphicStickers() {
        assertEquals(87, StickerCatalog.openMoji.size)
    }

    @Test
    fun allStickerIdsAreUniqueAndOldIdsRemainDecodable() {
        assertEquals(StickerCatalog.all.size, StickerCatalog.all.map { it.id }.distinct().size)
        assertEquals("happy", StickerCatalog.decode("NYX_STICKER:happy")?.id)
        assertEquals("cat", StickerCatalog.decode("NYX_STICKER:cat")?.id)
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
    fun newCatalogStillSupportsSearchAndEmojiCategories() {
        assertTrue(StickerCatalog.allSelectable.size >= 350)
        assertTrue(StickerCatalog.visible("الكل", "قطة").isNotEmpty())
        assertTrue(StickerCatalog.visible("إيموجي", "").all { !it.isSticker })
        assertTrue(StickerCatalog.visible("OpenMoji · حيوانات", "").isNotEmpty())
        assertEquals("openmoji_1F600", StickerCatalog.decode("NYX_STICKER:openmoji_1F600")?.id)
    }
}
