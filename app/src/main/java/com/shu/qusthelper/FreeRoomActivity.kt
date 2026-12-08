package com.shu.qusthelper

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

class FreeRoomActivity : AppCompatActivity() {

    private val client = JwxtClient.shared(lifecycleScope)

    private fun applyWebCookie() {
        runCatching {
            JwxtClient.webCookie = getSharedPreferences("qust", MODE_PRIVATE).getString("web_cookie", "") ?: ""
        }
    }
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var tvStatus: TextView
    private lateinit var btnQuery: Button
    private lateinit var resultBox: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var root: LinearLayout
    private var selectedZc = 1
    private var selectedXqj = 1
    private val selectedJcs = mutableSetOf<Int>()
    private var selectedLh = ""
    /** 同一楼栋里「没在空闲名单里」的教室（该时段被占用 / 不排课），用于告诉用户没漏 */
    private var occupiedRooms: List<String> = emptyList()
    /** buildUi 里四个筛选条的刷新入口，自然语言解析完直接复用，避免重建 Activity */
    private var rebuildChips: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        JwxtClient.appCtx = applicationContext
        super.onCreate(savedInstanceState)
        try {
            buildUi()
        } catch (e: Exception) {
            // 兜底：任何初始化异常都不闪退
            Toast.makeText(this, "页面初始化失败：${e.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun buildUi() {
        prefs = getSharedPreferences("qust", MODE_PRIVATE)
        val user = prefs.getString("user", "") ?: ""

        if (user.isNotEmpty()) {
            selectedZc = guessCurrentWeek()
            selectedXqj = todayWeekday()
            selectedLh = prefs.getString("fr_lh", "") ?: ""
            restoreJcs()
        } else {
            selectedJcs.add(-1)
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E8EDF2"))
        }
        // 整页可滚动：ScrollView 包裹
        setContentView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(root, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })

        root.addView(TextView(this).apply {
            text = "空闲教室 · 四方校区 · 多媒体教室"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1F2937"))
            setPadding(20, 20, 20, 6)
        })
        tvStatus = TextView(this).apply {
            text = "选择条件后点击查询"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(20, 0, 20, 8)
        }
        root.addView(tvStatus)

        // ── 楼号 ──
        root.addView(label("楼号"))
        val lhRow = chipRow()
        root.addView(hscroll(lhRow))
        fun buildLh() {
            lhRow.removeAllViews()
            listOf("全部" to "", "一教" to "1001", "二教" to "1002", "三教" to "1003")
                .forEach { (name, code) ->
                    lhRow.addView(chip(name, selectedLh == code) {
                        selectedLh = code
                        prefs.edit().putString("fr_lh", code).apply()
                        buildLh()
                    })
                }
        }
        buildLh()

        // ── 周次 ──
        root.addView(label("周次"))
        val zcRow = chipRow()
        val zcScroll = hscroll(zcRow)
        root.addView(zcScroll)
        var zcChipW = 0
        // 关键：必须等布局完成(onPreDraw)再滚，否则内容还没测量，滚动量会被夹成 0
        fun centerZc() {
            if (zcChipW <= 0) return
            val first = (selectedZc - 1 - 2).coerceIn(0, 13)
            val target = first * zcChipW
            val vto = zcScroll.viewTreeObserver
            vto.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (vto.isAlive) vto.removeOnPreDrawListener(this)
                    zcScroll.scrollTo(target, 0)
                    return true
                }
            })
            zcScroll.requestLayout()
            // 兜底：万一某一帧布局还没算好，再补一次（幂等）
            zcScroll.postDelayed({
                if (zcScroll.scrollX != target) zcScroll.scrollTo(target, 0)
            }, 150)
        }
        // 每屏正好 5 个周次、按整格滚动：边缘永远是完整的"第N周"，当前周居中
        fun buildZc() {
            zcScroll.post {
                val vw = zcScroll.width
                if (vw <= 0) return@post
                zcChipW = vw / 5
                if (zcChipW <= 0) return@post
                zcRow.removeAllViews()
                zcRow.setPadding(0, 0, 0, 0)
                for (w in 1..18) {
                    val tv = chip("第${w}周", w == selectedZc) {
                        selectedZc = w
                        buildZc()
                    }
                    tv.setPadding(0, dp(8), 0, dp(8))
                    tv.layoutParams = LinearLayout.LayoutParams(
                        zcChipW, ViewGroup.LayoutParams.WRAP_CONTENT)
                    // 内缩画背景：格与格之间有透明缝，滚动时边缘不会出现半截色块
                    val pill = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(if (w == selectedZc) 0xFF1565C0.toInt() else 0xFFF1F5F9.toInt())
                    }
                    tv.background = android.graphics.drawable.InsetDrawable(pill, dp(3), dp(2), dp(3), dp(2))
                    zcRow.addView(tv)
                }
                centerZc()
            }
        }
        buildZc()

        // ── 星期 ──
        root.addView(label("星期"))
        val xqRow = chipRow()
        root.addView(xqRow)
        fun buildXq() {
            xqRow.removeAllViews()
            listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { i, name ->
                xqRow.addView(chip(name, i + 1 == selectedXqj) {
                    selectedXqj = i + 1
                    buildXq()
                })
            }
        }
        buildXq()

        // ── 节次（多选）──
        root.addView(label("节次（可多选）"))
        val jcRow = chipRow()
        root.addView(hscroll(jcRow))
        fun buildJc() {
            jcRow.removeAllViews()
            listOf(
                "此刻" to -1, "全天排行" to -2,
                "1-2节" to 3, "3-4节" to 12, "5-6节" to 48, "7-8节" to 192, "9-10节" to 768
            )
                .forEach { (name, v) ->
                    jcRow.addView(chip(name, selectedJcs.contains(v)) {
                        if (v == -1) { selectedJcs.clear(); selectedJcs.add(-1) }
                        else if (v == -2) { selectedJcs.clear(); selectedJcs.add(-2) }
                        else {
                            selectedJcs.remove(-1)
                            selectedJcs.remove(-2)
                            if (!selectedJcs.remove(v)) selectedJcs.add(v)
                        }
                        prefs.edit().putStringSet("fr_jcs",
                            selectedJcs.map { it.toString() }.toSet()).apply()
                        buildJc()
                    })
                }
        }
        buildJc()

        rebuildChips = { buildLh(); buildZc(); buildXq(); buildJc() }

        // ── 自然语言查询（本地解析，不联网）──
        root.addView(label("一句话查询"))
        val nlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(20, 0, 20, 6)
            gravity = Gravity.CENTER_VERTICAL
        }
        val nlInput = EditText(this).apply {
            hint = "例如：今晚六七节哪有空教室"
            textSize = 13f
            setSingleLine()
            setBackgroundColor(Color.WHITE)
            setPadding(16, 10, 16, 10)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val nlBtn = Button(this).apply {
            text = "解析"
            textSize = 13f
            setBackgroundColor(Color.parseColor("#2563EB"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(42)).apply { setMargins(dp(8), 0, 0, 0) }
        }
        nlBtn.setOnClickListener {
            val q = RoomQueryParser.parse(nlInput.text.toString(), todayWeekday(), selectedZc)
            if (!q.matched) {
                shortToast("没听懂，换个说法试试：明天下午三教、周三上午、第10周周四5-6节")
                return@setOnClickListener
            }
            q.week?.let { selectedZc = it.coerceIn(1, 18) }
            q.weekday?.let { selectedXqj = it }
            if (q.sections.isNotEmpty()) {
                selectedJcs.clear()
                selectedJcs.addAll(q.sectionBits())
            }
            q.building?.let { selectedLh = it }
            rebuildChips?.invoke()
            tvStatus.text = "理解为：" + q.understood.joinToString(" · ") + "　（可再手动调整后查询）"
            doQueries()
        }
        nlRow.addView(nlInput)
        nlRow.addView(nlBtn)
        root.addView(nlRow)

        btnQuery = Button(this).apply {
            text = "查询空教室"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFF1565C0.toInt())
            isAllCaps = false
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 24; leftMargin = 20; rightMargin = 20
            }
            minHeight = 120
            setOnClickListener { doQueries() }
        }
        root.addView(btnQuery)

        progress = ProgressBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER; topMargin = 20
            }
            visibility = ProgressBar.GONE   // 初始不转圈
        }
        root.addView(progress)

        resultBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 10; leftMargin = 20; rightMargin = 20; bottomMargin = 30
            }
        }
        root.addView(resultBox)

        // 恢复上次查询结果（如有缓存）
        val cached = prefs.getString("fr_cache", null)
        if (cached != null) {
            try {
                val jo = JSONObject(cached)
                val zc = jo.optInt("zc", selectedZc)
                val xq = jo.optInt("xq", selectedXqj)
                val pairs = ArrayList<Pair<String, JSONArray>>()
                val secs = jo.optJSONArray("sections")
                if (secs != null) {
                    for (i in 0 until secs.length()) {
                        val sec = secs.getJSONObject(i)
                        pairs.add(sec.optString("label", "上次查询") to
                                (sec.optJSONArray("items") ?: JSONArray()))
                    }
                } else {
                    // 兼容旧缓存格式
                    pairs.add(jo.optString("label", "上次查询") to (jo.optJSONArray("items") ?: JSONArray()))
                }
                if (pairs.isNotEmpty()) {
                    render(pairs, null)
                    tvStatus.text = "上次查询（第${zc}周 · 周${xq}）· 点击查询更新最新"
                }
            } catch (e: Exception) {
                // 别静默吞掉：缓存渲染失败要能在 logcat 里看到原因
                android.util.Log.e("FreeRoom", "缓存结果渲染失败", e)
            }
        }
    }

    private fun restoreJcs() {
        val saved = prefs.getStringSet("fr_jcs", null)
        selectedJcs.clear()
        if (saved != null && saved.isNotEmpty()) {
            saved.forEach { runCatching { selectedJcs.add(it.toInt()) } }
        }
        if (selectedJcs.isEmpty()) selectedJcs.add(-1)
    }

    private fun todayWeekday(): Int {
        val d = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return if (d == Calendar.SUNDAY) 7 else d - 1
    }

    private fun guessCurrentWeek(): Int {
        return try {
            val now = Calendar.getInstance()
            val base = Calendar.getInstance().apply {
                set(Term.current().xnm.toInt(), 7, 25, 0, 0, 0)
            }
            while (base.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) base.add(Calendar.DAY_OF_YEAR, 1)
            if (now.before(base)) 1
            else (((now.timeInMillis - base.timeInMillis) / 86400000L).toInt() / 7 + 1).coerceIn(1, 18)
        } catch (_: Exception) { 1 }
    }

    /** 「此刻」按当前作息推算节次位图（2026-10 起全校统一一张作息表） */
    fun currentJcd(): Int {
        fun bit(jc: Int) = 1 shl (jc - 1)
        val cal = Calendar.getInstance()
        val hm = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        // 1-2节 8:00-9:40｜3-4节 10:00-11:40｜5-6节 13:30-15:10｜7-8节 15:30-17:10｜9-10节 18:00-19:40
        return when (hm) {
            in 7 * 60 + 30..9 * 60 + 40 -> bit(1) + bit(2)
            in 9 * 60 + 41..11 * 60 + 40 -> bit(3) + bit(4)
            in 13 * 60..15 * 60 + 10 -> bit(5) + bit(6)
            in 15 * 60 + 11..17 * 60 + 10 -> bit(7) + bit(8)
            else -> bit(9) + bit(10)
        }
    }

    fun doQueries() {
        resultBox.removeAllViews()
        occupiedRooms = emptyList()   // 每次查询重算，别留着上次楼栋的结果
        btnQuery.isEnabled = false
        progress.visibility = ProgressBar.VISIBLE
        tvStatus.text = if (client.isLoggedIn) "正在查询…" else "正在登录教务系统…"

        // 演示模式：不登录、不联网，直接给示例空教室
        if (com.shu.qusthelper.DemoMode.isOn(this)) {
            val jcs = when {
                selectedJcs.contains(-2) -> listOf(3, 12, 48, 192, 768)
                selectedJcs.contains(-1) -> listOf(currentJcd())
                else -> selectedJcs.sorted()
            }
            val results = mutableListOf<Pair<String, JSONArray>>()
            for (jcd in jcs) {
                val sec = when (jcd) {
                    3 -> 0; 12 -> 1; 48 -> 2; 192 -> 3; 768 -> 4
                    else -> 0
                }
                val arr = JSONArray()
                com.shu.qusthelper.DemoMode.freeRooms(selectedXqj, sec).forEach { r ->
                    arr.put(
                        JSONObject().put("cdmc", r.first)
                            .put("zws", r.second.toString())
                            .put("kszws", r.second.toString())
                    )
                }
                results.add(jcLabel(jcd) to arr)
            }
            progress.visibility = ProgressBar.GONE
            btnQuery.isEnabled = true
            tvStatus.text = "演示数据 · 示例教室（不联网）"
            render(results, null)
            return
        }

        val user = prefs.getString("user", "") ?: ""
        val pass = prefs.getString("pass", "") ?: ""

        lifecycleScope.launch {
            try {
                if (!client.isLoggedIn) {
                    client.setStoredPass(pass)
                    applyWebCookie()
                    applyWebCookie()
            val err = client.login(user, pass)
                    if (err != null) {
                        progress.visibility = ProgressBar.GONE
                        btnQuery.isEnabled = true
                        tvStatus.text = "登录失败"
                        val hintText = JwxtClient.blockedIp?.let { ip ->
                            err + "\n\n⛔ 出口 IP $ip 被学校防火墙拒绝（国外机房/代理）。请关掉 VPN/代理，或换国内节点、连校园网。"
                        } ?: err
                        resultBox.addView(TextView(this@FreeRoomActivity).apply {
                            text = hintText
                            textSize = 14f
                            setPadding(0, 20, 0, 20)
                            setTextColor(Color.parseColor("#DC2626"))
                        })
                        return@launch
                    }
                }
                tvStatus.text = "正在查询第 $selectedZc 周…"

                val jcsToQuery = when {
                    selectedJcs.contains(-2) -> listOf(3, 12, 48, 192, 768)   // 全天：5 大节各查一次
                    selectedJcs.contains(-1) -> listOf(currentJcd())
                    else -> selectedJcs.sorted()
                }

                val results = mutableListOf<Pair<String, JSONArray>>()
                var failMsg: String? = null
                for (jcd in jcsToQuery) {
                    var r = client.fetchFreeRooms(1 shl (selectedZc - 1), selectedXqj.toString(), jcd, selectedLh)
                    if (r.isFailure) {
                        tvStatus.text = "会话过期，重新登录…"
                        client.setStoredPass(pass)
                        applyWebCookie()
                        val err2 = client.login(user, pass)
                        if (err2 == null) r =
                            client.fetchFreeRooms(1 shl (selectedZc - 1), selectedXqj.toString(), jcd, selectedLh)
                    }
                    r.fold(
                        onSuccess = { raw ->
                            // 机房 / 虚拟仿真实验室不是能自习的教室，先剔掉
                            val arr = RoomFilter.filter(
                                JSONObject(raw).optJSONArray("items") ?: JSONArray()
                            )
                            results.add(jcLabel(jcd) to arr)
                        },
                        onFailure = { e -> failMsg = e.message }
                    )
                }
                // 再拉一次「场地总表」：zcd=0 & xqj 空 & jcd=0 时不按时间过滤，
                // 返回该楼全部场地（实测一教 39 间）。减去空闲的，就是被占用的那些。
                // 用户之前拿教务的场地列表和 App 的空闲列表对，觉得「漏了好多教室」，这里补上。
                runCatching {
                    val inv = client.fetchFreeRooms(0, "", 0, selectedLh).getOrNull()
                    val freeNames = results.flatMap { (_, arr) ->
                        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.optString("cdmc") }
                    }.toSet()
                    if (inv != null) {
                        val arr = RoomFilter.filter(JSONObject(inv).optJSONArray("items") ?: JSONArray())
                        val all = (0 until arr.length())
                            .mapNotNull { i -> arr.optJSONObject(i)?.optString("cdmc") }
                            .filter { it.isNotBlank() && !it.startsWith("线上教室") }
                            .distinct()
                            .sortedWith(RoomSort)
                        occupiedRooms = all.filter { it !in freeNames }
                    }
                }

                progress.visibility = ProgressBar.GONE
                btnQuery.isEnabled = true
                render(results, failMsg)
                // 缓存本次结果（下次进入直接显示）
                if (results.isNotEmpty()) {
                    try {
                        val jo = JSONObject()
                        jo.put("sections", JSONArray().apply {
                            results.forEach { (label, arr) ->
                                put(JSONObject().apply {
                                    put("label", label)
                                    put("items", arr)
                                })
                            }
                        })
                        jo.put("zc", selectedZc)
                        jo.put("xq", selectedXqj)
                        prefs.edit().putString("fr_cache", jo.toString()).apply()
                    } catch (_: Exception) {}
                }
            } catch (e: Exception) {
                progress.visibility = ProgressBar.GONE
                btnQuery.isEnabled = true
                tvStatus.text = "查询失败"
                resultBox.addView(TextView(this@FreeRoomActivity).apply {
                    text = "查询失败：${e.message}"
                    textSize = 14f
                    setPadding(0, 20, 0, 20)
                    setTextColor(Color.parseColor("#DC2626"))
                })
            }
        }
    }

    fun render(results: List<Pair<String, JSONArray>>, failMsg: String?) {
        resultBox.removeAllViews()
        if (selectedJcs.contains(-2) && results.isNotEmpty()) {
            renderAllDayRanking(results)
            return
        }
        if (results.isEmpty()) {
            tvStatus.text = failMsg ?: "查询失败"
            resultBox.addView(TextView(this).apply {
                text = failMsg ?: "无可用教室"
                textSize = 14f
                setTextColor(Color.parseColor("#DC2626"))
                setPadding(0, 20, 0, 20)
            })
            return
        }
        tvStatus.text = ""

        // 每个节次各自有哪些教室（保持接口返回顺序）
        val sectionNames: List<List<String>> = results.map { (_, arr) ->
            (0 until arr.length())
                .map { i -> arr.getJSONObject(i).optString("cdmc", "?") }
                .sortedWith(RoomSort)          // 从小到大（自然序：202 在 1005 前面）
        }
        // 教室 → 座位数（卡片副标题用）
        val seatMap = HashMap<String, String>()
        results.forEach { (_, arr) ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("cdmc", "?")
                if (!seatMap.containsKey(name))
                    seatMap[name] = o.optString("kszws1", o.optString("kszws", ""))
            }
        }

        // 所选节次「全都空闲」的教室 = 各节次名单求交集（只在选了 2 个以上节次时才有意义）
        val alwaysFree: List<String> = if (results.size >= 2) {
            var acc: LinkedHashSet<String>? = null
            sectionNames.forEach { list ->
                val cur = LinkedHashSet(list)
                acc = if (acc == null) cur else acc!!.apply { retainAll(cur) }
            }
            (acc ?: LinkedHashSet()).toList().sortedWith(RoomSort)
        } else emptyList()

        val allRooms = sectionNames.flatten().toSet()
        val favInResult = allRooms.count { isFav(it) }
        resultBox.addView(TextView(this).apply {
            val occupiedNote = if (occupiedRooms.isEmpty()) "" else " · 同楼另有 ${occupiedRooms.size} 间被占用（见下）"
            // 学校场地表里有「不可借用」的教室（sfkjy=否，比如 1教304/305/306/403），它们也在这份空闲名单里
            val notBorrow = results.flatMap { (_, arr) ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i) }
            }.filter { it.optString("sfkjy").startsWith("否") }
                .map { it.optString("cdmc") }.toSet().size
            val borrowNote = if (notBorrow == 0) "" else " · 其中 $notBorrow 间标了「不可借用」（可能上锁）"
            text = if (alwaysFree.isEmpty())
                "共 ${allRooms.size} 间空闲教室$borrowNote$occupiedNote 👆 点击任意教室卡可复制教室名"
            else
                "共 ${allRooms.size} 间空闲教室 · 其中 ${alwaysFree.size} 间所选节次全空$borrowNote$occupiedNote 👆 点击可复制"
            textSize = 12.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(4, 0, 4, 10)
        })
        if (favInResult > 0) {
            resultBox.addView(TextView(this).apply {
                text = "⭐ 你的收藏里有 $favInResult 间在结果中（长按教室卡可收藏/取消）"
                textSize = 12f
                setTextColor(Color.parseColor("#B26A00"))
                setPadding(4, 0, 4, 8)
            })
        }

        // ① 全时段空闲单独一栏
        if (alwaysFree.isNotEmpty()) {
            sectionHeader("⏱ 一直空闲 · ${alwaysFree.size} 间（所选 ${results.size} 个节次都空）", true)
            twoColumnGrid(alwaysFree, seatMap)
        }

        // ② 再按节次分别列出
        results.forEachIndexed { idx, (label, arr) ->
            if (arr.length() > 0) {
                sectionHeader("$label · ${arr.length()} 间", false)
                twoColumnGrid(sectionNames[idx], seatMap)
            }
        }

        // ③ 同楼其它教室（这个时段被占用 / 不排课）：也列出来，用户拿教务场地列表对照时不会觉得「漏了」
        if (occupiedRooms.isNotEmpty()) {
            sectionHeader("🔒 同楼被占用 · ${occupiedRooms.size} 间（不在上面的空闲名单里）", false)
            twoColumnGrid(occupiedRooms, emptyMap(), gray = true)
        }
    }

    /** 全天排行：统计每个教室在 5 大节里有几节空闲，多的排前面 */
    fun renderAllDayRanking(results: List<Pair<String, JSONArray>>) {
        val total = results.size
        val all = FreeRoomRanking.rank(results)
        // 以前只取前 20 间，用户翻不到自己常去的那几间（报过「304 怎么没有」）；现在全部列出
        val ranked = all
        val seats = HashMap<String, String>().apply { all.forEach { this[it.room] = it.seats } }

        tvStatus.text = "全天排行（第${selectedZc}周 周${selectedXqj}，共 ${all.size} 间教室）"

        if (ranked.isEmpty()) {
            resultBox.addView(TextView(this).apply {
                text = "这天没有空闲教室"
                textSize = 14f
                setPadding(0, 20, 0, 20)
                setTextColor(Color.parseColor("#6B7280"))
            })
            return
        }

        val allFree = ranked.filter { it.freeSections == total }
        val partial = ranked.filter { it.freeSections < total }

        if (allFree.isNotEmpty()) {
            sectionHeader("🏆 全天都没课（${allFree.size} 间）", true)
            twoColumnGrid(allFree.map { it.room }, seats)
        }
        if (partial.isNotEmpty()) {
            sectionHeader("部分节次空闲", false)
            partial.forEach { e ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setPadding(0, dp(3), 0, dp(3))
                }
                row.addView(roomCard(e.room, e.seats))
                row.addView(TextView(this).apply {
                    text = "空闲 ${e.freeSections}/$total 节"
                    textSize = 12f
                    setTextColor(Color.parseColor("#1565C0"))
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), 0, 0, 0)
                })
                resultBox.addView(row)
            }
        }

        // 同楼其它教室（一整天都没空 / 不排课）也列出来
        if (occupiedRooms.isNotEmpty()) {
            sectionHeader("🔒 同楼被占用 · ${occupiedRooms.size} 间（全天都没空）", false)
            twoColumnGrid(occupiedRooms, emptyMap(), gray = true)
        }
    }

    private fun sectionHeader(title: String, accent: Boolean) {
        resultBox.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (accent) "#0F766E" else "#374151"))
            setPadding(4, 12, 4, 4)
        })
    }

    private fun twoColumnGrid(
        names: List<String>,
        seatMap: Map<String, String>,
        gray: Boolean = false
    ) {
        var row: LinearLayout? = null
        names.forEachIndexed { i, room ->
            if (i % 2 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                resultBox.addView(row)
            }
            row!!.addView(roomCard(room, seatMap[room] ?: "", gray))
        }
    }

    private fun favKey(room: String) = "fav_room_" + room.trim()
    private fun isFav(room: String) = prefs.getBoolean(favKey(room), false)

    fun roomCard(room: String, seats: String, gray: Boolean = false): TextView = TextView(this).apply {
        text = (if (!gray && isFav(room)) "⭐ " else "") + room
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor(if (gray) "#94A3B8" else "#1E293B"))
        setTypeface(null, Typeface.BOLD)
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (gray) 0xFFF1F5F9.toInt() else 0xFFFFFFFF.toInt())
            setStroke(dp(1), Color.parseColor(if (gray) "#E2E8F0" else "#E5E7EB"))
        }
        setPadding(8, 8, 8, 8)
        layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
        setOnLongClickListener {
            if (gray) return@setOnLongClickListener false
            val now = !isFav(room)
            prefs.edit().putBoolean(favKey(room), now).apply()
            text = (if (now) "⭐ " else "") + room
            Toast.makeText(
                this@FreeRoomActivity,
                if (now) "已收藏 $room（以后长按取消）" else "已取消收藏 $room",
                Toast.LENGTH_SHORT
            ).show()
            true
        }
        setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("room", room))
            shortToast("已复制 $room")
        }
    }

    // 短时 Toast：0.7秒自动消失，新提示顶掉旧的
    private var lastToast: Toast? = null
    private fun shortToast(s: String) {
        lastToast?.cancel()
        val t = Toast.makeText(this, s, Toast.LENGTH_SHORT)
        t.show()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try { t.cancel() } catch (_: Exception) {}
        }, 700)
        lastToast = t
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun label(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 13f
        setTextColor(Color.parseColor("#374151"))
        setPadding(20, 20, 20, 8)
    }

    private fun chipRow(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(16, 0, 16, 0)
    }

    private fun hscroll(row: LinearLayout): HorizontalScrollView =
        HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(30, 14, 30, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = 14
            }
            setOnClickListener { onClick() }
            setStyle(this, selected)
        }

    private fun setStyle(tv: TextView, selected: Boolean) {
        tv.background = GradientDrawable().apply {
            cornerRadius = 30f
            setColor(if (selected) 0xFF1565C0.toInt() else 0xFFF1F5F9.toInt())
        }
        tv.setTextColor(if (selected) Color.WHITE else 0xFF334155.toInt())
    }

    fun jcLabel(jcd: Int): String = when (jcd) {
        -1 -> "此刻"
        -2 -> "全天排行"
        3 -> "1-2节"
        12 -> "3-4节"
        48 -> "5-6节"
        192 -> "7-8节"
        768 -> "9-10节"
        else -> "第$jcd 节"
    }
}

