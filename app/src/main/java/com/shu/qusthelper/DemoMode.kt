package com.shu.qusthelper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 演示模式：不登录、不联网，用内置示例数据把全部界面撑起来。
 * 用途：① 应用商店/大赛评审无账号体验；② 演示视频录制；③ 新用户先看效果再决定登录。
 *
 * 设计原则：
 *  - 只写 DemoMode 自己的开关（prefs: demo_mode），绝不覆盖用户真实的 kb_json / grades_json；
 *  - 读数据的地方只在“演示模式开启”时改走 DemoData，真实模式行为完全不变。
 */
object DemoMode {

    const val PREF = "demo_mode"

    fun isOn(ctx: Context): Boolean =
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).getBoolean(PREF, false)

    fun set(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit().putBoolean(PREF, on).apply()
    }

    /** 与教务 kb_json 同构，直接喂给 ScheduleRepo.parseCourses */
    fun kbJson(): String {
        val arr = JSONArray()
        fun add(name: String, room: String, teacher: String, weeks: String, day: Int, jc: String) {
            arr.put(
                JSONObject()
                    .put("kcmc", name)
                    .put("cdmc", room)
                    .put("xm", teacher)
                    .put("zcd", weeks)
                    .put("xqj", day)
                    .put("jcor", jc)
            )
        }
        // 说明：演示周次用 1-18 全周，任何一周都排满，评审随便翻都有内容
        add("化工原理", "3教201", "王海涛", "1-18周", 1, "1-2")
        add("物理化学", "2教315", "李慧敏", "1-18周", 1, "3-4")
        add("大学英语Ⅲ", "1教402", "Sarah Chen", "1-18周", 1, "5-6")
        add("化工原理实验", "化工楼B203", "王海涛", "1-18周", 2, "1-4")
        add("线性代数", "1教105", "赵建滕", "1-18周", 2, "5-6")
        add("有机化学", "2教419", "陈立群", "1-18周", 3, "1-2")
        add("过程设备设计", "3教1005", "刘建国", "1-18周", 3, "3-4")
        add("体育（篮球）", "体育馆2号场", "孙鹏", "1-18周", 3, "7-8")
        add("化学反应工程", "3教305", "周敏", "1-18周", 4, "1-2")
        add("化工热力学", "2教208", "郑伟", "1-18周", 4, "5-6")
        add("思想道德与法治", "1教301", "马晓东", "1-18周", 4, "9-10")
        add("仪器分析", "实验楼A412", "何丽", "1-18周", 5, "3-4")
        add("专业外语", "1教118", "吴桐", "1-18周", 5, "5-6")
        return JSONObject().put("kbList", arr).toString()
    }

    /** 与教务 grades_json 同构 */
    fun gradesJson(): String {
        val arr = JSONArray()
        fun add(name: String, kch: String, score: String, credit: String, gpa: String, kind: String, teacher: String, xnm: String, xqm: String) {
            arr.put(
                JSONObject()
                    .put("kcmc", name).put("kch", kch).put("jxb_id", kch)
                    .put("cj", score).put("xf", credit).put("jd", gpa)
                    .put("kcxzmc", kind).put("kkbmmc", "化工学院")
                    .put("jsxm", teacher).put("xnm", xnm).put("xqm", xqm)
            )
        }
        // 2025-2026-1
        add("高等数学A1", "B0101", "92", "5.0", "4.2", "必修课", "王海涛", "2025", "1")
        add("大学物理A1", "B0203", "87", "4.0", "3.7", "必修课", "李慧敏", "2025", "1")
        add("无机化学", "B0311", "90", "3.5", "4.0", "必修课", "陈立群", "2025", "1")
        add("大学英语Ⅰ", "B0401", "83", "3.0", "3.3", "必修课", "Sarah Chen", "2025", "1")
        add("工程制图", "B0512", "95", "3.0", "4.5", "必修课", "刘建国", "2025", "1")
        add("体育Ⅰ", "B0601", "88", "1.0", "3.8", "必修课", "孙鹏", "2025", "1")
        // 2025-2026-2
        add("高等数学A2", "B0102", "85", "5.0", "3.5", "必修课", "王海涛", "2025", "2")
        add("大学物理A2", "B0204", "79", "4.0", "2.9", "必修课", "李慧敏", "2025", "2")
        add("分析化学", "B0312", "91", "3.5", "4.1", "必修课", "何丽", "2025", "2")
        add("大学英语Ⅱ", "B0402", "86", "3.0", "3.6", "必修课", "Sarah Chen", "2025", "2")
        add("有机化学", "B0313", "88", "4.0", "3.8", "必修课", "陈立群", "2025", "2")
        add("体育Ⅱ", "B0602", "90", "1.0", "4.0", "必修课", "孙鹏", "2025", "2")
        add("Python程序设计", "B0701", "93", "2.0", "4.3", "通识选修", "吴桐", "2025", "2")
        // 2026-2027-1（当前学期，只有部分出分）
        add("化工原理", "B0801", "89", "4.0", "3.9", "必修课", "王海涛", "2026", "1")
        add("物理化学", "B0802", "84", "3.5", "3.4", "必修课", "李慧敏", "2026", "1")
        add("线性代数", "B0803", "96", "3.0", "4.6", "必修课", "赵建滕", "2026", "1")
        return JSONObject().put("items", arr).toString()
    }

    /** 与教务 exams_json 同构 */
    fun examsJson(): String {
        val arr = JSONArray()
        fun add(name: String, time: String, place: String, seat: String, teacher: String, type: String) {
            arr.put(
                JSONObject()
                    .put("kcmc", name).put("kssj", time).put("cdmc", place)
                    .put("cdxqmc", "四方校区").put("zwxh", seat)
                    .put("jsxx", teacher).put("ksfs", type)
            )
        }
        add("化工原理", "2026-11-24(09:00-11:00)", "3教201", "18", "王海涛", "笔试")
        add("物理化学", "2026-11-27(14:30-16:30)", "2教315", "07", "李慧敏", "笔试")
        add("线性代数", "2026-12-02(09:00-11:00)", "1教105", "32", "赵建滕", "笔试")
        add("仪器分析", "2026-12-08(14:00-15:30)", "实验楼A412", "05", "何丽", "机考")
        return JSONObject().put("items", arr).toString()
    }

    /**
     * 空教室演示数据：四方校区多媒体教室，按楼栋→教室号自然序。
     * @param day 1=周一 … 7=周日；section 0..4 对应 1-2 / 3-4 / 5-6 / 7-8 / 9-10 节
     */
    fun freeRooms(day: Int, section: Int): List<Triple<String, Int, String>> {
        // (教室, 座位数, 楼栋)
        val all = listOf(
            Triple("1教101", 60, "一教"), Triple("1教105", 120, "一教"), Triple("1教107", 120, "一教"),
            Triple("1教201", 90, "一教"), Triple("1教203", 90, "一教"), Triple("1教301", 60, "一教"),
            Triple("1教402", 120, "一教"), Triple("1教501", 90, "一教"),
            Triple("2教115", 60, "二教"), Triple("2教208", 90, "二教"), Triple("2教217", 60, "二教"),
            Triple("2教315", 120, "二教"), Triple("2教419", 120, "二教"), Triple("2教502", 60, "二教"),
            Triple("3教201", 90, "三教"), Triple("3教202", 90, "三教"), Triple("3教305", 60, "三教"),
            Triple("3教1005", 200, "三教"), Triple("3教1007", 200, "三教")
        )
        // 用 (day*5+section) 稳定地“占用”一部分，保证每次同样结果、不同节次不同结果
        val busy = (day * 5 + section) % 4 + 3     // 3~6 间被占
        val occupied = all.indices.filter { it % 7 == busy % 7 }.take(busy).toSet()
        return all.filterIndexed { i, _ -> i !in occupied }
    }
}
