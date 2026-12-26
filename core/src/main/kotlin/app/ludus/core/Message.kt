package app.ludus.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Goes up whenever phones with the old number couldn't follow the new one. */
const val VERSION = 3

enum class Refusal { FULL, DIFFERENT_VERSION, REMOVED, CLOSED }

/** Someone at the table. [place] is which hand they're playing, or -1 if they're watching. */
data class Seat(val key: String, val name: String, val here: Boolean = true, val bot: Boolean = false, val wins: Int = 0, val place: Int = -1, val guise: Guise = Guise())

/** Which character someone is, and what colour. Every theme has its own version of each colour. */
data class Guise(val who: Int = 0, val colour: Int = 0) {
    val valid: Boolean get() = who in 0 until PEOPLE && colour in COLOURS.indices

    companion object {
        /** How many characters there are to choose from. The one after them is kept for the computers. */
        const val PEOPLE = 16
        const val ROBOT = PEOPLE
        val COLOURS = listOf("red", "orange", "yellow", "green", "teal", "blue", "purple", "pink", "brown", "grey", "lime", "navy")
    }
}

/** Something thrown across the table for fun. */
data class Toss(val from: String, val to: String, val what: Int)

/** Everything that a phone needs to draw the table. It never holds anything that its player shouldn't know. */
data class View(
    /** The number that players look for when they join. */
    val number: Int,
    val you: String,
    val host: String,
    val seats: List<Seat>,
    val game: Game = Game.SHITHEAD,
    val house: Set<House> = emptySet(),
    /** How many seconds everyone gets for each go, or 0 for as long as they like. */
    val limit: Int = 0,
    /** Whether the cards you can play are pointed out to you. */
    val hints: Boolean = true,
    val show: Show? = null,
    /** What has happened since the last one. */
    val beats: List<Beat> = emptyList(),
    val tosses: List<Toss> = emptyList(),
) {
    val hosting: Boolean get() = you == host
    fun seat(place: Int): Seat? = seats.firstOrNull { it.place == place && place >= 0 }
}

/**
 * What phones say to each other. A Hello always starts with the version and the build, and [Other], [Want] and [Piece] must
 * never change, because they're how a phone with an old version gets a new one.
 */
sealed interface Message {
    // From a guest.
    data class Hello(val version: Int, val id: String, val name: String, val guise: Guise = Guise(), val build: Int = 0) : Message
    data class Dress(val guise: Guise) : Message
    /**
     * The Poor Taste cards that this player wrote, one on each line, for the host to mix in. [seen] is the ones that have come up
     * on their phone, as [Words.mark]s with the latest first, so that everybody gets something new.
     */
    data class Cards(val lines: List<String>, val seen: List<Int> = emptyList()) : Message

    // From either.
    /** Which build of Ludus the host has, and how big it is, for a guest that has a different one. */
    data class Other(val build: Int, val size: Int) : Message
    /** Asks for part of the other phone's copy of Ludus. */
    data class Want(val from: Int, val length: Int) : Message
    class Piece(val from: Int, val bytes: ByteArray) : Message
    data class Play(val act: Act) : Message
    data class Throw(val to: String, val what: Int) : Message
    data class Pong(val stamp: Long) : Message

    // From the host.
    data class Table(val view: View) : Message
    data class Ping(val stamp: Long) : Message
    data class No(val why: Refusal) : Message

    /**
     * Somebody making a scene, [n] times over. It's kept apart from the table, and tiny, because people will hammer it.
     * Guests send it to the host, who tells everyone else.
     */
    data class Cheer(val from: String, val what: Emote, val n: Int) : Message

    // Between friends who are far away, when there's no table between them yet. Newer versions can add to the end of these.
    /** How somebody's getting on. [game] is what's on their table, or empty if they aren't at one, and [open] is whether a friend can sit down. */
    data class Here(val name: String, val guise: Guise, val build: Int, val game: String = "", val people: Int = 0, val playing: Boolean = false, val open: Boolean = false) : Message
    /** Come and play. The [id] is so that hearing it twice still only counts once. */
    data class Invite(val id: Long, val game: String) : Message
    /** From somebody with a code, who'd like to be friends. The [secret] is for the two of them from now on. */
    class Ask(val secret: String, val name: String, val guise: Guise) : Message
    /** The answer to that. If they both asked, it's up to this one which of the two secrets they keep. */
    class Answer(val yes: Boolean, val secret: String = "") : Message
    /** Something that only a newer version would understand. */
    data object Strange : Message

    fun bytes(): ByteArray = ByteArrayOutputStream().also { DataOutputStream(it).put(this) }.toByteArray()

