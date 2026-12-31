package com.peslogomaker.core

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.CRC32

/** Un equipo de la tabla del juego (ids 0..276). */
data class PesTeam(val id: Int, val abbr: String, val name: String)

/**
 * `assets/kits.p6pak` de PES6 RECOMP PSP (docs/82 y docs/84 del port): P6PAK v1 con los PNG de los kits
 * de PES 6 PC. El archivo pasa de 150 MB, así que no se carga en memoria: se lee el índice y cada
 * entrada cuando hace falta. Al guardar, las entradas sin cambios se copian byte a byte.
 */
class KitsP6Pak private constructor(private val file: File?, load: Boolean) {

    /** Abre un `kits.p6pak` existente. */
    constructor(file: File) : this(file, true)

    /** Un `kits.p6pak` nuevo y vacío: cada equipo usa el uniforme del juego hasta que se le pone uno. */
    constructor() : this(null, false)

    private class Entry(val type: Int, val flags: Int, val off: Long, val size: Int, val crc: Int, val extra: Int)

    private val entries = HashMap<Int, Entry>()
    /** Entradas nuevas o sustituidas; `null` = borrada. */
    private val changes = HashMap<Int, ByteArray?>()

    init {
        if (load) RandomAccessFile(file!!, "r").use { f ->
            val len = f.length()
            require(len >= 16) { "no es un P6PAK v1" }
            val h = ByteArray(16).also { f.readFully(it) }
            require(String(h, 0, 4, Charsets.US_ASCII) == "P6PK" && le(h, 4) == 1) { "no es un P6PAK v1 (falta P6PK)" }
            val n = le(h, 8)
            val end = 16L + 32L * n
            require(n in 0..65536 && end <= len) { "índice P6PAK inválido" }
            val idx = ByteArray(32 * n).also { f.readFully(it) }
            for (i in 0 until n) {
                val p = 32 * i
                val e = Entry(le(idx, p + 4), le(idx, p + 8), le(idx, p + 12).toLong() and 0xFFFFFFFFL,
                    le(idx, p + 16), le(idx, p + 20), le(idx, p + 28))
                require(le(idx, p + 24) == 1 && e.off >= end && e.size >= 0 && e.off + e.size <= len) {
                    "entrada P6PAK fuera de rango"
                }
                entries[le(idx, p)] = e
            }
        }
        require(entries.values.all { it.type in TYPE_LEGACY..TYPE_ASSET }) { "este P6PAK no es de kits" }
    }

    val modified: Boolean get() = changes.isNotEmpty()

    private fun exists(id: Int): Boolean = if (id in changes) changes[id] != null else id in entries

    private fun read(id: Int): ByteArray? {
        if (id in changes) return changes[id]
        val e = entries[id] ?: return null
        val b = ByteArray(e.size)
        RandomAccessFile(file!!, "r").use { it.seek(e.off); it.readFully(b) }
        require(crcOf(b) == e.crc) { "entrada %08X con CRC incorrecto".format(id) }
        return b
    }

    fun hasKit(team: Int, slot: Int): Boolean =
        exists(id(TYPE_PNG, team, slot, KIT)) || exists(id(TYPE_LEGACY, team, slot, KIT))

    fun hasGloves(team: Int, slot: Int): Boolean =
        exists(id(TYPE_PNG, team, slot, GLOVES)) || exists(id(TYPE_LEGACY, team, slot, GLOVES))

    fun kitPng(team: Int, slot: Int): ByteArray? = read(id(TYPE_PNG, team, slot, KIT))

    fun glovesPng(team: Int, slot: Int): ByteArray? = read(id(TYPE_PNG, team, slot, GLOVES))

    /** Pone o sustituye el kit. Números, letras, overlay y configuración se conservan. */
    fun setKit(team: Int, slot: Int, png: ByteArray) {
        checkPng(png) { w, h -> require(kitSizeOk(w, h)) { "tamaño de kit no admitido: ${w}×$h" } }
        put(id(TYPE_PNG, team, slot, KIT), png)
        remove(id(TYPE_LEGACY, team, slot, KIT))
        remove(id(TYPE_LEGACY, team, slot, LEGACY_FAR))
    }

