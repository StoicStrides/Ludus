package app.ludus.core

/** The games. [least] and [most] are how many can play, computers included. */
enum class Game(val title: String, val line: String, val least: Int, val most: Int, val house: List<House>, val how: List<String>) {
    SHITHEAD("Shithead", "Get rid of everything. Don’t be last.", 2, 8, listOf(House.SEVENS, House.GHOSTS, House.JACKS), listOf(
        "Everyone gets three cards face down, three face up on top, and three in their hand. Before you start, swap your best cards into the face-up row.",
        "Play a card that’s the same or higher than the one on the pile. You can play several of the same rank together. Pick back up to three while there’s a deck.",
        "Can’t go? Pick up the whole pile.",
        "2 goes on anything and starts again. 10 burns the pile, and so do four of a kind in a row. Burn it and you go again.",
        "When your hand and the deck are gone, play your face-up cards, then the face-down ones without looking.",
        "The last one holding cards is the shithead.",
    )),
    RIOT("Riot", "Match it, wreck them, shout first.", 2, 8, listOf(House.STACK, House.SWAPS, House.KEEP), listOf(
        "Match the pile by colour or by symbol. If you can’t, draw a card.",
        "Skip misses the next player out. Turn round changes direction. Take two does what it says.",
        "Wild lets you choose the colour. Wild four also makes the next player take four.",
        "Down to one card? Hit Last one! before somebody catches you, or you take two.",
        "First to empty their hand wins.",
    )),
    CHEAT("Cheat", "Lie to people you love.", 3, 8, listOf(House.EITHER), listOf(
        "All the cards are dealt out. On your turn, put one to four cards face down and say what they are.",
        "The rank goes up by one each turn: aces, twos, threes. You have to claim it, whether or not you’ve got any.",
        "Think someone’s lying? Call Cheat! If they were, they take the pile. If they weren’t, you do.",
        "First to get rid of everything, without being caught on the last go, wins.",
    )),
    SNAP("Snap", "Fastest thumb takes the lot.", 2, 8, listOf(House.SANDWICH), listOf(
        "Cards turn over by themselves, faster and faster.",
        "When the top two match, hit Snap! The fastest takes the pile. Each phone times its own player, so a slow connection doesn’t cost you.",
        "Snap at nothing and you lose two cards to the pile.",
        "After two minutes, or when someone has the lot, the most cards wins.",
    )),
    PRESIDENT("President", "Win once, then stay on top.", 3, 8, listOf(House.EIGHTS, House.REVOLT), listOf(
        "Whoever leads can play one card or several of the same rank. Everyone else has to play the same number, but higher, or pass.",
        "3 is the lowest and 2 is the highest. When everybody has passed, the last to play leads again.",
        "First out is President and last is Scum. In the next round Scum hands over their best cards and gets the President’s rubbish back.",
        "The most points after three rounds wins.",
    )),
    FUSE("Short Fuse", "Only you can feel how close it is.", 2, 8, listOf(House.DITHER), listOf(
        "There’s a bomb with a secret fuse. Whoever holds it feels it ticking through their phone: the faster it ticks, the less fuse is left. Nobody else can tell, so watch their face.",
        "On your turn, play a card and pass the bomb on. Numbers burn that much off the fuse. If it runs out on you, boom.",
        "Everything else is sabotage: shove the bomb at someone, bounce it back, swap hands, make the next player play two.",
        "Everyone has two lives. The last one standing wins.",
    )),
    TASTE("Poor Taste", "Worst answer wins.", 3, 8, listOf(House.RUDE), listOf(
        "One person is the judge, and it moves round each turn. They get a card with a gap in it.",
        "Everyone else secretly picks the funniest or most awful answer from their hand.",
        "The judge taps the answers to turn them over, in any order, then picks a favourite. Nobody knows whose is whose until then.",
        "First to five points wins. Write cards of your own in Settings, and they’re mixed in whoever’s hosting.",
    )),
    FISH("Go Fish", "Got any sevens?", 2, 8, listOf(House.WISH), listOf(
        "Pick a card from your hand, then tap whoever you want to ask for more of the same rank.",
        "If they’ve got any, they have to hand them all over, and you go again.",
        "If they haven’t, it’s Go fish! You draw a card, and it’s the next player’s turn.",
        "Four of a kind makes a set, which goes down in front of you. The most sets wins, so remember who asked for what.",
    )),
    MAID("Old Maid", "Don’t get stuck with the joker.", 2, 8, listOf(House.PEEKING), listOf(
        "All the cards are dealt out, and every pair goes straight down. The joker has no pair.",
        "On your turn, take a card from the next player’s hand without seeing it. Run your finger along to choose. If it makes a pair, that goes down too.",
        "Whoever you’re taking from sees which card you’re hovering over, and feels it. Watch their face, and keep yours straight.",
        "Get rid of all your cards and you’re safe. Whoever’s left with the joker loses.",
    )),
    SPOONS("Spoons", "Get four, grab a spoon, cause a fight.", 3, 8, listOf(House.HURRY), listOf(
        "Everyone has four cards, and there’s one spoon too few.",
        "Everybody picks a card to get rid of, and they’re all passed to the left at the same time.",
        "Got four of a kind? Grab a spoon! As soon as anybody does, everyone else has to grab one too, and the slowest loses a life.",
        "Grab when nobody has four and you lose a life yourself. The more people playing, the fewer lives you get. The last one standing wins.",
    )),
    SEVENS("Sevens", "Build it up, or block everyone else.", 3, 8, emptyList(), listOf(
        "All the cards are dealt out. Whoever has the 7 of diamonds starts with it.",
        "On your turn, play a 7, or a card that’s next to one already down in the same suit: sixes go under sevens, eights go on top.",
        "If you can’t go, you pass. If you can, you have to, so choose what you give away.",
        "Aces are low. First to get rid of everything wins.",
    )),
}

