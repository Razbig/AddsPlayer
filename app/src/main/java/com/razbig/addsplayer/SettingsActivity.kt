package com.razbig.addsplayer

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

data class PlaylistTypeItem(val code: String, val name: String) {
    override fun toString(): String = name
}

class SettingsActivity : AppCompatActivity() {

    companion object {
        const val PREFS_NAME = "addsplayer_settings"
        const val KEY_SERVER = "server"
        const val KEY_LOGIN = "login"
        const val KEY_PASSWORD = "password"
        const val KEY_POS_ID = "pos_id"
        const val KEY_PLAYLIST_TYPE = "playlist_type"
        const val KEY_PLAYLIST_TYPE_NAME = "playlist_type_name"
        const val KEY_UPDATE_SERVER = "update_server"
        const val KEY_MONITORING_SERVER = "monitoring_server"
        const val KEY_PLAYLIST_TYPES_SERVER = "playlist_types_server"
        const val KEY_CACHED_PLAYLIST_TYPES = "cached_playlist_types_json"

        fun getPrefs(context: Context): SharedPreferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        /** Створення Basic Auth */
        fun createBasicAuth(login: String, password: String): String {
            if (login.isBlank() || password.isBlank()) return ""
            val credentials = "$login:$password"
            val encoded = android.util.Base64.encodeToString(credentials.toByteArray(), android.util.Base64.NO_WRAP)
            return "Basic $encoded"
        }
    }

    private lateinit var editPosId: TextInputEditText
    private lateinit var editPlaylistType: AutoCompleteTextView
    private lateinit var textAppVersion: TextView
    private lateinit var btnCheckUpdate: Button

    private val updateManager by lazy { UpdateManager(this) }

    private var currentPlaylistItems: List<PlaylistTypeItem> = emptyList()

