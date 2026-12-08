package com.shu.qusthelper.compose

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

internal data class FriendAvailability private constructor(val monday: LocalDate, val busy: List<Int>) {
    fun encode() = "$PREFIX:$ZONE:$monday:${busy.joinToString(",")}"

    fun commonFree(other: FriendAvailability): List<List<Int>>? = if (monday != other.monday) null else
        busy.zip(other.busy) { mine, theirs -> (1..10).filter { (mine or theirs) and (1 shl (it - 1)) == 0 } }

    companion object {
        private const val PREFIX = "QUSTFREE1"
        val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
        private val shape = Regex("QUSTFREE1:Asia/Shanghai:(\\d{4}-\\d{2}-\\d{2}):(\\d{1,4}(,\\d{1,4}){6})")

        fun snapshot(courses: List<Course>, week: Int, monday: LocalDate): FriendAvailability {
            require(monday.dayOfWeek == DayOfWeek.MONDAY)
            val masks = MutableList(7) { 0 }
            courses.filter { week in it.weeks && it.day in 1..7 && it.fromJc in 1..10 && it.toJc in it.fromJc..10 }
                .forEach { course ->
                    for (p in course.fromJc..course.toJc) masks[course.day - 1] = masks[course.day - 1] or (1 shl (p - 1))
                }
            return FriendAvailability(monday, masks.toList())
        }

        fun decode(value: String): FriendAvailability? {
            if (value.length > 128) return null
            val match = shape.matchEntire(value.trim()) ?: return null
            val date = runCatching { LocalDate.parse(match.groupValues[1]) }.getOrNull() ?: return null
            val slots = match.groupValues[2].split(',').map(String::toInt)
            if (date.dayOfWeek != DayOfWeek.MONDAY || slots.any { it !in 0..1023 }) return null
            return FriendAvailability(date, slots)
        }
    }
}
