package com.shu.qusthelper.compose

import org.json.JSONObject

/** 一条成绩（含总评与绩点） */
data class GradeItem(
    val course: String,
    val score: String,        // 总评成绩原样：86 / 优秀 / 合格 / 缺考
    val credit: Double,       // 学分
    val gpa: Double?,         // 绩点（教务给的，可能为 null）
    val termKey: String,      // "2025-12"
    val termLabel: String,    // "2025-2026-2"
    val college: String,
    val category: String,     // 课程性质：专选(必选) / 必修课 …
    val teacher: String,
    val passed: Boolean,
    val numeric: Double?      // 能转数字才有值（算加权均分用）
) {
    /** 学分绩点（教务没给就自己乘） */
    val creditGpa: Double get() = (gpa ?: 0.0) * credit
}

/** 一场考试 */
data class ExamItem(
    val course: String,
    val time: String,         // "2026-07-16(14:30-16:30)"
    val place: String,        // "1教203"
    val campus: String,       // "四方校区"
    val seat: String,         // 座位号（没排就是空）
    val teacher: String,
    val type: String          // 笔试 / 机考 …
)

data class CreditSummary(
    val totalCredit: Double,     // 成绩单上学分合计
    val passedCredit: Double,    // 已通过学分
    val courseCount: Int,
    val failedCount: Int,
    val weightedAvg: Double,     // 按学分加权平均分（只算能转数字的）
    val avgGpa: Double,          // 平均绩点 = Σ(学分×绩点)/Σ学分
    val gradedCredit: Double     // 参与绩点计算的学分
)

object AcademicParser {

    private val passWords = listOf("优秀", "良好", "中等", "及格", "合格", "通过", "PASS")
    private val failWords = listOf("不及格", "不合格", "未通过", "缺考", "作弊", "重修", "FAIL")

    fun scoreValue(s: String): Double? = s.trim().toDoubleOrNull()

    fun isPassed(score: String): Boolean {
        val s = score.trim()
        if (s.isEmpty()) return false
        scoreValue(s)?.let { return it >= 60.0 }
        if (failWords.any { s.contains(it) }) return false
        return passWords.any { s.contains(it) }
    }

    fun termLabelOf(xnm: String, xqm: String): String {
        val start = xnm.toIntOrNull() ?: return "$xnm-$xqm"
        val end = start + 1
        val sub = when (xqm) {
            "3", "1" -> "1"
            "12", "2" -> "2"
            else -> "短"
        }
        return "$start-$end-$sub"
    }