/** House rules that can be switched on or off before a game. */
enum class House(val title: String, val says: String, val usual: Boolean) {
    SEVENS("Low sevens", "After a 7, play a 7 or lower", true),
    GHOSTS("See-through eights", "8 goes on anything and counts as the card below it", true),
    JACKS("Jacks turn it round", "A jack changes the direction", false),
    STACK("Stacking", "Answer a take two with another, and pass it all on", true),
    SWAPS("Sevens and zeros", "7 swaps hands with someone. 0 moves every hand round", false),
    KEEP("Keep drawing", "Draw until you can play", false),
    EITHER("Up or down", "Claim the same rank, or one either side", false),
    SANDWICH("Sandwiches", "Two matching cards with one between them count too", true),
    EIGHTS("Eights clear", "An 8 clears the pile, and you go again", true),
    REVOLT("Revolution", "Four of a kind turns the ranks upside down", true),
    DITHER("No dithering", "Hold the bomb too long and it burns by itself", true),
    RUDE("Rude cards", "Turn this off for the clean ones, when Gran’s playing", true),
    WISH("Fish your wish", "Draw the rank you asked for, and you go again", true),
    PEEKING("Nervous hands", "You can see which of your cards they’re hovering over", true),
    HURRY("Keep it moving", "Take longer than ten seconds and a card is passed for you", true),
}

/** Something a player does. What [cards] and [choice] mean depends on [what]. */
data class Act(val what: Do, val cards: List<Int> = emptyList(), val choice: Int = -1)

/** How many milliseconds somebody has left, and how many they started with. */
data class Clock(val left: Int, val of: Int)

enum class Do { PLAY, SWAP, READY, TAKE, DRAW, PASS, CALL, LAST, CATCH, SNAP, GIVE, PICK, POINT, GRAB }

/** What else has to be chosen to play a card. */
enum class Ask { COLOUR, PLAYER, RANK }

/** Which cards can be played together. SWAP is for changing a card in your hand for one in front of you. */
enum class Together { ONE, SAME, ANY, SWAP }

/** Something that just happened, for the phones to make a fuss about. */
data class Beat(val fx: Fx, val who: Int = -1, val whom: Int = -1, val n: Int = 0)

