package com.shu.qusthelper.reminder

import android.content.Context

/**
 * 每节课的提醒设置：
 *   null  = 跟随全局（默认提前 10 分钟）
 *   0     = 这节课不提醒
 *   5/10/20/30 = 单独指定提前分钟
 */
object ReminderPrefs {

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)

    private fun key(courseName: String) = "rem_lead_" + courseName.trim()

    fun leadOf(ctx: Context, courseName: String): Int? {
        val p = prefs(ctx)
        val k = key(courseName)
        return if (p.contains(k)) p.getInt(k, -1).takeIf { it >= 0 } else null
    }

    fun setLead(ctx: Context, courseName: String, lead: Int?) {
        val e = prefs(ctx).edit()
        if (lead == null) e.remove(key(courseName)) else e.putInt(key(courseName), lead)
        e.apply()
    }

    fun isMuted(ctx: Context, courseName: String): Boolean = leadOf(ctx, courseName) == 0

    /** 实际生效的提前分钟；不提醒的返回 null */
    fun effectiveLead(ctx: Context, courseName: String, globalLead: Int): Int? {
        val v = leadOf(ctx, courseName) ?: return globalLead
        return if (v == 0) null else v
    }
}
