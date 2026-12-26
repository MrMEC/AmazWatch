package dev.faceforge.app

import android.app.UiModeManager
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeChoice(val label: String, val nightMode: Int) {
    LIGHT("Light", UiModeManager.MODE_NIGHT_NO),
    DARK("Dark", UiModeManager.MODE_NIGHT_YES),
    SYSTEM("System", UiModeManager.MODE_NIGHT_AUTO), // for a single app this means "same as the phone"
}

/** What the user chose in Settings. */
class Preferences(private val context: Context) {
    private val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutableTheme = MutableStateFlow(ThemeChoice.entries.firstOrNull { it.name == saved.getString("theme", null) } ?: ThemeChoice.SYSTEM)
    private val mutableColumns = MutableStateFlow(saved.getInt("columns", 2).coerceIn(2, 3))
    val theme: StateFlow<ThemeChoice> = mutableTheme.asStateFlow()
    /** Faces per row. */
    val columns: StateFlow<Int> = mutableColumns.asStateFlow()

    fun setTheme(choice: ThemeChoice) {
        saved.edit { putString("theme", choice.name) }
        mutableTheme.value = choice
        // Android remembers this too, so the app already opens in the right colours.
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(choice.nightMode)
    }

    fun setColumns(count: Int) {
        saved.edit { putInt("columns", count) }
        mutableColumns.value = count
    }
}
