package app.ludus

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.ludus.core.Act
import app.ludus.core.Base32
import app.ludus.core.Code
import app.ludus.core.Do
import app.ludus.core.Far
import app.ludus.core.Friend
import app.ludus.core.Game
import app.ludus.core.Guest
import app.ludus.core.Guise
import app.ludus.core.Handshake
import app.ludus.core.Host
import app.ludus.core.House
import app.ludus.core.Line
import app.ludus.core.Message
import app.ludus.core.Node
import app.ludus.core.Onion
import app.ludus.core.Rope
import app.ludus.core.Streams
import app.ludus.core.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Ludus as it is, on Android, over the public Tor network. The other phone is only the parts that talk, in the same
 * process, so everything goes out to the internet and comes back in. GitHub runs this.
 */
@RunWith(AndroidJUnit4::class)
class RealTorTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val shell = InstrumentationRegistry.getInstrumentation()

    /** One Tor for both. */
    private class Shared(private val tor: Tor) : Node {
        private val all = CopyOnWriteArrayList<(Int) -> Unit>()
        private var last = 0
        private var open = 0
        @Synchronized override fun open(onProgress: (Int) -> Unit) {
            all += onProgress
            if (open++ == 0) tor.open { p -> last = p; if (p % 25 == 0) say("Tor is at $p%"); all.forEach { it(p) } } else onProgress(last)
        }
        @Synchronized override fun close() { if (--open == 0) { all.clear(); last = 0; tor.close() } }
        override fun forget() = tor.forget()
        override fun host(seed: ByteArray, onStreams: (Streams) -> Unit) = tor.host(seed, onStreams)
        override fun dial(address: String, seconds: Long, lane: Int): Streams {
            val t = System.nanoTime()
            return runCatching { tor.dial(address, seconds, lane) }.also { say("call: ${it.exceptionOrNull() ?: "through"} after ${(System.nanoTime() - t) / 100_000_000 / 10.0} s") }.getOrThrow()
        }
    }

    private fun <R> main(block: () -> R): R { var r: Result<R>? = null; shell.runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }
    private fun until(what: String, seconds: Long, each: () -> Unit = {}, done: () -> Boolean) {
        val t = System.nanoTime()
        while (System.nanoTime() - t < seconds * 1_000_000_000) { if (main { each(); done() }) return say("$what: ${(System.nanoTime() - t) / 100_000_000 / 10.0} s"); Thread.sleep(30) }
        throw AssertionError("$what didn't happen in $seconds seconds")
    }

    /** Mum's phone. */
    private inner class Mum(node: Node) : Far.Events {
        val seed = Handshake.random(32)
        val key = Base32.write(Onion.publicKey(seed))
        val post: (() -> Unit) -> Unit = { android.os.Handler(android.os.Looper.getMainLooper()).post(it) }
        val far = Far(seed, key, Base32.write(Handshake.random(Code.TOKEN)), emptyList(), node, post, this).also { it.say(Message.Here("Mabel", Guise(4, 6), 10)) }
        val invites = ArrayList<String>()
        val guests = ArrayList<Pair<Streams, String>>()
        override fun onChange() = Unit
        override fun onKeep() = Unit
        override fun onInvite(from: Friend, game: String) { invites += "${from.name} $game" }
        override fun onGuest(from: Friend, streams: Streams, rope: String?) { guests += streams to rope!! }
    }

    @Test fun playsWithSomebodyFarAway() {
        app.getSharedPreferences("choices", Context.MODE_PRIVATE).edit().clear().commit()
        say("Android ${android.os.Build.VERSION.SDK_INT}")
        val node = Shared(Tor(app))
        val model = main { LudusModel(app, { BleRadio(app, it) }, node).also { it.rename("Sam") } }
        val mum = main { Mum(node) }
        val friends = model.friends
        assertTrue("nothing's online until somebody asks", main { !friends.online && friends.percent == 0 })

        // Making friends, with a code that came in a message.
        main { mum.far.add("Hi Mum! ${friends.code} xx", "Samuel"); friends.go(true); mum.far.open() }
        until("connected to Tor", 240) { friends.percent == 100 }
        until("asked to be friends", 300) { friends.requests.size == 1 }
        main { friends.far.answer(mum.key, true, "Mum") }
        until("found each other", 120) { friends.list.single().run { online && name == "Mabel" } && mum.far.online(friends.far.me) }
        assertEquals("Mum", main { friends.list.single().friend.real })

        // Mum comes to this phone's table.
        main { model.choose(model.choices.copy(game = Game.RIOT, house = emptySet<House>())); model.invite(friends.list.single()) }
        until("Mum's invited", 60) { mum.invites == listOf("Sam RIOT") }
        val hers = ArrayList<View>()
        /** The way that 0.2.9 does it. */
        fun sit(): Pair<Guest, Array<Line?>> {
            val g = Guest("mum", "Mabel", onView = { hers += it }, onRefused = { say("refused: $it") })
            val line = arrayOfNulls<Line>(1)
            fun go(): Unit = mum.far.visit(friends.far.me) { s, why ->
                if (s == null) { say("no way in: $why"); return@visit go() }
                line[0] = Line(s, true, mum.post, { g.open(it) }, { l, m -> g.hear(l, m) }, { g.lost(it) }, far = true).also { it.start() }
            }
            main { go() }
            return g to line
        }
        val (guest, line) = sit()
        until("Mum sits down", 180) { model.view!!.seats.any { it.name == "Mabel" } && hers.isNotEmpty() }
        assertTrue(main { model.start() })
        until("dealt", 30) { hers.last().show != null }
        // Each of them plays whatever goes, and it's timed until Mum sees that it's gone.
        fun play(guest: Guest, how: String) { val times = ArrayList<Long>()
        var since = 0L; var was = -1
        until("played for a while $how", 240, {
            // They can finish before there's been enough to go by.
            if (model.view!!.show!!.over) { since = 0; model.start() }
            val s = hers.last().show!!
            if (since > 0 && s.turn != was) { times += (System.nanoTime() - since) / 1_000_000; since = 0 }
            fun move(turn: Int, me: Int, play: Int?, asks: Boolean, button: Do?, act: (Act) -> Unit) { if (turn == me) act(if (play != null) Act(Do.PLAY, listOf(play), if (asks) 1 else -1) else Act(button ?: Do.DRAW)) }
            if (since == 0L && s.turn == s.me) { since = System.nanoTime(); was = s.turn; val c = s.playable.firstOrNull(); move(s.turn, s.me, c, c in s.asks, s.buttons.firstOrNull()?.act, guest::act) }
            else if (since > 0 && System.nanoTime() - since > 6_000_000_000 || s.over) since = 0
            model.view!!.show?.let { m -> val c = m.playable.firstOrNull(); if (!m.over) move(m.turn, m.me, c, c in m.asks, m.buttons.firstOrNull()?.act, model::act) }
        }) { times.size >= 12 }
        say("a card took ${times.sorted().let { "${it[it.size / 2]} ms there and back, or ${it.last()} at worst" }}, over ${times.size}, $how") }
        play(guest, "with one way there")
        assertTrue("she's still there", main { model.view!!.seats.all { it.here } })

        // Mum's connection goes, and she gets back in.
        main { line[0]!!.close(); hers.clear() }
        until("missed", 40) { model.view!!.seats.any { !it.here } }
        val again = Guest("mum", "Mabel", onView = { hers += it }, onRefused = { say("refused: $it") })
        val id = Handshake.random(16)
        val rope = main { Rope(mum.post, { again.open(it) }, { r, m -> again.hear(r, m) }, { again.lost(it) }, dial = { done -> mum.far.visit(friends.far.me, id, done) }).also { it.start() } }
        until("Mum's back in her seat, with several ways there", 180) { model.view!!.seats.all { it.here } && hers.lastOrNull()?.show != null }
        until("all of them", 120) { rope.strands >= 4 }
        Thread.sleep(20_000)
        main { if (model.view!!.show!!.over) model.start() }
        until("still dealt", 30) { hers.last().show?.over == false }
        play(again, "with ${main { rope.strands }}")
        Thread.sleep(40_000)
        main { if (model.view!!.show!!.over) model.start() }
        until("still dealt again", 30) { hers.last().show?.over == false }
        play(again, "with the slow ones swapped (the quickest is ${main { rope.quickest }} ms)")
        // All of them break at once, and nobody's even missed.
        main { hers.clear(); rope.cut() }
        until("carries on after all of them broke", 60, { model.view!!.show?.let { m -> val c = m.playable.firstOrNull(); if (m.turn == m.me && !m.over) model.act(if (c != null) Act(Do.PLAY, listOf(c), if (c in m.asks) 1 else -1) else Act(m.buttons.firstOrNull()?.act ?: Do.DRAW)); model.toss(model.view!!.seats.first { it.name == "Mabel" }.key, 1) } }) { rope.strands > 0 && hers.isNotEmpty() }
        assertTrue(main { model.view!!.seats.all { it.here } })
        main { model.leave() }

        // The other way round: this phone goes to Mum's, and then changes networks in the middle of it.
        var table: View? = null
        val ropes = HashMap<String, Rope>()
        val host = main { Host(20, "mum", "Mabel", { android.os.SystemClock.elapsedRealtime() }) { table = it }.also { h -> h.choose(Game.CHEAT, emptySet()); h.addBot() } }
        val each = {
            while (mum.guests.isNotEmpty()) { val (s, which) = mum.guests.removeAt(0); ropes.getOrPut(which) { Rope(mum.post, {}, { r, m -> host.hear(r, m) }, { host.lost(it) }).also { it.start() } }.add(s) }
            host.tick()
        }
        main { mum.far.table = true; mum.far.say(Message.Here("Mabel", Guise(4, 6), 10, "CHEAT", 2, open = true)); mum.far.invite(friends.far.me, "CHEAT") }
        until("this phone's invited", 90) { friends.invite?.game == "CHEAT" }
        main { model.visit(friends.invite!!.from) }
        until("sat down at Mum's", 240, each) { model.step == Step.IN && table!!.seats.any { it.name == "Sam" } }
        assertTrue(main { host.start() })
        until("dealt in", 40, each) { model.view?.show != null }
        for (wifi in listOf("disable", "enable")) {
            shell.uiAutomation.executeShellCommand("svc wifi $wifi").close()
            until("Wi-Fi $wifi: noticed", 90, each) { model.faint || model.step == Step.LOST }
            until("Wi-Fi $wifi: back at the table", 400, each) { model.step == Step.IN && !model.faint && table!!.seats.all { it.here } && model.view?.show != null }
        }
        main { model.leave(); host.close(); friends.go(false); mum.far.close() }
        until("offline again", 10) { !friends.online && friends.percent == 0 }
    }

    private companion object { fun say(what: String) { Log.i("LudusTest", what) } }
}
