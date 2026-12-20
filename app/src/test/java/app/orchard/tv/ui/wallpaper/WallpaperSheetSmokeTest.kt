package app.orchard.tv.ui.wallpaper

import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import app.orchard.tv.R
import app.orchard.tv.WallpaperCategory
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.settings.Restricted
import app.orchard.tv.system.HomeStatus
import app.orchard.tv.wallpaper.Wallpapers
import app.orchard.tv.weather.Weather
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** Smoke test: the split Personalize panel renders every category and handles D-pad navigation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-xhdpi")
class WallpaperSheetSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var host: ActivityController<ComponentActivity>? = null
    private lateinit var view: View

    @After fun close() {
        compose.runOnUiThread { host?.close() }
    }

    private fun settle(frames: Int = 45) {
        repeat(frames) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    private fun tap(code: Int) {
        compose.runOnUiThread {
            view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        settle()
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun everyCategoryRendersAndDpadWorks() {
        val context = RuntimeEnvironment.getApplication()
        AerialSettings.init(context)
        Restricted.init(context)
        Wallpapers.init(context)
        Weather.init(context)
        var phoneCategory: WallpaperCategory? = null
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java)
            host = controller
            controller.setup()
            controller.get().setContent {
                view = LocalView.current
                Box(Modifier.size(960.dp, 540.dp)) {
                    WallpaperSheet(
                        visible = true,
                        category = WallpaperCategory.Wallpaper,
                        onDismiss = {},
                        hiddenCount = 0,
                        onHiddenApps = { _, _ -> },
                        onHomeLock = { _, _, _ -> },
                        onStartScreensaver = {},
                        onPin = { _, _, _ -> },
                        onConfirmPinOff = {},
                        onDismissConfirmPinOff = {},
                        onKids = { _, _ -> },
                        homeStatus = HomeStatus.Default,
                        onPhone = { phoneCategory = it },
                    )
                }
            }
            controller.windowFocusChanged(true)
        }
        settle()
        Thread.sleep(300)
        settle()
        compose.onNodeWithText(text(R.string.wp_title)).assertIsDisplayed()
        compose.onAllNodesWithText(text(R.string.wp_wallpaper)).fetchSemanticsNodes().let { assertTrue(it.size >= 2) }

        // Home category: right content shows rows; entering and stepping back keeps the panel.
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.st_layout)).assertIsDisplayed()
        tap(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        tap(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithText(text(R.string.st_layout)).assertIsDisplayed()

        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.ss_kind)).assertIsDisplayed()
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.weather_source)).assertIsDisplayed()
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.st_pin)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.st_kids)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.family_home_screen)).assertIsDisplayed()

        // Footer row below the divider opens Phone Management and passes the source category.
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        tap(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(WallpaperCategory.Family, phoneCategory)
    }

    @Test fun wallpaperGridMovesSelectsAndOpensPlaybackSettings() {
        val context = RuntimeEnvironment.getApplication()
        AerialSettings.init(context)
        Restricted.init(context)
        Wallpapers.init(context)
        Weather.init(context)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java)
            host = controller
            controller.setup()
            controller.get().setContent {
                view = LocalView.current
                Box(Modifier.size(960.dp, 540.dp)) {
                    WallpaperSheet(
                        visible = true,
                        category = WallpaperCategory.Wallpaper,
                        onDismiss = {},
                        hiddenCount = 0,
                        onHiddenApps = { _, _ -> },
                        onHomeLock = { _, _, _ -> },
                        onStartScreensaver = {},
                        onPin = { _, _, _ -> },
                        onConfirmPinOff = {},
                        onDismissConfirmPinOff = {},
                        onKids = { _, _ -> },
                        homeStatus = HomeStatus.Default,
                        onPhone = {},
                    )
                }
            }
            controller.windowFocusChanged(true)
        }
        settle()
        Thread.sleep(300)
        settle()
        // Right enters the grid on the first card; Right moves to the second card and OK selects it.
        tap(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        tap(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        tap(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        val picked = Wallpapers.selectedId
        assertTrue(picked != Wallpapers.LATEST_DAILY)
        // OK again on the already selected card opens Playback Settings; Back returns to the grid.
        tap(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText(text(R.string.playback_settings)).assertIsDisplayed()
        compose.runOnUiThread { host?.get()?.onBackPressedDispatcher?.onBackPressed() }
        settle()
        compose.onAllNodesWithText(text(R.string.wp_wallpaper)).fetchSemanticsNodes().let { assertTrue(it.size >= 2) }
        assertEquals(picked, Wallpapers.selectedId)
    }
}
