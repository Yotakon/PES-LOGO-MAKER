package com.peslogomaker.core

data class PesPlayer(val id: Int, val name: String)

/** Los jugadores de PES 6 PSP (la misma lista y la misma búsqueda por nombre que el port). */
object PlayerList {
    val players: List<PesPlayer> by lazy {
        val res = PlayerList::class.java.getResourceAsStream("/pes6_players.txt") ?: error("falta la lista de jugadores")
        res.bufferedReader(Charsets.UTF_8).readLines().mapNotNull {
            val id = it.substringBefore(':').trim().toIntOrNull() ?: return@mapNotNull null
            PesPlayer(id, it.substringAfter(':').removePrefix(" "))
        }
    }

    private const val BASE = "aaaaaaaceeeeiiiidnooooo/ouuuuytsaaaaaaaceeeeiiiidnooooo/ouuuuyty"

    /** Minúsculas, sin acentos ni separadores (`fold` de playerlist.c). */
    fun fold(s: String): String {
        val b = s.toByteArray(Charsets.UTF_8)
        val out = StringBuilder()
        var i = 0
        while (i < b.size) {
            val c = b[i].toInt() and 0xFF
            if (c == 0xC3 && i + 1 < b.size) {
                val d = b[++i].toInt() and 0xFF
                if (d in 0x80..0xBF) out.append(if (BASE[d - 0x80] == '/') 'o' else BASE[d - 0x80])
            } else if (c < 0x80 && c.toChar() !in " \t_-.'") {
                out.append(c.toChar().lowercaseChar())
            }
            i++
        }
        return out.toString()
    }

    private val byName: Map<String, Int> by lazy {
        val m = HashMap<String, Int>()
        for (p in players) m.putIfAbsent(fold(p.name), p.id)
        m
    }

    fun idOf(name: String): Int? = fold(name).takeIf { it.isNotEmpty() }?.let { byName[it] }
}
