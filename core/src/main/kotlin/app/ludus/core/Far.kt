package app.ludus.core

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Friends who are far away: who they are, who's about, and getting to each other's tables. There's no server in the
 * middle, so nobody can be found unless their own Ludus is open and online.
 *
 * Each phone answers at one private address, and calls everybody it knows. Two friends stay in touch over whichever call
 * got through first. A seat at a table is a call of its own, which carries a game just as Bluetooth would.
 *
 * Everything here has to be called from the thread behind [main], and that's where [events] are heard.
 */
class Far(
    private val seed: ByteArray,
    /** This phone's own public key. It's worked out from [seed], which takes a moment, so it's kept. */
    val me: String,
    /** The part of this phone's code that lets people ask. */
    token: String,
    friends: List<Friend>,
    private val node: Node,
    private val main: (() -> Unit) -> Unit,
    private val events: Events,
    /** How long to leave it before calling everybody who's missing again, and how long that can grow to. */
    private val waitMs: LongRange = 12_000L..150_000L,
    /** How long to wait for an answer. Tor either gets through quickly or hangs, and then a new call beats waiting, unless it's just slow here. */
    private val dialSeconds: LongRange = 14L..45L,
) {
    interface Events {
        /** Something that a screen might be showing isn't the same any more. */
        fun onChange()
        /** The friends, or this phone's code, have to be kept. */
        fun onKeep()
        /** They'd like this phone to come and play. */
        fun onInvite(from: Friend, game: String)
        /** Somebody's at the door, and has shown that they're a friend. If it's one strand of a [Rope], [rope] says which. */
        fun onGuest(from: Friend, streams: Streams, rope: String?)
    }

    /** Somebody new, who had this phone's code. */
    class Request internal constructor(val key: String, internal val secret: String, val name: String, val guise: Guise, internal val line: Line)

    /** What this phone knows about a friend right now. */
    private class Mate {
        val open = ArrayList<Line>()
        /** Asking them, or about to be connected. */
        val trying = ArrayList<Line>()
        var here: Message.Here? = null
        /** They've got to be told when they turn up. */
        var invite: Message.Invite? = null
        val heard = ArrayDeque<Long>()
        /** They answered, and said that they don't know this phone. */
        var stranger = false
        /** Which Ludus they had, the last time they were heard from. */
        var build = 0
    }

    // The thread that answers calls reads these as well, so they're only ever swapped for new ones.
    @Volatile var friends: List<Friend> = friends
        private set
    @Volatile var token: String = token
        private set
    /** Whether friends can sit down at this phone's table. */
    @Volatile var table = false

    val code: String get() = Code.write(me, token)
    /** People who are waiting for a yes or a no. */
    var requests: List<Request> = emptyList()
        private set
    var open = false
        private set
    /** How far the way out is, from 0 to 100. */
    var percent = 0
        private set
    /** While there's a game on, nobody is looked for apart from whoever has been invited to it. */
    var resting = false
        set(value) { if (field != value) { field = value; if (!value) hurry() } }

    private val mates = HashMap<String, Mate>()
    private val declined = HashSet<String>()
    private var mine = Message.Here("", Guise(), 0)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "ludus-far-door").apply { isDaemon = true } }
    private var door: AutoCloseable? = null
    private var turn = 0
    private var ready = false

    private fun mate(key: String) = mates.getOrPut(key) { Mate() }
    private fun friend(key: String) = friends.firstOrNull { it.key == key }
    private fun later(ms: Long, what: () -> Unit) { Pipe.timer.schedule({ main(what) }, ms, TimeUnit.MILLISECONDS) }

    // --- What a screen can ask ---

    fun online(key: String) = mates[key]?.open?.isNotEmpty() == true
    fun here(key: String): Message.Here? = mates[key]?.takeIf { it.open.isNotEmpty() }?.here
    fun invited(key: String) = mates[key]?.invite != null
    fun build(key: String) = mates[key]?.build ?: 0
    /** They've taken this phone off their list. */
    fun stranger(key: String) = mates[key]?.stranger == true

    // --- Who's a friend ---

    private fun keep(new: List<Friend>) { friends = new; events.onKeep(); events.onChange() }
    private fun change(key: String, how: (Friend) -> Friend) {
        val new = friends.map { if (it.key == key) how(it) else it }
        if (new != friends) keep(new)
    }

    enum class Added { ASKED, OWN, ALREADY, UNREADABLE }

    /** Asks whoever sent this code to be friends. [real] is who they are. */
    fun add(code: String, real: String): Added {
        val (key, token) = Code.read(code) ?: return Added.UNREADABLE
        if (key == me) return Added.OWN
        val old = friend(key)
        if (old != null && !old.waiting && mates[key]?.stranger != true) return Added.ALREADY
        // They may have asked already, and then this is as good as a yes.
        if (requests.any { it.key == key }) { answer(key, true, real); return Added.ASKED }
        val new = Friend(key, hex(Handshake.random(32)), old?.name.orEmpty(), old?.guise ?: Guise(), real.trim().ifEmpty { old?.real.orEmpty() }, token)
        mates.remove(key)?.let { m -> (m.open + m.trying).forEach { it.close() } }
        keep(friends.filter { it.key != key } + new)
        hurry()
        return Added.ASKED
    }

    fun rename(key: String, real: String) = change(key) { it.copy(real = real) }

    fun remove(key: String) {
        keep(friends.filter { it.key != key })
        mates.remove(key)?.let { m -> (m.open + m.trying).forEach { it.close() } }
        events.onChange()
    }

    /** Codes that were sent before won't work any more. Friends stay friends. */
    fun renew() { token = Base32.write(Handshake.random(Code.TOKEN)); declined.clear(); events.onKeep(); events.onChange() }

    /** If they've dropped out while it was being thought about, they hear as soon as they ask again. */
    fun answer(key: String, yes: Boolean, real: String = "") {
        val request = requests.firstOrNull { it.key == key } ?: return
        requests = requests - request
        if (yes) {
            val old = friend(request.key)
            keep(friends.filter { it.key != request.key } + Friend(request.key, request.secret, request.name, request.guise, real.trim().ifEmpty { old?.real.orEmpty() }))
            request.line.send(Message.Answer(true, request.secret))
            // They're here already, so there's no need to call them.
            val m = mate(request.key)
            m.stranger = false
            if (m.trying.remove(request.line)) greet(request.key, request.line)
        } else {
            declined += request.key
            request.line.send(Message.Answer(false))
            request.line.close()
        }
        events.onChange()
    }

    // --- Going online ---

    fun open() {
        if (open) return hurry()
        open = true
        val now = ++turn
        worker.execute {
            node.open { p -> main {
                if (now != turn) return@main
                percent = p
                if (p >= 100 && !ready) { ready = true; answerDoor(now); wait = waitMs.first; round() }
                events.onChange()
            } }
        }
        events.onChange()
    }

    fun close() {
        if (!open) return
        shut()
        events.onChange()
    }

    private fun shut() {
        open = false; ready = false; percent = 0
        turn++
        mates.values.forEach { m -> (m.open + m.trying).forEach { it.close() }; m.open.clear(); m.trying.clear(); m.here = null; m.stranger = false }
        requests = emptyList()
        val d = door
        door = null
        worker.execute { runCatching { d?.close() }; runCatching { node.close() } }
    }

    /** This phone is on another network now. Tor can take a quarter of an hour to notice that by itself. */
    fun moved() {
        if (!open) return
        renewedAt = System.nanoTime()
        shut()
        open()
    }

    private fun answerDoor(now: Int) {
        worker.execute {
            val made = runCatching { node.host(seed) { visitor(it, now) } }.getOrNull()
            main {
                if (now != turn) worker.execute { runCatching { made?.close() } }
                else { door = made; if (made == null) later(5_000) { if (now == turn) answerDoor(now) } }
            }
        }
    }

    // --- Somebody at the door ---

    private fun visitor(s: Streams, now: Int) = thread(name = "ludus-far-visitor", isDaemon = true) {
        val tooLong = Pipe.timer.schedule({ hangUp(s) }, 45, TimeUnit.SECONDS)
        val caller = runCatching { Knock.answer(s, me, ::known) }.getOrNull()
        tooLong.cancel(false)
        if (caller == null) hangUp(s) else main {
            val f = friend(caller.key)
            when {
                now != turn -> hangUp(s)
                caller.kind == Knock.Kind.ASK -> listen(caller.key, s)
                f == null -> hangUp(s)
                caller.kind == Knock.Kind.TABLE || caller.kind == Knock.Kind.STRAND -> if (table) events.onGuest(f, s, caller.rope.ifEmpty { null }) else hangUp(s)
                else -> { settle(f.key); link(f.key, s, first = false) }
            }
        }
    }.let { }

    private fun known(kind: Knock.Kind, key: String): Pair<ByteArray, Knock.Reply>? {
        // Having the code is all that it takes to ask.
        if (kind == Knock.Kind.ASK) return Base32.read(token, Code.TOKEN)!! to Knock.Reply.WELCOME
        val f = friend(key) ?: return null
        return unhex(f.secret) to if (kind != Knock.Kind.LINK && !table) Knock.Reply.NO_TABLE else Knock.Reply.WELCOME
    }

    /** If this phone was still waiting for a yes, being known by them is one. */
    private fun settle(key: String) = change(key) { it.copy(token = null, refused = false) }

    /** Hears out somebody new. */
    private fun listen(key: String, s: Streams) {
        val m = mate(key)
        val line = Line(s, false, main, {}, { l, message -> if (l in m.open) hear(key, m, message) else if (message is Message.Ask) asked(key, m, l, message) }, { gone(key, m, it) }, far = true)
        m.trying += line
        line.start()
    }

    private fun asked(key: String, m: Mate, line: Line, ask: Message.Ask) {
        val old = friend(key)
        val name = Host.tidy(ask.name); val guise = ask.guise.takeIf { it.valid } ?: Guise()
        fun yes(secret: String) {
            keep(friends.filter { it.key != key } + Friend(key, secret, name, guise, old?.real.orEmpty()))
            line.send(Message.Answer(true, secret))
            m.stranger = false
            if (m.trying.remove(line)) greet(key, line)
        }
        when {
            runCatching { unhex(ask.secret).size }.getOrNull() != 32 -> line.close()
            // The answer got lost on the way last time.
            old != null && !old.waiting && old.secret == ask.secret -> yes(old.secret)
            // They've each asked the other, so that's settled. Both phones pick the same secret.
            old != null && old.waiting -> yes(if (key < me) ask.secret else old.secret)
            // They asked at the same moment as this phone did, and it's been settled the other way round.
            old != null && m.open.isNotEmpty() -> line.close()
            key in declined || requests.size >= 12 -> { line.send(Message.Answer(false)); line.close() }
            else -> { requests = requests.filter { it.key != key } + Request(key, ask.secret, name, guise, line); events.onChange() }
        }
    }

    // --- Keeping in touch ---

    private fun link(key: String, s: Streams, first: Boolean) {
        val m = mate(key)
        val line = Line(s, first, main, { if (m.trying.remove(it)) greet(key, it) }, { _, message -> hear(key, m, message) }, { gone(key, m, it) }, far = true)
        m.trying += line
        line.start()
    }

    /** They're really there. */
    private fun greet(key: String, line: Line) {
        val m = mate(key)
        m.open += line
        m.stranger = false
        // Two calls can cross, and one that's gone quiet takes a while to be missed. More than that is a waste.
        while (m.open.size > 3) m.open.removeAt(0).close()
        line.send(mine)
        m.invite?.let(line::send)
        events.onChange()
    }

    private fun hear(key: String, m: Mate, message: Message) {
        val f = friend(key) ?: return
        when (message) {
            is Message.Here -> {
                val here = message.copy(name = Host.tidy(message.name), guise = message.guise.takeIf { it.valid } ?: f.guise)
                m.here = here
                m.build = here.build
                change(key) { it.copy(name = here.name, guise = here.guise) }
                events.onChange()
            }
            is Message.Invite -> if (message.id !in m.heard) {
                m.heard.addLast(message.id)
                if (m.heard.size > 20) m.heard.removeFirst()
                events.onInvite(f, message.game)
            }
            is Message.Answer -> if (message.yes) {
                if (runCatching { unhex(message.secret).size }.getOrNull() == 32) change(key) { it.copy(secret = message.secret) }
                settle(key)
            }
            else -> {}
        }
    }

    private fun gone(key: String, m: Mate, line: Line) {
        val was = m.open.remove(line)
        m.trying.remove(line)
        if (was && m.open.isEmpty()) { m.here = null; hurry(waitMs.first / 3) }
        if (was) events.onChange()
    }

    /** How this phone's getting on, for everybody to see. */
    fun say(here: Message.Here) {
        if (here == mine) return
        mine = here
        for (m in mates.values) for (l in m.open) l.send(here)
    }

    /** Asks a friend to come and play. If they aren't about, they hear when they are. */
    fun invite(key: String, game: String) {
        val m = mate(key)
        val what = Message.Invite(java.nio.ByteBuffer.wrap(Handshake.random(8)).long, game)
        m.invite = what
        for (l in m.open) l.send(what)
        if (m.open.isEmpty()) hurry()
        events.onChange()
    }

    /** The table's gone, or they've sat down at it. */
    fun uninvite(key: String? = null) {
        if (key != null) mates[key]?.invite = null else mates.values.forEach { it.invite = null }
        events.onChange()
    }

    // --- Calling ---

    private var wait = waitMs.first
    private var dialling = 0
    private var failed = false
    private var patience = dialSeconds.first
    /** Whether that call got through, and when it was made, which says how long to give the next one. */
    private fun learn(through: Boolean, since: Long) {
        if (through) patience = dialSeconds.first
        else if (System.nanoTime() - since > patience * 900_000_000) patience = (patience + 12).coerceAtMost(dialSeconds.last)
    }
    /** Goes up each time, so that a round that was planned before something changed doesn't happen as well. */
    private var plan = 0
    private var rounds = 0
    private var met = false
    private var renewedAt = System.nanoTime() - 3_600_000_000_000
    private var visits = 0
    private val callers = Executors.newFixedThreadPool(8) { Thread(it, "ludus-far-call").apply { isDaemon = true } }

    private fun missing() = friends.filter { f -> !f.refused && mates[f.key].let { it == null || it.open.isEmpty() && it.trying.isEmpty() && !it.stranger } }

    /** Somebody would like to know, so don't wait for the next round. */
    fun hurry(ms: Long = 0) {
        wait = waitMs.first
        if (dialling == 0) next(ms)
    }

    private fun next(ms: Long) { val now = ++plan; if (ms == 0L) round() else later(ms) { if (now == plan) round() } }

    /** Calls everybody who's missing, all at once. */
    private fun round() {
        plan++
        if (!ready || dialling > 0 || visits > 0) return
        val who = missing().filter { !resting || mates[it.key]?.invite != null }
        if (who.isEmpty()) { rounds = 0; return }
        if (mates.values.any { it.open.isNotEmpty() }) { met = true; rounds = 0 } else rounds++
        // Everybody has vanished, and nobody can be found. It's probably this end.
        if (met && rounds > 2 && System.nanoTime() - renewedAt > 120_000_000_000) { met = false; rounds = 0; return moved() }
        val now = turn
        val again = failed
        failed = false
        dialling = who.size
        val seconds = patience; val since = System.nanoTime()
        worker.execute {
            // Tor remembers who couldn't be found, and wouldn't look for them again for a while.
            if (again) runCatching { node.forget() }
            for (f in who) callers.execute { val s = runCatching { reach(f, seconds) }; main { if (s.isSuccess || dialling == 1) learn(s.isSuccess, since); reached(f, s.getOrNull(), now) } }
        }
    }

    private fun reach(f: Friend, seconds: Long): Pair<Streams, Knock.Reply> {
        val t = f.token
        return if (t == null) call(f.key, Knock.Kind.LINK, unhex(f.secret), 0, seconds) else call(f.key, Knock.Kind.ASK, Base32.read(t, Code.TOKEN)!!, 0, seconds)
    }

    private fun call(key: String, kind: Knock.Kind, secret: ByteArray, lane: Int, seconds: Long, rope: ByteArray = ByteArray(16)): Pair<Streams, Knock.Reply> {
        val s = node.dial(Onion.address(Base32.read(key, 32)!!), seconds, lane)
        val tooLong = Pipe.timer.schedule({ hangUp(s) }, 45, TimeUnit.SECONDS)
        try {
            return s to Knock.call(s, kind, me, key, secret, rope)
        } catch (e: Exception) {
            hangUp(s)
            throw e
        } finally {
            tooLong.cancel(false)
        }
    }

    private fun reached(was: Friend, got: Pair<Streams, Knock.Reply>?, now: Int) {
        dialling--
        val f = friend(was.key)
        when {
            got == null -> failed = true
            now != turn || f == null || f.secret != was.secret || f.token != was.token -> hangUp(got.first)
            got.second != Knock.Reply.WELCOME -> { hangUp(got.first); mate(f.key).stranger = true; events.onChange() }
            f.waiting -> ask(f, got.first)
            else -> link(f.key, got.first, first = true)
        }
        if (dialling > 0) return
        // The next round takes longer to come, unless something happens.
        if (missing().any { !resting || mates[it.key]?.invite != null }) { next(wait); wait = (wait * 2).coerceAtMost(waitMs.last) }
    }

    /** Asks somebody whose code this is, and waits for as long as they need to think about it. */
    private fun ask(f: Friend, s: Streams) {
        val m = mate(f.key)
        val line = Line(s, true, main, { it.send(Message.Ask(f.secret, mine.name, mine.guise)) }, { l, message ->
            when {
                l in m.open -> hear(f.key, m, message)
                message is Message.Answer && message.yes -> { hear(f.key, m, message); if (m.trying.remove(l)) greet(f.key, l) }
                message is Message.Answer -> { change(f.key) { it.copy(refused = true) }; l.close() }
            }
        }, { gone(f.key, m, it) }, far = true)
        m.trying += line
        line.start()
    }

    /**
     * Goes to a friend's table. Gives the connection, or else what they said, which is null if they couldn't be reached at all.
     * With [rope], it's one strand of that.
     */
    fun visit(key: String, rope: ByteArray? = null, onDone: (Streams?, Knock.Reply?) -> Unit) {
        val f = friend(key)?.takeIf { !it.waiting } ?: return onDone(null, Knock.Reply.STRANGER)
        val now = turn
        val lane = ++lanes
        val seconds = patience; val since = System.nanoTime()
        visits++
        thread(name = "ludus-far-visit", isDaemon = true) {
            // A way of its own each time, in case the last one was a bad one.
            val got = runCatching { if (rope == null) call(f.key, Knock.Kind.TABLE, unhex(f.secret), lane, seconds) else call(f.key, Knock.Kind.STRAND, unhex(f.secret), lane, seconds, rope) }.getOrNull()
            main {
                visits--
                if (got != null || visits == 0) learn(got != null, since)
                if (got != null && got.second != Knock.Reply.WELCOME) hangUp(got.first)
                if (got != null && now != turn) hangUp(got.first)
                // Unless others are still on their way, which it would trip up.
                if (got == null && ready && visits == 0 && !busy()) worker.execute { runCatching { node.forget() } }
                onDone(got?.first?.takeIf { got.second == Knock.Reply.WELCOME && now == turn }, got?.second)
                if (visits == 0 && dialling == 0) next(waitMs.first)
            }
        }
    }
    private var lanes = 0
    /** Whether this phone's already connected to a table far away, so that one more way there that can't be found is no reason to start looking afresh. */
    var busy: () -> Boolean = { false }

    private fun hangUp(s: Streams) { thread(isDaemon = true) { runCatching { s.close() } } }

    companion object {
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        fun unhex(s: String): ByteArray { require(s.length % 2 == 0); return ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }
    }
}
