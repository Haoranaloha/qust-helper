package com.shu.qusthelper.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * 学情分析：把一堆成绩数字变成能看懂的结论。
 *
 * 注意口径：这里全部是本地计算（加权绩点、学期走势、不及格统计），
 * 没有调用任何模型，写材料时不要把它说成“AI 预测”。
 */
data class AcademicInsight(
    val termGpas: List<Pair<String, Double>>,   // 学期标签 → 该学期加权绩点，按时间升序
    val currentTermGpa: Double?,                // 最近一个有成绩的学期
    val delta: Double?,                         // 与上一学期的差
    val failedCourses: List<String>,            // 不及格课程名（去重）
    val totalCredit: Double,
    val passedCredit: Double,
    val headline: String,                       // 一句话结论
    val warnings: List<String>                  // 预警条目（可能有 0~3 条）
) {
    val hasAny: Boolean get() = termGpas.isNotEmpty() || failedCourses.isNotEmpty()
}

object AcademicInsights {

    private fun fmt(v: Double): String = String.format("%.2f", v)

    fun analyze(grades: List<GradeItem>): AcademicInsight {
        // 只统计有学分的课；同一门课重修会出现在不同学期，分开算
        val valid = grades.filter { it.credit > 0 }

        val termGpas = valid
            .filter { it.gpa != null }
            .groupBy { it.termKey }
            .mapValues { (_, list) ->
                val cr = list.sumOf { it.credit }
                if (cr <= 0) 0.0 else list.sumOf { it.creditGpa } / cr
            }
            .toList()
            // 学期 key 不能按字符串排：「2024-12」会被排到「2024-3」前面，春季跑到秋季前
            .sortedBy { com.shu.qusthelper.compose.AcademicParser.termSortKey(it.first) }
            .map { (key, gpa) -> termLabel(key) to gpa }

        val current = termGpas.lastOrNull()?.second
        val prev = if (termGpas.size >= 2) termGpas[termGpas.size - 2].second else null
        val delta = if (current != null && prev != null) current - prev else null

        val failed = valid.filter { !it.passed }.map { it.course }.distinct()
        val totalCredit = valid.sumOf { it.credit }
        val passedCredit = valid.filter { it.passed }.sumOf { it.credit }

        val warnings = ArrayList<String>()
        if (failed.isNotEmpty()) {
            val names = if (failed.size <= 3) failed.joinToString("、") else failed.take(3).joinToString("、") + " 等 ${failed.size} 门"
            warnings.add("累计 ${failed.size} 门不及格：$names，需重修")
        }
        if (current != null && current < 2.0) {
            warnings.add("最近学期加权绩点 ${fmt(current)}，低于 2.0，有学业预警风险")
        }
        if (delta != null && delta <= -(0.3 - 1e-9)) {
            warnings.add("比上一学期下降 ${fmt(-delta)}，注意下滑")
        }
        if (failed.size >= 3) {
            warnings.add("不及格门数偏多，建议尽快找辅导员商量补救方案")
        }

        val headline = when {
            current == null -> "还没有出分记录"
            delta == null -> "最近学期加权绩点 ${fmt(current)}"
            delta >= 0.3 - 1e-9 -> "最近学期 ${fmt(current)}，比上学期高 ${fmt(delta)}"
            delta <= -(0.3 - 1e-9) -> "最近学期 ${fmt(current)}，比上学期低 ${fmt(-delta)}"
            else -> "最近学期 ${fmt(current)}，与上学期基本持平"
        }

        return AcademicInsight(
            termGpas = termGpas,
            currentTermGpa = current,
            delta = delta,
            failedCourses = failed,
            totalCredit = totalCredit,
            passedCredit = passedCredit,
            headline = headline,
            warnings = warnings
        )
    }

    /**
     * 学期 key → 「学年 第几学期」。
     *
     * 原来的 "2512"/"24暑" 既看不出是哪一年、学期口径也不统一（12=第2学期、3 却被当成暑），
     * 用户明确要求「改成哪年那学期」，所以这里统一成 "2025-2026|第2学期"，
     * 由界面按竖线拆成两行显示（横轴一行放不下）。
     */
    private fun termLabel(key: String): String {
        val parts = key.split("-")
        if (parts.size != 2) return key
        val start = parts[0].toIntOrNull() ?: return key
        val sem = when (parts[1]) {
            "3", "1" -> "第1学期"
            "12", "2" -> "第2学期"
            else -> "短学期"
        }
        return "${start}-${start + 1}|$sem"
    }
}

@Composable
fun AcademicInsightCard(grades: List<GradeItem>) {
    val insight = remember(grades) { AcademicInsights.analyze(grades) }
    if (!insight.hasAny) return

    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("学情分析", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text(
                    "本地计算 · 不含预测",
                    fontSize = 9.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(insight.headline, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)

            if (insight.termGpas.size >= 2) {
                Spacer(Modifier.height(10.dp))
                GpaTrendChart(insight.termGpas)
            }

            if (insight.warnings.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                insight.warnings.forEach { w ->
                    Text("⚠ " + w, fontSize = 11.sp, color = Color(0xFFB45309))
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "已通过 ${"%.1f".format(insight.passedCredit)} / ${"%.1f".format(insight.totalCredit)} 学分",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 绩点走势折线图（0~5 分制），纯 Canvas，不引第三方图表库 */
@Composable
private fun GpaTrendChart(data: List<Pair<String, Double>>) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column {
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val w = size.width
            val h = size.height
            val padL = 26.dp.toPx()
            val padB = 16.dp.toPx()
            val plotW = w - padL - 6.dp.toPx()
            val plotH = h - padB - 6.dp.toPx()

            fun xOf(i: Int): Float =
                if (data.size <= 1) padL + plotW / 2 else padL + plotW * i / (data.size - 1)

            fun yOf(v: Double): Float = 6.dp.toPx() + (plotH * (1 - (v / 5.0)).toFloat())

            // 三条参考线：2.0 / 3.0 / 4.0
            listOf(2.0, 3.0, 4.0).forEach { ref ->
                val y = yOf(ref)
                drawLine(grid, Offset(padL, y), Offset(w - 6.dp.toPx(), y), strokeWidth = 1f)
            }

            val path = Path()
            data.forEachIndexed { i, (_, v) ->
                val x = xOf(i)
                val y = yOf(v)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, line, style = Stroke(width = 2.4f))
            data.forEachIndexed { i, (_, v) ->
                drawCircle(line, radius = 3.6f, center = Offset(xOf(i), yOf(v)))
            }
        }
        // 横轴标签：学年 / 第几学期 / 绩点，三行分开写，一眼看得出是哪一学期
        Row(
            Modifier.fillMaxWidth().padding(start = 26.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            data.forEach { (label, v) ->
                val parts = label.split("|")
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        parts.getOrElse(0) { label },
                        fontSize = 8.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Text(
                        parts.getOrElse(1) { "" },
                        fontSize = 8.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Text(
                        "%.1f".format(v),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = line,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
