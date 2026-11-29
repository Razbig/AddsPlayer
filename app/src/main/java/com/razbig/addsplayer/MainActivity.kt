package com.razbig.addsplayer

import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.FrameLayout
import android.widget.TextView
import android.view.Gravity
import android.graphics.Color
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import android.content.Intent
import android.view.KeyEvent
import android.Manifest
import android.os.Build
import android.util.Log
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import java.util.Locale
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.activity.OnBackPressedCallback

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "ADSPlayer"
        private val PLAYLIST_DISPLAY_NAMES = mapOf(
            "CoffeePoint"  to "Кавопоінт",
            "CoffeeShop"   to "Кав'ярня",
            "Gastronomy"   to "Гастроном",
            "Pizzeria"     to "Піцерія",
            "Additional1"  to "Додатковий 1",
            "Additional2"  to "Додатковий 2",
            "Additional3"  to "Додатковий 3"
        )
    }

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val videoGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions[Manifest.permission.READ_MEDIA_VIDEO] ?: false
        } else {
            permissions[Manifest.permission.READ_EXTERNAL_STORAGE] ?: false
        }

        if (videoGranted) {
            Log.d(TAG, "Разрешение на видео получено")
        }
    }

    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            lifecycleScope.launch {
                try {
                    updateMediaContent()
                    loadPlaylist()
                } catch (e: Exception) {
                    //showError("settings", "Помилка після збереження налаштувань", e)
                }
            }
        }
    }

    private lateinit var player: ExoPlayer
    private lateinit var errorTextView: TextView

    private val client = OkHttpClient()
    private val prefs by lazy { SettingsActivity.getPrefs(this) }
    private val updateManager by lazy { UpdateManager(this) }
    private val monitoringManager by lazy { MonitoringManager(this) }

    private val server get() = prefs.getString(SettingsActivity.KEY_SERVER, BuildConfig.DEFAULT_SERVER) ?: BuildConfig.DEFAULT_SERVER
    private val updateServer get() = prefs.getString(SettingsActivity.KEY_UPDATE_SERVER, BuildConfig.DEFAULT_UPDATE_SERVER) ?: BuildConfig.DEFAULT_UPDATE_SERVER
    private val monitoringServer get() = prefs.getString(SettingsActivity.KEY_MONITORING_SERVER, BuildConfig.DEFAULT_MONITORING_SERVER) ?: BuildConfig.DEFAULT_MONITORING_SERVER
    private val login  get() = prefs.getString(SettingsActivity.KEY_LOGIN, BuildConfig.DEFAULT_LOGIN) ?: BuildConfig.DEFAULT_LOGIN
    private val password get() = prefs.getString(SettingsActivity.KEY_PASSWORD, BuildConfig.DEFAULT_PASSWORD) ?: BuildConfig.DEFAULT_PASSWORD
    private val posId  get() = prefs.getString(SettingsActivity.KEY_POS_ID, BuildConfig.DEFAULT_POS_ID) ?: BuildConfig.DEFAULT_POS_ID
    private val playlistType get() = prefs.getString(SettingsActivity.KEY_PLAYLIST_TYPE, "CoffeePoint") ?: "CoffeePoint"

    private val mediaDirectory: File by lazy {
        File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "media").apply { mkdirs() }
    }

    private var mediaList = mutableListOf<MediaContent>()

    // ─── helpers ────────────────────────────────────────────────────────────

    private fun showError(source: String, message: String, e: Throwable? = null) {
        val text = "[$source] $message${e?.let { "\n${it::class.simpleName}: ${it.message}" } ?: ""}"
        Log.e(TAG, text, e)
        runOnUiThread {
            errorTextView.text = text
            errorTextView.visibility = android.view.View.VISIBLE
        }
    }

    private fun clearError() {
        runOnUiThread { errorTextView.visibility = android.view.View.GONE }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            setupFullScreen()
        }
    }

    private fun setupFullScreen() {
        supportActionBar?.hide()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    // ─── lifecycle ──────────────────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        updateManager.onResume(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkAndRequestPermissions()
        OverlayPermissionHelper.requestPermission(this)
        player = ExoPlayer.Builder(this).build()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { /* ігноруємо */ }
        })

        val playerView = PlayerView(this).apply {
            useController = false
            player = this@MainActivity.player
            keepScreenOn = true
        }

        errorTextView = TextView(this).apply {
            setBackgroundColor(Color.argb(180, 0, 0, 0))
            setTextColor(Color.RED)
            textSize = 14f
            setPadding(24, 24, 24, 24)
            visibility = android.view.View.GONE
        }

        val rootLayout = FrameLayout(this).apply {
            addView(playerView)
            addView(errorTextView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM })
        }

        setContentView(rootLayout)
        setupFullScreen()

        playerView.setOnLongClickListener {
            settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
            true
        }

        lifecycleScope.launch {
            //checkAndLoadPlaylistIfNeeded()
            loadPlaylist()
            delay(2000L) // Невелика затримка, щоб запити дозволів при старті встигли показатися

            while (true) {
                try {
                    checkAppUpdate()
                    updateMediaContent()
                    loadPlaylist()
                } catch (e: Exception) {
                    //showError("main loop", "Необроблена помилка циклу", e)
                }
                delay(3 * 3600_000L) // 3 години
            }
        }

        // Цикл відправки ping моніторингу каждые 15 хвилин
        lifecycleScope.launch {
            while (true) {
                try {
                    sendMonitoringPing()
                } catch (e: Exception) {
                    Log.e(TAG, "Помилка відправки ping моніторингу", e)
                }
                delay(15 * 60_000L) // 15 хвилин
            }
        }
    }

    private suspend fun sendMonitoringPing() {
        monitoringManager.sendPing(
            monitoringUrl = monitoringServer,
            posId = posId,
            login = login,
            password = password,
            playlistType = playlistType
        )
    }



    private suspend fun checkAppUpdate() {
        try {
            updateManager.checkAndUpdateAuto(
                activity = this,
                updateUrl = updateServer,
                posId = posId,
                login = login,
                password = password
            )
        } catch (e: Exception) {
            Log.e(TAG, "Помилка під час автоматичної перевірки оновлення додатку", e)
        }
    }

    // ─── permissions ─────────────────────────────────────────────────────────

    private fun checkAndRequestPermissions() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions += Manifest.permission.READ_MEDIA_VIDEO
            permissions += Manifest.permission.POST_NOTIFICATIONS
        } else {
            permissions += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        requestPermissionsLauncher.launch(permissions.toTypedArray())
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS,
            KeyEvent.KEYCODE_DPAD_UP -> {
                settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    // ─── media update ────────────────────────────────────────────────────────


    private val notificationPermissionLauncher =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { granted ->
            Log.d("MainActivity", "POST_NOTIFICATIONS granted: $granted")
        }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(
                    Manifest.permission.POST_NOTIFICATIONS
                )
            }
        }
    }


    private suspend fun updateMediaContent() {
        Log.d(TAG, "updateMediaContent: старт (PlaylistType: $playlistType)")
        try {
            updateMediaCatalog()
            updateMediaFiles()
            cleanupObsoleteFiles()
            clearError()
            Log.d(TAG, "updateMediaContent: завершено успішно")
        } catch (e: Exception) {
            throw e
        }
    }

    private suspend fun updateMediaCatalog() {
        Log.d(TAG, "updateMediaCatalog: запит до $server")
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(server)
                    .addHeader("Authorization", SettingsActivity.createBasicAuth(login, password))
                    .addHeader("POSID", posId)
                    .addHeader("PlaylistType", playlistType)
                    .build()

                val response = client.newCall(request).execute()

                if (!response.isSuccessful) {
                    return@withContext
                }

                val body = response.body?.string() ?: return@withContext

                val jsonArray = JSONArray(body)

                mediaList.clear()

                for (i in 0 until jsonArray.length()) {
                    try {
                        val obj = jsonArray.getJSONObject(i)
                        mediaList.add(
                            MediaContent(
                                code = obj.getString("Код"),
                                deleted = obj.optBoolean("ПометкаУдаления"),
                                playing = obj.optBoolean("ВідтворюватиАндроидТВ"),
                                lastchange = obj.getString("Змінено")
                            )
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "updateMediaCatalog: помилка парсингу $i", e)
                    }
                }

                if (mediaList.isEmpty()) {
                    val displayName = prefs.getString(SettingsActivity.KEY_PLAYLIST_TYPE_NAME, null)
                        ?: PLAYLIST_DISPLAY_NAMES[playlistType]
                        ?: playlistType
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@MainActivity,
                            "⚠️ Плейлист \"$displayName\" - відсутні відео, відображаються попередні відео",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

            } catch (e: Exception) {
                throw e
            }
        }
    }

    private suspend fun updateMediaFiles() {
        Log.d(TAG, "updateMediaFiles: обробка ${mediaList.size} файлів")

        withContext(Dispatchers.IO) {
            var downloaded = 0
            var deleted = 0

            for (media in mediaList) {
                val file = File(mediaDirectory, "${media.code}.mp4")

                // Видаляємо, якщо потрібно
                if (file.exists() && (media.deleted || !media.playing)) {
                    file.delete()
                    deleted++
                    Log.d(TAG, "🗑️ Видалено застаріле медіа: ${media.code}.mp4")
                    continue
                }

                // Завантажуємо/оновлюємо файл
                if (!media.deleted && media.playing) {

                    val needsDownload = shouldDownloadFile(file, media)
                    Log.d(TAG, "🔍 Обробка відповідного медіа ${media.code}: існує=${file.exists()}, розмір=${file.length()}B, lastchange=${media.lastchange} -> Потрібно завантажувати=$needsDownload")

                    if (needsDownload) {
                        val fileUrl = "$server${media.code}"

                        try {
                            Log.d(TAG, "📥 Завантаження: ${media.code}.mp4 з $fileUrl (POSID: $posId, PlaylistType: $playlistType)")

                            val request = Request.Builder()
                                .url(fileUrl)
                                .addHeader("Authorization", SettingsActivity.createBasicAuth(login, password))
                                .addHeader("POSID", posId)
                                .addHeader("PlaylistType", playlistType)
                                .build()

                            val response = client.newCall(request).execute()
                            val responseCode = response.code
                            val contentType = response.header("Content-Type") ?: "unknown"
                            val contentLength = response.body?.contentLength() ?: -1L

                            Log.d(TAG, "📋 Відповідь сервера для ${media.code}: HTTP $responseCode | Content-Type: $contentType | Content-Length: $contentLength байт")

                            if (response.isSuccessful) {
                                val tempFile = File(mediaDirectory, "${media.code}.tmp")

                                FileOutputStream(tempFile).use { output ->
                                    response.body?.byteStream()?.use { input ->
                                        input.copyTo(output)
                                    }
                                }

                                Log.d(TAG, "💾 Тіло відповіді для ${media.code} прочитано і збережено у ${tempFile.name} (${tempFile.length()} байт)")

                                if (tempFile.length() > 100_000) {  // мінімальна перевірка розміру
                                    tempFile.renameTo(file)
                                    downloaded++
                                    Log.d(TAG, "✅ Успішно оновлено файл: ${media.code}.mp4 (${file.length()} байт)")
                                } else {
                                    tempFile.delete()
                                    Log.e(TAG, "❌ Файл ${media.code} завантажився занадто малим (${tempFile.length()} байт)")
                                }
                            } else {
                                val errorBody = response.body?.string() ?: ""
                                Log.e(TAG, "❌ Помилка завантаження ${media.code}: HTTP $responseCode | Тіло відповіді: $errorBody")
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "❌ Помилка під час завантаження ${media.code}", e)
                        }
                        checkAndLoadPlaylistIfNeeded()
                    }
                }
            }

            Log.d(TAG, "updateMediaFiles завершено. Завантажено: $downloaded, Видалено: $deleted")
        }
    }

    private fun checkAndLoadPlaylistIfNeeded() {
        Log.d(TAG, "checkAndLoadPlaylistIfNeeded: викликана з IO-потоку")

        lifecycleScope.launch(Dispatchers.Main.immediate) {   // .immediate — важливий момент
            try {
                if (player == null) {
                    Log.e(TAG, "checkAndLoadPlaylistIfNeeded: player == null")
                    return@launch
                }

                val state = player.playbackState
                val isPlaying = player.isPlaying
                val hasMedia = player.mediaItemCount > 0

                Log.d(TAG, "Player state: $state | isPlaying: $isPlaying | hasMedia: $hasMedia")

                // Оновлюємо якщо плеєр не грає
                if (state == Player.STATE_IDLE ||
                    state == Player.STATE_ENDED ||
                    !isPlaying) {

                    Log.d(TAG, "✅ Плеєр вільний → виконуємо loadPlaylist()")
                    loadPlaylist()
                } else {
                    Log.d(TAG, "⏭️ Плеєр зайнятий — пропускаємо оновлення")
                }
            } catch (e: Exception) {
                Log.e(TAG, "❌ Помилка в checkAndLoadPlaylistIfNeeded", e)
            }
        }
    }

    private fun isValidMp4(file: File): Boolean {
        return try {
            val header = ByteArray(12)
            file.inputStream().use { it.read(header, 0, 12) }
            header.size >= 8 &&
                    header[4] == 0x66.toByte() &&
                    header[5] == 0x74.toByte() &&
                    header[6] == 0x79.toByte() &&
                    header[7] == 0x70.toByte()
        } catch (e: Exception) {
            false
        }
    }

    private fun cleanupObsoleteFiles() {
        val currentCodes = mediaList
            .filter { !it.deleted && it.playing }
            .map { it.code }
            .toSet()

        val filesToDelete = mediaDirectory.listFiles()?.filter { file ->
            file.extension == "mp4" && file.nameWithoutExtension !in currentCodes
        } ?: emptyList()

        if (filesToDelete.isNotEmpty()) {
            Log.d(TAG, "Видаляємо ${filesToDelete.size} застарілих файлів")
            filesToDelete.forEach { file ->
                if (file.delete()) {
                    Log.d(TAG, "Видалено: ${file.name}")
                } else {
                    Log.w(TAG, "Не вдалося видалити: ${file.name}")
                }
            }
        }
    }

    private fun loadPlaylist() {
        val allFiles = mediaDirectory.listFiles()?.filter { it.extension == "mp4" } ?: emptyList()
        val mediaItems = allFiles.sortedBy { it.name }.map { MediaItem.fromUri(Uri.fromFile(it)) }

        if (mediaItems.isEmpty()) return

        player.setMediaItems(mediaItems)
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.prepare()
        if (!player.isPlaying) player.play()
    }

    override fun onDestroy() {
        super.onDestroy()
        player.release()
    }

    fun String.toLastChangeMillis(): Long {
        return try {
            val formatter = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
            formatter.parse(this)?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun shouldDownloadFile(file: File, media: MediaContent): Boolean {
        if (!file.exists() || file.length() == 0L) return true
        if (media.lastchange.isNullOrBlank()) return false

        val fileLastModified = file.lastModified()
        val serverLastChange = media.lastchange.toLastChangeMillis()

        return serverLastChange > fileLastModified
    }

}

data class MediaContent(
    val code: String,
    val deleted: Boolean,
    val playing: Boolean,
    val lastchange: String? = null
)