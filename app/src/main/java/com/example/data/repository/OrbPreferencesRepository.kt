package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.orbPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mars_jarvis_orb_prefs"
)

enum class OrbSizePreset(val label: String, val dp: Int) {
    SMALL("Small", 80),
    MEDIUM("Medium", 140),
    LARGE("Large", 200),
    EXTRA_LARGE("Extra Large", 260)
}

enum class OrbBorderColorOption(val label: String, val colorArgb: Int) {
    GREEN("Green", 0xFF00FF88.toInt()),
    YELLOW("Yellow", 0xFFFFE600.toInt()),
    GOLD("Gold", 0xFFFFD700.toInt()),
    WHITE("White", 0xFFFFFFFF.toInt()),
    NONE("None", 0x00000000);

    companion object {
        fun fromStored(raw: String?): OrbBorderColorOption {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: GREEN
        }
    }
}

enum class FloatingOrbBackground(val label: String) {
    TRANSPARENT("Transparent"),
    BLACK("Black"),
    BLURRED("Blurred");

    companion object {
        fun fromStored(raw: String?): FloatingOrbBackground {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: TRANSPARENT
        }
    }
}

data class OrbVisualConfig(
    val orbSizeDp: Int = 200,
    val showBorder: Boolean = true,
    val borderColor: OrbBorderColorOption = OrbBorderColorOption.GREEN,
    val borderThicknessDp: Float = 3f,
    val floatingBackground: FloatingOrbBackground = FloatingOrbBackground.TRANSPARENT,
    val showOrbOnLockScreen: Boolean = true
) {
    val hasVisibleBorder: Boolean
        get() = showBorder && borderColor != OrbBorderColorOption.NONE && borderThicknessDp > 0.1f

    val effectiveFloatingBackground: FloatingOrbBackground
        get() = if (!showBorder && floatingBackground == FloatingOrbBackground.TRANSPARENT) {
            FloatingOrbBackground.TRANSPARENT
        } else {
            floatingBackground
        }

    fun sanitized(): OrbVisualConfig {
        return copy(
            orbSizeDp = orbSizeDp.coerceIn(MIN_ORB_SIZE_DP, MAX_ORB_SIZE_DP),
            borderThicknessDp = borderThicknessDp.coerceIn(MIN_BORDER_THICKNESS_DP, MAX_BORDER_THICKNESS_DP)
        )
    }

    companion object {
        const val MIN_ORB_SIZE_DP = 60
        const val MAX_ORB_SIZE_DP = 300
        const val MIN_BORDER_THICKNESS_DP = 1f
        const val MAX_BORDER_THICKNESS_DP = 8f
    }
}

class OrbPreferencesRepository(private val context: Context) {

    val orbConfigFlow: Flow<OrbVisualConfig> = context.orbPrefsDataStore.data.map { prefs ->
        val showBorder = prefs[KEY_SHOW_BORDER] ?: true
        val rawBg = prefs[KEY_FLOATING_BACKGROUND]
        val bg = if (rawBg != null) {
            FloatingOrbBackground.fromStored(rawBg)
        } else {
            FloatingOrbBackground.TRANSPARENT
        }
        OrbVisualConfig(
            orbSizeDp = (prefs[KEY_ORB_SIZE_DP] ?: 200).coerceIn(
                OrbVisualConfig.MIN_ORB_SIZE_DP,
                OrbVisualConfig.MAX_ORB_SIZE_DP
            ),
            showBorder = showBorder,
            borderColor = OrbBorderColorOption.fromStored(prefs[KEY_BORDER_COLOR]),
            borderThicknessDp = (prefs[KEY_BORDER_THICKNESS_DP] ?: 3f).coerceIn(
                OrbVisualConfig.MIN_BORDER_THICKNESS_DP,
                OrbVisualConfig.MAX_BORDER_THICKNESS_DP
            ),
            floatingBackground = bg,
            showOrbOnLockScreen = prefs[KEY_SHOW_ORB_ON_LOCK_SCREEN] ?: true
        )
    }

    suspend fun getConfigSnapshot(): OrbVisualConfig = orbConfigFlow.first()

    suspend fun setOrbSizeDp(sizeDp: Int) {
        val clamped = sizeDp.coerceIn(OrbVisualConfig.MIN_ORB_SIZE_DP, OrbVisualConfig.MAX_ORB_SIZE_DP)
        context.orbPrefsDataStore.edit { prefs ->
            prefs[KEY_ORB_SIZE_DP] = clamped
        }
    }

    suspend fun setShowBorder(enabled: Boolean) {
        context.orbPrefsDataStore.edit { prefs ->
            prefs[KEY_SHOW_BORDER] = enabled
            if (!enabled) {
                prefs[KEY_FLOATING_BACKGROUND] = FloatingOrbBackground.TRANSPARENT.name
            }
        }
    }

    suspend fun setBorderColor(colorOption: OrbBorderColorOption) {
        context.orbPrefsDataStore.edit { prefs ->
            prefs[KEY_BORDER_COLOR] = colorOption.name
        }
    }

    suspend fun setBorderThicknessDp(thicknessDp: Float) {
        val clamped = thicknessDp.coerceIn(
            OrbVisualConfig.MIN_BORDER_THICKNESS_DP,
            OrbVisualConfig.MAX_BORDER_THICKNESS_DP
        )
        context.orbPrefsDataStore.edit { prefs ->
            prefs[KEY_BORDER_THICKNESS_DP] = clamped
        }
    }

    suspend fun setFloatingBackground(background: FloatingOrbBackground) {
        context.orbPrefsDataStore.edit { prefs ->
            prefs[KEY_FLOATING_BACKGROUND] = background.name
        }
    }

    suspend fun setShowOrbOnLockScreen(enabled: Boolean) {
        context.orbPrefsDataStore.edit { prefs ->
            prefs[KEY_SHOW_ORB_ON_LOCK_SCREEN] = enabled
        }
    }

    suspend fun resetDefaults() {
        context.orbPrefsDataStore.edit { prefs ->
            prefs.clear()
        }
    }

    companion object {
        val KEY_ORB_SIZE_DP = intPreferencesKey("orb_size_dp")
        val KEY_SHOW_BORDER = booleanPreferencesKey("show_orb_border")
        val KEY_BORDER_COLOR = stringPreferencesKey("orb_border_color")
        val KEY_BORDER_THICKNESS_DP = floatPreferencesKey("orb_border_thickness_dp")
        val KEY_FLOATING_BACKGROUND = stringPreferencesKey("floating_orb_background")
        val KEY_SHOW_ORB_ON_LOCK_SCREEN = booleanPreferencesKey("show_orb_on_lock_screen")
    }
}
