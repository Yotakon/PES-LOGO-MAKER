package com.peslogomaker.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.TreeMap
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Imagen en píxeles 0xAARRGGBB sin premultiplicar. */
class PixelImage(val width: Int, val height: Int, val pixels: IntArray)

/**
 * `assets/boots.p6pak` de PES6 RECOMP PSP (docs/90): el botín es de cada jugador, por su ID.
 * Cada jugador con botín lleva una textura 256×128 (tipo 13, con el ID del jugador) y su entrada
 * de mapa (tipo 14, ID del jugador -> su botín). Igual que el `map.txt` de Kitserver de PC:
 * `<id de jugador o nombre>,"archivo.png"`.
 */
class BootsP6Pak {
    private class Boot(val png: ByteArray, var name: String? = null)

    /** Botines por ID de jugador. */
    private val boots = TreeMap<Int, Boot>()

    val playerIds: List<Int> get() = boots.keys.toList()
    val assigned: Map<Int, ByteArray> get() = boots.mapValues { it.value.png }

    fun boot(player: Int): ByteArray? = boots[player]?.png

    /** Nombre de archivo original del `map.txt` (si vino de uno), para exportarlo igual. */
    fun name(player: Int): String? = boots[player]?.name

    /** Pone a un jugador su botín: PNG 256×128 con el panel repetido en los tres. */
    fun setBoot(player: Int, png: ByteArray, name: String? = null) {
        require(player in 1 until MAX_PLAYER) { "jugador fuera de rango (1 a ${MAX_PLAYER - 1})" }
        require(KitsP6Pak.gameReadableSize(png) == (256 to 128)) { "la textura de botín debe ser PNG 256×128" }
        boots[player] = Boot(png, name)
    }

    fun removeBoot(player: Int) {
        boots.remove(player)
    }

    fun clear() {
        boots.clear()
    }

