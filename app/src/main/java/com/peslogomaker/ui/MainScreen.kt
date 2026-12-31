@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.peslogomaker.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.peslogomaker.R
import com.peslogomaker.core.LogoSizes
import com.peslogomaker.core.RenderedLogo
import com.peslogomaker.core.ResizeFilter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** A partir de este ancho (horizontal o tableta) las opciones y la vista previa van en dos columnas. */
private val WIDE_BREAKPOINT = 600.dp

/** Lado de los botones de tema: 40 dp para que los tres quepan junto al título incluso en pantallas estrechas. */
private val ICON_BUTTON = 40.dp

private val Presets = listOf(
    "Ninguno" to 1.0,
    "16:9" to LogoSizes.STRETCH_16_9,
    "16:10" to LogoSizes.STRETCH_16_10,
)

@Composable
fun MainScreen(
    vm: MainViewModel,
    onPickImage: () -> Unit,
    onPickFolder: () -> Unit,
    onSave: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth >= WIDE_BREAKPOINT
        Column(Modifier.fillMaxSize()) {
            Header(vm, Modifier.padding(horizontal = 16.dp))
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Logos") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Kits") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Logos P6PAK") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Kits P6PAK") })
                Tab(selected = tab == 4, onClick = { tab = 4 }, text = { Text("Botines") })
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> if (wide) {
                        WideLayout(vm, onPickImage, onPickFolder, onSave)
                    } else {
                        NarrowLayout(vm, onPickImage, onPickFolder, onSave)
                    }
                    1 -> KitsScreen()
                    2 -> LogosP6PakScreen()
                    3 -> KitsP6PakScreen()
                    else -> BootsScreen()
                }
            }
        }
    }
}

/** Vertical: todo en una columna con desplazamiento. */
@Composable
private fun NarrowLayout(vm: MainViewModel, onPickImage: () -> Unit, onPickFolder: () -> Unit, onSave: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PickImage(vm, onPickImage, onPickFolder)
        HudSection(vm)
        FitSection(vm)
        CenterSection(vm)
        FilterSection(vm)
        ColorsSection(vm)
        PreviewSection(vm, side = 140.dp)
        SaveSection(vm, onSave)
    }
}

/**
 * Horizontal: arriba el título; debajo dos columnas del mismo ancho, cada una con su desplazamiento.
 * A la izquierda los ajustes y a la derecha la vista previa y el guardado, para ver el resultado mientras se ajusta.
 */
@Composable
private fun WideLayout(vm: MainViewModel, onPickImage: () -> Unit, onPickFolder: () -> Unit, onSave: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PickImage(vm, onPickImage, onPickFolder)
                HudSection(vm)
                FitSection(vm)
                CenterSection(vm)
                FilterSection(vm)
                ColorsSection(vm)
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PreviewSection(vm, side = 150.dp)
                SaveSection(vm, onSave)
            }
        }
    }
}

