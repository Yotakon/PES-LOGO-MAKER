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

/** Lo que muestra la pantalla: copia del PAK, para no leerlo mientras otro hilo lo cambia. */
data class BootsState(val textures: Map<Int, ByteArray>, val players: Map<Int, Int>)

/** Crea y edita `assets/boots.p6pak`. */
class BootsViewModel(app: Application) : AndroidViewModel(app) {

    private var pak = BootsP6Pak()
    var state by mutableStateOf(BootsState(emptyMap(), emptyMap()))
        private set
    var selected by mutableIntStateOf(0)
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
        "Abierto: ${pak.bootIds.size} botines, ${pak.assigned.size} jugadores"
    }

    fun import(uri: Uri, folder: Boolean) = work("No se pudo importar map.txt") {
        val report = withGdb(getApplication(), uri, folder) { pak.import(it, ::decode) }
        "Importado: ${report.textures} botines, ${report.players} jugadores (falta guardar)" + warningText(report.warnings)
    }

    fun addBoot(uri: Uri) = work("No se pudo añadir el botín") {
        val id = addPng(uri)
        withContext(Dispatchers.Main) { selected = id }
        "Botín $id añadido: toca un jugador para ponérselo"
    }

    /** Pone al jugador elegido un PNG propio, como una línea de map.txt. */
    fun setPlayerBoot(uri: Uri) = work("No se pudo poner el botín") {
        val target = player
        val id = addPng(uri)
        pak.assign(target, id)
        withContext(Dispatchers.Main) { selected = id }
        "Jugador $target: botín $id (falta guardar)"
    }

    fun export(target: Uri) = work("No se pudo exportar") {
        openOutput(target).use { pak.export(it, ::decode) }
        "Exportado: edita boots/map.txt y los PNG, y vuelve a importar"
    }

    private fun addPng(uri: Uri): Int {
        val image = decode(read(uri)) ?: error("no es una imagen")
        val boot = BootsP6Pak.compose(image) ?: error("la imagen debe medir 170×256 (o 256×256)")
        return pak.addTexture(BootsP6Pak.encodePng(boot))
    }

    private fun openOutput(target: Uri) =
        getApplication<Application>().contentResolver.openOutputStream(target, "wt")!!

    fun removeBoot() = work("No se pudo quitar") {
        pak.removeTexture(selected)
        "Botín quitado (falta guardar)"
    }

    /** Pone el botín elegido al jugador; si ya lo tiene, se lo quita. */
    fun toggle() = work("No se pudo asignar") {
        if (pak.assigned[player] == selected) pak.unassign(player) else pak.assign(player, selected)
        ""
    }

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
            state = withContext(Dispatchers.IO) {
                BootsState(pak.bootIds.associateWith { pak.texture(it)!! }, HashMap(pak.assigned))
            }
            if (selected !in state.textures) selected = state.textures.keys.minOrNull() ?: 0
            busy = false
        }
    }
}
