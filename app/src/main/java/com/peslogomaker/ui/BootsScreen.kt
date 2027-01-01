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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peslogomaker.core.PesPlayer
import com.peslogomaker.core.PlayerList

/** Pestaña Botines: crea `boots.p6pak` con el botín de cada jugador (por ID), como el map.txt de PC. */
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
        Section("Jugadores (${state.boots.size} con botín)") {
            OutlinedTextField(
                value = vm.query, onValueChange = { vm.query = it }, singleLine = true,
                label = { Text("Nombre o ID") }, modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow("Solo con botín", vm.onlyAssigned) { vm.onlyAssigned = it }
            val q = vm.query.trim()
            val only = vm.onlyAssigned
            val shown = remember(q, only, state.boots) {
                val folded = PlayerList.fold(q)
                val listed = PlayerList.players.mapTo(HashSet()) { it.id }
                // Jugadores creados o editados: no están en la lista, pero se les puede poner botín por ID.
                val extra = (state.boots.keys + listOfNotNull(q.toIntOrNull()?.takeIf { it in 1..8191 }))
                    .filter { it !in listed }.distinct().map { PesPlayer(it, "(fuera de la lista)") }
                (extra + PlayerList.players).filter {
                    (!only || it.id in state.boots) &&
                        (q.isEmpty() || "${it.id}" == q || (folded.isNotEmpty() && folded in PlayerList.fold(it.name)))
                }
            }
            val chosen = vm.player
            if (chosen != 0) {
                val name = PlayerList.players.firstOrNull { it.id == chosen }?.name ?: "(fuera de la lista)"
                Text("Elegido: $chosen · $name", style = MaterialTheme.typography.titleSmall)
                Button(onClick = { own.launch("image/*") }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (chosen in state.boots) "Cambiar su botín (PNG)" else "Elegir su botín (PNG)")
                }
                if (chosen in state.boots) {
                    OutlinedButton(
                        onClick = vm::removeBoot, enabled = !vm.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Quitarle el botín") }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().height(380.dp)) {
                items(shown, key = { it.id }) { p ->
                    val boot = state.boots[p.id]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                if (p.id == chosen) 2.dp else 0.dp,
                                if (p.id == chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            )
                            .clickable(enabled = !vm.busy) { vm.player = p.id }
                            .padding(6.dp),
                    ) {
                        val preview = remember(boot) { boot?.let(::firstPanel) }
                        if (preview != null) Image(preview, "Botín de ${p.id}", Modifier.size(28.dp, 42.dp))
                        Text(
                            "${p.id} · ${p.name}" + if (boot != null) "  ·  con botín" else "",
                            color = if (boot != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            Text("Toca un jugador y elige su PNG 170×256. Cada jugador guarda su propio botín por ID.",
                style = MaterialTheme.typography.bodySmall)
        }
        Section("Guardar") {
            Button(
                onClick = { save.launch("boots.p6pak") }, enabled = !vm.busy && state.boots.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar boots.p6pak") }
            OutlinedButton(
                onClick = { export.launch("GDB-boots.zip") }, enabled = !vm.busy && state.boots.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Exportar map.txt y PNG (zip)") }
        }
    }
}

/** El primer panel (85×128) de la textura 256×128. */
private fun firstPanel(png: ByteArray) =
    BitmapFactory.decodeByteArray(png, 0, png.size)?.let { Bitmap.createBitmap(it, 0, 0, 85, 128).asImageBitmap() }
