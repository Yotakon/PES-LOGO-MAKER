package com.peslogomaker.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.min

/**
 * Contenedor P6PAK de logos de PES6 RECOMP PSP (`assets/logos.p6pak`, docs/80 de PES6-RECOMP-PSP).
 *
 * El P6PAK v1 ("P6PK") lleva dos entradas type=5 CREST: id 2350 = banco .flg de 64×64 y id 2347 =
 * banco .flg de 32×32 (ambos con banderas 0..114 + escudos 115..285 + 12 logos «otros» que no se
 * editan). Cada banco comparte una única paleta de 256 entradas (índice 0 transparente, 255 colores
 * opacos) entre banderas y escudos; al guardar se cuantizan juntos con [Quantizer.quantizeShared].
 */
class LogosP6Pak private constructor(
    private val bank64: FlgBank,
    private val bank32: FlgBank,
    private val imgs64: MutableMap<Int, ArgbImage>,
    private val imgs32: MutableMap<Int, ArgbImage>,
) {
    /** Ids de logos presentes (0..114 banderas, 115..285 escudos), ordenados. */
    val logoIds: List<Int> = (imgs64.keys + imgs32.keys).distinct().sorted()
    val flagIds: List<Int> = logoIds.filter { it <= 114 }
    val crestIds: List<Int> = logoIds.filter { it >= 115 }
    val totalLogos: Int get() = logoIds.size

    fun has64(id: Int): Boolean = imgs64.containsKey(id)
    fun has32(id: Int): Boolean = imgs32.containsKey(id)

    /** Imagen actual del logo: 64×64 si el banco grande lo tiene, si no 32×32 (ids 283/284). */
    fun image(id: Int): ArgbImage? = imgs64[id] ?: imgs32[id]

    /** Sustituye el logo [id] por [image64] (64×64 RGBA) y actualiza su versión de 32×32 si existe. */
    fun update(id: Int, image64: ArgbImage) {
        if (!imgs64.containsKey(id) && !imgs32.containsKey(id)) error("logo $id inexistente en el P6PAK")
        if (imgs64.containsKey(id)) imgs64[id] = image64
        if (imgs32.containsKey(id)) {
            imgs32[id] = if (image64.width == 32 && image64.height == 32) image64
            else Resampler.resize(image64, 0, 0, image64.width, image64.height, 32, 32, ResizeFilter.BILINEAR)
        }
    }

    /** Reconstruye los dos bancos .flg y devuelve el P6PAK v1 completo (listo para `assets/logos.p6pak`). */
    fun toBytes(): ByteArray {
        val b64 = buildBank(bank64, imgs64)
        val b32 = buildBank(bank32, imgs32)
        return writeP6Pak(mapOf(2347 to b32, 2350 to b64))
    }

    companion object {
        fun logoLabel(id: Int): String = if (id <= 114) "Bandera $id" else "Escudo $id"

        /** Lee un P6PAK v1 (valida cabecera, índice y CRC32) y decodifica sus bancos 2350/2347. */
        fun fromBytes(bytes: ByteArray): LogosP6Pak {
            val banks = readP6Pak(bytes)
            val raw32 = banks[2347] ?: error("el P6PAK no trae el banco 32×32 (CREST 2347)")
            val raw64 = banks[2350] ?: error("el P6PAK no trae el banco 64×64 (CREST 2350)")
            val b32 = parseFlg(raw32)
            val b64 = parseFlg(raw64)
            val i64 = LinkedHashMap<Int, ArgbImage>()
            val i32 = LinkedHashMap<Int, ArgbImage>()
            for ((gi, offset) in listOf(0 to 0, 1 to 115)) {
                for (e in b64.groups[gi].entries) i64[e.id + offset] = b64.decode(gi, e)
                for (e in b32.groups[gi].entries) i32[e.id + offset] = b32.decode(gi, e)
            }
            return LogosP6Pak(b64, b32, i64, i32)
        }
    }
}

private class FlgEntry(val id: Int, var z: ByteArray)

private class FlgGroup(
    val psize: Int,
    val entries: MutableList<FlgEntry>,
    var pal: ByteArray,
)

