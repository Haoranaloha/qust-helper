package com.shu.qusthelper.compose

internal object GradeCategoryMix {
    fun count(labels: List<String>): List<Pair<String, Int>> = labels.groupingBy {
        it.trim().takeUnless { value -> value.isEmpty() || value == "null" } ?: "未标注课程性质"
    }.eachCount().toList().sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
}
