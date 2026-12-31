package com.peslogomaker.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.TreeMap
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Imagen en píxeles 0xAARRGGBB sin premultiplicar. */
class PixelImage(val width: Int, val height: Int, val pixels: IntArray)

/**
 * `assets/boots.p6pak` de PES6 RECOMP PSP (docs/90): texturas de botín 256×128 con tres paneles
 * (tipo 13) y el botín de cada jugador (tipo 14).
 */
class BootsP6Pak {
    private val textures = TreeMap<Int, ByteArray>()
    private val players = TreeMap<Int, Int>()

    val bootIds: List<Int> get() = textures.keys.toList()
    val assigned: Map<Int, Int> get() = players

    fun texture(boot: Int): ByteArray? = textures[boot]

    /** Añade una textura ya compuesta; si ya existe la misma, devuelve su número. */
    fun addTexture(png: ByteArray): Int {
        require(KitsP6Pak.gameReadableSize(png) == (256 to 128)) { "la textura de botín debe ser PNG 256×128" }
        textures.entries.firstOrNull { it.value.contentEquals(png) }?.let { return it.key }
        require(textures.size < MAX_TEXTURES) { "no caben más de $MAX_TEXTURES botines" }
        val id = (if (textures.isEmpty()) 0 else textures.lastKey()) + 1
        textures[id] = png
        return id
    }

    fun removeTexture(boot: Int) {
        textures.remove(boot)
        players.entries.removeAll { it.value == boot }
    }

    fun assign(player: Int, boot: Int) {
        require(player in 1 until MAX_PLAYER) { "jugador fuera de rango" }
        require(boot in textures) { "ese botín no existe" }
        players[player] = boot
    }

    fun unassign(player: Int) {
        players.remove(player)
    }

    fun write(out: OutputStream): Long {
        require(textures.isNotEmpty() && players.isNotEmpty()) { "asigna al menos un botín a un jugador" }
        val rows = textures.map { Triple((TYPE_TEX shl 24) or it.key, TYPE_TEX, it.value) } +
            players.map { (p, b) ->
                Triple((TYPE_MAP shl 24) or p, TYPE_MAP, ByteArray(4).also { putLe(it, 0, b) })
            }
        val head = ByteArray(16 + 32 * rows.size)
        "P6PK".toByteArray(Charsets.US_ASCII).copyInto(head)
        putLe(head, 4, 1)
        putLe(head, 8, rows.size)
        var pos = head.size.toLong()
        val offsets = LongArray(rows.size)
        for ((i, r) in rows.withIndex()) {
            val (id, type, data) = r
            pos += (-pos) and 15L
            offsets[i] = pos
            val p = 16 + 32 * i
            val row = intArrayOf(id, type, 0, pos.toInt(), data.size, CRC32().apply { update(data) }.value.toInt(), 1, 0)
            row.forEachIndexed { k, v -> putLe(head, p + 4 * k, v) }
            pos += data.size
        }
        require(pos <= MAX_FILE) { "el archivo supera los 512 MB que admite el juego" }
        out.write(head)
        var at = head.size.toLong()
        for ((i, r) in rows.withIndex()) {
            out.write(ByteArray((offsets[i] - at).toInt()))
            out.write(r.third)
            at = offsets[i] + r.third.size
        }
        return at
    }

