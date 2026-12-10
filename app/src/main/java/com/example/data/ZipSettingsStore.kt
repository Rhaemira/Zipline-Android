package com.example.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ZipAccent(
    val rawValue: String,
    val title: String,
    val red: Float,
    val green: Float,
    val blue: Float
) {
    VIOLET("violet", "Violet", 0.49f, 0.36f, 1.00f),
    BLUE("blue", "Blue", 0.20f, 0.52f, 1.00f),
    TEAL("teal", "Teal", 0.10f, 0.74f, 0.74f),
    GREEN("green", "Green", 0.20f, 0.78f, 0.40f),
    ORANGE("orange", "Orange", 1.00f, 0.58f, 0.10f),
    PINK("pink", "Pink", 1.00f, 0.33f, 0.58f),
    RED("red", "Red", 0.98f, 0.30f, 0.28f);

    val color: Color
        get() = Color(red = red, green = green, blue = blue)

    val lightColor: Color
        get() = Color(
            red = red + (1f - red) * 0.40f,
            green = green + (1f - green) * 0.40f,
            blue = blue + (1f - blue) * 0.40f
        )

    companion object {
        fun fromRawValue(value: String?): ZipAccent =
            entries.firstOrNull { it.rawValue == value } ?: VIOLET
    }
}

enum class ZipAppearance(val rawValue: String, val title: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromRawValue(value: String?): ZipAppearance =
            entries.firstOrNull { it.rawValue == value } ?: SYSTEM
    }
}

data class ZipSettingsState(
    val accent: ZipAccent = ZipAccent.VIOLET,
    val appearance: ZipAppearance = ZipAppearance.SYSTEM,
    val hapticsEnabled: Boolean = true,
    val liveActivityEnabled: Boolean = true,
    val notificationPrompted: Boolean = false,
    val dailyReminderEnabled: Boolean = false,
    val reminderHour: Int = 19,
    val reminderMinute: Int = 0
)

class ZipSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("zip_settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<ZipSettingsState> = _state.asStateFlow()

    private fun loadInitial(): ZipSettingsState {
        return ZipSettingsState(
            accent = ZipAccent.fromRawValue(prefs.getString(KEY_ACCENT, null)),
            appearance = ZipAppearance.fromRawValue(prefs.getString(KEY_APPEARANCE, null)),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            liveActivityEnabled = prefs.getBoolean(KEY_LIVE_ACTIVITY, true),
            notificationPrompted = prefs.getBoolean(KEY_NOTIFICATION_PROMPTED, false),
            dailyReminderEnabled = prefs.getBoolean(KEY_REMINDER_ENABLED, false),
            reminderHour = prefs.getInt(KEY_REMINDER_HOUR, 19),
            reminderMinute = prefs.getInt(KEY_REMINDER_MINUTE, 0)
        )
    }

    fun setAccent(accent: ZipAccent) {
        prefs.edit { putString(KEY_ACCENT, accent.rawValue) }
        _state.value = _state.value.copy(accent = accent)
    }

    fun setAppearance(appearance: ZipAppearance) {
        prefs.edit { putString(KEY_APPEARANCE, appearance.rawValue) }
        _state.value = _state.value.copy(appearance = appearance)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_HAPTICS, enabled) }
        _state.value = _state.value.copy(hapticsEnabled = enabled)
    }

    fun setLiveActivityEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_LIVE_ACTIVITY, enabled) }
        _state.value = _state.value.copy(liveActivityEnabled = enabled)
    }

    fun setNotificationPrompted() {
        prefs.edit { putBoolean(KEY_NOTIFICATION_PROMPTED, true) }
        _state.value = _state.value.copy(notificationPrompted = true)
    }

    fun setDailyReminder(enabled: Boolean, hour: Int = _state.value.reminderHour, minute: Int = _state.value.reminderMinute) {
        prefs.edit {
            putBoolean(KEY_REMINDER_ENABLED, enabled)
            putInt(KEY_REMINDER_HOUR, hour)
            putInt(KEY_REMINDER_MINUTE, minute)
        }
        _state.value = _state.value.copy(
            dailyReminderEnabled = enabled,
            reminderHour = hour,
            reminderMinute = minute
        )
    }

    companion object {
        private const val KEY_ACCENT = "zip.settings.accent"
        private const val KEY_APPEARANCE = "zip.settings.appearance"
        private const val KEY_HAPTICS = "zip.settings.haptics"
        private const val KEY_LIVE_ACTIVITY = "zip.settings.liveActivityEnabled"
        private const val KEY_NOTIFICATION_PROMPTED = "zip.settings.notificationPrompted"
        private const val KEY_REMINDER_ENABLED = "zip.settings.dailyReminderEnabled"
        private const val KEY_REMINDER_HOUR = "zip.settings.dailyReminderHour"
        private const val KEY_REMINDER_MINUTE = "zip.settings.dailyReminderMinute"
    }
}
