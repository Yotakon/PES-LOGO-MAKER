package com.peslogomaker.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BootsP6PakTest {
    private class FakeSource(private val files: Map<String, ByteArray>) : GdbSource() {
        override fun list(): List<String> = files.keys.toList()
        override fun readActual(path: String): ByteArray = files.getValue(path)
    }

    private fun png(color: Int): PixelImage =
        PixelImage(170, 256, IntArray(170 * 256) { color })

    private fun decoded(img: PixelImage): (ByteArray) -> PixelImage? = { img }

    @Test
    fun importMapPerPlayerThenWritePakByIdAndExport() {
        val a = png(0xFF102030.toInt())
        val b = png(0xFF405060.toInt())
        // map.txt de PC: comentarios, comillas, sin comillas, barra invertida y Latin-1.
        val map = ("# Bootserver map\r\n" +
            "195,\"sub\\nike azul.png\"  # Henry\r\n" +
            "1044, adidas rojo.png # Ronaldinho\r\n" +
            "195,\"otro.png\"\r\n" + // jugador repetido: gana la primera línea
            "7,\"no existe.png\"\r\n" +
            "8,\"botín.png\"\r\n").toByteArray(Charsets.ISO_8859_1)
        val source = FakeSource(
            mapOf(
                "GDB/boots/map.txt" to map,
                "GDB/boots/sub/nike azul.png" to byteArrayOf(1),
                "GDB/boots/adidas rojo.png" to byteArrayOf(2),
                "GDB/boots/botín.png" to byteArrayOf(3),
            ),
        )
        val pak = BootsP6Pak()
        val decode: (ByteArray) -> PixelImage? = { raw ->
            when (raw[0].toInt()) {
                1 -> a
                2 -> b
                else -> b
            }
        }
        val report = pak.import(source, decode)
        assertEquals(3, report.players)
        assertEquals(setOf(195, 1044, 8), pak.assigned.keys)
        assertContentEquals(BootsP6Pak.encodePng(BootsP6Pak.compose(a)!!), pak.boot(195))
        assertContentEquals(BootsP6Pak.encodePng(BootsP6Pak.compose(b)!!), pak.boot(1044))
        assertEquals(1, report.warnings.size)

        // Guardar: una textura (tipo 13) y un mapa (tipo 14) por ID de jugador, con su mismo ID.
        val bytes = ByteArrayOutputStream().also { pak.write(it) }.toByteArray()
        val n = le(bytes, 8)
        assertEquals(6, n)
        val tex = HashMap<Int, Int>()
        val maps = HashMap<Int, Int>()
        for (i in 0 until n) {
            val p = 16 + 32 * i
            val id = le(bytes, p)
            val type = le(bytes, p + 4)
            val off = le(bytes, p + 12)
            if (type == 13) tex[id and 0xFFFFFF] = off
            if (type == 14) maps[id and 0xFFFFFF] = le(bytes, off)
        }
        assertEquals(setOf(195, 1044, 8), tex.keys)
        assertEquals(tex.keys, maps.keys)
        for (p in maps.keys) assertEquals(p, maps[p])

        // Reabrir conserva los botines por jugador.
        val again = BootsP6Pak.open(bytes)
        assertEquals(setOf(195, 1044, 8), again.assigned.keys)
        assertContentEquals(pak.boot(195), again.boot(195))

        // Exportar: map.txt con un archivo por jugador y los PNG.
        val zipBytes = ByteArrayOutputStream().also { pak.export(it) { raw -> decode(raw) } }.toByteArray()
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(zipBytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                entries[e.name] = z.readBytes()
            }
        }
        val text = String(entries.getValue("boots/map.txt"), Charsets.UTF_8)
        assertTrue(text.lines().any { it.startsWith("195,\"nike azul.png\"") }, text)
        assertTrue(text.lines().any { it.startsWith("1044,\"adidas rojo.png\"") }, text)
        assertTrue(text.lines().any { it.startsWith("8,\"botín.png\"") }, text)
        assertNotNull(entries["boots/nike azul.png"])
        assertNotNull(entries["boots/botín.png"])
        val exported = BootsP6Pak()
        val zipSource = object : GdbSource() {
            override fun list(): List<String> = entries.keys.toList()
            override fun readActual(path: String): ByteArray = entries.getValue(path)
        }
        val r2 = exported.import(zipSource) { raw -> a }
        assertEquals(3, r2.players)
    }

    @Test
    fun openRejectsMissingOrWrongTextures() {
        val pak = BootsP6Pak()
        pak.setBoot(10, BootsP6Pak.encodePng(PixelImage(256, 128, IntArray(256 * 128))))
        val bytes = ByteArrayOutputStream().also { pak.write(it) }.toByteArray()
        val open = BootsP6Pak.open(bytes)
        assertEquals(listOf(10), open.playerIds)

    }



    private fun le(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
        ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
}
