package com.razbig.addsplayer

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.NetworkInterface
import java.util.Collections
import java.util.UUID
import java.util.concurrent.TimeUnit

class MonitoringManager(private val context: Context) {

    companion object {
        private const val TAG = "MonitoringManager"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun sendPing(
        monitoringUrl: String,
        posId: String,
        login: String,
        password: String,
        playlistType: String
    ): Boolean = withContext(Dispatchers.IO) {
        val trimmedUrl = monitoringUrl.trim()
        if (trimmedUrl.isBlank()) {
            Log.w(TAG, "Monitoring URL не вказано")
            return@withContext false
        }

        try {
            val deviceId = getDeviceId()
            val ipAddress = getDeviceIpAddress()

            val jsonPayload = JSONObject().apply {
                put("device_id", deviceId)
                put("device_type", "Android_AddsPlayer")
                put("ip_address", ipAddress)
                put("pos_id", posId.trim())
                put("app_version", BuildConfig.VERSION_NAME)
                put("os_version", Build.VERSION.RELEASE)
                put("playlist_type", playlistType)
                put("device_model", Build.MODEL)
            }.toString()

            val authHeader = SettingsActivity.createBasicAuth(login.trim(), password.trim())
            val mediaType = "application/json; charset=utf-8".toMediaType()

            val requestBuilder = Request.Builder()
                .url(trimmedUrl)
                .addHeader("Content-Type", "application/json; charset=utf-8")

            if (authHeader.isNotBlank()) {
                requestBuilder.addHeader("Authorization", authHeader)
            }
            if (posId.isNotBlank()) {
                requestBuilder.addHeader("POSID", posId.trim())
            }

            val request = requestBuilder
                .post(jsonPayload.toRequestBody(mediaType))
                .build()

            Log.d(TAG, "📡 Відправка ping в 1С (device_id=$deviceId): $trimmedUrl ($jsonPayload)")

            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    Log.d(TAG, "✅ Ping успішно прийнято 1С: $responseBody")
                    true
                } else {
                    Log.e(TAG, "❌ Помилка Ping (HTTP ${response.code}): $responseBody")
                    false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "❌ Виняток під час відправки Ping", e)
            false
        }
    }

    /**
     * Отримує унікальний ідентифікатор пристрою (ANDROID_ID або згенерований UUID).
     */
    private fun getDeviceId(): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
            return androidId
        }
        val prefs = context.getSharedPreferences("addsplayer_device_id", Context.MODE_PRIVATE)
        var uniqueId = prefs.getString("unique_device_id", null)
        if (uniqueId.isNullOrBlank()) {
            uniqueId = UUID.randomUUID().toString()
            prefs.edit().putString("unique_device_id", uniqueId).apply()
        }
        return uniqueId
    }

    private fun getDeviceIpAddress(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                val addrs = Collections.list(intf.inetAddresses)
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress) {
                        val hostAddress = addr.hostAddress
                        val isIPv4 = hostAddress != null && hostAddress.indexOf(':') < 0
                        if (isIPv4) {
                            return hostAddress
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Не вдалося отримати IP адресу", e)
        }
        return "0.0.0.0"
    }
}
