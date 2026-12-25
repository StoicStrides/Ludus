package app.ludus

import android.content.Context
import app.ludus.core.Game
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
)

/** Everything that Ludus keeps. It's all in the app's own private folder on this phone. */
class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("choices", Context.MODE_PRIVATE)
    private val own = File(context.filesDir, "own-cards.txt")

    var choices: Choices
        get() {
            val off = prefs.getStringSet("house", null)
            val usual = Choices()
            return Choices(
                pick("look", usual.look), pick("game", usual.game), prefs.getString("name", null).orEmpty(),
                off?.let { saved -> House.entries.filter { it.name in saved }.toSet() } ?: usual.house,
                prefs.getInt("bots", usual.bots), prefs.getInt("vibration", usual.vibration), prefs.getBoolean("sounds", true), prefs.getBoolean("lively", true),
                prefs.getStringSet("learned", null).orEmpty().let { saved -> Game.entries.filter { it.name in saved }.toSet() },
            )
        }
        set(value) = prefs.edit()
            .putString("look", value.look.name).putString("game", value.game.name).putString("name", value.name)
            .putStringSet("house", value.house.map { it.name }.toSet()).putInt("bots", value.bots)
            .putInt("vibration", value.vibration).putBoolean("sounds", value.sounds).putBoolean("lively", value.lively)
            .putStringSet("learned", value.learned.map { it.name }.toSet())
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
        return if (House.OWN in house) pack + Words.read(ownCards.lineSequence()) else pack
    }
}
