# Ludus

Eleven card games for Android, played alone against computers or with up to eight phones round a table.

- **Shithead**, **Riot** (match colours and wreck people), **Cheat**, **Snap** and **President**
- **Go Fish**, **Old Maid**, **Spoons** and **Sevens**
- **Short Fuse**: a bomb goes round, and only the phone that's holding it vibrates to say how long is left
- **Poor Taste**: fill in the blank, badly. Has a rude pack and a clean one, and everyone's own cards are mixed in whoever hosts

Each phone picks its own theme: Classic, Personality, Neon, Pub, Casino, Doodle, Pixel or Festive. Everybody has a character and a colour, and emotes to throw about: over 600 to choose from, and whatever anyone makes. The host can set a time limit for each go, and can switch off the hints about what will go.

## Private by design

Tables nearby connect over Bluetooth, encrypted, the way they do in Quid. Nothing is collected, and there's no server.

Ludus stays off the internet unless somebody goes online in Friends. Then it uses Tor, which runs inside Ludus, to reach their friends' phones directly. `gradle/privacy.gradle.kts` stops the build if a library or a permission appears that isn't on its list, or if any part of Ludus other than `Tor.kt` and `TorNode.kt` could open a connection. Those two only ever talk to Tor on the phone itself, and Tor is set to refuse everything but private addresses.

The one permission that might look odd is `REQUEST_INSTALL_PACKAGES`. When two phones at a table have different versions, the older one can copy the newer one over the same encrypted Bluetooth. It has to be Ludus, newer, and signed with the same key, and then Android's own installer asks before anything happens. Nothing is ever looked up or downloaded from anywhere else.

Your own Poor Taste cards go to the host's phone when you sit down, if that's switched on, and are only kept in its memory while the table's open.

Every phone remembers which Poor Taste cards it has shown, as numbers that don't say what the cards were. The host hears them from everyone, and deals whatever nobody has seen first, then whatever was longest ago.

## Far away

There are no accounts. Each phone makes up a secret of its own, and its address on the Tor network is the public key that goes with it, so nobody else can answer there. A code is that address and a token that lets people ask to be friends, which its owner still has to say yes to. After that the two phones share a secret, and prove to each other that they know it on every call (`Knock.kt`).

Friends who are online at the same time find each other by themselves (`Far.kt`). Nobody can be reached while their Ludus is closed, because there's nothing in the middle to wake it. A seat at a table is several connections at once, each by a different way through Tor (`Rope.kt`). Everything goes over the two quickest, whichever copy arrives first counts, and slow ones are swapped for new ones. Over the real network that was quicker in most runs of `RoutesTest`, typically 0.3 to 0.5 seconds there and back, and one that stalls or breaks isn't noticed.

What you call a friend is only kept on your own phone, and never sent. It shows in the menus and not in games.

## How it fits together

- `core`: the rules, the computer players, hosting and encryption. Plain Kotlin, with no Android in it.
  - `Rules` runs one game. `Show` is the table as one player may see it: other people's cards are never sent to your phone.
  - `Host` runs the table and sends everyone a fresh `View` after each change. A phone that drops out only needs the next one to carry on, and a computer minds its cards until then.
  - `Update` passes a newer version across in pieces, and carries on after a dropped connection. `Other`, `Want` and `Piece` in `Message.kt` must never change, because they're how old versions reach new ones.
  - `Rules` keeps a clock for each person it's waiting for. `awaited()` says who they are, and `force()` what happens when they run out of time.
  - An `Emote` says everything about itself, so a phone can show one that it has never heard of. `emotes.txt` has the ones that come with the app.
- `app`: `Stage` is the table, where every card is pulled to its place by a spring. `CardArt` paints the cards (`Grids` does the knitted and pixel ones), `Folk` draws the people, `Effects` makes the mess, and `Feel` does the vibrations and sounds.
- `app/src/main/assets/taste.txt`: the Poor Taste cards, one on each line.

## Build it yourself

    ./gradlew :core:test :app:assembleRelease

GitHub runs the tests for every push. That includes a whole game with somebody far away, on Android, over the real Tor network. To try three phones over a Tor network of their own on this computer, install `tor` and Java 24 or newer, then:

    python3 app/src/test/tor/network.py /tmp/tornet
    LUDUS_TOR_NET=/tmp/tornet LUDUS_TEST_JAVA=/path/to/java ./gradlew :app:testDebugUnitTest

To sign it with a key that stays the same, set `LUDUS_KEYSTORE`, `LUDUS_KEYSTORE_PASSWORD` and `LUDUS_BUILD`, which has to go up each time.

Before a release, add its number and what's changed to `app/src/main/assets/news.txt`, or it won't build. Everybody sees that once, the first time they open Ludus after updating.

## Look at it

`Desk` in the debug build draws whole games on a computer, using the engine behind Android Studio's previews. It needs `layoutlib`, `layoutlib-runtime` and `layoutlib-api` from Google's Maven repository, and `./gradlew :app:deskPath` prints the rest of its classpath. It can also play every game by touch (`touch`).

On a phone with a debug build, `PartyCheck` has three copies of the app host, join, drop out and come back. `--es update some.apk` makes it fetch a newer build from its own files folder instead.  `Watch` plays every game on the real screen.

## Credits

The court cards are by Byron Knoll, in the public domain, from [Vector Playing Cards](https://github.com/notpeter/Vector-Playing-Cards). The fonts are under the SIL Open Font License, which is in `app/src/main/assets/font-licences.txt`.

## Keeping it quick

At 120 Hz there are 8 milliseconds for each frame, so nothing is worked out twice if it can be kept:

- `MainActivity` asks for the screen's fastest rate. `Stage.busy` says when things are moving fast enough to need it, and otherwise the table is drawn 60 times a second.
- `Scene` turns the state of a game into a background: a colour, how heated it is, and what floats about. It only uses what the whole table can see, so nobody's screen gives away a bomb or a joker. `Scenery` draws it in each theme's own way.
- `Kept` holds the backdrop, people, banners and speech bubbles on the graphics chip, and only does them again when they change. Each theme's backdrop has its own pace.
- `Stamps` holds pictures of emotes, and `Halos` holds soft lights and smoke.
- `CardArt` paints cards on another thread. If one isn't ready when it's turned over, its back shows for a moment longer.
- Never set `fontVariationSettings` while drawing. It makes a whole new typeface each time. `Shelf` makes each weight once.

`Desk leak` times a frame and says what it leaves behind, and `Desk grow` plays the same table for minutes on end to see whether it slows down.
