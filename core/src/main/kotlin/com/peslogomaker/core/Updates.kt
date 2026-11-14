package com.peslogomaker.core

/** Datos de una publicación de GitHub que importan para actualizar. */
data class ReleaseInfo(
    val tag: String,
    val title: String,
    val notes: String,
    val prerelease: Boolean,
    val apkName: String?,
    val apkUrl: String?,
    val apkSize: Long,
    val md5Url: String?,
)

object Updates {

    /** "1.2.3" -> [1, 2, 3]. Ignora texto no numérico alrededor; null si no hay ningún número. */
    fun parseVersion(text: String): List<Int>? {
        val m = Regex("""\d+(\.\d+)*""").find(text) ?: return null
        return m.value.split('.').map { it.toIntOrNull() ?: return null }
    }

    fun compare(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /**
     * La publicación más nueva con APK cuyo tag empiece por [tagPrefix] y cuya versión supere a [currentVersion].
     * Incluye las prereleases: las compilaciones se publican como prerelease.
     */
    fun pickNewer(releases: List<ReleaseInfo>, tagPrefix: String, currentVersion: String): ReleaseInfo? {
        val current = parseVersion(currentVersion) ?: return null
        return releases
            .filter { it.tag.startsWith(tagPrefix) && it.apkUrl != null }
            .mapNotNull { r -> parseVersion(r.tag.removePrefix(tagPrefix))?.let { v -> r to v } }
            .filter { (_, v) -> compare(v, current) > 0 }
            .maxWithOrNull { x, y -> compare(x.second, y.second) }
            ?.first
    }

    /** Extrae el MD5 de un md5.txt con líneas "hash  nombre". */
    fun md5For(md5Text: String, fileName: String): String? {
        for (line in md5Text.lineSequence()) {
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size == 2 && parts[1].trimStart('*').trim() == fileName && parts[0].length == 32) {
                return parts[0].lowercase()
            }
        }
        return null
    }
}
