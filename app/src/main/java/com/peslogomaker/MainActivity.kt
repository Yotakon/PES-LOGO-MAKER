package com.peslogomaker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.peslogomaker.ui.MainScreen
import com.peslogomaker.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) darkColorScheme(primary = Color(0xFFEF9A9A)) else lightColorScheme(primary = Color(0xFFB71C1C)),
            ) {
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
