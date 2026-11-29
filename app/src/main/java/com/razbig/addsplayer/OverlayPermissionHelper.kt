
package com.razbig.addsplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log

object OverlayPermissionHelper {

    private const val TAG = "OverlayPermissionHelper"

    fun hasPermission(activity: Activity): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                Settings.canDrawOverlays(activity)
    }

    fun requestPermission(activity: Activity) {

        if (hasPermission(activity)) {
            Log.d(TAG, "✅ SYSTEM_ALERT_WINDOW вже надано")
            return
        }

        AlertDialog.Builder(activity)
            .setTitle("Дозвіл на автоматичний запуск")
            .setMessage(
                "Для автоматичного запуску AddsPlayer після оновлення " +
                        "потрібно надати дозвіл «Показувати поверх інших програм».\n\n" +
                        "Застосунок не буде створювати поверх інших вікон жодних елементів. " +
                        "Дозвіл використовується для автоматичного запуску після оновлення."
            )
            .setPositiveButton("Відкрити налаштування") { _, _ ->

                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${activity.packageName}")
                )

                try {
                    activity.startActivity(intent)
                } catch (e: Exception) {
                    Log.e(TAG, "Не вдалося відкрити налаштування з package, пробуємо загальні", e)
                    try {
                        val fallbackIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        activity.startActivity(fallbackIntent)
                    } catch (ex: Exception) {
                        Log.e(TAG, "Не вдалося відкрити налаштування", ex)
                    }
                }
            }
            .setNegativeButton("Пізніше", null)
            .show()
    }
}
