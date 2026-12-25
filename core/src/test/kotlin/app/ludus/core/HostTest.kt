package app.ludus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Several pretend phones round one table, with connections as slow and unreliable as the test wants. */
private class Room(seed: Int = 1) {
    var now = 10_000L
    val random = Random(seed)
    private val post = ArrayList<Triple<Long, Int, () -> Unit>>()
    private var order = 0
    var mine: View? = null
    val host = Host(42, "host", "Hetty", { now }, random) { mine = it }

    private fun later(ms: Long, what: () -> Unit) { post += Triple(now + ms, order++, what) }

    inner class Phone(val id: String, val name: String, val delay: Long = 30) {
        var view: View? = null
        var refused: Refusal? = null
        private val guest = Guest(id, name, { v -> view = v }, { refused = it })
        private var line: Pair<End, End>? = null

        inner class End(val toHost: Boolean) : Wire {
            var open = true
            lateinit var other: End
            override fun send(message: Message) {
                val bytes = message.bytes()
                later(delay) { if (open) { if (toHost) host.hear(other, Message.read(bytes)) else guest.hear(other, Message.read(bytes)) } }
            }
            override fun close() = later(delay + 1) { cut() }
        }

        private fun cut() {
            val (a, b) = line ?: return
            if (!a.open) return
            a.open = false; b.open = false
            line = null
            host.lost(b); guest.lost(a)
        }

        fun join() {
            val a = End(true); val b = End(false)
            a.other = b; b.other = a
            line = a to b
            guest.open(a)
        }
        fun drop() = cut()
        fun act(act: Act) = guest.act(act)
        fun toss(to: String) = guest.toss(to, 3)
        val here get() = line != null
    }

    fun run(ms: Long, each: () -> Unit = {}) {
        val until = now + ms
        while (now < until) {
            now += 10
            post.filter { it.first <= now }.sortedBy { it.second }.forEach { post.remove(it); it.third() }
            if (now % 40 == 0L) host.tick()
            each()
        }
    }
}

/** Plays something allowed, the way a careless person would. */
private fun careless(view: View, random: Random): Act? {
    val s = view.show ?: return null
    if (s.over || random.nextInt(60) > 0) return null
    val card = s.playable.randomOrNull(random)
    val button = s.buttons.randomOrNull(random)
    if (s.together == Together.SWAP) return Act(Do.READY)
    if (s.game == Game.TASTE && s.buttons.isEmpty() && s.answers.isNotEmpty() && s.me == s.turn) return Act(Do.PICK, choice = random.nextInt(s.answers.size))
    if (button != null && (card == null || random.nextInt(6) == 0)) return Act(button.act, if (button.act == Do.SNAP) s.pile.takeLast(1).map { it.id } else emptyList(), 400)
    if (card == null) return null
    val face = s.mine!!.run { hand + up + down }.first { it.id == card }.face
    val same = s.mine!!.hand.filter { it.id in s.playable && (s.together != Together.SAME || it.face.rank == face.rank) }.map { it.id }
    val cards = if (s.need > 0) (listOf(card) + (same - card)).take(s.need) else listOf(card)
    return Act(s.play, cards, when (s.asks[card]) { Ask.COLOUR -> random.nextInt(4); Ask.PLAYER -> (s.places.indices - s.me).random(random); Ask.RANK -> s.claims.random(random); null -> -1 })
}

class HostTest {
    private val words = Words(List(20) { "Prompt $it _" }, List(150) { "Answer $it" })