    companion object {
        /** Throws [IOException] for anything that isn't a message. */
        fun read(bytes: ByteArray): Message = try {
            DataInputStream(ByteArrayInputStream(bytes)).message()
        } catch (e: RuntimeException) {
            throw IOException("not a message", e)
        }
    }
}

private fun DataOutputStream.put(m: Message) {
    when (m) {
        is Message.Hello -> { writeByte(1); writeInt(m.version); writeInt(m.build); writeUTF(m.id); writeUTF(m.name); put(m.guise) }
        is Message.Other -> { writeByte(20); writeInt(m.build); writeInt(m.size) }
        is Message.Want -> { writeByte(21); writeInt(m.from); writeInt(m.length) }
        is Message.Piece -> { writeByte(22); writeInt(m.from); writeInt(m.bytes.size); write(m.bytes) }
        is Message.Cards -> { writeByte(10); each(m.lines) { writeUTF(it) }; each(m.seen, ::writeInt) }
        is Message.Dress -> { writeByte(8); put(m.guise) }
        is Message.Cheer -> { writeByte(9); writeUTF(m.from); writeUTF(m.what.what); writeByte(m.what.sound.ordinal); writeByte(m.what.move.ordinal); writeByte(m.n) }
        is Message.Play -> { writeByte(2); writeByte(m.act.what.ordinal); put(m.act.cards); writeInt(m.act.choice) }
        is Message.Throw -> { writeByte(3); writeUTF(m.to); writeByte(m.what) }
        is Message.Pong -> { writeByte(4); writeLong(m.stamp) }
        is Message.Table -> { writeByte(5); put(m.view) }
        is Message.Ping -> { writeByte(6); writeLong(m.stamp) }
        is Message.No -> { writeByte(7); writeByte(m.why.ordinal) }
        is Message.Here -> { writeByte(30); writeUTF(m.name); put(m.guise); writeInt(m.build); writeUTF(m.game); writeByte(m.people); writeBoolean(m.playing); writeBoolean(m.open) }
        is Message.Invite -> { writeByte(31); writeLong(m.id); writeUTF(m.game) }
        is Message.Ask -> { writeByte(32); writeUTF(m.secret); writeUTF(m.name); put(m.guise) }
        is Message.Answer -> { writeByte(33); writeBoolean(m.yes); writeUTF(m.secret) }
        is Message.Strange -> writeByte(99)
    }
}

private fun DataInputStream.message(): Message = when (val type = readByte().toInt()) {
    1 -> {
        val version = readInt()
        // The very first version didn't say which build it was.
        val build = if (version == 1) 0 else readInt()
        // Another version may say the rest differently, and it's about to be turned away.
        if (version != VERSION) Message.Hello(version, "", "", build = build) else Message.Hello(version, readUTF(), readUTF(), guise(), build)
    }
    2 -> Message.Play(Act(Do.entries[readByte().toInt()], ints(), readInt()))
    3 -> Message.Throw(readUTF(), readUnsignedByte())
    4 -> Message.Pong(readLong())
    5 -> Message.Table(view())
    6 -> Message.Ping(readLong())
    20 -> Message.Other(readInt(), readInt())
    21 -> Message.Want(readInt(), readInt())
    22 -> Message.Piece(readInt(), ByteArray(readInt().also { if (it !in 0..Update.PIECE) throw IOException("too much") }).also(::readFully))
    8 -> Message.Dress(guise())
    10 -> Message.Cards(each { readUTF() }, each { readInt() })
    9 -> Message.Cheer(readUTF(), Emote(readUTF(), Sound.entries.getOrElse(readUnsignedByte()) { Sound.NONE }, Move.entries.getOrElse(readUnsignedByte()) { Move.FLOAT }), readUnsignedByte())
    7 -> Message.No(Refusal.entries[readByte().toInt()])
    30 -> Message.Here(readUTF(), guise(), readInt(), readUTF(), readUnsignedByte(), readBoolean(), readBoolean())
    31 -> Message.Invite(readLong(), readUTF())
    32 -> Message.Ask(readUTF(), readUTF(), guise())
    33 -> Message.Answer(readBoolean(), readUTF())
    in 34..99 -> Message.Strange
    else -> throw IOException("unknown message $type")
}

private fun DataOutputStream.put(g: Guise) { writeByte(g.who); writeByte(g.colour) }
private fun DataInputStream.guise() = Guise(readUnsignedByte(), readUnsignedByte())

private fun DataOutputStream.put(those: Collection<Int>) { writeShort(those.size); those.forEach(::writeShort) }
private fun DataInputStream.ints() = List(count()) { readShort().toInt() }
private fun DataInputStream.count() = readUnsignedShort().also { if (it > 2_000) throw IOException("too many") }

