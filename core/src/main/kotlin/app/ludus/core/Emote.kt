package app.ludus.core

import java.text.BreakIterator

/** What a scene sounds like. The order matters, because phones send each other the number. */
enum class Sound {
    NONE, HAHA, BONE, NOPE, HONK, SPLAT, BOING, SPLASH, SOB, WHOOSH, CLAP, CLUCK, FART, HORN, WOMP, SNORE, KISS, DING, SHOUT, GAVEL, SPOON, BOOM,
    BADUM, CRICKETS, DOOM, SIREN, BARK, MEOW, MOO, BURP, POP, TILL, TADA, SCREAM, GLUG, OOH, BUZZER, TICK,
    // Since 0.2.11. Anything older doesn’t make a sound for these.
    QUACK, OINK, NEIGH, BAA, RIBBIT, CHIRP, ROAR, HOWL, HISS, BUZZ, SQUEAK, MWAHAHA, GIGGLE,
    GASP, SNEEZE, COUGH, RASPBERRY, SLURP, CRUNCH, SLAP, PUNCH, GHOST, ROBOT, LASER, COIN, LEVEL,
    GAMEOVER, DRUMS, GONG, BELL, JINGLE, WHISTLE, PHWOAR, SLIDE, KAZOO, VUVUZELA, GUITAR, THUNDER, SMASH,
    HEART, SCRATCH, PHONE, DOORBELL, KNOCK, VROOM, TRAIN, UFO, MAGIC, BOO, CROWD, CAMERA,
}

/** How a scene moves. The order matters here too. */
enum class Move { FLOAT, SPIN, BOUNCE, BURST, RAIN, SLAM }

/** A way of making a scene. [what] is an emoji, or something to shout. It says everything about itself, so nobody else needs to have it. */
data class Emote(val what: String, val sound: Sound = Sound.NONE, val move: Move = Move.FLOAT) {
    /** Whether it's words, which are shouted, rather than a picture. */
    val word: Boolean get() = what.any { it.isLetterOrDigit() && it.code < 0x2000 && it !in "#*0123456789" } || what.all { it.code < 0x2000 }

    /** One that's fit to be shown, or null if there's nothing left of it. */
    fun tidy(): Emote? {
        // Some characters are invisible, and turn everything after them back to front.
        val clean = what.filterNot { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' || it == '\t' }.trim().replace(Regex("\\s+"), " ")
        val cut = first(clean, LONGEST).take(MOST_CHARS).trim()
        return if (cut.isEmpty()) null else copy(what = cut)
    }

    /** One line for each, to be kept in a file. */
    override fun toString() = "$what\t${sound.name}\t${move.name}"

    companion object {
        /** How long something shouted can be. An emoji counts as one, however it's made. */
        const val LONGEST = 24
        private const val MOST_CHARS = 100

        fun of(line: String): Emote? {
            val parts = line.split('\t')
            return Emote(parts[0], Sound.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: Sound.NONE, Move.entries.firstOrNull { it.name == parts.getOrNull(2) } ?: Move.FLOAT).tidy()
        }

        private fun first(text: String, n: Int): String {
            val at = BreakIterator.getCharacterInstance().apply { setText(text) }
            repeat(n) { if (at.next() == BreakIterator.DONE) return text }
            return text.substring(0, at.current())
        }

        /**
         * Reads the ones that come with the app. `# Faces` starts a new page, `= HAHA SPIN` says how the ones after it sound
         * and move, and after that there's one on each line, or lots of them with spaces between if they're emoji.
         */
        fun read(lines: Sequence<String>): Map<String, List<Emote>> {
            val pages = LinkedHashMap<String, ArrayList<Emote>>()
            var page = ArrayList<Emote>(); var sound = Sound.NONE; var move = Move.FLOAT
            for (line in lines.map { it.trim() }.filter { it.isNotEmpty() }) when {
                line.startsWith("# ") -> { page = ArrayList(); pages[line.drop(2)] = page }
                line.startsWith("= ") -> { val how = line.drop(2).split(' '); sound = Sound.valueOf(how[0]); move = how.getOrNull(1)?.let(Move::valueOf) ?: Move.FLOAT }
                Emote(line).word -> page += Emote(line, sound, move)
                else -> page += line.split(' ').map { Emote(it, sound, move) }
            }
            return pages
        }
    }
}

/** The ones that everybody starts with. The computers use them too. */
object Cheers {
    val LAUGH = Emote("😂", Sound.HAHA)
    val SKULL = Emote("💀", Sound.BONE)
    val FINGER = Emote("🖕", Sound.NOPE)
    val CLOWN = Emote("🤡", Sound.HONK)
    val POO = Emote("💩", Sound.SPLAT)
    val AUBERGINE = Emote("🍆", Sound.BOING)
    val PEACH = Emote("🍑", Sound.BOING)
    val SICK = Emote("🤮", Sound.SPLASH)
    val CRY = Emote("😭", Sound.SOB)
    val FIRE = Emote("🔥", Sound.WHOOSH)
    val CLAP = Emote("👏", Sound.CLAP)
    val CHICKEN = Emote("🐔", Sound.CLUCK)
    val FART = Emote("💨", Sound.FART)
    val HORN = Emote("📢", Sound.HORN)
    val TROMBONE = Emote("🎺", Sound.WOMP)
    val SNORE = Emote("😴", Sound.SNORE)
    val LOVE = Emote("❤️", Sound.KISS)
    val COOL = Emote("😎", Sound.DING)
    val USUAL = listOf(LAUGH, SKULL, FINGER, CLOWN, POO, AUBERGINE, PEACH, SICK, CRY, FIRE, CLAP, CHICKEN, FART, HORN, TROMBONE, SNORE, LOVE, COOL) +
        listOf(Emote("Bollocks!", Sound.SHOUT), Emote("Hurry up!", Sound.TICK), Emote("Skill issue", Sound.MWAHAHA), Emote("Get in!", Sound.CROWD))
}
