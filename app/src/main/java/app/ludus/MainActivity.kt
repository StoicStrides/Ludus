package app.ludus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect

class MainActivity : ComponentActivity() {
    private val model by viewModels<LudusModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(DARK, DARK)
        fastest()
        // What shows behind everything while the first picture is being drawn.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Style.of(model.choices.look, Shelf(this)).deep))
        setContent {
            Dressed(model.choices.look) {
                // Every table's dark enough for white icons in the status bar, except the one that's drawn on paper.
                val pale = LocalStyle.current.pale
                LaunchedEffect(pale) { val bars = if (pale) PALE else DARK; enableEdgeToEdge(bars, bars) }
                LudusApp(model)
            }
        }
    }

    /** Asks for the most frames a second that the screen can do without changing how sharp it is. Left alone, some phones only give an app 60. */
    private fun fastest() {
        val screen = display ?: return
        val now = screen.mode
        val best = screen.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId; preferredRefreshRate = best.refreshRate }
        if (android.os.Build.VERSION.SDK_INT >= 35) window.setFrameRatePowerSavingsBalanced(false)
    }

    private companion object {
        val DARK = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        val PALE = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
    }

    override fun onStart() { super.onStart(); model.pause(false) }
    override fun onStop() { super.onStop(); model.pause(true) }
}
