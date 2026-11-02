package com.nyx.app

import com.nyx.app.ui.StickerCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerCatalogTest {
    @Test
    fun catalogIsLargeAndHasUniqueStableIds() {
        assertTrue("Expected at least 180 sticker entries", StickerCatalog.all.size >= 180)
        assertTrue("Expected at least 90 Unicode emoji entries", StickerCatalog.emojis.size >= 90)
        assertEquals(StickerCatalog.allSelectable.size, StickerCatalog.allSelectable.map { it.id }.toSet().size)
    }

    @Test
    fun oldStickerIdsStillDecode() {
        val sticker = StickerCatalog.decode("NYX_STICKER:happy")
        assertNotNull(sticker)
        assertEquals("😄", sticker?.emoji)
    }

    @Test
    fun stickerAndEmojiPayloadsKeepDifferentFormats() {
        val sticker = StickerCatalog.all.first()
        assertEquals("NYX_STICKER:" + sticker.id, StickerCatalog.payload(sticker))
        val emoji = StickerCatalog.emojis.first()
        assertEquals(emoji.emoji, StickerCatalog.payload(emoji))
        assertEquals(null, StickerCatalog.decode(emoji.emoji))
    }

    @Test
    fun pickerFiltersByCategoryFavoritesRecentsAndArabicSearch() {
        val favorite = StickerCatalog.all.first()
        val recentEmoji = StickerCatalog.emojis.first()
        assertEquals(listOf(favorite), StickerCatalog.visible("المفضلة", "", setOf(favorite.id)))
        assertEquals(listOf(recentEmoji), StickerCatalog.visible("الأخيرة", "", recentIds = listOf(recentEmoji.id)))
        assertTrue(StickerCatalog.visible("الكل", "قطة").isNotEmpty())
        assertTrue(StickerCatalog.visible("إيموجي", "").all { !it.isSticker })
        assertTrue(StickerCatalog.visible("رياضة وحركة", "").isNotEmpty())
    }
}
