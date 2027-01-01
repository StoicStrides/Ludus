package app.ludus

import android.content.Context
import app.ludus.core.Base32
import app.ludus.core.Cheers
import app.ludus.core.Code
import app.ludus.core.Emote
import app.ludus.core.Far
import app.ludus.core.Friend
import app.ludus.core.Game
import app.ludus.core.Guise
import app.ludus.core.Handshake
import app.ludus.core.House
import app.ludus.core.News
import app.ludus.core.Onion
import app.ludus.core.Words
import org.json.JSONArray
import org.json.JSONObject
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
    /** How many seconds everyone gets for each go, for the games that have ever had a limit. */
    val limits: Map<Game, Int> = emptyMap(),
    /** Whether the cards that can be played are pointed out, when this phone's hosting. */
    val hints: Boolean = true,
    /** The emotes that are to hand during a game, in order. */
    val tray: List<Emote> = Cheers.USUAL,
    /** The ones that were made on this phone. */
    val made: List<Emote> = emptyList(),
    /** Goes online as soon as Ludus opens, so that friends can send invitations. */
    val stay: Boolean = false,
)

/** What makes this phone itself, as far as its friends are concerned. [seed] never leaves it. */
class Me(val seed: String, val key: String, val token: String)

/** Everything that Ludus keeps. It's all in the app's own private folder on this phone. */
class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("choices", Context.MODE_PRIVATE)
    private val own = File(context.filesDir, "own-cards.txt")

    /** Ludus has never been opened on this phone before. */
    private val new = prefs.all.isEmpty()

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
                prefs.getString("limits", null).orEmpty().split(',').mapNotNull { one -> val (name, n) = one.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null; Game.entries.firstOrNull { it.name == name }?.let { it to (n.toIntOrNull() ?: 0) } }.toMap(),
                prefs.getBoolean("hints", true), emotes("tray")?.let(::freshen) ?: usual.tray, emotes("made").orEmpty(), prefs.getBoolean("stay", false),
            )
        }
        set(value) = prefs.edit()
            .putString("look", value.look.name).putString("game", value.game.name).putString("name", value.name)
            .putStringSet("house", value.house.map { it.name }.toSet()).putInt("bots", value.bots)
            .putInt("vibration", value.vibration).putBoolean("sounds", value.sounds).putBoolean("lively", value.lively)
            .putStringSet("learned", value.learned.map { it.name }.toSet())
            .putInt("who", value.guise.who).putInt("colour", value.guise.colour).putBoolean("cheers", value.cheers).putBoolean("own", value.own)
            .putString("limits", value.limits.entries.joinToString(",") { "${it.key.name}=${it.value}" }).putBoolean("hints", value.hints)
            .putString("tray", value.tray.joinToString("\n")).putString("made", value.made.joinToString("\n")).putBoolean("stay", value.stay)
            .apply()

    /** What's changed since this was last asked, up to version [build], which is this one. It's nothing at all if Ludus has only just arrived. */
    fun news(build: Int): List<News> {
        // Versions up to 7 didn't keep a note of this, but 7 was the first to save anything about hints.
        val read = when { new -> build; prefs.contains("read") -> prefs.getInt("read", build); prefs.contains("hints") -> 7; else -> 6 }
        val news = runCatching { context.assets.open("news.txt").bufferedReader().useLines { News.since(News.read(it), read, build) } }.getOrDefault(emptyList())
        if (news.isEmpty()) read(build)
        return news
    }

    /** They've been told. */
    fun read(build: Int) = prefs.edit().putInt("read", build).apply()

    private fun emotes(key: String) = prefs.getString(key, null)?.lines()?.filter { it.isNotEmpty() }?.mapNotNull(Emote::of)

    /** The ones they've got to hand might have been given better sounds since. Their own stay exactly how they made them. */
    private fun freshen(tray: List<Emote>): List<Emote> {
        val made = emotes("made").orEmpty().map { it.what }.toSet(); val now = emotes.values.flatten().associateBy { it.what }
        return tray.map { if (it.what in made) it else now[it.what] ?: it }
    }

    /** Every emote that comes with the app, a page at a time. */
    val emotes: Map<String, List<Emote>> by lazy { context.assets.open("emotes.txt").bufferedReader().useLines { Emote.read(it) } }

    private inline fun <reified T : Enum<T>> pick(key: String, usual: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: usual

    /** Made up the first time that it's wanted. */
    fun me(): Me {
        if (prefs.getString("seed", null) == null) {
            val seed = Handshake.random(32)
            prefs.edit().putString("seed", Far.hex(seed)).putString("me", Base32.write(Onion.publicKey(seed))).putString("token", Base32.write(Handshake.random(Code.TOKEN))).apply()
        }
        return Me(prefs.getString("seed", null)!!, prefs.getString("me", null)!!, token)
    }
    var token: String
        get() = prefs.getString("token", null).orEmpty()
        set(value) = prefs.edit().putString("token", value).apply()

    /** Everybody this phone knows. What they're really called is only ever kept here. */
    var friends: List<Friend>
        get() = runCatching {
            val all = JSONArray(prefs.getString("friends", "[]"))
            List(all.length()) { i -> all.getJSONObject(i).run {
                Friend(getString("key"), getString("secret"), optString("name"), Guise(optInt("who"), optInt("colour")).takeIf { it.valid } ?: Guise(), optString("real"), optString("token").ifEmpty { null }, optBoolean("refused"))
            } }
        }.getOrDefault(emptyList())
        set(value) {
            val all = JSONArray()
            for (f in value) all.put(JSONObject().put("key", f.key).put("secret", f.secret).put("name", f.name).put("who", f.guise.who).put("colour", f.guise.colour).put("real", f.real).put("token", f.token.orEmpty()).put("refused", f.refused))
            prefs.edit().putString("friends", all.toString()).apply()
        }

    /** The Poor Taste cards that were written on this phone, one on each line. */
    var ownCards: String
        get() = if (own.exists()) own.readText() else ""
        set(value) = own.writeText(value)

    /** The cards for a game of Poor Taste. Your own are never filtered. */
    fun words(house: Set<House>): Words {
        val pack = context.assets.open("taste.txt").bufferedReader().useLines { Words.read(it, House.RUDE in house) }
        val all = if (choices.own) pack + Words.read(ownCards.lineSequence()).written() else pack
        return all.copy(seen = Words.seen(known))
    }

    /** Your own cards, tidied up, for whoever's hosting. */
    val ownLines: List<String> get() = if (choices.own) Words.read(ownCards.lineSequence()).run { prompts + answers } else emptyList()

    /**
     * Every card that has come up in front of this phone's player, in any game at anybody's table, with the latest first. They're
     * kept as numbers that don't say what the cards were.
     */
    var known: List<Int>
        get() = prefs.getString("known", null)?.split(',')?.mapNotNull { it.toIntOrNull() } ?: prefs.getStringSet("stale", null).orEmpty().mapNotNull { it.toIntOrNull() }
        private set(value) = prefs.edit().putString("known", value.joinToString(",")).remove("stale").apply()

    fun saw(marks: Collection<Int>) { known = (marks.reversed() + known).distinct().take(Words.MOST_SEEN) }
}
