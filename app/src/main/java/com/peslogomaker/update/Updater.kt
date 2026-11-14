package com.peslogomaker.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.peslogomaker.core.ReleaseInfo
import com.peslogomaker.core.Updates
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** De dónde salen las actualizaciones: las publicaciones (prerelease incluidas) del repositorio PES-PSP. */
object UpdateConfig {
    const val OWNER = "Yotakon"
    const val REPO = "PES-PSP"
    const val TAG_PREFIX = "pes-logo-maker-v"
    const val RELEASES_API = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=50"
    const val DOWNLOAD_PREFIX = "https://github.com/$OWNER/$REPO/releases/download/"
}

class UpdateException(message: String) : Exception(message)

/**
 * Busca, descarga, comprueba e instala la versión nueva de esta misma app.
 *
 * Android solo instala una actualización si va firmada con la misma clave que la app instalada; además se
 * comprueba antes aquí para dar un error claro. Todas las funciones bloquean: llámalas fuera del hilo principal.
 */
object Updater {

    fun currentVersion(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"

    /** La publicación más nueva que la instalada, o null si ya está al día. */
    fun findUpdate(ctx: Context): ReleaseInfo? =
        Updates.pickNewer(ReleaseJson.parse(httpText(UpdateConfig.RELEASES_API)), UpdateConfig.TAG_PREFIX, currentVersion(ctx))

    /** Descarga el APK a la caché de la app y comprueba el MD5 de md5.txt si la publicación lo trae. */
    fun download(ctx: Context, info: ReleaseInfo, onProgress: (Float) -> Unit): File {
        val url = info.apkUrl ?: throw UpdateException("La publicación no trae APK")
        val name = info.apkName ?: throw UpdateException("La publicación no trae APK")
        if (!url.startsWith(UpdateConfig.DOWNLOAD_PREFIX) || name.contains('/') || name.contains("..")) {
            throw UpdateException("Dirección de descarga no permitida")
        }
        val dir = File(ctx.cacheDir, "updates")
        dir.deleteRecursively()
        dir.mkdirs()
        val file = File(dir, name)

        val md5 = MessageDigest.getInstance("MD5")
        val conn = open(url)
        try {
            val total = if (info.apkSize > 0) info.apkSize else conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        md5.update(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        val expected = info.md5Url?.let { Updates.md5For(httpText(it), name) }
        if (expected != null) {
            val actual = md5.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) {
                file.delete()
                throw UpdateException("La descarga llegó dañada (MD5 distinto). Vuelve a intentarlo.")
            }
        }
        return file
    }

    /** Falla si el APK no es de esta app, no es más nuevo o no está firmado con la misma clave. */
    fun verifyApk(ctx: Context, file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return // Android lo comprueba al instalar.
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        @Suppress("DEPRECATION")
        val archive = pm.getPackageArchiveInfo(file.path, flags)
            ?: throw UpdateException("El archivo descargado no es un APK válido")
        @Suppress("DEPRECATION")
        val installed = pm.getPackageInfo(ctx.packageName, flags)
        if (archive.packageName != ctx.packageName) throw UpdateException("El APK es de otra aplicación")
        if (archive.longVersionCode <= installed.longVersionCode) throw UpdateException("El APK no es más nuevo que el instalado")
        val a = signers(archive)
        val b = signers(installed)
        if (a.isEmpty() || a != b) {
            throw UpdateException("El APK está firmado con otra clave. Android no lo instalaría encima; hay que desinstalar la app y perder sus ajustes.")
        }
    }

    private fun signers(info: PackageInfo): Set<String> {
        val si = info.signingInfo ?: return emptySet()
        val certs = if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        return certs.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Abre la pantalla de Android donde se permite a esta app instalar APK. */
    fun openInstallPermissionSettings(ctx: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }

    /**
     * Envía el APK a una sesión de instalación de Android. El resultado llega a [InstallReceiver], que abre la
     * confirmación del sistema.
     */
    fun install(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName) // la sesión solo puede actualizar esta app
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("update.apk", 0, file.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val intent = Intent(ctx, InstallReceiver::class.java).setAction(InstallReceiver.ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(ctx, id, intent, flags)
            session.commit(pending.intentSender)
        }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "PESLogoMaker-Updater")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        val code = conn.responseCode
        if (code != 200) {
            conn.disconnect()
            throw UpdateException(
                if (code == 403 || code == 429) "GitHub limitó las consultas (HTTP $code). Prueba en un rato."
                else "GitHub respondió HTTP $code",
            )
        }
        return conn
    }

    private fun httpText(url: String): String {
        val conn = open(url)
        try {
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
