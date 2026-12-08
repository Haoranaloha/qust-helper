package com.shu.qusthelper.compose

import java.math.BigDecimal
import java.math.RoundingMode

internal data class TermScheduleInsight(val periods: Int, val classDays: Int, val earlyDays: Int, val eveningDays: Int) {
    fun estimate(value: String): BigDecimal? {
        if (periods == 0 || !Regex("[0-9]{1,8}(\\.[0-9]{1,2})?").matches(value.trim())) return null
        return value.trim().toBigDecimal().divide(periods.toBigDecimal(), 2, RoundingMode.HALF_UP)
    }

    companion object {
        fun of(courses: List<Course>): TermScheduleInsight {
            val slots = mutableMapOf<Pair<Int, Int>, MutableSet<Int>>()
            for (c in courses) {
                if (c.day !in 1..7 || c.fromJc !in 1..10 || c.toJc !in c.fromJc..10) continue
                for (w in c.weeks.filter { it in 1..18 }) slots.getOrPut(w to c.day) { mutableSetOf() }.addAll(c.fromJc..c.toJc)
            }
            return TermScheduleInsight(slots.values.sumOf { it.size }, slots.size,
                slots.values.count { 1 in it }, slots.values.count { 9 in it || 10 in it })
        }
    }
}
