package app.ludus.core

import kotlin.random.Random

class Riot(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    private var deck = ArrayList<Card>()
    private val pile = ArrayList<Card>()
    private var colour = 0
    /** Cards that the player whose turn it is has to take, unless they can pass them on. */
    private var owed = 0
    /** A card that was just drawn and could be played straight away. */
    private var drawn: Card? = null
    private val called = BooleanArray(size)
    private var exposed = -1
    private var exposedAt = 0L

    private val stacking = House.STACK in house

    override fun deal() {
        deck = dealer.shuffle(Decks.riot)
        repeat(7) { for (hand in hands) hand += deck.removeLast() }
        val first = deck.last { it.face.what <= 9 && it.face.colour < Face.WILD_COLOUR }
        deck.remove(first)
        pile += first
        colour = first.face.colour
        turn = random.nextInt(size)
    }

    private fun fits(face: Face): Boolean {
        val top = pile.last().face
        if (owed > 0) return face.what == FOUR || face.what == TWO && top.what == TWO
        return face.colour == Face.WILD_COLOUR || face.colour == colour || face.what == top.what && top.colour != Face.WILD_COLOUR
    }

    private fun options(who: Int) = (drawn?.let(::listOf) ?: hands[who]).filter { fits(it.face) }

    private fun ask(face: Face): Ask? = when {
        face.colour == Face.WILD_COLOUR -> Ask.COLOUR
        face.what == 7 && House.SWAPS in house && size > 2 -> Ask.PLAYER
        else -> null
    }

    override fun does(who: Int, act: Act): Boolean = when (act.what) {
        Do.LAST -> {
            val early = hands[who].size == 2 && who == turn && options(who).isNotEmpty()
            if (called[who] || !early && hands[who].size != 1) false else {
                called[who] = true
                if (exposed == who) exposed = -1
                beat(Fx.LAST, who)
                true
            }
        }
        Do.CATCH -> {
            val whom = exposed
            if (whom < 0 || whom == who || now - exposedAt < 1_200) false else {
                exposed = -1
                beat(Fx.CAUGHT, who, whom, 2)
                give(whom, 2)
                true
            }
        }
        else -> if (busy || who != turn) false else {
            val did = when (act.what) {
                Do.PLAY -> play(who, act)
                Do.DRAW -> draw(who)
                Do.PASS -> if (drawn == null) false else { beat(Fx.PASS, who); drawn = null; turn = next(who); true }
                else -> false
            }
            // Too late to catch them once play has moved on.
            if (did && exposed >= 0 && exposed != who && now - exposedAt > 3_500) exposed = -1
            did
        }
    }

    private fun play(who: Int, act: Act): Boolean {
        val card = options(who).firstOrNull { listOf(it.id) == act.cards } ?: return false
        val face = card.face
        when (ask(face)) {
            Ask.COLOUR -> if (act.choice !in 0..3) return false
            Ask.PLAYER -> if (act.choice !in all || act.choice == who) return false
            else -> {}
        }
        hands[who].remove(card)
        pile += card
        drawn = null
        colour = if (face.colour == Face.WILD_COLOUR) act.choice else face.colour
        beat(Fx.PLAY, who, n = 1)
        if (hands[who].isEmpty()) {
            if (face.what == TWO || face.what == FOUR) after(400) { give(next(who), owed + if (face.what == TWO) 2 else 4) }
            after(500) {
                beat(Fx.OUT, who, n = 1)
                finish(listOf(who) + (all - who).sortedBy { p -> hands[p].sumOf { points(it.face) } })
            }
            return true
        }
        if (hands[who].size == 1 && !called[who]) { exposed = who; exposedAt = now }
        var skip = false
        when (face.what) {
            SKIP -> { skip = true; beat(Fx.SKIP, who, next(who)) }
            TURN -> { step = -step; skip = size == 2; beat(Fx.TURN, who) }
            TWO, FOUR -> {
                if (face.what == FOUR) beat(Fx.WILD, who, n = colour)
                owed += if (face.what == TWO) 2 else 4
                beat(Fx.HIT, who, next(who), owed)
            }
            WILD -> beat(Fx.WILD, who, n = colour)
            7 -> if (House.SWAPS in house) swap(who, if (size == 2) 1 - who else act.choice)
            0 -> if (House.SWAPS in house) after(350) {
                val old = hands.map { it.toList() }
                for (p in all) { val to = (p + step).mod(size); hands[to].clear(); hands[to] += old[p] }
                settle()
                beat(Fx.ROTATE, who)
            }
        }
        after(300) {
            turn = next(who)
            if (skip) turn = next(turn)
        }
        // Without stacking there's no way out of it, so it happens by itself.
        if (owed > 0 && !stacking) after(450) { settleUp(turn) }
        return true
    }

    private fun swap(who: Int, whom: Int) = after(350) {
        val mine = hands[who].toList()
        hands[who].clear(); hands[who] += hands[whom]
        hands[whom].clear(); hands[whom] += mine
        settle()
        beat(Fx.SWAP, who, whom)
    }

    /** After hands have moved, nobody can be caught for a card they were given. */
    private fun settle() {
        exposed = -1
        for (p in all) called[p] = hands[p].size == 1
    }

    private fun draw(who: Int): Boolean {
        if (drawn != null) return false
        if (owed > 0) { settleUp(who); return true }
        var got = give(who, 1)
        if (House.KEEP in house) while (got.isNotEmpty() && !fits(got.last().face)) got = give(who, 1)
        beat(Fx.DRAW, who, n = 1)
        val card = got.lastOrNull()
        if (card != null && fits(card.face)) drawn = card else after(500) { turn = next(who) }
        return true
    }

    private fun settleUp(who: Int) {
        val n = owed
        owed = 0
        beat(Fx.TAKE, who, n = n)
        give(who, n)
        after(400) { turn = next(who) }
    }

    private fun give(who: Int, n: Int): List<Card> {
        val got = ArrayList<Card>()
        repeat(n) {
            if (deck.isEmpty()) {
                if (pile.size < 2) return@repeat
                val top = pile.removeLast()
                deck = dealer.shuffle(pile.map { it.face })
                pile.clear()
                pile += top
                beat(Fx.SHUFFLE)
            }
            got += deck.removeLast()
        }
        hands[who] += got
        if (got.isNotEmpty()) { called[who] = false; if (exposed == who) exposed = -1 }
        return got
    }

    private fun points(face: Face) = when { face.colour == Face.WILD_COLOUR -> 50; face.what > 9 -> 20; else -> face.what }

    override fun show(me: Int): Show {
        val going = me == turn && !busy && !over
        val can = if (going) options(me) else emptyList()
        return Show(
            Game.RIOT, me,
            all.map { p ->
                Place(
                    hands[p].seenBy(p == me || over).sortedBy { it.face.code },
                    mark = when { over && p == ranking[0] -> Mark.OUT; hands[p].size != 1 || over -> Mark.NONE; called[p] -> Mark.LAST; else -> Mark.EXPOSED },
                )
            },
            if (over) -1 else turn, step > 0, deck.size, pile.takeLast(14),
            playable = can.map { it.id }.toSet(),
            asks = can.mapNotNull { c -> ask(c.face)?.let { c.id to it } }.toMap(),
            buttons = buildList {
                if (over || me !in all) return@buildList
                if (!called[me] && (hands[me].size == 1 || hands[me].size == 2 && (can.isNotEmpty() || !hints))) add(Button(Do.LAST, "Last one!", true))
                if (exposed >= 0 && exposed != me && now - exposedAt >= 1_200) add(Button(Do.CATCH, "Catch ${name(exposed)}!", true))
                if (going) add(if (drawn != null) Button(Do.PASS, "Keep it") else if (owed > 0) Button(Do.DRAW, "Take $owed", hints && can.isEmpty()) else Button(Do.DRAW, "Draw", hints && can.isEmpty()))
            },
            colour = colour, owed = owed,
            line = when {
                over -> ""
                turn != me -> "${name(turn)}’s go"
                owed > 0 -> if (can.isEmpty() && (hints || House.STACK !in house)) "Take $owed. Sorry" else "Pass it on, or take $owed"
                drawn != null -> "Play it, or keep it"
                hints && can.isEmpty() -> "Nothing matches. Draw one"
                else -> "Your go. Match ${Face.COLOURS[colour]} or the symbol".let { if (pile.last().face.colour == Face.WILD_COLOUR) "Your go. Match ${Face.COLOURS[colour]}" else it }
            },
            ranking = ranking,
        )
    }

    private var told = -1
    /** The button for catching someone appears by itself a moment after they forget. */
    override fun idle(): Boolean {
        if (exposed < 0) told = -1
        if (exposed < 0 || told == exposed || now - exposedAt < 1_200) return false
        told = exposed
        return true
    }

    override fun awaited(): Set<Int> = setOf(turn)

    override fun think(who: Int): Plan? {
        if (exposed == who && chance(0.8)) return Plan(pause(350, 1_500), Act(Do.LAST))
        if (exposed >= 0 && exposed != who && told == exposed && chance(0.4)) return Plan(pause(500, 1_800), Act(Do.CATCH))
        if (who != turn || busy) return null
        val wait = pause(850, 1_900)
        val can = options(who)
        if (can.isEmpty()) return Plan(wait, Act(if (drawn != null) Do.PASS else Do.DRAW))
        val danger = hands[next(who)].size <= 2
        val card = can.maxBy { c ->
            val same = hands[who].count { it.face.colour == c.face.colour }
            val f = c.face
            same + random.nextDouble() + when {
                f.colour == Face.WILD_COLOUR -> if (danger && f.what == FOUR) 12.0 else -20.0
                f.what > 9 -> if (danger) 10.0 else 1.0
                else -> 2.0
            }
        }
        val choice = when (ask(card.face)) {
            Ask.COLOUR -> (0..3).maxBy { c -> hands[who].count { it.face.colour == c } + random.nextDouble() * 0.5 }
            Ask.PLAYER -> (all - who).minBy { hands[it].size }
            else -> -1
        }
        return Plan(wait, Act(Do.PLAY, listOf(card.id), choice))
    }

    companion object {
        const val SKIP = 10
        const val TURN = 11
        const val TWO = 12
        const val WILD = 13
        const val FOUR = 14
    }
}
