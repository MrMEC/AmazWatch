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

enum class Sort(val label: String) { DEFAULT("Default"), NAME("Name"), MAKER("Maker") }

val FONT_SIZES = 1f..1.5f

/** What the user chose in Settings. */
class Preferences(private val context: Context) {
    private val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutableTheme = MutableStateFlow(ThemeChoice.entries.firstOrNull { it.name == saved.getString("theme", null) } ?: ThemeChoice.SYSTEM)
    private val mutableColumns = MutableStateFlow(saved.getInt("columns", 2).coerceIn(2, 3))
    val theme: StateFlow<ThemeChoice> = mutableTheme.asStateFlow()
    private val mutableWallpaper = MutableStateFlow(saved.getBoolean("wallpaper", false))
    private val mutableSort = MutableStateFlow(Sort.entries.firstOrNull { it.name == saved.getString("sort", null) } ?: Sort.DEFAULT)
    /** Colours from the wallpaper. */
    val wallpaper: StateFlow<Boolean> = mutableWallpaper.asStateFlow()
    val sort: StateFlow<Sort> = mutableSort.asStateFlow()
    /** Faces per row. */
    val columns: StateFlow<Int> = mutableColumns.asStateFlow()
    private val mutableRotate = MutableStateFlow(saved.getBoolean("rotate", true))
    /** Whether two fingers also turn a picture while fitting it to the circle. */
    val rotate: StateFlow<Boolean> = mutableRotate.asStateFlow()

    private val mutableHeadingSize = MutableStateFlow(saved.getFloat("headingSize", 1f).coerceIn(FONT_SIZES))
    private val mutableTextSize = MutableStateFlow(saved.getFloat("textSize", 1f).coerceIn(FONT_SIZES))
    /** How much larger than designed the app's own headings and other text are. */
    val headingSize: StateFlow<Float> = mutableHeadingSize.asStateFlow()
    val textSize: StateFlow<Float> = mutableTextSize.asStateFlow()

    private val mutableAppFont = MutableStateFlow(saved.getString("appFont", null))
    private val mutableHeadingFont = MutableStateFlow(saved.getString("headingFont", null))
    private val mutableHiddenFonts = MutableStateFlow(saved.getStringSet("hiddenFonts", null).orEmpty().toSet())
    /** Null for the app's usual one. */
    val appFont: StateFlow<String?> = mutableAppFont.asStateFlow()
    /** Null for the same as [appFont]. */
    val headingFont: StateFlow<String?> = mutableHeadingFont.asStateFlow()
    /** Fonts that the editor doesn't offer for watch faces. */
    val hiddenFonts: StateFlow<Set<String>> = mutableHiddenFonts.asStateFlow()

    fun setAppFont(name: String?) {
        saved.edit { putString("appFont", name) }
        mutableAppFont.value = name
    }

    fun setHeadingFont(name: String?) {
        saved.edit { putString("headingFont", name) }
        mutableHeadingFont.value = name
    }

    fun setFontHidden(name: String, hidden: Boolean) {
        val now = if (hidden) hiddenFonts.value + name else hiddenFonts.value - name
        saved.edit { putStringSet("hiddenFonts", now) }
        mutableHiddenFonts.value = now
    }

    fun setTheme(choice: ThemeChoice) {
        saved.edit { putString("theme", choice.name) }
        mutableTheme.value = choice
        // Android remembers this too, so the app already opens in the right colours.
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(choice.nightMode)
    }

    fun setWallpaper(on: Boolean) {
        saved.edit { putBoolean("wallpaper", on) }
        mutableWallpaper.value = on
    }

    fun setRotate(on: Boolean) {
        saved.edit { putBoolean("rotate", on) }
        mutableRotate.value = on
    }

    fun setHeadingSize(size: Float) {
        saved.edit { putFloat("headingSize", size) }
        mutableHeadingSize.value = size
    }

    fun setTextSize(size: Float) {
        saved.edit { putFloat("textSize", size) }
        mutableTextSize.value = size
    }

    fun setSort(by: Sort) {
        saved.edit { putString("sort", by.name) }
        mutableSort.value = by
    }

    fun setColumns(count: Int) {
        saved.edit { putInt("columns", count) }
        mutableColumns.value = count
    }
}
