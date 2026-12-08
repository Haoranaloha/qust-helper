package com.shu.qusthelper

import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ExamItem
import com.shu.qusthelper.compose.GradeItem
import com.shu.qusthelper.compose.ScheduleRepo
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 「小勤助手」的回答生成：把已经落在本机的课表/成绩/考试数据，变成一句人话 + 几条明细。
 *
 * 纯函数、不碰网络、不碰 Context —— 这样每条回答都能写单元测试锁住，
 * 也保证「断网可用」不是口号。
 */
object AssistantEngine {

    /** 助手给出的一个回答 */
    data class Answer(
        val title: String,          // 一句话结论
        val lines: List<String> = emptyList(), // 明细
        val echo: String? = null,   // 「我理解成：…」
        val action: String? = null, // FREE_ROOM / ACADEMIC / null（可跳转的动作）
        val actionLabel: String? = null,
        val note: String? = null    // 补充说明（数据来源/本地计算等）
    )

    private val DAY_CN = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    private fun timeOf(jc: Int): String =
        ScheduleRepo.timeTable.getOrNull(jc - 1)?.second ?: ""

    private fun fmtGpa(g: Double?): String =
        if (g == null) "—" else String.format(Locale.US, "%.2f", g)

    /**
     * @param todayWeekday 今天星期几（1=周一 … 7=周日）
     * @param currentWeek 当前教学周
     * @param termLabel 当前学期标签，如 2026-2027-1
     */
    fun answer(
        q: AssistantParser.Query,
        courses: List<Course>,
        grades: List<GradeItem>,
        exams: List<ExamItem>,
        todayWeekday: Int,
        currentWeek: Int,
        termLabel: String
    ): Answer = when (q.kind) {
        AssistantParser.Kind.SCHEDULE -> schedule(q, courses, todayWeekday, currentWeek, termLabel)
        AssistantParser.Kind.FREE_ROOM -> freeRoom(q)
        AssistantParser.Kind.GRADE -> grade(q, grades)
        AssistantParser.Kind.GPA -> gpa(grades)
        AssistantParser.Kind.EXAM -> exam(q, exams)
        AssistantParser.Kind.UNKNOWN -> Answer(
            title = "这个问题我还答不了",
            lines = listOf(
                "我能答四类问题（全部本机计算，不联网）：",
                "· 课表：「明天有课吗」「周三几节课」",
                "· 成绩：「化工原理多少分」「我绩点多少」",
                "· 考试：「什么时候考试」",
                "· 空教室：「今晚六七节哪有空教室」"
            ),
            note = "说错了可以换个说法，我会把理解到的条件回显出来"
        )
    }

    // ───────────── 课表 ─────────────

    private fun schedule(
        q: AssistantParser.Query,
        courses: List<Course>,
        todayWeekday: Int,
        currentWeek: Int,
        termLabel: String
    ): Answer {
        if (courses.isEmpty()) {
            return Answer("还没有课表数据", note = "先回主界面点右上角刷新拉一次课表")
        }
        val week = q.week ?: currentWeek
        val day = q.weekday

        if (day != null) {
            val list = courses
                .filter { it.day == day && (it.weeks.isEmpty() || week in it.weeks) }
                .sortedBy { it.fromJc }
            val dayName = DAY_CN.getOrElse(day - 1) { "周$day" }
            val echo = "我理解成：第${week}周 $dayName"
            return if (list.isEmpty()) {
                Answer("第${week}周 $dayName 没课", echo = echo, note = "可以问问「今晚哪有空教室」")
            } else {
                Answer(
                    title = "$dayName 有 ${list.size} 节课",
                    lines = list.map { c ->
                        "· ${c.fromJc}-${c.toJc}节 ${timeOf(c.fromJc)}  ${c.name}  @${c.room}  ${c.teacher}"
                    },
                    echo = echo,
                    note = "第${week}周 · $termLabel"
                )
            }
        }

        // 没提具体哪天 → 给本周概况 + 今天
        val thisWeek = courses.filter { it.weeks.isEmpty() || currentWeek in it.weeks }
        val today = thisWeek.filter { it.day == todayWeekday }.sortedBy { it.fromJc }
        if (thisWeek.isEmpty()) {
            return Answer("还没有课表数据", note = "先回主界面点右上角刷新拉一次课表")
        }
        val lines = ArrayList<String>()
        lines.add("今天（${DAY_CN.getOrElse(todayWeekday - 1) { "?" }}）${if (today.isEmpty()) "没课" else "${today.size} 节"}：")
        today.forEach { c -> lines.add("  · ${c.fromJc}-${c.toJc}节 ${c.name} @${c.room}") }
        lines.add("本周（第${currentWeek}周）共 ${thisWeek.size} 节课")
        return Answer(
            title = "今天 ${today.size} 节 · 本周 ${thisWeek.size} 节",
            lines = lines,
            echo = "我理解成：看本周课表",
            action = "SCHEDULE",
            actionLabel = "回课表",
            note = termLabel
        )
    }

    // ───────────── 空教室 ─────────────

    private fun freeRoom(q: AssistantParser.Query): Answer {
        val cond = q.understood.ifEmpty { listOf("今天", "全部节次") }
        return Answer(
            title = "空教室查询已解析好条件",
            lines = listOf(
                "我理解成：" + cond.joinToString(" · "),
                "点下面的按钮会带着这些条件打开空教室页（查询要连教务，本机算不了）"
            ),
            echo = "我理解成：" + cond.joinToString(" · "),
            action = "FREE_ROOM",
            actionLabel = "去查空教室"
        )
    }

    // ───────────── 成绩 ─────────────