    /**
     * Devuelve los botines como `GDB/boots` de Kitserver: un zip con `boots/map.txt` y un PNG 170×256
     * por botín usado, para editarlos y volver a importarlos.
     */
    fun export(out: OutputStream, decode: (ByteArray) -> PixelImage?) {
        require(players.isNotEmpty()) { "no hay ningún jugador con botín" }
        val names = PlayerList.players.associate { it.id to it.name }
        val zip = ZipOutputStream(out)
        fun entry(name: String, data: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
        val map = StringBuilder("# <id o nombre del jugador>,\"archivo.png\"\n")
        for ((player, boot) in players) {
            map.append("$player,\"boot_$boot.png\"")
            names[player]?.let { map.append("  # $it") }
            map.append('\n')
        }
        entry("boots/map.txt", map.toString().toByteArray(Charsets.UTF_8))
        for (boot in players.values.toSortedSet()) {
            val img = decode(textures.getValue(boot)) ?: error("botín $boot: PNG ilegible")
            val px = IntArray(170 * 256) { img.pixels[(it / 170 / 2) * img.width + (it % 170) / 2] }
            entry("boots/boot_$boot.png", encodePng(PixelImage(170, 256, px)))
        }
        zip.finish()
    }

    class Report(val textures: Int, val players: Int, val warnings: List<String>)

    /** Importa `GDB/boots/map.txt` (`<id o nombre>,"archivo.png"`). Sustituye el botín de los jugadores del mapa. */
    fun import(source: GdbSource, decode: (ByteArray) -> PixelImage?): Report {
        val root = source.findRoot("boots")
        val text = String(source.read("${root}map.txt"), Charsets.UTF_8).removePrefix("\uFEFF")
        val warnings = ArrayList<String>()
        val done = HashMap<String, Int?>()
        val seen = HashSet<Int>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";") || ',' !in line) continue
            val who = line.substringBefore(',').trim().trim('"')
            var file = line.substringAfter(',').trim()
            file = if (file.startsWith("\"")) file.substring(1).substringBefore('"') else file.substringBefore(',').trim()
            file = file.replace('\\', '/')
            if (who.isEmpty() || file.isEmpty()) continue
            if (".." in file.split('/') || file.startsWith("/")) {
                warnings.add("ruta no permitida: $file")
                continue
            }
            val id = if (who.all { it in '0'..'9' }) who.toIntOrNull() else PlayerList.idOf(who)
            if (id == null || id !in 1 until MAX_PLAYER) {
                warnings.add("jugador desconocido: $who")
                continue
            }
            if (id in seen) continue
            val boot = done.getOrPut(file) {
                val img = if (source.exists("$root$file")) decode(source.read("$root$file")) else null
                val png = img?.let { compose(it) }?.let { encodePng(it) }
                if (png == null) {
                    warnings.add("$file: falta o no sirve para botín")
                    null
                } else {
                    addTexture(png)
                }
            } ?: continue
            seen.add(id)
            players[id] = boot
        }
        require(seen.isNotEmpty()) { "map.txt no tiene ningún jugador con botín válido" }
        return Report(done.values.filterNotNull().distinct().size, seen.size, warnings)
    }

    companion object {
        private const val TYPE_TEX = 13
        private const val TYPE_MAP = 14
        private const val MAX_PLAYER = 8192
        private const val MAX_TEXTURES = MAX_PLAYER
        private const val MAX_FILE = 512L shl 20

        fun open(bytes: ByteArray): BootsP6Pak {
            require(bytes.size >= 16 && String(bytes, 0, 4, Charsets.US_ASCII) == "P6PK" && le(bytes, 4) == 1) {
                "no es un P6PAK v1"
            }
            val n = le(bytes, 8)
            require(n in 0..65536 && 16L + 32L * n <= bytes.size) { "índice P6PAK inválido" }
            val pak = BootsP6Pak()
            val maps = ArrayList<Pair<Int, Int>>()
            for (i in 0 until n) {
                val p = 16 + 32 * i
                val id = le(bytes, p)
                val type = le(bytes, p + 4)
                require(type == TYPE_TEX || type == TYPE_MAP) { "este P6PAK no es de botines" }
                val off = le(bytes, p + 12)
                val size = le(bytes, p + 16)
                require(off >= 0 && size > 0 && off.toLong() + size <= bytes.size) { "entrada fuera de rango" }
                val data = bytes.copyOfRange(off, off + size)
                require(CRC32().apply { update(data) }.value.toInt() == le(bytes, p + 20)) { "CRC incorrecto" }
                if (type == TYPE_TEX) pak.textures[id and 0xFFFFFF] = data
                else {
                    require(size >= 4) { "asignación inválida" }
                    maps.add((id and 0xFFFFFF) to le(data, 0))
                }
            }
            for ((player, boot) in maps) if (boot in pak.textures) pak.players[player] = boot
            return pak
        }

        /** PNG de Kitserver (170×256, múltiplo, o 256×256) → 256×128 con el panel repetido tres veces. */
        fun compose(src: PixelImage): PixelImage? {
            val w = src.width
            val h = src.height
            if (h < 64 || w < h * 170 / 256) return null
            val k = (h / 128).coerceIn(1, 4)
            val pw = 85 * k
            val sw = (h * 170 + 128) / 256
            val cw = 256 * k
            val ch = 128 * k
            val px = IntArray(256 * 128)
            for (y in 0 until 128) {
                val cy = (2 * y + 1) * ch / 256
                val sy = (2 * cy + 1) * h / (2 * ch)
                for (x in 0 until 256) {
                    val cx = (2 * x + 1) * cw / 512
                    val u = if (cx < 3 * pw) cx % pw else pw - 1
                    val sx = (2 * u + 1) * sw / (2 * pw)
                    px[y * 256 + x] = src.pixels[sy * w + sx]
                }
            }
            return PixelImage(256, 128, px)
        }

        /** PNG RGBA de 8 bits, filtro 0. */
        fun encodePng(img: PixelImage): ByteArray {
            val raw = ByteArray((img.width * 4 + 1) * img.height)
            var o = 0
            for (y in 0 until img.height) {
                raw[o++] = 0
                for (x in 0 until img.width) {
                    val c = img.pixels[y * img.width + x]
                    raw[o++] = (c ushr 16).toByte()
                    raw[o++] = (c ushr 8).toByte()
                    raw[o++] = c.toByte()
                    raw[o++] = (c ushr 24).toByte()
                }
            }
            val d = Deflater(9)
            d.setInput(raw)
            d.finish()
            val z = ByteArrayOutputStream()
            val buf = ByteArray(1 shl 14)
            while (!d.finished()) z.write(buf, 0, d.deflate(buf))
            d.end()
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10))
            fun be(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
            fun chunk(type: String, data: ByteArray) {
                val t = type.toByteArray(Charsets.US_ASCII)
                out.write(be(data.size))
                out.write(t)
                out.write(data)
                out.write(be(CRC32().apply { update(t); update(data) }.value.toInt()))
            }
            chunk("IHDR", be(img.width) + be(img.height) + byteArrayOf(8, 6, 0, 0, 0))
            chunk("IDAT", z.toByteArray())
            chunk("IEND", ByteArray(0))
            return out.toByteArray()
        }

        private fun le(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

        private fun putLe(b: ByteArray, o: Int, v: Int) {
            for (i in 0..3) b[o + i] = (v ushr (8 * i)).toByte()
        }
    }
}
