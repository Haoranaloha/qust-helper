package com.shu.qusthelper.compose

internal object SeatFavorites {
    val venues = listOf("四方图书馆", "四方三教开放教室", "崂山图书馆", "崂山明德楼", "崂山弘毅楼") + CampusServices.sifangLibraryRooms
    fun restore(raw: String?) = raw.orEmpty().split('|').filter { it in venues }.distinct()
    fun move(values: List<String>, from: Int, to: Int): List<String> {
        if (from !in values.indices || to !in values.indices) return values
        return values.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** 座位级收藏（devId 集合），存储用逗号串 */
    fun encodeSeats(ids: Set<Int>): String = ids.sorted().joinToString(",")
    fun decodeSeats(raw: String?): Set<Int> =
        raw.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    fun toggleSeat(ids: Set<Int>, devId: Int): Set<Int> =
        if (devId in ids) ids - devId else ids + devId
}
