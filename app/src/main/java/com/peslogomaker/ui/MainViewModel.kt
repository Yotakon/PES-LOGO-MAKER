package com.peslogomaker.ui

import android.app.Application
import android.graphics.BitmapFactory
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
import com.peslogomaker.core.LogoSizes
import com.peslogomaker.core.PngWriter
import com.peslogomaker.core.ReleaseInfo
import com.peslogomaker.core.RenderedLogo
import com.peslogomaker.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: ReleaseInfo, val hint: String? = null) : UpdateState
    data class Downloading(val info: ReleaseInfo, val progress: Float) : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState
}

sealed interface ExportState {
    data object Idle : ExportState
    data object Working : ExportState
    data class Done(val message: String) : ExportState
    data class Failed(val message: String) : ExportState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    var source by mutableStateOf<ArgbImage?>(null)
        private set
    var sourceLabel by mutableStateOf("")
        private set
    var loadError by mutableStateOf<String?>(null)
        private set

    var settings by mutableStateOf(LogoSettings())
    var customStretch by mutableStateOf(false)
    var previewSize by mutableIntStateOf(64)
    var baseName by mutableStateOf("logo")

    var preview by mutableStateOf<RenderedLogo?>(null)
        private set
    var rendering by mutableStateOf(false)
        private set

    var update by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    val versionName: String = runCatching { Updater.currentVersion(app) }.getOrDefault("?")

    private var checkedOnStart = false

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

    init {
        startPreviewLoop()
    }

    // --- Imagen de origen ---

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            loadError = null
            val result = withContext(Dispatchers.IO) { runCatching { decode(uri) } }
            result.onSuccess { (img, name) ->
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

    // --- Exportar ---

    /** Genera los seis tamaños y los guarda en una carpeta nueva dentro de [tree]. */
    fun exportTo(tree: Uri) {
        val src = source ?: return
        val s = settings
        val name = sanitize(baseName)
        viewModelScope.launch {
            export = ExportState.Working
            val result = withContext(Dispatchers.IO) { runCatching { doExport(tree, src, s, name) } }
            export = result.fold(
                onSuccess = { ExportState.Done(it) },
                onFailure = { ExportState.Failed(it.message ?: "error al guardar") },
            )
        }
    }

    private fun doExport(tree: Uri, src: ArgbImage, s: LogoSettings, name: String): String {
        val cr = getApplication<Application>().contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val dir = DocumentsContract.createDocument(cr, root, DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: error("no se pudo crear la carpeta")
        val report = StringBuilder()
        for (size in LogoSizes.ALL) {
            val r = LogoRenderer.render(src, size, s)
            val png = PngWriter.write(r.indexed)
            val file = DocumentsContract.createDocument(cr, dir, "image/png", "${name}_${size}.png")
                ?: error("no se pudo crear ${name}_$size.png")
            cr.openOutputStream(file, "wt").use { out -> out?.write(png) ?: error("no se pudo escribir ${name}_$size.png") }
            report.append("${size}×$size · ${r.indexed.opaqueColors} colores (máx. ${r.colorLimit}) · ${png.size} B\n")
        }
        return "Guardado en la carpeta «$name»:\n$report".trimEnd()
    }

    // --- Actualizaciones ---

    /** Una sola búsqueda automática por arranque. */
    fun checkOnStart() {
        if (checkedOnStart) return
        checkedOnStart = true
        checkUpdate()
    }

    fun checkUpdate() {
        if (update is UpdateState.Checking || update is UpdateState.Downloading || update is UpdateState.Installing) return
        update = UpdateState.Checking
        viewModelScope.launch {
            update = withContext(Dispatchers.IO) {
                runCatching { Updater.findUpdate(getApplication()) }.fold(
                    onSuccess = { if (it == null) UpdateState.UpToDate else UpdateState.Available(it) },
                    onFailure = { UpdateState.Failed(it.message ?: "sin conexión") },
                )
            }
        }
    }

    fun startUpdate() {
        val info = (update as? UpdateState.Available)?.info ?: return
        val app = getApplication<Application>()
        if (!Updater.canInstall(app)) {
            update = UpdateState.Available(
                info,
                "Android necesita tu permiso: activa «Permitir de esta fuente» en la pantalla que se abre y vuelve a pulsar Actualizar.",
            )
            Updater.openInstallPermissionSettings(app)
            return
        }
        update = UpdateState.Downloading(info, 0f)
        viewModelScope.launch {
            update = withContext(Dispatchers.IO) {
                runCatching {
                    val file = Updater.download(app, info) { p -> update = UpdateState.Downloading(info, p) }
                    Updater.verifyApk(app, file)
                    Updater.install(app, file)
                }.fold(
                    onSuccess = { UpdateState.Installing },
                    onFailure = { UpdateState.Failed(it.message ?: "error al actualizar") },
                )
            }
        }
    }

    private fun sanitize(s: String): String =
        s.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(48).ifEmpty { "logo" }

    companion object {
        /** Lado máximo al que se decodifica el origen: de sobra para 512 px y cabe en memoria. */
        const val MAX_SOURCE_SIDE = 1536
    }
}
