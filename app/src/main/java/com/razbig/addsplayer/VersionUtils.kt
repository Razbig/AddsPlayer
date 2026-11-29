package com.razbig.addsplayer

import android.util.Log

object VersionUtils {

    private const val TAG = "VersionUtils"

    /**
     * Перевіряє, чи є [serverVersionStr] новішою за [installedVersionStr].
     * Порівнює числові компоненти версії (наприклад "1.9.0" vs "1.10.0").
     * Також враховує відсікання кінцевих нулів у 1С (наприклад, "0.14" замість "0.140").
     */
    fun isVersionNewer(installedVersionStr: String, serverVersionStr: String): Boolean {
        if (serverVersionStr.isBlank()) {
            Log.w(TAG, "Версія сервера порожня")
            return false
        }
        if (installedVersionStr.isBlank()) {
            Log.w(TAG, "Встановлена версія порожня")
            return false
        }

        try {
            val cleanInstalled = installedVersionStr.trim().split("-")[0]
            val cleanServer = serverVersionStr.trim().split("-")[0]

            if (cleanInstalled == cleanServer) {
                return false
            }

            val installedRawParts = cleanInstalled.split(".")
            val serverRawParts = cleanServer.split(".")

            val installedParts = installedRawParts.mapNotNull { it.toIntOrNull() }
            val serverParts = serverRawParts.mapNotNull { it.toIntOrNull() }

            if (installedParts.isEmpty() || serverParts.isEmpty()) {
                Log.w(TAG, "Не вдалося розпарсити версії: installed=$installedVersionStr, server=$serverVersionStr")
                return false
            }

            val isDecimalFormat = installedRawParts.size <= 2 && serverRawParts.size <= 2

            val maxLength = maxOf(installedParts.size, serverParts.size)
            for (i in 0 until maxLength) {
                val inst = installedParts.getOrElse(i) { 0 }
                val serv = serverParts.getOrElse(i) { 0 }
                if (serv > inst) {
                    return true
                }
                if (serv < inst) {
                    // Обробка випадку 1С, коли "0.140" зберігається/передається як число "0.14" (відсікається кінцевий нуль)
                    if (isDecimalFormat && i == 1) {
                        val instStr = installedRawParts.getOrNull(i) ?: ""
                        val servStr = serverRawParts.getOrNull(i) ?: ""
                        if (servStr.isNotBlank() && instStr.isNotBlank() && servStr.length < instStr.length) {
                            val servPadded = servStr.padEnd(instStr.length, '0').toIntOrNull()
                            val instInt = instStr.toIntOrNull()
                            if (servPadded != null && instInt != null) {
                                if (servPadded > instInt) {
                                    return true
                                } else if (servPadded < instInt) {
                                    return false
                                }
                            }
                        }
                    }
                    return false
                }
            }
            return false
        } catch (e: Exception) {
            Log.e(TAG, "Помилка при порівнянні версій ($installedVersionStr vs $serverVersionStr)", e)
            return false
        }
    }
}
