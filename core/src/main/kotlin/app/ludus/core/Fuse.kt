package app.ludus.core

import kotlin.random.Random

/** Short Fuse: a bomb goes round, and only whoever is holding it can feel how close it is to going off. */
class Fuse(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    private var deck = ArrayList<Card>()
    private val pile = ArrayList<Card>()
    private val lives = IntArray(size) { LIVES }
    private val lost = ArrayList<Int>()
    private var fuse = 0
    /** How many cards whoever is holding it still has to play. */
    private var owes = 1
    private var burden = 1
    private val knows = HashSet<Int>()
    private var heldAt = 0L

    override fun deal() {
        deck = dealer.shuffle(Decks.fuse)
        for (hand in hands) refill(hand)
        turn = random.nextInt(size)
        light()
    }

    private fun light() {
        // Shorter with a crowd, so that nobody who's out waits for too long.
        fuse = if (size > 4) random.nextInt(8, 18) else random.nextInt(11, 23)
        knows.clear()
        owes = 1; burden = 1
        heldAt = now + 1_500
    }

    private fun refill(hand: ArrayList<Card>) {
        while (hand.size < HAND) {
            if (deck.isEmpty()) {
                if (pile.size < 2) return
                val top = pile.removeLast()
                deck = dealer.shuffle(pile.map { it.face })
                pile.clear(); pile += top
                beat(Fx.SHUFFLE)
            }
            hand += deck.removeLast()
        }
    }

    private fun alive(who: Int) = lives[who] > 0
    private fun ask(face: Face) = if (face.trick == Trick.SHOVE || face.trick == Trick.SWAP) Ask.PLAYER else null

    override fun does(who: Int, act: Act): Boolean {
        if (busy || who != turn || act.what != Do.PLAY) return false
        val card = hands[who].firstOrNull { listOf(it.id) == act.cards } ?: return false
        val trick = card.face.trick
        if (ask(card.face) != null && (act.choice !in all || act.choice == who || !alive(act.choice))) return false
        hands[who].remove(card)
        pile += card
        heldAt = now
        if (trick != Trick.PEEK) knows.clear()
        var to = next(who, ::alive)
        when (trick) {
            Trick.DOUSE -> { fuse += 5; beat(Fx.DOUSE, who) }
            Trick.SHOVE -> { to = act.choice; beat(Fx.SHOVE, who, to) }
            Trick.BOUNCE -> { step = -step; to = next(who, ::alive); beat(Fx.TURN, who, to) }
            Trick.PEEK -> { knows += who; beat(Fx.PEEK, who); refill(hands[who]); return true }
            Trick.SWAP -> {
                val whom = act.choice
                val mine = hands[who].toList()
                hands[who].clear(); hands[who] += hands[whom]
                hands[whom].clear(); hands[whom] += mine
                beat(Fx.SWAP, who, whom)
            }
            Trick.DOUBLE -> { burden = 2; beat(Fx.DOUBLE, who, to) }
            Trick.CHAOS -> { beat(Fx.CHAOS, who); chaos(who)?.let { to = it } }
            else -> {
                fuse -= trick.burn
                beat(Fx.SINGE, who, n = trick.burn)
                if (fuse <= 0) { after(900) { boom(who) }; return true }
            }
        }
        hands.forEachIndexed { p, hand -> if (alive(p)) refill(hand) }
        owes--
        // Shoving it away gets rid of it, however many cards you still owed.
        if (owes > 0 && trick != Trick.SHOVE && trick != Trick.BOUNCE) return true
        pass(to)
        return true
    }

    private fun pass(to: Int) = after(550) {
        turn = to
        owes = burden
        burden = 1
        heldAt = now
    }

    /** Whatever it does, it does it to everyone. Gives who gets the bomb, if that has changed. */
    private fun chaos(who: Int): Int? {
        when (random.nextInt(4)) {
            0 -> fuse = (fuse + 1) / 2
            1 -> fuse += 6
            2 -> {
                val those = all.filter(::alive)
                val old = those.map { hands[it].toList() }
                those.forEachIndexed { i, p -> val to = hands[those[(i + 1) % those.size]]; to.clear(); to += old[i] }
                beat(Fx.ROTATE, who)
            }
            else -> return all.filter { alive(it) && it != who }.random(random)
        }
        return null
    }

    private fun boom(who: Int) {
        lives[who]--
        beat(Fx.BOOM, who, n = lives[who])
        if (!alive(who)) {
            lost.add(0, who)
            beat(Fx.OUT, who, n = 0)
        }
        fuse = 0
        after(2_300) {
            val left = all.filter(::alive)
            if (left.size == 1) finish(left + lost) else {
                turn = if (alive(who)) who else next(who, ::alive)
                hands.forEachIndexed { p, hand -> if (alive(p)) refill(hand) else hand.clear() }
                light()
                beat(Fx.KEG, turn)
            }
        }
    }

    /** Holding on to it for too long burns it as well. */
    override fun idle(): Boolean {
        if (House.DITHER !in house || now - heldAt < DITHER) return false
        heldAt = now - DITHER + 5_000
        fuse--
        knows.clear()
        beat(Fx.SINGE, turn, turn, 1)
        if (fuse <= 0) after(500) { boom(turn) }
        return true
    }

    private val heat get() = when { fuse <= 2 -> 4; fuse <= 5 -> 3; fuse <= 9 -> 2; fuse <= 14 -> 1; else -> 0 }

    override fun show(me: Int): Show {
        val going = me == turn && !busy && !over
        return Show(
            Game.FUSE, me,
            all.map { p -> Place(hands[p].seenBy(p == me).sortedBy { it.face.code }, score = lives[p], mark = if (!alive(p)) Mark.OUT else if (p == turn && owes > 1) Mark.DOUBLE else Mark.NONE) },
            if (over) -1 else turn, step > 0, deck.size, pile.takeLast(12),
            playable = if (going) hands[me].map { it.id }.toSet() else emptySet(),
            asks = if (going) hands[me].mapNotNull { c -> ask(c.face)?.let { c.id to it } }.toMap() else emptyMap(),
            heat = if (me == turn && !over && fuse > 0) heat else -1, fuse = if (me in knows) fuse else -1, owed = if (me == turn) owes else 0,
            line = when {
                over -> ""
                fuse <= 0 && busy -> ""
                turn != me -> "${name(turn)} has the bomb"
                me in knows -> "There’s $fuse left. Keep a straight face"
                owes > 1 -> "You’ve got the bomb. Play $owes cards"
                else -> "You’ve got the bomb. Get rid of it"
            },
            ranking = ranking,
        )
    }

    override fun awaited(): Set<Int> = setOf(turn)

    override fun think(who: Int): Plan? {
        if (who != turn || busy) return null
        val wait = pause(900, 2_200)
        // It feels the same ticking that a player would, and no more.
        val safe = if (who in knows) fuse - 1 else when (heat) { 0 -> 14; 1 -> 9; 2 -> 5; 3 -> 2; else -> 0 }
        val card = hands[who].maxByOrNull { c ->
            val t = c.face.trick
            random.nextDouble() * 1.5 + when {
                t.burn > safe -> -10.0 - t.burn
                t.burn > 0 -> 4.0 + if (safe < 9) t.burn * 0.8 else 0.0
                t == Trick.SHOVE || t == Trick.BOUNCE -> if (safe <= 5) 8.0 else 1.0
                t == Trick.DOUBLE -> if (safe <= 5) 9.0 else 2.5
                t == Trick.PEEK -> if (safe <= 2 && who !in knows) 8.5 else 0.5
                t == Trick.DOUSE -> if (safe <= 2) 6.0 else 0.0
                t == Trick.CHAOS -> if (safe <= 2) 5.0 else 2.0
                else -> 2.2
            }
        } ?: return null
        val others = all.filter { alive(it) && it != who }
        return Plan(wait, Act(Do.PLAY, listOf(card.id), if (ask(card.face) != null) others.random(random) else -1))
    }

    companion object {
        const val LIVES = 2
        const val HAND = 4
        private const val DITHER = 15_000L
    }
}
