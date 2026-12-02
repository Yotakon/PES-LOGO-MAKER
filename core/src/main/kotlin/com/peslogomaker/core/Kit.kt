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

    private val BAYER4 = arrayOf(
        intArrayOf(0, 8, 2, 10),
        intArrayOf(12, 4, 14, 6),
        intArrayOf(3, 11, 1, 9),
        intArrayOf(15, 7, 13, 5),
    )
}
