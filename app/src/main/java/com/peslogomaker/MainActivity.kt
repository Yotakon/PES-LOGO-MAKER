package com.peslogomaker

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import com.peslogomaker.ui.MainScreen
import com.peslogomaker.ui.MainViewModel
import com.peslogomaker.ui.RainbowColors
import com.peslogomaker.ui.ThemeMode
import com.peslogomaker.ui.solidColorScheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val dark = vm.darkOverride ?: isSystemInDarkTheme()
            val context = LocalContext.current
            val colorScheme = when {
                // Material You: colores del móvil (Android 12 o superior).
                vm.themeMode == ThemeMode.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                else -> solidColorScheme(RainbowColors[vm.solidIndex].color, dark)
            }
            // Las barras del sistema son transparentes: se ve el color del tema debajo de ellas, y sus iconos
            // pasan a claros u oscuros según el modo elegido en la app (no solo el del sistema).
            SideEffect {
                val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { _ -> dark }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            MaterialTheme(colorScheme = colorScheme) {
                Surface {
                    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                        if (uri != null) vm.loadImage(uri)
                    }
                    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
                        if (uri != null) vm.exportTo(uri)
                    }
                    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                        if (uri != null) vm.loadFolder(uri)
                    }
                    val pickDestination = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                        if (uri != null) vm.exportFolderTo(uri)
                    }
                    MainScreen(
                        vm = vm,
                        onPickImage = { pickImage.launch("image/*") },
                        onPickFolder = { pickFolder.launch(null) },
                        // Con carpeta de origen se pide la carpeta de destino; con imagen suelta, el archivo.
                        onSave = { if (vm.folder != null) pickDestination.launch(null) else saveFile.launch(vm.suggestedFileName()) },
                    )
                }
            }
        }
    }
}
