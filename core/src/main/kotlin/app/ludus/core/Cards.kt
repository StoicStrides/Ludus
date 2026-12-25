package app.ludus.core

import kotlin.random.Random

/** The kinds of card there are. */
enum class Pack { BACK, PLAIN, RIOT, FUSE, TEXT }

/** What's printed on a card, as one number so that it's quick to send. */
@JvmInline
value class Face(val code: Int) {
    val pack: Pack get() = when {
        code == 0 -> Pack.BACK
        code < 100 -> Pack.PLAIN
        code < 200 -> Pack.RIOT
        code < 300 -> Pack.FUSE
        else -> Pack.TEXT
    }

    // Ordinary cards. 11 to 14 are jack, queen, king and ace.
    val rank: Int get() = code / 4
    val suit: Suit get() = Suit.entries[code % 4]

    // Riot. The wild cards have a colour of their own.
    val colour: Int get() = (code - 100) / 16
    val what: Int get() = (code - 100) % 16

    val trick: Trick get() = Trick.entries[code - 200]

    /** How it's read out by a screen reader. */
    val spoken: String get() = when (pack) {
        Pack.BACK -> "face-down card"
        Pack.PLAIN -> if (rank == JOKER) "joker" else "${rankName(rank)} of ${suit.name.lowercase()}"
        Pack.RIOT -> when (what) {
            Riot.WILD -> "wild"
            Riot.FOUR -> "wild, take four"
            else -> COLOURS[colour] + " " + when (what) { Riot.SKIP -> "skip"; Riot.TURN -> "turn round"; Riot.TWO -> "take two"; else -> "$what" }
        }
        Pack.FUSE -> trick.title
        Pack.TEXT -> "card"
    }

    companion object {
        val Back = Face(0)
        val Text = Face(300)
        val Prompt = Face(301)
        fun plain(rank: Int, suit: Suit) = Face(rank * 4 + suit.ordinal)
        fun riot(colour: Int, what: Int) = Face(100 + colour * 16 + what)
        fun of(trick: Trick) = Face(200 + trick.ordinal)
        val COLOURS = listOf("red", "yellow", "green", "blue", "wild")
        const val WILD_COLOUR = 4

        /** Comes after the ace, and only turns up in Old Maid. */
        const val JOKER = 15
        val Joker = plain(JOKER, Suit.SPADES)

        fun rankName(rank: Int) = when (rank) { JOKER -> "joker"; 14 -> "ace"; 13 -> "king"; 12 -> "queen"; 11 -> "jack"; else -> "$rank" }
        fun rankShort(rank: Int) = when (rank) { 14 -> "A"; 13 -> "K"; 12 -> "Q"; 11 -> "J"; else -> "$rank" }
        fun plural(rank: Int, n: Int) = when {
            n == 1 -> if (rank == 14 || rank == 8) "an ${rankName(rank)}" else "a ${rankName(rank)}"
            else -> (if (n in 2..4) listOf("two", "three", "four")[n - 2] else "$n") + " " + many(rank)
        }

        /** "7s", or "kings". */
        fun many(rank: Int) = if (rank == 6) "sixes" else if (rank <= 10) "${rank}s" else "${rankName(rank)}s"
    }
}

enum class Suit { CLUBS, DIAMONDS, HEARTS, SPADES }

/** The cards in Short Fuse. */
enum class Trick(val title: String, val says: String, val burn: Int = 0, val copies: Int = 0) {
    BURN1("Singe", "Burns 1 off the fuse", 1, 9),
    BURN2("Spark", "Burns 2 off the fuse", 2, 9),
    BURN3("Flame", "Burns 3 off the fuse", 3, 8),
    BURN4("Blaze", "Burns 4 off the fuse", 4, 5),
    BURN5("Inferno", "Burns 5 off the fuse", 5, 3),
    DOUSE("Douse", "Adds 5 to the fuse", 0, 4),
    SHOVE("Shove", "Give the bomb to anyone", 0, 5),
    BOUNCE("Bounce", "Send it back the way it came", 0, 5),
    PEEK("Peek", "See the fuse, then go again", 0, 4),
    SWAP("Swap", "Swap hands with someone", 0, 3),
    DOUBLE("Double", "The next player plays two", 0, 4),
    CHAOS("Chaos", "Nobody knows. Not even me", 0, 4),
}

/** One card on the table. [id] stays the same as it moves about, so that every phone can follow it. */
data class Card(val id: Int, val face: Face) {
    /** The same card as someone who isn't allowed to look at it sees it. */
    val hidden: Card get() = if (face == Face.Back) this else Card(id, Face.Back)
}

object Decks {
    val plain: List<Face> = (2..14).flatMap { r -> Suit.entries.map { Face.plain(r, it) } }
    val short: List<Face> = plain.filter { it.rank >= 7 }
    val riot: List<Face> = (0..3).flatMap { c -> listOf(0).plus((1..12) + (1..12)).map { Face.riot(c, it) } } +
        List(4) { Face.riot(Face.WILD_COLOUR, Riot.WILD) } + List(4) { Face.riot(Face.WILD_COLOUR, Riot.FOUR) }
    val fuse: List<Face> = Trick.entries.flatMap { t -> List(t.copies) { Face.of(t) } }
}

/** Shuffles, and gives out numbers that say nothing about the cards. */
class Dealer(private val random: Random) {
    private var next = 1
    fun shuffle(faces: List<Face>): ArrayList<Card> = faces.shuffled(random).mapTo(ArrayList()) { Card(next++, it) }

    /** The same places, with the cards mixed up between them, so nobody can follow one that they saw. */
    fun mix(cards: List<Card>): List<Card> = cards.map { it.face }.shuffled(random).mapIndexed { i, f -> Card(cards[i].id, f) }
}
