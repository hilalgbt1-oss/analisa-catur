package com.catur.overlay

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("cf", Context.MODE_PRIVATE)
    fun saveCorners(c: Context, a: FloatArray) = sp(c).edit().putString("corners", a.joinToString(",")).apply()
    fun corners(c: Context): FloatArray? =
        sp(c).getString("corners", null)?.split(",")?.map { it.toFloat() }?.toFloatArray()?.takeIf { it.size == 8 }

    fun saveTemplates(c: Context, t: List<Pair<Char, IntArray>>) =
        sp(c).edit().putString("tpl", t.joinToString("\n") { "${it.first}:${it.second.joinToString(",")}" }).apply()

    fun templates(c: Context): List<Pair<Char, IntArray>> {
        val s = sp(c).getString("tpl", null) ?: return emptyList()
        return s.split("\n").filter { it.length > 2 }.map {
            val p = it.split(":")
            Pair(p[0][0], p[1].split(",").map { v -> v.toInt() }.toIntArray())
        }
    }

    fun depth(c: Context) = sp(c).getInt("depth", 14)
    fun saveDepth(c: Context, d: Int) = sp(c).edit().putInt("depth", d).apply()
    fun whiteBottom(c: Context) = sp(c).getBoolean("wb", true)
    fun saveWhiteBottom(c: Context, b: Boolean) = sp(c).edit().putBoolean("wb", b).apply()

    fun getInt(c: Context, k: String, d: Int) = sp(c).getInt(k, d)
    fun putInt(c: Context, k: String, v: Int) = sp(c).edit().putInt(k, v).apply()
}
