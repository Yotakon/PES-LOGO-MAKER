package com.peslogomaker.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** De dónde salen los colores de la app. */
enum class ThemeMode {
    /** Material You: colores del móvil (fondo de pantalla y tema del sistema). Requiere Android 12 o superior. */
    DYNAMIC,

    /** Un color sólido elegido de la lista. */
    SOLID,
}

class SolidColor(val name: String, val color: Color)

/** Colores del arcoíris disponibles en modo sólido. El primero es el rojo con el que nació la app. */
val RainbowColors = listOf(
    SolidColor("Rojo", Color(0xFFB71C1C)),
    SolidColor("Naranja", Color(0xFFE65100)),
    SolidColor("Amarillo", Color(0xFFF9A825)),
    SolidColor("Verde", Color(0xFF2E7D32)),
    SolidColor("Celeste", Color(0xFF00ACC1)),
    SolidColor("Azul", Color(0xFF1565C0)),
    SolidColor("Violeta", Color(0xFF6A1B9A)),
)

private val LightBase = Color(0xFFFFFFFF)
private val DarkBase = Color(0xFF141218)

private val DarkText = Color(0xFF1C1B1F)

/** Blanco o casi negro, el que tenga más contraste (WCAG) sobre [color]. */
private fun on(color: Color): Color =
    if (contrast(Color.White, color) >= contrast(DarkText, color)) Color.White else DarkText

private fun contrast(a: Color, b: Color): Float {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

private fun relativeLuminance(c: Color): Float {
    fun lin(v: Float): Float = if (v <= 0.03928f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    return 0.2126f * lin(c.red) + 0.7152f * lin(c.green) + 0.0722f * lin(c.blue)
}

/**
 * Esquema de color a partir de un solo color [seed]. Los fondos y tarjetas se tiñen un poco del color para que el
 * tema se note, y los textos eligen blanco o negro según el contraste.
 */
fun solidColorScheme(seed: Color, dark: Boolean): ColorScheme =
    if (dark) {
        val primary = lerp(seed, Color.White, 0.40f)
        val container = lerp(Color.Black, seed, 0.45f)
        val bg = lerp(DarkBase, seed, 0.06f)
        darkColorScheme(
            primary = primary,
            onPrimary = on(primary),
            primaryContainer = container,
            onPrimaryContainer = lerp(Color.White, seed, 0.2f),
            secondary = primary,
            onSecondary = on(primary),
            secondaryContainer = container,
            onSecondaryContainer = lerp(Color.White, seed, 0.2f),
            background = bg,
            onBackground = Color(0xFFE6E1E5),
            surface = bg,
            onSurface = Color(0xFFE6E1E5),
            surfaceVariant = lerp(DarkBase, seed, 0.18f),
            onSurfaceVariant = Color(0xFFCAC4D0),
            outline = Color(0xFF938F99),
            error = Color(0xFFF2B8B5),
        )
    } else {
        val container = lerp(LightBase, seed, 0.25f)
        val bg = lerp(LightBase, seed, 0.04f)
        lightColorScheme(
            primary = seed,
            onPrimary = on(seed),
            primaryContainer = container,
            onPrimaryContainer = lerp(Color.Black, seed, 0.45f),
            secondary = seed,
            onSecondary = on(seed),
            secondaryContainer = container,
            onSecondaryContainer = lerp(Color.Black, seed, 0.45f),
            background = bg,
            onBackground = Color(0xFF1C1B1F),
            surface = bg,
            onSurface = Color(0xFF1C1B1F),
            surfaceVariant = lerp(LightBase, seed, 0.14f),
            onSurfaceVariant = Color(0xFF49454F),
            outline = Color(0xFF79747E),
            error = Color(0xFFB3261E),
        )
    }