@Composable
private fun Header(vm: MainViewModel, modifier: Modifier = Modifier) {
    val dark = vm.darkOverride ?: isSystemInDarkTheme()
    Column(modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Título y controles en la misma línea: el título toma el espacio que sobra, los iconos van pegados a la derecha.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "PES Logo Maker",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            UpdateButton(ICON_BUTTON)
            ThemeControls(vm, dark)
        }
        Text(
            "Emblemas y logos en PNG indexado para PES Fan Editor, sin estirar y con el estiramiento del HUD compensado. "
                + "Kits de PES 2011 PSP con las arrugas del juego, y editor de logos.p6pak (escudos/banderas) "
                + "para PES6 RECOMP PSP.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * Esquina superior derecha, de izquierda a derecha: paleta (solo con colores sólidos), brocha (origen de los colores)
 * y sol o luna (claro u oscuro). El icono de sol o luna muestra el modo al que se pasa al pulsarlo.
 */
@Composable
private fun ThemeControls(vm: MainViewModel, dark: Boolean) {
    var brushMenu by remember { mutableStateOf(false) }
    var paletteMenu by remember { mutableStateOf(false) }
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val solid = vm.themeMode == ThemeMode.SOLID || !dynamicSupported

    Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        if (vm.themeMode == ThemeMode.SOLID) {
            Box {
                IconButton(onClick = { paletteMenu = true }, Modifier.size(ICON_BUTTON)) {
                    Icon(painterResource(R.drawable.ic_palette), contentDescription = "Elegir color")
                }
                DropdownMenu(expanded = paletteMenu, onDismissRequest = { paletteMenu = false }) {
                    RainbowColors.forEachIndexed { i, c ->
                        DropdownMenuItem(
                            text = { Text(c.name) },
                            leadingIcon = {
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .background(c.color, CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                                )
                            },
                            trailingIcon = { if (i == vm.solidIndex) Text("✓") },
                            onClick = {
                                vm.setSolidColor(i)
                                paletteMenu = false
                            },
                        )
                    }
                }
            }
        }
        Box {
            IconButton(onClick = { brushMenu = true }, Modifier.size(ICON_BUTTON)) {
                Icon(painterResource(R.drawable.ic_brush), contentDescription = "Tema de la app")
            }
            DropdownMenu(expanded = brushMenu, onDismissRequest = { brushMenu = false }) {
                DropdownMenuItem(
                    text = { Text(if (dynamicSupported) "Material You (colores del móvil)" else "Material You (requiere Android 12)") },
                    enabled = dynamicSupported,
                    trailingIcon = { if (!solid) Text("✓") },
                    onClick = {
                        vm.chooseThemeMode(ThemeMode.DYNAMIC)
                        brushMenu = false
                    },
                )
                DropdownMenuItem(
                    text = { Text("Colores sólidos") },
                    trailingIcon = { if (solid) Text("✓") },
                    onClick = {
                        vm.chooseThemeMode(ThemeMode.SOLID)
                        brushMenu = false
                    },
                )
            }
        }
        IconButton(onClick = { vm.toggleDark(dark) }, Modifier.size(ICON_BUTTON)) {
            Icon(
                painterResource(if (dark) R.drawable.ic_light_mode else R.drawable.ic_dark_mode),
                contentDescription = if (dark) "Cambiar a modo claro" else "Cambiar a modo oscuro",
            )
        }
    }
}

@Composable
private fun PickImage(vm: MainViewModel, onPickImage: () -> Unit, onPickFolder: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = onPickImage, Modifier.fillMaxWidth()) { Text("Elegir imagen") }
        OutlinedButton(onClick = onPickFolder, Modifier.fillMaxWidth()) { Text("Elegir carpeta") }
        vm.loadError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (vm.sourceLabel.isNotEmpty()) Text("Origen: ${vm.sourceLabel}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun HudSection(vm: MainViewModel) {
    val s = vm.settings
    Section("Estiramiento del HUD") {
        Text(
            "En pantalla ancha el HUD estira la textura a lo ancho. El logo se estrecha por ese factor para que se vea con su proporción real.",
            style = MaterialTheme.typography.bodySmall,
        )
        val presetIndex = Presets.indexOfFirst { abs(s.hudStretch - it.second) < 1e-6 }
        val selected = if (vm.customStretch || presetIndex < 0) Presets.size else presetIndex
        OptionRow(Presets.map { it.first } + "Otro", selected) { i ->
            if (i < Presets.size) {
                vm.customStretch = false
                vm.settings = s.copy(hudStretch = Presets[i].second)
            } else {
                vm.customStretch = true
            }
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
}

@Composable
private fun FitSection(vm: MainViewModel) {
    val s = vm.settings
    Section("Ajuste") {
        OptionRow(listOf("Entero", "Llenar"), if (s.fill) 1 else 0) { vm.settings = s.copy(fill = it == 1) }
        Text(
            "Entero: el logo cabe completo. Llenar: ocupa todo el cuadrado y recorta lo que sobre.",
            style = MaterialTheme.typography.bodySmall,
        )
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
}

@Composable
private fun CenterSection(vm: MainViewModel) {
    val s = vm.settings
    val size = vm.previewSize
    val max = LogoSizes.maxInset(size)
    val value = s.insetPx.coerceIn(0, max)
    Section("Centrado") {
        Text(
            "Acerca el logo a su centro: cada borde se mueve hacia dentro los píxeles que elijas y el logo queda más " +
                "pequeño y centrado en el lienzo de ${size}×$size. Se suma al margen.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            if (value == 0) "Acercar al centro: sin cambio" else "Acercar al centro: $value px por cada lado",
            style = MaterialTheme.typography.bodySmall,
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { vm.settings = s.copy(insetPx = it.roundToInt()) },
            valueRange = 0f..max.toFloat(),
            // Marcas de paso solo con rangos cortos: con decenas de pasos saturan la barra.
            steps = if (max <= 32) max - 1 else 0,
        )
    }
}

@Composable
private fun FilterSection(vm: MainViewModel) {
    val s = vm.settings
    val options = listOf(ResizeFilter.BICUBIC to "Bicúbico", ResizeFilter.BILINEAR to "Bilineal")
    Section("Filtro de reescalado") {
        OptionRow(options.map { it.second }, options.indexOfFirst { it.first == s.filter }) {
            vm.settings = s.copy(filter = options[it].first)
        }
        Text(
            "Bicúbico: bordes más nítidos (recomendado para escudos y letras). Bilineal: más suave y con bordes menos marcados.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ColorsSection(vm: MainViewModel) {
    val s = vm.settings
    val options = listOf(16, 128, 256)
    Section("Colores") {
        OptionRow(options.map { "$it" }, options.indexOf(s.colors)) { vm.settings = s.copy(colors = options[it]) }
        Text(
            "Tope por tamaño: 64×64 admite hasta 128 (o 16); 32×32 y 16×16 siempre 16; 128, 256 y 512 usan lo que elijas. El índice 0 queda transparente.",
            style = MaterialTheme.typography.bodySmall,
        )
        SwitchRow("Tramado (dithering)", s.dither) { vm.settings = s.copy(dither = it) }
    }
}

@Composable
private fun PreviewSection(vm: MainViewModel, side: Dp) {
    Section("Tamaño y vista previa") {
        val sizes = LogoSizes.ALL.sorted() // de menor a mayor, de izquierda a derecha
        OptionRow(sizes.map { "$it" }, sizes.indexOf(vm.previewSize), gap = 6.dp) {
            val oldSize = vm.previewSize
            val newSize = sizes[it]
            vm.previewSize = newSize
            // Los píxeles de centrado son del tamaño elegido: al cambiar de tamaño se escalan para conservar la proporción.
            val scaled = (vm.settings.insetPx * newSize.toDouble() / oldSize).roundToInt().coerceAtMost(LogoSizes.maxInset(newSize))
            vm.settings = vm.settings.copy(insetPx = scaled)
        }
        Text("Se guarda el tamaño que dejes marcado.", style = MaterialTheme.typography.bodySmall)
        val p = vm.preview
        if (p == null) {
            Text("Elige una imagen para ver el resultado.", style = MaterialTheme.typography.bodySmall)
        } else {
            PreviewPair(p, vm.settings.hudStretch, side)
            Text(
                "${p.size}×${p.size} · ${p.indexed.opaqueColors} colores usados (máx. ${p.colorLimit}) · PNG indexado de ${
                    if (p.indexed.colorCount <= 16) 4 else 8
                } bits",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(LogoSizes.usage(p.size), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SaveSection(vm: MainViewModel, onSave: () -> Unit) {
    val folder = vm.folder
    val working = vm.export as? ExportState.Working
    Section("Guardar") {
        if (folder == null) {
            OutlinedTextField(
                value = vm.baseName,
                onValueChange = { vm.baseName = it },
                label = { Text("Nombre") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                "Se procesarán las ${folder.images.size} imágenes de «${folder.name}» y se guardarán como nombre_${vm.previewSize}.png. " +
                    "Al pulsar Guardar eliges la carpeta de destino.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Button(
            onClick = onSave,
            enabled = vm.source != null && working == null,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Guardar") }
        if (working != null) {
            if (working.total > 0) {
                LinearProgressIndicator(progress = { working.done.toFloat() / working.total }, modifier = Modifier.fillMaxWidth())
                Text("Procesando ${working.done} de ${working.total}", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = vm::cancelExport, Modifier.fillMaxWidth()) { Text("Cancelar") }
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        when (val e = vm.export) {
            is ExportState.Done -> Text(e.message, style = MaterialTheme.typography.bodySmall)
            is ExportState.Failed -> Text(e.message, color = MaterialTheme.colorScheme.error)
            else -> {}
        }
    }
}

/** Tarjeta de ancho completo: todas miden lo mismo en su columna, tengan el contenido que tengan. */
@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/**
 * Fila de opciones excluyentes: todas del mismo ancho y alto, con el mismo marco esté o no seleccionada
 * (la seleccionada solo cambia de color y de grosor de borde, no de tamaño).
 */
@Composable
internal fun OptionRow(options: List<String>, selected: Int, gap: Dp = 8.dp, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        options.forEachIndexed { i, label ->
            OptionButton(label, i == selected, { onSelect(i) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun OptionButton(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .border(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else scheme.outline, shape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 4.dp),
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PreviewPair(p: RenderedLogo, stretch: Double, side: Dp) {
    val bmp = remember(p) {
        val a = p.preview
        Bitmap.createBitmap(a.pixels, a.width, a.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    // Las vistas previas van centradas en la tarjeta (también cuando se parten en dos filas).
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
internal fun CheckerImage(bitmap: ImageBitmap, width: Dp, height: Dp) {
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
        Canvas(Modifier.fillMaxSize()) {
            // El PNG llena siempre todo el cuadro, sea cual sea su tamaño, para que el logo se vea igual de grande en
            // 16, 32, 64, 128, 256 y 512. El cuadro ya tiene la proporción del PNG (por el estiramiento del HUD en la vista
            // "En el HUD"), así que no se deforma.
            // Ampliando (PNG más pequeño que el cuadro) se usa el vecino más cercano para ver los píxeles reales;
            // reduciendo se usa filtro para no saltarse píxeles.
            val upscaling = size.height > bitmap.height
            drawImage(
                image = bitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bitmap.width, bitmap.height),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = if (upscaling) FilterQuality.None else FilterQuality.High,
            )
        }
    }
}

private fun fmt(v: Double): String = String.format(Locale.US, "%.2f", v)
