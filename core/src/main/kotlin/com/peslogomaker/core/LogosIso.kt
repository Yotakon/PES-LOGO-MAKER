package com.peslogomaker.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Saca de la ISO original de PES6 PSP los bancos .flg de escudos y banderas (entradas 2347 y 2350 de
 * `0_text.afs`, igual que `tools/logos_pack.py from-iso` de PES6-RECOMP-PSP).
 */
internal object LogosIso {
    private const val SECTOR = 2048
    private const val SLOT = 0x8000L

    fun banks(iso: FileChannel): Map<Int, ByteArray> {
        val pvd = read(iso, 16L * SECTOR, SECTOR)
        require(String(pvd, 1, 5, Charsets.US_ASCII) == "CD001") { "no es una ISO (un CSO hay que pasarlo a ISO)" }
        var lba = le32(pvd, 158)
        var len = le32(pvd, 166)
        for (part in listOf("PSP_GAME", "USRDIR", "0_text.afs")) {
            val found = find(iso, lba, len, part) ?: error("la ISO no tiene $part: no es PES6 de PSP")
            lba = found.first
            len = found.second
        }
        val afs = lba * SECTOR
        return listOf(2347, 2350).associateWith { slot ->
            val at = afs + slot * SLOT
            require(at + 8 <= iso.size()) { "la ISO no es PES6 de PSP (ULES00476)" }
            val head = read(iso, at, 8)
            val size = le32(head, 4) + 0x20
            require(le32(head, 0) == 0x500L && size in 0x50..0x80000 && at + size <= iso.size()) {
                "la ISO no es PES6 de PSP (ULES00476)"
            }
            read(iso, at, size.toInt())
        }
    }

    /** (sector, tamaño) de `name` dentro del directorio que empieza en `lba`. */
    private fun find(iso: FileChannel, lba: Long, len: Long, name: String): Pair<Long, Long>? {
        require(len in 0..(1L shl 22)) { "directorio de la ISO dañado" }
        for (s in 0 until len step SECTOR.toLong()) {
            val sec = read(iso, lba * SECTOR + s, SECTOR)
            var o = 0
            while (o < SECTOR) {
                val n = sec[o].toInt() and 0xFF
                if (n < 34 || o + n > SECTOR) break
                val nameLen = sec[o + 32].toInt() and 0xFF
                if (33 + nameLen <= n) {
                    val entry = String(sec, o + 33, nameLen, Charsets.ISO_8859_1).substringBefore(';').trimEnd('.')
                    if (entry.equals(name, ignoreCase = true)) return le32(sec, o + 2) to le32(sec, o + 10)
                }
                o += n
            }
        }
        return null
    }

    private fun read(iso: FileChannel, at: Long, n: Int): ByteArray {
        val buf = ByteBuffer.allocate(n)
        while (buf.hasRemaining()) {
            require(iso.read(buf, at + buf.position()) >= 0) { "la ISO está incompleta" }
        }
        return buf.array()
    }

    private fun le32(b: ByteArray, o: Int): Long =
        ByteBuffer.wrap(b, o, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
}
