package com.peslogomaker

import android.app.Activity
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.peslogomaker.ui.MainScreen
import com.peslogomaker.ui.MainViewModel
import com.peslogomaker.ui.RainbowColors
import com.peslogomaker.ui.ThemeMode
import com.peslogomaker.ui.solidColorScheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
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
            // Iconos de la barra de estado y de navegación legibles sobre el fondo elegido.
            val view = LocalView.current
            SideEffect {
                val window = (view.context as Activity).window
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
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
