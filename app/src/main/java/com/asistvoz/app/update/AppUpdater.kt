package com.asistvoz.app.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.asistvoz.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

data class UpdateInfo(
    val version: String,
    val tagName: String,
    val releaseName: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long?
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failure(val message: String) : UpdateCheckResult
}

/**
 * Autoactualizador basado en GitHub Releases.
 *
 * Solo usa internet para consultar el último release y, si hay una versión
 * nueva, descargar su APK. El reconocimiento de voz no depende de la red.
 */
object AppUpdater {

    const val REPO_OWNER = "angelrosariobv-cpu"
    const val REPO_NAME = "AsistVoz"

    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    suspend fun checkForUpdate(currentVersion: String = BuildConfig.VERSION_NAME): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = openConnection(LATEST_RELEASE_URL, "application/vnd.github+json", followRedirects = true)
                val code = connection.responseCode
                if (code == 404) {
                    return@withContext UpdateCheckResult.Failure(
                        "Todavía no hay ningún release publicado en GitHub."
                    )
                }
                if (code == 403 || code == 429) {
                    return@withContext UpdateCheckResult.Failure(
                        "GitHub limitó temporalmente las consultas. Inténtalo de nuevo en unos minutos."
                    )
                }
                if (code !in 200..299) {
                    return@withContext UpdateCheckResult.Failure(
                        "GitHub respondió con el código HTTP $code."
                    )
                }

                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                val tagName = json.optString("tag_name").trim()
                if (tagName.isBlank()) {
                    return@withContext UpdateCheckResult.Failure("El último release no tiene etiqueta de versión.")
                }
                val remoteVersion = tagName.removePrefix("v").removePrefix("V")

                if (!VersionUtils.isNewer(remoteVersion, currentVersion)) {
                    return@withContext UpdateCheckResult.UpToDate
                }

                val assets = json.optJSONArray("assets") ?: JSONArray()
                var chosen: JSONObject? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    if (chosen == null || name.equals("AsistVoz.apk", ignoreCase = true)) {
                        chosen = asset
                    }
                }
                val apk = chosen ?: return@withContext UpdateCheckResult.Failure(
                    "El release $tagName no incluye ningún APK adjunto."
                )
                val apkUrl = apk.optString("browser_download_url")
                    .ifBlank { apk.optString("url") }
                if (apkUrl.isBlank()) {
                    return@withContext UpdateCheckResult.Failure("El APK del release no tiene URL de descarga.")
                }

                UpdateCheckResult.Available(
                    UpdateInfo(
                        version = remoteVersion,
                        tagName = tagName,
                        releaseName = json.optString("name").ifBlank { "AsistVoz $tagName" },
                        notes = json.optString("body", "").trim(),
                        apkUrl = apkUrl,
                        apkName = apk.optString("name").ifBlank { "AsistVoz.apk" },
                        apkSize = apk.optLong("size", 0L).takeIf { it > 0L }
                    )
                )
            } catch (e: IOException) {
                UpdateCheckResult.Failure("No se pudo conectar con GitHub. Comprueba tu conexión.")
            } catch (e: JSONException) {
                UpdateCheckResult.Failure("La respuesta de GitHub no tiene el formato esperado.")
            } catch (e: Exception) {
                UpdateCheckResult.Failure("No se pudo comprobar si hay actualizaciones.")
            } finally {
                connection?.disconnect()
            }
        }

    /**
     * Descarga el APK del release en cacheDir/updates y devuelve el archivo.
     * [onProgress] recibe un valor entre 0f y 1f, o null si el tamaño es desconocido.
     */
    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Float?) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val dir = File(appContext.cacheDir, "updates")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("No se pudo preparar la carpeta de descargas.")
        }

        val safeVersion = info.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "AsistVoz-$safeVersion.apk")
        val partial = File(dir, "${target.name}.part")

        // Limpia descargas antiguas para no acumular APKs en la caché.
        dir.listFiles()?.forEach { file ->
            if (file != target && file != partial) runCatching { file.delete() }
        }
        if (partial.exists()) partial.delete()

        var connection: HttpURLConnection? = null
        try {
            connection = openDownloadConnection(info.apkUrl)
            val total = connection.contentLengthLong.takeIf { it > 0L } ?: (info.apkSize ?: -1L)
            onProgress(if (total > 0L) 0f else null)

            var downloaded = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            val percent = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent / 100f)
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (downloaded <= 0L || partial.length() <= 0L) {
                throw IOException("El APK descargado está vacío.")
            }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            onProgress(1f)
            target
        } catch (e: Exception) {
            runCatching { partial.delete() }
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    /** Android 8+: permiso para instalar apps desconocidas desde esta app. */
    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** Ajuste del sistema «Instalar apps desconocidas» para AsistVoz. */
    fun unknownSourcesSettingsIntent(packageName: String): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:$packageName")
        )

    /**
     * Abre el instalador del sistema con el APK descargado a través del FileProvider.
     */
    fun installApk(context: Context, apkFile: File) {
        val appContext = context.applicationContext
        val apkUri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("AsistVoz.apk", apkUri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        appContext.startActivity(intent)
    }

    private fun openConnection(
        url: String,
        accept: String,
        followRedirects: Boolean
    ): HttpURLConnection {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = followRedirects
        connection.setRequestProperty("Accept", accept)
        connection.setRequestProperty("User-Agent", "AsistVoz/${BuildConfig.VERSION_NAME}")
        return connection
    }

    /**
     * GitHub redirige la descarga del asset a otro dominio; seguimos las
     * redirecciones manualmente (máximo 6) manteniendo las cabeceras.
     */
    private fun openDownloadConnection(rawUrl: String): HttpURLConnection {
        var currentUrl = rawUrl
        repeat(6) {
            val connection = openConnection(currentUrl, "application/octet-stream", followRedirects = false)
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("GitHub devolvió una redirección sin destino.")
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
            } else if (code in 200..299) {
                return connection
            } else {
                connection.disconnect()
                throw IOException("No se pudo descargar el APK (HTTP $code).")
            }
        }
        throw IOException("Demasiadas redirecciones al descargar el APK.")
    }
}
