package com.peslogomaker.core

/**
 * El `config.txt` de un uniforme de Kitserver 6, con las mismas claves que lee el port
 * (`cfg_line` de kits.c). Solo se tocan las líneas de la clave que cambia; el resto queda igual.
 */
class KitConfig(text: String = "") {
    var text: String = text
        private set

    private val newline = if ("\r\n" in text || text.isEmpty()) "\r\n" else "\n"

    val isEmpty: Boolean get() = text.lineSequence().none { parse(it) != null }

    /** Último valor de la clave (gana la última línea, como en el juego), sin comillas. */
    operator fun get(key: String): String? = text.lineSequence().mapNotNull { parse(it) }
        .lastOrNull { it.first == key }?.second

    /** Pone la clave, o la quita con `null` o vacío. */
    operator fun set(key: String, value: String?) {
        val v = value?.trim()?.takeIf { it.isNotEmpty() }
        require(v == null || v.none { it == '#' || it == '\n' || it == '\r' || it == '"' }) { "valor con caracteres no admitidos" }
        val lines = text.split("\n").map { it.removeSuffix("\r") }.toMutableList()
        while (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
        val at = lines.indices.filter { parse(lines[it])?.first == key }
        val line = v?.let { if (key in QUOTED) "$key = \"$it\"" else "$key = $it" }
        for (i in at.asReversed()) {
            if (i == at.last() && line != null) lines[i] = line else lines.removeAt(i)
        }
        if (at.isEmpty() && line != null) lines.add(line)
        text = lines.joinToString("") { it + newline }
    }

    private fun parse(line: String): Pair<String, String>? {
        val s = line.substringBefore('#')
        if ('=' !in s) return null
        val k = s.substringBefore('=').trim()
        var v = s.substringAfter('=').trim()
        if (v.startsWith("\"")) v.indexOf('"', 1).let { if (it > 0) v = v.substring(1, it) }
        return if (k.isEmpty() || v.isEmpty()) null else k to v
    }

    companion object {
        private val QUOTED = setOf("description")

        /** Clave, título y valores que entiende el juego. */
        val CHOICES = listOf(
            Triple("collar", "Cuello", listOf("yes", "no")),
            Triple("name.location", "Posición del nombre", listOf("off", "top", "bottom")),
            Triple("name.shape", "Forma del nombre", listOf("type1", "type2", "type3")),
            Triple("shirt.number.location", "Número de la camiseta", listOf("off", "center", "topright")),
            Triple("shorts.number.location", "Número del pantalón", listOf("off", "left", "right", "both")),
            Triple("logo.location", "Posición del logo", listOf("off", "top", "bottom")),
        )

        fun isColor(v: String): Boolean = v.length == 6 && v.all { Character.digit(it, 16) >= 0 }
    }
}
