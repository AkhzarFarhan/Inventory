package com.shopledger.pos.core.backup

import com.shopledger.pos.core.backup.OffPhoneBackup.REMIND_AFTER_MS
import com.shopledger.pos.core.backup.OffPhoneBackup.SNOOZE_MS
import com.shopledger.pos.core.backup.OffPhoneBackup.State
import com.shopledger.pos.core.backup.OffPhoneBackup.isDue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OffPhoneBackupTest {
    private val now = 1_800_000_000_000L

    @Test
    fun remindsWhenThereIsDataButNoCopyOutsideThePhone() {
        assertFalse(isDue(State(), hasShopData = false, now = now))
        assertTrue(isDue(State(), hasShopData = true, now = now))
    }

    @Test
    fun remindsAgainAfterAWeek() {
        assertFalse(isDue(State(savedAt = now - REMIND_AFTER_MS + 1), true, now))
        assertTrue(isDue(State(savedAt = now - REMIND_AFTER_MS), true, now))
    }

    @Test
    fun laterHidesItForOneDay() {
        assertFalse(isDue(State(snoozedUntil = now + SNOOZE_MS), true, now))
        assertTrue(isDue(State(snoozedUntil = now), true, now))
    }

    @Test
    fun aClockThatWasSetBackCannotSilenceTheReminder() {
        assertTrue(isDue(State(snoozedUntil = now + 30 * SNOOZE_MS), true, now))
        assertTrue(isDue(State(savedAt = now + 30 * SNOOZE_MS), true, now))
    }
}