enum class Fx {
    DEAL, PLAY, DRAW, TAKE, FLOP, RESET, LOW, GHOST, BURN, SKIP, TURN, WILD, HIT, SWAP, ROTATE, LAST, CAUGHT,
    CLAIM, CALL, LIAR, HONEST, PASS, CLEAR, REVOLT, ROUND, TRIBUTE, FLIP, SNAP, OOPS, SHUFFLE,
    SINGE, DOUSE, SHOVE, PEEK, DOUBLE, CHAOS, BOOM, KEG, REVEAL, PICKED, READY, OUT, WIN, THROW,
    ASK, HAND, FISH, WISH, BOOK, PAIR, DREW, MOVE, SPOON, GRABBED, SLOWEST, LATE,
}

/** What's written by a player's name. */
enum class Mark { NONE, READY, PASSED, OUT, LAST, EXPOSED, PRESIDENT, SCUM, DOUBLE, JUDGE, THINKING, GRABBED }

/** One player's part of the table. */
data class Place(
    val hand: List<Card> = emptyList(),
    val up: List<Card> = emptyList(),
    val down: List<Card> = emptyList(),
    /** Cards in a pile that nobody has looked at. */
    val stack: Int = 0,
    val score: Int = 0,
    val mark: Mark = Mark.NONE,
    /** If there's a limit, and the game is waiting for them. */
    val clock: Clock? = null,
)

/** One person's answer in Poor Taste. [who] is only known once a favourite has been picked. */
data class Answer(val cards: List<Card>, val who: Int = -1, val won: Boolean = false)

data class Button(val act: Do, val label: String, val hot: Boolean = false)

/** The table as one player is allowed to see it. */
data class Show(
    val game: Game,
    /** Which place is yours, or -1 if you're watching. */
    val me: Int,
    val places: List<Place>,
    val turn: Int = -1,
    val clockwise: Boolean = true,
    val deck: Int = 0,
    val pile: List<Card> = emptyList(),
    /** How many cards have been burned or cleared away. */
    val gone: Int = 0,
    /** Your cards that can be played now. */
    val playable: Set<Int> = emptySet(),
    val asks: Map<Int, Ask> = emptyMap(),
    /** Exactly how many cards have to be played together, or 0 if that's up to you. */
    val need: Int = 0,
    val together: Together = Together.ONE,
    val buttons: List<Button> = emptyList(),
    /** What a selection of cards does when it's played. */
    val play: Do = Do.PLAY,
    /** The colour to match in Riot, and -1 otherwise. */
    val colour: Int = -1,
    /** What was last claimed in Cheat, or has to be next. */
    val claim: Int = 0,
    val claims: List<Int> = emptyList(),
    /** Cards waiting for whoever can't pass them on. */
    val owed: Int = 0,
    /** How close the bomb is, from 0 to 4, if you're the one holding it. */
    val heat: Int = -1,
    /** Exactly how much fuse is left, if you've peeked. */
    val fuse: Int = -1,
    /** In Old Maid, whose hand is being picked from, and the card that a finger is hovering over. */
    val target: Int = -1,
    val pointing: Int = 0,
    /** How many spoons are left, or -1 if there never were any. */
    val spoons: Int = -1,
    /** The ranks are upside down. */
    val revolt: Boolean = false,
    /** What the text cards say. */
    val texts: Map<Int, String> = emptyMap(),
    val line: String = "",
    /** The answers in Poor Taste, in no particular order. */
    val answers: List<Answer> = emptyList(),
    /** They're all in, and being turned over. */
    val judging: Boolean = false,
    /** How long is left, if there's a limit. */
    val endsIn: Long = -1,
    /** Changes with everything that opens a new chance to snap. */
    val round: Int = 0,
    /** Best first, once it's over. */
    val ranking: List<Int> = emptyList(),
) {
    val mine: Place? get() = places.getOrNull(me)
    val over: Boolean get() = ranking.isNotEmpty()
}
