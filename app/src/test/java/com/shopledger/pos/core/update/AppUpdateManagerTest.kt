package com.shopledger.pos.core.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AppUpdateManagerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun versionFileOfOldAndNewReleasesIsRead() {
        val old = AppUpdateManager.parseRemoteVersion("""{"versionCode": 91, "versionName": "1.0.91", "appName": "ShopLedger POS"}""", "https://x/y")!!
        assertEquals(91L, old.code)
        assertEquals("https://x/y/ShopLedgerPOS.apk", old.apkUrl)
        assertEquals("", old.notes)
        val new = AppUpdateManager.parseRemoteVersion("""{"versionCode": 95, "versionName": "1.1.0", "notes": "Hindi printing", "apkSize": 9000000}""", "f")!!
        assertEquals("Hindi printing", new.notes)
        assertEquals(9_000_000L, new.apkSize)
    }

    @Test
    fun aBrokenVersionFileIsNoUpdate() {
        assertNull(AppUpdateManager.parseRemoteVersion("<html>Not found</html>", "f"))
        assertNull(AppUpdateManager.parseRemoteVersion("""{"versionName": "9.9"}""", "f"))
    }

    @Test
    fun aFileThatIsNotAnAppIsNeverOfferedForInstall() {
        val file = File(context.cacheDir, "bad.apk").apply { writeText("not an app") }
        assertEquals(AppUpdateManager.ApkProblem.UNREADABLE, AppUpdateManager.checkDownloadedApk(context, file))
    }
}
