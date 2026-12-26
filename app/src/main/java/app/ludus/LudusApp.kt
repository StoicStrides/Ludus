package app.ludus

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.ludus.core.Game

@Composable
fun LudusApp(model: LudusModel) {
    Tilt.Watch(model.choices.lively && !stillness)
    var settings by rememberSaveable { mutableStateOf(false) }
    var writing by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var dressing by rememberSaveable { mutableStateOf(false) }
    var emoting by rememberSaveable { mutableStateOf(false) }
    var friends by rememberSaveable { mutableStateOf(false) }
    var rules by rememberSaveable { mutableStateOf<Game?>(null) }
    /** The rules are being shown before a first game, so putting them away starts it. */
    var first by rememberSaveable { mutableStateOf(false) }
    val view = model.view
    val scene = when {
        model.step == Step.ENDED -> "ended"
        model.step == Step.LOOKING || model.step == Step.JOINING -> "looking"
        view?.show != null -> "game"
        view != null -> "lobby"
        writing -> "cards"
        settings -> "settings"
        else -> "home"
    }
    val nearbyToJoin = rememberNearby { model.look() }
    val nearbyToOpen = rememberNearby { model.open(true) }

    when (scene) {
        "home" -> {}
        "cards" -> BackHandler { writing = false }
        "settings" -> BackHandler { settings = false }
        "game" -> BackHandler { leaving = true }
        "lobby" -> BackHandler { if (model.hosting && !model.open && !model.openFar) model.leave() else leaving = true }
        else -> BackHandler { model.leave() }
    }
    LaunchedEffect(scene) { if (scene != "game" && scene != "lobby") leaving = false; if (scene == "game") dressing = false; if (scene != "home") friends = false }

    Box(Modifier.fillMaxSize().background(LocalStyle.current.deep.c())) {
        if (scene != "game") Table()
        AnimatedContent(
            scene, label = "scene",
            transitionSpec = {
                if (stillness) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else (fadeIn(tween(220, 60)) + scaleIn(spring(0.7f, 420f), 0.92f)) togetherWith fadeOut(tween(130))
            },
        ) { now ->
            when (now) {
                "home" -> HomeScreen(model, onSettings = { settings = true }, onRules = { rules = it }, onYou = { dressing = true }, onFriends = { friends = true }, onJoin = nearbyToJoin)
                "settings" -> SettingsScreen(model, onCards = { writing = true }, onYou = { dressing = true }, onEmotes = { emoting = true }) { settings = false }
                "cards" -> CardsScreen(model) { writing = false }
                "looking" -> LookingScreen(model) { dressing = true }
                "ended" -> EndedScreen(model)
                "lobby" -> LobbyScreen(
                    model, onRules = { rules = it }, onYou = { dressing = true }, onFriends = { friends = true }, onOpen = { if (it) nearbyToOpen() else model.open(false) }, onLeave = { if (model.hosting && !model.open && !model.openFar) model.leave() else leaving = true },
                    onStart = { val game = model.view?.game; if (game != null && game !in model.choices.learned) { first = true; rules = game } else model.start() },
                )
                else -> GameScreen(model, onRules = { rules = it }, onEmotes = { emoting = true }, onLeave = { leaving = true })
            }
        }
        if (dressing && scene != "game" && scene != "ended") YouSheet(model) { dressing = false }
        // On top of everything, because it can be opened in the middle of a game.
        if (emoting) { Table(); EmotesScreen(model) { emoting = false } }
        LaunchedEffect(model.farProblem) { if (model.farProblem != null) friends = true }
        if (friends) { Table(); FriendsScreen(model) { friends = false; model.clearProblem() } }
        // People who want to be friends, or to play, can wait until the end of a game.
        if (scene != "game" && scene != "looking") Callers(model, busy = scene == "lobby")
        if (scene == "home" && model.news.isNotEmpty()) NewsSheet(model.news, model::read)
        rules?.let { game -> RulesSheet(game, view?.house ?: model.choices.house, if (first) "Got it. Deal!" else "Got it") { ok -> rules = null; if (first && ok) model.start(); first = false } }
    }

    if (leaving && view != null) {
        val company = view.seats.any { !it.bot && it.key != view.you }
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Title(if (!model.hosting) "Leave the table?" else if (company) "Close the table?" else "Stop this game?", androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp), color = LocalStyle.current.onPanel.c()) },
            text = { Say(if (!model.hosting) "A computer will play your cards. You can come back while the table’s still open." else if (company) "It ends for everyone." else "You’ll lose where you’d got to.", color = LocalStyle.current.onPanel.c()) },
            confirmButton = { Word(if (!model.hosting) "Leave" else if (company) "Close it" else "Stop", color = LocalStyle.current.onPanel.c()) { leaving = false; if (model.hosting && !company && !model.open && !model.openFar && view.show != null) model.lobby() else model.leave() } },
            dismissButton = { Word("Keep playing", color = LocalStyle.current.onPanel.c()) { leaving = false } },
        )
    }
}

/** Asks for what the other phones need, and only then: Android's "Nearby devices" permission, and Bluetooth to be on. */
@Composable
private fun rememberNearby(onReady: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val needed = remember { arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) }
    var refused by remember { mutableStateOf(false) }
    val turnOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) onReady() }
    fun go() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || adapter.isEnabled) onReady() else turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got -> if (got.values.all { it }) go() else refused = true }
    val ink = LocalStyle.current.onPanel.c()
    if (refused) AlertDialog(
        onDismissRequest = { refused = false },
        title = { Title("Ludus needs to find the other phones", androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp), color = ink) },
        text = { Say("Allow “Nearby devices” in Ludus’s permissions. It’s only used to connect the players’ phones to each other.", color = ink) },
        confirmButton = {
            Word("Open settings", color = ink) {
                refused = false
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
        },
        dismissButton = { Word("Not now", color = ink) { refused = false } },
    )
    return { if (needed.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) go() else ask.launch(needed) }
}
