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
    val heard = ArrayList<Triple<String, Int, Int>>()
    val host = Host(42, "host", "Hetty", { now }, random, Guise(1, 2), { who, what, n -> heard += Triple(who, what, n) }) { mine = it }

    private fun later(ms: Long, what: () -> Unit) { post += Triple(now + ms, order++, what) }

    inner class Phone(val id: String, val name: String, val delay: Long = 30, cards: List<String> = emptyList()) {
        var view: View? = null
        var refused: Refusal? = null
        val cheers = ArrayList<Triple<String, Int, Int>>()
        private val guest = Guest(id, name, Guise(3, 4), cards, { who, what, n -> cheers += Triple(who, what, n) }, onView = { v -> view = v }, onRefused = { refused = it })
        fun cheer(what: Int, n: Int) = guest.cheer(what, n)
        fun dress(guise: Guise) = guest.dress(guise)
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
    if (s.game == Game.TASTE && s.judging && s.me == s.turn) return Act(if (s.answers.any { a -> a.cards.any { it.face == Face.Back } }) Do.READY else Do.PICK, choice = random.nextInt(s.answers.size))
    if (button != null && (card == null || random.nextInt(6) == 0)) return Act(button.act, if (button.act == Do.SNAP) s.pile.takeLast(1).map { it.id } else emptyList(), 400)
    if (card == null) return null
    if (s.game == Game.MAID) return Act(if (random.nextInt(3) == 0) Do.POINT else Do.PLAY, listOf(card))
    val face = s.mine!!.run { hand + up + down }.first { it.id == card }.face
    val same = s.mine!!.hand.filter { it.id in s.playable && (s.together != Together.SAME || it.face.rank == face.rank) }.map { it.id }
    val cards = if (s.need > 0) (listOf(card) + (same - card)).take(s.need) else listOf(card)
    return Act(s.play, cards, when (s.asks[card]) { Ask.COLOUR -> random.nextInt(4); Ask.PLAYER -> (s.places.indices - s.me).filter { s.game != Game.FISH || s.places[it].hand.isNotEmpty() }.random(random); Ask.RANK -> s.claims.random(random); null -> -1 })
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

    @Test fun `everyone sees your character, and hears you shout, but only so much`() = with(Room()) {
        val a = Phone("a", "Ann"); val b = Phone("b", "Bob")
        a.join(); b.join(); run(300)
        assertEquals(Guise(3, 4), b.view!!.seats.first { it.key == "a" }.guise)
        a.dress(Guise(5, 6)); run(200)
        assertEquals(Guise(5, 6), b.view!!.seats.first { it.key == "a" }.guise)
        a.dress(Guise(99, 0)); run(200)
        assertEquals("nonsense is ignored", Guise(5, 6), mine!!.seats.first { it.key == "a" }.guise)
        a.cheer(2, 3); host.cheer(1, 1); run(200)
        assertEquals(listOf(Triple("a", 2, 3)), heard)
        assertEquals(listOf(Triple("a", 2, 3), Triple("host", 1, 1)).toSet(), b.cheers.toSet())
        assertEquals("you don't hear yourself back", listOf(Triple("host", 1, 1)), a.cheers)
        heard.clear()
        run(10_000) { a.cheer(4, 9) }
        assertTrue("${heard.sumOf { it.third }}", heard.sumOf { it.third } in 100..180)
    }

    @Test fun `everyone's own cards are mixed in, whoever is hosting`() = with(Room(5)) {
        val mine = listOf("Dad's chilli", "Uncle Keith", "Nobody mentions _ any more.")
        val a = Phone("a", "Ann", cards = mine); val b = Phone("b", "Bob", cards = listOf("The caravan"))
        a.join(); b.join(); run(500)
        host.choose(Game.TASTE, setOf(House.RUDE))
        assertTrue(host.start(Words(List(150) { "P$it _" }, List(470) { "A$it" }) + Words(answers = listOf("Host's joke")).written()))
        val seen = HashSet<String>()
        while (this.mine?.show?.over != true) run(1_000) {
            for (p in listOf(a, b)) p.view?.let { v -> seen += v.show?.texts?.values.orEmpty(); careless(v, random) }?.let(p::act)
            this.mine?.let { v -> seen += v.show?.texts?.values.orEmpty(); careless(v, random) }?.let(host::act)
        }
        assertEquals((mine + "The caravan" + "Host's joke").toSet(), seen.filterNot { Regex("[AP][0-9]+( _)?").matches(it) }.toSet())
    }

    @Test fun `poor taste doesn't repeat itself`() {
        val words = Words(List(40) { "P$it _" }, List(200) { "A$it" }, stale = ((0 until 20).map { "P$it _" } + (0 until 100).map { "A$it" }).map(Words::mark).toSet())
        val game = Taste(List(4) { "$it" }, setOf(House.RUDE), Random(2), words)
        var now = 0L
        game.begin(now)
        val prompts = ArrayList<Int>()
        while (!game.over) {
            now += 50
            game.tick(now)
            for (p in 0 until 4) game.plan(p)?.let { game.act(p, it.act, now) }
            val s = game.show(0)
            if (s.pile[0].id !in prompts) prompts += s.pile[0].id
        }
        // Everything that came up was fresh, and nothing came up twice.
        assertEquals(prompts.size, words.prompts.count { Words.mark(it) in game.used })
        assertTrue(game.used.none { it in words.stale })
    }

    @Test fun `an update gets across in order, and carries on after a break`() {
        val app = Random(1).nextBytes(200_123)
        val got = java.io.ByteArrayOutputStream()
        val fetch = Update.Fetch(9, app.size) { got.write(it) }
        val asked = ArrayDeque<Message.Want>()
        val copy = Copy(9, app.size) { from, n -> app.copyOfRange(from, from + n) }
        fetch.begin { asked += it }
        assertEquals(Update.AHEAD, asked.size)
        var n = 0
        while (!fetch.done) {
            if (n++ == 5) { asked.clear(); fetch.begin { asked += it } }
            val sent = Message.read(copy.answer(Message.read(asked.removeFirst().bytes()) as Message.Want)!!.bytes()) as Message.Piece
            assertTrue(fetch.take(sent) { asked += it })
        }
        assertTrue(app.contentEquals(got.toByteArray()))
        assertNull("nothing outside the file", copy.answer(Message.Want(app.size, 10)))
        assertNull(copy.answer(Message.Want(0, 5_000_000)))
    }

    @Test fun `a phone with another version is told, and can still get the update`() {
        val sent = ArrayList<Message>()
        var closed = false
        val wire = object : Wire { override fun send(message: Message) { sent += message }; override fun close() { closed = true } }
        val host = Host(1, "h", "H", { 0L }, copy = Copy(20, 50_000) { _, n -> ByteArray(n) }) {}
        host.hear(wire, Message.Hello(VERSION + 1, "", "", build = 12))
        assertEquals(listOf(Message.No(Refusal.DIFFERENT_VERSION), Message.Other(20, 50_000)), sent)
        assertFalse(closed)
        host.hear(wire, Message.Want(0, 1_000))
        assertEquals(1_000, (sent.last() as Message.Piece).bytes.size)
        host.hear(wire, Message.Hello(1, "", ""))
        assertTrue("the first version can't, so there's no point in waiting", closed)
    }

    @Test fun `words are read from a pack`() {
        val lines = sequenceOf("# a note", "", "What’s that smell? ____.", "!A rude one", "Gravy", "Gravy", "_ and __")
        assertEquals(Words(listOf("What’s that smell? _.", "_ and _"), listOf("A rude one", "Gravy")), Words.read(lines))
        assertEquals(listOf("Gravy"), Words.read(lines, false).answers)
        assertEquals(Words(emptyList(), listOf("A rude one")), Words.read(lines, true))
    }
}
