package app.ludus.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

/** Friends finding each other and playing, over a pretend Tor that has the real one's bad habits. */
class FarTest {
    private val jobs = LinkedBlockingQueue<() -> Unit>()
    private val main: (() -> Unit) -> Unit = { jobs.put(it) }
    private fun run(ms: Long, each: () -> Unit = {}, until: () -> Boolean): Boolean {
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end) { jobs.poll(5, TimeUnit.MILLISECONDS)?.invoke(); each(); if (until()) return true }
        return false
    }

    /** The network that they're all on. */
    private inner class Net {
        val doors = ConcurrentHashMap<String, Pair<Phone, (Streams) -> Unit>>()
        /** How long everything takes to get there. */
        @Volatile var lag = 0L

        inner class Phone(val key: String) : Node {
            val sockets = CopyOnWriteArrayList<Socket>()
            /** Tor doesn't look again for somebody it couldn't find, until it's told to forget. */
            val lost = ConcurrentHashMap.newKeySet<String>()
            @Volatile var up = false
            var opened = 0
            override fun open(onProgress: (Int) -> Unit) { opened++; up = true; onProgress(40); onProgress(100) }
            override fun close() { up = false; cut() }
            override fun forget() { lost.clear() }
            override fun host(seed: ByteArray, onStreams: (Streams) -> Unit): AutoCloseable {
                val at = Onion.address(Onion.publicKey(seed))
                doors[at] = this to onStreams
                return AutoCloseable { doors.remove(at) }
            }
            override fun dial(address: String, seconds: Long, lane: Int): Streams {
                if (!up || address in lost) throw IOException("nobody there")
                val (them, door) = doors[address] ?: run { lost += address; throw IOException("nobody there") }
                val (near, far) = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { d -> Socket(d.inetAddress, d.localPort) to d.accept() }
                near.tcpNoDelay = true; far.tcpNoDelay = true
                for (p in listOf(this, them)) { p.sockets += near; p.sockets += far }
                door(slow(far))
                return slow(near)
            }
            /** It goes out of range. */
            fun cut() { sockets.forEach { runCatching { it.close() } }; sockets.clear() }
        }

        private fun slow(s: Socket): Streams {
            val queue = LinkedBlockingQueue<Pair<Long, ByteArray>>()
            val out = object : java.io.OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, o: Int, l: Int) { if (s.isClosed) throw IOException("closed"); queue.put(System.nanoTime() + lag * 1_000_000 to b.copyOfRange(o, o + l)) }
            }
            thread(isDaemon = true) { runCatching { while (true) { val (at, b) = queue.take(); val w = (at - System.nanoTime()) / 1_000_000; if (w > 0) Thread.sleep(w); s.getOutputStream().write(b) } } }
            // What's been sent still arrives, as it would over a real connection.
            return Streams(s.getInputStream(), out) { var n = 0; while (queue.isNotEmpty() && !s.isClosed && n++ < 300) Thread.sleep(5); Thread.sleep(5); s.close() }
        }
    }

    private val net = Net()
    private val everyone = ArrayList<Person>()

    private inner class Person(val name: String, n: Int) : Far.Events {
        val seed = Random(n).nextBytes(32)
        val key = Base32.write(Onion.publicKey(seed))
        val node = net.Phone(key)
        var kept: List<Friend> = emptyList()
        val invites = ArrayList<Pair<String, String>>()
        val guests = ArrayList<Triple<Friend, Streams, String?>>()
        var far = make()
        fun make(): Far = Far(seed, key, Base32.write(Random(name.hashCode()).nextBytes(Code.TOKEN)), kept, node, main, this, 60L..400L, 5L..5L).also { it.say(Message.Here(name, Guise(name.length % 16, 3), 9)) }
        init { everyone += this }
        override fun onChange() = Unit
        override fun onKeep() { kept = far.friends }
        override fun onInvite(from: Friend, game: String) { invites += from.name to game }
        override fun onGuest(from: Friend, streams: Streams, rope: String?) { guests += Triple(from, streams, rope) }
        fun knows(o: Person) = far.friends.firstOrNull { it.key == o.key }
        fun sees(o: Person) = far.online(o.key) && knows(o)?.waiting == false
    }

    @After fun stop() { everyone.forEach { it.far.close() }; run(200) { false } }

    private fun befriend(a: Person, b: Person) {
        assertEquals(Far.Added.ASKED, b.far.add(a.far.code, "the real ${a.name}"))
        a.far.open(); b.far.open()
        assertTrue("${a.name} is asked", run(5_000) { a.far.requests.any { it.key == b.key } })
        a.far.answer(b.key, true, "the real ${b.name}")
        assertTrue("they're friends", run(5_000) { a.sees(b) && b.sees(a) })
    }

    // --- The sums ---

    @Test fun `an address is the one that Tor would give`() {
        // From RFC 8032, and DuckDuckGo's own address, which carries its key and a checksum.
        val seed = Far.unhex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        assertEquals("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", Far.hex(Onion.publicKey(seed)))
        val duck = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad"
        assertEquals("$duck.onion", Onion.address(Base32.read(duck.take(52), 32) ?: Base32.read(duck, 35)!!.copyOf(32)))
    }

    @Test fun `codes survive being pasted, and only real ones are read`() {
        val key = Base32.write(Random(1).nextBytes(32)); val token = Base32.write(Random(2).nextBytes(Code.TOKEN))
        val code = Code.write(key, token)
        assertEquals(77, code.length)
        for (text in listOf(code, "Play Ludus with me! In LUDUS, tap Friends and paste this whole message.\n\n$code\n\nSee you there", code.uppercase(), code.chunked(20).joinToString("\n"), "LUDUS- $code"))
            assertEquals(text, key to token, Code.read(text))
        assertNull(Code.read(""))
        assertNull(Code.read("LUDUS-"))
        assertNull("too short", Code.read(code.dropLast(1)))
        for (i in 6 until code.length step 7) assertNull("a wrong letter", Code.read(code.replaceRange(i, i + 1, if (code[i] == 'a') "b" else "a")))
        repeat(200) { n -> val b = Random(n).nextBytes(n % 50 + 1); assertArrayEquals(b, Base32.read(Base32.write(b), b.size)) }
    }

    // --- Making friends ---

    @Test fun `somebody with a code asks, and nothing happens until they're let in`() {
        val dad = Person("Big Dave", 1); val me = Person("Sam", 2)
        me.far.add("Here you go: ${dad.far.code}", "Dad")
        me.far.open(); dad.far.open()
        assertTrue(run(5_000) { dad.far.requests.size == 1 })
        assertEquals("Sam", dad.far.requests[0].name)
        run(300) { false }
        assertTrue("still waiting", me.knows(dad)!!.waiting)
        assertFalse(me.far.online(dad.key))
        assertTrue("nobody's kept until there's a yes", dad.far.friends.isEmpty())
        dad.far.answer(me.key, true, "My eldest")
        assertTrue(run(5_000) { me.sees(dad) && dad.sees(me) })
        assertTrue(run(3_000) { me.knows(dad)!!.name == "Big Dave" })
        assertEquals("Dad", me.knows(dad)!!.real)
        assertEquals("My eldest", dad.knows(me)!!.real)
        assertEquals(me.knows(dad)!!.secret, dad.knows(me)!!.secret)
        // He changes his name for a laugh, and it's still plain who he is.
        dad.far.say(Message.Here("Nan", Guise(4, 4), 9))
        assertTrue(run(3_000) { me.knows(dad)!!.name == "Nan" })
        assertEquals("Dad", me.knows(dad)!!.real)
    }

    @Test fun `real names are never sent to anyone`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2)
        val sent = java.io.ByteArrayOutputStream()
        // Everything that could be sent is a message, so look at all of them before they're encrypted.
        befriend(a, b)
        a.far.rename(b.key, "Robert the Terrible")
        a.far.invite(b.key, "SHITHEAD")
        for (m in listOf(Message.Here(b.kept[0].name, Guise(), 1), Message.Ask(b.kept[0].secret, "Bob", Guise()))) sent.write(m.bytes())
        run(300) { false }
        assertFalse("Robert" in sent.toString("UTF-8"))
        assertTrue("and Bob's phone has no idea", b.kept.none { "Robert" in it.toString() } && b.far.here(a.key).toString().let { "Robert" !in it && "real" !in it })
    }

    @Test fun `a no is a no`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2)
        b.far.add(a.far.code, ""); a.far.open(); b.far.open()
        assertTrue(run(5_000) { a.far.requests.size == 1 })
        a.far.answer(b.key, false)
        assertTrue(run(5_000) { b.knows(a)!!.refused })
        run(600) { false }
        assertTrue("and they don't keep asking", a.far.requests.isEmpty() && a.far.friends.isEmpty())
        b.far.add(a.far.code, "")
        assertTrue("not even by adding them again", run(5_000) { b.knows(a)!!.refused })
        assertTrue(a.far.requests.isEmpty())
    }

    @Test fun `a family that all add each other needn't say yes to anything`() {
        val all = List(5) { Person("P$it", it + 10) }
        for (a in all) for (b in all) if (a !== b) a.far.add(b.far.code, "real ${b.name}")
        all.forEach { it.far.open() }
        assertTrue(run(20_000) { all.all { a -> all.all { b -> a === b || a.sees(b) } } })
        assertTrue(all.all { it.far.requests.isEmpty() })
        for (a in all) for (b in all) if (a !== b) { assertEquals(a.knows(b)!!.secret, b.knows(a)!!.secret); assertEquals("real ${b.name}", a.knows(b)!!.real) }
    }

    @Test fun `it all waits for somebody who isn't there yet, and is remembered`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2)
        b.far.add(a.far.code, "Annie"); b.far.open()
        run(500) { false }
        assertTrue(b.knows(a)!!.waiting)
        // Bob's phone restarts, and so does Ann's, after she's said yes but before he's heard.
        b.far.close(); run(100) { false }; b.far = b.make()
        a.far.open(); b.far.open()
        assertTrue(run(5_000) { a.far.requests.size == 1 })
        b.node.cut(); b.far.close()
        run(200) { false }
        assertEquals("she can still answer", 1, a.far.requests.size)
        a.far.answer(b.key, true, "")
        a.far.close(); run(100) { false }; a.far = a.make()
        a.far.open(); b.far.open()
        assertTrue("and he's told as soon as they're both back", run(5_000) { a.sees(b) && b.sees(a) })
        assertTrue(a.far.requests.isEmpty())
    }

    @Test fun `old codes stop working, but friends don't`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2); val c = Person("Cat", 3)
        val old = a.far.code
        befriend(a, b)
        a.far.renew()
        assertNotEquals(old, a.far.code)
        c.far.add(old, ""); c.far.open()
        assertTrue(run(5_000) { c.far.stranger(a.key) })
        assertTrue(a.far.requests.isEmpty())
        b.node.cut()
        assertTrue(run(5_000) { !a.sees(b) || !b.sees(a) })
        assertTrue("Bob's still in", run(5_000) { a.sees(b) && b.sees(a) })
        assertEquals(Far.Added.OWN, a.far.add(a.far.code, ""))
        assertEquals(Far.Added.ALREADY, b.far.add(a.far.code, ""))
        assertEquals(Far.Added.UNREADABLE, b.far.add("Merry Christmas", ""))
    }

    // --- People who shouldn't get in ---

    @Test fun `nobody can pretend to be a friend`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2)
        befriend(a, b)
        val crook = net.Phone("crook").apply { up = true }
        a.far.table = true
        fun knock(kind: Knock.Kind, key: String, secret: ByteArray): Knock.Reply {
            val s = crook.dial(Onion.address(Onion.publicKey(a.seed)), 5)
            return Knock.call(s, kind, key, a.key, secret).also { s.close() }
        }
        // They know Bob's address, and Ann's, but not what the two of them know.
        for (kind in listOf(Knock.Kind.LINK, Knock.Kind.TABLE, Knock.Kind.STRAND)) {
            assertEquals(Knock.Reply.STRANGER, knock(kind, b.key, Random.nextBytes(32)))
            assertEquals(Knock.Reply.STRANGER, knock(kind, Base32.write(Random.nextBytes(32)), Random.nextBytes(32)))
        }
        assertEquals(Knock.Reply.STRANGER, knock(Knock.Kind.ASK, b.key, Random.nextBytes(Code.TOKEN)))
        // Bob's secret is right for him, and for nobody else.
        assertEquals(Knock.Reply.STRANGER, knock(Knock.Kind.LINK, Base32.write(Random.nextBytes(32)), Far.unhex(b.knows(a)!!.secret)))
        run(200) { false }
        assertTrue(a.guests.isEmpty() && a.far.requests.isEmpty())
        // And whoever answers has to know it too.
        val (near, far) = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { d -> Socket(d.inetAddress, d.localPort) to d.accept() }
        thread(isDaemon = true) { runCatching { Knock.answer(Streams(far.getInputStream(), far.getOutputStream(), far::close), a.key) { _, _ -> Random.nextBytes(32) to Knock.Reply.WELCOME } } }
        assertEquals(Knock.Reply.STRANGER, Knock.call(Streams(near.getInputStream(), near.getOutputStream(), near::close), Knock.Kind.LINK, b.key, a.key, Far.unhex(b.knows(a)!!.secret)))
    }

    @Test fun `somebody who's been removed can't come back without asking`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2)
        befriend(a, b)
        a.far.table = true
        a.far.remove(b.key)
        assertTrue(run(5_000) { b.far.stranger(a.key) })
        var said: Knock.Reply? = null
        b.far.visit(b.far.friends[0].key) { _, r -> said = r }
        assertTrue(run(5_000) { said != null })
        assertEquals(Knock.Reply.STRANGER, said)
        assertTrue(a.guests.isEmpty())
    }

    // --- Playing ---

    @Test fun `an invitation gets there once, and waits for somebody who's out`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2)
        befriend(a, b)
        a.far.invite(b.key, "RIOT")
        assertTrue(run(3_000) { b.invites.isNotEmpty() })
        run(300) { false }
        assertEquals(listOf("Ann" to "RIOT"), b.invites)
        b.far.close()
        assertTrue(run(5_000) { !a.far.online(b.key) })
        a.far.invite(b.key, "SNAP")
        run(300) { false }
        b.far.open()
        assertTrue(run(8_000) { b.invites.size == 2 })
        assertEquals("Ann" to "SNAP", b.invites[1])
        b.node.cut()
        run(1_500) { false }
        assertEquals("coming back doesn't mean hearing it again", 2, b.invites.size)
        a.far.uninvite()
        assertFalse(a.far.invited(b.key))
    }

    @Test fun `friends play a whole game from far away, with a second's delay and a phone that drops out`() {
        val a = Person("Ann", 1); val guests = List(3) { Person("G$it", it + 5) }
        guests.forEach { befriend(a, it) }
        val views = HashMap<Int, View>()
        val clock = { System.nanoTime() / 1_000_000 }
        var mine: View? = null
        val host = Host(10, "host", "Ann", clock, Random(3)) { mine = it }
        host.haste = 0.02
        val plays = HashMap<Int, Guest>()
        var no: Knock.Reply? = null
        guests[0].far.visit(a.key) { _, r -> no = r }
        assertTrue(run(5_000) { no != null })
        assertEquals("not until she's opened her table", Knock.Reply.NO_TABLE, no)
        a.far.table = true
        net.lag = 500
        fun sit(k: Int) = guests[k].far.visit(a.key) { s, _ ->
            val g = plays.getOrPut(k) { Guest("id$k", "G$k", onView = { views[k] = it }, onRefused = {}) }
            if (s != null) Line(s, true, main, { g.open(it) }, { l, m -> g.hear(l, m) }, { g.lost(it); views.remove(k) }, far = true).start()
        }
        val each = {
            while (a.guests.isNotEmpty()) { val s = a.guests.removeAt(0).second; Line(s, false, main, {}, { l, m -> host.hear(l, m) }, { host.lost(it) }, far = true).start() }
            host.tick()
        }
        guests.indices.forEach(::sit)
        assertTrue("everybody sits down", run(30_000, each) { mine!!.seats.size == 4 && views.size == 3 })
        host.choose(Game.SHITHEAD, emptySet())
        assertTrue(host.start())
        assertTrue(run(8_000, each) { views.values.all { it.show != null } && views.size == 3 })
        val place = views[1]!!.show!!.me
        guests[1].node.cut()
        assertTrue("one drops out", run(40_000, each) { mine!!.seat(place)?.here == false })
        sit(1)
        assertTrue("and gets the same seat back", run(20_000, each) { mine!!.seat(place)?.here == true && views[1]?.show?.me == place })
        // A guest who's a second away can still play: whatever the table says can go, goes.
        var played = 0
        val moves = {
            each()
            for ((k, v) in views.toMap()) v.show?.let { s ->
                if (s.turn == s.me && s.playable.isNotEmpty() && Random.nextInt(60) == 0) { plays[k]!!.act(Act(s.play, listOf(s.playable.first()))); played++ }
                if (s.buttons.any { it.act == Do.READY } && Random.nextInt(60) == 0) plays[k]!!.act(Act(Do.READY))
                if (s.turn == s.me && s.playable.isEmpty() && s.buttons.any { it.act == Do.TAKE } && Random.nextInt(60) == 0) plays[k]!!.act(Act(Do.TAKE))
            }
            mine!!.show?.let { s -> if (s.buttons.any { it.act == Do.READY }) host.act(Act(Do.READY)); if (s.turn == s.me) { if (s.playable.isNotEmpty()) host.act(Act(s.play, listOf(s.playable.first()))) else if (s.buttons.any { it.act == Do.TAKE }) host.act(Act(Do.TAKE)) } }
        }
        run(25_000, moves.let { { it() } }) { played > 6 || mine!!.show?.over == true }
        assertTrue("they got to play ($played)", played > 3 || mine!!.show?.over == true)
        assertTrue("and nobody was thrown out for being slow", mine!!.seats.all { it.here })
        host.close()
    }

    @Test fun `a seat can have several strands, and only its owner can add to it`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2); val c = Person("Cat", 3)
        befriend(a, b); befriend(a, c)
        a.far.table = true
        val ropes = HashMap<String, Rope>()
        val heard = ArrayList<String>()
        val each = {
            while (a.guests.isNotEmpty()) {
                val (who, s, id) = a.guests.removeAt(0)
                ropes.getOrPut(who.name + id!!) { Rope(main, {}, { _, m -> heard += "${who.name} ${(m as Message.Ping).stamp}" }, {}).also { it.start() } }.add(s)
            }
        }
        val id = Random.nextBytes(16)
        fun rope(p: Person) = Rope(main, {}, { _, _ -> }, {}, dial = { done -> p.far.visit(a.key, id, done) }).also { it.start() }
        val bobs = rope(b); val cats = rope(c)
        assertTrue(run(8_000, each) { bobs.strands == 4 && cats.strands == 4 })
        assertEquals("the same number, but two different people", 2, ropes.size)
        bobs.send(Message.Ping(1)); cats.send(Message.Ping(2))
        assertTrue(run(3_000, each) { heard.size == 2 })
        assertEquals(setOf("Bob 1", "Cat 2"), heard.toSet())
        a.far.table = false
        bobs.cut(); ropes.values.forEach { it.cut() }
        assertTrue("once the table's gone, so are they", run(6_000, each) { bobs.refused == Knock.Reply.NO_TABLE })
    }

    @Test fun `a phone that changes networks starts afresh, and is found again`() {
        val a = Person("Ann", 1); val b = Person("Bob", 2)
        befriend(a, b)
        val before = a.node.opened
        a.far.moved()
        val ok = run(8_000) { a.node.opened == before + 1 && a.sees(b) && b.sees(a) }
        assertTrue("opened ${a.node.opened - before} and ${b.node.opened}, ${a.sees(b)} ${b.sees(a)}, ${a.far.percent}% ${b.far.percent}%, doors ${net.doors.size}", ok)
        // Nobody's called while there's a game on, but they can still call.
        a.far.resting = true; b.far.resting = true
        b.node.cut()
        run(1_000) { false }
        assertFalse(a.far.online(b.key))
        // Except for somebody who's been invited to it.
        a.far.invite(b.key, "CHEAT")
        assertTrue(run(5_000) { b.invites.lastOrNull() == "Ann" to "CHEAT" })
        a.far.uninvite()
        b.node.cut()
        run(1_000) { false }
        assertFalse(a.far.online(b.key))
        a.far.resting = false
        assertTrue(run(5_000) { a.sees(b) && b.sees(a) })
    }
}
