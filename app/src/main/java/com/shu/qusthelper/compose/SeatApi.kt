package com.shu.qusthelper.compose

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一段预约/开放时间（HH:mm；服务器偶带日期前缀，进来到处都归一化成 HH:mm） */
data class SeatSeg(val start: String, val end: String, val resvStatus: Int = 0)

/** 座位在「今天」的整体状态，直接对应学校前端的绿/黄/黄绿/灰四色 */
enum class SeatState(val label: String) {
    FREE("空闲"), TAKEN("已预约"), PARTIAL("部分占用"), SOLD_OUT("已约满"), CLOSED("不可约")
}

/** 一个可预约的座位点（坐标是学校系统给的原值，用来画座位图） */
data class SeatDot(
    val sn: String,          // 座位号，如 SFGK-001
    val devId: Int,
    val x: Float,
    val y: Float,
    val state: SeatState,
    val roomName: String,
    val openTimes: List<SeatSeg> = emptyList(),
    val resvInfo: List<SeatSeg> = emptyList(),
    val openEnd: String = ""
) {
    val busy: Boolean get() = state != SeatState.FREE
}

/** 座位详情里一个开放时段的占用情况 */
enum class SegKind(val label: String) { FREE("空闲"), RESERVED("已被预约"), PARTIAL("部分占用"), PAST("已过") }

data class SegView(val seg: SeatSeg, val kind: SegKind)

/** 一条我的预约记录 */
data class OwnResv(
    val targetName: String,
    val begin: Long,
    val end: Long,
    val status: Int,
    val uuid: String
)

/** 座位系统里的一间阅览室/教室 */
data class SeatRoomRef(
    val roomId: Int,
    val name: String,
    val remain: Int,
    val total: Int,
    val path: String
)

/**
 * 学校座位系统（zyyy.qust.edu.cn 的 ic-web）返回值的解析。
 *
 * 状态判定照搬学校前端 JS（chunk-04df921b / 332048ed 里 seatRoom 页的
 * handleItemCurrentClass / getCurentTimeStatus）：
 * - 灰：无 resvRule/openTimes、onlyView、或今天已过 openEnd；
 * - 绿：resvInfo 为空（空闲）；
 * - 黄绿：resvInfo 里有 2048 位（部分时段占用）；
 * - 黄：其余（已预约）。
 * resvStatus 位：4=已签到，64=已预约，128=违约/取消，2048=部分占用。
 */
object SeatApi {
    const val LIBRARY_SEAT_KIND = 8
    const val BIT_SIGNED = 4
    const val BIT_BOOKED = 64
    const val BIT_PARTIAL = 2048

