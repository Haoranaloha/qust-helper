package com.shu.qusthelper.compose

internal object GraduateDirectory {
    const val CHSI = "https://yz.chsi.com.cn/zsml/"
    private const val QUST_27 = "https://yzs.qust.edu.cn/info/1090/1744.htm"
    data class Entry(val year: Int, val school: String, val code: String, val title: String, val plan: String, val url: String)

    fun shortlisted(year: Int, query: String, track: String): List<Entry> =
        search(year, query).filter { it.code.startsWith(track) && it.code.isNotEmpty() }

    private val entries = listOf(
        Entry(2027, "青岛科技大学", "081700", "化工学院 · 化学工程与技术",
            "拟招：全日制普通方向分组 35、34；科产教融合专项 2。", QUST_27),
        Entry(2027, "青岛科技大学", "085602", "化工学院 · 化学工程",
            "拟招：全日制普通方向分组 72、57；科产教融合专项 6；非全日制 5。", QUST_27),
        Entry(2027, "青岛科技大学", "", "完整专业目录及参考书目", "其他学院、专业与方向以目录原件为准。", QUST_27),
        Entry(2027, "中国石油大学（华东）", "", "硕士招生专业目录",
            "全日制学硕、专硕、非全日制与推免计划分别见原件。", "https://yz.upc.edu.cn/2026/0930/c25708a284311/page.htm"),
        Entry(2027, "中国石油大学（华东）", "085602", "化学化工学院 · 化学工程",
            "全日制考试拟招 72 人，不含推免。初试：政治、英语二、数学二、814 物理化学。复试：化工原理。",
            "https://yz.upc.edu.cn/_upload/article/files/46/14/67396d8341bfa144becad6f7ee24/4de6ffcc-63d5-4670-88df-a0b582c68cbd.pdf"),
        Entry(2027, "大连理工大学", "", "招生章程与专业目录",
            "官方目录入口见章程，统考拟招生人数以研招网为准。", "https://info.dlut.edu.cn/info/1163/14336.htm"),
        Entry(2026, "青岛科技大学", "", "完整专业目录及参考书目", "往年资料，拟招人数以该年目录原件为准。", "https://yzs.qust.edu.cn/info/1090/1679.htm")
    )
    val years = entries.map { it.year }.distinct().sortedDescending()

    fun search(year: Int, query: String): List<Entry> {
        val terms = query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
        return entries.filter { row -> row.year == year && terms.all { term ->
            "${row.school} ${row.code} ${row.title}".contains(term, ignoreCase = true)
        } }
    }
}
