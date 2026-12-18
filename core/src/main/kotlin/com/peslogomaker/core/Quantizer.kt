package com.peslogomaker.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Paleta compartida por varios logos (P6PAK de escudos/banderas): índice 0 transparente, 1..N colores. */
class SharedQuantization(val colors: IntArray) {
    private val cache = HashMap<Int, Int>()

    /** Índices 8bpp de [image] usando [colors]; alpha < 128 es el índice 0. */
    fun indices(image: ArgbImage): ByteArray {
        val out = ByteArray(image.pixels.size)
        for (i in out.indices) {
            val px = image.pixels[i]
            if ((px ushr 24) < 128) {
                out[i] = 0
            } else {
                val rgb = px and 0xFFFFFF
                out[i] = (cache.getOrPut(rgb) { Quantizer.mapColor(colors, rgb) + 1 }).toByte()
            }
        }
        return out
    }
}

/**
 * Reduce una imagen ARGB a una paleta de como máximo N colores (corte por mediana ponderado por población).
 * Transparencia binaria: alpha < 128 es transparente y ocupa el índice 0 solo si hay píxeles transparentes.
 * Es lo que admite el formato de emblemas y logos de PES.
 */
object Quantizer {

    private const val ALPHA_CUTOFF = 128

    // Pesos de percepción aproximados por canal (R, G, B) para elegir ejes de corte y color más cercano.
    private const val WR = 3
    private const val WG = 4
    private const val WB = 2

    /**
     * Cuantiza varias imágenes juntas a una sola paleta de hasta [maxColors] colores opacos (sin contar el
     * índice 0 transparente). Es lo que comparten banderas y escudos dentro de cada banco .flg de la PSP.
     */
    fun quantizeShared(images: List<ArgbImage>, maxColors: Int = 255): SharedQuantization {
        require(maxColors in 1..255)
        val hist = HashMap<Int, Int>()
        for (img in images) {
            for (p in img.pixels) {
                if ((p ushr 24) >= ALPHA_CUTOFF) {
                    val c = p and 0xFFFFFF
                    hist[c] = (hist[c] ?: 0) + 1
                }
            }
        }
        if (hist.isEmpty()) return SharedQuantization(IntArray(0))
        val colorArr = hist.keys.toIntArray()
        val countArr = IntArray(colorArr.size) { hist[colorArr[it]]!! }
        val colors = if (colorArr.size <= maxColors) {
            colorArr.indices.sortedByDescending { countArr[it] }.map { colorArr[it] }.toIntArray()
        } else {
            refine(colorArr, countArr, medianCut(colorArr, countArr, maxColors))
        }
        return SharedQuantization(colors)
    }

