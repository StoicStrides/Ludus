package app.ludus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ludus.core.Far
import app.ludus.core.Friend
import app.ludus.core.Game

private fun title(game: String) = Game.entries.firstOrNull { it.name == game }?.title ?: "a new game"

/** What a friend's doing, in as few words as possible. Empty if this phone can't tell, because it isn't online itself. */
private fun doing(pal: Pal, online: Boolean): String {
    val here = pal.here
    return when {
        pal.friend.refused -> "They said no"
        pal.stranger && pal.friend.waiting -> "That code doesn’t work any more"
        pal.stranger -> "You’re not on their list any more"
        pal.friend.waiting -> "Waiting for them to say yes"
        !online -> ""
        !pal.online -> "Not online"
        here == null || here.game.isEmpty() -> "Online"
        here.playing -> "Playing ${title(here.game)}"
        here.open -> "Setting up ${title(here.game)}"
        else -> "At a table"
    }
}

/** Your friends, how they're getting on, and how to find more of them. */
@Composable
fun FriendsScreen(model: LudusModel, onBack: () -> Unit) {
    val f = model.friends
    val ink = LocalStyle.current.onPanel.c()
    var adding by rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    Page("Friends", "Done", onBack) {
        model.farProblem?.let { Panel { Say(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = ink, bold = true) } }
        Panel(gap = 4.dp) {
            Flip("Go online", when {
                !f.online -> "To play with friends who are somewhere else. Tables nearby don’t need it"
                f.percent < 100 -> "Connecting… ${f.percent}%"
                else -> "Friends who are online too can see you"
            }, f.online, enabled = !model.openFar) { f.go(it); model.clearProblem() }
            if (f.online || model.choices.stay) Flip("Every time I open Ludus", "So that friends can invite you without telling you first", model.choices.stay) { model.choose(model.choices.copy(stay = it)) }
        }
        if (model.choices.name.isBlank()) Panel {
            Say("What should they call you?", color = ink, bold = true)
            Field(model.choices.name, "Your name in games") { model.rename(it) }
        }
        if (f.list.isNotEmpty()) Panel(gap = 2.dp) {
            Title("Your friends", 19.sp, color = ink)
            for (pal in f.list) Row(model, pal)
        }
        Panel {
            Title(if (f.list.isEmpty()) "Nobody here yet" else "Add someone", 19.sp, color = ink)
            Say("Send them your code. Once they’ve put it into their Ludus, you’ll be asked whether to let them in. One code does for the whole family.", color = ink)
            val context = LocalContext.current
            Push("Send my code", Modifier.fillMaxWidth()) { f.go(true); share(context, f.code) }
            Push("I’ve been sent a code", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp) { adding = true }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                var copied by remember { mutableStateOf(false) }
                Word(if (copied) "Copied" else "Copy my code", color = ink) { copied = true; copy(context, f.code) }
                var fresh by remember { mutableStateOf(false) }
                Word(if (fresh) "Old codes are off" else "Make a new code", color = ink) { fresh = true; copied = false; f.far.renew() }
            }
        }
    }
    if (adding) AddSheet(model) { adding = false }
}

/** One friend. Tapping them shows who they really are, which is only ever written here. */
@Composable
private fun Row(model: LudusModel, pal: Pal) {
    val f = model.friends
    val ink = LocalStyle.current.onPanel.c()
    var open by rememberSaveable(pal.key) { mutableStateOf(false) }
    var naming by rememberSaveable(pal.key) { mutableStateOf(false) }
    var sure by remember(open) { mutableStateOf(false) }
    val real = pal.friend.real
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClickLabel = if (open) "Show less" else "Show who they are", role = Role.Button) { Feel.tap(); open = !open; naming = open && real.isEmpty() }
                .semantics { stateDescription = if (open) "open" else "closed" }.padding(vertical = 4.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Avatar(pal.friend.guise, 50.dp, mood = if (pal.online) Mood.HAPPY else Mood.SLEEPY, live = pal.online)
            Column(Modifier.weight(1f)) {
                Say(pal.name, size = 18.sp, color = ink, bold = true)
                if (open && real.isNotEmpty() && real != pal.name) Say(real, size = 15.sp, color = ink)
                doing(pal, f.online).let { if (it.isNotEmpty()) Say(it, size = 14.sp, color = ink.copy(alpha = 0.75f)) }
            }
            Act(model, pal)
        }
        if (open) {
            if (naming) {
                Field(real, "Their real name") { f.far.rename(pal.key, it.take(40)) }
                Say("Only you can see it, and never in a game.", Modifier.padding(top = 4.dp), 14.sp, ink.copy(alpha = 0.75f))
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Word(if (naming) "Done" else if (real.isEmpty()) "Add their real name" else "Change their real name", color = ink) { naming = !naming }
                Word(if (sure) "Tap again to remove" else "Remove", color = ink) { if (sure) f.far.remove(pal.key) else sure = true }
            }
        }
    }
}

