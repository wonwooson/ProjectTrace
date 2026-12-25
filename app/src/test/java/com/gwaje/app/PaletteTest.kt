package com.gwaje.app

import androidx.compose.ui.graphics.Color
import com.gwaje.app.ui.Palette
import com.gwaje.app.ui.palette
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/** 상태색이 읽을 만큼 선명한지, 색각 이상이 있어도 구분되는지 확인한다. */
class PaletteTest {
    // Machado 외(2009)의 색각 이상 모형, 강도 1.0
    private val visions = mapOf(
        "정상" to doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0),
        "적색약" to doubleArrayOf(.152286, 1.052583, -.204868, .114503, .786281, .099216, -.003882, -.048116, 1.051998),
        "녹색약" to doubleArrayOf(.367322, .860646, -.227968, .280085, .672501, .047413, -.011820, .042940, .968881),
        "청색약" to doubleArrayOf(1.255528, -.076749, -.178779, -.078411, .930809, .147602, .004733, .691367, .303900),
    )

    private fun linear(c: Color) = listOf(c.red, c.green, c.blue).map { v -> v.toDouble().let { if (it <= .04045) it / 12.92 else ((it + .055) / 1.055).pow(2.4) } }

    private fun contrast(a: Color, b: Color): Double {
        fun lum(c: Color) = linear(c).let { .2126 * it[0] + .7152 * it[1] + .0722 * it[2] }
        val (lo, hi) = listOf(lum(a), lum(b)).sorted()
        return (hi + .05) / (lo + .05)
    }

    private fun oklab(c: Color, m: DoubleArray): List<Double> {
        val v = linear(c)
        val (r, g, b) = (0..2).map { i -> (m[3 * i] * v[0] + m[3 * i + 1] * v[1] + m[3 * i + 2] * v[2]).coerceIn(0.0, 1.0) }
        val l = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
        val n = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
        val s = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
        return listOf(.2104542553 * l + .793617785 * n - .0040720468 * s, 1.9779984951 * l - 2.428592205 * n + .4505937099 * s, .0259040371 * l + .7827717662 * n - .808675766 * s)
    }

    private fun distance(a: Color, b: Color, m: DoubleArray) = 100 * sqrt(oklab(a, m).zip(oklab(b, m)).sumOf { (x, y) -> (x - y).pow(2) })

    private fun Palette.states() = listOf("지연" to late, "진행" to active, "완료" to done, "대기" to wait)

    @Test fun textIsReadable() {
        for (dark in listOf(true, false)) for (safe in listOf(true, false)) {
            val card = if (dark) Color(0xFF19222A) else Color.White
            val p = palette(dark, safe)
            p.states().forEach { (name, c) -> assertTrue("$name dark=$dark safe=$safe ${contrast(c, card)}", contrast(c, card) >= 4.5) }
            assertTrue("주의", contrast(p.onWarn, p.warn) >= 7)
        }
    }

    @Test fun safeColorsStayApartForEveryVision() {
        for (dark in listOf(true, false)) {
            val list = palette(dark, safe = true).states()
            for ((vision, m) in visions) for (i in list.indices) for (j in i + 1 until list.size) {
                val d = distance(list[i].second, list[j].second, m)
                assertTrue("$vision dark=$dark ${list[i].first}-${list[j].first} $d", d >= 9.5)
            }
        }
    }
}