private class FlgBank(
    private val raw: ByteArray,
    val w: Int,
    val h: Int,
    val imgSize: Int,
    val groups: Array<FlgGroup>,
) {
    fun decode(gi: Int, entry: FlgEntry): ArgbImage {
        val idx = inflate(entry.z)
        require(idx.size == imgSize) { "flujo .flg de tamaño inválido: ${idx.size} != $imgSize" }
        val pal = groups[gi].pal
        val px = IntArray(imgSize)
        for (i in 0 until imgSize) {
            val c = idx[i].toInt() and 0xFF
            if (c == 0) continue
            val o = 4 * swizzle(c)
            if (o + 4 > pal.size) continue
            val aRaw = pal[o + 3].toInt() and 0xFF
            if (min(255, aRaw * 2) < 128) continue
            val r = pal[o].toInt() and 0xFF
            val g = pal[o + 1].toInt() and 0xFF
            val b = pal[o + 2].toInt() and 0xFF
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return ArgbImage(w, h, px)
    }

    /** Reconstruye el .flg con los flujos/paletas actuales (el formato del `.flg` original, docs/80). */
    fun toBytes(): ByteArray {
        val groups0 = groups
        val totalEntries = groups0.sumOf { it.entries.size }
        val tablesEnd = BASE + 0x30 + totalEntries * 8
        var pos = tablesEnd - BASE
        val offs = ArrayList<Int>(totalEntries)
        for (g in groups0) {
            for (e in g.entries) {
                offs.add(pos)
                pos = (pos + e.z.size + 15) and 15.inv()
            }
        }
        val palRel = pos
        val palLens = IntArray(3) { groups0[it].pal.size }
        val total = BASE + palRel + palLens.sum()
        val out = ByteArray(total)
        System.arraycopy(raw, 0, out, 0, BASE + 0x0C)
        put32(out, 4, total - BASE)
        var palOff = palRel
        for (g in 0..2) {
            put32(out, BASE + 0x0C + 12 * g, groups0[g].entries.size)
            put32(out, BASE + 0x10 + 12 * g, palOff)
            put32(out, BASE + 0x14 + 12 * g, groups0[g].psize)
            palOff += palLens[g]
        }
        var p = BASE + 0x30
        var k = 0
        for (g in groups0) {
            for (e in g.entries) {
                put16(out, p, e.id)
                put16(out, p + 2, e.z.size)
                put32(out, p + 4, offs[k])
                System.arraycopy(e.z, 0, out, BASE + offs[k], e.z.size)
                p += 8
                k++
            }
        }
        var pp = BASE + palRel
        for (g in 0..2) {
            System.arraycopy(groups0[g].pal, 0, out, pp, palLens[g])
            pp += palLens[g]
        }
        return out
    }

    companion object {
        const val BASE = 0x20
    }
}

private fun parseFlg(raw: ByteArray): FlgBank {
    require(raw.size >= 0x50 && u32(raw, 0) == 0x500) { "no es un banco .flg de PSP" }
    val total = u32(raw, 4) + FlgBank.BASE
    require(total in 0x50..raw.size) { "tamaño de .flg inválido" }
    val w = raw[0x24].toInt() and 0xFF
    val h = raw[0x25].toInt() and 0xFF
    require(w in 8..64 && h == w && (raw[0x26].toInt() and 0xFF) == w && (raw[0x27].toInt() and 0xFF) == h) {
        "dimensiones de .flg inválidas: ${w}x$h"
    }
    val imgSize = w * h
    require(u32(raw, 0x20) == imgSize) { "tamaño de imagen .flg inválido" }
    val counts = IntArray(3)
    val palOffs = IntArray(3)
    val psizes = IntArray(3)
    for (g in 0..2) {
        counts[g] = u32(raw, 0x2c + 12 * g)
        palOffs[g] = u32(raw, 0x30 + 12 * g)
        psizes[g] = u32(raw, 0x34 + 12 * g)
        require(counts[g] in 0..512 && palOffs[g] <= total) { "índice .flg inválido" }
    }
    val totalEntries = counts.sum()
    val tablesEnd = 0x50 + totalEntries * 8
    require(tablesEnd <= total) { "tabla .flg demasiado grande" }
    val relTotal = total - FlgBank.BASE
    val groups = Array(3) { gi ->
        val palEnd = if (gi < 2) palOffs[gi + 1] else relTotal
        require(palEnd >= palOffs[gi]) { "paleta .flg inválida" }
        val palLen = palEnd - palOffs[gi]
        require(palLen <= 1024 && (gi == 2 || palLen >= 1024)) { "tamaño de paleta .flg inválido" }
        val pal = raw.copyOfRange(FlgBank.BASE + palOffs[gi], FlgBank.BASE + palEnd)
        val entries = ArrayList<FlgEntry>(counts[gi])
        groupsEntries(raw, gi, counts[gi], total, entries)
        FlgGroup(psizes[gi], entries, pal)
    }
    return FlgBank(raw, w, h, imgSize, groups)
}

private fun groupsEntries(
    raw: ByteArray,
    gi: Int,
    count: Int,
    total: Int,
    out: MutableList<FlgEntry>,
) {
    var p = 0x50
    for (g in 0 until gi) p += u32(raw, 0x2c + 12 * g) * 8
    for (i in 0 until count) {
        val id = u16(raw, p)
        val zlen = u16(raw, p + 2)
        val off = u32(raw, p + 4)
        p += 8
        require(zlen > 0 && FlgBank.BASE + off + zlen <= total) { "entrada .flg fuera de rango" }
        out.add(FlgEntry(id, raw.copyOfRange(FlgBank.BASE + off, FlgBank.BASE + off + zlen)))
    }
}

private fun buildBank(bank: FlgBank, images: Map<Int, ArgbImage>): ByteArray {
    val entries = ArrayList<FlgEntry>()
    val pics = ArrayList<ArgbImage>()
    for (gi in 0..1) {
        for (e in bank.groups[gi].entries) {
            val logoId = if (gi == 0) e.id else 115 + e.id
            val img = images[logoId] ?: error("falta el logo $logoId en el banco ${bank.w}×${bank.h}")
            require(img.width == bank.w && img.height == bank.h) { "logo $logoId de ${img.width}×${img.height}, esperado ${bank.w}×${bank.h}" }
            entries.add(e)
            pics.add(img)
        }
    }
    val shared = Quantizer.quantizeShared(pics, 255)
    for (i in entries.indices) {
        val idx = shared.indices(pics[i])
        val z = deflate(idx)
        require(z.size <= 0xFFFF) { "entrada .flg comprimida demasiado grande" }
        entries[i].z = z
    }
    val palRaw = paletteRaw(shared.colors)
    bank.groups[0].pal = palRaw
    bank.groups[1].pal = palRaw
    return bank.toBytes()
}

private fun paletteRaw(colors: IntArray): ByteArray {
    val raw = ByteArray(1024)
    for ((n, c) in colors.withIndex()) {
        val i = n + 1
        if (i > 255) break
        val j = swizzle(i)
        raw[4 * j] = ((c shr 16) and 0xFF).toByte()
        raw[4 * j + 1] = ((c shr 8) and 0xFF).toByte()
        raw[4 * j + 2] = (c and 0xFF).toByte()
        raw[4 * j + 3] = 0x80.toByte()
    }
    return raw
}

private fun readP6Pak(data: ByteArray): Map<Int, ByteArray> {
    require(data.size >= 16 && data[0] == 'P'.code.toByte() && data[1] == '6'.code.toByte() &&
        data[2] == 'P'.code.toByte() && data[3] == 'K'.code.toByte()) { "no es un P6PAK v1 (falta P6PK)" }
    val version = u32(data, 4)
    val n = u32(data, 8)
    require(version == 1) { "versión de P6PAK no admitida: $version" }
    require(n in 0..256) { "índice P6PAK inválido" }
    val idxEnd = 16L + 32L * n
    require(idxEnd <= data.size) { "índice P6PAK truncado" }
    val out = HashMap<Int, ByteArray>()
    for (i in 0 until n) {
        val p = 16 + 32 * i
        val id = u32(data, p)
        val type = u32(data, p + 4)
        val off = u32(data, p + 12)
        val size = u32(data, p + 16)
        val crc = u32(data, p + 20)
        val ver = u32(data, p + 24)
        require(ver == 1 && off.toLong() >= idxEnd && off.toLong() + size <= data.size) { "entrada P6PAK $id fuera de rango" }
        val payload = data.copyOfRange(off, off + size)
        val c = CRC32()
        c.update(payload)
        require(c.value.toInt() == crc) { "entrada P6PAK $id con CRC incorrecto" }
        if (type == 5 && (id == 2347 || id == 2350)) out[id] = payload
    }
    return out
}

private fun writeP6Pak(banks: Map<Int, ByteArray>): ByteArray {
    val ids = banks.keys.sorted()
    val indexEnd = 16 + 32 * ids.size
    val index = ByteArray(32 * ids.size)
    val body = ByteArrayOutputStream()
    var pos = indexEnd
    for ((i, id) in ids.withIndex()) {
        val payload = banks[id]!!
        val pad = (-pos) and 15
        if (pad > 0) {
            body.write(ByteArray(pad))
            pos += pad
        }
        val crc = CRC32()
        crc.update(payload)
        val p = 32 * i
        put32(index, p, id)
        put32(index, p + 4, 5)
        put32(index, p + 8, 0)
        put32(index, p + 12, pos)
        put32(index, p + 16, payload.size)
        put32(index, p + 20, crc.value.toInt())
        put32(index, p + 24, 1)
        put32(index, p + 28, 0)
        body.write(payload)
        pos += payload.size
    }
    val out = ByteArrayOutputStream()
    out.write(byteArrayOf('P'.code.toByte(), '6'.code.toByte(), 'P'.code.toByte(), 'K'.code.toByte()))
    out.write(le32(1))
    out.write(le32(ids.size))
    out.write(le32(0))
    out.write(index)
    out.write(body.toByteArray())
    return out.toByteArray()
}

private fun swizzle(i: Int): Int = (i and 0x18.inv()) or ((i and 8) shl 1) or ((i and 16) shr 1)

private fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

private fun u32(b: ByteArray, o: Int): Int =
    (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
        ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

private fun le32(v: Int): ByteArray = byteArrayOf(
    (v and 0xFF).toByte(),
    ((v ushr 8) and 0xFF).toByte(),
    ((v ushr 16) and 0xFF).toByte(),
    ((v ushr 24) and 0xFF).toByte(),
)

private fun put16(b: ByteArray, o: Int, v: Int) {
    b[o] = (v and 0xFF).toByte()
    b[o + 1] = ((v ushr 8) and 0xFF).toByte()
}

private fun put32(b: ByteArray, o: Int, v: Int) {
    b[o] = (v and 0xFF).toByte()
    b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    b[o + 2] = ((v ushr 16) and 0xFF).toByte()
    b[o + 3] = ((v ushr 24) and 0xFF).toByte()
}

private fun inflate(data: ByteArray): ByteArray {
    val inf = Inflater()
    inf.setInput(data)
    val bos = ByteArrayOutputStream()
    val buf = ByteArray(4096)
    try {
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0) {
                if (inf.needsInput() || inf.needsDictionary()) error("zlib .flg incompleto")
            } else {
                bos.write(buf, 0, n)
            }
        }
    } finally {
        inf.end()
    }
    return bos.toByteArray()
}

private fun deflate(data: ByteArray): ByteArray {
    val d = Deflater(Deflater.BEST_COMPRESSION)
    d.setInput(data)
    d.finish()
    val bos = ByteArrayOutputStream()
    val buf = ByteArray(4096)
    try {
        while (!d.finished()) {
            val n = d.deflate(buf)
            if (n == 0 && d.needsInput()) error("zlib .flg: entrada incompleta")
            bos.write(buf, 0, n)
        }
    } finally {
        d.end()
    }
    return bos.toByteArray()
}