    private val defaultPlaylistItems = listOf(
        PlaylistTypeItem("CoffeePoint", "Кавопоінт"),
        PlaylistTypeItem("CoffeeShop", "Кав'ярня"),
        PlaylistTypeItem("Gastronome", "Гастроном"),
        PlaylistTypeItem("Pizzeria", "Піцерія"),
        PlaylistTypeItem("Additional1", "Додатковий 1"),
        PlaylistTypeItem("Additional2", "Додатковий 2"),
        PlaylistTypeItem("Additional3", "Додатковий 3")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupFullScreen()
        setContentView(R.layout.activity_settings)

        // Ініціалізація views
        editPosId = findViewById(R.id.edit_pos_id)
        editPlaylistType = findViewById(R.id.edit_playlist_type)
        textAppVersion = findViewById(R.id.text_app_version)
        btnCheckUpdate = findViewById(R.id.btn_check_update)

        val layoutPlaylistType = findViewById<TextInputLayout>(R.id.layout_playlist_type)

        // Відкриття діалогу вибору при кліку або натисканні OK на пульті (D-Pad)
        editPlaylistType.setOnClickListener {
            showPlaylistTypeDialog()
        }

        layoutPlaylistType?.setOnClickListener {
            showPlaylistTypeDialog()
        }

        layoutPlaylistType?.setEndIconOnClickListener {
            showPlaylistTypeDialog()
        }

        textAppVersion.text = "Версія програми: ${BuildConfig.VERSION_NAME}"

        loadSettings()

        findViewById<android.view.View>(R.id.btn_exit)?.setOnClickListener {
            finish()
        }

        findViewById<Button>(R.id.btn_save).setOnClickListener {
            saveSettings()
        }

        btnCheckUpdate.setOnClickListener {
            performManualUpdateCheck()
        }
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

    override fun onResume() {
        super.onResume()
        updateManager.onResume(this)
    }

    private fun performManualUpdateCheck() {
        val prefs = getPrefs(this)
        val updateServer = prefs.getString(KEY_UPDATE_SERVER, BuildConfig.DEFAULT_UPDATE_SERVER) ?: BuildConfig.DEFAULT_UPDATE_SERVER
        val login = prefs.getString(KEY_LOGIN, BuildConfig.DEFAULT_LOGIN) ?: BuildConfig.DEFAULT_LOGIN
        val password = prefs.getString(KEY_PASSWORD, BuildConfig.DEFAULT_PASSWORD) ?: BuildConfig.DEFAULT_PASSWORD
        val posId = editPosId.text.toString().trim()

        if (updateServer.isBlank()) {
            Toast.makeText(this, "⚠️ Update URL не вказано", Toast.LENGTH_SHORT).show()
            return
        }

        btnCheckUpdate.isEnabled = false
        btnCheckUpdate.text = "Перевірка..."

        lifecycleScope.launch {
            updateManager.checkAndUpdateManual(
                activity = this@SettingsActivity,
                updateUrl = updateServer,
                posId = posId,
                login = login,
                password = password
            ) { success, message ->
                btnCheckUpdate.isEnabled = true
                btnCheckUpdate.text = "ПЕРЕВІРИТИ ОНОВЛЕННЯ"
                Toast.makeText(this@SettingsActivity, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadSettings() {
        val prefs = getPrefs(this)
        editPosId.setText(prefs.getString(KEY_POS_ID, BuildConfig.DEFAULT_POS_ID))

        currentPlaylistItems = parseCachedPlaylistTypes()
        updatePlaylistDropdown(currentPlaylistItems)

        lifecycleScope.launch {
            val serverItems = fetchPlaylistTypesServer()
            if (serverItems.isNotEmpty()) {
                currentPlaylistItems = serverItems
                updatePlaylistDropdown(serverItems)
            }
        }
    }

    private fun updatePlaylistDropdown(items: List<PlaylistTypeItem>) {
        val prefs = getPrefs(this)
        val savedCode = prefs.getString(KEY_PLAYLIST_TYPE, "CoffeePoint") ?: "CoffeePoint"

        val adapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, items)
        editPlaylistType.setAdapter(adapter)

        val selectedItem = items.find { it.code == savedCode } ?: items.firstOrNull()
        if (selectedItem != null) {
            editPlaylistType.setText(selectedItem.name, false)
        }
    }

    private fun showPlaylistTypeDialog() {
        if (currentPlaylistItems.isEmpty()) return

        val itemNames = currentPlaylistItems.map { it.name }.toTypedArray()
        val currentText = editPlaylistType.text.toString().trim()
        val selectedIndex = currentPlaylistItems.indexOfFirst { it.name == currentText }.let {
            if (it >= 0) it else 0
        }

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.playlist_type_label).replace(":", "").trim())
            .setSingleChoiceItems(itemNames, selectedIndex) { dialog, which ->
                val selected = currentPlaylistItems.getOrNull(which)
                if (selected != null) {
                    editPlaylistType.setText(selected.name, false)
                }
                dialog.dismiss()
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun parseCachedPlaylistTypes(): List<PlaylistTypeItem> {
        val prefs = getPrefs(this)
        val jsonStr = prefs.getString(KEY_CACHED_PLAYLIST_TYPES, null) ?: return defaultPlaylistItems
        return try {
            val jsonArray = JSONArray(jsonStr)
            val items = mutableListOf<PlaylistTypeItem>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val code = obj.optString("code").ifBlank { obj.optString("Код") }
                val name = obj.optString("name").ifBlank { obj.optString("Найменування") }.ifBlank { obj.optString("Назва") }
                if (code.isNotBlank()) {
                    items.add(PlaylistTypeItem(code, name.ifBlank { code }))
                }
            }
            if (items.isNotEmpty()) items else defaultPlaylistItems
        } catch (e: Exception) {
            defaultPlaylistItems
        }
    }

    private suspend fun fetchPlaylistTypesServer(): List<PlaylistTypeItem> = withContext(Dispatchers.IO) {
        val prefs = getPrefs(this@SettingsActivity)
        val url = prefs.getString(KEY_PLAYLIST_TYPES_SERVER, BuildConfig.DEFAULT_PLAYLIST_TYPES_SERVER)
            ?: BuildConfig.DEFAULT_PLAYLIST_TYPES_SERVER
        val login = prefs.getString(KEY_LOGIN, BuildConfig.DEFAULT_LOGIN) ?: BuildConfig.DEFAULT_LOGIN
        val password = prefs.getString(KEY_PASSWORD, BuildConfig.DEFAULT_PASSWORD) ?: BuildConfig.DEFAULT_PASSWORD
        val posId = prefs.getString(KEY_POS_ID, BuildConfig.DEFAULT_POS_ID) ?: BuildConfig.DEFAULT_POS_ID

        if (url.isBlank()) return@withContext emptyList()

        try {
            val authHeader = createBasicAuth(login, password)
            val requestBuilder = Request.Builder()
                .url(url.trim())
                .addHeader("Content-Type", "application/json; charset=utf-8")

            if (authHeader.isNotBlank()) {
                requestBuilder.addHeader("Authorization", authHeader)
            }
            if (posId.isNotBlank()) {
                requestBuilder.addHeader("POSID", posId.trim())
            }

            val client = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()

            client.newCall(requestBuilder.build()).execute().use { response ->
                val body = response.body?.string() ?: return@withContext emptyList()
                if (!response.isSuccessful) return@withContext emptyList()

                val jsonArray = JSONArray(body)
                val items = mutableListOf<PlaylistTypeItem>()
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val code = obj.optString("code").ifBlank { obj.optString("Код") }
                    val name = obj.optString("name").ifBlank { obj.optString("Найменування") }.ifBlank { obj.optString("Назва") }
                    if (code.isNotBlank()) {
                        items.add(PlaylistTypeItem(code, name.ifBlank { code }))
                    }
                }

                if (items.isNotEmpty()) {
                    prefs.edit().putString(KEY_CACHED_PLAYLIST_TYPES, body).apply()
                }
                return@withContext items
            }
        } catch (e: Exception) {
            Log.e("SettingsActivity", "Не вдалося отримати типи плейлистів з сервера", e)
            return@withContext emptyList()
        }
    }

    private fun saveSettings() {
        val posId = editPosId.text.toString().trim()
        val selectedText = editPlaylistType.text.toString().trim()

        val selectedItem = currentPlaylistItems.find { it.name == selectedText }
            ?: currentPlaylistItems.find { it.code == selectedText }
            ?: PlaylistTypeItem("CoffeePoint", "Кавопоінт")

        getPrefs(this).edit()
            .putString(KEY_POS_ID, posId)
            .putString(KEY_PLAYLIST_TYPE, selectedItem.code)
            .putString(KEY_PLAYLIST_TYPE_NAME, selectedItem.name)
            .apply()

        Toast.makeText(this, "✅ Налаштування збережено", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK)
        finish()
    }
}
