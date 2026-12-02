package com.peslogomaker.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peslogomaker.R
import com.peslogomaker.core.ArgbImage
import com.peslogomaker.core.KitAtlas
import com.peslogomaker.core.KitProcessor
import com.peslogomaker.core.PngWriter
import com.peslogomaker.core.Quantizer
import com.peslogomaker.core.ResizeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ajustes de la pestaña Kits. */
data class KitSettings(
    /** Aplica la mascara de arrugas del juego (multiplicar). */
    val arrugas: Boolean = true,
    /** Contraste de las arrugas: 1 = tal cual; mas de 1 las marca mas. */
    val fuerza: Double = 1.3,
    /** Tramado para que la paleta de 224/256 colores no saque bandas. */
    val dither: Boolean = true,
    /** Dibuja las fronteras de las celdas en la vista previa. */
    val guias: Boolean = true,
    /** Paso alto extra sobre la mascara, en px (0 = tal cual, 4 = medio, 8 = fino). */
    val detalle: Int = 0,
) {
    companion object {
        val FUERZAS = listOf(0.7, 1.0, 1.3, 1.6, 2.0)
        val DETALLES = listOf(0, 4, 8)
        fun nombreDetalle(v: Int) = when (v) {
            0 -> "Suave"
            4 -> "Medio"
            else -> "Fino"
        }
    }
}

private data class Job(
    val source: ArgbImage?,
    val arrugas: Boolean,
    val fuerza: Double,
    val dither: Boolean,
    val detalle: Int,
)

class KitsViewModel(app: Application) : AndroidViewModel(app) {

    var source by mutableStateOf<ArgbImage?>(null)
        private set
    var sourceLabel by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var settings by mutableStateOf(KitSettings())
    var baseName by mutableStateOf("kit")

    var preview by mutableStateOf<ArgbImage?>(null)
        private set
    var working by mutableStateOf(false)
        private set

    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    /** Mascara de arrugas: kit blanco sacado de las texturas del propio juego. */
    private val mascara: ArgbImage? by lazy { cargarMascara() }

    /** Kit blanco elegido por el usuario (sustituye a la mascara del juego). */
    var mascaraPropia by mutableStateOf<ArgbImage?>(null)
        private set
    var mascaraLabel by mutableStateOf("")

    /** false si no hay mascara que aplicar (la app sigue funcionando sin arrugas). */
    val tieneMascara: Boolean get() = mascaraPropia != null || mascara != null

    /** Mascara ya preparada para un detalle dado (se cachea, que el paso alto cuesta). */
    private var mascaraCache: ArgbImage? = null
    private var mascaraCacheKey: Pair<Int, Int>? = null

    private fun mascaraPara(detalle: Int): ArgbImage? {
        val base = mascaraPropia ?: mascara ?: return null
        val key = System.identityHashCode(base) to detalle
        if (mascaraCache != null && mascaraCacheKey == key) return mascaraCache
        val m = if (detalle > 0) KitProcessor.pasoAlto(KitProcessor.normalizarCeldas(base), detalle) else base
        mascaraCache = m
        mascaraCacheKey = key
        return m
    }

    private fun cargarMascara(): ArgbImage? = runCatching {
        val bmp = BitmapFactory.decodeResource(getApplication<Application>().resources, R.drawable.arrugas_psp)
            ?: return null
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val img = ArgbImage(bmp.width, bmp.height, px)
        bmp.recycle()
        img
    }.getOrNull()

    @OptIn(FlowPreview::class)
    private fun startPreviewLoop() {
        viewModelScope.launch {
            snapshotFlow { Job(source, settings.arrugas, settings.fuerza, settings.dither, settings.detalle) }
                .debounce(80)
                .collectLatest { job ->
                    val src = job.source
                    if (src == null) {
                        preview = null
                    } else {
                        working = true
                        preview = withContext(Dispatchers.Default) {
                            procesar(src, job.arrugas, job.fuerza, job.dither, job.detalle)
                        }
                        working = false
                    }
                }
        }
    }

    init {
        startPreviewLoop()
    }

    private fun procesar(src: ArgbImage, arrugas: Boolean, fuerza: Double, dither: Boolean, detalle: Int): ArgbImage {
        var img = KitProcessor.aAtlas(src, ResizeFilter.BICUBIC)
        val m = if (arrugas) mascaraPara(detalle) else null
        if (m != null) img = KitProcessor.arrugas(img, m, fuerza, dither)
        return img
    }

    /** Carga un kit blanco (PNG 512x256 o 1024x512) para usarlo como mascara. */
    fun loadMascara(uri: Uri) {
        viewModelScope.launch {
            error = null
            val res = withContext(Dispatchers.IO) { runCatching { decode(uri) } }
            res.onSuccess { (img, name) ->
                mascaraPropia = KitProcessor.mascaraDesdeBlanco(img, 0)
                mascaraLabel = "$name (${img.width}×${img.height})"
                mascaraCache = null
                mascaraCacheKey = null
                export = ExportState.Idle
            }.onFailure {
                error = "No se pudo abrir el kit blanco: ${it.message ?: "formato no admitido"}"
            }
        }
    }

    fun usarMascaraDelJuego() {
        mascaraPropia = null
        mascaraLabel = ""
        mascaraCache = null
        mascaraCacheKey = null
    }

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            error = null
            val res = withContext(Dispatchers.IO) { runCatching { decode(uri) } }
            res.onSuccess { (img, name) ->
                source = img
                val aviso = when {
                    img.width == KitAtlas.WIDTH && img.height == KitAtlas.HEIGHT -> ""
                    img.width == KitAtlas.WIDTH * 2 && img.height == KitAtlas.HEIGHT * 2 ->
                        " — kit de PC (1024×512): se reduce al atlas del juego"
                    else -> " — no es 512×256 ni 1024×512: revisa que sea un kit"
                }
                sourceLabel = "$name (${img.width}×${img.height})$aviso"
                baseName = sanitize(name.substringBeforeLast('.'))
                export = ExportState.Idle
            }.onFailure {
                error = "No se pudo abrir la imagen: ${it.message ?: "formato no admitido"}"
            }
        }
    }

    private fun decode(uri: Uri): Pair<ArgbImage, String> {
        val cr = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("no es una imagen")
        var sample = 1
        // Con 4096 de lado sobra para un kit de 1024x512 y se evita cargar fotos enormes.
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = cr.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("no se pudo decodificar")
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val img = ArgbImage(bmp.width, bmp.height, px)
        bmp.recycle()
        var name = "kit"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        return img to name
    }

    fun suggestedFileName(): String = "${baseName.ifBlank { "kit" }}.png"

    /** Guarda la vista previa como PNG indexado (256 colores). */
    fun exportTo(uri: Uri) {
        val img = source?.let { procesar(it, settings.arrugas, settings.fuerza, settings.dither, settings.detalle) } ?: preview
        if (img == null) {
            export = ExportState.Failed("Elige antes un kit.")
            return
        }
        viewModelScope.launch {
            export = ExportState.Working()
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val indexed = Quantizer.quantize(img, 256, false, 6)
                    val png = PngWriter.write(indexed)
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(png) }
                        ?: error("no se pudo abrir el archivo de destino")
                    "${suggestedFileName()} (${indexed.colorCount} colores, ${indexed.width}×${indexed.height})"
                }
            }
            export = res.fold(
                { ExportState.Done("Guardado $it") },
                { ExportState.Failed("No se pudo guardar: ${it.message ?: "error desconocido"}") },
            )
        }
    }

    private fun sanitize(s: String): String = s.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
}
