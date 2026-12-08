package com.shu.qusthelper.compose

internal object PersonalCourseTags {
    const val PREF = "personal_course_tags"
    fun key(term: String, name: String, credits: String): String =
        listOf(term, name, credits).joinToString("") { "${it.length}:$it" }
    fun key(grade: GradeItem): String = key(grade.termKey, grade.course, grade.credit.toString())
    fun toggle(tags: Set<String>, key: String): Set<String> = if (key in tags) tags - key else tags + key
}
