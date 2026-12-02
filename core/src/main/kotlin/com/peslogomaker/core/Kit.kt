package com.peslogomaker.core

/**
 * Atlas de kit de PES 2011 PSP (512x256) y utilidades para llevar un kit a ese formato.
 *
 * Las celdas estan medidas sobre las texturas del juego y las UV reales de partido
 * (herramienta `kitserver11/tools/atlas_kit.py` y `kitserver11/docs/atlas_kit.json`):
 *
 *     +---------------------+------------------+
 *     | camiseta            | mangas           |
 *     | (delantera+trasera) |                  |
 *     +---------------------+------------------+
 *     | pantalon            | medias           |
 *     +---------------------+------------------+
 *
 * Fronteras: x = 303, y = 143. Los kits de PC de PES 2011 (1024x512) usan las
 * mismas celdas al doble, asi que basta con reducirlos; si el kit viene de otra
 * plantilla no encajara.
 */
object KitAtlas {
    const val WIDTH = 512
    const val HEIGHT = 256

    /** Region del atlas en pixeles: [x0, x1) x [y0, y1). */
    data class Celda(val nombre: String, val x0: Int, val y0: Int, val x1: Int, val y1: Int)

    val CELDAS: List<Celda> = listOf(
        Celda("camiseta", 0, 0, 303, 143),
        Celda("mangas", 303, 0, 512, 143),
        Celda("pantalon", 0, 143, 303, 256),
        Celda("medias", 303, 143, 512, 256),
    )

    /** true si el tamano es el del atlas (o el doble, que es la plantilla de PC). */
    fun tamanoCompatible(w: Int, h: Int): Boolean =
        (w == WIDTH && h == HEIGHT) || (w == WIDTH * 2 && h == HEIGHT * 2)
}

/**
 * Procesa un kit para PES 2011 PSP: lo lleva a 512x256 y le aplica la mascara de
 * arrugas (el "kit blanco" del juego) multiplicando, como en Photoshop.
 */
object KitProcessor {

    /** Un kit de cualquier tamano -> atlas 512x256. */
    fun aAtlas(kit: ArgbImage, filter: ResizeFilter = ResizeFilter.BICUBIC): ArgbImage =
        if (kit.width == KitAtlas.WIDTH && kit.height == KitAtlas.HEIGHT) kit
        else Resampler.resize(kit, 0, 0, kit.width, kit.height, KitAtlas.WIDTH, KitAtlas.HEIGHT, filter)

    /**
     * Multiplica [kit] por la luminancia de [mascara] (mascara/255, elevada a [fuerza]).
     * La mascara se reescala al tamano del kit si hace falta. [dither] anade un tramado
     * ordenado de 1 nivel para que la cuantizacion posterior no saque bandas.
     */
    fun arrugas(kit: ArgbImage, mascara: ArgbImage, fuerza: Double = 1.0, dither: Boolean = false): ArgbImage {
        val m = if (mascara.width != kit.width || mascara.height != kit.height)
            Resampler.resize(mascara, 0, 0, mascara.width, mascara.height, kit.width, kit.height, ResizeFilter.BILINEAR)
        else mascara
        val out = IntArray(kit.pixels.size)
        for (i in out.indices) {
            val p = kit.pixels[i]
            val a = p ushr 24
            val mm = m.pixels[i]
            val lum = (((mm shr 16) and 0xFF) * 299 + ((mm shr 8) and 0xFF) * 587 + (mm and 0xFF) * 114) / 1000
            var f = Math.pow(lum / 255.0, fuerza)
            if (dither) {
                val x = i % kit.width
                val y = i / kit.width
                f += (BAYER4[y and 3][x and 3] / 16.0 - 0.5) * 1.5 / 255.0
            }
            val r = ((((p shr 16) and 0xFF) * f).toInt()).coerceIn(0, 255)
            val g = ((((p shr 8) and 0xFF) * f).toInt()).coerceIn(0, 255)
            val b = (((p and 0xFF) * f).toInt()).coerceIn(0, 255)
            out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return ArgbImage(kit.width, kit.height, out)
    }

    /**
     * Convierte un kit blanco (con las arrugas) en mascara: luminancia, normalizada por celda
     * y con [detalle] px de paso alto (0 = tal cual). Es la capa que se multiplica.
     */
    fun mascaraDesdeBlanco(blanco: ArgbImage, detalle: Int = 0, clamp: Int = 26): ArgbImage {
        val g = aAtlas(blanco, ResizeFilter.BILINEAR)
        val lum = IntArray(g.pixels.size)
        for (i in lum.indices) {
            val p = g.pixels[i]
            lum[i] = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        }
        var m = ArgbImage(g.width, g.height, lum.map { (0xFF shl 24) or (it shl 16) or (it shl 8) or it }.toIntArray())
        m = normalizarCeldas(m)
        if (detalle > 0) m = pasoAlto(m, detalle, clamp)
        return m
    }

    /** Paso alto de [radio] px: deja las arrugas finas y quita el color/manchas grandes. */
    fun pasoAlto(mask: ArgbImage, radio: Int, clamp: Int = 26): ArgbImage {
        val w = mask.width
        val h = mask.height
        val lum = IntArray(w * h)
        for (i in lum.indices) lum[i] = mask.pixels[i] and 0xFF
        val blur = boxBlur(lum, w, h, radio)
        val out = IntArray(w * h)
        for (i in out.indices) {
            val v = (255.0 + 3.0 * (lum[i] - blur[i])).toInt().coerceIn(255 - clamp, 255)
            out[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return ArgbImage(w, h, out)
    }

    /** Escala cada celda del atlas para que su media sea [objetivo] (una mascara no oscurece de mas). */
    fun normalizarCeldas(mask: ArgbImage, objetivo: Int = 255): ArgbImage {
        val out = mask.pixels.copyOf()
        for (c in KitAtlas.CELDAS) {
            val x1 = c.x1.coerceAtMost(mask.width)
            val y1 = c.y1.coerceAtMost(mask.height)
            var suma = 0L
            var n = 0
            for (y in c.y0 until y1) for (x in c.x0 until x1) {
                suma += out[y * mask.width + x] and 0xFF
                n++
            }
            if (n == 0) continue
            val f = objetivo.toDouble() / (suma.toDouble() / n)
            for (y in c.y0 until y1) for (x in c.x0 until x1) {
                val i = y * mask.width + x
                val v = ((out[i] and 0xFF) * f).toInt().coerceIn(0, 255)
                out[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        return ArgbImage(mask.width, mask.height, out)
    }

    /** Desenfoque de caja separable (dos pasadas) sobre un canal de 8 bits. */
    private fun boxBlur(src: IntArray, w: Int, h: Int, radio: Int): IntArray {
        val r = radio.coerceAtLeast(1)
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            var suma = 0
            val base = y * w
            for (x in -r..r) suma += src[base + x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[base + x] = suma / (2 * r + 1)
                suma -= src[base + (x - r).coerceIn(0, w - 1)]
                suma += src[base + (x + r + 1).coerceIn(0, w - 1)]
            }
        }
        for (x in 0 until w) {
            var suma = 0
            for (y in -r..r) suma += tmp[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = suma / (2 * r + 1)
                suma -= tmp[(y - r).coerceIn(0, h - 1) * w + x]
                suma += tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
            }
        }
        return out
    }

    private val BAYER4 = arrayOf(
        intArrayOf(0, 8, 2, 10),
        intArrayOf(12, 4, 14, 6),
        intArrayOf(3, 11, 1, 9),
        intArrayOf(15, 7, 13, 5),
    )
}
