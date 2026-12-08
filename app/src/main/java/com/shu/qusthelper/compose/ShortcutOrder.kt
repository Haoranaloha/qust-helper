package com.shu.qusthelper.compose

internal object ShortcutOrder {
    val labels = linkedMapOf("scan" to "通用扫一扫", "friends" to "好友空忙", "parcel" to "正规取件入口",
        "campus" to "校园生活", "todo" to "待办 / 日程", "calendar" to "校历", "rooms" to "教室占用",
        "cet" to "四六级提醒", "graduate" to "研招目录")
    private val defaults = listOf("scan", "friends", "parcel", "campus")

    fun restore(stored: String?): List<String> = stored?.split(',')?.filter(labels::containsKey)?.distinct() ?: defaults

    fun move(current: List<String>, from: Int, to: Int): List<String> =
        if (from !in current.indices || to !in current.indices || from == to) current
        else current.toMutableList().apply { add(to, removeAt(from)) }
}
