package app.ludus

import android.content.Context
import app.ludus.core.Game
import app.ludus.core.Guise
import app.ludus.core.House
import app.ludus.core.Words
import java.io.File

/** What was chosen on this phone. */
data class Choices(
    val look: Look = Look.CLASSIC,
    val game: Game = Game.SHITHEAD,
    val name: String = "",
    val house: Set<House> = House.entries.filter { it.usual }.toSet(),
    /** How many computer players to start with. */
    val bots: Int = 3,
    /** 0 is off, 1 is light and 2 is full. */
    val vibration: Int = 2,
    val sounds: Boolean = true,
    /** Shaking, flashes and idle movement. */
    val lively: Boolean = true,
    /** The rules of these have been shown before a first game. */
    val learned: Set<Game> = emptySet(),
    /** Your character and its colour. */
    val guise: Guise = Guise(),
    /** Whether you see what other people are shouting. */
    val cheers: Boolean = true,
    /** Your own Poor Taste cards go in at every table you play at. */
    val own: Boolean = true,
)

/** Everything that Ludus keeps. It's all in the app's own private folder on this phone. */
class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("choices", Context.MODE_PRIVATE)
    private val own = File(context.filesDir, "own-cards.txt")

    init {
        // Everybody starts out as somebody, rather than all being the same red blob.
        if (!prefs.contains("who")) prefs.edit().putInt("who", kotlin.random.Random.nextInt(Guise.PEOPLE)).putInt("colour", kotlin.random.Random.nextInt(Guise.COLOURS.size)).apply()
    }

    var choices: Choices
        get() {
            val off = prefs.getStringSet("house", null)
            val usual = Choices()
            return Choices(
                pick("look", usual.look), pick("game", usual.game), prefs.getString("name", null).orEmpty(),
                off?.let { saved -> House.entries.filter { it.name in saved }.toSet() } ?: usual.house,
                prefs.getInt("bots", usual.bots), prefs.getInt("vibration", usual.vibration), prefs.getBoolean("sounds", true), prefs.getBoolean("lively", true),
                prefs.getStringSet("learned", null).orEmpty().let { saved -> Game.entries.filter { it.name in saved }.toSet() },
                Guise(prefs.getInt("who", 0), prefs.getInt("colour", 0)).takeIf { it.valid } ?: Guise(), prefs.getBoolean("cheers", true), prefs.getBoolean("own", true),
            )
        }
        set(value) = prefs.edit()
            .putString("look", value.look.name).putString("game", value.game.name).putString("name", value.name)
            .putStringSet("house", value.house.map { it.name }.toSet()).putInt("bots", value.bots)
            .putInt("vibration", value.vibration).putBoolean("sounds", value.sounds).putBoolean("lively", value.lively)
            .putStringSet("learned", value.learned.map { it.name }.toSet())
            .putInt("who", value.guise.who).putInt("colour", value.guise.colour).putBoolean("cheers", value.cheers).putBoolean("own", value.own)
            .apply()

    private inline fun <reified T : Enum<T>> pick(key: String, usual: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: usual

    /** The Poor Taste cards that were written on this phone, one on each line. */
    var ownCards: String
        get() = if (own.exists()) own.readText() else ""
        set(value) = own.writeText(value)

    /** The cards for a game of Poor Taste. Your own are never filtered. */
    fun words(house: Set<House>): Words {
        val pack = context.assets.open("taste.txt").bufferedReader().useLines { Words.read(it, House.RUDE in house) }
        val all = if (choices.own) pack + Words.read(ownCards.lineSequence()).written() else pack
        return all.copy(stale = prefs.getStringSet("stale", null).orEmpty().mapNotNull { it.toIntOrNull() }.toSet())
    }

    /** Your own cards, tidied up, for whoever's hosting. */
    val ownLines: List<String> get() = if (choices.own) Words.read(ownCards.lineSequence()).run { prompts + answers } else emptyList()

    /** Remembers what has come up, as numbers that don't say what the cards were, so that the next game's are different. */
    fun played(used: Set<Int>, all: Words) {
        val stale = (all.stale + used)
        // Once nearly everything has been round, only the latest ones count.
        val fresh = { cards: List<String>, least: Int -> cards.count { Words.mark(it) !in stale } >= least }
        val keep = if (fresh(all.answers, 90) && fresh(all.prompts, 20)) stale else used
        prefs.edit().putStringSet("stale", keep.map { "$it" }.toSet()).apply()
    }
}
