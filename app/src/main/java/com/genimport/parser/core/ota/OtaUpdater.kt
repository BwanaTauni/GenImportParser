package com.genimport.parser.core.ota

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.genimport.parser.BuildConfig
import com.genimport.parser.core.log.EventLog
import com.genimport.parser.core.log.LogKind
import com.genimport.parser.core.settings.AppSettings
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Данные о доступном обновлении: номер сборки, прямая ссылка на APK
 * и тело релиза (там первая строка — маркер BUILD_CODE, остальное читаемо).
 */
data class UpdateInfo(
    val buildCode: Int,
    val downloadUrl: String,
    val releaseNotes: String
)

/**
 * Встроенный OTA-апдейтер поверх GitHub Releases.
 *
 * Схема: CI публикует релиз с тегом `latest`, а первой строкой описания
 * пишет `BUILD_CODE:<номер прогона>`. Приложение сравнивает это число
 * с `BuildConfig.VERSION_CODE` (тоже номер прогона) и, если на сервере
 * новее, предлагает обновиться. Скачивание идёт в `cacheDir/updates`,
 * установка — через FileProvider, без сторонних библиотек и разрешений
 * на «неизвестные источники» в манифесте (система спросит сама).
 */
object OtaUpdater {

    /** Откуда берём последний релиз. */
    const val RELEASE_API =
        "https://api.github.com/repos/BwanaTauni/GenImportParser/releases/latest"

    /** Имя ассета в релизе — совпадает с тем, что кладёт воркфлоу. */
    const val APK_ASSET_NAME = "GenImportParser.apk"

    /** Таймаут сети: 8 секунд на соединение и на чтение. */
    private const val TIMEOUT_MS = 8_000

    private const val USER_AGENT = "GenImportParser-OTA"

    /** Каталог загрузок внутри cacheDir; тот же путь прописан в file_paths.xml. */
    private const val UPDATES_DIR = "updates"

    private val buildCodeRegex = Regex("""BUILD_CODE:(\d+)""")

    /**
     * Проверяет последний релиз. Возвращает [UpdateInfo] только если
     * сборка на сервере новее, автопроверка включена и отсрочка истекла;
     * во всех остальных случаях — `null` (в том числе при любой ошибке сети).
     */
    suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        // Настройки проверяются до сети: выключенный OTA не должен тратить трафик.
        if (!AppSettings.otaEnabled) return@withContext null
        if (System.currentTimeMillis() < AppSettings.otaSnoozeUntil) return@withContext null

        try {
            val json = fetchReleaseJson()
            val remoteBuildCode = buildCodeRegex
                .find(json.optString("body", ""))
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
                ?: return@withContext null
            val downloadUrl = findApkUrl(json) ?: return@withContext null

            if (remoteBuildCode > BuildConfig.VERSION_CODE) {
                EventLog.log(
                    LogKind.INFO,
                    "[OTA]",
                    "Доступно обновление",
                    "сборка $remoteBuildCode против ${BuildConfig.VERSION_CODE}"
                )
                UpdateInfo(
                    buildCode = remoteBuildCode,
                    downloadUrl = downloadUrl,
                    releaseNotes = json.optString("body", "").trim()
                )
            } else {
                null
            }
        } catch (e: Exception) {
            // Сеть недоступна или GitHub ответил не JSON — это не ошибка экрана.
            EventLog.log(LogKind.INFO, "[OTA]", "Проверка не удалась", e.message.orEmpty())
            null
        }
    }

    /**
     * Скачивает APK с прогрессом `0f..1f` и открывает системный установщик.
     *
     * @return true, если установщик запущен; false при сетевой ошибке.
     * Исключение установщика (например, запрет установки в настройках)
     * тоже логируется и не роняет приложение.
     */
    suspend fun downloadAndInstall(
        context: Context,
        downloadUrl: String,
        onProgress: (Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val apkFile = downloadApk(context, downloadUrl, onProgress)
            withContext(Dispatchers.Main) {
                launchInstaller(context, apkFile)
            }
            EventLog.log(LogKind.INFO, "[OTA]", "APK скачан", apkFile.name)
            true
        } catch (e: Exception) {
            EventLog.log(LogKind.INFO, "[OTA]", "Ошибка загрузки", e.message.orEmpty())
            onProgress(0f)
            false
        }
    }

    /** Качает файл в cacheDir/updates, возвращая прогресс по байтам. */
    private fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgress: (Float) -> Unit
    ): File {
        val updatesDir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
        // Чистим прошлую загрузку: установщику нужен один актуальный файл.
        updatesDir.listFiles()?.forEach { it.delete() }
        val apkFile = File(updatesDir, APK_ASSET_NAME)

        val connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.android.package-archive")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            var downloaded = 0L
            connection.inputStream.use { input ->
                apkFile.outputStream().use { output ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
            onProgress(1f)
            if (apkFile.length() <= 0L) {
                throw IllegalStateException("пустой файл")
            }
            return apkFile
        } finally {
            connection.disconnect()
        }
    }

    /** Отдаёт скачанный APK установщику через FileProvider. */
    private fun launchInstaller(context: Context, apkFile: File) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Сюда попадаем, если установщик запрещён политикой устройства.
            EventLog.log(LogKind.INFO, "[OTA]", "Установщик не открылся", e.message.orEmpty())
        }
    }

    /** Тело последнего релиза как JSON-объект. */
    private fun fetchReleaseJson(): JSONObject {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Ищет в `assets` прямую ссылку на APK. Если ассета с ожидаемым именем
     * нет — берётся первый `browser_download_url`, оканчивающийся на `.apk`.
     */
    private fun findApkUrl(json: JSONObject): String? {
        val assets = json.optJSONArray("assets") ?: return null
        var fallback: String? = null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val url = asset.optString("browser_download_url", "")
            if (url.isBlank()) continue
            if (asset.optString("name", "") == APK_ASSET_NAME) return url
            if (fallback == null && url.endsWith(".apk", ignoreCase = true)) fallback = url
        }
        return fallback
    }
}
