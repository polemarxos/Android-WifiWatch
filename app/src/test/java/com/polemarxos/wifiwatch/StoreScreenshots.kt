package com.polemarxos.wifiwatch

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.polemarxos.wifiwatch.data.Prefs
import com.polemarxos.wifiwatch.data.Store
import com.polemarxos.wifiwatch.ui.Actions
import com.polemarxos.wifiwatch.ui.AppScreen
import com.polemarxos.wifiwatch.ui.CheckUi
import com.polemarxos.wifiwatch.ui.SecurityUi
import com.polemarxos.wifiwatch.ui.Tab
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Agora store pictures (max 3): 1 Devices, 2 Map, 3 Security → store/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class StoreScreenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun store() {
        val shot = Shooter(rule)
        shot.outDir = File(System.getProperty("outDir") ?: ".", "store/screenshots").apply { mkdirs() }
        Store.setForTest(Demo.networks)
        Prefs.setForTest(Demo.settings, Demo.usage)
        SecurityUi.router = CheckUi(result = Demo.router)
        SecurityUi.intercept = CheckUi(result = Demo.intercept)
        listOf(Tab.DEVICES, Tab.MAP, Tab.SECURITY).forEachIndexed { i, tab ->
            shot.show("en", false, 1f) {
                AppScreen(tab, {}, Demo.networks, null, Demo.settings, Demo.usage, Demo.status, Actions.None, now = Demo.now)
            }
            shot.save("${i + 1}")
        }
    }
}
