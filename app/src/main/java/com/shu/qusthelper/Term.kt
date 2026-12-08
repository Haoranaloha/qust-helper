package com.shu.qusthelper

import java.util.Calendar

/**
 * 当前学期。
 * xnm = 学年起点年份（如 "2026" 表示 2026-2027 学年），xqm = "3" 秋季 / "12" 春季。
 * 教务接口的 xnm/xqm 就是这两个值。
 */
data class Term(val xnm: String, val xqm: String) {

    companion object {
        /** 8 月及以后算秋季学期；1 月仍算上一年秋季；2-7 月算春季 */
        fun current(): Term {
            val cal = Calendar.getInstance()
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            return when {
                month >= 8 -> Term(year.toString(), "3")
                month == 1 -> Term((year - 1).toString(), "3")
                else -> Term((year - 1).toString(), "12")
            }
        }

        fun of(xnm: String, xqm: String): Term = Term(xnm, xqm)
    }
}
