package com.shu.qusthelper

/**
 * 自然语言查询空教室的意图解析（纯本地规则，不联网、不依赖模型）。
 *
 * 之所以用本地规则而不是接大模型：
 *  - 空教室查询是高频动作，等一次模型响应（1~3 秒）比点四个筛选器还慢；
 *  - 断网时必须还能用（教室里信号差是常态）；
 *  - 解析结果会回显给用户确认，规则解析错了一眼能看出来，模型错了解释不清。
 *
 * 支持的说话方式（都能解析）：
 *  - "今晚六七节哪有空教室"
 *  - "明天下午三教有空的吗"
 *  - "周三上午一二节没课"
 *  - "第10周 周四 5-6 节 二教"
 *  - "现在有空教室吗"
 */
object RoomQueryParser {

    /** 五大节对应的节次位图（与教务接口一致：1-2=3, 3-4=12, 5-6=48, 7-8=192, 9-10=768） */
    val SECTION_BITS = intArrayOf(3, 12, 48, 192, 768)

    /** 楼栋名 → 教务楼栋代码 */
    private val BUILDINGS = linkedMapOf(
        "一教" to "1001", "1教" to "1001",
        "二教" to "1002", "2教" to "1002",
        "三教" to "1003", "3教" to "1003"
    )

    data class RoomQuery(
        val week: Int?,             // 第几周，null = 没提
        val weekday: Int?,          // 1..7，null = 没提
        val sections: List<Int>,    // 0..4 大节下标，空 = 没提
        val building: String?,      // "" = 明确说“全部”，null = 没提
        val understood: List<String>, // 给用户看的回显，如 ["周三", "7-8节", "三教"]
        val matched: Boolean        // 是否至少解析出一个条件
    ) {
        fun sectionBits(): Set<Int> = sections.map { SECTION_BITS[it] }.toSet()
    }

    private val CN = mapOf(
        '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9, '十' to 10,
        '两' to 2, '零' to 0
    )

    private fun cnToInt(s: String): Int? {
        if (s.isEmpty()) return null
        if (s.all { it.isDigit() }) return s.toIntOrNull()
        // 十一、十二、二十
        if (s.contains('十')) {
            val parts = s.split('十')
            val tens = if (parts[0].isEmpty()) 1 else CN[parts[0][0]] ?: return null
            val ones = if (parts.size > 1 && parts[1].isNotEmpty()) CN[parts[1][0]] ?: return null else 0
            return tens * 10 + ones
        }
        return CN[s[0]]
    }

    private fun normalize(raw: String): String = raw
        .replace('０', '0').replace('１', '1').replace('２', '2').replace('３', '3').replace('４', '4')
        .replace('５', '5').replace('６', '6').replace('７', '7').replace('８', '8').replace('９', '9')
        .replace('周', '周').replace('～', '-').replace('到', '-').replace('至', '-')
        .replace(" ", "")

    /** 第 7 节 → 大节下标 3；第 10 节 → 4 */
    private fun jieToSection(jie: Int): Int? = when (jie) {
        in 1..2 -> 0
        in 3..4 -> 1
        in 5..6 -> 2
        in 7..8 -> 3
        in 9..10 -> 4
        else -> null
    }

    private fun sectionLabel(sections: List<Int>): String =
        sections.sorted().joinToString("、") { listOf("1-2", "3-4", "5-6", "7-8", "9-10")[it] } + "节"

    /**
     * @param todayWeekday 今天星期几（1=周一 … 7=周日）
     * @param currentWeek  当前教学周
     */
    fun parse(raw: String, todayWeekday: Int, currentWeek: Int): RoomQuery {
        val text = normalize(raw)
        val understood = ArrayList<String>()

        // ── 周次 ──
        var week: Int? = null
        Regex("第([0-9]+|[一二三四五六七八九十两]+)周").find(text)?.let { m ->
            cnToInt(m.groupValues[1])?.takeIf { it in 1..30 }?.let {
                week = it
                understood.add("第${it}周")
            }
        }
        if (week == null && Regex("本周|这周").containsMatchIn(text)) {
            week = currentWeek
            understood.add("第${currentWeek}周")
        }

        // ── 星期 ──
        var weekday: Int? = null
        // 明确“周三/星期三/礼拜三”
        Regex("(?:周|星期|礼拜)([一二三四五六日天1-7])").find(text)?.let { m ->
            val v = when (m.groupValues[1]) {
                "日", "天" -> 7
                else -> cnToInt(m.groupValues[1])
            }
            if (v != null && v in 1..7) {
                weekday = v
                understood.add("周" + listOf("一", "二", "三", "四", "五", "六", "日")[v - 1])
            }
        }
        // 相对日
        if (weekday == null) {
            val rel = when {
                text.contains("今天") || text.contains("今晚") || text.contains("今早") ||
                    text.contains("今儿") || text.contains("现在") || text.contains("中午") && !text.contains("明天") -> 0
                text.contains("明天") || text.contains("明晚") || text.contains("明早") -> 1
                text.contains("后天") -> 2
                else -> null
            }
            if (rel != null) {
                weekday = ((todayWeekday - 1 + rel) % 7) + 1
                understood.add(if (rel == 0) "今天" else if (rel == 1) "明天" else "后天")
            }
        }

        // ── 节次 ──
        var sections: List<Int> = emptyList()
        // 形如 5-6 / 1~2 / 3 到 4（先处理区间）
        Regex("([0-9]{1,2})-([0-9]{1,2})节?").find(text)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()
            val b = m.groupValues[2].toIntOrNull()
            if (a != null && b != null && a in 1..10 && b in 1..10 && a <= b) {
                sections = (a..b).mapNotNull { jieToSection(it) }.distinct().sorted()
            }
        }
        // 形如 六七节 / 一二节 / 七八节（中文数字连写）
        if (sections.isEmpty()) {
            Regex("第?([一二三四五六七八九十]{1,3})节").find(text)?.let { m ->
                val nums = m.groupValues[1].mapNotNull { CN[it] }.filter { it in 1..10 }
                if (nums.isNotEmpty()) sections = nums.mapNotNull { jieToSection(it) }.distinct().sorted()
            }
        }
        // 形如 第7节 / 7节
        if (sections.isEmpty()) {
            Regex("第?([0-9]{1,2})节").find(text)?.let { m ->
                val n = m.groupValues[1].toIntOrNull()
                if (n != null && n in 1..10) sections = listOfNotNull(jieToSection(n))
            }
        }
        // 时段词兜底
        if (sections.isEmpty()) {
            sections = when {
                Regex("上午|早上|早晨|一早").containsMatchIn(text) -> listOf(0, 1)
                Regex("中午").containsMatchIn(text) -> listOf(2)
                Regex("下午").containsMatchIn(text) -> listOf(2, 3)
                Regex("晚上|今晚|傍晚|夜里|晚课").containsMatchIn(text) -> listOf(3, 4)
                else -> emptyList()
            }
        }
        if (sections.isNotEmpty()) understood.add(sectionLabel(sections))

        // ── 楼栋 ──
        var building: String? = null
        for ((name, code) in BUILDINGS) {
            if (text.contains(name)) {
                building = code
                understood.add(name)
                break
            }
        }
        if (building == null && (text.contains("全部教室") || text.contains("哪个楼都行"))) {
            building = ""
            understood.add("全部楼栋")
        }

        return RoomQuery(
            week = week,
            weekday = weekday,
            sections = sections,
            building = building,
            understood = understood,
            matched = week != null || weekday != null || sections.isNotEmpty() || building != null
        )
    }
}