    /** Escribe el P6PAK con una textura y un mapa por ID de jugador. */
    fun write(out: OutputStream): Long {
        require(boots.isNotEmpty()) { "pon al menos un botín a un jugador" }
        val rows = ArrayList<Triple<Int, Int, ByteArray>>(boots.size * 2)
        for ((player, boot) in boots) {
            rows.add(Triple((TYPE_TEX shl 24) or player, TYPE_TEX, boot.png))
            rows.add(Triple((TYPE_MAP shl 24) or player, TYPE_MAP, ByteArray(4).also { putLe(it, 0, player) }))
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
     * Devuelve los botines como `GDB/boots` de Kitserver: un zip con `boots/map.txt`
     * (`<id de jugador>,"archivo.png"`) y un PNG 170×256 por jugador, para editarlos y volver a importarlos.
     */
    fun export(out: OutputStream, decode: (ByteArray) -> PixelImage?) {
        require(boots.isNotEmpty()) { "no hay ningún jugador con botín" }
        val names = PlayerList.players.associate { it.id to it.name }
        val zip = ZipOutputStream(out)
        fun entry(name: String, data: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
        val files = LinkedHashMap<String, ByteArray>()
        val map = StringBuilder("# <id de jugador>,\"archivo.png\"\n")
        for ((player, boot) in boots) {
            val png = boot.png
            var file = safeName(boot.name)
            val clash = files[file]
            if (clash != null && !clash.contentEquals(png)) {
                val base = file.removeSuffix(".png")
                file = "${base}_$player.png"
            }
            if (file !in files) {
                val img = decode(png) ?: error("jugador $player: PNG ilegible")
                val px = IntArray(170 * 256) { img.pixels[(it / 170 / 2) * img.width + (it % 170) / 2] }
                files[file] = encodePng(PixelImage(170, 256, px))
            }
            map.append("$player,\"$file\"")
            names[player]?.let { map.append("  # $it") }
            map.append('\n')
        }
        entry("boots/map.txt", map.toString().toByteArray(Charsets.UTF_8))
        for ((file, png) in files) entry("boots/$file", png)
        zip.finish()
    }

    class Report(val players: Int, val files: Int, val warnings: List<String>)

    /**
     * Importa `GDB/boots/map.txt` de Kitserver de PC (`<id o nombre>,"archivo.png"`): cada línea
     * deja al jugador con SU botín (no hay tipos de botín compartidos).
     */
    fun import(source: GdbSource, decode: (ByteArray) -> PixelImage?): Report {
        val root = source.findRoot("boots")
        val text = decodeMap(source.read("${root}map.txt")).removePrefix("\uFEFF")
        val warnings = ArrayList<String>()
        val done = HashMap<String, ByteArray?>()
        val seen = HashSet<Int>()
        for (raw in text.lines()) {
            val (who, rawFile) = parseLine(raw) ?: continue
            val file = normalizePath(rawFile)
            if (file == null) {
                warnings.add("ruta no permitida: $rawFile")
                continue
            }
            val id = if (who.all { it in '0'..'9' }) who.toIntOrNull() else PlayerList.idOf(who)
            if (id == null || id !in 1 until MAX_PLAYER) {
                warnings.add("jugador desconocido: $who")
                continue
            }
            if (id in seen) continue
            val png = done.getOrPut(file) {
                val img = if (source.exists("$root$file")) decode(source.read("$root$file")) else null
                val composed = img?.let { compose(it) }?.let { encodePng(it) }
                if (composed == null) warnings.add("$file: falta o no sirve para botín")
                composed
            } ?: continue
            seen.add(id)
            boots[id] = Boot(png, file)
        }
        require(seen.isNotEmpty()) { "map.txt no tiene ningún jugador con botín válido" }
        return Report(seen.size, done.values.count { it != null }, warnings)
    }

    companion object {
        private const val TYPE_TEX = 13
        private const val TYPE_MAP = 14
        private const val MAX_PLAYER = 8192
        private const val MAX_FILE = 512L shl 20

        fun open(bytes: ByteArray): BootsP6Pak {
            require(bytes.size >= 16 && String(bytes, 0, 4, Charsets.US_ASCII) == "P6PK" && le(bytes, 4) == 1) {
                "no es un P6PAK v1"
            }
            val n = le(bytes, 8)
            require(n in 0..65536 && 16L + 32L * n <= bytes.size) { "índice P6PAK inválido" }
            val pak = BootsP6Pak()
            val textures = HashMap<Int, ByteArray>()
            val maps = ArrayList<Pair<Int, Int>>()
            for (i in 0 until n) {
                val p = 16 + 32 * i
                val id = le(bytes, p)
                val type = le(bytes, p + 4)
                require(type == TYPE_TEX || type == TYPE_MAP) { "este P6PAK no es de botines" }
                require(le(bytes, p + 8) == 0 && le(bytes, p + 24) == 1) { "entrada P6PAK no válida" }
                val off = le(bytes, p + 12)
                val size = le(bytes, p + 16)
                require(off >= 0 && size > 0 && off.toLong() + size <= bytes.size) { "entrada fuera de rango" }
                val data = bytes.copyOfRange(off, off + size)
                require(CRC32().apply { update(data) }.value.toInt() == le(bytes, p + 20)) { "CRC incorrecto" }
                val key = id and 0xFFFFFF
                if (type == TYPE_TEX) {
                    require(KitsP6Pak.gameReadableSize(data) == (256 to 128)) {
                        "la textura de botín ${key} no es PNG 256×128"
                    }
                    textures[key] = data
                } else {
                    require(size >= 4) { "asignación inválida" }
                    require(key in 1 until MAX_PLAYER) { "jugador $key fuera de rango" }
                    maps.add(key to le(data, 0))
                }
            }
            for ((player, boot) in maps) textures[boot]?.let { pak.boots[player] = Boot(it) }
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

        /** Línea de `map.txt`: `<id o nombre>,"archivo"`; admite comillas opcionales y comentario # o ;. */
        private fun parseLine(raw: String): Pair<String, String>? {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) return null
            val comma = line.indexOf(',')
            if (comma < 0) return null
            val who = line.substring(0, comma).trim().trim('"')
            var rest = line.substring(comma + 1).trim()
            val file = if (rest.startsWith("\"")) {
                val end = rest.indexOf('"', 1)
                if (end < 0) rest.substring(1) else rest.substring(1, end)
            } else {
                val comment = rest.indexOfFirst { it == '#' || it == ';' }
                if (comment >= 0) rest = rest.substring(0, comment)
                rest.trim()
            }
            if (who.isEmpty() || file.isEmpty()) return null
            return who to file
        }

        /** `map.txt` de Kitserver de PC: UTF-8 (con o sin BOM) o Latin-1 si no es UTF-8 válido. */
        private fun decodeMap(raw: ByteArray): String = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(raw)).toString()
        } catch (_: CharacterCodingException) {
            String(raw, Charsets.ISO_8859_1)
        }

        private fun normalizePath(path: String): String? {
            val out = ArrayList<String>()
            for (p in path.replace('\\', '/').split('/')) {
                when (p) {
                    "", "." -> Unit
                    ".." -> if (out.isEmpty()) return null else out.removeAt(out.lastIndex)
                    else -> out.add(p)
                }
            }
            return out.joinToString("/").ifEmpty { null }
        }

        /** Nombre de archivo PNG seguro y sin carpetas para el zip de exportación. */
        private fun safeName(name: String?): String {
            val base = name?.replace('\\', '/')?.substringAfterLast('/')?.trim().orEmpty()
            val clean = base.map { if (it.isLetterOrDigit() || it in "._- ()+[]&" ) it else '_' }.joinToString("")
            return if (clean.endsWith(".png", ignoreCase = true) && clean.length > 4) clean else "botin.png"
        }

        private fun le(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

        private fun putLe(b: ByteArray, o: Int, v: Int) {
            for (i in 0..3) b[o + i] = (v ushr (8 * i)).toByte()
        }
    }
}
