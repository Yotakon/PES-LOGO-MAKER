package com.peslogomaker.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.peslogomaker.R
import com.peslogomaker.core.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val LATEST = "https://api.github.com/repos/Yotakon/PES-LOGO-MAKER/releases/latest"

private class Update(val version: String, val apk: String)

/** La release más nueva que la instalada; null si no la hay o no se puede consultar (sin conexión). */
private fun findUpdate(context: Context): Update? = runCatching {
    val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: return null
    val http = URL(LATEST).openConnection() as HttpURLConnection
    val text = try {
        http.connectTimeout = 10_000
        http.readTimeout = 10_000
        http.setRequestProperty("Accept", "application/vnd.github+json")
        http.inputStream.bufferedReader().use { it.readText() }
    } finally {
        http.disconnect()
    }
    val release = JSONObject(text)
    val version = Updates.newer(installed, release.getString("tag_name")) ?: return null
    val assets = release.getJSONArray("assets")
    (0 until assets.length()).map { assets.getJSONObject(it) }
        .firstOrNull { it.getString("name").endsWith(".apk") }
        ?.let { Update(version, it.getString("browser_download_url")) }
}.getOrNull()

/** Flecha de descarga que solo aparece cuando hay una versión nueva; al pulsarla el navegador baja el APK. */
@Composable
fun UpdateButton(size: Dp) {
    val context = LocalContext.current
    val update by produceState<Update?>(null) {
        value = withContext(Dispatchers.IO) { findUpdate(context.applicationContext) }
    }
    val found = update ?: return
    IconButton(
        onClick = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(found.apk)))
                Toast.makeText(context, "Descargando ${found.version}: abre el APK para instalarlo", Toast.LENGTH_LONG).show()
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(context, "No hay navegador para descargar el APK", Toast.LENGTH_LONG).show()
            }
        },
        modifier = Modifier.size(size),
    ) {
        Icon(
            painterResource(R.drawable.ic_update),
            contentDescription = "Actualizar a ${found.version}",
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}
