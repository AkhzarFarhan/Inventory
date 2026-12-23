package com.shopledger.pos.core.support

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProblemReportTest {
    @Test
    fun crashDescriptionHasTheCodeLineButNeverTheMessage() {
        val crash = IllegalStateException("Ramesh Traders owes 4500", NumberFormatException("For input string: \"9876543210\""))
        val text = ProblemReport.describeCrash(crash)
        assertTrue(text.contains("java.lang.IllegalStateException"))
        assertTrue(text.contains("caused by java.lang.NumberFormatException"))
        assertTrue(text.contains("ProblemReportTest.crashDescriptionHasTheCodeLineButNeverTheMessage"))
        assertFalse(text.contains("Ramesh"))
        assertFalse(text.contains("9876543210"))
    }

    @Test
    fun reportNamesVersionAndPhone() {
        val text = ProblemReport.build(ApplicationProvider.getApplicationContext())
        listOf("App: ", "Phone: ", "Android: ", "Last crash: none").forEach { assertTrue(it, text.contains(it)) }
    }
}
