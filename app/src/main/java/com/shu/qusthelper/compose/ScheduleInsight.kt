package com.shu.qusthelper.compose

internal data class ScheduleInsight(val periods: Int, val longClasses: Int, val gaps: List<Int>) {
    companion object {
        fun of(courses: List<Course>): ScheduleInsight {
            val valid = courses.filter { it.fromJc in 1..10 && it.toJc in it.fromJc..10 }
            val periods = valid.flatMap { (it.fromJc..it.toJc).toList() }.toSet().size
            val intervals = valid.map {
                minutes(ScheduleRepo.timeTable[it.fromJc - 1].second) to
                    minutes(ScheduleRepo.timeTable[it.toJc - 1].third)
            }.sortedBy { it.first }
            val gaps = mutableListOf<Int>()
            var end: Int? = null
            for ((start, finish) in intervals) {
                val previous = end
                if (previous != null && start - previous >= 20) gaps.add(start - previous)
                end = maxOf(previous ?: finish, finish)
            }
            return ScheduleInsight(periods, valid.count { it.multiSection }, gaps)
        }

        private fun minutes(clock: String): Int = clock.substringBefore(':').toInt() * 60 + clock.substringAfter(':').toInt()
    }
}
