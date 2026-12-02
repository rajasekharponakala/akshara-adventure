package io.github.rajasekharponakala.akshara.data

import android.content.Context
import java.time.LocalDate

class ProgressStore(context: Context) {

    private val prefs = context.getSharedPreferences("progress", Context.MODE_PRIVATE)

    var xp: Int
        get() = prefs.getInt("xp", 0)
        private set(value) = prefs.edit().putInt("xp", value).apply()

    var streak: Int
        get() = prefs.getInt("streak", 0)
        private set(value) = prefs.edit().putInt("streak", value).apply()

    var soundEffectsEnabled: Boolean
        get() = prefs.getBoolean("sound_effects", true)
        set(value) = prefs.edit().putBoolean("sound_effects", value).apply()

    val completedLessons: Set<String>
        get() = prefs.getStringSet("completed_lessons", emptySet()) ?: emptySet()

    fun addXp(amount: Int): Int {
        xp += amount
        return xp
    }

    fun completeLesson(lessonId: String) {
        recordActivity()
        prefs.edit()
            .putStringSet("completed_lessons", completedLessons + lessonId)
            .apply()
    }

    /** Counts today towards the streak (lessons and practice sets both count). */
    fun recordActivity() {
        val today = LocalDate.now()
        val last = prefs.getString("last_completion", null)?.let(LocalDate::parse)
        streak = when {
            last == today -> streak
            last == today.minusDays(1) -> streak + 1
            else -> 1
        }
        prefs.edit()
            .putString("last_completion", today.toString())
            .apply()
    }

    /** The streak shown on launch: it is broken if the last activity was before yesterday. */
    val currentStreak: Int
        get() {
            val last = prefs.getString("last_completion", null)?.let(LocalDate::parse) ?: return 0
            return if (last >= LocalDate.now().minusDays(1)) streak else 0
        }
}
