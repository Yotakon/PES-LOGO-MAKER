@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.peslogomaker.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peslogomaker.core.ArgbImage
import com.peslogomaker.core.LogosP6Pak
import java.util.Locale
import kotlin.math.abs

/**
 * Pestaña Logos P6PAK: abre `assets/logos.p6pak` de PES6 RECOMP PSP (P6PAK con los bancos .flg
 * 64×64 y 32×32), permite sustituir cualquier bandera o escudo desde una imagen y guarda el
 * contenedor completo con la paleta compartida de 255 colores + transparencia.
 */
@Composable
fun LogosP6PakScreen() {
    val vm: LogosP6PakViewModel = viewModel()
    val pickP6Pak = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.loadP6Pak(uri)
    }
    val pickIso = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.createFromIso(uri)
    }
    val saveP6Pak = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.save(uri)
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.loadImage(uri)
    }
    val pickImage32 = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.loadImage32(uri)
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val wide = maxWidth >= 600.dp
        if (!wide) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                P6PakOpen(vm, { pickP6Pak.launch("*/*") }) { pickIso.launch("*/*") }
                if (vm.logos != null) {
                    P6PakPicker(vm)
                    P6PakSelected(vm)
                    P6PakEdit(vm, { pickImage.launch("image/*") }, { pickImage32.launch("image/*") })
                    P6PakSave(vm) { saveP6Pak.launch(vm.fileName.ifEmpty { "logos.p6pak" }) }
                }
            }
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    P6PakOpen(vm, { pickP6Pak.launch("*/*") }) { pickIso.launch("*/*") }
                    if (vm.logos != null) {
                        P6PakPicker(vm)
                        P6PakSelected(vm)
                    }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (vm.logos != null) {
                        P6PakEdit(vm, { pickImage.launch("image/*") }, { pickImage32.launch("image/*") })
                        P6PakSave(vm) { saveP6Pak.launch(vm.fileName.ifEmpty { "logos.p6pak" }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun P6PakOpen(vm: LogosP6PakViewModel, onOpen: () -> Unit, onIso: () -> Unit) {
    Section("logos.p6pak (PES6 RECOMP PSP)") {
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Abrir logos.p6pak") }
        OutlinedButton(onClick = onIso, enabled = !vm.creating, modifier = Modifier.fillMaxWidth()) {
            Text("Crear desde la ISO de PES6")
        }
        if (vm.creating) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (vm.fileInfo.isNotEmpty()) {
            Text(vm.fileInfo, style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                "Abre el contenedor de assets/logos.p6pak (escudos y banderas del juego). " +
                    "Dentro van los bancos 64×64 y 32×32; el grupo «otros» no se toca.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val e = vm.error
        if (e != null) Text(e, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun P6PakPicker(vm: LogosP6PakViewModel) {
    val set = vm.logos ?: return
    var group by remember { mutableIntStateOf(0) }
    Section("Elegir logo") {
        OptionRow(listOf("Banderas (${set.flagIds.size})", "Escudos (${set.crestIds.size})"), group) { group = it }
        val ids = if (group == 0) set.flagIds else set.crestIds
        Text(
            "Seleccionado: ${vm.selectedId} · ${LogosP6Pak.logoLabel(vm.selectedId)}",
            style = MaterialTheme.typography.bodySmall,
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(54.dp),
            modifier = Modifier.fillMaxWidth().height(190.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(ids, key = { it }) { id ->
                val selected = id == vm.selectedId
                val bmp = remember(vm.logos, id, vm.revision) {
                    vm.logos?.image(id)?.let { bitmapOf(it) }
                }
                Column(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .border(
                            if (selected) 2.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(6.dp),
                        )
                        .clickable { vm.selectLogo(id) }
                        .padding(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (bmp != null) CheckerImage(bmp, 40.dp, 40.dp)
                    Text("$id", style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun P6PakSelected(vm: LogosP6PakViewModel) {
    val set = vm.logos ?: return
    val id = vm.selectedId
    val img = remember(vm.logos, id, vm.revision) { vm.logos?.image(id)?.let { bitmapOf(it) } }
    val sizes = buildList<String> {
        if (set.has64(id)) add("64×64")
        if (set.has32(id)) add("32×32")
    }.joinToString(" y ")
    Section("Logo ${LogosP6Pak.logoLabel(id)}") {
        if (img != null) {
            CheckerImage(img, 112.dp, 112.dp)
            Text(
                "Tamaño en el contenedor: $sizes · ${img.width}×${img.height}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            "Los cambios se aplican al contenedor en memoria; pulsa Guardar para escribir el logos.p6pak.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun P6PakEdit(vm: LogosP6PakViewModel, onPickImage: () -> Unit, onPickImage32: () -> Unit) {
    val s = vm.settings
    Section("Cambiar logo ${vm.selectedId}") {
        Button(onClick = onPickImage, modifier = Modifier.fillMaxWidth()) { Text("Elegir imagen") }
        if (vm.sourceLabel.isNotEmpty()) {
            Text("Imagen: ${vm.sourceLabel}", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                "Elige un PNG/JPG/WebP del escudo o bandera; se ajusta a 64×64 con alfa suave. " +
                    "Para el banco de 32×32 se reduce esta imagen salvo que elijas una 32×32 propia.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedButton(onClick = onPickImage32, modifier = Modifier.fillMaxWidth()) {
            Text("Elegir imagen 32×32 (opcional)")
        }
        if (vm.source32Label.isNotEmpty()) {
            Text("Imagen 32×32: ${vm.source32Label}", style = MaterialTheme.typography.bodySmall)
        }
        val presets = listOf("Ninguno" to 1.0, "16:9" to 4.0 / 3.0, "16:10" to 1.2)
        val presetIndex = presets.indexOfFirst { abs(s.hudStretch - it.second) < 1e-6 }
        OptionRow(presets.map { it.first }, if (presetIndex < 0) 0 else presetIndex) {
            vm.settings = s.copy(hudStretch = presets[it].second)
        }
        OptionRow(listOf("Entero", "Llenar"), if (s.fill) 1 else 0) {
            vm.settings = s.copy(fill = it == 1)
        }
        SwitchRow("Recortar bordes transparentes", s.trim) { vm.settings = s.copy(trim = it) }
        val colorOpts = listOf(16, 64, 128, 255)
        OptionRow(colorOpts.map { "$it" }, colorOpts.indexOf(s.colors).coerceAtLeast(0)) {
            vm.settings = s.copy(colors = colorOpts[it])
        }
        Text(
            "Colores máximos de este logo. Los logos ajenos no se tocan: sus colores y alfa quedan congelados " +
                "en la paleta compartida (255 entradas por banco); el alfa por pasos se conserva.",
            style = MaterialTheme.typography.bodySmall,
        )
        val p = vm.preview
        if (p != null) {
            val bmp = remember(p) { bitmapOf(p.preview) }
            CheckerImage(bmp, 112.dp, 112.dp)
            Text(
                "Resultado: ${p.size}×${p.size} · ${p.indexed.opaqueColors} colores usados",
                style = MaterialTheme.typography.bodySmall,
            )
        } else if (vm.source != null) {
            Text("Calculando vista previa…", style = MaterialTheme.typography.bodySmall)
        }
        Button(
            onClick = vm::applyToLogo,
            enabled = vm.preview != null && !vm.rendering,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Aplicar al logo ${vm.selectedId}") }
        if (vm.applied) {
            Text(
                vm.appliedMessage.ifEmpty { "Cambio aplicado al logo ${vm.selectedId} (aún sin guardar)." },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun P6PakSave(vm: LogosP6PakViewModel, onSave: () -> Unit) {
    val working = vm.export is ExportState.Working
    Section("Guardar logos.p6pak") {
        Text(
            "Se reconstruyen los dos bancos .flg con la paleta compartida y se guarda el P6PAK v1 " +
                "con CRC. Cópialo después a /storage/emulated/0/PES6Recomp/assets/logos.p6pak.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = onSave,
            enabled = vm.logos != null && !working,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Guardar logos.p6pak") }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        when (val e = vm.export) {
            is ExportState.Done -> Text(e.message, style = MaterialTheme.typography.bodySmall)
            is ExportState.Failed -> Text(e.message, color = MaterialTheme.colorScheme.error)
            else -> {}
        }
    }
}

private fun bitmapOf(img: ArgbImage): ImageBitmap =
    Bitmap.createBitmap(img.pixels, img.width, img.height, Bitmap.Config.ARGB_8888).asImageBitmap()