private fun <T> DataOutputStream.each(those: Collection<T>, one: (T) -> Unit) { writeShort(those.size); those.forEach(one) }
private fun <T> DataInputStream.each(one: () -> T) = List(count()) { one() }

private fun DataOutputStream.cards(those: List<Card>) = each(those) { writeShort(it.id); writeShort(it.face.code) }
private fun DataInputStream.cards() = each { Card(readShort().toInt(), Face(readShort().toInt())) }

private fun DataOutputStream.put(v: View) {
    writeByte(v.number); writeUTF(v.you); writeUTF(v.host)
    each(v.seats) { writeUTF(it.key); writeUTF(it.name); writeBoolean(it.here); writeBoolean(it.bot); writeShort(it.wins); writeByte(it.place); put(it.guise) }
    writeByte(v.game.ordinal)
    each(v.house) { writeByte(it.ordinal) }
    writeShort(v.limit); writeBoolean(v.hints)
    each(v.beats) { writeByte(it.fx.ordinal); writeByte(it.who); writeInt(it.whom); writeInt(it.n) }
    each(v.tosses) { writeUTF(it.from); writeUTF(it.to); writeByte(it.what) }
    writeBoolean(v.show != null)
    v.show?.let { put(it) }
}

private fun DataInputStream.view() = View(
    number = readUnsignedByte(), you = readUTF(), host = readUTF(),
    seats = each { Seat(readUTF(), readUTF(), readBoolean(), readBoolean(), readShort().toInt(), readByte().toInt(), guise()) },
    game = Game.entries[readByte().toInt()],
    house = each { House.entries[readByte().toInt()] }.toSet(),
    limit = readShort().toInt(), hints = readBoolean(),
    beats = each { Beat(Fx.entries[readByte().toInt()], readByte().toInt(), readInt(), readInt()) },
    tosses = each { Toss(readUTF(), readUTF(), readUnsignedByte()) },
    show = if (readBoolean()) show() else null,
)

private fun DataOutputStream.put(s: Show) {
    writeByte(s.game.ordinal); writeByte(s.me)
    each(s.places) { cards(it.hand); cards(it.up); cards(it.down); writeShort(it.stack); writeShort(it.score); writeByte(it.mark.ordinal); writeInt(it.clock?.left ?: -1); writeInt(it.clock?.of ?: -1) }
    writeByte(s.turn); writeBoolean(s.clockwise); writeShort(s.deck); cards(s.pile); writeShort(s.gone)
    put(s.playable); each(s.asks.entries) { writeShort(it.key); writeByte(it.value.ordinal) }
    writeByte(s.need); writeByte(s.together.ordinal)
    each(s.buttons) { writeByte(it.act.ordinal); writeUTF(it.label); writeBoolean(it.hot) }
    writeByte(s.play.ordinal); writeByte(s.colour); writeByte(s.claim); put(s.claims); writeShort(s.owed)
    writeByte(s.heat); writeByte(s.fuse); writeByte(s.target); writeShort(s.pointing); writeByte(s.spoons); writeBoolean(s.revolt)
    each(s.texts.entries) { writeShort(it.key); writeUTF(it.value) }
    each(s.answers) { cards(it.cards); writeByte(it.who); writeBoolean(it.won) }
    writeUTF(s.line); writeLong(s.endsIn); writeInt(s.round); put(s.ranking); writeBoolean(s.judging)
}

private fun DataInputStream.clock(): Clock? { val left = readInt(); val of = readInt(); return if (left < 0) null else Clock(left, of) }

private fun DataInputStream.show() = Show(
    game = Game.entries[readByte().toInt()], me = readByte().toInt(),
    places = each { Place(cards(), cards(), cards(), readShort().toInt(), readShort().toInt(), Mark.entries[readByte().toInt()], clock()) },
    turn = readByte().toInt(), clockwise = readBoolean(), deck = readShort().toInt(), pile = cards(), gone = readShort().toInt(),
    playable = ints().toSet(), asks = each { readShort().toInt() to Ask.entries[readByte().toInt()] }.toMap(),
    need = readByte().toInt(), together = Together.entries[readByte().toInt()],
    buttons = each { Button(Do.entries[readByte().toInt()], readUTF(), readBoolean()) },
    play = Do.entries[readByte().toInt()], colour = readByte().toInt(), claim = readByte().toInt(), claims = ints(), owed = readShort().toInt(),
    heat = readByte().toInt(), fuse = readByte().toInt(), target = readByte().toInt(), pointing = readShort().toInt(), spoons = readByte().toInt(), revolt = readBoolean(),
    texts = each { readShort().toInt() to readUTF() }.toMap(),
    answers = each { Answer(cards(), readByte().toInt(), readBoolean()) },
    line = readUTF(), endsIn = readLong(), round = readInt(), ranking = ints(), judging = readBoolean(),
)