/** 教室名自然排序：数字按大小比，"3教201" < "3教202" < "3教1005" */
object RoomSort : Comparator<String> {
    private fun segments(s: String): List<String> =
        Regex("(\\d+)|(\\D+)").findAll(s).map { it.value }.filter { it.isNotEmpty() }.toList()

    override fun compare(a: String, b: String): Int {
        val sa = segments(a)
        val sb = segments(b)
        val n = minOf(sa.size, sb.size)
        for (i in 0 until n) {
            val x = sa[i]
            val y = sb[i]
            val xn = x.toIntOrNull()
            val yn = y.toIntOrNull()
            val c = if (xn != null && yn != null) xn.compareTo(yn) else x.compareTo(y)
            if (c != 0) return c
        }
        return sa.size.compareTo(sb.size)
    }
}

/** 全天排行计算（纯逻辑，能被单测直接调用） */
object FreeRoomRanking {

    data class RoomRank(val room: String, val freeSections: Int, val seats: String)

    /**
     * @param results 每个大节一项：(节次标签, 该节次空闲教室数组)
     * @return 按空闲节次数从多到少排序
     */
    fun rank(results: List<Pair<String, org.json.JSONArray>>): List<RoomRank> {
        val counts = LinkedHashMap<String, Int>()
        val seats = HashMap<String, String>()
        results.forEach { (_, arr) ->
            val seenInSection = HashSet<String>()
            for (i in 0 until arr.length()) {
                try {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("cdmc", "").trim()
                    if (name.isEmpty()) continue
                    // 同一节次里重复出现只算一次
                    if (!seenInSection.add(name)) continue
                    counts[name] = (counts[name] ?: 0) + 1
                    val zws = o.optString("zws", "")
                    if (zws.isNotEmpty()) seats[name] = zws
                } catch (_: Exception) {
                }
            }
        }
        return counts.entries
            .map { RoomRank(it.key, it.value, seats[it.key] ?: "") }
            .sortedWith(
                compareByDescending<RoomRank> { it.freeSections }
                    .thenComparator { a, b -> RoomSort.compare(a.room, b.room) }
            )
    }
}
