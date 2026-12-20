package app.orchard.tv.ui.device

import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import app.orchard.tv.R
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.system.NetKind
import app.orchard.tv.system.NetworkStatus
import app.orchard.tv.ui.control.PhoneManagementPanel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** Smoke tests that the new split panels compose and settle without crashing on a 960×540 canvas. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-xhdpi")
class DevicePanelsSmokeTest {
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

    private fun mount(content: @androidx.compose.runtime.Composable () -> Unit) {
        val context = RuntimeEnvironment.getApplication()
        AerialSettings.init(context)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java)
            host = controller
            controller.setup()
            controller.get().setContent {
                view = LocalView.current
                Box(Modifier.size(960.dp, 540.dp)) { content() }
            }
            controller.windowFocusChanged(true)
        }
        settle()
        Thread.sleep(700)
        settle()
    }

    private fun tap(code: Int) {
        compose.runOnUiThread {
            view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        settle()
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun deviceInfoCategoriesRenderAndDpadMoves() {
        val category = mutableStateOf(DeviceInfoCategory.Overview)
        mount {
            DeviceInfoPanel(
                visible = true,
                category = category.value,
                network = NetworkStatus(NetKind.Offline),
                active = true,
                onDismiss = {},
            )
        }
        compose.onNodeWithText(text(R.string.device_title)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.device_tab_overview)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.device_tab_hardware)).assertIsDisplayed()
        // Move the left column down: each category shows its page and moves focus when entering.
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.device_brand_model)).assertIsDisplayed()
        tap(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle()
        // Back out of the detail page, then visit the rest of the categories.
        tap(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.device_lan_ip)).assertIsDisplayed()
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.device_window_size)).assertIsDisplayed()
        tap(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text(R.string.device_available_memory)).assertIsDisplayed()
    }

    @Test fun overviewShowsIpCardAndCapacityCards() {
        mount {
            DeviceInfoPanel(
                visible = true,
                category = DeviceInfoCategory.Overview,
                network = NetworkStatus(NetKind.Offline),
                active = true,
                onDismiss = {},
            )
        }
        compose.onNodeWithText(text(R.string.device_lan_ip)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.device_memory)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.device_storage)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.device_model)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.device_processor)).assertIsDisplayed()
    }

    @Test fun phoneManagementTellsOfflineFromUnavailable() {
        val network = mutableStateOf(NetworkStatus(NetKind.Offline))
        mount {
            PhoneManagementPanel(
                visible = true,
                network = network.value,
                active = true,
                onOpenNetworkSettings = {},
                onBack = {},
            )
        }
        compose.onNodeWithText(text(R.string.phone_page_offline)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.phone_page_network_settings)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.phone_page_retry)).assertIsDisplayed()
        // Connected without a LAN IPv4 (as Robolectric has none) is "temporarily unavailable".
        compose.runOnUiThread { network.value = NetworkStatus(NetKind.Wifi, "Test") }
        settle()
        compose.onNodeWithText(text(R.string.phone_page_unavailable)).assertIsDisplayed()
    }
}