/** The one thing that you'd want to do about a friend right now. */
@Composable
private fun Act(model: LudusModel, pal: Pal) {
    val ink = LocalStyle.current.onPanel.c()
    val here = model.view != null
    when {
        pal.friend.waiting || pal.stranger -> {}
        !here && pal.here?.open == true -> Push("Join", size = 16.sp, tall = 44.dp) { model.visit(pal.friend) }
        here && !model.hosting -> {}
        pal.key in model.seated -> Say("Here", size = 15.sp, color = ink, bold = true)
        pal.invited -> Say(if (pal.online) "Invited" else "Will be asked", size = 15.sp, color = ink, bold = true)
        else -> Push("Invite", kind = Kind.QUIET, size = 16.sp, tall = 44.dp, says = "Invite ${pal.friend.name.ifEmpty { "them" }} to play") { model.invite(pal) }
    }
}

/** In the lobby, next to the switch for phones nearby. */
@Composable
fun FarPanel(model: LudusModel, onFriends: () -> Unit) {
    val f = model.friends
    val ink = LocalStyle.current.onPanel.c()
    Panel(gap = 4.dp) {
        Flip("Let friends join from far away", when {
            !model.openFar -> "Over the internet, straight to their phones"
            f.percent < 100 -> "Connecting… ${f.percent}%"
            else -> "Invite them here, or they can tap Join in Friends"
        }, model.openFar) { model.openFar(it) }
        if (model.openFar) {
            val ready = f.list.filter { !it.friend.waiting }
            for (pal in ready) Row(model, pal)
            if (ready.isEmpty()) Say("There’s nobody on your list yet.", color = ink)
            Word("Add someone", color = ink, onClick = onFriends)
        }
    }
}

/** For asking somebody else to come, in the middle of a game. This is on the table, so nobody's real name is here. */
@Composable
fun InviteSheet(model: LudusModel, onDone: () -> Unit) {
    val f = model.friends
    val ink = LocalStyle.current.onPanel.c()
    Sheet("Invite a friend", onBack = onDone) {
        Say("They can watch until this game’s over, then they’re in the next one.", color = ink)
        if (!f.online) Say("Inviting somebody takes this phone online.", size = 14.sp, color = ink.copy(alpha = 0.75f))
        else if (f.percent < 100) Say("Connecting… ${f.percent}%", size = 14.sp, color = ink.copy(alpha = 0.75f))
        for (pal in f.list.filter { !it.friend.waiting }) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Avatar(pal.friend.guise, 50.dp, mood = if (pal.online) Mood.HAPPY else Mood.SLEEPY, live = pal.online)
            Column(Modifier.weight(1f)) {
                Say(pal.friend.name.ifEmpty { "Somebody new" }, size = 18.sp, color = ink, bold = true)
                doing(pal, f.online).let { if (it.isNotEmpty()) Say(it, size = 14.sp, color = ink.copy(alpha = 0.75f)) }
            }
            Act(model, pal)
        }
        Push("Back to the game", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp, onClick = onDone)
    }
}

/** On the way to a friend's table. */
@Composable
fun OnTheWay(model: LudusModel, friend: Friend) {
    val f = model.friends
    val ink = LocalStyle.current.onPanel.c()
    Panel {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Avatar(friend.guise, 74.dp)
            Column(Modifier.weight(1f)) {
                Title(if (f.percent < 100) "Going online… ${f.percent}%" else "Knocking on the door…", 21.sp, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, ink)
                Say("It can take a minute, because it goes a long way round to stay private.", size = 15.sp, color = ink)
            }
        }
    }
    if (model.updater.state == Updater.State.READY) UpdatePanel(model)
}

