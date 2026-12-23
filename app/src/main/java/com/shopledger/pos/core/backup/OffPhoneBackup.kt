package com.shopledger.pos.core.backup

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

/**
 * Remembers when the owner last put a backup somewhere outside this phone. The nightly snapshots cannot help when the
 * phone is lost, stolen or broken, so the home screen reminds the owner about once a week.
 */
object OffPhoneBackup {
    private const val PREFS = "shopledger_backup_prefs"
    private const val KEY_SAVED_AT = "off_phone_saved_at"
    private const val KEY_SNOOZED_UNTIL = "off_phone_snoozed_until"

    val REMIND_AFTER_MS: Long = TimeUnit.DAYS.toMillis(7)
    val SNOOZE_MS: Long = TimeUnit.DAYS.toMillis(1)

    data class State(val savedAt: Long? = null, val snoozedUntil: Long = 0L)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        val p = prefs(context)
        _state.value = State(
            savedAt = p.getLong(KEY_SAVED_AT, 0L).takeIf { it > 0L },
            snoozedUntil = p.getLong(KEY_SNOOZED_UNTIL, 0L),
        )
    }

    fun markSaved(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_SAVED_AT, now).remove(KEY_SNOOZED_UNTIL).apply()
        _state.value = State(savedAt = now)
    }

    fun snooze(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_SNOOZED_UNTIL, now + SNOOZE_MS).apply()
        _state.value = _state.value.copy(snoozedUntil = now + SNOOZE_MS)
    }

    /**
     * Whether to show the reminder. Nothing to lose yet ([hasShopData] false) means no reminder. A clock that was set
     * back (saved or snoozed "in the future") counts as due rather than silencing the reminder for a long time.
     */
    fun isDue(state: State, hasShopData: Boolean, now: Long): Boolean {
        if (!hasShopData) return false
        if (now < state.snoozedUntil && state.snoozedUntil - now <= SNOOZE_MS) return false
        val savedAt = state.savedAt ?: return true
        return now - savedAt >= REMIND_AFTER_MS || savedAt > now + SNOOZE_MS
    }
}
