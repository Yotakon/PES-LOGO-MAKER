package com.peslogomaker.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * PNG de paleta (color type 3). Con 16 colores o menos usa 4 bits por píxel; si no, 8 bits.
 * La transparencia va en el chunk tRNS y solo afecta al índice 0.
 * PES Fan Editor rechaza los PNG que no sean indexados.
 */
object PngWriter {

    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    fun write(img: IndexedImage): ByteArray {
        val bitDepth = if (img.palette.size <= 16) 4 else 8
        val entries = if (bitDepth == 4) 16 else img.palette.size
        require(img.palette.size <= (1 shl bitDepth))

        val out = ByteArrayOutputStream()
        out.write(SIGNATURE)

        val ihdr = ByteArray(13)
        putInt(ihdr, 0, img.width)
        putInt(ihdr, 4, img.height)
        ihdr[8] = bitDepth.toByte()
        ihdr[9] = 3 // paleta
        chunk(out, "IHDR", ihdr)

        val plte = ByteArray(entries * 3)
        for (i in 0 until entries) {
            val c = if (i < img.palette.size) img.palette[i] else 0
            plte[i * 3] = (c shr 16).toByte()
            plte[i * 3 + 1] = (c shr 8).toByte()
            plte[i * 3 + 2] = c.toByte()
        }
        chunk(out, "PLTE", plte)

        val alfas = img.alphas
        if (alfas != null) {
            // Alfa por entrada (bordes suaves): se escribe hasta la ultima entrada no opaca.
            var ultima = -1
            for (i in alfas.indices) if (alfas[i] != 255) ultima = i
            if (ultima >= 0) chunk(out, "tRNS", ByteArray(ultima + 1) { alfas[it].toByte() })
        } else if (img.transparentIndex >= 0) {
            // Entradas 0..transparentIndex; las siguientes quedan opacas por defecto.
            val trns = ByteArray(img.transparentIndex + 1) { 0xFF.toByte() }
            trns[img.transparentIndex] = 0
            chunk(out, "tRNS", trns)
        }

        val rowBytes = (img.width * bitDepth + 7) / 8
        val raw = ByteArray((rowBytes + 1) * img.height)
        for (y in 0 until img.height) {
            val base = y * (rowBytes + 1)
            raw[base] = 0 // filtro "none"
            for (x in 0 until img.width) {
                val v = img.indices[y * img.width + x].toInt() and 0xFF
                if (bitDepth == 8) {
                    raw[base + 1 + x] = v.toByte()
                } else {
                    val bi = base + 1 + x / 2
                    raw[bi] = (raw[bi].toInt() or (if (x % 2 == 0) v shl 4 else v)).toByte()
                }
            }
        }
        chunk(out, "IDAT", deflate(raw))
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun deflate(data: ByteArray): ByteArray {
        val d = Deflater(9)
        d.setInput(data)
        d.finish()
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!d.finished()) bos.write(buf, 0, d.deflate(buf))
        d.end()
        return bos.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val len = ByteArray(4)
        putInt(len, 0, data.size)
        out.write(len)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        val c = ByteArray(4)
        putInt(c, 0, crc.value.toInt())
        out.write(c)
    }

    private fun putInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 24).toByte()
        b[off + 1] = (v ushr 16).toByte()
        b[off + 2] = (v ushr 8).toByte()
        b[off + 3] = v.toByte()
    }
}
