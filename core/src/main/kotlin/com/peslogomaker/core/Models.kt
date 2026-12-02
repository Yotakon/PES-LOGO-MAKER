package com.peslogomaker.core

/** Imagen ARGB de 8 bits por canal, sin premultiplicar (igual que Bitmap.getPixels en Android). */
class ArgbImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0) { "Tamaño inválido: ${width}x$height" }
        require(pixels.size == width * height) { "Píxeles: ${pixels.size}, esperado ${width * height}" }
    }
}

/**
 * Imagen indexada lista para guardarse como PNG de paleta.
 *
 * @property palette colores 0xRRGGBB.
 * @property transparentIndex índice transparente (siempre 0 si hay transparencia) o -1 si no hay.
 */
class IndexedImage(
    val width: Int,
    val height: Int,
    val palette: IntArray,
    val transparentIndex: Int,
    val indices: ByteArray,
    /** Alfa de cada entrada de la paleta (0..255), o null si solo hay transparencia total en [transparentIndex]. */
    val alphas: IntArray? = null,
) {
    val colorCount: Int get() = palette.size

    /** Cuántos colores opacos distintos usa la paleta (sin contar el transparente). */
    val opaqueColors: Int get() = palette.size - if (transparentIndex >= 0) 1 else 0

    fun toArgb(): ArgbImage {
        val out = IntArray(indices.size)
        for (i in out.indices) {
            val idx = indices[i].toInt() and 0xFF
            if (idx == transparentIndex) {
                out[i] = 0
            } else {
                val a = alphas?.getOrNull(idx) ?: 255
                out[i] = (a shl 24) or palette[idx]
            }
        }
        return ArgbImage(width, height, out)
    }
}

/** Filtro con el que se reescala la imagen. */
enum class ResizeFilter {
    /** Catmull-Rom: bordes más nítidos. */
    BICUBIC,

    /** Triangular: más suave, bordes menos marcados. */
    BILINEAR,
}

/** Parámetros del logo. */
data class LogoSettings(
    /**
     * Estiramiento horizontal que el juego aplica al HUD. 1.0 = ninguno, 4/3 = pantalla 16:9 sobre un HUD pensado
     * para 4:3. El logo se estrecha por el inverso para que al estirarse en pantalla recupere su proporción.
     */
    val hudStretch: Double = 1.0,
    /** false: el logo entra entero con bordes transparentes. true: llena el cuadrado y recorta lo que sobre. */
    val fill: Boolean = false,
    /** Recorta los bordes transparentes antes de ajustar, para que el logo use todo el lienzo. */
    val trim: Boolean = true,
    /** Vuelve transparente el fondo liso que toca los bordes de la imagen. */
    val removeBackground: Boolean = false,
    /** 0..100. Cuánto se parece un píxel al color de fondo para borrarlo. */
    val backgroundTolerance: Int = 25,
    /** 0..25. Margen transparente alrededor, en % del lado. */
    val marginPercent: Int = 0,
    /** Máximo de colores pedido: 16, 128 o 256. Cada tamaño aplica además su propio tope. */
    val colors: Int = 128,
    val dither: Boolean = false,
    /** Filtro de reescalado. */
    val filter: ResizeFilter = ResizeFilter.BICUBIC,
    /**
     * Cuánto se acerca cada borde del logo a su centro, en píxeles del lienzo final (0 = sin cambio). El logo queda
     * más pequeño y centrado. Se suma al margen en %.
     */
    val insetPx: Int = 0,
) {
    init {
        require(hudStretch in 0.5..4.0) { "hudStretch fuera de rango: $hudStretch" }
        require(colors in 2..256) { "colors fuera de rango: $colors" }
        require(insetPx in 0..1024) { "insetPx fuera de rango: $insetPx" }
    }
}

/** Resultado de generar un tamaño. */
class RenderedLogo(
    val size: Int,
    val indexed: IndexedImage,
    /** Los píxeles tal como quedan en el PNG, para la vista previa. */
    val preview: ArgbImage,
    /** Tope de colores que se aplicó a este tamaño. */
    val colorLimit: Int,
)
