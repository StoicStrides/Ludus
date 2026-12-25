# Ludus

Seven card games for Android, played alone against computers or with up to eight phones round a table.

- **Shithead**, **Riot** (match colours and wreck people), **Cheat**, **Snap** and **President**
- **Short Fuse**: a bomb goes round, and only the phone that's holding it vibrates to say how long is left
- **Poor Taste**: fill in the blank, badly. Has a rude pack, a clean one, and your own cards

Each phone picks its own theme: Classic, Personality, Neon or Pub.

## Private by design

Ludus never asks for the internet permission, so Android itself keeps it offline. Phones connect over Bluetooth, encrypted, the way they do in Quid. Nothing is collected. `gradle/privacy.gradle.kts` stops the build if a library or a permission appears that isn't on its list.

## How it fits together

- `core`: the rules, the computer players, hosting and encryption. Plain Kotlin, with no Android in it.
  - `Rules` runs one game. `Show` is the table as one player may see it: other people's cards are never sent to your phone.
  - `Host` runs the table and sends everyone a fresh `View` after each change. A phone that drops out only needs the next one to carry on, and a computer minds its cards until then.
- `app`: `Stage` is the table, where every card is pulled to its place by a spring. `CardArt` paints the cards, `Effects` makes the mess, and `Feel` does the vibrations and sounds.
- `app/src/main/assets/taste.txt`: the Poor Taste cards, one on each line.

## Build it yourself

    ./gradlew :core:test :app:assembleRelease

To sign it with a key that stays the same, set `LUDUS_KEYSTORE`, `LUDUS_KEYSTORE_PASSWORD` and `LUDUS_BUILD`, which has to go up each time.

## Look at it

`Desk` in the debug build draws whole games on a computer, using the engine behind Android Studio's previews. It needs `layoutlib`, `layoutlib-runtime` and `layoutlib-api` from Google's Maven repository, and `./gradlew :app:deskPath` prints the rest of its classpath. It can also play every game by touch (`touch`).

On a phone with a debug build, `PartyCheck` has three copies of the app host, join, drop out and come back, and `Watch` plays every game on the real screen.

## Credits

The court cards are by Byron Knoll, in the public domain, from [Vector Playing Cards](https://github.com/notpeter/Vector-Playing-Cards). The fonts are under the SIL Open Font License, which is in `app/src/main/assets/font-licences.txt`.
