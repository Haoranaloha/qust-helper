package com.shu.qusthelper

/**
 * 「小勤助手」的意图解析：把一句口语拆成「想问什么 + 条件是什么」。
 *
 * 和 RoomQueryParser 一样坚持本地规则，不调大模型，理由三条：
 *  1. 速度：高频动作，等一次模型响应（1~3 秒）比直接点界面还慢；
 *  2. 可用性：教室/实验楼信号差，断网也要能用；
 *  3. 可核验：解析结果原样回显给用户（「我理解成：第10周 · 周四 · 5-6节」），
 *     规则错了一眼能看出来；模型错了没法解释，错一次就没人用了。
 *
 * 日期/节次/楼栋这些条件直接复用 RoomQueryParser，避免两套规则各算一遍。
 */
object AssistantParser {

    /** 用户到底想问什么 */
    enum class Kind { SCHEDULE, FREE_ROOM, GRADE, GPA, EXAM, UNKNOWN }

    data class Query(
        val kind: Kind,
        val raw: String,
        val weekday: Int? = null,          // 1..7，null = 没提
        val week: Int? = null,             // 第几教学周，null = 没提
        val sections: List<Int> = emptyList(), // 0..4 大节下标
        val building: String? = null,      // 教务楼栋代码（"1003"）；"" = 明确说全部
        val courseKey: String? = null,     // 课程名关键词（查单科成绩/考试用）
        val understood: List<String> = emptyList(),
        val matched: Boolean = false
    )

    // ── 意图词表（顺序即优先级）──────────────────────────────
    private val W_FREE_ROOM =
        listOf("空教室", "空闲教室", "空闲", "哪有空", "哪里有空", "哪个教室空", "有空", "有座", "自习室", "自习")
    private val W_GPA = listOf("绩点", "平均分", "加权", "gpa")
    private val W_GRADE = listOf("成绩", "分数", "多少分", "考了多少", "得分", "几分", "过了没", "挂科", "及格")
    private val W_EXAM = listOf("考试", "考场", "考几门", "什么时候考", "几号考", "考哪", "考试安排")
    private val W_SCHEDULE = listOf("有课", "上课", "课表", "几节课", "什么课", "哪节课", "下课", "早八", "没课", "几节")

    /** 抽课程名时要去掉的词（长词在前，避免"多少分"先被"分"切坏） */
    private val NOISE: List<String> = listOf(
        "请问", "帮我查", "帮我", "查一下", "查询", "查查", "看一下", "看看", "告诉我", "问一下",
        "这门课", "那门课", "这门", "那门", "课程", "科目",
        "这学期", "上学期", "下学期", "本学期", "期末考试", "期末", "期中考试", "期中", "总评成绩", "总评",
        "怎么样", "多少分", "多少", "得分", "分数", "成绩", "是几", "几号", "几点",
        "考了多少", "什么时候考", "考试安排", "考试", "考场",
        "有课吗", "有课", "上课",
        "我", "的", "了", "吗", "呢", "呀", "啊", "吧", "？", "?", "。", "，", ",", " ", "　"
    ).sortedByDescending { it.length }

    private fun hit(text: String, words: List<String>) =
        words.any { text.contains(it, ignoreCase = true) }

    /**
     * @param todayWeekday 今天星期几（1=周一 … 7=周日）
     * @param currentWeek  当前教学周
     */
    fun parse(raw: String, todayWeekday: Int, currentWeek: Int): Query {
        val text = raw.trim()
        if (text.isEmpty()) return Query(Kind.UNKNOWN, raw)

        // 日期/节次/楼栋复用空教室那套解析，两处口径永远一致
        val room = RoomQueryParser.parse(text, todayWeekday, currentWeek)

        val kind = when {
            hit(text, W_FREE_ROOM) -> Kind.FREE_ROOM
            hit(text, W_GPA) -> Kind.GPA
            hit(text, W_GRADE) -> Kind.GRADE
            hit(text, W_EXAM) -> Kind.EXAM
            hit(text, W_SCHEDULE) -> Kind.SCHEDULE
            else -> Kind.UNKNOWN
        }

        return Query(
            kind = kind,
            raw = raw,
            weekday = room.weekday,
            week = room.week,
            sections = room.sections,
            building = room.building,
            courseKey = courseKey(text, kind),
            understood = room.understood,
            matched = kind != Kind.UNKNOWN
        )
    }

    /**
     * 从一句话里抠出课程名关键词。
     * 「我化工原理考了多少分」→ 化工原理；「分析化学多少分」→ 分析化学（不能把"分"切掉）。
     */
    fun courseKey(text: String, kind: Kind): String? {
        if (kind != Kind.GRADE && kind != Kind.EXAM) return null
        var s = text
        for (w in NOISE) s = s.replace(w, "")
        // 学期/周次这些数字对课程名没意义
        s = s.replace(Regex("[0-9０-９]+"), "")
        s = s.replace(Regex("[aA]2$"), "")  // 化工原理A2 → 化工原理A，仍能 contains 命中
        s = s.trim()
        // 只去掉尾部那个"分"（"多少分"被拆掉后残留），不动"分析化学"里的"分"
        if (s.endsWith("分")) s = s.dropLast(1).trim()
        return s.takeIf { it.length >= 2 }
    }

    /** 给界面用的例子（用户不知道能问什么时照着点） */
    val EXAMPLES = listOf(
        "明天有课吗",
        "今晚六七节哪有空教室",
        "化工原理多少分",
        "我绩点多少",
        "什么时候考试"
    )
}
