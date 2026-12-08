package com.shu.qusthelper.compose

import org.junit.Assert.assertEquals
import org.junit.Test

class SeatFavoritesTest {
    @Test fun restoresOnlyKnownUniqueVenuesInSavedOrder() {
        val current = SeatFavorites.restore("四方图书馆|invalid|四方三教开放教室|四方图书馆")
        assertEquals(listOf("四方图书馆", "四方三教开放教室"), current)
        assertEquals(current.reversed(), SeatFavorites.move(current, 1, 0))
        assertEquals(current, SeatFavorites.move(current, 0, -1))
    }
}