    /** Recurso del uniforme (letras, números, paletas, overlay): los roles [FONT]..[OVERLAY]. */
    fun asset(team: Int, slot: Int, role: Int): ByteArray? = read(id(TYPE_ASSET, team, slot, role))

    fun setAsset(team: Int, slot: Int, role: Int, png: ByteArray) {
        require(role in FONT..OVERLAY) { "recurso desconocido" }
        checkPng(png) { _, _ -> }
        if (role == SHIRT_PAL || role == SHORTS_PAL) {
            require(png[25].toInt() == 3) { "la paleta debe ser un PNG indexado (con paleta)" }
        }
        put(id(TYPE_ASSET, team, slot, role), png)
    }

    fun removeAsset(team: Int, slot: Int, role: Int) = remove(id(TYPE_ASSET, team, slot, role))

    /** `config.txt` del uniforme, o null si no tiene (el juego conserva su configuración). */
    fun config(team: Int, slot: Int): KitConfig? =
        read(id(TYPE_CFG, team, slot, 0))?.let { KitConfig(String(it, Charsets.ISO_8859_1)) }

    fun setConfig(team: Int, slot: Int, config: KitConfig) {
        if (config.isEmpty) remove(id(TYPE_CFG, team, slot, 0))
        else put(id(TYPE_CFG, team, slot, 0), config.text.toByteArray(Charsets.ISO_8859_1))
    }

    /** Guantes (solo porteros, ranuras 0 y 1), 64×128. */
    fun setGloves(team: Int, slot: Int, png: ByteArray) {
        require(slot < 2) { "solo los porteros tienen guantes" }
        checkPng(png) { w, h -> require(w == 64 && h == 128) { "los guantes deben medir 64×128" } }
        put(id(TYPE_PNG, team, slot, GLOVES), png)
        remove(id(TYPE_LEGACY, team, slot, GLOVES))
    }

    /** Quita todo lo de una ranura: el juego vuelve a usar su uniforme original. */
    fun removeKit(team: Int, slot: Int) {
        val ids = (entries.keys + changes.keys).filter {
            it ushr 24 in TYPE_LEGACY..TYPE_ASSET && (it ushr 12) and 0xFFF == team && (it ushr 4) and 0xF == slot
        }
        ids.forEach { remove(it) }
    }

    private fun put(id: Int, payload: ByteArray) {
        changes[id] = payload
    }

    private fun remove(id: Int) {
        if (id in entries) changes[id] = null else changes.remove(id)
    }

    /** Escribe el P6PAK completo: índice ordenado por id y datos alineados a 16. */
    fun write(out: OutputStream): Long {
        val ids = (entries.keys + changes.keys).filter { exists(it) }.sortedBy { it.toLong() and 0xFFFFFFFFL }
        val index = ByteArray(32 * ids.size)
        var pos = 16L + index.size
        val offsets = LongArray(ids.size)
        for ((i, id) in ids.withIndex()) {
            val new = changes[id]
            val old = entries[id]
            val size = new?.size ?: old!!.size
            pos += (-pos) and 15L
            offsets[i] = pos
            val p = 32 * i
            putLe(index, p, id)
            // Los tipos de PNG/CFG/recurso usan flags 0 y «reserved» = tamaño.
            putLe(index, p + 4, if (new != null) id ushr 24 else old!!.type)
            putLe(index, p + 8, if (new != null) 0 else old!!.flags)
            putLe(index, p + 12, pos.toInt())
            putLe(index, p + 16, size)
            putLe(index, p + 20, if (new != null) crcOf(new) else old!!.crc)
            putLe(index, p + 24, 1)
            putLe(index, p + 28, if (new != null) size else old!!.extra)
            pos += size
        }
        val header = ByteArray(16)
        "P6PK".toByteArray(Charsets.US_ASCII).copyInto(header)
        putLe(header, 4, 1)
        putLe(header, 8, ids.size)
        out.write(header)
        out.write(index)
        var at = 16L + index.size
        val buf = ByteArray(1 shl 16)
        file?.let { RandomAccessFile(it, "r") }.use { f ->
            for ((i, id) in ids.withIndex()) {
                out.write(ByteArray((offsets[i] - at).toInt()))
                at = offsets[i]
                val new = changes[id]
                if (new != null) {
                    out.write(new)
                    at += new.size
                } else {
                    val e = entries[id]!!
                    f!!.seek(e.off)
                    var left = e.size
                    while (left > 0) {
                        val k = minOf(left, buf.size)
                        f!!.readFully(buf, 0, k)
                        out.write(buf, 0, k)
                        left -= k
                    }
                    at += e.size
                }
            }
        }
        return at
    }