/** Somebody at the door: a new friend, or an old one with a table. */
@Composable
fun Callers(model: LudusModel, busy: Boolean) {
    val f = model.friends
    val asked = f.requests.firstOrNull()
    val invite = f.invite
    if (asked != null) NewFriend(model, asked)
    else if (invite != null && !busy) Sheet("${invite.from.name} wants you to play", onBack = f::decline) {
        val ink = LocalStyle.current.onPanel.c()
        val pal = f.list.firstOrNull { it.key == invite.from.key }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Avatar(invite.from.guise, 84.dp)
            Column(Modifier.weight(1f)) {
                Title(title(pal?.here?.game?.ifEmpty { null } ?: invite.game), 24.sp, color = ink)
                pal?.here?.people?.let { Say(if (it == 1) "Just them so far" else "$it at the table", color = ink) }
            }
        }
        Push("Join", Modifier.fillMaxWidth()) { model.visit(invite.from) }
        Push("Not now", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp, onClick = f::decline)
    }
}

@Composable
private fun NewFriend(model: LudusModel, asked: Far.Request) {
    val f = model.friends
    val ink = LocalStyle.current.onPanel.c()
    var real by rememberSaveable(asked.key) { mutableStateOf(f.far.friends.firstOrNull { it.key == asked.key }?.real.orEmpty()) }
    LaunchedEffect(asked.key) { Feel.arrive() }
    // Going back isn't an answer, so there's no way to give one by accident.
    Sheet("${asked.name} wants to be friends", onBack = {}) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Avatar(asked.guise, 84.dp)
            Say("They’ve got your code. Say yes if you know who this is.", Modifier.weight(1f), color = ink)
        }
        Field(real, "Their real name") { real = it.take(40) }
        Say("Only you can see it, and never in a game. It’s so you know who’s who if they change their name.", size = 14.sp, color = ink.copy(alpha = 0.75f))
        Push("Yes, let them in", Modifier.fillMaxWidth()) { f.far.answer(asked.key, true, real) }
        Push("No", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp) { f.far.answer(asked.key, false) }
    }
}

@Composable
private fun AddSheet(model: LudusModel, onDone: () -> Unit) {
    val f = model.friends
    val ink = LocalStyle.current.onPanel.c()
    val context = LocalContext.current
    var code by rememberSaveable { mutableStateOf("") }
    var real by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf<String?>(null) }
    Sheet("Add a friend", onBack = onDone) {
        Say("Copy the whole message with their code in it, then paste it here.", color = ink)
        Field(code, "Their code") { code = it; wrong = null }
        if (code.isBlank()) Push("Paste it", Modifier.fillMaxWidth()) {
            code = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().take(2_000)
            wrong = if (code.isBlank()) "There’s nothing to paste yet." else null
        }
        Field(real, "Their real name") { real = it.take(40) }
        Say("Only you can see it, and never in a game.", size = 14.sp, color = ink.copy(alpha = 0.75f))
        wrong?.let { Say(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = ink, bold = true) }
        if (code.isNotBlank()) Push("Ask to be friends", Modifier.fillMaxWidth()) {
            when (f.far.add(code, real)) {
                Far.Added.ASKED -> { f.go(true); onDone() }
                Far.Added.OWN -> wrong = "That’s your own code. It’s theirs that goes here."
                Far.Added.ALREADY -> wrong = "You’re friends already."
                Far.Added.UNREADABLE -> wrong = "There’s no whole code in that. Copy their message again, all of it."
            }
            if (wrong != null) Feel.nope()
        }
        Push("Cancel", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp, onClick = onDone)
    }
}

/** Something to answer, in front of everything else. */
@Composable
private fun Sheet(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding().imePadding().padding(16.dp), Alignment.Center) {
        Panel(Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
            Title(title, 24.sp, Modifier.semantics { heading() }, LocalStyle.current.onPanel.c())
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { content() }
        }
    }
}

private fun copy(context: Context, code: String) { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Ludus code", code)) }

private fun share(context: Context, code: String) {
    val text = "Let’s play Ludus together! Copy this whole message, then in Ludus tap Friends, then “I’ve been sent a code”.\n\n$code"
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
}
