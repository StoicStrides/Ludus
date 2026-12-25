package app.ludus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.ludus.core.Face
import app.ludus.core.Pack
import app.ludus.core.Riot
import app.ludus.core.Suit
import app.ludus.core.Trick

/** Cards made of big square dots. Pixel lights them up, and Festive knits them. */
class Grid(private val style: Style) {
    private val knit = style.look == Look.FESTIVE
    private val dots = IntArray(W * H)
    private val paper = style.paper

    private fun dot(x: Int, y: Int, color: Int) { if (x in 0 until W && y in 0 until H) dots[y * W + x] = color }
    private fun box(x0: Int, y0: Int, x1: Int, y1: Int, color: Int) { for (y in y0..y1) for (x in x0..x1) dot(x, y, color) }

    /** Stamps a picture made of letters, [big] dots for each one. */
    private fun stamp(rows: List<String>, x: Int, y: Int, color: Int, big: Int = 1) {
        for ((j, row) in rows.withIndex()) for ((i, ch) in row.withIndex()) if (ch == '#') for (a in 0 until big) for (b in 0 until big) {
            dot(x + i * big + a, y + j * big + b, color)
        }
    }
    private fun middle(rows: List<String>, y: Int, color: Int, big: Int, x: Int = W / 2) = stamp(rows, x - rows[0].length * big / 2, y - rows.size * big / 2, color, big)

    private fun word(text: String): List<String> = List(7) { j -> text.map { LETTERS.getValue(it)[j] }.joinToString(".") }

    fun front(face: Face): Grid {
        when (face.pack) {
            Pack.PLAIN -> plain(face)
            Pack.RIOT -> riot(face)
            Pack.FUSE -> fuse(face)
            else -> back()
        }
        return this
    }

    private fun ground(color: Int, edge: Int) {
        dots.fill(color)
        for (x in 0 until W) { dot(x, 0, edge); dot(x, H - 1, edge) }
        for (y in 0 until H) { dot(0, y, edge); dot(W - 1, y, edge) }
    }

    private fun plain(face: Face) {
        val color = style.suits[face.suit.ordinal]
        ground(paper, if (knit) color else blend(paper, Color.BLACK, 0.2f))
        // Everything big sits low and to the right, so the corner that shows in a hand is never crowded.
        if (face == Face.Joker) {
            stamp(word("J"), 2, 2, style.suits[1])
            middle(JESTER, 27, style.suits[1], 2, 17); for ((i, x) in listOf(8, 16, 24).withIndex()) box(x, 17, x + 1, 18, style.riot[i + 1])
            return
        }
        stamp(word(Face.rankShort(face.rank)), 2, 2, color)
        stamp(SMALL.getValue(face.suit), 2, 11, color)
        if (face.rank in 11..13) {
            val big = if (face.rank == 13) 2 else 1
            middle(CROWN, if (big == 2) 19 else 21, if (knit) color else style.riot[1], big, 18)
            middle(word(Face.rankShort(face.rank)), 33, color, 2, 18)
        } else middle(LARGE.getValue(face.suit), 29, color, 2, 18)
    }

    private fun riot(face: Face) {
        val wild = face.colour == Face.WILD_COLOUR
        val color = style.riot[face.colour]
        ground(color, if (knit) Color.WHITE else blend(color, Color.BLACK, 0.35f))
        val label = when (face.what) { Riot.TWO -> "+2"; Riot.FOUR -> "+4"; in 0..9 -> "${face.what}"; else -> null }
        val icon = when (face.what) { Riot.SKIP -> STOP; Riot.TURN -> FLIP; else -> null }
        if (wild) { val s = if (label == null) 9 else 5; val x0 = W / 2 + (if (label == null) 0 else 6); val y0 = if (label == null) H / 2 else 9; for (k in 0..3) box(x0 - (if (k % 2 == 0) s else 0), y0 - (if (k < 2) s else 0), x0 + (if (k % 2 == 0) -1 else s - 1), y0 + (if (k < 2) -1 else s - 1), style.riot[k]) }
        if (label != null) { middle(word(label), if (wild) 29 else 28, Color.WHITE, if (label.length > 1) 2 else 3, if (label.length > 1) 16 else 18); stamp(word(label), 2, 2, Color.WHITE) }
        else if (icon != null) { middle(icon, 29, Color.WHITE, 2, 18); stamp(icon, 2, 2, Color.WHITE) }
        if (!wild) stamp(SIGNS[face.colour], 2, if (icon != null) 13 else 11, Color.WHITE)
    }

