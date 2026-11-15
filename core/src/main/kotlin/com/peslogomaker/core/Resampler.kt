package com.peslogomaker.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Reescalado separable (bicúbico Catmull-Rom o bilineal, con el radio ampliado al reducir para promediar toda el área) sobre
 * canales premultiplicados, para que los bordes transparentes no tiñan el color.
 */
object Resampler {

    /** Radio del filtro en píxeles de destino. */
    private fun radius(filter: ResizeFilter) = if (filter == ResizeFilter.BICUBIC) 2.0 else 1.0

    /**
     * Peso de un píxel a distancia [x] del centro.
     * Bicúbico: Catmull-Rom (B=0, C=0,5), más nítido y con poco rebote en los bordes (los valores se acotan al final).
     * Bilineal: triangular.
     */
    private fun weight(filter: ResizeFilter, x: Double): Double {
        val a = abs(x)
        return when (filter) {
            ResizeFilter.BILINEAR -> if (a < 1.0) 1.0 - a else 0.0
            ResizeFilter.BICUBIC -> when {
                a < 1.0 -> 1.5 * a * a * a - 2.5 * a * a + 1.0
                a < 2.0 -> -0.5 * a * a * a + 2.5 * a * a - 4.0 * a + 2.0
                else -> 0.0
            }
        }
    }

    private class Taps(val count: IntArray, val offset: IntArray, val weights: FloatArray)

    /** Pesos de un eje: para cada destino, qué píxeles de origen (dentro de [0, srcLen)) y con qué peso. */
    private fun taps(srcLen: Int, dstLen: Int, filter: ResizeFilter): Taps {
        val scale = srcLen.toDouble() / dstLen
        val support = radius(filter) * max(1.0, scale)
        val stretch = max(1.0, scale)
        val count = IntArray(dstLen)
        val offset = IntArray(dstLen)
        val list = ArrayList<Float>(dstLen * (2 * ceil(support).toInt() + 2))
        for (i in 0 until dstLen) {
            val center = (i + 0.5) * scale - 0.5
            val lo = floor(center - support).toInt()
            val hi = ceil(center + support).toInt()
            val ws = ArrayList<Pair<Int, Double>>()
            var sum = 0.0
            for (x in lo..hi) {
                val w = weight(filter, (x - center) / stretch)
                if (w == 0.0) continue
                val cx = x.coerceIn(0, srcLen - 1)
                ws.add(cx to w)
                sum += w
            }
            if (ws.isEmpty()) ws.add(center.roundToInt().coerceIn(0, srcLen - 1) to 1.0).also { sum = 1.0 }
            offset[i] = list.size
            count[i] = ws.size
            // Se guarda (índice, peso) intercalado; los índices caben exactos en Float (< 2^24).
            for ((cx, w) in ws) {
                list.add(cx.toFloat())
                list.add((w / sum).toFloat())
            }
        }
        return Taps(count, offset, list.toFloatArray())
    }

    /**
     * Reescala la región (sx, sy, sw, sh) de [src] a dw x dh.
     */
    fun resize(src: ArgbImage, sx: Int, sy: Int, sw: Int, sh: Int, dw: Int, dh: Int, filter: ResizeFilter = ResizeFilter.BICUBIC): ArgbImage {
        require(sx >= 0 && sy >= 0 && sw > 0 && sh > 0 && sx + sw <= src.width && sy + sh <= src.height) {
            "Región fuera de la imagen"
        }
        require(dw > 0 && dh > 0)
        val tx = taps(sw, dw, filter)
        val ty = taps(sh, dh, filter)

        // Pasada horizontal: sh filas x dw columnas x 4 canales (a, r*a, g*a, b*a) en 0..255.
        val tmp = FloatArray(sh * dw * 4)
        for (y in 0 until sh) {
            val rowBase = (sy + y) * src.width + sx
            for (dx in 0 until dw) {
                var a = 0f
                var r = 0f
                var g = 0f
                var b = 0f
                val o = tx.offset[dx]
                for (t in 0 until tx.count[dx]) {
                    val px = src.pixels[rowBase + tx.weights[o + 2 * t].toInt()]
                    val w = tx.weights[o + 2 * t + 1]
                    val pa = (px ushr 24) and 0xFF
                    if (pa == 0) continue
                    val wa = w * pa
                    a += wa
                    r += wa * ((px shr 16) and 0xFF) / 255f
                    g += wa * ((px shr 8) and 0xFF) / 255f
                    b += wa * (px and 0xFF) / 255f
                }
                val i = (y * dw + dx) * 4
                tmp[i] = a
                tmp[i + 1] = r
                tmp[i + 2] = g
                tmp[i + 3] = b
            }
        }

        // Pasada vertical y paso a ARGB sin premultiplicar.
        val out = IntArray(dw * dh)
        for (dy in 0 until dh) {
            val o = ty.offset[dy]
            for (dx in 0 until dw) {
                var a = 0f
                var r = 0f
                var g = 0f
                var b = 0f
                for (t in 0 until ty.count[dy]) {
                    val row = ty.weights[o + 2 * t].toInt()
                    val w = ty.weights[o + 2 * t + 1]
                    val i = (row * dw + dx) * 4
                    a += w * tmp[i]
                    r += w * tmp[i + 1]
                    g += w * tmp[i + 2]
                    b += w * tmp[i + 3]
                }
                val ai = a.roundToInt().coerceIn(0, 255)
                out[dy * dw + dx] = if (ai <= 0 || a <= 0f) {
                    0
                } else {
                    // r, g, b = suma de (alpha * color01); color255 = 255 * r / a.
                    val k = 255f / a
                    val ri = (r * k).roundToInt().coerceIn(0, 255)
                    val gi = (g * k).roundToInt().coerceIn(0, 255)
                    val bi = (b * k).roundToInt().coerceIn(0, 255)
                    (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
                }
            }
        }
        return ArgbImage(dw, dh, out)
    }
}
