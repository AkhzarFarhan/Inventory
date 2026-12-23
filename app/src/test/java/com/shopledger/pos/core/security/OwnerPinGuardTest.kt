package com.shopledger.pos.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shopledger.pos.core.security.OwnerPinGuard.Result
import com.shopledger.pos.ui.screens.security.countdownText
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OwnerPinGuardTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("guard-test", Context.MODE_PRIVATE)
    private var now = 1_800_000_000_000L
    private val guard get() = OwnerPinGuard(prefs) { now }
    private fun check(pin: String) = guard.check(pin) { it == "2580" }

    @Before
    fun reset() { prefs.edit().clear().commit() }

    @Test
    fun firstWrongPinsOnlyCountDown_thenEveryWrongPinWaitsLonger() {
        assertEquals(listOf(4, 3, 2, 1).map { Result.Wrong(it) }, List(4) { check("0000") })
        assertEquals(Result.Wait(30_000L), check("0000"))
        // While waiting even the right PIN is not looked at, also after the app was closed (a new guard on the same prefs).
        now += 10_000L
        assertEquals(Result.Wait(20_000L), check("2580"))
        now += 20_000L
        assertEquals(Result.Wait(60_000L), check("0000"))
        now += 60_000L
        assertEquals(Result.Correct, check("2580"))
        assertEquals(Result.Wrong(4), check("0000"))
    }

    @Test
    fun theWaitNeverGrowsPastFifteenMinutes() {
        repeat(30) { check("0000"); now += OwnerPinGuard.MAX_WAIT_MS }
        assertEquals(Result.Wait(OwnerPinGuard.MAX_WAIT_MS), check("0000"))
    }

    @Test
    fun movingTheClockBackDoesNotLockTheOwnerOut() {
        repeat(5) { check("0000") }
        now -= 3 * 24 * 60 * 60 * 1000L
        assertEquals(Result.Correct, check("2580"))
    }

    @Test
    fun countdownIsRoundedUp() {
        assertEquals("0:30", countdownText(30_000L))
        assertEquals("0:01", countdownText(1L))
        assertEquals("15:00", countdownText(15 * 60_000L))
    }
}
