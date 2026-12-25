package app.ludus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val model by viewModels<LudusModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // White icons in the status bar, because every table is dark enough for them.
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        // What shows behind everything while the first picture is being drawn.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Style.of(model.choices.look, Shelf(this)).deep))
        setContent { Dressed(model.choices.look) { LudusApp(model) } }
    }

    override fun onStart() { super.onStart(); model.pause(false) }
    override fun onStop() { super.onStop(); model.pause(true) }
}
