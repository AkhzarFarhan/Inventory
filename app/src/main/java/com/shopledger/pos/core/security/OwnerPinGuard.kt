package com.shopledger.pos.core.security

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.TimeUnit

/**
 * Slows down guessing of the owner PIN. The first [FREE_TRIES] wrong PINs only show an error; after that every wrong PIN
 * makes the owner wait, starting at 30 seconds and doubling up to 15 minutes. The count is stored, so closing the app
 * does not give new tries. A correct PIN, or a reset through the phone's own screen lock, clears it.
 */
class OwnerPinGuard(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    sealed interface Result {
        data object Correct : Result
        data class Wrong(val triesLeft: Int) : Result
        data class Wait(val millis: Long) : Result
    }

    /** Milliseconds until the next try is allowed; 0 when a PIN can be typed now. */
    fun waitMillis(): Long {
        val left = prefs.getLong(KEY_WAIT_UNTIL, 0L) - clock()
        // More than the longest wait means the phone's clock was moved back: never lock the owner out for days.
        return if (left in 1L..MAX_WAIT_MS) left else 0L
    }

    fun check(pin: String, isCorrect: (String) -> Boolean): Result {
        val waiting = waitMillis()
        if (waiting > 0L) return Result.Wait(waiting)
        if (isCorrect(pin)) {
            reset()
            return Result.Correct
        }
        val wrong = prefs.getInt(KEY_WRONG_COUNT, 0) + 1
        if (wrong < FREE_TRIES) {
            prefs.edit().putInt(KEY_WRONG_COUNT, wrong).commit()
            return Result.Wrong(FREE_TRIES - wrong)
        }
        val wait = (FIRST_WAIT_MS shl (wrong - FREE_TRIES).coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_WAIT_MS)
        prefs.edit().putInt(KEY_WRONG_COUNT, wrong).putLong(KEY_WAIT_UNTIL, clock() + wait).commit()
        return Result.Wait(wait)
    }

    fun reset() {
        prefs.edit().remove(KEY_WRONG_COUNT).remove(KEY_WAIT_UNTIL).commit()
    }

    /**
     * When the PIN was last removed with the phone's screen lock ("Forgot PIN?"), or null. Shown until a new PIN is set, so
     * an owner notices when someone else who can unlock the phone did it.
     */
    var removedWithScreenLockAt: Long?
        get() = prefs.getLong(KEY_REMOVED_AT, 0L).takeIf { it > 0L }
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_REMOVED_AT) else putLong(KEY_REMOVED_AT, value) }.commit()
        }

    companion object {
        const val FREE_TRIES = 5
        val FIRST_WAIT_MS: Long = TimeUnit.SECONDS.toMillis(30)
        val MAX_WAIT_MS: Long = TimeUnit.MINUTES.toMillis(15)
        private const val MAX_DOUBLINGS = 5
        private const val PREFS = "shopledger_pin_guard"
        private const val KEY_WRONG_COUNT = "wrong_count"
        private const val KEY_WAIT_UNTIL = "wait_until"
        private const val KEY_REMOVED_AT = "removed_with_screen_lock_at"

        fun forApp(context: Context) =
            OwnerPinGuard(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
}
