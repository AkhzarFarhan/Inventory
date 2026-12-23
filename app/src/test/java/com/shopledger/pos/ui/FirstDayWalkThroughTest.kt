package com.shopledger.pos.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shopledger.pos.MainActivity
import com.shopledger.pos.R
import com.shopledger.pos.ui.i18n.AppLanguage
import com.shopledger.pos.ui.i18n.AppLanguageStore
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A shopkeeper's first day in the real app, in Hindi, on a small phone: set up the shop, sell a practice item, see the
 * bill, unlock with the PIN, remove the practice items. If this breaks, a new shop cannot start.
 *
 * Keep the width at 320dp. Robolectric gives every window the full screen size, so on a wider screen a dialog with a text
 * field is laid out forever and the test never becomes idle. Real phones give a dialog the size it asks for.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w320dp-h640dp")
class FirstDayWalkThroughTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun str(id: Int, vararg args: Any) = AppLanguageStore.wrap(context).getString(id, *args)

    @Before
    fun hindiAndNoInternet() {
        AppLanguageStore.set(context, AppLanguage.HINDI)
        // "Already checked today", so the test never asks GitHub for a new version.
        context.getSharedPreferences("shopledger_update_prefs", Context.MODE_PRIVATE).edit()
            .putLong("last_check", System.currentTimeMillis()).commit()
    }

    private fun await(matcher: SemanticsMatcher) =
        compose.waitUntil(20_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** The last match is the one on top when a sheet or the bill covers another screen. */
    private fun tap(matcher: SemanticsMatcher) {
        await(matcher and hasClickAction())
        compose.onAllNodes(matcher and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun tap(id: Int) = tap(hasText(str(id)))

    @Test
    fun setUpSellUnlockAndRemovePracticeItems() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await(hasText(str(R.string.setup_name_title)))
            compose.onNode(hasSetTextAction()).performTextInput("शर्मा किराना")
            tap(R.string.setup_next)
            tap(R.string.vertical_kirana)
            tap(R.string.setup_next)
            compose.onAllNodes(hasSetTextAction())[0].performTextInput("2580")
            compose.onAllNodes(hasSetTextAction())[1].performTextInput("2580")
            tap(R.string.setup_next)
            tap(R.string.setup_start_sample)

            await(hasText("Bathing Soap (Sabun)"))
            await(hasText(str(R.string.notice_samples_title)))
            tap(R.string.action_sell)
            compose.onNode(hasSetTextAction() and hasText(str(R.string.checkout_search_hint))).performTextInput("salt")
            tap(hasText("Iodised Salt", substring = true))
            tap(hasText(str(R.string.checkout_complete, "₹28")))
            await(hasText(str(R.string.receipt_print)))
            tap(R.string.action_done)

            tap(hasContentDescription(str(R.string.cd_seller_unlock)))
            compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("1111")
            tap(R.string.pin_unlock)
            await(hasText(str(R.string.pin_wrong_tries, 4)))
            compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("2580")
            tap(R.string.pin_unlock)
            await(hasContentDescription(str(R.string.cd_seller_lock)))

            tap(R.string.notice_samples_action)
            await(hasText(str(R.string.samples_confirm_title)))
            tap(R.string.notice_samples_action)
            compose.waitUntil(20_000) { compose.onAllNodes(hasText("Bathing Soap (Sabun)")).fetchSemanticsNodes().isEmpty() }

            // The practice sale stays in the books: its amount is the total sale on top of Bills.
            tap(R.string.tab_bills)
            await(hasText("₹28", substring = true))
        }
    }
}
