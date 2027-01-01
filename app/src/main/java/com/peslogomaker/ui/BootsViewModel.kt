package com.peslogomaker.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peslogomaker.core.BootsP6Pak
import com.peslogomaker.core.PixelImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Lo que muestra la pantalla: el botín de cada jugador (ID -> PNG 256×128), copiado para la UI. */
data class BootsState(val boots: Map<Int, ByteArray>)

/** Crea y edita `assets/boots.p6pak` con un botín por ID de jugador. */
class BootsViewModel(app: Application) : AndroidViewModel(app) {

    private var pak = BootsP6Pak()
    var state by mutableStateOf(BootsState(emptyMap()))
        private set
    var player by mutableIntStateOf(0)
    var query by mutableStateOf("")
    var onlyAssigned by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun new() = work("No se pudo crear") {
        pak = BootsP6Pak()
        "Archivo nuevo"
    }

    fun open(uri: Uri) = work("No se pudo abrir") {
        pak = BootsP6Pak.open(read(uri))
        "Abierto: ${pak.assigned.size} jugadores con botín"
    }

    fun import(uri: Uri, folder: Boolean) = work("No se pudo importar map.txt") {
        val report = withGdb(getApplication(), uri, folder) { pak.import(it, ::decode) }
        "Importado: ${report.players} jugadores con botín (${report.files} PNG) (falta guardar)" +
            warningText(report.warnings)
    }

    /** Pone al jugador elegido un PNG propio, como una línea de map.txt. */
    fun setPlayerBoot(uri: Uri) = work("No se pudo poner el botín") {
        val target = player
        require(target in 1 until 8192) { "toca primero un jugador" }
        val image = decode(read(uri)) ?: error("no es una imagen")
        val boot = BootsP6Pak.compose(image) ?: error("la imagen debe medir 170×256 (o 256×256)")
        pak.setBoot(target, BootsP6Pak.encodePng(boot))
        "Jugador $target: botín puesto (falta guardar)"
    }

    fun removeBoot() = work("No se pudo quitar") {
        pak.removeBoot(player)
        "Jugador $player: botín quitado (falta guardar)"
    }

    fun export(target: Uri) = work("No se pudo exportar") {
        openOutput(target).use { pak.export(it, ::decode) }
        "Exportado: edita boots/map.txt y los PNG, y vuelve a importar"
    }

    private fun openOutput(target: Uri) =
        getApplication<Application>().contentResolver.openOutputStream(target, "wt")!!

    fun save(target: Uri) = work("No se pudo guardar") {
        // Primero a un temporal: si falla, el archivo elegido queda como estaba.
        val tmp = File(getApplication<Application>().cacheDir, "boots.p6pak")
        try {
            tmp.outputStream().buffered().use { pak.write(it) }
            openOutput(target).use { out -> tmp.inputStream().use { it.copyTo(out) } }
        } finally {
            tmp.delete()
        }
        "Guardado. Va en PES6Recomp/assets/boots.p6pak"
    }

    private fun read(uri: Uri): ByteArray =
        getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun decode(raw: ByteArray): PixelImage? {
        val options = BitmapFactory.Options().apply {
            inPremultiplied = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, options) ?: return null
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return PixelImage(bmp.width, bmp.height, px)
    }

    private fun work(fail: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        error = null
        message = ""
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { block() } }
            res.onSuccess { message = it }.onFailure { error = "$fail: ${it.message ?: "error"}" }
            state = withContext(Dispatchers.IO) { BootsState(LinkedHashMap(pak.assigned)) }
            if (player !in state.boots) player = state.boots.keys.firstOrNull() ?: 0
            busy = false
        }
    }
}
