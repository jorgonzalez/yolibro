package com.yolibro.app.tts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Stop reading after X chapters or Y minutes". Plain logic with an injectable
 * clock; [BookPlayer] asks it at each chapter end, and checks [isDue] for minutes.
 */
class SleepTimer(private val now: () -> Long = System::currentTimeMillis) {

    /** What's set: chapters still to finish (the current one counts), or when time is up. */
    sealed interface Setting {
        data class Chapters(val left: Int) : Setting
        data class Until(val atMillis: Long) : Setting
    }

    private val _setting = MutableStateFlow<Setting?>(null)

    /** Null when no timer is set. */
    val setting: StateFlow<Setting?> = _setting.asStateFlow()

    /** Stop at the end of the [count]th chapter, counting the one being read as the first. */
    fun stopAfterChapters(count: Int) {
        _setting.value = if (count > 0) Setting.Chapters(count) else null
    }

    fun stopAfterMinutes(minutes: Int) {
        _setting.value = if (minutes > 0) Setting.Until(now() + minutes * 60_000L) else null
    }

    fun cancel() {
        _setting.value = null
    }

    /** A chapter was read to its end: true if reading should stop now (the timer is then off). */
    fun chapterFinished(): Boolean {
        val s = _setting.value as? Setting.Chapters ?: return false
        return if (s.left <= 1) {
            _setting.value = null
            true
        } else {
            _setting.value = Setting.Chapters(s.left - 1)
            false
        }
    }

    /** The minutes have run out (the timer is then off). */
    fun takeIfDue(): Boolean {
        val s = _setting.value as? Setting.Until ?: return false
        if (now() < s.atMillis) return false
        _setting.value = null
        return true
    }

    /** Milliseconds left on a minutes timer; null otherwise. */
    fun remainingMillis(): Long? = (_setting.value as? Setting.Until)?.let { (it.atMillis - now()).coerceAtLeast(0) }

    companion object {
        val CHAPTER_CHOICES = listOf(1, 2, 3, 5)
        val MINUTE_CHOICES = listOf(10, 15, 30, 45, 60, 90)

        /** Short label for the timer button: "2 ch", "12 min", "1:05 h". */
        fun label(setting: Setting?, remainingMillis: Long?): String? = when (setting) {
            null -> null
            is Setting.Chapters -> if (setting.left == 1) "End of ch." else "${setting.left} ch"
            is Setting.Until -> {
                val minutes = ((remainingMillis ?: 0) + 59_999) / 60_000
                if (minutes >= 60) "%d:%02d h".format(minutes / 60, minutes % 60) else "$minutes min"
            }
        }
    }
}
