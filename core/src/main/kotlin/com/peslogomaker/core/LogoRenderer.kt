package com.peslogomaker.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Tamaños pedidos y límites de color de cada uno. */
object LogoSizes {
    val ALL = listOf(512, 256, 128, 64, 32, 16)

    /** Estiramiento horizontal típico del HUD de PES 5 en pantalla ancha. */
    const val STRETCH_16_9 = 4.0 / 3.0
    const val STRETCH_16_10 = 1.2

    /**
     * Tope de colores de cada tamaño.
     *  - 64x64: emblema de PES Fan Editor, 128 colores (o 16 si se pide 16).
     *  - 32x32 y 16x16: logo de competición (32x32) y miniatura, 16 colores.
     *  - 128, 256 y 512: sin slot en el option file de PES 5; usan lo que pidas (16, 128 o 256).
     */
    fun colorLimit(size: Int, requested: Int): Int = when {
        size <= 32 -> min(16, requested)
        size == 64 -> min(128, requested)
        else -> requested
    }

    /** Máximo que puede acercarse cada borde al centro en la barra de Centrado: un cuarto del lado (el logo queda a la mitad). */
    fun maxInset(size: Int): Int = size / 4

    /** Dónde encaja cada tamaño en PES Fan Editor 5. */
    fun usage(size: Int): String = when (size) {
        64 -> "Emblema: PES Fan Editor (PNG indexado 64x64, máx. 128 colores, o 16)"
        32 -> "Logo de competición: PES Fan Editor (PNG indexado 32x32, máx. 16 colores)"
        16 -> "Miniatura 16x16, 16 colores (PES Fan Editor no la importa)"
        else -> "Sin slot en el option file de PES 5. PNG indexado para otros usos"
    }
}

object LogoRenderer {

    /**
     * Genera el logo cuadrado de [size] x [size] a partir de [src].
     *
     * La imagen nunca se estira: se escala con la misma proporción en ambos ejes y el sobrante queda transparente
     * (o se recorta si [LogoSettings.fill]). Si [LogoSettings.hudStretch] > 1, el contenido se estrecha
     * horizontalmente por ese factor para que, al estirarlo el HUD, se vea con su proporción original.
     */
    fun render(
        src: ArgbImage,
        size: Int,
        settings: LogoSettings,
        colorLimit: Int? = null,
        softAlpha: Boolean = true,
    ): RenderedLogo {
        require(size in 1..2048)
        val prepared = if (settings.removeBackground) removeBackground(src, settings.backgroundTolerance) else src
        val crop = if (settings.trim) opaqueBounds(prepared) else intArrayOf(0, 0, prepared.width, prepared.height)
        var cx = crop[0]
        var cy = crop[1]
        var cw = crop[2]
        var ch = crop[3]

        // Margen en % más los píxeles que el usuario acerca el logo a su centro; nunca deja menos de 1 px de logo.
        val margin = ((size * settings.marginPercent / 100.0).roundToInt() + settings.insetPx).coerceAtMost((size - 1) / 2)
        val inner = max(1, size - 2 * margin)
        val k = settings.hudStretch

        var dw: Int
        var dh: Int
        if (settings.fill) {
            // Se recorta el origen a proporción k (así, estirado k veces, el cuadrado queda sin deformar).
            val aspect = cw.toDouble() / ch
            if (aspect > k) {
                val nw = max(1, (ch * k).roundToInt())
                cx += (cw - nw) / 2
                cw = nw
            } else {
                val nh = max(1, (cw / k).roundToInt())
                cy += (ch - nh) / 2
                ch = nh
            }
            dw = inner
            dh = inner
        } else {
            // Proporción del contenido dentro de la textura: la del origen dividida por el estiramiento del HUD.
            val ta = (cw.toDouble() / ch) / k
            if (ta >= 1.0) {
                dw = inner
                dh = max(1, (inner / ta).roundToInt())
            } else {
                dh = inner
                dw = max(1, (inner * ta).roundToInt())
            }
            // Si el sobrante es impar no cabe centrado en píxeles enteros y el logo quedaba 1 px a la izquierda o
            // arriba. Se ajusta el lado corto en 1 px (como mucho) para que el sobrante sea par.
            dw = matchParity(dw, size, inner)
            dh = matchParity(dh, size, inner)
        }

        val scaled = Resampler.resize(src = prepared, sx = cx, sy = cy, sw = cw, sh = ch, dw = dw, dh = dh, filter = settings.filter)
        val canvas = IntArray(size * size)
        val ox = (size - dw) / 2
        val oy = (size - dh) / 2
        for (y in 0 until dh) {
            System.arraycopy(scaled.pixels, y * dw, canvas, (oy + y) * size + ox, dw)
        }

        val limit = colorLimit ?: LogoSizes.colorLimit(size, settings.colors)
        // Escudos y logos del juego llevan alfa por entrada (bordes suaves); los bancos .flg de PES6 RECOMP
        // usan transparencia binaria (softAlpha = false).
        val pasosAlfa = if (!softAlpha) 0 else if (limit <= 16) 4 else if (limit <= 128) 6 else 0
        val indexed = Quantizer.quantize(ArgbImage(size, size, canvas), limit, settings.dither, pasosAlfa)
        return RenderedLogo(size, indexed, indexed.toArgb(), limit)
    }

