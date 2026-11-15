package com.peslogomaker.ui

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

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

    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    val versionName: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: "?"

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

    /** Nombre de archivo propuesto para el tamaño elegido. */
    fun suggestedFileName(): String = "${sanitize(baseName)}_$previewSize.png"

    /** Genera el tamaño elegido y lo guarda en [target], un archivo creado con el selector del sistema. */
    fun exportTo(target: Uri) {
        val src = source ?: return
        val s = settings
        val size = previewSize
        viewModelScope.launch {
            export = ExportState.Working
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

    private fun sanitize(s: String): String =
        s.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(48).ifEmpty { "logo" }

    companion object {
        /** Lado máximo al que se decodifica el origen: de sobra para 512 px y cabe en memoria. */
        const val MAX_SOURCE_SIDE = 1536
    }
}