    /**
     * 教务「个人成绩」JSON → 去重后的成绩。
     * 字段：cj=总评成绩、jd=绩点、xf=学分、xfjd=学分绩点、kcxzmc=课程性质、jsxm=教师
     */
    fun parseGrades(json: String?): List<GradeItem> {
        if (json.isNullOrBlank()) return emptyList()
        val out = ArrayList<GradeItem>()
        val seen = HashSet<String>()
        try {
            val arr = JSONObject(json).optJSONArray("items") ?: return emptyList()
            for (i in 0 until arr.length()) {
                try {
                    val o = arr.getJSONObject(i)
                    val course = o.optString("kcmc", "").trim()
                    if (course.isEmpty()) continue
                    val kch = o.optString("kch", o.optString("kch_id", ""))
                    val jxb = o.optString("jxb_id", "")
                    val xnm = o.optString("xnm", "")
                    val xqm = o.optString("xqm", "")
                    val dedupeKey = "$kch|$jxb|$xnm|$xqm"
                    if (!seen.add(dedupeKey)) continue
                    // 老接口用 xmcj，新接口用 cj（总评），都兜住
                    val score = o.optString("cj", "").ifEmpty { o.optString("xmcj", "") }.trim()
                    val credit = o.optString("xf", "0").toDoubleOrNull() ?: 0.0
                    val gpa = o.optString("jd", "").trim().toDoubleOrNull()
                    out.add(
                        GradeItem(
                            course = course,
                            score = score,
                            credit = credit,
                            gpa = gpa,
                            termKey = "$xnm-$xqm",
                            termLabel = termLabelOf(xnm, xqm),
                            college = o.optString("kkbmmc", ""),
                            category = o.optString("kcxzmc", o.optString("kclbmc", "")),
                            teacher = o.optString("jsxm", ""),
                            passed = isPassed(score),
                            numeric = scoreValue(score)
                        )
                    )
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** 考试安排 JSON → 考试列表 */
    fun parseExams(json: String?): List<ExamItem> {
        if (json.isNullOrBlank()) return emptyList()
        val out = ArrayList<ExamItem>()
        try {
            val arr = JSONObject(json).optJSONArray("items") ?: return emptyList()
            for (i in 0 until arr.length()) {
                try {
                    val o = arr.getJSONObject(i)
                    val course = o.optString("kcmc", "").trim()
                    if (course.isEmpty()) continue
                    out.add(
                        ExamItem(
                            course = course,
                            time = o.optString("kssj", ""),
                            place = o.optString("cdmc", ""),
                            campus = o.optString("cdxqmc", ""),
                            seat = o.optString("zwxh", o.optString("zxbm", "")),
                            teacher = o.optString("jsxx", "").substringAfter("/", o.optString("jsxx", "")),
                            type = o.optString("ksfs", "")
                        )
                    )
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return out.distinctBy { "${it.course}|${it.time}|${it.place}" }
    }

    /**
     * 学期排序用：学年起点年份 ×10 + 学期序号（春季=2 比秋季=1 更近）。
     * 字符串直接排会出错："2025-3" > "2025-12"，春季会被排到秋季前面。
     */
    fun termSortKey(termKey: String): Int {
        val year = termKey.substringBefore('-').toIntOrNull() ?: 0
        val q = termKey.substringAfter('-', "")
        val season = if (q == "12" || q == "2") 2 else 1
        return year * 10 + season
    }

    /** 考试详情的可复制文本 */
    fun examShareText(e: ExamItem): String = buildString {
        append(e.course)
        append("\n时间：").append(e.time)
        append("\n考场：").append(e.place)
        if (e.campus.isNotEmpty()) append("（").append(e.campus).append("）")
        if (e.seat.isNotEmpty()) append("\n座位：").append(e.seat)
        if (e.type.isNotEmpty()) append("\n形式：").append(e.type)
        if (e.teacher.isNotEmpty()) append("\n教师：").append(e.teacher)
    }

    fun summary(grades: List<GradeItem>): CreditSummary {
        val passed = grades.filter { it.passed }
        val numeric = passed.filter { (it.numeric ?: -1.0) >= 0 }
        val weightSum = numeric.sumOf { it.credit }
        val weighted = if (weightSum > 0) {
            numeric.sumOf { (it.numeric ?: 0.0) * it.credit } / weightSum
        } else 0.0

        // 平均绩点：只算有绩点、学分 > 0 的课
        val gpaCourses = grades.filter { it.gpa != null && it.credit > 0 }
        val gpaCredit = gpaCourses.sumOf { it.credit }
        val gpaSum = gpaCourses.sumOf { it.creditGpa }
        val avgGpa = if (gpaCredit > 0) gpaSum / gpaCredit else 0.0

        return CreditSummary(
            totalCredit = round1(grades.sumOf { it.credit }),
            passedCredit = round1(passed.sumOf { it.credit }),
            courseCount = grades.size,
            failedCount = grades.count { !it.passed },
            weightedAvg = round1(weighted),
            avgGpa = Math.round(avgGpa * 100) / 100.0,
            gradedCredit = round1(gpaCredit)
        )
    }

    /** 某个学期的平均绩点（成绩页按学期显示用） */
    fun termGpa(grades: List<GradeItem>): Double {
        val list = grades.filter { it.gpa != null && it.credit > 0 }
        val credit = list.sumOf { it.credit }
        return if (credit > 0) Math.round(list.sumOf { it.creditGpa } / credit * 100) / 100.0 else 0.0
    }

    private fun round1(v: Double) = Math.round(v * 10) / 10.0

    /** 学期 key 列表：当前学期往前推 */
    fun termKeys(nowXnm: String, nowXqm: String, count: Int = 5): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        var year = nowXnm.toIntOrNull() ?: return out
        var autumn = nowXqm == "3" || nowXqm == "1"
        repeat(count) {
            out.add(year.toString() to if (autumn) "3" else "12")
            if (autumn) {
                year -= 1
                autumn = false
            } else {
                autumn = true
            }
        }
        return out
    }
}
