package com.peslogomaker.ui

import android.app.Application
import android.graphics.BitmapFactory
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peslogomaker.core.ArgbImage
import com.peslogomaker.core.LogoRenderer
import com.peslogomaker.core.LogoSettings
import com.peslogomaker.core.PngWriter
import com.peslogomaker.core.RenderedLogo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

sealed interface ExportState {
    data object Idle : ExportState
    /** [total] > 0 cuando se procesa una carpeta: [done] imágenes de [total]. */
    data class Working(val done: Int = 0, val total: Int = 0) : ExportState
    data class Done(val message: String) : ExportState
    data class Failed(val message: String) : ExportState
}

/** Una imagen de la carpeta elegida. */
data class ImageEntry(val uri: Uri, val name: String)

/** Carpeta de origen elegida para procesar todas sus imágenes. */
data class FolderInput(val name: String, val images: List<ImageEntry>)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    var source by mutableStateOf<ArgbImage?>(null)
        private set
    var sourceLabel by mutableStateOf("")
        private set
    var loadError by mutableStateOf<String?>(null)
        private set

    /** Si no es null, "Guardar" procesa todas las imágenes de esta carpeta en lugar de la imagen suelta. */
    var folder by mutableStateOf<FolderInput?>(null)
        private set

    var settings by mutableStateOf(LogoSettings())
    var customStretch by mutableStateOf(false)
    var previewSize by mutableIntStateOf(64)
    var baseName by mutableStateOf("logo")

    var preview by mutableStateOf<RenderedLogo?>(null)
        private set
    var rendering by mutableStateOf(false)
        private set

    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    // --- Tema (se guarda en el móvil) ---

    private val prefs = app.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    /** true = oscuro, false = claro, null = el del sistema (hasta que se pulse el sol o la luna). */
    var darkOverride by mutableStateOf<Boolean?>(if (prefs.contains(KEY_DARK)) prefs.getBoolean(KEY_DARK, false) else null)
        private set

    /** Por defecto Material You. En Android 11 o anterior se usa el color sólido guardado. */
    var themeMode by mutableStateOf(if (prefs.getString(KEY_MODE, null) == "solid") ThemeMode.SOLID else ThemeMode.DYNAMIC)
        private set

    var solidIndex by mutableIntStateOf(prefs.getInt(KEY_SOLID, 0).coerceIn(0, RainbowColors.lastIndex))
        private set

    /** Cambia entre claro y oscuro a partir del aspecto que se ve ahora ([currentlyDark]). */
    fun toggleDark(currentlyDark: Boolean) {
        darkOverride = !currentlyDark
        prefs.edit().putBoolean(KEY_DARK, !currentlyDark).apply()
    }

    fun chooseThemeMode(mode: ThemeMode) {
        themeMode = mode
        prefs.edit().putString(KEY_MODE, if (mode == ThemeMode.SOLID) "solid" else "dynamic").apply()
    }

    fun setSolidColor(index: Int) {
        solidIndex = index.coerceIn(0, RainbowColors.lastIndex)
        prefs.edit().putInt(KEY_SOLID, solidIndex).apply()
    }

    @OptIn(FlowPreview::class)
    private fun startPreviewLoop() {
        viewModelScope.launch {
            snapshotFlow { Triple(source, settings, previewSize) }
                .debounce(120)
                .collectLatest { (src, s, size) ->
                    if (src == null) {
                        preview = null
                    } else {
                        rendering = true
                        preview = withContext(Dispatchers.Default) { LogoRenderer.render(src, size, s) }
                        rendering = false
                    }
                }
        }
    }

    private var batchJob: Job? = null
    private var batchDone = 0

    init {
        startPreviewLoop()
    }

    // --- Imagen de origen ---

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            loadError = null
            val result = withContext(Dispatchers.IO) { runCatching { decode(uri) } }
            result.onSuccess { (img, name) ->
                folder = null
                source = img
                sourceLabel = "$name (${img.width}×${img.height})"
                baseName = sanitize(name.substringBeforeLast('.'))
                export = ExportState.Idle
            }.onFailure {
                loadError = "No se pudo abrir la imagen: ${it.message ?: "formato no admitido"}"
            }
        }
    }

    private fun decode(uri: Uri): Pair<ArgbImage, String> {
        val cr = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("no es una imagen")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SOURCE_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val bmp = cr.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) } ?: error("no se pudo decodificar")
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val img = ArgbImage(bmp.width, bmp.height, px)
        bmp.recycle()
        var name = "logo"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        return img to name
    }

    // --- Carpeta de origen ---

    /** Lee las imágenes de [tree] (sin subcarpetas) y usa la primera que se pueda abrir como vista previa. */
    fun loadFolder(tree: Uri) {
        viewModelScope.launch {
            loadError = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = scanFolder(tree)
                    var first: Pair<ArgbImage, ImageEntry>? = null
                    for (entry in input.images) {
                        val img = runCatching { decode(entry.uri).first }.getOrNull()
                        if (img != null) { first = img to entry; break }
                    }
                    if (first == null) error("ninguna imagen de la carpeta se pudo abrir")
                    Triple(input, first.first, first.second)
                }
            }
            result.onSuccess { (input, img, entry) ->
                folder = input
                source = img
                sourceLabel = "Carpeta «${input.name}»: ${input.images.size} imágenes (vista previa con ${entry.name})"
                export = ExportState.Idle
            }.onFailure {
                loadError = "No se pudo usar la carpeta: ${it.message ?: "error desconocido"}"
            }
        }
    }

    private fun scanFolder(tree: Uri): FolderInput {
        val cr = getApplication<Application>().contentResolver
        try {
            cr.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            // Sin permiso persistente la carpeta sirve mientras la app siga abierta.
        }
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)
        val images = ArrayList<ImageEntry>()
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        cr.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val isImage = mime.startsWith("image/") || name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
                if (isImage) images.add(ImageEntry(DocumentsContract.buildDocumentUriUsingTree(tree, id), name))
            }
        }
        if (images.isEmpty()) error("la carpeta no tiene imágenes (PNG, JPG, WebP, BMP o GIF)")
        images.sortBy { it.name.lowercase() }
        val rootName = cr.query(
            DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "carpeta"
        return FolderInput(rootName, images)
    }

    // --- Exportar ---

    /** Nombre de archivo propuesto para el tamaño elegido. */
    fun suggestedFileName(): String = "${sanitize(baseName)}_$previewSize.png"

    /** Genera el tamaño elegido y lo guarda en [target], un archivo creado con el selector del sistema. */
    fun exportTo(target: Uri) {
        val src = source ?: return
        val s = settings
        val size = previewSize
        viewModelScope.launch {
            export = ExportState.Working()
            val result = withContext(Dispatchers.IO) { runCatching { doExport(target, src, s, size) } }
            export = result.fold(
                onSuccess = { ExportState.Done(it) },
                onFailure = { ExportState.Failed(it.message ?: "error al guardar") },
            )
        }
    }

    private fun doExport(target: Uri, src: ArgbImage, s: LogoSettings, size: Int): String {
        val cr = getApplication<Application>().contentResolver
        val r = LogoRenderer.render(src, size, s)
        val png = PngWriter.write(r.indexed)
        cr.openOutputStream(target, "wt").use { out -> out?.write(png) ?: error("no se pudo escribir el archivo") }
        return "Guardado ${size}×$size · ${r.indexed.opaqueColors} colores (máx. ${r.colorLimit}) · ${png.size} B"
    }

    /**
     * Procesa todas las imágenes de la carpeta de origen con los ajustes actuales y guarda el tamaño elegido en
     * [dest] como `nombre_<tamaño>.png`. Una imagen que falle no detiene a las demás.
     */
    fun exportFolderTo(dest: Uri) {
        val input = folder ?: return
        val s = settings
        val size = previewSize
        batchDone = 0
        batchJob = viewModelScope.launch {
            export = ExportState.Working(0, input.images.size)
            try {
                val message = withContext(Dispatchers.IO) { doBatch(dest, input, s, size) }
                export = ExportState.Done(message)
            } catch (e: CancellationException) {
                export = ExportState.Done("Cancelado. Se guardaron $batchDone de ${input.images.size} imágenes.")
                throw e
            } catch (e: Exception) {
                export = ExportState.Failed(e.message ?: "error al guardar")
            }
        }
    }

    fun cancelExport() {
        batchJob?.cancel()
    }

    private suspend fun doBatch(dest: Uri, input: FolderInput, s: LogoSettings, size: Int): String {
        val cr = getApplication<Application>().contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(dest, DocumentsContract.getTreeDocumentId(dest))
        val failures = ArrayList<String>()
        var ok = 0
        for ((i, entry) in input.images.withIndex()) {
            currentCoroutineContext().ensureActive()
            try {
                val img = decode(entry.uri).first
                val png = PngWriter.write(LogoRenderer.render(img, size, s).indexed)
                val outName = "${sanitize(entry.name.substringBeforeLast('.'))}_$size.png"
                val file = DocumentsContract.createDocument(cr, parent, "image/png", outName)
                    ?: error("no se pudo crear $outName")
                cr.openOutputStream(file, "wt").use { out -> out?.write(png) ?: error("no se pudo escribir $outName") }
                ok++
                batchDone = ok
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures.add("${entry.name}: ${e.message ?: "error"}")
            }
            export = ExportState.Working(i + 1, input.images.size)
        }
        if (ok == 0) error("No se pudo guardar ninguna imagen.\n" + failures.take(5).joinToString("\n"))
        return buildString {
            append("Listo: $ok de ${input.images.size} imágenes guardadas a ${size}×$size.")
            if (failures.isNotEmpty()) {
                append("\nNo se pudieron procesar ${failures.size}:\n")
                append(failures.take(5).joinToString("\n"))
                if (failures.size > 5) append("\n…")
            }
        }
    }

    private fun sanitize(s: String): String =
        s.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(48).ifEmpty { "logo" }

    companion object {
        /** Lado máximo al que se decodifica el origen: de sobra para 512 px y cabe en memoria. */
        const val MAX_SOURCE_SIDE = 1536

        private const val KEY_DARK = "oscuro"
        private const val KEY_MODE = "modo_tema"
        private const val KEY_SOLID = "color_solido"

        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")
    }
}
