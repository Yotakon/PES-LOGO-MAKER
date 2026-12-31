package com.peslogomaker.core

import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

/** Un GDB de Kitserver (zip o carpeta): rutas con `/`, buscadas sin distinguir mayúsculas. */
abstract class GdbSource {
    /** Todas las rutas de archivo. */
    protected abstract fun list(): List<String>

    protected abstract fun readActual(path: String): ByteArray

    private val byLower: Map<String, String> by lazy { list().associateBy { it.lowercase() } }

    fun exists(path: String): Boolean = path.lowercase() in byLower

    fun read(path: String): ByteArray = readActual(byLower[path.lowercase()] ?: error("falta $path"))

    /** La carpeta (terminada en `/`, o vacía) que tiene el `map.txt` de `uni` o `boots`. */
    fun findRoot(folder: String): String {
        val wanted = "$folder/map.txt"
        val hit = byLower.keys.filter { it == wanted || it.endsWith("/$wanted") }.minByOrNull { it.length }
            ?: "map.txt".takeIf { it in byLower }
            ?: throw IllegalArgumentException("no hay $folder/map.txt")
        return byLower.getValue(hit).dropLast("map.txt".length)
    }
}

class ZipGdbSource(file: File, charset: Charset = Charsets.ISO_8859_1) : GdbSource(), AutoCloseable {
    private val zip = ZipFile(file, charset)

    override fun list(): List<String> = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()

    override fun readActual(path: String): ByteArray = zip.getInputStream(zip.getEntry(path)).use { it.readBytes() }

    override fun close() = zip.close()
}

class DirGdbSource(private val root: File) : GdbSource() {
    override fun list(): List<String> =
        root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.toList()

    override fun readActual(path: String): ByteArray = File(root, path).readBytes()
}
