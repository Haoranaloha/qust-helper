package com.shu.qusthelper.compose

internal data class CampusService(
    val name: String,
    val provider: String,
    val detail: String,
    val openUrl: String? = null,
    val androidPackage: String? = null,
    val guideUrl: String? = null
)

internal object CampusServices {
    const val SIFANG_PERIODICALS = "https://wvpn.qust.edu.cn/https/77726476706e69737468656265737421eaee588569217d436a468ca88d1b203b/#/ic/seatPredetermine/75"
    val seatHome: String get() = SIFANG_PERIODICALS.substringBefore('#') + "mobile.html#/ic/homePage"
    /** 隐藏 WebView 只挂这个 20 字节的静态页当「同源上下文」，不加载 46 个 chunk 的 SPA，省 2~5 秒 */
    val seatLight: String get() = SIFANG_PERIODICALS.substringBefore('#').removeSuffix("mobile.html") + "static.js"
    fun seatRoom(roomId: Int): String = SIFANG_PERIODICALS.substringBefore('#') + "#/ic/seatPredetermine/$roomId"
    const val ELECTRICITY_GUIDE = "https://nic.qust.edu.cn/info/1026/2273.htm"
    const val SIFANG_AC_GUIDE = "https://hqc.qust.edu.cn/info/1006/2254.htm"
    const val LEARNING_SCHOOL = "https://qust.fanya.chaoxing.com/portal"
    const val LEARNING_WEB = "https://i.chaoxing.com"
    const val LEARNING_GUIDE = "https://student.qust.edu.cn/info/1272/12529.htm"
    val sifangLibraryRooms = listOf("外文期刊阅览室", "工科图书阅览室", "文理图书阅览室", "科技期刊阅览室")
    val entries = listOf(
        CampusService("宿舍洗衣", "智慧笑联", "通过智慧笑联看设备、下单；也可在微信搜索「智慧笑联」。",
            "https://sj.qq.com/appdetail/com.xiaolian.prometheus", "com.xiaolian.prometheus"),
        CampusService("饮水机", "一合物联", "在微信搜索「一合物联」，进入后用服务商的扫一扫扫饮水机码。"),
        CampusService("校园洗浴", "大白U帮", "浴室状态、预约和账单以大白U帮为准。",
            "https://sj.qq.com/appdetail/com.zhuochi.hydream", "com.zhuochi.hydream"),
        CampusService("图书馆 / 自习座位", "青科大座位预约", "四方：图书馆、三教开放教室。登录数智青科后搜索「座位预约」；也可用微信「青科大网信服务」→ 更多服务、「青岛科技大学图书馆」→ 其他服务，或企业微信工作台的座位预约。",
            "https://portal.qust.edu.cn/", guideUrl = "https://nic.qust.edu.cn/info/1022/1997.htm")
    )
}
