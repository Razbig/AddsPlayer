package com.razbig.addsplayer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class UpdateManager(private val context: Context) {

    companion object {
        private const val TAG = "UpdateManager"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val updatePreferences = UpdatePreferences(context)
    private val isCheckInProgress = AtomicBoolean(false)

    private var pendingUpdateResult: UpdateCheckResult? = null
    private var isWaitingForPermission = false
    private var isAutoCheckPending = false
    private var pendingManualCallback: ((Boolean, String) -> Unit)? = null
    private var currentDialog: UpdateDialog? = null

    data class UpdateCheckResult(
        val needUpdate: Boolean,
        val lastVersion: String,
        val base64Data: String,
        val description: String? = null
    )

    /**
     * Перевіряє дозвіл на встановлення з невідомих джерел.
     */
    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    /**
     * Перевіряє, чи надано всі обов'язкові дозволи (встановлення APK та SYSTEM_ALERT_WINDOW).
     */
    fun hasAllRequiredPermissions(activity: Activity): Boolean {
        return canInstallPackages() && OverlayPermissionHelper.hasPermission(activity)
    }

    /**
     * Відкриває системний екран для надання дозволу на встановлення APK.
     */
    fun requestInstallPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * Викликається з onResume() Activity для продовження оновлення після повернення з системних налаштувань.
     */
    fun onResume(activity: Activity) {
        if (isWaitingForPermission) {
            Log.d(TAG, "UpdateManager: Повернення з системних налаштувань")
            Log.d(TAG, "UpdateManager: Повторна перевірка дозволів")

            val result = pendingUpdateResult
            val isAuto = isAutoCheckPending
            val manualCallback = pendingManualCallback

            if (!canInstallPackages()) {
                Log.w(TAG, "UpdateManager: Відсутній дозвіл на встановлення APK")
                isWaitingForPermission = false
                pendingUpdateResult = null
                pendingManualCallback = null
                manualCallback?.invoke(false, "Не надано дозвіл на встановлення з невідомих джерел")
                return
            }

            if (!OverlayPermissionHelper.hasPermission(activity)) {
                Log.w(TAG, "UpdateManager: Відсутній дозвіл SYSTEM_ALERT_WINDOW, запитуємо...")
                OverlayPermissionHelper.requestPermission(activity)
                return
            }

            isWaitingForPermission = false
            pendingUpdateResult = null
            pendingManualCallback = null

            Log.d(TAG, "UpdateManager: Усі необхідні дозволи отримано")
            if (result != null && result.needUpdate) {
                showUpdateDialog(activity, result, isAuto, manualCallback)
            }
        }
    }

    /**
     * Автоматична перевірка оновлень при запуску застосунку.
     */
    suspend fun checkAndUpdateAuto(
        activity: Activity,
        updateUrl: String,
        posId: String,
        login: String,
        password: String
    ) {
        if (isCheckInProgress.get()) {
            Log.d(TAG, "Автоматична перевірка оновлень вже виконується, пропускаємо")
            return
        }

        isCheckInProgress.set(true)
        try {
            val result = fetchUpdateInfo(updateUrl, posId, login, password)
            if (result == null || !result.needUpdate || result.base64Data.isBlank()) {
                Log.d(TAG, "Автоматична перевірка: оновлення відсутнє або неотримане")
                return
            }

            if (updatePreferences.isSnoozed(result.lastVersion)) {
                Log.d(TAG, "Автоматична перевірка: пропозицію версії ${result.lastVersion} відкладено на 24г.")
                return
            }

            Log.d(TAG, "UpdateManager: Отримано інформацію про нову версію ${result.lastVersion}")
            handleUpdateResult(activity, result, isAutoCheck = true, onResult = null)
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка під час автоматичної перевірки оновлення", e)
        } finally {
            isCheckInProgress.set(false)
        }
    }

    /**
     * Ручна перевірка оновлень з екрана налаштувань.
     */
    suspend fun checkAndUpdateManual(
        activity: Activity,
        updateUrl: String,
        posId: String,
        login: String,
        password: String,
        onResult: (Boolean, String) -> Unit
    ) {
        if (isCheckInProgress.get()) {
            withContext(Dispatchers.Main) {
                onResult(false, "Перевірка вже виконується...")
            }
            return
        }

        isCheckInProgress.set(true)
        try {
            updatePreferences.clearSnooze()
            val result = fetchUpdateInfo(updateUrl, posId, login, password)
            if (result == null) {
                withContext(Dispatchers.Main) {
                    onResult(false, "Не вдалося отримати відповідь від 1С сервісу")
                }
                return
            }

            if (!result.needUpdate || result.base64Data.isBlank()) {
                withContext(Dispatchers.Main) {
                    onResult(false, "У вас встановлена остання версія програми")
                }
                return
            }

            Log.d(TAG, "UpdateManager: Отримано інформацію про нову версію ${result.lastVersion}")
            handleUpdateResult(activity, result, isAutoCheck = false, onResult = onResult)
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка під час ручної перевірки оновлення", e)
            withContext(Dispatchers.Main) {
                onResult(false, "Помилка перевірки: ${e.message}")
            }
        } finally {
            isCheckInProgress.set(false)
        }
    }

    /**
     * Обробляє результат оновлення: перевіряє обов'язкові дозволи (встановлення APK та SYSTEM_ALERT_WINDOW).
     * Послідовно запитує дозволи у разі їх відсутності.
     */
    private suspend fun handleUpdateResult(
        activity: Activity,
        result: UpdateCheckResult,
        isAutoCheck: Boolean,
        onResult: ((Boolean, String) -> Unit)?
    ) {
        Log.d(TAG, "UpdateManager: Початок перевірки необхідних дозволів")

        if (!canInstallPackages()) {
            Log.d(TAG, "UpdateManager: Відсутній дозвіл на встановлення APK")
            pendingUpdateResult = result
            isWaitingForPermission = true
            isAutoCheckPending = isAutoCheck
            pendingManualCallback = onResult

            withContext(Dispatchers.Main) {
                Log.d(TAG, "UpdateManager: Відкрито системні налаштування дозволу на встановлення APK")
                requestInstallPermission()
            }
            return
        }

        if (!OverlayPermissionHelper.hasPermission(activity)) {
            Log.d(TAG, "UpdateManager: Відсутній дозвіл SYSTEM_ALERT_WINDOW (поверх інших програм)")
            pendingUpdateResult = result
            isWaitingForPermission = true
            isAutoCheckPending = isAutoCheck
            pendingManualCallback = onResult

            withContext(Dispatchers.Main) {
                Log.d(TAG, "UpdateManager: Відкрито системні налаштування дозволу SYSTEM_ALERT_WINDOW")
                OverlayPermissionHelper.requestPermission(activity)
            }
            return
        }

        Log.d(TAG, "UpdateManager: Усі необхідні дозволи отримано")
        withContext(Dispatchers.Main) {
            onResult?.invoke(true, "Доступне оновлення: ${result.lastVersion}")
            showUpdateDialog(activity, result, isAutoCheck, onResult)
        }
    }

    /**
     * Відображає UpdateDialog (викликається виключно після отримання всіх необхідних дозволів).
     */
    private fun showUpdateDialog(
        activity: Activity,
        result: UpdateCheckResult,
        isAutoCheck: Boolean,
        onResult: ((Boolean, String) -> Unit)?
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            Log.w(TAG, "Activity знищена, діалог не відображається")
            return
        }

        currentDialog?.dismiss()

        val dialog = UpdateDialog(
            activity = activity,
            installedVersion = BuildConfig.VERSION_NAME,
            newVersion = result.lastVersion,
            description = result.description,
            isAutoCheck = isAutoCheck,
            onUpdateClicked = {
                Log.d(TAG, "UpdateManager: Запуск завантаження та встановлення APK")
                (activity as? ComponentActivity)?.lifecycleScope?.launch {
                    processDownloadAndInstall(result.base64Data, result.lastVersion)
                }
            },
            onLaterClicked = {
                updatePreferences.snooze(result.lastVersion)
            }
        )
        currentDialog = dialog
        dialog.show()
    }

    /**
     * Перевіряє та виконує оновлення з 1С сервісу.
     */
    suspend fun checkAndUpdate(
        updateUrl: String,
        posId: String,
        login: String,
        password: String,
        currentVersionStr: String = BuildConfig.VERSION_NAME
    ) = withContext(Dispatchers.IO) {
        val result = fetchUpdateInfo(updateUrl, posId, login, password)
        if (result != null && result.needUpdate && result.base64Data.isNotBlank()) {
            processDownloadAndInstall(result.base64Data, result.lastVersion)
        }
    }

    /**
     * Виконує запит до сервісу 1С та повертає інформацію про оновлення.
     */
    private suspend fun fetchUpdateInfo(
        updateUrl: String,
        posId: String,
        login: String,
        password: String
    ): UpdateCheckResult? = withContext(Dispatchers.IO) {
        val trimmedUrl = updateUrl.trim()
        val trimmedPosId = posId.trim()
        val trimmedLogin = login.trim()
        val trimmedPassword = password.trim()

        if (trimmedUrl.isBlank()) {
            Log.w(TAG, "Update URL не вказано")
            return@withContext null
        }

        try {
            Log.d(TAG, "🔍 Запит оновлення (1С): $trimmedUrl (поточна версія ${BuildConfig.VERSION_NAME})")

            val jsonPayload = JSONObject().apply {
                put("Type", "AndroidTvAddsPlayer")
                put("Version", BuildConfig.VERSION_NAME)
                put("Касса", trimmedPosId)
                put("PlatformType", "Android")
                put("AppVersion", BuildConfig.VERSION_NAME)
                put("OSVersion", Build.VERSION.RELEASE)
                put("RAM", "${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MB")
                put("Processor", Build.MODEL)
            }.toString()

            val authHeader = SettingsActivity.createBasicAuth(trimmedLogin, trimmedPassword)
            val responseString = sendHttpRequest(trimmedUrl, jsonPayload, authHeader, trimmedPosId)
            if (responseString.isBlank()) {
                Log.e(TAG, "Отримано порожню відповідь від сервісу оновлення")
                return@withContext null
            }

            val responseJson = JSONObject(responseString)
            val needUpdate = responseJson.optBoolean("needUpdate", false)
            val lastVersion = responseJson.optString("lastVersion", "").trim()
            val base64Data = responseJson.optString("DataBase64", "")
            val description = responseJson.optString("description", "").ifBlank {
                responseJson.optString("whatsNew", "")
            }.ifBlank { null }

            val isNewer = VersionUtils.isVersionNewer(BuildConfig.VERSION_NAME, lastVersion)
            Log.d(TAG, "1С оновлення: needUpdate=$needUpdate, lastVersion=$lastVersion, isNewer=$isNewer")

            return@withContext UpdateCheckResult(
                needUpdate = needUpdate && isNewer,
                lastVersion = lastVersion,
                base64Data = base64Data,
                description = description
            )
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка під час виклику HTTP-сервісу 1С", e)
            return@withContext null
        }
    }

    /**
     * Декодує Base64, перевіряє APK та запускає встановлення через Ackpine.
     */
    private suspend fun processDownloadAndInstall(base64Data: String, expectedVersion: String) = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "📦 Декодування APK з Base64...")
            val apkBytes = Base64.decode(base64Data, Base64.DEFAULT)
            if (apkBytes == null || apkBytes.isEmpty()) {
                Log.e(TAG, "❌ Не вдалося декодувати Base64 APK")
                return@withContext
            }

            val apkFile = File(context.externalCacheDir ?: context.cacheDir, "update.apk")
            if (apkFile.exists()) apkFile.delete()

            FileOutputStream(apkFile).use { os ->
                os.write(apkBytes)
            }

            Log.d(TAG, "✅ APK збережено: ${apkFile.absolutePath} (${apkFile.length()} байт)")

            if (!validateApk(apkFile, expectedVersion)) {
                Log.e(TAG, "❌ Валідація APK не пройдена, встановлення скасовано")
                return@withContext
            }

            Log.d(TAG, "🚀 Запуск встановлення APK через Ackpine...")
            val installed = ApkUpdateInstaller.install(context, apkFile)
            if (installed) {
                Log.d(TAG, "✅ Сесію встановлення Ackpine успішно відправлено")
            } else {
                Log.e(TAG, "❌ Помилка встановлення Ackpine")
            }
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка при завантаженні або встановленні APK", e)
        }
    }

    /**
     * Перевіряє цілісність та сумісність APK-файлу перед встановленням.
     */
    private fun validateApk(apkFile: File, expectedVersion: String): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0) {
            Log.e(TAG, "Файл APK відсутній або має нульовий розмір")
            return false
        }

        return try {
            @Suppress("DEPRECATION")
            val packageInfo = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            if (packageInfo == null) {
                Log.e(TAG, "PackageManager не зміг прочитати APK файл")
                apkFile.delete()
                return false
            }

            if (packageInfo.packageName != context.packageName) {
                Log.e(TAG, "Package name APK (${packageInfo.packageName}) не збігається з поточною програмою (${context.packageName})")
                apkFile.delete()
                return false
            }

            Log.d(TAG, "✅ Валідація APK успішна: package=${packageInfo.packageName}, version=${packageInfo.versionName} (очікувалась $expectedVersion)")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Помилка при валідації APK файлу", e)
            apkFile.delete()
            false
        }
    }

    /**
     * Відправляє HTTP-запит до 1С сервісу (спочатку POST, потім fallback на GET).
     */
    private fun sendHttpRequest(urlString: String, jsonBody: String, authHeader: String, posId: String): String {
        return try {
            performHttpRequest(urlString, "POST", jsonBody, authHeader, posId)
        } catch (e: Exception) {
            Log.w(TAG, "POST запит викликав помилку, пробуємо GET: ${e.message}")
            performHttpRequest(urlString, "GET", jsonBody, authHeader, posId)
        }
    }

    private fun performHttpRequest(
        urlString: String,
        httpMethod: String,
        jsonBody: String,
        authHeader: String,
        posId: String
    ): String {
        val mediaType = "application/json; charset=utf-8".toMediaType()

        val requestBuilder = Request.Builder()
            .url(urlString)
            .addHeader("Content-Type", "application/json; charset=utf-8")

        if (authHeader.isNotBlank()) {
            requestBuilder.addHeader("Authorization", authHeader)
        }
        if (posId.isNotBlank()) {
            requestBuilder.addHeader("POSID", posId)
        }

        if (httpMethod == "POST") {
            requestBuilder.post(jsonBody.toRequestBody(mediaType))
        } else {
            requestBuilder.get()
        }

        val request = requestBuilder.build()
        client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code}: $responseBody")
            }
            return responseBody
        }
    }
}
