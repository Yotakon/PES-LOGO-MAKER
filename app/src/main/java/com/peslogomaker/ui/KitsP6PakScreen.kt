package com.peslogomaker.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peslogomaker.core.KitConfig
import com.peslogomaker.core.KitsP6Pak

/** Pestaña Kits P6PAK: pone, cambia o quita los uniformes de cualquier equipo del juego. */
@Composable
fun KitsP6PakScreen() {
    val vm: KitsP6PakViewModel = viewModel()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.open(it) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) vm.save(it)
    }
    val kit = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.setKit(it) }
    val gloves = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.setGloves(it) }
    val extract = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        if (it != null) vm.extract(it)
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.importGdb(it, false) }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) vm.importGdb(it, true)
    }
    val mapTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) vm.createFromMap(it)
    }
    // Acción pendiente de confirmar porque sustituye el archivo abierto.
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun replacing(action: () -> Unit) {
        if (vm.pak == null) action() else pending = action
    }
    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Crear archivo nuevo") },
            text = { Text("Se perderán los cambios sin guardar del archivo abierto.") },
            confirmButton = { TextButton(onClick = { pending = null; action() }) { Text("Crear") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancelar") } },
        )
    }
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section("kits.p6pak (PES6 RECOMP PSP)") {
            Button(onClick = { open.launch("*/*") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir kits.p6pak")
            }
            OutlinedButton(
                onClick = { replacing(vm::create) },
                enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
            ) { Text("Crear kits.p6pak nuevo") }
            OutlinedButton(
                onClick = { replacing { mapTree.launch(null) } },
                enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
            ) { Text("Crear desde map.txt (carpeta uni)") }
            Text("Elige la carpeta que tiene map.txt y las carpetas de los equipos.", style = MaterialTheme.typography.bodySmall)
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.message.isNotEmpty()) Text(vm.message, style = MaterialTheme.typography.bodySmall)
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        val pak = vm.pak ?: return@Column
        TeamList(vm, pak)
        val team = KitsP6Pak.teams[vm.team]
        val s = vm.slot
        Section("${team.id} · ${team.name}") {
            OptionRow(listOf("POR 1", "POR 2", "JUG 1", "JUG 2"), s) { vm.slot = it }
            val has = remember(pak, vm.revision, vm.team, s) { pak.hasKit(vm.team, s) }
            val image = remember(pak, vm.revision, vm.team, s) { preview(pak.runCatching { kitPng(vm.team, s) }.getOrNull()) }
            if (image != null) {
                CheckerImage(image, 280.dp, 280.dp * image.height / image.width)
            } else {
                Text(
                    if (has) "${KitsP6Pak.SLOTS[s]}: kit sin vista previa" else "${KitsP6Pak.SLOTS[s]}: sin kit (usa el del juego)",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Button(onClick = { kit.launch("image/*") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (has) "Cambiar kit" else "Añadir kit")
            }
            if (s < 2) {
                val g = remember(pak, vm.revision, vm.team, s) { preview(pak.runCatching { glovesPng(vm.team, s) }.getOrNull()) }
                if (g != null) CheckerImage(g, 48.dp, 96.dp)
                OutlinedButton(onClick = { gloves.launch("image/*") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (g != null) "Cambiar guantes" else "Añadir guantes")
                }
            }
            if (has) {
                OutlinedButton(
                    onClick = { extract.launch("${team.abbr}_${listOf("ga", "gb", "pa", "pb")[s]}.png") },
                    enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
                ) { Text("Extraer PNG") }
                OutlinedButton(onClick = vm::remove, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Quitar uniforme")
                }
            }
            Text(
                "Usa la plantilla de kit de PES 6 PC (512×256). La pestaña «Kits» es de otra plantilla (PES 2011).",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        SheetsSection(vm, pak)
        ConfigSection(vm, pak)
        Section("Importar GDB de Kitserver") {
            SwitchRow("Solo el equipo elegido", vm.onlyTeam) { vm.onlyTeam = it }
            SwitchRow("Solo la configuración (config.txt)", vm.configOnly) { vm.configOnly = it }
            Button(onClick = { zip.launch("application/zip") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Importar GDB.zip")
            }
            OutlinedButton(onClick = { tree.launch(null) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Importar carpeta GDB o uni")
            }
            Text("Lee uni/map.txt y las carpetas ga, gb, pa y pb.", style = MaterialTheme.typography.bodySmall)
            if (vm.message.isNotEmpty()) Text(vm.message, style = MaterialTheme.typography.bodySmall)
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        Section("Guardar") {
            Button(onClick = { save.launch("kits.p6pak") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Guardar kits.p6pak")
            }
        }
    }
}

@Composable
private fun TeamList(vm: KitsP6PakViewModel, pak: KitsP6Pak) {
    Section("Equipo") {
        OutlinedTextField(
            value = vm.query, onValueChange = { vm.query = it }, singleLine = true,
            label = { Text("Buscar") }, modifier = Modifier.fillMaxWidth(),
        )
        val q = vm.query.trim()
        val shown = remember(q) {
            KitsP6Pak.teams.filter { q.isEmpty() || it.name.contains(q, true) || it.abbr.contains(q, true) || "${it.id}" == q }
        }
        val counts = remember(pak, vm.revision) {
            IntArray(KitsP6Pak.teams.size) { t -> (0..3).count { pak.hasKit(t, it) } }
        }
        LazyColumn(Modifier.fillMaxWidth().height(220.dp)) {
            items(shown, key = { it.id }) { t ->
                Text(
                    "${t.name}  ·  ${counts[t.id]}/4",
                    color = if (t.id == vm.team) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { vm.team = t.id }.padding(vertical = 8.dp),
                )
            }
        }
    }
}

/** Letras, números, paletas y overlay del uniforme elegido. */
@Composable
private fun SheetsSection(vm: KitsP6PakViewModel, pak: KitsP6Pak) {
    var role by remember { mutableIntStateOf(KitsP6Pak.FONT) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.setAsset(role, it) }
    Section("Números y letras") {
        val rows = listOf(
            KitsP6Pak.FONT to "Letras del nombre (256×64)",
            KitsP6Pak.NUMBERS to "Números (256×128)",
            KitsP6Pak.SHIRT_PAL to "Paleta de números de camiseta",
            KitsP6Pak.SHORTS_PAL to "Paleta de números de pantalón",
            KitsP6Pak.OVERLAY to "Overlay (encima del kit)",
        )
        for ((r, label) in rows) {
            val png = remember(pak, vm.revision, vm.team, vm.slot, r) { pak.runCatching { asset(vm.team, vm.slot, r) }.getOrNull() }
            val image = remember(png) { preview(png) }
            Text(if (png == null) "$label: sin archivo" else label)
            if (image != null) CheckerImage(image, 256.dp, 256.dp * image.height / image.width)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { role = r; pick.launch("image/*") }, enabled = !vm.busy, modifier = Modifier.weight(1f),
                ) { Text(if (png == null) "Añadir" else "Cambiar") }
                if (png != null) {
                    OutlinedButton(onClick = { vm.removeAsset(r) }, enabled = !vm.busy, modifier = Modifier.weight(1f)) {
                        Text("Quitar")
                    }
                }
            }
        }
    }
}

/** El `config.txt` del uniforme. «Juego» quita la clave. */
@Composable
private fun ConfigSection(vm: KitsP6PakViewModel, pak: KitsP6Pak) {
    val config = remember(pak, vm.revision, vm.team, vm.slot) { pak.runCatching { config(vm.team, vm.slot) }.getOrNull() }
    var model by remember(config) { mutableStateOf(config?.get("model").orEmpty()) }
    var radar by remember(config) { mutableStateOf(config?.get("radar.color").orEmpty()) }
    var shorts by remember(config) { mutableStateOf(config?.get("shorts.color").orEmpty()) }
    var description by remember(config) { mutableStateOf(config?.get("description").orEmpty()) }
    Section("Configuración del kit") {
        if (vm.team > 203) {
            Text("En este equipo el juego solo usa el modelo.", style = MaterialTheme.typography.bodySmall)
        }
        Field("Modelo (0–148)", model) { model = it }
        ColorField("Color del minimapa (RRGGBB)", radar) { radar = it }
        ColorField("Color del pantalón (RRGGBB)", shorts) { shorts = it }
        Field("Descripción", description) { description = it }
        Button(
            onClick = {
                vm.setConfig(mapOf("model" to model, "radar.color" to radar, "shorts.color" to shorts, "description" to description))
            },
            enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
        ) { Text("Aplicar modelo, colores y descripción") }
        for ((key, title, values) in KitConfig.CHOICES) {
            val current = config?.get(key)
            // Como en el juego: un valor desconocido equivale al «ninguno» de la clave.
            val selected = when {
                current == null -> 0
                current in values -> values.indexOf(current) + 1
                else -> values.indexOf(if (key == "collar") "no" else values.first()) + 1
            }
            Text(title)
            OptionRow(listOf("Juego") + values.map { VALUE_NAMES[it] ?: it }, selected, gap = 4.dp) { i ->
                if (!vm.busy) vm.setConfig(mapOf(key to values.getOrNull(i - 1)))
            }
        }
    }
}

private val VALUE_NAMES = mapOf(
    "yes" to "Sí", "no" to "No", "off" to "No", "top" to "Arriba", "bottom" to "Abajo", "type1" to "1",
    "type2" to "2", "type3" to "3", "center" to "Centro", "topright" to "Der.", "left" to "Izq.",
    "right" to "Der.", "both" to "Ambos",
)

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, singleLine = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ColorField(label: String, value: String, onChange: (String) -> Unit) {
    val color = value.trim().takeIf { KitConfig.isColor(it) }?.let { Color(0xFF000000 or it.toLong(16)) }
    OutlinedTextField(
        value, onChange, singleLine = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        trailingIcon = { if (color != null) Box(Modifier.size(28.dp).background(color)) },
    )
}

private fun preview(png: ByteArray?): ImageBitmap? =
    png?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
