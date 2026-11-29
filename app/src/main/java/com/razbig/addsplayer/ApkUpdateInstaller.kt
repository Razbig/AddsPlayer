package com.razbig.addsplayer

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.solrudev.ackpine.installer.InstallFailure
import ru.solrudev.ackpine.installer.PackageInstaller
import ru.solrudev.ackpine.installer.createSession
import ru.solrudev.ackpine.session.Session
import ru.solrudev.ackpine.session.await
import ru.solrudev.ackpine.session.parameters.Confirmation
import java.io.File

object ApkUpdateInstaller {

    private const val TAG = "ApkUpdateInstaller"

    /**
     * Передає локальний APK-файл у бібліотеку Ackpine для встановлення.
     */
    suspend fun install(context: Context, apkFile: File): Boolean = withContext(Dispatchers.IO) {
        require(apkFile.isFile && apkFile.length() > 0) {
            "APK не знайдено або файл порожній"
        }

        val appContext = context.applicationContext
        val apkUri: Uri = try {
            FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                apkFile
            )
        } catch (e: Exception) {
            Log.w(TAG, "Не вдалося отримати FileProvider URI, використовуємо Uri.fromFile", e)
            Uri.fromFile(apkFile)
        }

        Log.d(TAG, "🚀 Початок встановлення через Ackpine: $apkUri (${apkFile.length()} байт)")

        try {
            val packageInstaller = PackageInstaller.getInstance(appContext)
            val session = packageInstaller.createSession(apkUri) {
                confirmation = Confirmation.IMMEDIATE
            }

            val result = session.await()
            when (result) {
                is Session.State.Succeeded -> {
                    Log.d(TAG, "✅ Ackpine: Встановлення успішно завершено")
                    true
                }
                is Session.State.Failed -> {
                    val failure = result.failure
                    when (failure) {
                        is InstallFailure.Conflict -> {
                            Log.e(TAG, "❌ Помилка встановлення [Conflict]: підписи APK не збігаються з уже встановленим додатком (${failure.message})")
                        }
                        is InstallFailure.Blocked -> {
                            Log.e(TAG, "❌ Помилка встановлення [Blocked]: Play Protect або система заблокувала встановлення (${failure.message})")
                        }
                        is InstallFailure.Aborted -> {
                            Log.w(TAG, "⚠️ Встановлення скасовано користувачем або системою [Aborted]: ${failure.message}")
                        }
                        else -> {
                            Log.e(TAG, "❌ Ackpine: Помилка встановлення - ${failure::class.simpleName}: ${failure.message}")
                        }
                    }
                    false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "❌ Помилка під час запуску Ackpine сесії", e)
            false
        }
    }
}
