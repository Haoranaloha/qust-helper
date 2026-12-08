package com.shu.qusthelper.compose

internal object GradeDistribution {
    val labels = listOf("低于60", "60–69", "70–79", "80–89", "90–100", "非数值／未统计")

    fun count(scores: Iterable<Double?>): List<Int> {
        val counts = IntArray(labels.size)
        for (score in scores) {
            val bucket = when {
                score == null || score !in 0.0..100.0 -> 5
                score < 60 -> 0
                score < 70 -> 1
                score < 80 -> 2
                score < 90 -> 3
                else -> 4
            }
            counts[bucket]++
        }
        return counts.toList()
    }
}
