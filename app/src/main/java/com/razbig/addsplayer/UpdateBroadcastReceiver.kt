package com.razbig.addsplayer

import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat

class UpdateBroadcastReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "UpdateBroadcastReceiver"
        private const val REQUEST_CODE_LAUNCH = 2002
        private const val REQUEST_CODE_SHOW = 2003
        private const val REQUEST_CODE_NOTIFICATION = 2004
        private const val NOTIFICATION_ID = 2025
        private const val CHANNEL_ID = "app_update_channel"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        Log.d(TAG, "onReceive: action=$action")

        if (action != Intent.ACTION_MY_PACKAGE_REPLACED && action != Intent.ACTION_BOOT_COMPLETED) {
            Log.d(TAG, "Ігноруємо подію: $action")
            return
        }

        Log.d(TAG, "🔄 Отримано $action: перезапуск додатку після оновлення / завантаження.")

        try {
            @Suppress("DEPRECATION")
            val packageInfo = context.packageManager.getPackageInfo(
                context.packageName,
                0
            )
            Log.d(TAG, "Поточна версія: ${packageInfo.versionName}")
        } catch (e: Exception) {
            Log.e(TAG, "Не вдалося прочитати версію", e)
        }

        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }

        if (launchIntent == null) {
            Log.e(TAG, "❌ Не знайдено Launcher Intent для ${context.packageName}")
            return
        }

        // 1. Прямий запуск MainActivity
        try {
            Log.d(TAG, "🚀 Спроба прямого запуску MainActivity...")
            context.startActivity(launchIntent)
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка при прямому startActivity: ${e.message}")
        }

        // Формуємо ActivityOptions з дозволом на запуск з фону (для Android 14 / 15 / 16)
        val optionsBundle = createBackgroundLaunchOptionsBundle()

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

        // 2. Резервний запуск через AlarmManager
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val alarmPendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_LAUNCH,
                launchIntent,
                flags,
                optionsBundle
            )
            val triggerAt = System.currentTimeMillis() + 1000L

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                val showIntent = PendingIntent.getActivity(
                    context,
                    REQUEST_CODE_SHOW,
                    launchIntent,
                    flags,
                    optionsBundle
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAt, showIntent),
                    alarmPendingIntent
                )
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, alarmPendingIntent)
            }
            Log.d(TAG, "⏰ Заплановано запуск через AlarmManager (setAlarmClock) через 1 сек.")
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка налаштування AlarmManager", e)
        }

        // 3. Додатковий спосіб: High-Priority Notification з fullScreenIntent
        try {
            showNotificationWithFullScreenIntent(context, launchIntent, flags, optionsBundle)
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка відображення сповіщення", e)
        }
    }

    private fun createBackgroundLaunchOptionsBundle(): Bundle? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) { // API 35+ (Android 15, 16)
            val options = ActivityOptions.makeBasic()
            options.setPendingIntentCreatorBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            )
            return options.toBundle()
        }
        return null
    }

    private fun showNotificationWithFullScreenIntent(
        context: Context,
        launchIntent: Intent,
        flags: Int,
        optionsBundle: Bundle?
    ) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Автозапуск оновлення",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Канал для автоматичного перезапуску додатка після оновлення"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_NOTIFICATION,
            launchIntent,
            flags,
            optionsBundle
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("AddsPlayer оновлено")
            .setContentText("Натисніть для запуску програми")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pendingIntent, true)
            .setAutoCancel(true)

        notificationManager.notify(NOTIFICATION_ID, builder.build())
    }
}
