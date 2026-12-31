package com.peslogomaker.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peslogomaker.core.PesPlayer
import com.peslogomaker.core.PlayerList

/** Pestaña Botines: crea `boots.p6pak` y le pone un botín a cada jugador. */
@Composable
fun BootsScreen() {
    val vm: BootsViewModel = viewModel()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.open(it) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) vm.save(it)
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.import(it, false) }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) vm.import(it, true)
    }
    val add = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.addBoot(it) }
    val own = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.setPlayerBoot(it) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) vm.export(it)
    }
    val state = vm.state
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section("boots.p6pak (PES6 RECOMP PSP)") {
            Button(onClick = { zip.launch("application/zip") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Importar map.txt (zip)")
            }
            Button(onClick = { tree.launch(null) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Importar map.txt (carpeta boots o GDB)")
            }
            OutlinedButton(onClick = { open.launch("*/*") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir boots.p6pak")
            }
            OutlinedButton(onClick = vm::new, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) { Text("Empezar de cero") }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.message.isNotEmpty()) Text(vm.message, style = MaterialTheme.typography.bodySmall)
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        Section("Botines") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.textures.keys.toList(), key = { it }) { id ->
                    val image = remember(state.textures[id]) { firstPanel(state.textures.getValue(id)) }
                    Column(
                        Modifier
                            .border(
                                if (id == vm.selected) 3.dp else 1.dp,
                                if (id == vm.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            )
                            .clickable { vm.selected = id }
                            .padding(6.dp),
                    ) {
                        if (image != null) Image(image, "Botín $id", Modifier.size(57.dp, 86.dp))
                        Text("$id", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Button(onClick = { add.launch("image/*") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Añadir botín (PNG 170×256)")
            }
            if (vm.selected in state.textures) {
                OutlinedButton(onClick = vm::removeBoot, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Quitar el botín ${vm.selected}")
                }
            }
        }
        Section("Jugadores (${state.players.size} con botín)") {
            OutlinedTextField(
                value = vm.query, onValueChange = { vm.query = it }, singleLine = true,
                label = { Text("Nombre o ID") }, modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow("Solo con botín", vm.onlyAssigned) { vm.onlyAssigned = it }
            val q = vm.query.trim()
            val only = vm.onlyAssigned
            val shown = remember(q, only, state.players) {
                val folded = PlayerList.fold(q)
                val listed = PlayerList.players.mapTo(HashSet()) { it.id }
                // Jugadores creados o editados: no están en la lista, pero se les puede poner botín por ID.
                val extra = (state.players.keys + listOfNotNull(q.toIntOrNull()?.takeIf { it in 1..8191 }))
                    .filter { it !in listed }.distinct().map { PesPlayer(it, "(fuera de la lista)") }
                (extra + PlayerList.players).filter {
                    (!only || it.id in state.players) &&
                        (q.isEmpty() || "${it.id}" == q || (folded.isNotEmpty() && folded in PlayerList.fold(it.name)))
                }
            }
            val chosen = vm.player
            if (chosen != 0) {
                val name = PlayerList.players.firstOrNull { it.id == chosen }?.name ?: "(fuera de la lista)"
                Text("Elegido: $chosen · $name", style = MaterialTheme.typography.titleSmall)
                Button(onClick = { own.launch("image/*") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Elegir su botín (PNG)")
                }
                val has = state.players[chosen]
                if (vm.selected in state.textures || has != null) {
                    OutlinedButton(
                        onClick = vm::toggle, enabled = !vm.busy && vm.selected in state.textures,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (has == vm.selected) "Quitarle el botín" else "Ponerle el botín ${vm.selected}") }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().height(320.dp)) {
                items(shown, key = { it.id }) { p ->
                    val boot = state.players[p.id]
                    Text(
                        "${p.id} · ${p.name}" + (boot?.let { "  →  botín $it" } ?: ""),
                        color = if (boot != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !vm.busy) { vm.player = p.id }
                            .padding(vertical = 8.dp),
                    )
                }
            }
            Text("Toca un jugador y ponle su propio PNG o uno de la lista de botines.",
                style = MaterialTheme.typography.bodySmall)
        }
        Section("Guardar") {
            Button(
                onClick = { save.launch("boots.p6pak") }, enabled = !vm.busy && state.players.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar boots.p6pak") }
            OutlinedButton(
                onClick = { export.launch("GDB-boots.zip") }, enabled = !vm.busy && state.players.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Exportar map.txt y PNG (zip)") }
        }
    }
}

/** El primer panel (85×128) de la textura 256×128. */
private fun firstPanel(png: ByteArray) =
    BitmapFactory.decodeByteArray(png, 0, png.size)?.let { Bitmap.createBitmap(it, 0, 0, 85, 128).asImageBitmap() }
