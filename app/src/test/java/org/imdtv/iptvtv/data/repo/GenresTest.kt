package org.imdtv.iptvtv.data.repo

import org.imdtv.iptvtv.data.db.CategoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenresTest {
    @Test fun wordsMatch() {
        assertTrue(Genre.SPORTS.matches("UK| SPORTS HD"))
        assertTrue(Genre.SPORTS.matches("NFL Game Pass"))
        assertTrue(Genre.KIDS.matches("Kids & Family"))
        assertTrue(Genre.ENTERTAINMENT.matches("24/7 Sitcoms"))
        assertTrue(Genre.NEWS.matches("DE: Nachrichten"))
        assertFalse(Genre.KIDS.matches("Kidderminster Local"))
        assertFalse(Genre.SPORTS.matches("UK| General"))
    }

    @Test fun genresGoAfterCatchUpAndSumCounts() {
        fun cat(id: Long, name: String) = RailItem(RailEntry.Provider(CategoryEntity(id = id, providerId = 1, kind = org.imdtv.iptvtv.data.model.Kind.LIVE, remoteId = "$id", name = name)), 10)
        val items = listOf(RailItem(RailEntry.Favourites, 2), RailItem(RailEntry.CatchUp, 3), cat(1, "UK Sports"), cat(2, "US Sports"), cat(3, "UK News"))
        val out = withGenres(items)
        assertEquals(listOf("fav", "catchup", "genre:SPORTS", "genre:NEWS", "c1", "c2", "c3"), out.map { it.entry.key })
        assertEquals(20, out[2].count)
        assertEquals(listOf(1L, 2L), (out[2].entry as RailEntry.Genres).categoryIds)
        assertEquals(items, withGenres(items.take(2)) + items.drop(2))
    }
}
