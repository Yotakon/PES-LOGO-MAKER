package com.peslogomaker.core

/** Compara la versión instalada con el tag de una release (`pes-logo-maker-v1.9.3`). */
object Updates {
    private val TAG = Regex("^pes-logo-maker-v(\\d+)\\.(\\d+)\\.(\\d+)$")

    /** La versión del tag si es más nueva que [installed]; si no, null. */
    fun newer(installed: String, tag: String): String? {
        val (a, b, c) = TAG.find(tag)?.destructured ?: return null
        val new = listOf(a, b, c).map { it.toIntOrNull() ?: return null }
        val old = installed.split('.').map { it.toIntOrNull() ?: return null }
        for (i in 0..2) {
            val d = new[i] - old.getOrElse(i) { 0 }
            if (d != 0) return if (d > 0) "$a.$b.$c" else null
        }
        return null
    }
}
