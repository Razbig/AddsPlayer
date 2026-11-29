package com.razbig.addsplayer

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

class UpdatePreferences(context: Context) {

    companion object {
        // Внутрішній список відкладених версій у пам'яті для поточної сесії додатку.
        // При перезапуску додатку пам'ять очищається і обмеження автоматично знімається.
        private val snoozedVersionsInSession: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }

    /**
     * Перевіряє, чи відкладено сповіщення для зазначеної версії в ПОТОЧНІЙ сесії.
     */
    fun isSnoozed(version: String): Boolean {
        return snoozedVersionsInSession.contains(version)
    }

    /**
     * Відкладає сповіщення про версію [version] у поточній сесії (до перезапуску програми).
     */
    fun snooze(version: String) {
        snoozedVersionsInSession.add(version)
    }

    /**
     * Очищає відкладені сповіщення (наприклад, при ручній перевірці оновлення).
     */
    fun clearSnooze() {
        snoozedVersionsInSession.clear()
    }
}