    companion object {
        private const val TYPE_LEGACY = 7
        private const val TYPE_PNG = 8
        private const val TYPE_CFG = 9
        private const val TYPE_ASSET = 10
        private const val KIT = 0
        private const val LEGACY_FAR = 1
        private const val GLOVES = 2

        const val FONT = 0
        const val NUMBERS = 1
        const val SHIRT_PAL = 2
        const val SHORTS_PAL = 3
        const val MASK = 4
        const val OVERLAY = 5

        /** Ranuras en el orden del juego. */
        val SLOTS = listOf("Portero 1.ª", "Portero 2.ª", "Jugador 1.ª", "Jugador 2.ª")

        val teams: List<PesTeam> by lazy {
            val res = KitsP6Pak::class.java.getResourceAsStream("/pes6_teams.txt") ?: error("falta la tabla de equipos")
            res.bufferedReader(Charsets.UTF_8).readLines().filter { it.isNotBlank() }.map {
                val f = it.trim().split(Regex("\\s+"), limit = 3)
                PesTeam(f[0].toInt(), f[1], f[2])
            }
        }

        /** Los tamaños que traen los kits de PC: 2:1 o cuadrados, de 256 a 1024 de ancho. */
        fun kitSizeOk(w: Int, h: Int): Boolean = w in 256..1024 && (w == 2 * h || w == h)

        /** Tamaño (ancho, alto) si el juego puede leer este PNG tal cual; si no, null. */
        fun gameReadableSize(b: ByteArray): Pair<Int, Int>? {
            if (b.size < 33 || b[0] != 0x89.toByte() || b[1] != 'P'.code.toByte() || b[2] != 'N'.code.toByte() ||
                b[3] != 'G'.code.toByte()
            ) return null
            val depth = b[24].toInt()
            val color = b[25].toInt()
            if (color !in intArrayOf(0, 2, 3, 4, 6).toList() || b[28].toInt() != 0) return null
            if (depth != 8 && !(color == 3 && depth in intArrayOf(1, 2, 4).toList())) return null
            return be(b, 16) to be(b, 20)
        }

        private fun checkPng(b: ByteArray, size: (Int, Int) -> Unit) {
            val s = gameReadableSize(b) ?: throw IllegalArgumentException("PNG que el juego no puede leer")
            size(s.first, s.second)
        }

        private fun id(type: Int, team: Int, slot: Int, role: Int): Int {
            require(team in 0..276 && slot in 0..3) { "equipo o ranura fuera de rango" }
            return (type shl 24) or (team shl 12) or (slot shl 4) or role
        }

        private fun crcOf(b: ByteArray): Int = CRC32().apply { update(b) }.value.toInt()

        private fun le(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

        private fun be(b: ByteArray, o: Int): Int = ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

        private fun putLe(b: ByteArray, o: Int, v: Int) {
            for (i in 0..3) b[o + i] = (v ushr (8 * i)).toByte()
        }
    }
}