    private fun fuse(face: Face) {
        val t = face.trick
        val hot = blend(Color.parseColor("#FFA42E"), Color.parseColor("#D8201B"), (t.burn - 1).coerceAtLeast(0) / 4f)
        val color = if (t.burn > 0) hot else style.riot[3]
        ground(if (knit) paper else Color.parseColor("#20203C"), color)
        val icon = when (t) { Trick.DOUSE -> DROP; Trick.SHOVE -> SHOVE; Trick.BOUNCE -> BOUNCE; Trick.PEEK -> EYE; Trick.SWAP -> SWAP; Trick.DOUBLE -> word("x2"); Trick.CHAOS -> word("?"); else -> FLAME }
        middle(icon, 19, color, if (t == Trick.CHAOS) 3 else 2)
        if (t.burn > 0) { stamp(word("${t.burn}"), 2, 2, color); middle(DROP.takeLast(5), 23, blend(color, Color.WHITE, 0.6f), 1) } else if (t == Trick.DOUSE) stamp(word("+5"), 2, 2, color) else if (t != Trick.CHAOS && t != Trick.DOUBLE) stamp(icon, 2, 2, color)
    }

    fun back(): Grid {
        if (knit) {
            val red = Color.parseColor("#B3152A"); val white = Color.parseColor("#FBF6EA"); val green = Color.parseColor("#0F5B3A")
            ground(red, white)
            for (y in intArrayOf(4, 38)) for (x in 1 until W - 1) { dot(x, y - 1 + (x % 4).let { if (it > 2) 4 - it else it }, white) }
            for (y in intArrayOf(9, 33)) for (x in 1 until W - 1) dot(x, y, if (x % 2 == 0) green else white)
            middle(FLAKE, H / 2, white, 2)
            for ((x, y) in listOf(4 to 14, 25 to 14, 4 to 28, 25 to 28)) { dot(x, y, white); dot(x - 1, y, white); dot(x + 1, y, white); dot(x, y - 1, white); dot(x, y + 1, white) }
        } else {
            val a = Color.parseColor("#3B4CCA"); val b = Color.parseColor("#5D6EF0"); val white = Color.parseColor("#F4F4F4")
            ground(a, white)
            for (y in 2 until H - 2) for (x in 2 until W - 2) dot(x, y, if ((x / 3 + y / 3) % 2 == 0) a else b)
            for (dx in -1..1) for (dy in -1..1) if (dx != 0 || dy != 0) stamp(LARGE.getValue(Suit.HEARTS), 6 + dx, 14 + dy, Color.parseColor("#12122A"), 2)
            stamp(LARGE.getValue(Suit.HEARTS), 6, 14, Color.parseColor("#FF4D6D"), 2); box(9, 17, 10, 18, white)
        }
        return this
    }

    /** Fills a card that's [w] pixels wide, leaving its corners off. */
    fun draw(c: Canvas, w: Float) {
        val s = w / W
        val p = Paint(if (knit) Paint.ANTI_ALIAS_FLAG else 0)
        val tall = w * CardArt.TALL / H
        if (knit) {
            // The gaps between stitches show something darker behind.
            p.color = blend(paper, Color.parseColor("#3A1A10"), 0.55f)
            c.drawRoundRect(0f, 0f, w, w * CardArt.TALL, s * 2, s * 2, p)
        }
        for (y in 0 until H) for (x in 0 until W) {
            val corner = (x == 0 || x == W - 1) && (y == 0 || y == H - 1)
            if (corner) continue
            val color = dots[y * W + x]
            val left = x * s; val top = y * tall
            if (!knit) { p.color = color; c.drawRect(left, top, left + s + 0.6f, top + tall + 0.6f, p); continue }
            // One stitch: two fat strands leaning together, one of them in the light.
            for (side in 0..1) {
                p.color = if (side == 0) blend(color, Color.WHITE, 0.1f) else blend(color, Color.BLACK, 0.1f)
                c.save(); c.translate(left + s * (if (side == 0) 0.27f else 0.73f), top + tall * 0.55f); c.rotate(if (side == 0) -27f else 27f)
                c.drawOval(-s * 0.27f, -tall * 0.66f, s * 0.27f, tall * 0.66f, p); c.restore()
            }
        }
    }

