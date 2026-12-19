package dev.mochi.rootbox.data

import dev.mochi.rootbox.core.RkpBrand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboxSortingTest {

    private fun item(
        name: String,
        sourceId: String = "evoker",
        status: KeyboxStatus = KeyboxStatus.USABLE,
        updatedAt: Long? = 1000L,
        expiresAt: Long? = null,
        brand: String? = null,
        detail: String = "RKP",
    ) = KeyboxItem(
        uid = "$sourceId:$name",
        sourceId = sourceId,
        sourceTitle = sourceId,
        name = name,
        updatedAt = updatedAt,
        expiresAt = expiresAt,
        status = status,
        statusLabel = status.name,
        green = GreenRating.THREE_GREEN,
        greenDetail = null,
        detail = detail,
        downloadUrl = if (sourceId == "evoker") "https://example/$name" else null,
        certCount = null,
        sizeBytes = null,
        sha256 = null,
        sourcePageUrl = "https://example",
        rkpBrand = brand?.let { RkpBrand(it, 0xFF607D8B, it.lowercase(), it) },
    )

    @Test
    fun favoritesArePinnedBeforeEverythingElse() {
        val a = item("a", updatedAt = 5000L)
        val b = item("b", updatedAt = 1000L)
        val favorites = setOf(b.favoriteKey)
        val sorted = listOf(a, b).sortedWith(keyboxComparator(KeySort.DEFAULT, favorites))
        assertEquals(listOf("b", "a"), sorted.map { it.name })
    }

    @Test
    fun defaultSortPutsUsableFirstThenLatestUpdated() {
        val expiredNewest = item("expired-new", status = KeyboxStatus.EXPIRED, updatedAt = 9000L)
        val usableOld = item("usable-old", updatedAt = 100L)
        val usableNew = item("usable-new", updatedAt = 500L)
        val sorted = listOf(expiredNewest, usableOld, usableNew)
            .sortedWith(keyboxComparator(KeySort.DEFAULT, emptySet()))
        assertEquals(listOf("usable-new", "usable-old", "expired-new"), sorted.map { it.name })
    }

    @Test
    fun latestExpirySortIsDescendingWithUnknownLast() {
        val noExpiry = item("zzz-none", expiresAt = null)
        val late = item("late", expiresAt = 5000L)
        val soon = item("soon", expiresAt = 1000L)
        val sorted = listOf(noExpiry, late, soon)
            .sortedWith(keyboxComparator(KeySort.LATEST_EXPIRY, emptySet()))
        assertEquals(listOf("late", "soon", "zzz-none"), sorted.map { it.name })
    }

    @Test
    fun nameSortIsCaseInsensitiveAndBrandSortGroupsByBrand() {
        val b = item("beta", brand = "Xiaomi")
        val a = item("Alpha", brand = "OnePlus")
        val c = item("gamma", brand = null)
        assertEquals(
            listOf("Alpha", "beta", "gamma"),
            listOf(b, a, c).sortedWith(keyboxComparator(KeySort.NAME, emptySet())).map { it.name },
        )
        assertEquals(
            listOf("Alpha", "beta", "gamma"),
            listOf(b, a, c).sortedWith(keyboxComparator(KeySort.BRAND, emptySet())).map { it.name },
        )
    }

    @Test
    fun favoriteKeyIsStableAcrossUidChangesAndIsRkpIsDetected() {
        val evoker = item("evokerrkey82.xml")
        val sameNameOtherIndex = evoker.copy(uid = "evoker:99:deadbeef")
        assertEquals(evoker.favoriteKey, sameNameOtherIndex.favoriteKey)
        assertTrue(evoker.isRkp)
        assertFalse(item("hw.xml", detail = "Hardware，4096B").isRkp)
    }
}