    fun parseMenu(json: String?): List<SeatRoomRef> {
        val out = ArrayList<SeatRoomRef>()
        try {
            val data = JSONObject(json.orEmpty()).optJSONArray("data") ?: return emptyList()
            for (i in 0 until data.length()) {
                val campus = data.optJSONObject(i) ?: continue
                val campusName = campus.optString("name")
                val libs = campus.optJSONArray("children") ?: continue
                for (j in 0 until libs.length()) {
                    val lib = libs.optJSONObject(j) ?: continue
                    val libName = lib.optString("name")
                    val rooms = lib.optJSONArray("children") ?: continue
                    for (k in 0 until rooms.length()) {
                        val r = rooms.optJSONObject(k) ?: continue
                        if (r.optInt("property", 0) == 1 && !isSifangLibrary(campusName, libName)) continue
                        val id = r.optInt("id", -1)
                        if (id <= 0) continue
                        out.add(
                            SeatRoomRef(
                                roomId = id,
                                name = r.optString("name").trim(),
                                remain = r.optInt("remainCount", 0),
                                total = r.optInt("totalCount", 0),
                                path = listOf(campusName, libName).filter { it.isNotBlank() }.joinToString(" · ")
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun isSifangLibrary(campus: String, building: String): Boolean =
        campus.trim() in setOf("四方", "四方校区") && building.trim() in setOf("图书馆", "四方图书馆", "四方校区图书馆")

    fun parseSifangLibrary(json: String?): List<SeatRoomRef> = parseMenu(json).filter {
        val path = it.path.split(" · ", limit = 2)
        isSifangLibrary(path.firstOrNull().orEmpty(), path.getOrNull(1).orEmpty())
    }.distinctBy { it.roomId }

    fun today(now: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date(now))

    /** 相对当前页面取数据：页面本身在 /https/<hash>/ 下，用相对路径带上学校会话 */
    fun reservePath(roomIds: Int, date: String, sysKind: Int = LIBRARY_SEAT_KIND): String =
        "ic-web/reserve?roomIds=$roomIds&resvDates=$date&sysKind=$sysKind"

    const val MENU_PATH = "ic-web/seatMenu"

    /** OkHttp 直连用的相对路径（JwxtClient.seatGet/seatPost 会拼 wvpn 隧道前缀） */
    fun userInfoPath() = "ic-web/auth/userInfo"

    fun reservePostPath() = "ic-web/reserve"

    fun ownReservationsPath(now: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = now
        cal.add(java.util.Calendar.DAY_OF_MONTH, -30)
        val begin = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(cal.time)
        cal.timeInMillis = now
        cal.add(java.util.Calendar.DAY_OF_MONTH, 14)
        val end = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(cal.time)
        return "ic-web/reserve/resvInfo?beginDate=$begin&endDate=$end&needStatus=16383&unneedStatus=0"
    }

    fun deleteReservePath(uuid: String): String =
        "ic-web/reserve/delete?uuid=" + java.net.URLEncoder.encode(uuid, "UTF-8")

    /** 座位系统的绝对地址前缀（取自 SIFANG 座位页，去掉 #/ 之后的部分） */
    fun baseUrl(seatPageUrl: String = CampusServices.SIFANG_PERIODICALS): String {
        val cut = seatPageUrl.substringBefore('#').substringBefore('?').removeSuffix("mobile.html")
        return if (cut.endsWith("/")) cut else "$cut/"
    }

    fun menuUrl(seatPageUrl: String = CampusServices.SIFANG_PERIODICALS): String =
        baseUrl(seatPageUrl) + MENU_PATH

    fun reserveUrl(
        roomIds: Int,
        date: String,
        sysKind: Int = LIBRARY_SEAT_KIND,
        seatPageUrl: String = CampusServices.SIFANG_PERIODICALS
    ): String = baseUrl(seatPageUrl) + reservePath(roomIds, date, sysKind)

    fun parseSeats(json: String?, now: Long = System.currentTimeMillis()): List<SeatDot> {
        val out = ArrayList<SeatDot>()
        try {
            val arr: JSONArray = JSONObject(json.orEmpty()).optJSONArray("data") ?: return emptyList()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val sn = sequenceOf("devName", "devSn").mapNotNull { key ->
                    o.opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                }.firstOrNull().orEmpty()
                if (sn.isBlank()) continue
                val coord = o.optString("coordinate")
                val parts = coord.split(",")
                val x = parts.getOrNull(0)?.trim()?.toFloatOrNull() ?: Float.NaN
                val y = parts.getOrNull(1)?.trim()?.toFloatOrNull() ?: Float.NaN
                val openTimes = parseSegs(o.optJSONArray("openTimes"), "openStartTime", "openEndTime")
                val resvInfo = parseSegs(o.optJSONArray("resvInfo"), "startTime", "endTime")
                val hasOpen = o.has("openTimes") && !o.isNull("openTimes")
                val hasRule = o.has("resvRule") && !o.isNull("resvRule")
                out.add(
                    SeatDot(
                        sn = sn,
                        devId = o.optInt("devId"),
                        x = x, y = y,
                        state = stateOf(
                            openTimes = openTimes,
                            resvInfo = resvInfo,
                            hasOpenField = hasOpen,
                            hasRule = hasRule,
                            onlyView = o.optBoolean("onlyView", false),
                            openEnd = o.optString("openEnd").trim(),
                            devStatus = o.optInt("devStatus", 0),
                            now = now
                        ),
                        roomName = o.optString("roomName").trim(),
                        openTimes = openTimes,
                        resvInfo = resvInfo,
                        openEnd = o.optString("openEnd").trim()
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** 把 [{openStartTime,openEndTime}] 或 [{startTime,endTime,resvStatus}] 解析成 HH:mm 段 */
    private fun parseSegs(arr: JSONArray?, startKey: String, endKey: String): List<SeatSeg> {
        if (arr == null) return emptyList()
        val out = ArrayList<SeatSeg>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val s = hhmm(o.optString(startKey))
            val e = hhmm(o.optString(endKey))
            if (s.isBlank() || e.isBlank()) continue
            out.add(SeatSeg(s, e, o.optInt("resvStatus", 0)))
        }
        return out
    }

    /** 分钟数 → HH:mm（跨天也安全） */
    fun hhmmOf(min: Int): String = String.format(Locale.CHINA, "%02d:%02d", (min / 60) % 24, min % 60)

    /** 北京时间墙钟 HH:mm（不依赖系统时区，测试也确定） */
    fun wallClockHm(now: Long): String {
        val mins = ((now / 60000 + 8 * 60) % 1440).toInt()
        return String.format(Locale.CHINA, "%02d:%02d", mins / 60, mins % 60)
    }

    /** 学校字段里时间带日期前缀（"2026-12-07 08:00:00"），取第一个 HH:mm */
    fun hhmm(raw: String): String = Regex("""\d{2}:\d{2}""").find(raw.trim())?.value.orEmpty()

    /** 学校前端 handleItemCurrentClass 的简化版：给「今天」的整体状态 */
    fun stateOf(
        openTimes: List<SeatSeg>,
        resvInfo: List<SeatSeg>,
        hasOpenField: Boolean,
        hasRule: Boolean,
        onlyView: Boolean,
        openEnd: String,
        devStatus: Int,
        now: Long
    ): SeatState {
        if (onlyView || !hasOpenField || !hasRule) return SeatState.CLOSED
        if (openEnd.isNotBlank() && wallClockHm(now) >= openEnd) return SeatState.CLOSED
        if (resvInfo.isEmpty()) return if (devStatus >= 2) SeatState.TAKEN else SeatState.FREE
        val totalMin = openTimes.sumOf { toMin(it.end) - toMin(it.start) }
        val partial = resvInfo.any { (it.resvStatus and BIT_PARTIAL) > 0 } ||
            (totalMin > 0 && bookedMinutes(resvInfo, openTimes) < totalMin)
        if (!partial) return SeatState.TAKEN
        // 部分占用还分两种：未来还有空闲段 → 部分占用；空闲都在过去 → 今天已约满
        val nowHm = wallClockHm(now)
        val futureFree = freePieces(openTimes, resvInfo).any { it.end > nowHm }
        return if (futureFree) SeatState.PARTIAL else SeatState.SOLD_OUT
    }

    /** 空闲小段：开放时段按预约边界切开后，未被 64 位预约覆盖的部分 */
    fun freePieces(openTimes: List<SeatSeg>, resvInfo: List<SeatSeg>): List<SeatSeg> {
        val out = ArrayList<SeatSeg>()
        val booked = resvInfo
        for (seg in openTimes) {
            if (booked.isEmpty()) { out.add(seg); continue }
            val cuts = sortedSetOf(seg.start, seg.end)
            for (r in booked) {
                val a = if (r.start > seg.start) r.start else seg.start
                val b = if (r.end < seg.end) r.end else seg.end
                if (a < b) { cuts.add(a); cuts.add(b) }
            }
            val points = cuts.toList()
            for (i in 0 until points.size - 1) {
                val a = points[i]; val b = points[i + 1]
                if (booked.none { it.start <= a && it.end >= b }) out.add(SeatSeg(a, b))
            }
        }
        return out
    }

    /** 某个时间桶（如 上午 08:00-12:00）该座位是否有 ≥30 分钟空闲 */
    fun bucketFree(dot: SeatDot, bucketStart: String, bucketEnd: String, now: Long = System.currentTimeMillis()): Boolean {
        val nowHm = wallClockHm(now)
        if (bucketEnd <= nowHm) return false
        return freePieces(dot.openTimes, dot.resvInfo).any { piece ->
            val a = if (piece.start > bucketStart) piece.start else bucketStart
            val b = if (piece.end < bucketEnd) piece.end else bucketEnd
            val a2 = if (a > nowHm) a else nowHm
            b > a2 && toMin(b) - toMin(a2) >= 30
        }
    }

    fun toMin(hhmm: String): Int =
        hhmm.take(2).toIntOrNull()?.times(60)?.plus(hhmm.takeLast(2).toIntOrNull() ?: 0) ?: 0

    /** 所有预约段与开放段取交集后的并集分钟数（状态位不筛，学校前端就这么算） */
    private fun bookedMinutes(resv: List<SeatSeg>, open: List<SeatSeg>): Int {
        val lo = open.minOfOrNull { it.start } ?: return 0
        val hi = open.maxOfOrNull { it.end } ?: return 0
        val iv = resv.map { maxOf(it.start, lo) to minOf(it.end, hi) }
            .filter { (a, b) -> a < b }
            .sortedBy { it.first }
        if (iv.isEmpty()) return 0
        var total = 0
        var curStart = iv[0].first
        var curEnd = iv[0].second
        for ((a, b) in iv.drop(1)) {
            if (a <= curEnd) curEnd = maxOf(curEnd, b)
            else {
                total += toMin(curEnd) - toMin(curStart)
                curStart = a; curEnd = b
            }
        }
        return total + toMin(curEnd) - toMin(curStart)
    }

    /** 自定义起止用的拨轮档位：开放时段按 5 分钟展开（学校最小预约 30 分钟，5 分钟一档拨着顺手） */
    fun slots(dot: SeatDot, stepMinutes: Int = 5): List<String> {
        if (dot.openTimes.isEmpty()) return emptyList()
        val start = toMin(dot.openTimes.minOf { it.start })
        val end = toMin(dot.openTimes.maxOf { it.end })
        if (end <= start) return emptyList()
        val step = if (stepMinutes > 0) stepMinutes else 30
        return (start until end step step).map { m ->
            String.format(Locale.CHINA, "%02d:%02d", m / 60, m % 60)
        }
    }

    /** 选中座位后的时段明细：把开放时段按预约边界切成小段，直接回答哪段被约、哪段空闲 */
    fun segmentsFor(dot: SeatDot, now: Long = System.currentTimeMillis()): List<SegView> {
        val out = ArrayList<SegView>()
        val nowHm = wallClockHm(now)
        // 学校前端 getSelectedSegTimes 把 resvInfo 全部当占用（不分状态位），
        // 预约记录状态是 2/4/64/1024…，只认 64 会把明天的 2/4 位记录当成空闲
        val booked = dot.resvInfo
        for (seg in dot.openTimes) {
            val cuts = sortedSetOf(seg.start, seg.end)
            for (r in booked) {
                val a = if (r.start > seg.start) r.start else seg.start
                val b = if (r.end < seg.end) r.end else seg.end
                if (a < b) { cuts.add(a); cuts.add(b) }
            }
            val points = cuts.toList()
            for (i in 0 until points.size - 1) {
                val a = points[i]; val b = points[i + 1]
                val kind = when {
                    b <= nowHm -> SegKind.PAST
                    booked.any { it.start <= a && it.end >= b } -> SegKind.RESERVED
                    else -> SegKind.FREE
                }
                out.add(SegView(SeatSeg(a, b), kind))
            }
        }
        return out
    }

    /** 登录用户信息（含 accNo，预约时必填） */
    fun userInfoUrl(seatPageUrl: String = CampusServices.SIFANG_PERIODICALS): String =
        baseUrl(seatPageUrl) + "ic-web/auth/userInfo"

    fun parseAccNo(json: String?): String? {
        return try {
            val data = JSONObject(json.orEmpty()).optJSONObject("data") ?: return null
            for (k in listOf("accNo", "logonName", "userNo", "account", "code")) {
                val v = data.optString(k)
                if (v.isNotBlank()) return v
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    /** 学号（logonName，如 2401010632）——统一登录态时用来给 jwxt_session_owner 配对 */
    fun parseLogonName(json: String?): String? {
        return try {
            val data = JSONObject(json.orEmpty()).optJSONObject("data") ?: return null
            data.optString("logonName").ifBlank { null } ?: data.optString("pid").ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    /** "yyyy-MM-dd HH:mm:00"，学校要这个格式 */
    fun stamp(day: String, hhmm: String): String = "$day ${hhmm.trim()}:00"

    /** 预约起止的毫秒时间戳（固定北京时间，提醒闹钟用） */
    fun stampMillis(day: String, hhmm: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd HH:mm:00", Locale.CHINA).apply {
            timeZone = java.util.TimeZone.getTimeZone("GMT+08:00")
        }.parse("$day ${hhmm.trim()}:00")?.time ?: 0L
    } catch (_: Exception) {
        0L
    }

    /** 预约请求体。字段来自学校前端 JS 里 POST ic-web/reserve 的原始参数 */
    fun reserveBody(
        accNo: String,
        devId: Int,
        begin: String,
        end: String,
        sysKind: Int = LIBRARY_SEAT_KIND,
        title: String = "自习",
        resvProperty: Int = 0,
        memo: String = ""
    ): String = JSONObject().apply {
        put("sysKind", sysKind)
        put("appAccNo", accNo)
        put("memberKind", 1)
        put("resvMember", JSONArray().put(accNo))
        put("resvBeginTime", begin)
        put("resvEndTime", end)
        put("testName", title)
        put("captcha", "")
        put("resvProperty", resvProperty)
        put("resvDev", JSONArray().put(devId))
        put("memo", memo)
    }.toString()

    /** 官方前端的提交方式：POST + 查询参数（axios params），数组用 resvDev[]=x。返回已 URL 编码的查询片段 */
    fun reserveForm(
        accNo: String,
        devId: Int,
        begin: String,
        end: String,
        sysKind: Int = LIBRARY_SEAT_KIND,
        title: String = "自习"
    ): String {
        fun enc(v: String): String = java.net.URLEncoder.encode(v, "UTF-8")
        return listOf(
            "sysKind" to sysKind.toString(),
            "appAccNo" to accNo,
            "memberKind" to "1",
            "resvDev[]" to devId.toString(),
            "resvMember[]" to accNo,
            "resvBeginTime" to begin,
            "resvEndTime" to end,
            "testName" to title,
            "captcha" to "",
            "resvProperty" to "0",
            "memo" to ""
        ).joinToString("&") { "${it.first}=${enc(it.second)}" }
    }

    /** 预约结果的 code / message（0 = 成功） */
    fun parseResult(json: String?): Pair<Int, String> {
        return try {
            val o = JSONObject(json.orEmpty())
            o.optInt("code", -1) to o.optString("message")
        } catch (_: Exception) {
            -1 to (json.orEmpty().take(120).ifBlank { "没有返回内容" })
        }
    }

    /** 自定义默认起止：开始=现在之后最近一个 5 分钟档，结束=开始+1 小时（不超过末档） */
    fun defaultRange(dot: SeatDot, now: Long = System.currentTimeMillis()): Pair<String, String> {
        val sl = slots(dot)
        if (sl.size < 2) return "" to ""
        val nowHm = wallClockHm(now + 60_000)
        val start = sl.firstOrNull { it > nowHm } ?: return "" to ""
        val end = hhmmOf(minOf(toMin(start) + 60, toMin(sl.last())))
        return if (end > start) start to end else "" to ""
    }

    /** 提交前把已开始的时段切到未来：start 抬到 now+5 分钟，整段过去的丢弃 */
    fun clampToFuture(segs: List<SeatSeg>, now: Long = System.currentTimeMillis()): List<SeatSeg> {
        val nowMin = toMin(wallClockHm(now))
        return segs.mapNotNull { seg ->
            var a = seg.start
            if (toMin(a) <= nowMin) a = hhmmOf(nowMin + 5)
            if (a < seg.end) SeatSeg(a, seg.end) else null
        }
    }

    /** 我的预约记录（GET ic-web/reserve/resvInfo —— 注意不是 /reserve，那是座位可用性列表；
     * /reserve/resvInfo 才是「我的预约」接口，a109 模块的 o 导出，needStatus=8454 未生效+已生效+审核中+待同意，
     * unneedStatus=128 去掉已完成，beginDate/endDate 用 yyyy-MM-dd）。 */
    fun ownReservationsUrl(now: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = now
        cal.add(java.util.Calendar.DAY_OF_MONTH, -30)
        val begin = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(cal.time)
        cal.timeInMillis = now
        cal.add(java.util.Calendar.DAY_OF_MONTH, 14)
        val end = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(cal.time)
        return baseUrl() + "ic-web/reserve/resvInfo?beginDate=$begin&endDate=$end&needStatus=16383&unneedStatus=0"
    }

    /** 取消预约：POST ic-web/reserve/delete，uuid 同时放查询串和 JSON body（学校前端两种用法都有） */
    fun deleteReserveUrl(uuid: String): String =
        baseUrl() + "ic-web/reserve/delete?uuid=" + java.net.URLEncoder.encode(uuid, "UTF-8")

    fun parseOwnReservations(json: String?): List<OwnResv> {
        val out = ArrayList<OwnResv>()
        try {
            val arr = JSONObject(json.orEmpty()).optJSONArray("data") ?: return emptyList()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val devs = o.optJSONArray("resvDevInfoList")
                val devName = devs?.optJSONObject(0)?.optString("devName").orEmpty()
                val roomName = devs?.optJSONObject(0)?.optString("roomName")?.trim().orEmpty()
                val target = if (devName.isNotBlank())
                    listOf(roomName, devName).filter { it.isNotBlank() }.joinToString(" · ")
                else o.optString("testName").ifBlank { "预约" }
                out.add(
                    OwnResv(
                        targetName = target,
                        begin = o.optLong("resvBeginTime", 0L),
                        end = o.optLong("resvEndTime", 0L),
                        status = o.optInt("resvStatus", 0),
                        uuid = o.optString("uuid")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** 状态位 → 文字（照学校前端 common_reserveStatus_*：2未生效 4已生效 16违约 128已完成 256审核中 512审核失败 1024审核通过 2048暂离 8192待同意） */
    fun ownStatusText(status: Int): String = when {
        (status and 16) > 0 -> "违约"
        (status and 128) > 0 -> "已完成"
        (status and 256) > 0 -> "审核中"
        (status and 512) > 0 -> "审核失败"
        (status and 1024) > 0 -> "审核通过"
        (status and 2048) > 0 -> "暂离"
        (status and 4) > 0 -> "已生效"
        (status and 2) > 0 -> "未生效"
        (status and 8192) > 0 -> "待同意"
        else -> "状态 $status"
    }

    /** 学校只给未生效(2)的记录出取消按钮 */
    fun canCancel(status: Int): Boolean = (status and 2) > 0

    /** 毫秒时间戳 → "12-08 19:00-20:00"（固定北京时间，模拟器是 UTC 时区也不跑偏） */
    fun ownTimeText(begin: Long, end: Long): String {
        if (begin <= 0L) return ""
        val md = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
        md.timeZone = java.util.TimeZone.getTimeZone("GMT+08:00")
        val hm = SimpleDateFormat("HH:mm", Locale.CHINA)
        hm.timeZone = java.util.TimeZone.getTimeZone("GMT+08:00")
        return "${md.format(Date(begin))}-${hm.format(Date(end))}"
    }

    /** 可约日期：earliestResvTime 分钟（学校座位规则 1440=1 天）→ 今天 + 未来 N 天，返回 (yyyyMMdd, 标签) */
    fun allowedDates(earliestResvMinutes: Int = 1440, now: Long = System.currentTimeMillis()): List<Pair<String, String>> {
        val days = (earliestResvMinutes / 1440).coerceAtLeast(1)
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.CHINA)
        val labelFmt = SimpleDateFormat("MM/dd", Locale.CHINA)
        val cal = java.util.Calendar.getInstance()
        val out = ArrayList<Pair<String, String>>()
        for (off in 0..days) {
            cal.timeInMillis = now + off * 24L * 3600_000
            val d = fmt.format(cal.time)
            val wd = "日一二三四五六"[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
            val label = when (off) {
                0 -> "今天(周$wd)"
                1 -> "明天(周$wd)"
                else -> "${labelFmt.format(cal.time)}(周$wd)"
            }
            out.add(d to label)
        }
        return out
    }

    /** yyyyMMdd → yyyy-MM-dd */
    fun dashDate(ymd: String): String =
        if (ymd.length == 8) "${ymd.take(4)}-${ymd.substring(4, 6)}-${ymd.takeLast(2)}" else ymd

    /** 这个座位在 [begin,end) 是否整段空闲；now<=0 表示不判断已过时间（预约未来日期用） */
    fun freeDuring(dot: SeatDot, begin: String, end: String, now: Long = System.currentTimeMillis()): Boolean {
        if (end <= begin) return false
        val start = if (now > 0L) {
            val nowHm = wallClockHm(now)
            if (begin > nowHm) begin else nowHm
        } else begin
        if (start >= end) return false
        return freePieces(dot.openTimes, dot.resvInfo).any { it.start <= start && it.end >= end }
    }

    /** 起止跨度文案：共 X 小时 Y 分钟 */
    fun durationLabel(start: String, end: String): String {
        val m = (toMin(end) - toMin(start)).coerceAtLeast(0)
        return if (m % 60 == 0) "共 ${m / 60} 小时"
        else if (m < 60) "共 $m 分钟"
        else "共 ${m / 60} 小时 ${m % 60} 分钟"
    }

    /** 座位图排版：x 从小到大 = 列，y 从小到大 = 行（学校坐标本来就是平面坐标） */
    fun layout(seats: List<SeatDot>): List<SeatDot> =
        seats.sortedWith(compareBy({ it.y }, { it.x }))
}