    /** Devuelve [d] o [d] ± 1 con la misma paridad que [size], sin pasar de [inner] ni bajar de 1. */
    private fun matchParity(d: Int, size: Int, inner: Int): Int = when {
        (size - d) % 2 == 0 -> d
        d < inner -> d + 1
        else -> max(1, d - 1)
    }

    /** Caja (x, y, ancho, alto) de los píxeles con alpha > 16. Si no hay ninguno, toda la imagen. */
    fun opaqueBounds(img: ArgbImage): IntArray {
        var minX = img.width
        var minY = img.height
        var maxX = -1
        var maxY = -1
        for (y in 0 until img.height) {
            for (x in 0 until img.width) {
                if ((img.pixels[y * img.width + x] ushr 24) > 16) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX < 0) intArrayOf(0, 0, img.width, img.height)
        else intArrayOf(minX, minY, maxX - minX + 1, maxY - minY + 1)
    }

    /**
     * Borra el fondo liso: desde los bordes se propaga a los píxeles cuyo color está a menos de [tolerance] (0..100)
     * del color de la esquina superior izquierda. Lo que quede encerrado por el logo no se toca.
     */
    fun removeBackground(img: ArgbImage, tolerance: Int): ArgbImage {
        val w = img.width
        val h = img.height
        val ref = img.pixels[0]
        if ((ref ushr 24) < 128) return img
        val rr = (ref shr 16) and 0xFF
        val rg = (ref shr 8) and 0xFF
        val rb = ref and 0xFF
        val maxDist = tolerance.coerceIn(0, 100) * 4.41 // 441 = distancia RGB máxima
        val maxD2 = maxDist * maxDist

        fun matches(p: Int): Boolean {
            if ((p ushr 24) < 128) return true
            val dr = ((p shr 16) and 0xFF) - rr
            val dg = ((p shr 8) and 0xFF) - rg
            val db = (p and 0xFF) - rb
            return (dr * dr + dg * dg + db * db) <= maxD2
        }

        val out = img.pixels.copyOf()
        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0
        fun push(x: Int, y: Int) {
            val i = y * w + x
            if (!visited[i] && matches(img.pixels[i])) {
                visited[i] = true
                queue[tail++] = i
            }
        }
        for (x in 0 until w) { push(x, 0); push(x, h - 1) }
        for (y in 0 until h) { push(0, y); push(w - 1, y) }
        while (head < tail) {
            val i = queue[head++]
            out[i] = 0
            val x = i % w
            val y = i / w
            if (x > 0) push(x - 1, y)
            if (x < w - 1) push(x + 1, y)
            if (y > 0) push(x, y - 1)
            if (y < h - 1) push(x, y + 1)
        }
        return ArgbImage(w, h, out)
    }
}
