package com.example.vault

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.example.vault.android.design.toColor
import com.example.vault.shared.design.generated.AvColours

/**
 * The only Activity.
 *
 * A single-Activity app with a Compose back stack ([AppNavigator]). There is nothing for a second
 * Activity to be here: the vault is six screens deep and every transition between them is an
 * authored spring, which an Activity transition cannot be.
 *
 * ## Edge to edge, and why the bars are transparent
 *
 * `DESIGN.md` §5.1 — dark is the primary mode because this app's most important hour is 2–4am. A
 * system bar painted in the platform's own colour at that hour is a bright band across the top
 * of a dim warm room. So both bars are transparent, content draws underneath, and each screen
 * consumes its own insets.
 *
 * The scrims below are the two authored grounds, straight from the generated tokens — the same
 * two values `res/values/colors.xml` transcribes for `windowBackground`, and the only other
 * place in the app where a palette is named outside a composition. [SystemBarStyle.auto] picks
 * between them from the same `uiMode` the theme resolves from, so bar icons stay legible in both
 * palettes without this file branching on a colour itself.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val lightScrim = AvColours.light.ground.toColor().toArgb()
        val darkScrim = AvColours.dark.ground.toColor().toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(lightScrim, darkScrim),
            navigationBarStyle = SystemBarStyle.auto(lightScrim, darkScrim),
        )
        super.onCreate(savedInstanceState)

        setContent {
            // The screens arrive through AppScreens; `appScreens()` is the single wiring point.
            AppRoot(screens = appScreens())
        }
    }
}