    companion object {
        const val W = 30
        const val H = 43
        private fun p(s: String) = s.split(' ')
        private val LETTERS: Map<Char, List<String>> = mapOf(
            '0' to p(".###. #...# #...# #...# #...# #...# .###."), '1' to p(".#. ##. .#. .#. .#. .#. ###"), '2' to p(".###. #...# ....# ..##. .#... #.... #####"),
            '3' to p("####. ....# ....# .###. ....# ....# ####."), '4' to p("...#. ..##. .#.#. #..#. ##### ...#. ...#."), '5' to p("##### #.... ####. ....# ....# #...# .###."),
            '6' to p(".###. #.... #.... ####. #...# #...# .###."), '7' to p("##### ....# ...#. ..#.. ..#.. .#... .#..."), '8' to p(".###. #...# #...# .###. #...# #...# .###."),
            '9' to p(".###. #...# #...# .#### ....# ....# .###."), 'A' to p(".###. #...# #...# ##### #...# #...# #...#"), 'K' to p("#...# #..#. #.#.. ##... #.#.. #..#. #...#"),
            'Q' to p(".###. #...# #...# #...# #.#.# #..#. .##.#"), 'J' to p("..### ....# ....# ....# #...# #...# .###."), '+' to p("..... ..#.. ..#.. ##### ..#.. ..#.. ....."),
            'x' to p("..... #...# .#.#. ..#.. .#.#. #...# ....."), '?' to p(".###. #...# ....# ...#. ..#.. ..... ..#.."),
        )
        private val LARGE = mapOf(
            Suit.HEARTS to p(".##...##. ####.#### ######### ######### .#######. ..#####.. ...###... ....#...."), Suit.DIAMONDS to p("....#.... ...###... ..#####.. .#######. ######### .#######. ..#####.. ...###... ....#...."),
            Suit.CLUBS to p("...###... ..#####.. ...###... .##.#.##. ######### ######### .##.#.##. ....#.... ...###..."), Suit.SPADES to p("....#.... ...###... ..#####.. .#######. ######### ######### .##.#.##. ....#.... ...###..."),
        )
        private val SMALL = mapOf(
            Suit.HEARTS to p(".##.##. ####### ####### ####### .#####. ..###.. ...#..."), Suit.DIAMONDS to p("...#... ..###.. .#####. ####### .#####. ..###.. ...#..."),
            Suit.CLUBS to p("..###.. ..###.. ####### ####### ##.#.## ...#... ..###.."), Suit.SPADES to p("...#... ..###.. .#####. ####### ##.#.## ...#... ..###.."),
        )
        private val SIGNS = listOf(p("...#... ..###.. ..###.. .#####. .#####. ####### #######"), p("..###.. .#####. ####### ####### ####### .#####. ..###.."), p("...#... ..###.. .#####. ####### .#####. ..###.. ...#..."), p("####### ####### ####### ####### ####### ####### #######"))
        private val CROWN = p("#...#...# ##.###.## ######### ######### #########")
        private val STOP = p("..#####.. .#.....#. #.....#.# #....#..# #...#...# #..#....# #.#.....# .#.....#. ..#####..")
        private val FLIP = p("..#...... .###..#.. #####.#.. ..#...#.. ..#...#.. ..#...#.. ..#.##### ..#..###. ......#..")
        private val FLAME = p("....#.... ...##.... ...###.#. ..####.## .######## ######### ######### .#######. ..#####..")
        private val DROP = p("....#.... ....#.... ...###... ..#####.. .#######. .#######. .#######. ..#####.. ...###...")
        private val SHOVE = p("...#....# ...##...# ...###..# #######.# ...###..# ...##...# ...#....#")
        private val BOUNCE = p("...#..... ..##..... .#######. ..##...## ...#....# .......## ..######.")
        private val EYE = p("..#####.. .#.....#. #..###..# #..###..# #..###..# .#.....#. ..#####..")
        private val SWAP = p("......#.. ......##. ######### ......##. ..#...#.. .##...... ######### .##...... ..#......")
        private val JESTER = p("#...#...# ##..#..## .#######. .#######. .#.###.#. .#######. .#.....#. ..#####..")
        private val FLAKE = p("#...#...# .#..#..#. ..#.#.#.. ...###... ######### ...###... ..#.#.#.. .#..#..#. #...#...#")
    }
}