    private fun grade(q: AssistantParser.Query, grades: List<GradeItem>): Answer {
        if (grades.isEmpty()) {
            return Answer("还没有成绩数据", note = "去「成绩 / 考试」页点刷新拉一次")
        }
        val key = q.courseKey
        if (key != null) {
            val hits = grades
                .filter { it.course.contains(key, ignoreCase = true) }
                .sortedByDescending { it.termKey }
            return if (hits.isEmpty()) {
                Answer(
                    title = "没找到跟「$key」有关的成绩",
                    lines = listOf("已收录 ${grades.size} 门课。可能是课程名不完整，或这门课还没出分。"),
                    echo = "我理解成：查「$key」的成绩"
                )
            } else {
                Answer(
                    title = if (hits.size == 1) "${hits[0].course}：${hits[0].score}" else "找到 ${hits.size} 条「$key」的成绩",
                    lines = hits.take(8).map { g ->
                        "· ${g.course}：${g.score} · 绩点 ${fmtGpa(g.gpa)} · ${g.credit} 学分（${g.termLabel}）"
                    },
                    echo = "我理解成：查「$key」的成绩",
                    action = "ACADEMIC",
                    actionLabel = "看完整成绩单",
                    note = "数据来自教务系统，本机解析"
                )
            }
        }
        return gpa(grades)
    }

    // ───────────── 绩点 / 成绩总览 ─────────────

    private fun gpa(grades: List<GradeItem>): Answer {
        if (grades.isEmpty()) {
            return Answer("还没有成绩数据", note = "去「成绩 / 考试」页点刷新拉一次")
        }
        val s = com.shu.qusthelper.compose.AcademicParser.summary(grades)
        val lines = ArrayList<String>()
        lines.add("· 平均绩点 ${fmtGpa(s.avgGpa)}（按 ${s.gradedCredit} 学分加权）")
        lines.add("· 加权均分 ${fmtGpa(s.weightedAvg)}")
        lines.add("· 已通过 ${s.courseCount - s.failedCount}/${s.courseCount} 门 · ${s.passedCredit} 学分")
        if (s.failedCount > 0) lines.add("· 不及格 ${s.failedCount} 门，建议优先安排重修")
        // 最近两个学期
        val byTerm = grades.groupBy { it.termKey }.toList().sortedByDescending { it.first }
        if (byTerm.size >= 2) {
            val cur = byTerm[0]
            val prev = byTerm[1]
            val cg = cur.second.mapNotNull { it.gpa }.let { if (it.isEmpty()) null else it.average() }
            val pg = prev.second.mapNotNull { it.gpa }.let { if (it.isEmpty()) null else it.average() }
            if (cg != null && pg != null) {
                val d = cg - pg
                lines.add("· 最近学期 ${fmtGpa(cg)}，比上学期${if (d >= 0.3) "高 ${fmtGpa(d)}" else if (d <= -0.3) "低 ${fmtGpa(-d)}" else "基本持平"}")
            }
        }
        return Answer(
            title = "平均绩点 ${fmtGpa(s.avgGpa)}",
            lines = lines,
            echo = "我理解成：看绩点 / 成绩总览",
            action = "ACADEMIC",
            actionLabel = "看学情分析",
            note = "本地计算 · 不含预测"
        )
    }

    // ───────────── 考试 ─────────────

    private fun exam(q: AssistantParser.Query, exams: List<ExamItem>): Answer {
        if (exams.isEmpty()) {
            return Answer("还没有考试安排", note = "去「成绩 / 考试」页点刷新，或学校还没排考")
        }
        val key = q.courseKey
        val list = exams
            .filter { key == null || it.course.contains(key, ignoreCase = true) }
            .sortedBy { it.time }
        if (list.isEmpty()) {
            return Answer("没找到跟「${key}」有关的考试", lines = listOf("已收录 ${exams.size} 场考试安排"))
        }
        val today = Calendar.getInstance()
        today.set(Calendar.HOUR_OF_DAY, 0); today.set(Calendar.MINUTE, 0)
        today.set(Calendar.SECOND, 0); today.set(Calendar.MILLISECOND, 0)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        // 未来的考试优先；全是过去的那几场就明说，不要让人以为这就是全部安排
        val todayMs = today.timeInMillis
        fun daysOf(e: ExamItem): Int? = runCatching {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(e.time.take(10))
            if (d == null) null else ((d.time - todayMs) / 86_400_000L).toInt()
        }.getOrNull()

        val upcoming = list.filter { (daysOf(it) ?: -1) >= 0 }
        val past = list.filter { (daysOf(it) ?: -1) < 0 }
        val shown = if (upcoming.isNotEmpty()) upcoming else past.takeLast(5)

        val lines = shown.map { e ->
            val days = daysOf(e)
            val whenText = when {
                days == null -> ""
                days > 0 -> "（还有 $days 天）"
                days == 0 -> "（今天）"
                else -> "（已过）"
            }
            "· ${e.course}：${e.time}$whenText ${e.place}${if (e.seat.isNotBlank()) " 座位 ${e.seat}" else ""}"
        }
        return Answer(
            title = when {
                key != null -> "「$key」的考试安排"
                upcoming.isNotEmpty() -> "接下来 ${upcoming.size} 场考试"
                else -> "暂无未来的考试安排"
            },
            lines = lines,
            echo = if (key == null) "我理解成：查考试安排" else "我理解成：查「$key」的考试",
            action = "ACADEMIC",
            actionLabel = "看考试页",
            note = if (upcoming.isEmpty() && past.isNotEmpty())
                "学校还没排下一轮考试，上面是已考完的 ${past.size} 场里的最近几条"
            else fmt.format(today.time).let { "按今天 $it 计算" }
        )
    }
}
