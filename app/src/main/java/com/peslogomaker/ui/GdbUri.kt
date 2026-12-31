package com.peslogomaker.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.peslogomaker.core.GdbSource
import com.peslogomaker.core.ZipGdbSource
import java.io.File

/** GDB elegido como carpeta con el selector de Android. */
private class TreeGdbSource(private val context: Context, private val tree: Uri) : GdbSource() {
    private val uris = HashMap<String, Uri>()

    override fun list(): List<String> {
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to ""))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        while (pending.isNotEmpty()) {
            val (doc, prefix) = pending.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, doc)
            context.contentResolver.query(children, columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!name.startsWith(".")) pending.add(c.getString(0) to "$prefix$name/")
                    } else {
                        uris["$prefix$name"] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                    }
                }
            }
        }
        return uris.keys.toList()
    }

    override fun readActual(path: String): ByteArray =
        context.contentResolver.openInputStream(uris.getValue(path))!!.use { it.readBytes() }
}

/** Abre un GDB (zip o carpeta), lo usa y lo cierra. */
internal fun <T> withGdb(context: Context, uri: Uri, folder: Boolean, block: (GdbSource) -> T): T {
    if (folder) return block(TreeGdbSource(context, uri))
    val tmp = File(context.cacheDir, "gdb-import.zip")
    try {
        context.contentResolver.openInputStream(uri)!!.use { src -> tmp.outputStream().use { src.copyTo(it) } }
        return ZipGdbSource(tmp).use(block)
    } finally {
        tmp.delete()
    }
}

/** Texto de los avisos de una importación (los primeros). */
internal fun warningText(warnings: List<String>): String =
    if (warnings.isEmpty()) "" else "\n${warnings.size} avisos:\n" + warnings.take(8).joinToString("\n")