    @Test fun `every game can be finished by careless people whose phones keep dropping out`() {
        for (game in Game.entries) for (seed in 1..4) with(Room(seed)) {
            val phones = listOf(Phone("a", "Ann", 20), Phone("b", "Bob", 140), Phone("c", "Cat", 60))
            phones.forEach { it.join() }
            run(400)
            host.addBot()
            host.choose(game, game.house.toSet())
            host.haste = 0.3
            assertEquals(5, mine!!.seats.size)
            assertTrue(host.start(words))
            var minutes = 0
            while (mine!!.show?.over != true) {
                check(minutes++ < 900) { "$game never ends: ${mine!!.show}" }
                run(60_000) {
                    for (p in phones) {
                        if (p.here) p.view?.let { v -> careless(v, random) }?.let(p::act)
                        if (p.here && random.nextInt(4_000) == 0) p.drop() else if (!p.here && random.nextInt(900) == 0) p.join()
                    }
                    if (mine!!.show?.over != true) careless(mine!!, random)?.let(host::act)
                }
            }
            phones.filterNot { it.here }.forEach { it.join() }
            run(2_000)
            for (p in phones) {
                assertEquals("$game ${p.name}", mine!!.show!!.ranking, p.view!!.show!!.ranking)
                assertEquals("their own place came back", 0, p.view!!.seats.count { it.key == p.view!!.you && it.place < 0 })
            }
            assertEquals(1, mine!!.seats.sumOf { it.wins })
            host.lobby()
            assertNull(mine!!.show)
            assertTrue(host.canStart)
        }
    }

    @Test fun `the quickest thumb wins, even on the slowest connection`() = with(Room(3)) {
        val quick = Phone("a", "Quick", 220)
        val slow = Phone("b", "Slow", 10)
        quick.join(); slow.join()
        run(4_000)
        host.choose(Game.SNAP, setOf(House.SANDWICH))
        host.start()
        var wins = 0; var lost = 0
        val seen = HashMap<Room.Phone, Pair<Int, Long>>()
        val pressed = HashSet<Pair<Room.Phone, Int>>()
        run(100_000) {
            for ((p, reaction) in listOf(quick to 300, slow to 380)) {
                val pile = p.view?.show?.takeIf { !it.over }?.pile ?: continue
                val top = pile.lastOrNull() ?: continue
                if (seen[p]?.first != top.id) seen[p] = top.id to now
                val match = pile.dropLast(1).takeLast(2).any { it.face.rank == top.face.rank }
                if (match && now - seen[p]!!.second >= reaction && pressed.add(p to top.id)) p.act(Act(Do.SNAP, listOf(top.id), reaction))
            }
            mine!!.beats.filter { it.fx == Fx.SNAP }.forEach { if (mine!!.seat(it.who)!!.name == "Quick") wins++ else lost++ }
        }
        println("quickest won $wins, lost $lost")
        assertTrue("$wins", wins > 3)
        assertEquals(0, lost)
    }

    @Test fun `people take computers' seats, and strangers are turned away`() = with(Room()) {
        repeat(9) { host.addBot() }
        assertEquals(8, mine!!.seats.size)
        assertEquals(8, mine!!.seats.map { it.name }.toSet().size)
        val a = Phone("a", "hetty"); a.join(); run(200)
        assertEquals(8, mine!!.seats.size)
        assertEquals("hetty 2", a.view!!.seats.first { it.key == "a" }.name)
        repeat(7) { mine!!.seats.lastOrNull { it.bot }?.let { host.remove(it.key) } }
        assertFalse(mine!!.seats.any { it.bot })

        host.addBot(); host.choose(Game.RIOT, emptySet()); assertTrue(host.start())
        assertFalse("not while one is going on", host.start())
        val b = Phone("b", "Late"); b.join(); run(200)
        assertEquals("watching", -1, b.view!!.show!!.me)
        a.toss("host"); run(100)
        host.remove("b"); run(200)
        assertEquals(Refusal.REMOVED, b.refused)
        b.join(); run(200)
        assertNotNull(b.refused)
        host.close(); run(200)
        assertEquals(Refusal.CLOSED, a.refused)
    }

    @Test fun `words are read from a pack`() {
        val lines = sequenceOf("# a note", "", "What’s that smell? ____.", "!A rude one", "Gravy", "Gravy", "_ and __")
        assertEquals(Words(listOf("What’s that smell? _.", "_ and _"), listOf("A rude one", "Gravy")), Words.read(lines))
        assertEquals(listOf("Gravy"), Words.read(lines, false).answers)
        assertEquals(Words(emptyList(), listOf("A rude one")), Words.read(lines, true))
    }
}