    internal fun mapColor(colors: IntArray, rgb: Int): Int =
        nearest(colors, 0, (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)

    fun quantize(img: ArgbImage, maxColors: Int, dither: Boolean, alphaSteps: Int = 0): IndexedImage {
        require(maxColors in 2..256)
        // Si la imagen tiene alfa parcial y se piden pasos de alfa, se cuantiza color y alfa juntos (bordes suaves).
        if (alphaSteps >= 2 && hasPartialAlpha(img)) return quantizeAlpha(img, maxColors, alphaSteps)
        val n = img.pixels.size
        var transparent = 0
        for (p in img.pixels) if ((p ushr 24) < ALPHA_CUTOFF) transparent++
        val hasTransparent = transparent > 0
        val limit = maxColors - if (hasTransparent) 1 else 0

        if (transparent == n) {
            return IndexedImage(img.width, img.height, intArrayOf(0), 0, ByteArray(n))
        }

        // Histograma exacto de colores opacos.
        val opaque = IntArray(n - transparent)
        var k = 0
        for (p in img.pixels) if ((p ushr 24) >= ALPHA_CUTOFF) opaque[k++] = p and 0xFFFFFF
        opaque.sort()
        val colors = ArrayList<Int>()
        val counts = ArrayList<Int>()
        var i = 0
        while (i < opaque.size) {
            var j = i
            while (j < opaque.size && opaque[j] == opaque[i]) j++
            colors.add(opaque[i])
            counts.add(j - i)
            i = j
        }
        val colorArr = colors.toIntArray()
        val countArr = counts.toIntArray()

        val colorPalette: IntArray = if (colorArr.size <= limit) {
            // Cabe exacto: más frecuentes primero.
            colorArr.indices.sortedByDescending { countArr[it] }.map { colorArr[it] }.toIntArray()
        } else {
            refine(colorArr, countArr, medianCut(colorArr, countArr, limit))
        }

        val palette = if (hasTransparent) intArrayOf(0) + colorPalette else colorPalette
        val offset = if (hasTransparent) 1 else 0
        val indices = ByteArray(n)

        if (dither) {
            ditherMap(img, palette, offset, indices)
        } else {
            val cache = HashMap<Int, Int>()
            for (p in 0 until n) {
                val px = img.pixels[p]
                if ((px ushr 24) < ALPHA_CUTOFF) {
                    indices[p] = 0
                } else {
                    val rgb = px and 0xFFFFFF
                    val idx = cache.getOrPut(rgb) { nearest(palette, offset, (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF) }
                    indices[p] = idx.toByte()
                }
            }
        }
        return IndexedImage(img.width, img.height, palette, if (hasTransparent) 0 else -1, indices)
    }

    /** true si hay algún píxel con alfa entre 1 y 254. */
    private fun hasPartialAlpha(img: ArgbImage): Boolean {
        for (p in img.pixels) {
            val a = p ushr 24
            if (a in 1..254) return true
        }
        return false
    }

    /** Alfa cuantizado a [steps] niveles (0 = transparente, 1..steps). */
    private fun nivelAlfa(a: Int, steps: Int): Int =
        if (a <= 0) 0 else ((a * steps + 254) / 255).coerceIn(1, steps)

    private fun alfaDeNivel(k: Int, steps: Int): Int = if (k <= 0) 0 else (k * 255) / steps

    /**
     * Cuantiza color y alfa a la vez: la paleta lleva entradas (color, alfa) y el borde conserva el degradado.
     * Con 128 colores y 6 pasos de alfa caben ~20 colores; si la imagen usa menos colores, caben todos.
     */
    private fun quantizeAlpha(img: ArgbImage, maxColors: Int, steps: Int): IndexedImage {
        val n = img.pixels.size
        val transparente = img.pixels.any { (it ushr 24) == 0 }
        val reserva = if (transparente) 1 else 0
        val cupo = maxColors - reserva

        // Histograma de (rgb, nivel de alfa).
        val hist = LinkedHashMap<Long, Int>()
        for (p in img.pixels) {
            val a = p ushr 24
            if (a == 0) continue
            val key = ((p and 0xFFFFFF).toLong() shl 8) or nivelAlfa(a, steps).toLong()
            hist[key] = (hist[key] ?: 0) + 1
        }

        // Colores (sin alfa) y su población.
        val rgbHist = LinkedHashMap<Int, Int>()
        for ((key, c) in hist) {
            val rgb = (key shr 8).toInt()
            rgbHist[rgb] = (rgbHist[rgb] ?: 0) + c
        }
        var colores: IntArray
        if (rgbHist.size <= cupo) {
            colores = rgbHist.keys.toIntArray()
        } else {
            // Si no caben todos los colores, se reduce dejando un cuarto del cupo para los bordes.
            val cMax = maxOf(2, cupo - cupo / 4)
            val keys = rgbHist.keys.toIntArray()
            val counts = IntArray(keys.size) { rgbHist[keys[it]]!! }
            colores = if (keys.size <= cMax) keys else refine(keys, counts, medianCut(keys, counts, cMax))
        }

        // Mapa rgb -> color de la paleta.
        val colorDe = HashMap<Int, Int>()
        for ((i, c) in colores.withIndex()) colorDe[c] = i
        val colorIdx = IntArray(n) { -1 }
        val nivel = IntArray(n) { 0 }
        val cache = HashMap<Int, Int>()
        for (i in 0 until n) {
            val p = img.pixels[i]
            val a = p ushr 24
            if (a == 0) continue
            nivel[i] = nivelAlfa(a, steps)
            val rgb = p and 0xFFFFFF
            colorIdx[i] = cache.getOrPut(rgb) {
                colorDe[rgb] ?: nearest(colores, 0, (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
            }
        }

        // Pares (color, nivel) usados. Primero entran todos los colores sólidos (nivel máximo) y después,
        // con lo que sobre, los pares del borde por frecuencia: así no se pierde un color por un tono de alfa.
        val solidos = LinkedHashMap<Long, Int>()
        val bordes = LinkedHashMap<Long, Int>()
        for (i in 0 until n) {
            if (img.pixels[i] ushr 24 == 0) continue
            val key = (colorIdx[i].toLong() shl 8) or nivel[i].toLong()
            if (nivel[i] >= steps) solidos[key] = (solidos[key] ?: 0) + 1 else bordes[key] = (bordes[key] ?: 0) + 1
        }
        val usados = ArrayList<Long>(cupo)
        usados += solidos.entries.sortedByDescending { it.value }.map { it.key }.take(cupo)
        val resto = cupo - usados.size
        if (resto > 0) usados += bordes.entries.sortedByDescending { it.value }.map { it.key }.take(resto)
        val indice = HashMap<Long, Int>()
        for ((i, key) in usados.withIndex()) indice[key] = reserva + i

        val paleta = IntArray(maxColors)
        val alfas = IntArray(maxColors) { 255 }
        if (transparente) alfas[0] = 0
        for ((i, key) in usados.withIndex()) {
            val color = colores[(key shr 8).toInt()]
            val k = (key and 0xFF).toInt()
            paleta[reserva + i] = color
            alfas[reserva + i] = alfaDeNivel(k, steps)
        }
        val salida = ByteArray(n)
        for (i in 0 until n) {
            if (img.pixels[i] ushr 24 == 0) { salida[i] = 0; continue }
            val key = (colorIdx[i].toLong() shl 8) or nivel[i].toLong()
            val idx = indice[key] ?: indice[usados.minByOrNull { otro ->
                val c1 = colores[(key shr 8).toInt()]
                val c2 = colores[(otro shr 8).toInt()]
                val d = WR * sq(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF)) +
                    WG * sq(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF)) +
                    WB * sq((c1 and 0xFF) - (c2 and 0xFF)) +
                    1000 * sq((key and 0xFF).toInt() - (otro and 0xFF).toInt())
                d
            }!!]!!
            salida[i] = idx.toByte()
        }
        val usadas = reserva + usados.size
        return IndexedImage(img.width, img.height, paleta.copyOf(usadas), if (transparente) 0 else -1,
            salida, alfas.copyOf(usadas))
    }

    private fun sq(v: Int) = v * v

    private fun nearest(palette: IntArray, from: Int, r: Int, g: Int, b: Int): Int {
        var best = from
        var bestD = Int.MAX_VALUE
        for (idx in from until palette.size) {
            val c = palette[idx]
            val dr = ((c shr 16) and 0xFF) - r
            val dg = ((c shr 8) and 0xFF) - g
            val db = (c and 0xFF) - b
            val d = WR * dr * dr + WG * dg * dg + WB * db * db
            if (d < bestD) {
                bestD = d
                best = idx
            }
        }
        return best
    }

    private fun ditherMap(img: ArgbImage, palette: IntArray, from: Int, out: ByteArray) {
        val w = img.width
        val h = img.height
        val err = Array(3) { FloatArray(w * h) }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val p = y * w + x
                val px = img.pixels[p]
                if ((px ushr 24) < ALPHA_CUTOFF) {
                    out[p] = 0
                    continue
                }
                val r = (((px shr 16) and 0xFF) + err[0][p]).roundToInt().coerceIn(0, 255)
                val g = (((px shr 8) and 0xFF) + err[1][p]).roundToInt().coerceIn(0, 255)
                val b = ((px and 0xFF) + err[2][p]).roundToInt().coerceIn(0, 255)
                val idx = nearest(palette, from, r, g, b)
                out[p] = idx.toByte()
                val c = palette[idx]
                val er = r - ((c shr 16) and 0xFF)
                val eg = g - ((c shr 8) and 0xFF)
                val eb = b - (c and 0xFF)
                fun spread(dx: Int, dy: Int, f: Float) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until w || ny !in 0 until h) return
                    val q = ny * w + nx
                    if ((img.pixels[q] ushr 24) < ALPHA_CUTOFF) return
                    err[0][q] += er * f
                    err[1][q] += eg * f
                    err[2][q] += eb * f
                }
                spread(1, 0, 7f / 16)
                spread(-1, 1, 3f / 16)
                spread(0, 1, 5f / 16)
                spread(1, 1, 1f / 16)
            }
        }
    }

    /**
     * Mejora la paleta del corte por mediana con iteraciones de k-means ponderado por población: cada color se
     * asigna a su entrada más cercana y cada entrada pasa a ser la media de los suyos. Baja el error de color,
     * sobre todo con pocos colores. El número de iteraciones se limita para no tardar con imágenes grandes.
     */
    private fun refine(colors: IntArray, counts: IntArray, start: IntArray): IntArray {
        val k = start.size
        val work = colors.size.toLong() * k
        val iterations = (60_000_000L / max(1L, work)).coerceIn(0L, KMEANS_ITERATIONS.toLong()).toInt()
        if (iterations == 0) return start
        val pr = IntArray(k) { (start[it] shr 16) and 0xFF }.let { a -> DoubleArray(k) { a[it].toDouble() } }
        val pg = DoubleArray(k) { ((start[it] shr 8) and 0xFF).toDouble() }
        val pb = DoubleArray(k) { (start[it] and 0xFF).toDouble() }
        val assign = IntArray(colors.size) { -1 }
        repeat(iterations) {
            val sr = DoubleArray(k); val sg = DoubleArray(k); val sb = DoubleArray(k); val sw = DoubleArray(k)
            var changed = false
            for (i in colors.indices) {
                val c = colors[i]
                val r = ((c shr 16) and 0xFF).toDouble(); val g = ((c shr 8) and 0xFF).toDouble(); val b = (c and 0xFF).toDouble()
                var best = 0
                var bestD = Double.MAX_VALUE
                for (j in 0 until k) {
                    val dr = pr[j] - r; val dg = pg[j] - g; val db = pb[j] - b
                    val d = WR * dr * dr + WG * dg * dg + WB * db * db
                    if (d < bestD) { bestD = d; best = j }
                }
                if (assign[i] != best) { assign[i] = best; changed = true }
                val w = counts[i].toDouble()
                sr[best] += w * r; sg[best] += w * g; sb[best] += w * b; sw[best] += w
            }
            if (!changed) return@repeat
            for (j in 0 until k) if (sw[j] > 0) { pr[j] = sr[j] / sw[j]; pg[j] = sg[j] / sw[j]; pb[j] = sb[j] / sw[j] }
        }
        return IntArray(k) { (pr[it].roundToInt() shl 16) or (pg[it].roundToInt() shl 8) or pb[it].roundToInt() }
    }

    private const val KMEANS_ITERATIONS = 8

    private class Box(val idx: IntArray, var sse: Double = -1.0)

    private fun medianCut(colors: IntArray, counts: IntArray, target: Int): IntArray {
        val boxes = ArrayList<Box>()
        boxes.add(Box(IntArray(colors.size) { it }))
        boxes[0].sse = sse(boxes[0], colors, counts)
        while (boxes.size < target) {
            var pick = -1
            var best = 0.0
            for ((bi, b) in boxes.withIndex()) {
                if (b.idx.size > 1 && b.sse > best) {
                    best = b.sse
                    pick = bi
                }
            }
            if (pick < 0) break
            val box = boxes[pick]
            // Eje con mayor rango ponderado.
            var minR = 255; var maxR = 0; var minG = 255; var maxG = 0; var minB = 255; var maxB = 0
            for (ci in box.idx) {
                val c = colors[ci]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                minR = min(minR, r); maxR = max(maxR, r)
                minG = min(minG, g); maxG = max(maxG, g)
                minB = min(minB, b); maxB = max(maxB, b)
            }
            val rangeR = (maxR - minR) * WR
            val rangeG = (maxG - minG) * WG
            val rangeB = (maxB - minB) * WB
            val shift = when {
                rangeG >= rangeR && rangeG >= rangeB -> 8
                rangeR >= rangeB -> 16
                else -> 0
            }
            val sorted = box.idx.sortedBy { (colors[it] shr shift) and 0xFF }
            var total = 0L
            for (ci in sorted) total += counts[ci]
            var acc = 0L
            var cut = 1
            for (s in sorted.indices) {
                acc += counts[sorted[s]]
                if (acc * 2 >= total) {
                    cut = (s + 1).coerceIn(1, sorted.size - 1)
                    break
                }
            }
            val left = Box(sorted.subList(0, cut).toIntArray())
            val right = Box(sorted.subList(cut, sorted.size).toIntArray())
            left.sse = sse(left, colors, counts)
            right.sse = sse(right, colors, counts)
            boxes[pick] = left
            boxes.add(right)
        }
        return boxes.map { average(it, colors, counts) }.toIntArray()
    }

    private fun sse(box: Box, colors: IntArray, counts: IntArray): Double {
        if (box.idx.size < 2) return 0.0
        val mean = meanOf(box, colors, counts)
        var s = 0.0
        for (ci in box.idx) {
            val c = colors[ci]
            val dr = ((c shr 16) and 0xFF) - mean[0]
            val dg = ((c shr 8) and 0xFF) - mean[1]
            val db = (c and 0xFF) - mean[2]
            s += counts[ci] * (WR * dr * dr + WG * dg * dg + WB * db * db)
        }
        return s
    }

    private fun meanOf(box: Box, colors: IntArray, counts: IntArray): DoubleArray {
        var r = 0.0; var g = 0.0; var b = 0.0; var t = 0.0
        for (ci in box.idx) {
            val c = colors[ci]
            val w = counts[ci].toDouble()
            r += w * ((c shr 16) and 0xFF)
            g += w * ((c shr 8) and 0xFF)
            b += w * (c and 0xFF)
            t += w
        }
        return doubleArrayOf(r / t, g / t, b / t)
    }

    private fun average(box: Box, colors: IntArray, counts: IntArray): Int {
        val m = meanOf(box, colors, counts)
        return (m[0].roundToInt() shl 16) or (m[1].roundToInt() shl 8) or m[2].roundToInt()
    }
}
