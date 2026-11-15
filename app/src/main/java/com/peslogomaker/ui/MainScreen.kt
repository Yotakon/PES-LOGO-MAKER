@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.peslogomaker.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.peslogomaker.R
import com.peslogomaker.core.LogoSizes
import com.peslogomaker.core.RenderedLogo
import java.util.Locale
import kotlin.math.abs

private val Presets = listOf(
    Triple("Ninguno", 1.0, "El HUD no estira"),
    Triple("16:9", LogoSizes.STRETCH_16_9, "×1,33"),
    Triple("16:10", LogoSizes.STRETCH_16_10, "×1,20"),
)

@Composable
fun MainScreen(
    vm: MainViewModel,
    onPickImage: () -> Unit,
    onSave: () -> Unit,
) {
    val s = vm.settings
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        var showUpdate by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "PES Logo Maker",
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            IconButton(onClick = {
                showUpdate = true
                if (vm.update !is UpdateState.Available && vm.update !is UpdateState.Downloading && vm.update !is UpdateState.Installing) {
                    vm.checkUpdate()
                }
            }) {
                Box {
                    Icon(painterResource(R.drawable.ic_update), contentDescription = "Buscar actualización")
                    if (vm.update is UpdateState.Available) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .align(Alignment.TopEnd)
                                .background(MaterialTheme.colorScheme.error, CircleShape),
                        )
                    }
                }
            }
        }
        if (showUpdate) UpdateDialog(vm) { showUpdate = false }
        Text(
            "Emblemas y logos en PNG indexado para PES Fan Editor, sin estirar y con el estiramiento del HUD compensado.",
            style = MaterialTheme.typography.bodyMedium,
        )

        Button(onClick = onPickImage, Modifier.fillMaxWidth()) { Text("Elegir imagen") }
        vm.loadError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (vm.sourceLabel.isNotEmpty()) Text("Origen: ${vm.sourceLabel}", style = MaterialTheme.typography.bodySmall)

        Section("Estiramiento del HUD") {
            Text(
                "En pantalla ancha el HUD estira la textura a lo ancho. El logo se estrecha por ese factor para que se vea con su proporción real.",
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, k, _) in Presets) {
                    FilterChip(
                        selected = !vm.customStretch && abs(s.hudStretch - k) < 1e-6,
                        onClick = { vm.customStretch = false; vm.settings = s.copy(hudStretch = k) },
                        label = { Text(label) },
                    )
                }
                FilterChip(
                    selected = vm.customStretch,
                    onClick = { vm.customStretch = true },
                    label = { Text("Otro") },
                )
            }
            if (vm.customStretch) {
                Text("Factor: ×${fmt(s.hudStretch)}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = s.hudStretch.toFloat(),
                    onValueChange = { vm.settings = s.copy(hudStretch = (Math.round(it * 100) / 100.0)) },
                    valueRange = 1f..2f,
                )
            }
        }

        Section("Ajuste") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !s.fill,
                    onClick = { vm.settings = s.copy(fill = false) },
                    label = { Text("Entero (sin recortar)") },
                )
                FilterChip(
                    selected = s.fill,
                    onClick = { vm.settings = s.copy(fill = true) },
                    label = { Text("Llenar (recorta)") },
                )
            }
            SwitchRow("Recortar bordes transparentes", s.trim) { vm.settings = s.copy(trim = it) }
            SwitchRow("Quitar fondo liso", s.removeBackground) { vm.settings = s.copy(removeBackground = it) }
            if (s.removeBackground) {
                Text("Tolerancia del fondo: ${s.backgroundTolerance}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = s.backgroundTolerance.toFloat(),
                    onValueChange = { vm.settings = s.copy(backgroundTolerance = it.toInt()) },
                    valueRange = 0f..100f,
                )
            }
            Text("Margen: ${s.marginPercent}%", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = s.marginPercent.toFloat(),
                onValueChange = { vm.settings = s.copy(marginPercent = it.toInt()) },
                valueRange = 0f..25f,
            )
        }

        Section("Colores") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in listOf(16, 128, 256)) {
                    FilterChip(
                        selected = s.colors == c,
                        onClick = { vm.settings = s.copy(colors = c) },
                        label = { Text("$c") },
                    )
                }
            }
            Text(
                "Tope por tamaño: 64×64 admite hasta 128 (o 16); 32×32 y 16×16 siempre 16; 128, 256 y 512 usan lo que elijas. El índice 0 queda transparente.",
                style = MaterialTheme.typography.bodySmall,
            )
            SwitchRow("Tramado (dithering)", s.dither) { vm.settings = s.copy(dither = it) }
        }

        Section("Tamaño y vista previa") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (size in LogoSizes.ALL) {
                    FilterChip(
                        selected = vm.previewSize == size,
                        onClick = { vm.previewSize = size },
                        label = { Text("$size") },
                    )
                }
            }
            Text("Se guarda el tamaño que dejes marcado.", style = MaterialTheme.typography.bodySmall)
            val p = vm.preview
            if (p == null) {
                Text("Elige una imagen para ver el resultado.", style = MaterialTheme.typography.bodySmall)
            } else {
                PreviewPair(p, s.hudStretch)
                Text(
                    "${p.size}×${p.size} · ${p.indexed.opaqueColors} colores usados (máx. ${p.colorLimit}) · PNG indexado de ${
                        if (p.indexed.colorCount <= 16) 4 else 8
                    } bits",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(LogoSizes.usage(p.size), style = MaterialTheme.typography.bodySmall)
            }
        }

        Section("Guardar") {
            OutlinedTextField(
                value = vm.baseName,
                onValueChange = { vm.baseName = it },
                label = { Text("Nombre") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onSave,
                enabled = vm.source != null && vm.export !is ExportState.Working,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar ${vm.previewSize}×${vm.previewSize}") }
            when (val e = vm.export) {
                is ExportState.Working -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is ExportState.Done -> Text(e.message, style = MaterialTheme.typography.bodySmall)
                is ExportState.Failed -> Text(e.message, color = MaterialTheme.colorScheme.error)
                ExportState.Idle -> {}
            }
        }

        Text(
            "Versión ${vm.versionName}. Comprueba el resultado en PES Fan Editor y en el juego.",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun UpdateDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val u = vm.update
    val busy = u is UpdateState.Downloading || u is UpdateState.Installing
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Actualización") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (u) {
                    UpdateState.Idle, UpdateState.Checking -> {
                        Text("Buscando actualización…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    UpdateState.UpToDate -> Text("Tienes la última versión (${vm.versionName}).")
                    is UpdateState.Available -> {
                        Text("Hay una versión nueva: ${u.info.title.ifBlank { u.info.tag }}", fontWeight = FontWeight.SemiBold)
                        if (u.info.notes.isNotBlank()) {
                            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                                Text(u.info.notes, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        u.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    is UpdateState.Downloading -> {
                        Text("Descargando ${u.info.apkName ?: "actualización"}…")
                        LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth())
                    }
                    UpdateState.Installing -> Text("Descarga lista. Confirma la instalación en el cuadro de Android.")
                    is UpdateState.Failed -> Text("No se pudo actualizar: ${u.message}", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            when (u) {
                is UpdateState.Available -> TextButton(onClick = vm::startUpdate) { Text("Actualizar") }
                is UpdateState.Failed -> TextButton(onClick = vm::checkUpdate) { Text("Reintentar") }
                UpdateState.UpToDate -> TextButton(onClick = onDismiss) { Text("Cerrar") }
                else -> {}
            }
        },
        dismissButton = {
            if (!busy && u !is UpdateState.UpToDate) TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}

@Composable
private fun PreviewPair(p: RenderedLogo, stretch: Double) {
    val bmp = remember(p) {
        val a = p.preview
        Bitmap.createBitmap(a.pixels, a.width, a.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val side = 140.dp
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CheckerImage(bmp, side, side)
            Text("Archivo", style = MaterialTheme.typography.labelSmall)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CheckerImage(bmp, side * stretch.toFloat(), side)
            Text("En el HUD (×${fmt(stretch)})", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun CheckerImage(bitmap: ImageBitmap, width: Dp, height: Dp) {
    Box(
        Modifier
            .size(width, height)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFCCCCCC))
            .drawBehind {
                val cell = 10.dp.toPx()
                var y = 0f
                var row = 0
                while (y < size.height) {
                    var x = 0f
                    var col = row % 2
                    while (x < size.width) {
                        if (col % 2 == 0) drawRect(Color(0xFFEEEEEE), Offset(x, y), Size(cell, cell))
                        x += cell
                        col++
                    }
                    y += cell
                    row++
                }
            },
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
            filterQuality = FilterQuality.None,
        )
    }
}

private fun fmt(v: Double): String = String.format(Locale.US, "%.2f", v)
