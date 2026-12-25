package app.ludus.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Goes up whenever phones with the old number couldn't follow the new one. */
const val VERSION = 1

enum class Refusal { FULL, DIFFERENT_VERSION, REMOVED, CLOSED }

/** Someone at the table. [place] is which hand they're playing, or -1 if they're watching. */
data class Seat(val key: String, val name: String, val here: Boolean = true, val bot: Boolean = false, val wins: Int = 0, val place: Int = -1)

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
    val show: Show? = null,
    /** What has happened since the last one. */
    val beats: List<Beat> = emptyList(),
    val tosses: List<Toss> = emptyList(),
) {
    val hosting: Boolean get() = you == host
    fun seat(place: Int): Seat? = seats.firstOrNull { it.place == place && place >= 0 }
}

/** What phones say to each other. */
sealed interface Message {
    // From a guest.
    data class Hello(val version: Int, val id: String, val name: String) : Message
    data class Play(val act: Act) : Message
    data class Throw(val to: String, val what: Int) : Message
    data class Pong(val stamp: Long) : Message

    // From the host.
    data class Table(val view: View) : Message
    data class Ping(val stamp: Long) : Message
    data class No(val why: Refusal) : Message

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
        is Message.Hello -> { writeByte(1); writeInt(m.version); writeUTF(m.id); writeUTF(m.name) }
        is Message.Play -> { writeByte(2); writeByte(m.act.what.ordinal); put(m.act.cards); writeInt(m.act.choice) }
        is Message.Throw -> { writeByte(3); writeUTF(m.to); writeByte(m.what) }
        is Message.Pong -> { writeByte(4); writeLong(m.stamp) }
        is Message.Table -> { writeByte(5); put(m.view) }
        is Message.Ping -> { writeByte(6); writeLong(m.stamp) }
        is Message.No -> { writeByte(7); writeByte(m.why.ordinal) }
    }
}

private fun DataInputStream.message(): Message = when (val type = readByte().toInt()) {
    1 -> {
        val version = readInt()
        // Another version may say the rest differently, and it's about to be turned away.
        if (version != VERSION) Message.Hello(version, "", "") else Message.Hello(version, readUTF(), readUTF())
    }
    2 -> Message.Play(Act(Do.entries[readByte().toInt()], ints(), readInt()))
    3 -> Message.Throw(readUTF(), readUnsignedByte())
    4 -> Message.Pong(readLong())
    5 -> Message.Table(view())
    6 -> Message.Ping(readLong())
    7 -> Message.No(Refusal.entries[readByte().toInt()])
    else -> throw IOException("unknown message $type")
}

private fun DataOutputStream.put(those: Collection<Int>) { writeShort(those.size); those.forEach(::writeShort) }
private fun DataInputStream.ints() = List(count()) { readShort().toInt() }
private fun DataInputStream.count() = readUnsignedShort().also { if (it > 2_000) throw IOException("too many") }

private fun <T> DataOutputStream.each(those: Collection<T>, one: (T) -> Unit) { writeShort(those.size); those.forEach(one) }
private fun <T> DataInputStream.each(one: () -> T) = List(count()) { one() }

private fun DataOutputStream.cards(those: List<Card>) = each(those) { writeShort(it.id); writeShort(it.face.code) }
private fun DataInputStream.cards() = each { Card(readShort().toInt(), Face(readShort().toInt())) }

private fun DataOutputStream.put(v: View) {
    writeByte(v.number); writeUTF(v.you); writeUTF(v.host)
    each(v.seats) { writeUTF(it.key); writeUTF(it.name); writeBoolean(it.here); writeBoolean(it.bot); writeShort(it.wins); writeByte(it.place) }
    writeByte(v.game.ordinal)
    each(v.house) { writeByte(it.ordinal) }
    each(v.beats) { writeByte(it.fx.ordinal); writeByte(it.who); writeInt(it.whom); writeInt(it.n) }
    each(v.tosses) { writeUTF(it.from); writeUTF(it.to); writeByte(it.what) }
    writeBoolean(v.show != null)
    v.show?.let { put(it) }
}

private fun DataInputStream.view() = View(
    number = readUnsignedByte(), you = readUTF(), host = readUTF(),
    seats = each { Seat(readUTF(), readUTF(), readBoolean(), readBoolean(), readShort().toInt(), readByte().toInt()) },
    game = Game.entries[readByte().toInt()],
    house = each { House.entries[readByte().toInt()] }.toSet(),
    beats = each { Beat(Fx.entries[readByte().toInt()], readByte().toInt(), readInt(), readInt()) },
    tosses = each { Toss(readUTF(), readUTF(), readUnsignedByte()) },
    show = if (readBoolean()) show() else null,
)

private fun DataOutputStream.put(s: Show) {
    writeByte(s.game.ordinal); writeByte(s.me)
    each(s.places) { cards(it.hand); cards(it.up); cards(it.down); writeShort(it.stack); writeShort(it.score); writeByte(it.mark.ordinal) }
    writeByte(s.turn); writeBoolean(s.clockwise); writeShort(s.deck); cards(s.pile); writeShort(s.gone)
    put(s.playable); each(s.asks.entries) { writeShort(it.key); writeByte(it.value.ordinal) }
    writeByte(s.need); writeByte(s.together.ordinal)
    each(s.buttons) { writeByte(it.act.ordinal); writeUTF(it.label); writeBoolean(it.hot) }
    writeByte(s.play.ordinal); writeByte(s.colour); writeByte(s.claim); put(s.claims); writeShort(s.owed)
    writeByte(s.heat); writeByte(s.fuse); writeBoolean(s.revolt)
    each(s.texts.entries) { writeShort(it.key); writeUTF(it.value) }
    each(s.answers) { cards(it.cards); writeByte(it.who); writeBoolean(it.won) }
    writeUTF(s.line); writeLong(s.endsIn); writeInt(s.round); put(s.ranking)
}

private fun DataInputStream.show() = Show(
    game = Game.entries[readByte().toInt()], me = readByte().toInt(),
    places = each { Place(cards(), cards(), cards(), readShort().toInt(), readShort().toInt(), Mark.entries[readByte().toInt()]) },
    turn = readByte().toInt(), clockwise = readBoolean(), deck = readShort().toInt(), pile = cards(), gone = readShort().toInt(),
    playable = ints().toSet(), asks = each { readShort().toInt() to Ask.entries[readByte().toInt()] }.toMap(),
    need = readByte().toInt(), together = Together.entries[readByte().toInt()],
    buttons = each { Button(Do.entries[readByte().toInt()], readUTF(), readBoolean()) },
    play = Do.entries[readByte().toInt()], colour = readByte().toInt(), claim = readByte().toInt(), claims = ints(), owed = readShort().toInt(),
    heat = readByte().toInt(), fuse = readByte().toInt(), revolt = readBoolean(),
    texts = each { readShort().toInt() to readUTF() }.toMap(),
    answers = each { Answer(cards(), readByte().toInt(), readBoolean()) },
    line = readUTF(), endsIn = readLong(), round = readInt(), ranking = ints(),
)
