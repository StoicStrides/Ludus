package app.ludus

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import java.io.InputStream

/** The themes. Each phone has its own, whatever the others are using. */
enum class Look(val title: String) { CLASSIC("Classic"), LIVELY("Personality"), NEON("Neon"), PUB("Pub") }

/** A typeface, along with how heavy it should be if it comes in several weights. */
class Type(val face: Typeface, private val weight: Int = 0) {
    fun on(paint: Paint) {
        paint.typeface = face
        paint.fontVariationSettings = if (weight > 0) "'wght' $weight" else null
    }
}

/** Where the typefaces and pictures come from. */
class Shelf(val font: (Int) -> Typeface, val open: (String) -> InputStream) {
    constructor(context: Context) : this(context.resources::getFont, context.assets::open)
}

/** Everything about a theme that isn't a drawing: its colours, its lettering, and how its cards move. */
class Style(
    val look: Look,
    /** The table, and the darker shade that it falls away to. */
    val table: Int, val deep: Int,
    /** What a card is made of, and what's printed on it. */
    val paper: Int, val ink: Int,
    /** Buttons that matter, and what's written on them. */
    val accent: Int, val onAccent: Int,
    /** Panels and quieter buttons. */
    val panel: Int, val onPanel: Int,
    /** Text straight on the table. */
    val chalk: Int,
    val bad: Int, val good: Int,
    /** Clubs, diamonds, hearts and spades. */
    val suits: IntArray,
    /** The four colours in Riot, and the wild one. */
    val riot: IntArray,
    val seats: IntArray,
    /** How round the cards are, as a part of their width. */
    val corner: Float,
    /** How quickly cards move, and how much they bounce when they get there. */
    val pull: Float, val damp: Float,
    val display: Type, val body: Type,
    val displayFont: FontFamily, val bodyFont: FontFamily,
    /** How big the display lettering has to be, to look the same size as the others. */
    val swell: Float = 1f,
) {
    val dark: Boolean get() = look != Look.CLASSIC && look != Look.LIVELY

    companion object {
        private fun c(hex: String) = Color.parseColor(hex)
        private fun cs(vararg hex: String) = IntArray(hex.size) { c(hex[it]) }

        @OptIn(ExperimentalTextApi::class)
        private fun family(id: Int, heavy: Int, light: Int) = FontFamily(
            Font(id, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(light))),
            Font(id, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(heavy))),
        )

        private val made = HashMap<Look, Style>()
        fun of(look: Look, shelf: Shelf): Style = made.getOrPut(look) { make(look, shelf) }

        private fun make(look: Look, shelf: Shelf): Style {
            fun type(id: Int, weight: Int = 0) = Type(shelf.font(id), weight)
            return when (look) {
                // The baize, white and Windows blue of a solitaire game on a rainy afternoon.
                Look.CLASSIC -> Style(
                    look, c("#0F7A43"), c("#07442A"), c("#FFFFFF"), c("#101010"), c("#FFFFFF"), c("#101010"), c("#0A5230"), c("#FFFFFF"), c("#FFFFFF"),
                    c("#D40000"), c("#FFE27A"), cs("#101010", "#D40000", "#D40000", "#101010"),
                    cs("#C8102E", "#F2B500", "#1E8A3C", "#1557B0", "#1B1B1B"),
                    cs("#1557B0", "#C8102E", "#F2B500", "#7B3FA0", "#E8702A", "#1AA6A6", "#8A5A2B", "#5B6770"),
                    0.07f, 210f, 0.86f, type(R.font.caslon, 700), type(R.font.caslon, 500),
                    family(R.font.caslon, 700, 500), family(R.font.caslon, 700, 500),
                )
                // Toys tipped out on a teal rug.
                Look.LIVELY -> Style(
                    look, c("#14A3A0"), c("#0B6E79"), c("#FFF9EA"), c("#2B1B4D"), c("#FFD23F"), c("#2B1B4D"), c("#FFF9EA"), c("#2B1B4D"), c("#FFFFFF"),
                    c("#F2385A"), c("#FFD23F"), cs("#21A453", "#FF8A1F", "#F2385A", "#4B3BD6"),
                    cs("#F2385A", "#FFC21A", "#2DB85B", "#3D7BFF", "#5A35A8"),
                    cs("#FF6B6B", "#FFD23F", "#7ED957", "#5AA9FF", "#C77DFF", "#FF9F45", "#FF8FCB", "#8BE0D4"),
                    0.15f, 260f, 0.42f, type(R.font.fredoka, 700), type(R.font.fredoka, 500),
                    family(R.font.fredoka, 700, 500), family(R.font.fredoka, 700, 500),
                )
                // A cabinet in the corner of an arcade with the lights off.
                Look.NEON -> Style(
                    look, c("#0D0524"), c("#000000"), c("#0B0716"), c("#F4F0FF"), c("#FF2E88"), c("#FFFFFF"), c("#170B33"), c("#EDE6FF"), c("#EDE6FF"),
                    c("#FF3B3B"), c("#B6FF3B"), cs("#B6FF3B", "#FFB02E", "#FF2E88", "#19E3FF"),
                    cs("#FF2E63", "#FFC02E", "#4BFF7A", "#2E9BFF", "#C44BFF"),
                    cs("#19E3FF", "#FF2E88", "#B6FF3B", "#FFB02E", "#C44BFF", "#4BFFC3", "#FF6B3B", "#7A8CFF"),
                    0.1f, 380f, 0.62f, type(R.font.tilt_neon), type(R.font.fredoka, 400),
                    FontFamily(Font(R.font.tilt_neon)), family(R.font.fredoka, 600, 400), 1.06f,
                )
                // The corner table at last orders: dark oak, brass lamp, somebody's initials carved in it.
                Look.PUB -> Style(
                    look, c("#4A2A18"), c("#1C0F09"), c("#EFE0BD"), c("#2A1A10"), c("#E0A23C"), c("#2A1608"), c("#2A1710"), c("#F3E3C0"), c("#F3E3C0"),
                    c("#B3261E"), c("#F0B64A"), cs("#2A1F16", "#9E1F1A", "#9E1F1A", "#2A1F16"),
                    cs("#A32A20", "#D79A2B", "#3F6B3A", "#2E5673", "#2A1A10"),
                    cs("#C7772E", "#5E7F4E", "#A3392D", "#4F7387", "#D1A23A", "#86587A", "#8C6A45", "#6E7B6A"),
                    0.06f, 170f, 0.74f, type(R.font.holtwood), type(R.font.alegreya, 700),
                    FontFamily(Font(R.font.holtwood)), family(R.font.alegreya, 800, 600), 0.8f,
                )
            }
        }
    }
}

val LocalStyle = staticCompositionLocalOf<Style> { error("no theme") }
