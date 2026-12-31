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
import com.peslogomaker.core.GdbKits
import com.peslogomaker.core.KitConfig
import com.peslogomaker.core.KitsP6Pak
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** Editor de `assets/kits.p6pak` de PES6 RECOMP PSP. */
class KitsP6PakViewModel(app: Application) : AndroidViewModel(app) {

    var pak by mutableStateOf<KitsP6Pak?>(null)
        private set
    /** Sube con cada cambio: las vistas previas se vuelven a leer. */
    var revision by mutableIntStateOf(0)
        private set
    var team by mutableIntStateOf(0)
    var slot by mutableIntStateOf(2)
    var query by mutableStateOf("")
    var onlyTeam by mutableStateOf(false)
    var configOnly by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var copy = 0

    fun create() = work("No se pudo crear") {
        val created = KitsP6Pak()
        withContext(Dispatchers.Main) {
            pak = created
            revision++
        }
        "Archivo nuevo: pon kits o importa un GDB y guarda"
    }

    /** Un `kits.p6pak` nuevo con todo lo que diga `map.txt` en la carpeta elegida (uni o GDB). */
    fun createFromMap(tree: Uri) = work("No se pudo crear desde map.txt") {
        val created = KitsP6Pak()
        val report = withGdb(getApplication(), tree, true) { GdbKits.import(created, it, null, false, ::toPng) }
        require(report.kits > 0 || report.configs > 0) { "no se encontró ningún kit" + warningText(report.warnings) }
        withContext(Dispatchers.Main) {
            pak = created
            revision++
        }
        "Creado: ${report.teams} equipos, ${report.kits} kits, ${report.configs} configuraciones (falta guardar)" +
            warningText(report.warnings)
    }

    fun open(uri: Uri) = work("No se pudo abrir el archivo") {
        val app = getApplication<Application>()
        // Copia de trabajo: así se puede guardar encima del archivo original sin leer de él.
        app.cacheDir.listFiles { f -> f.name.startsWith("kits-") }?.forEach { it.delete() }
        val tmp = File(app.cacheDir, "kits-${System.currentTimeMillis()}-${copy++}.p6pak")
        app.contentResolver.openInputStream(uri)!!.use { src -> tmp.outputStream().use { src.copyTo(it) } }
        val opened = KitsP6Pak(tmp)
        withContext(Dispatchers.Main) {
            pak = opened
            revision++
        }
        ""
    }

    fun save(target: Uri) = work("No se pudo guardar") {
        val set = pak!!
        val size = getApplication<Application>().contentResolver.openOutputStream(target, "wt")!!
            .buffered().use { set.write(it) }
        "Guardado: ${size / (1024 * 1024)} MB. Va en PES6Recomp/assets/kits.p6pak"
    }

    fun setKit(uri: Uri) = work("No se pudo poner el kit") {
        val t = team
        val s = slot
        pak!!.setKit(t, s, readImage(uri, gloves = false))
        "Kit puesto (falta guardar)"
    }

    fun setGloves(uri: Uri) = work("No se pudieron poner los guantes") {
        val t = team
        val s = slot
        pak!!.setGloves(t, s, readImage(uri, gloves = true))
        "Guantes puestos (falta guardar)"
    }

    fun setAsset(role: Int, uri: Uri) = work("No se pudo poner la imagen") {
        val t = team
        val s = slot
        pak!!.setAsset(t, s, role, readAsset(uri, role))
        if (role == KitsP6Pak.NUMBERS) "Números puestos. Si tienen otros colores, quita las paletas (falta guardar)"
        else "Imagen puesta (falta guardar)"
    }

    fun removeAsset(role: Int) = work("No se pudo quitar") {
        pak!!.removeAsset(team, slot, role)
        "Quitado (falta guardar)"
    }

    /** Aplica claves de `config.txt`; `null` quita la clave (el juego usa la suya). */
    fun setConfig(values: Map<String, String?>) = work("No se pudo cambiar la configuración") {
        val t = team
        val s = slot
        val set = pak!!
        val config = set.config(t, s) ?: KitConfig()
        for ((key, value) in values) {
            if (key.endsWith(".color") && !value.isNullOrBlank()) {
                require(KitConfig.isColor(value.trim())) { "$key: el color son 6 cifras hexadecimales (RRGGBB)" }
            }
            if (key == "model" && !value.isNullOrBlank()) {
                require(value.trim().toIntOrNull() in 0..148) { "el modelo va de 0 a 148" }
            }
            config[key] = value
        }
        set.setConfig(t, s, config)
        "Configuración cambiada (falta guardar)"
    }

    fun importGdb(uri: Uri, folder: Boolean) = work("No se pudo importar el GDB") {
        val set = pak!!
        val only = team.takeIf { onlyTeam }
        val configs = configOnly
        val report = withGdb(getApplication(), uri, folder) { GdbKits.import(set, it, only, configs, ::toPng) }
        "Importado: ${report.teams} equipos, ${report.kits} kits, ${report.configs} configuraciones (falta guardar)" +
            warningText(report.warnings)
    }

    private fun toPng(raw: ByteArray): ByteArray? {
        val options = BitmapFactory.Options().apply { inPremultiplied = false }
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, options) ?: return null
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** Letras, números, paletas y overlay: el archivo tal cual si el juego ya lo lee. */
    private fun readAsset(uri: Uri, role: Int): ByteArray {
        val raw = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        if (KitsP6Pak.gameReadableSize(raw) != null) return raw
        // Convertir perdería el orden de la paleta, que es justo lo que se usa de estos archivos.
        require(role != KitsP6Pak.SHIRT_PAL && role != KitsP6Pak.SHORTS_PAL) { "la paleta debe ser un PNG indexado sin entrelazar" }
        return toPng(raw) ?: error("no es una imagen")
    }

    fun remove() = work("No se pudo quitar") {
        pak!!.removeKit(team, slot)
        "Uniforme quitado: el juego usará el original (falta guardar)"
    }

    fun extract(target: Uri) = work("No se pudo extraer") {
        val png = pak!!.kitPng(team, slot) ?: error("esta ranura no tiene kit")
        getApplication<Application>().contentResolver.openOutputStream(target, "wt")!!.use { it.write(png) }
        "PNG extraído"
    }

    /** El archivo tal cual si el juego ya lo lee; si no, convertido a PNG. */
    private fun readImage(uri: Uri, gloves: Boolean): ByteArray {
        val raw = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) error("no es una imagen")
        // Tamaño final: se respeta si el juego lo admite; si solo cambia la escala, se reduce.
        val (tw, th) = when {
            gloves && h == 2 * w -> 64 to 128
            gloves -> error("los guantes deben tener proporción 1:2 (64×128)")
            KitsP6Pak.kitSizeOk(w, h) -> w to h
            w == 2 * h -> (if (w > 1024) 1024 else 512).let { it to it / 2 }
            w == h -> (if (w > 1024) 1024 else 512).let { it to it }
            else -> error("la plantilla de kit es 2:1 (512×256) o cuadrada, y la imagen mide ${w}×$h")
        }
        if (w == tw && h == th && KitsP6Pak.gameReadableSize(raw) != null) return raw
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: error("no se pudo decodificar")
        val scaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun work(fail: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        error = null
        message = ""
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { block() } }
            res.onSuccess {
                message = it
                revision++
            }.onFailure {
                error = "$fail: ${it.message ?: "error"}"
                revision++
            }
            busy = false
        }
    }
}
