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
import com.peslogomaker.core.LogosP6Pak
import com.peslogomaker.core.RenderedLogo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/** Editor de `assets/logos.p6pak` de PES6 RECOMP PSP (docs/80). */
class LogosP6PakViewModel(app: Application) : AndroidViewModel(app) {

    var logos by mutableStateOf<LogosP6Pak?>(null)
        private set
    /** Se incrementa al abrir o sustituir un logo: fuerza a recomponer las vistas previas. */
    var revision by mutableIntStateOf(0)
        private set

    var fileName by mutableStateOf("logos.p6pak")
        private set
    var fileInfo by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var selectedId by mutableIntStateOf(0)
        private set

    var source by mutableStateOf<ArgbImage?>(null)
        private set
    var sourceLabel by mutableStateOf("")
        private set
    /** Imagen 32×32 opcional para el banco pequeño (si no, se reduce la de 64×64). */
    var source32 by mutableStateOf<ArgbImage?>(null)
        private set
    var source32Label by mutableStateOf("")
        private set
    var settings by mutableStateOf(LogoSettings(colors = 128))
    var preview by mutableStateOf<RenderedLogo?>(null)
        private set
    var rendering by mutableStateOf(false)
        private set
    var applied by mutableStateOf(false)
        private set
    var appliedMessage by mutableStateOf("")
        private set

    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    @OptIn(FlowPreview::class)
    private fun startPreviewLoop() {
        viewModelScope.launch {
            snapshotFlow { Triple(source, settings, selectedId) }
                .debounce(100)
                .collectLatest { (src, s, _) ->
                    if (src == null) {
                        preview = null
                    } else {
                        rendering = true
                        preview = withContext(Dispatchers.Default) {
                            LogoRenderer.render(
                                src, 64, s,
                                colorLimit = s.colors.coerceIn(2, 255),
                                softAlpha = true,
                            )
                        }
                        rendering = false
                    }
                }
        }
    }

    init {
        startPreviewLoop()
    }

    fun loadP6Pak(uri: Uri) {
        viewModelScope.launch {
            error = null
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.use { it.readBytes() } ?: error("no se pudo leer el archivo")
                    val name = displayName(uri, "logos.p6pak")
                    val set = LogosP6Pak.fromBytes(bytes)
                    Triple(set, name, bytes.size)
                }
            }
            res.onSuccess { (set, name, size) ->
                show(set, if (name.lowercase().endsWith(".p6pak")) name else "logos.p6pak", size)
            }.onFailure {
                error = "No se pudo abrir el P6PAK: ${it.message ?: "formato no admitido"}"
            }
        }
    }

    var creating by mutableStateOf(false)
        private set

    /** Crea el `logos.p6pak` por defecto a partir de la ISO original (falta guardarlo). */
    fun createFromIso(uri: Uri) {
        if (creating) return
        creating = true
        viewModelScope.launch {
            error = null
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val pfd = getApplication<Application>().contentResolver.openFileDescriptor(uri, "r")
                        ?: error("no se pudo leer la ISO")
                    val bytes = pfd.use { fd ->
                        java.io.FileInputStream(fd.fileDescriptor).use { LogosP6Pak.p6PakFromIso(it.channel) }
                    }
                    LogosP6Pak.fromBytes(bytes) to bytes.size
                }
            }
            res.onSuccess { (set, size) ->
                show(set, "logos.p6pak", size)
                fileInfo += " · creado desde la ISO, falta guardar"
            }.onFailure {
                error = "No se pudo crear desde la ISO: ${it.message ?: "formato no admitido"}"
            }
            creating = false
        }
    }

    private fun show(set: LogosP6Pak, name: String, size: Int) {
        logos = set
        revision++
        fileName = name
        fileInfo = "${set.totalLogos} logos (${set.flagIds.size} banderas, ${set.crestIds.size} escudos) · $size B"
        if (selectedId !in set.logoIds) selectedId = set.logoIds.firstOrNull() ?: 0
        source = null
        sourceLabel = ""
        source32 = null
        source32Label = ""
        preview = null
        applied = false
        appliedMessage = ""
        export = ExportState.Idle
    }

    fun selectLogo(id: Int) {
        val set = logos ?: return
        if (id in set.logoIds) {
            selectedId = id
            applied = false
        }
    }

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            error = null
            val res = withContext(Dispatchers.IO) { runCatching { decode(uri) } }
            res.onSuccess { (img, name) ->
                source = img
                sourceLabel = "$name (${img.width}×${img.height})"
                applied = false
                appliedMessage = ""
                export = ExportState.Idle
            }.onFailure {
                error = "No se pudo abrir la imagen: ${it.message ?: "formato no admitido"}"
            }
        }
    }

    fun loadImage32(uri: Uri) {
        viewModelScope.launch {
            error = null
            val res = withContext(Dispatchers.IO) { runCatching { decode(uri) } }
            res.onSuccess { (img, name) ->
                source32 = img
                source32Label = "$name (${img.width}×${img.height})"
                applied = false
                appliedMessage = ""
                export = ExportState.Idle
            }.onFailure {
                error = "No se pudo abrir la imagen 32×32: ${it.message ?: "formato no admitido"}"
            }
        }
    }

    fun applyToLogo() {
        val set = logos ?: return
        val p = preview ?: return
        runCatching { set.update(selectedId, p.preview, source32) }
            .onSuccess { ch ->
                revision++
                applied = true
                appliedMessage = buildString {
                    append("Cambio aplicado al logo ${selectedId}: paleta reutilizada=${ch.reused}, nuevas=${ch.added}")
                    if (ch.approximated > 0) {
                        append(", aproximadas=${ch.approximated} (paleta compartida llena; " +
                            "solo cambiaron píxeles de este logo)")
                    }
                }
                export = ExportState.Idle
            }
            .onFailure { error = it.message ?: "no se pudo aplicar el logo" }
    }

    fun save(target: Uri) {
        val set = logos ?: return
        viewModelScope.launch {
            export = ExportState.Working()
            val res = withContext(Dispatchers.Default) {
                runCatching {
                    val bytes = set.toBytes()
                    val cr = getApplication<Application>().contentResolver
                    cr.openOutputStream(target, "wt").use { out ->
                        out?.write(bytes) ?: error("no se pudo escribir el archivo")
                    }
                    "Guardado $fileName: ${set.totalLogos} logos · ${bytes.size} B"
                }
            }
            export = res.fold(
                onSuccess = { ExportState.Done(it) },
                onFailure = { ExportState.Failed(it.message ?: "error al guardar") },
            )
        }
    }

    private fun displayName(uri: Uri, fallback: String): String {
        val cr = getApplication<Application>().contentResolver
        var name = fallback
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        return name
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
        val bmp = cr.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("no se pudo decodificar")
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val img = ArgbImage(bmp.width, bmp.height, px)
        bmp.recycle()
        return img to displayName(uri, "logo")
    }

    companion object {
        private const val MAX_SOURCE_SIDE = 1536
    }
}
