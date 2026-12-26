package app.ludus

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font as PrintedFont
import android.graphics.fonts.FontFamily as PrintedFamily
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import java.io.InputStream

/** The themes. Each phone has its own, whatever the others are using. */
enum class Look(val title: String) { CLASSIC("Classic"), LIVELY("Personality"), NEON("Neon"), PUB("Pub"), CASINO("Casino"), DOODLE("Doodle"), PIXEL("Pixel"), FESTIVE("Festive") }

/**
 * A typeface that's already as heavy as it should be. Asking a [Paint] to change the weight instead has Android make a whole new
 * typeface, every time, and every letter has to be drawn again for it.
 */
class Type(val face: Typeface) { fun on(paint: Paint) { paint.typeface = face } }

/** Where the typefaces and pictures come from. A typeface's weight is 0 if it only comes in one. */
class Shelf(val font: (Int, Int) -> Typeface, val open: (String) -> InputStream) {
    constructor(context: Context) : this({ id, weight -> if (weight == 0) context.resources.getFont(id) else heavy(PrintedFont.Builder(context.resources, id), weight) }, context.assets::open)

    companion object {
        fun heavy(font: PrintedFont.Builder, weight: Int): Typeface =
            Typeface.CustomFallbackBuilder(PrintedFamily.Builder(font.setFontVariationSettings("'wght' $weight").build()).build()).setSystemFallback("sans-serif").build()
    }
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
    /** This theme's version of each of the colours that people can choose, in the order of [app.ludus.core.Guise.COLOURS]. */
    val seats: IntArray,
    /** What people are outlined with, and what big letters are. */
    val line: Int, val edge: Int,
    /** How round the cards are, as a part of their width. */
    val corner: Float,
    /** How quickly cards move, and how much they bounce when they get there. */
    val pull: Float, val damp: Float,
    val display: Type, val body: Type,
    val displayFont: FontFamily, val bodyFont: FontFamily,
    /** How big the display lettering has to be, to look the same size as the others. */
    val swell: Float = 1f,
) {
    /** Dark enough that sparks and fire should add light to what's under them. */
    val dark: Boolean get() = look != Look.CLASSIC && look != Look.LIVELY && look != Look.DOODLE
    /** Drawn on something pale, so the phone's own clock has to be dark. */
    val pale: Boolean get() = look == Look.DOODLE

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
            fun type(id: Int, weight: Int = 0) = Type(shelf.font(id, weight))
            return when (look) {
                // The baize, white and Windows blue of a solitaire game on a rainy afternoon.
                Look.CLASSIC -> Style(
                    look, c("#0F7A43"), c("#07442A"), c("#FFFFFF"), c("#101010"), c("#FFFFFF"), c("#101010"), c("#0A5230"), c("#FFFFFF"), c("#FFFFFF"),
                    c("#D40000"), c("#FFE27A"), cs("#101010", "#D40000", "#D40000", "#101010"),
                    cs("#C8102E", "#F2B500", "#1E8A3C", "#1557B0", "#1B1B1B"),
                    cs("#D8232F", "#EE7A21", "#F2B500", "#2FA84F", "#1AA6A6", "#1F6FD0", "#7B3FA0", "#E667A6", "#8A5A2B", "#8E9AA3", "#9CCB3B", "#2B3A67"),
                    c("#FFFFFF"), c("#06331F"),
                    0.07f, 210f, 0.86f, type(R.font.caslon, 700), type(R.font.caslon, 500),
                    family(R.font.caslon, 700, 500), family(R.font.caslon, 700, 500),
                )
                // Toys tipped out on a teal rug.
                Look.LIVELY -> Style(
                    look, c("#14A3A0"), c("#0B6E79"), c("#FFF9EA"), c("#2B1B4D"), c("#FFD23F"), c("#2B1B4D"), c("#FFF9EA"), c("#2B1B4D"), c("#FFFFFF"),
                    c("#F2385A"), c("#FFD23F"), cs("#21A453", "#FF8A1F", "#F2385A", "#4B3BD6"),
                    cs("#F2385A", "#FFC21A", "#2DB85B", "#3D7BFF", "#5A35A8"),
                    cs("#FF6B6B", "#FF9F45", "#FFD23F", "#5FCF5A", "#4FDCC8", "#5AA9FF", "#B57BFF", "#FF8FCB", "#B98457", "#C9CEDA", "#B6EB4A", "#5B62C9"),
                    c("#2B1B4D"), c("#2B1B4D"),
                    0.15f, 260f, 0.42f, type(R.font.fredoka, 700), type(R.font.fredoka, 500),
                    family(R.font.fredoka, 700, 500), family(R.font.fredoka, 700, 500),
                )
                // A cabinet in the corner of an arcade with the lights off.
                Look.NEON -> Style(
                    look, c("#0D0524"), c("#000000"), c("#0B0716"), c("#F4F0FF"), c("#FF2E88"), c("#FFFFFF"), c("#170B33"), c("#EDE6FF"), c("#EDE6FF"),
                    c("#FF3B3B"), c("#B6FF3B"), cs("#B6FF3B", "#FFB02E", "#FF2E88", "#19E3FF"),
                    cs("#FF2E63", "#FFC02E", "#4BFF7A", "#2E9BFF", "#C44BFF"),
                    cs("#FF3B4E", "#FF8A3B", "#FFD02E", "#4BFF7A", "#2EF2D0", "#2E9BFF", "#C44BFF", "#FF4FB8", "#D8955A", "#C8CCE0", "#C6FF3B", "#7A8CFF"),
                    c("#FFFFFF"), c("#000000"),
                    0.1f, 380f, 0.62f, type(R.font.tilt_neon), type(R.font.fredoka, 400),
                    FontFamily(Font(R.font.tilt_neon)), family(R.font.fredoka, 600, 400), 1.06f,
                )
                // The corner table at last orders: dark oak, brass lamp, somebody's initials carved in it.
                Look.PUB -> Style(
                    look, c("#4A2A18"), c("#1C0F09"), c("#EFE0BD"), c("#2A1A10"), c("#E0A23C"), c("#2A1608"), c("#2A1710"), c("#F3E3C0"), c("#F3E3C0"),
                    c("#B3261E"), c("#F0B64A"), cs("#2A1F16", "#9E1F1A", "#9E1F1A", "#2A1F16"),
                    cs("#A32A20", "#D79A2B", "#3F6B3A", "#2E5673", "#2A1A10"),
                    cs("#A3392D", "#C7772E", "#D1A23A", "#5E7F4E", "#3F7F78", "#4F7387", "#86587A", "#C07A86", "#8C6A45", "#9A948A", "#93A047", "#3C4A66"),
                    c("#E0A23C"), c("#1A0D06"),
                    0.06f, 170f, 0.74f, type(R.font.holtwood), type(R.font.alegreya, 700),
                    FontFamily(Font(R.font.holtwood)), family(R.font.alegreya, 800, 600), 0.8f,
                )
                // Velvet, brass and somebody else's money.
                Look.CASINO -> Style(
                    look, c("#5A0F1E"), c("#1A0408"), c("#FCF6E6"), c("#1A1214"), c("#E3B94F"), c("#2A1608"), c("#16090C"), c("#F7E7BE"), c("#F7E7BE"),
                    c("#E03A3A"), c("#F4CF6A"), cs("#17181C", "#B0182B", "#B0182B", "#17181C"),
                    cs("#B0182B", "#D9A02C", "#0F6B45", "#1F4C9C", "#17181C"), cs("#B3202A", "#D06A24", "#D9A93A", "#1F7A4C", "#1D7F83", "#2559A8", "#6B3391", "#C65A8C", "#7A4B25", "#A8A29A", "#8DAA35", "#22305C"),
                    c("#E3B94F"), c("#1A0408"),
                    0.07f, 200f, 0.8f, type(R.font.limelight), type(R.font.josefin, 600),
                    FontFamily(Font(R.font.limelight)), family(R.font.josefin, 700, 500), 0.94f,
                )
                // The back of a maths book, in a lesson that went on too long.
                Look.DOODLE -> Style(
                    look, c("#FBFBF4"), c("#E9ECEF"), c("#FFFFFF"), c("#1F3A93"), c("#FFE14D"), c("#1F2A55"), c("#FFFFFF"), c("#1F2A55"), c("#1F2A55"),
                    c("#D92B34"), c("#D9780F"), cs("#1F2A55", "#D92B34", "#D92B34", "#1F2A55"),
                    cs("#E2383F", "#F0A81E", "#35A352", "#2F6FD6", "#3A3F55"), cs("#E2383F", "#F0812B", "#F2C230", "#3FA657", "#2FA7A0", "#2F6FD6", "#8A4FC4", "#EA6BAA", "#9A6A3C", "#9AA3AD", "#9CCB3B", "#2F3F78"),
                    c("#1F2A55"), c("#FFFFFF"),
                    0.09f, 240f, 0.55f, type(R.font.caveat), type(R.font.patrick),
                    FontFamily(Font(R.font.caveat)), FontFamily(Font(R.font.patrick)), 1.08f,
                )
                // Thirty-two colours and one more go.
                Look.PIXEL -> Style(
                    look, c("#1E1E46"), c("#0C0C22"), c("#F6F6F2"), c("#16162E"), c("#FFD94D"), c("#16162E"), c("#26265A"), c("#F6F6F2"), c("#F6F6F2"),
                    c("#FF4D4D"), c("#7CF06A"), cs("#1F8A3C", "#F07A1A", "#E0244A", "#2A3FC8"),
                    cs("#E8323F", "#F2B21E", "#2FAE4A", "#2F6BEE", "#2A2A52"), cs("#FF4D4D", "#FF9A3C", "#FFE14D", "#4CD964", "#3CE0D0", "#4D8BFF", "#A66BFF", "#FF7AC2", "#B5713C", "#B8BCD0", "#B4F04A", "#5058C8"),
                    c("#0C0C22"), c("#0C0C22"),
                    0.02f, 420f, 0.95f, type(R.font.pixelify, 700), type(R.font.pixelify, 500),
                    family(R.font.pixelify, 700, 500), family(R.font.pixelify, 700, 500),
                )
                // Everything knitted by the same determined aunt.
                Look.FESTIVE -> Style(
                    look, c("#0F4A3A"), c("#06231F"), c("#FBF3E2"), c("#3A1414"), c("#C8182C"), c("#FFFFFF"), c("#0B342C"), c("#FBF3E2"), c("#FBF3E2"),
                    c("#C8182C"), c("#F6CF6B"), cs("#0F5B3A", "#C8182C", "#C8182C", "#0F5B3A"),
                    cs("#C8182C", "#D9971E", "#17804A", "#2B62A8", "#4A2A2A"), cs("#D2202F", "#E8842B", "#F2C14B", "#1F8A4C", "#2A9C95", "#3B78C4", "#7D4AA8", "#E27AA0", "#8B5A32", "#B9C1C9", "#9DBF3F", "#2C3E73"),
                    c("#FFFFFF"), c("#06231F"),
                    0.07f, 190f, 0.6f, type(R.font.berkshire), type(R.font.alegreya, 700),
                    FontFamily(Font(R.font.berkshire)), family(R.font.alegreya, 800, 600), 1.04f,
                )
            }
        }
    }
}

val LocalStyle = staticCompositionLocalOf<Style> { error("no theme") }
