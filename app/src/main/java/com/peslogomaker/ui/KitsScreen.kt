@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.peslogomaker.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peslogomaker.core.KitAtlas
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pestaña Kits: lleva un kit (512×256, o 1024×512 de PC) al atlas de PES 2011 PSP y le
 * aplica las arrugas del juego, y lo guarda como PNG indexado.
 *
 * El atlas y las arrugas estan medidos del propio juego: `kitserver11/tools/atlas_kit.py`
 * y `pes2011-ramdump/tools/kits/arrugas.py` en el repositorio PES-PSP.
 */
@Composable
fun KitsScreen() {
    val vm: KitsViewModel = viewModel()
    val pickKit = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.loadImage(uri)
    }
    val saveKit = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) vm.exportTo(uri)
    }
    val pickMask = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.loadMascara(uri)
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val wide = maxWidth >= 600.dp
        if (!wide) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                KitPick(vm) { pickKit.launch("image/*") }
                KitPreview(vm)
                KitOptions(vm) { pickMask.launch("image/*") }
                KitSave(vm) { saveKit.launch(vm.suggestedFileName()) }
            }
        } else {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KitPick(vm) { pickKit.launch("image/*") }
                    KitOptions(vm) { pickMask.launch("image/*") }
                    KitSave(vm) { saveKit.launch(vm.suggestedFileName()) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    KitPreview(vm)
                }
            }
        }
    }
}

@Composable
private fun KitPick(vm: KitsViewModel, onPick: () -> Unit) {
    Section("Kit de PES 2011 PSP") {
        Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) { Text("Elegir imagen del kit") }
        if (vm.sourceLabel.isNotEmpty()) {
            Text(vm.sourceLabel, style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                "Abre el kit en PNG (512×256 del juego, o 1024×512 de PC: se reduce solo).",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val e = vm.error
        if (e != null) Text(e, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun KitPreview(vm: KitsViewModel) {
    Section("Vista previa (512×256)") {
        val img = vm.preview
        if (img == null) {
            Text("Elige un kit para ver el resultado.", style = MaterialTheme.typography.bodySmall)
        } else {
            val bmp: ImageBitmap = remember(img) {
                Bitmap.createBitmap(img.pixels, img.width, img.height, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            KitCanvas(bmp, vm.settings.guias, Modifier.fillMaxWidth().aspectRatio(2f))
            Text(
                "${img.width}×${img.height} · ${KitAtlas.CELDAS.joinToString(", ") { it.nombre }}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (vm.working) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun KitCanvas(bmp: ImageBitmap, guias: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        // 2:1 (512x256). El alto sale del ancho para no deformar.
        val w = size.width
        val h = w * KitAtlas.HEIGHT / KitAtlas.WIDTH
        drawImage(
            image = bmp,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bmp.width, bmp.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
            filterQuality = FilterQuality.High,
        )
        if (guias) {
            val sx = w / KitAtlas.WIDTH
            val sy = h / KitAtlas.HEIGHT
            val color = Color(0x9900FF00)
            for (c in KitAtlas.CELDAS) {
                if (c.x0 > 0) drawLine(color, Offset(c.x0 * sx, 0f), Offset(c.x0 * sx, h), 1.dp.toPx())
                if (c.y0 > 0) drawLine(color, Offset(0f, c.y0 * sy), Offset(w, c.y0 * sy), 1.dp.toPx())
            }
        }
        // Fondo del resto del lienzo (no deberia sobrar, es 2:1).
        if (h < size.height) drawRect(Color.Transparent, Offset(0f, h), Size(w, size.height - h))
    }
}

@Composable
private fun KitOptions(vm: KitsViewModel, onPickMask: () -> Unit) {
    val s = vm.settings
    Section("Arrugas") {
        SwitchRow("Arrugas", s.arrugas) { vm.settings = vm.settings.copy(arrugas = it) }
        if (!vm.tieneMascara) {
            Text("No se pudo cargar la máscara de arrugas.", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        if (s.arrugas) {
            Text("Máscara", style = MaterialTheme.typography.labelLarge)
            OptionRow(listOf("Del juego", "Mi kit blanco"), if (vm.mascaraPropia == null) 0 else 1) { i ->
                if (i == 0) vm.usarMascaraDelJuego() else onPickMask()
            }
            if (vm.mascaraLabel.isNotEmpty()) {
                Text("Blanco: ${vm.mascaraLabel}", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Multiplica el kit por la máscara y conserva sus colores. «Del juego» sale de las texturas " +
                    "del propio PES 2011; «Mi kit blanco» usa el PNG que elijas (512×256 o 1024×512).",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Detalle", style = MaterialTheme.typography.labelLarge)
            val detalles = KitSettings.DETALLES
            OptionRow(detalles.map { KitSettings.nombreDetalle(it) },
                detalles.indexOf(s.detalle).coerceAtLeast(0)) {
                vm.settings = vm.settings.copy(detalle = detalles[it])
            }
            Text("Fuerza", style = MaterialTheme.typography.labelLarge)
            val fuerzas = KitSettings.FUERZAS
            OptionRow(fuerzas.map { fmt(it) }, fuerzas.indexOfFirst { it == s.fuerza }.coerceAtLeast(0)) {
                vm.settings = vm.settings.copy(fuerza = fuerzas[it])
            }
            SwitchRow("Tramado (evita bandas en la paleta)", s.dither) { vm.settings = vm.settings.copy(dither = it) }
        }
        SwitchRow("Guías de las celdas", s.guias) { vm.settings = vm.settings.copy(guias = it) }
    }
}

@Composable
private fun KitSave(vm: KitsViewModel, onSave: () -> Unit) {
    Section("Guardar") {
        OutlinedTextField(
            value = vm.baseName,
            onValueChange = { vm.baseName = it },
            label = { Text("Nombre") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Se guarda como ${vm.suggestedFileName()}", style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = onSave,
            enabled = vm.source != null && (vm.export !is ExportState.Working),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Guardar PNG indexado") }
        when (val e = vm.export) {
            is ExportState.Done -> Text(e.message, style = MaterialTheme.typography.bodySmall)
            is ExportState.Failed -> Text(e.message, color = MaterialTheme.colorScheme.error)
            else -> {}
        }
    }
}

private fun fmt(v: Double): String = String.format(Locale.US, "%.1f", v)
