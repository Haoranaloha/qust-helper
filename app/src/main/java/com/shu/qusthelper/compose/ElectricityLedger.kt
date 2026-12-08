package com.shu.qusthelper.compose

import android.content.Context
import java.math.BigDecimal

internal enum class ElectricityUnit(val label: String) { YUAN("元"), KWH("度") }

internal class ElectricityLedger(context: Context) {
    data class Entry(val at: Long, val value: BigDecimal)

    private val prefs = context.getSharedPreferences("manual_electricity", Context.MODE_PRIVATE)

    fun history(unit: ElectricityUnit): List<Entry> = prefs.getString(unit.name, null).orEmpty()
        .lineSequence().mapNotNull { line ->
            val at = line.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
            val value = parse(line.substringAfter(':')) ?: return@mapNotNull null
            Entry(at, value)
        }.toList()

    fun record(unit: ElectricityUnit, input: String, at: Long = System.currentTimeMillis()): Boolean {
        val value = parse(input) ?: return false
        return save(unit, listOf(Entry(at, value)) + history(unit))
    }

    fun deleteLatest(unit: ElectricityUnit): Boolean = save(unit, history(unit).drop(1))

    private fun save(unit: ElectricityUnit, entries: List<Entry>): Boolean = prefs.edit()
        .putString(unit.name, entries.take(365).joinToString("\n") { "${it.at}:${it.value.toPlainString()}" }).commit()

    fun threshold(unit: ElectricityUnit): BigDecimal? = prefs.getString("threshold_${unit.name}", null)?.let(::parse)

    fun setThreshold(unit: ElectricityUnit, input: String): Boolean {
        val key = "threshold_${unit.name}"
        if (input.isBlank()) return prefs.edit().remove(key).commit()
        val value = parse(input)?.takeIf { it.signum() >= 0 } ?: return false
        return prefs.edit().putString(key, value.toPlainString()).commit()
    }

    fun isLow(unit: ElectricityUnit): Boolean {
        val limit = threshold(unit) ?: return false
        return history(unit).firstOrNull()?.value?.let { it <= limit } ?: false
    }

    fun change(unit: ElectricityUnit): BigDecimal? = history(unit).let {
        if (it.size < 2) null else it[0].value - it[1].value
    }

    private fun parse(input: String): BigDecimal? = input.trim()
        .takeIf { it.matches(Regex("-?[0-9]{1,8}(\\.[0-9]{1,3})?")) }?.toBigDecimalOrNull()
}
