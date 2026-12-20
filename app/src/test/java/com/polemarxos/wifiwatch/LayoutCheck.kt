package com.polemarxos.wifiwatch

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.polemarxos.wifiwatch.data.Prefs
import com.polemarxos.wifiwatch.data.Store
import com.polemarxos.wifiwatch.data.Usage
import com.polemarxos.wifiwatch.ui.Actions
import com.polemarxos.wifiwatch.ui.AppScreen
import com.polemarxos.wifiwatch.ui.CheckUi
import com.polemarxos.wifiwatch.ui.SecurityUi
import com.polemarxos.wifiwatch.ui.Tab
import com.polemarxos.wifiwatch.ui.ToolRun
import com.polemarxos.wifiwatch.ui.ToolUi
import com.polemarxos.wifiwatch.ui.UpdateState
import com.polemarxos.wifiwatch.ui.UpdateUi
import com.polemarxos.wifiwatch.update.Updater
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * GUI check: every screen and dialog at 320 dp wide with 130 % text, English + Greek, light + dark.
 * Run with  ./gradlew testDebugUnitTest -Pscreenshots --tests LayoutCheck  → PNGs in app/build/layout
 * Without -Pscreenshots it still composes every screen (catches crashes).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h780dp-xhdpi")
class LayoutCheck {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun allScreens() {
        val shot = Shooter(rule)
        Store.setForTest(Demo.networks)
        Prefs.setForTest(Demo.settings, Demo.usage)
        for (lang in listOf("en", "el")) for (dark in listOf(false, true)) {
            val tag = "$lang-${if (dark) "dark" else "light"}"
            SecurityUi.router = CheckUi(result = Demo.router)
            SecurityUi.intercept = CheckUi(result = Demo.interceptBad)
            for (tab in Tab.entries) {
                shot.show(lang, dark, 1.3f) {
                    AppScreen(tab, {}, Demo.networks, null, Demo.settings, Demo.usage, Demo.status, Actions.None, now = Demo.now)
                }
                shot.save("$tag-${tab.name.lowercase()}")
            }
            // Settings, scrolled to the bottom
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.SETTINGS, {}, Demo.networks, null, Demo.settings, Demo.usage, Demo.status, Actions.None, now = Demo.now)
            }
            rule.onNodeWithText("GitHub").performScrollTo()
            rule.waitForIdle()
            shot.save("$tag-settings-bottom")

            // Notifications off: no background work, 0 % battery
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.SETTINGS, {}, Demo.networks, null, Demo.settings.copy(notify = false), Usage(),
                    Demo.status.copy(watchRunning = false), Actions.None, now = Demo.now)
            }
            shot.save("$tag-settings-notify-off")

            // A VPN (Aspida) blocks the scan
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.DEVICES, {}, Demo.networks, null, Demo.settings, Demo.usage,
                    Demo.status.copy(vpnBlocked = true, aspida = true), Actions.None, now = Demo.now)
            }
            shot.save("$tag-vpn-blocked")

            // Not on Wi-Fi
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.DEVICES, {}, Demo.networks, null, Demo.settings, Demo.usage, Demo.offline, Actions.None, now = Demo.now)
            }
            shot.save("$tag-no-wifi")

            // First run: on Wi-Fi, nothing scanned
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.DEVICES, {}, emptyList(), null, Demo.settings.copy(notify = false), Usage(),
                    Demo.status.copy(currentNetworkId = null, watchRunning = false), Actions.None, now = Demo.now)
            }
            shot.save("$tag-first-run")

            // Watch prompt for an unwatched network
            val unwatched = Demo.networks.map { if (it.id == "udn:home") it.copy(watched = false) else it }
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.DEVICES, {}, unwatched, null, Demo.settings, Demo.usage, Demo.status, Actions.None, now = Demo.now)
            }
            shot.save("$tag-watch-prompt")

            // Device dialog with a tool result
            val pc = Demo.home.devices[3]
            ToolUi.key = pc.key
            ToolUi.run = ToolRun.Ports(56, 1f, listOf(135, 139, 445, 3389))
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.DEVICES, {}, Demo.networks, null, Demo.settings, Demo.usage, Demo.status, Actions.None,
                    now = Demo.now, openDevice = pc.key)
            }
            shot.saveDialog("$tag-device")

            val stranger = Demo.home.devices[9]
            ToolUi.key = stranger.key
            ToolUi.run = ToolRun.Trace(listOf(com.polemarxos.wifiwatch.net.Tools.Hop(1, stranger.ip, 3.2)), true)
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.DEVICES, {}, Demo.networks, null, Demo.settings, Demo.usage, Demo.status, Actions.None,
                    now = Demo.now, openDevice = stranger.key)
            }
            shot.saveDialog("$tag-device-unknown")

            UpdateUi.state = UpdateState.Available(Updater.Release("1.1.0", "## What's new\n- Faster scans", "", 0))
            shot.show(lang, dark, 1.3f) {
                AppScreen(Tab.SETTINGS, {}, Demo.networks, null, Demo.settings, Demo.usage, Demo.status, Actions.None, now = Demo.now)
            }
            shot.saveDialog("$tag-update")
            UpdateUi.state = null
        }
    }
}
