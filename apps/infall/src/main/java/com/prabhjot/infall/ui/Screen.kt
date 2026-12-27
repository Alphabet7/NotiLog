package com.prabhjot.infall.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.springPress
import com.prabhjot.infall.shop.Edition
import com.prabhjot.infall.shop.Shop
import com.prabhjot.infall.R
import com.prabhjot.infall.engine.Descent
import com.prabhjot.infall.engine.Morsel
import com.prabhjot.infall.engine.Place
import com.prabhjot.infall.engine.Shapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What the interface can ask the app to do. Implemented by the activity. */
interface Host {
    val ui: UiState
    fun go(place: Place)
    fun drag(dx: Float, dy: Float)
    fun pinch(k: Float)
    fun turn(t: Float)
    fun recenter()
    fun throwIn(m: Morsel, x: Float, y: Float, vx: Float?, vy: Float?)
    fun fall()
    fun comeHome()
    /** The rocket: pushes the way you look for as long as it is held. */
    fun burn(on: Boolean)
    fun turnRound()
    fun fallAgain()
    fun hover()
    fun sink(on: Boolean)
    fun rise(on: Boolean)
    fun today()
    fun collide()
    fun openDoor()
    fun film(on: Boolean)
    fun watch(share: Boolean)
    fun stepThrough()
    /** The one meant to frighten: asks first, then goes. */
    fun ask()
    fun deep()
    val shop: Shop
    fun buy()
    fun turnBack(on: Boolean)
    /** Room: 0 the usual size, 1 Earth, 2 Neptune. */
    fun trueSize(what: Int)
    fun wallpaper()
    /** Ends whatever is going on and puts you back outside. */
    fun leave()
    fun eatRoom(on: Boolean)
    fun tick(s: Float = 0.5f)
    fun setHdr(on: Boolean)
    /** Times the old way of drawing against the new one, here and now. */
    fun race()
    fun oldWay(on: Boolean)
    fun askCamera()
    fun save()
}

@Composable
fun InfallScreen(host: Host, picture: @Composable () -> Unit) {
    val ui = host.ui
    var touched by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var shown by remember { mutableStateOf(ui.stayAwake) }
    fun wake() { touched = System.currentTimeMillis(); shown = true }

    // Little pictures of the things you can throw, drawn ahead of time so the tray never opens empty.
    val pics = produceState<Map<Morsel, ImageBitmap>>(emptyMap()) {
        delay(600)
        for (m in Morsel.entries) value = value + (m to withContext(Dispatchers.Default) { Bitmap.createBitmap(Shapes.thumbnail(m, 168), 168, 168, Bitmap.Config.ARGB_8888).asImageBitmap() })
    }

    // The first seconds belong to the picture alone.
    LaunchedEffect(Unit) { delay(2800); wake() }
    // The controls leave after a while so nothing covers the picture; a tap brings them back.
    LaunchedEffect(touched, ui.tray, ui.tune, ui.labels, ui.busy, ui.place, ui.arrived) {
        if (!ui.tray && !ui.tune && !ui.labels && !ui.stayAwake) { delay(if (ui.busy) 5000 else 9000); shown = false }
    }

    // Back undoes the last thing first; from open space it leaves the app.
    BackHandler(ui.place != Place.SPACE) { host.go(Place.SPACE); wake() }
    BackHandler(ui.eating) { host.eatRoom(false); wake() }
    BackHandler(ui.ahead != null && ui.place == Place.SPACE) { host.today(); wake() }
    BackHandler(ui.busy) { host.leave(); wake() }
    BackHandler(ui.asking) { ui.asking = false; ui.tasted = false; host.shop.shelf.note = null; wake() }
    BackHandler(ui.filming != null) { host.film(false); wake() }
    BackHandler(ui.saved != null) { ui.saved = null; wake() }
    BackHandler(ui.labels) { ui.labels = false; wake() }
    BackHandler(ui.tray) { ui.tray = false; wake() }
    BackHandler(ui.tune) { ui.tune = false; wake() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        picture()
        Box(
            Modifier.fillMaxSize().semantics { contentDescription = "Black hole view" }.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = 0f; val start = System.currentTimeMillis(); var many = false
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.changes.size > 1) many = true
                        val pan = e.calculatePan(); val zoom = e.calculateZoom(); val rot = e.calculateRotation()
                        moved += pan.getDistance()
                        if (moved > 18f || many) {
                            if (pan != Offset.Zero) host.drag(pan.x / size.width, pan.y / size.height)
                            if (zoom != 1f) host.pinch(zoom)
                            if (rot != 0f) host.turn(rot * 0.01745f)
                            e.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                        if (e.changes.all { it.changedToUp() || !it.pressed }) break
                    }
                    if (moved <= 18f && !many) {
                        val now = System.currentTimeMillis()
                        if (now - start < 400) {
                            if (ui.tune) ui.tune = false
                            else if (now - ui.lastTap < 320 && !ui.busy) { host.recenter(); wake() }
                            else if (shown && !ui.labels && !ui.tray) shown = false else wake()
                            ui.lastTap = now
                        }
                    }
                }
            },
        )

        if (ui.bare) { if (ui.deep && ui.words) Deep(host); return@Box }
        // nothing else on the screen while you're down there
        if (ui.deep) { Deep(host); ui.problem?.let { Problem(it) }; return@Box }
        if (ui.labels && !ui.busy) Labels(host)
        ui.ghost?.let { Ghost(it) }

        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // news about a new version only while the controls are up, never over the fall
                val calm = shown && !ui.busy && !ui.labels && !ui.tune && !ui.tray
                Box(Modifier.animateContentSize(Motion.smooth()).heightIn(max = if (calm) Dp.Unspecified else 0.dp).clipToBounds()) { Edition.News() }
                AnimatedVisibility((shown || ui.labels || ui.busy || ui.filming != null) && !ui.tune, enter = fadeIn(Motion.smooth()), exit = fadeOut(tween(500))) { TopBar(host) }
                if (ui.panel) Performance(host)
                AnimatedVisibility(ui.riding, enter = fadeIn(tween(900)), exit = fadeOut(tween(300))) { Route(ui) }
                AnimatedVisibility(ui.hovering, enter = fadeIn(tween(900)), exit = fadeOut(tween(300))) { Clocks(ui) }
                Status(host)
            }
            Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).padding(horizontal = 12.dp).padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!ui.tray && !ui.tune && !ui.labels) Caption(ui)
                AnimatedVisibility(ui.tray && !ui.busy, enter = fadeIn(Motion.smooth()) + slideInVertically(Motion.smooth()) { it / 2 }, exit = fadeOut(Motion.snappy()) + slideOutVertically(Motion.smooth()) { it / 2 }) { Tray(host, pics) { wake() } }
                AnimatedVisibility((shown || ui.tray || ui.busy) && !ui.tune && !ui.labels, enter = fadeIn(Motion.smooth()) + slideInVertically(Motion.smooth()) { it / 2 }, exit = fadeOut(tween(500)) + slideOutVertically(tween(500)) { it / 3 }) {
                    // during a ride they fade back but stay under your thumb
                    val dim by animateFloatAsState(if (shown || !ui.busy) 1f else 0.42f, tween(700), label = "dim")
                    Box(Modifier.graphicsLayer { alpha = dim }) {
                        AnimatedContent(if (ui.riding) 1 else if (ui.hovering) 2 else if (ui.crashing) 3 else if (ui.doorway) 4 else 0, transitionSpec = { fadeIn(tween(450, 150)) togetherWith fadeOut(tween(250)) }, contentAlignment = Alignment.BottomCenter, label = "bar") { m ->
                            when (m) { 1 -> RideBar(host) { wake() }; 2 -> HoverBar(host) { wake() }; 3 -> CrashBar(host); 4 -> DoorBar(host) { wake() }; else -> MainBar(host) { wake() } }
                        }
                    }
                }
            }
            AnimatedVisibility(ui.tune, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(Motion.smooth()) { it } + fadeIn(Motion.smooth()), exit = slideOutVertically(Motion.smooth()) { it } + fadeOut(Motion.snappy())) { Tune(host) }
        }
        AnimatedVisibility(ui.asking, enter = fadeIn(tween(700)), exit = fadeOut(tween(300))) { Asking(host) }
        ui.problem?.let { Problem(it) }
    }
}

/** True when large text on a narrow screen leaves no room for the little pictures. */
@Composable
private fun tight() = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 330f

private val pill = RoundedCornerShape(32.dp)
private fun Modifier.glass() = this.clip(pill).background(Deep).border(1.dp, Color(0x22FFFFFF), pill)

@Composable
private fun TopBar(host: Host) {
    val ui = host.ui
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(if (ui.busy) ui.stage else "Infall", Modifier.weight(1f), transitionSpec = { fadeIn(tween(500, 200)) togetherWith fadeOut(tween(300)) }, label = "stage") { Text(it, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp, color = Color(0xE6FFFFFF), maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp)) }
        if (!ui.labels) {
            ui.filming?.let { Text(it, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = Color.White, modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp)) }
            RoundButton(if (ui.filming != null) Glyph.STOP else Glyph.FILM, if (ui.filming != null) "Stop filming" else "Film this", false) { host.film(ui.filming == null) }
        }
        if (!ui.busy) {
            if (!ui.labels) Spacer(Modifier.width(8.dp))
            RoundButton(Glyph.LABELS, "What am I seeing?", ui.labels) { host.tick(); ui.labels = !ui.labels; ui.tray = false }
            Spacer(Modifier.width(8.dp))
            RoundButton(Glyph.TUNE, "Shape the hole", ui.tune) { host.tick(); ui.tune = !ui.tune; ui.tray = false; ui.labels = false }
        }
    }
}

@Composable
private fun RoundButton(g: Glyph, label: String, on: Boolean, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    Box(
        Modifier.springPress(i, 0.88f).size(48.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Deep).border(1.dp, Color(0x22FFFFFF), CircleShape)
            .clickable(i, null, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { GlyphIcon(g, if (on) MaterialTheme.colorScheme.onPrimary else Color.White, 22.dp) }
}

@Composable
private fun MainBar(host: Host, wake: () -> Unit) {
    val ui = host.ui
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AnimatedVisibility(ui.place == Place.ROOM && ui.roomReady, enter = fadeIn(Motion.smooth()) + expandVertically(Motion.smooth()), exit = fadeOut(Motion.snappy()) + shrinkVertically(Motion.smooth())) {
            Action(Glyph.EAT, if (ui.eating) "Put the room back" else "Let it eat the room", ui.eating) { wake(); host.tick(0.8f); host.eatRoom(!ui.eating) }
        }
        AnimatedVisibility(ui.place == Place.SPACE && ui.ahead != null, enter = fadeIn(Motion.smooth()) + expandVertically(Motion.smooth()), exit = fadeOut(Motion.snappy()) + shrinkVertically(Motion.smooth())) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var words by remember { mutableStateOf("") }; ui.ahead?.let { words = it }
                Text("It's $words later out here", color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xA6000000)).padding(horizontal = 18.dp, vertical = 10.dp))
                Action(Glyph.HOVER, "Back to today", false) { wake(); host.tick(0.8f); host.today() }
            }
        }
        Row(Modifier.glass().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tab(Glyph.SPACE, "Space", ui.place == Place.SPACE) { wake(); host.go(Place.SPACE) }
            Tab(Glyph.WINDOW, "Window", ui.place == Place.GLASS) { wake(); host.go(Place.GLASS) }
            Tab(Glyph.ROOM, "Room", ui.place == Place.ROOM) { wake(); host.go(Place.ROOM) }
        }
        Column(Modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(Glyph.FEED, "Feed it", ui.tray, Modifier.weight(1f)) { wake(); host.tick(); ui.tray = !ui.tray; ui.labels = false }
                Action(Glyph.FALL, "Fall in", true, Modifier.weight(1f)) { wake(); host.tick(1f); host.fall() }
            }
            AnimatedVisibility(!ui.tray, enter = fadeIn(Motion.smooth()) + expandVertically(Motion.smooth()), exit = fadeOut(Motion.snappy()) + shrinkVertically(Motion.smooth())) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.place == Place.ROOM) Action(Glyph.DOOR, "Doorway", false, Modifier.weight(1f)) { wake(); host.tick(1f); host.openDoor() }
                    else Action(Glyph.HOVER, "Bend time", false, Modifier.weight(1f)) { wake(); host.tick(1f); host.hover() }
                    Action(Glyph.CRASH, "Collide", false, Modifier.weight(1f)) { wake(); host.tick(1f); host.collide() }
                }
            }
            AnimatedVisibility(!ui.tray && (ui.place != Place.ROOM || ui.roomReady), enter = fadeIn(Motion.smooth()) + expandVertically(Motion.smooth()), exit = fadeOut(Motion.snappy()) + shrinkVertically(Motion.smooth())) {
                Action(Glyph.DEEP, if (ui.place == Place.ROOM) "Don\u2019t look away" else "Face the real one", false, Modifier.fillMaxWidth()) { wake(); host.tick(0.4f); host.ask() }
            }
        }
    }
}

@Composable
private fun Tab(g: Glyph, label: String, on: Boolean, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.springPress(i, 0.94f).height(48.dp).clip(RoundedCornerShape(26.dp)).background(if (on) scheme.secondaryContainer else Color.Transparent)
            .clickable(i, null, onClick = onClick).semantics { selected = on }.padding(horizontal = if (tight()) 12.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val c = if (on) scheme.onSecondaryContainer else Color(0xCCFFFFFF)
        if (!tight()) GlyphIcon(g, c, 20.dp)
        Text(label, color = c, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Action(g: Glyph, label: String, strong: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.springPress(i, 0.93f).height(56.dp).clip(pill).background(if (strong) scheme.primary else Deep).border(1.dp, Color(0x22FFFFFF), pill)
            .clickable(i, null, onClick = onClick).padding(horizontal = if (tight()) 14.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        val c = if (strong) scheme.onPrimary else Color.White
        if (!tight()) GlyphIcon(g, c, 22.dp); Text(label, color = c, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
    }
}

// ---------------------------------------------------------------------------------------- the real one

private val Home_ = Color(0xFFBFD3FF)

/** It says what it is before it starts, how to get out, and in the store's edition what it costs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Asking(host: Host) = Box(Modifier.fillMaxSize().background(Color(0xF2000000)).clickable(remember { MutableInteractionSource() }, null) { }.safeDrawingPadding(), contentAlignment = Alignment.Center) {
    Column(Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        val room = host.ui.place == Place.ROOM
        Text(if (room) "Don\u2019t look away" else if (host.ui.tasted) "That was the start" else "The real one", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        val body = MaterialTheme.typography.bodyLarge; val soft = Color(0xE6FFFFFF)
        if (room) {
            Text("A hole in your room with no light round it. It only moves when you aren\u2019t looking.", style = body, color = soft)
            Text("It\u2019s made to frighten you, and it\u2019s made up. The picture goes black for a moment now and then. Nothing flashes.", style = body, color = soft)
            Text("Stand up, wear headphones, turn the lights low. Mind the furniture.", style = body, color = soft)
        } else if (host.ui.tasted) {
            Text("You\u2019ve only seen it from a distance. Next, half the sky goes out, and the people at home grow old while you listen. Then the engine stops.", style = body, color = soft)
            Text("Nothing jumps out and nothing flashes. The rest takes about four minutes.", style = body, color = soft)
        } else {
            Text("No glowing gas. No music. A black hole that isn\u2019t eating looks like nothing at all, and you\u2019re going to it.", style = body, color = soft)
            Text("It\u2019s made to frighten you. Nothing jumps out and nothing flashes. It takes about five minutes.", style = body, color = soft)
            Text("Dark room, headphones, phone in both hands. Turn around and you\u2019ll see what\u2019s behind you.", style = body, color = soft)
        }
        val shelf = host.shop.shelf
        if (shelf.open) Text("Leave is always at the top, and Back works at any moment.", style = body, color = soft)
        else {
            val pay = shelf.price?.let { "One payment of $it opens" } ?: "One payment opens"
            Text(if (room) "$pay this and the real one, for good. No ads, no account." else (if (host.ui.tasted) "" else "The start is free. ") + "$pay the rest, and Don\u2019t look away too, for good. No ads, no account.", style = body, color = Ember)
            Text("Leave is always at the top, and Back works at any moment.", style = body, color = soft)
        }
        shelf.note?.let { Text(it, style = body, color = Color.White, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Action(Glyph.CLOSE, "Not now", false) { host.tick(); host.ui.asking = false; host.ui.tasted = false; shelf.note = null }
            if (shelf.open) Action(Glyph.DEEP, "Go", true) { host.deep() }
            else {
                if (!room) Action(Glyph.FALL, if (host.ui.tasted) "See the start again" else "See how it starts", false) { host.deep() }
                Action(Glyph.DEEP, if (shelf.busy) "One moment" else "Unlock" + (shelf.price?.let { " for $it" } ?: ""), true) { if (!shelf.busy) host.buy() }
            }
        }
        if (!shelf.open) Text("Already bought it? Restore it", style = MaterialTheme.typography.titleSmall, color = Color(0xCCFFFFFF), modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { host.tick(); host.shop.restore() }.padding(vertical = 14.dp, horizontal = 4.dp))
    }
}

@Composable
private fun Deep(host: Host) {
    val ui = host.ui; val scheme = MaterialTheme.typography
    // breath on the inside of the glass
    Canvas(Modifier.fillMaxSize()) {
        val f = ui.fog; if (f < 0.01f) return@Canvas
        val r = size.maxDimension * 0.42f
        for (x in listOf(0.12f, 0.88f)) { val c = Offset(size.width * x, size.height * 1.02f); drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.115f * f), Color.White.copy(alpha = 0.05f * f), Color.Transparent), c, r), r, c) }
    }
    if (ui.scale > 0.01f && ui.holeR > 0f) Beside(ui)
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (!ui.bare) Box(Modifier.fillMaxWidth()) { Text("Leave", style = scheme.titleMedium, color = Color(0xB3FFFFFF), modifier = Modifier.align(Alignment.CenterStart).clip(pill).border(1.dp, Color(0x33FFFFFF), pill).clickable { host.tick(0.6f); host.leave() }.padding(horizontal = 20.dp, vertical = 12.dp)) }
            AnimatedVisibility(ui.clocks && ui.left == null, enter = fadeIn(tween(1500)), exit = fadeOut(tween(200))) {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("You", style = scheme.titleSmall, color = Color(0x99FFFFFF)); Text(ui.myClock, style = scheme.titleLarge.copy(fontFeatureSettings = "tnum"), color = Color.White) }
                    Column(Modifier.widthIn(min = 170.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text("Home", style = scheme.titleSmall, color = Color(0x99FFFFFF)); Text(ui.homeClock, style = scheme.titleLarge.copy(fontFeatureSettings = "tnum"), color = Home_) }
                }
            }
            AnimatedVisibility(ui.left != null, enter = fadeIn(tween(1600)), exit = fadeOut(tween(60))) {
                var words by remember { mutableStateOf("") }; ui.left?.let { words = it }
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Time left", style = scheme.titleMedium, color = Color(0x99FFFFFF)); Text(words, style = (if (ui.lastSeconds) scheme.displayLarge else scheme.headlineLarge).copy(fontFeatureSettings = "tnum"), color = Color.White, maxLines = 1, softWrap = false, textAlign = TextAlign.Center) }
            }
            AnimatedContent(ui.word to ui.sent, transitionSpec = { fadeIn(tween(900, 200)) togetherWith fadeOut(tween(500)) }, label = "home") { (w, s) ->
                if (w != 0) Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Home, ${s.replaceFirstChar { it.lowercase() }}", style = scheme.titleSmall, color = Home_.copy(alpha = 0.7f))
                    Text(stringResource(w), style = scheme.headlineSmall, color = Home_, textAlign = TextAlign.Center)
                } else Spacer(Modifier.size(1.dp))
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
            AnimatedContent(ui.caption, transitionSpec = { fadeIn(tween(1100, 300)) togetherWith fadeOut(tween(700)) }, label = "words") { c ->
                if (c != 0) Text(stringResource(c), style = scheme.headlineSmall, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().drawBehind { val e = 80.dp.toPx(); val w = 40.dp.toPx(); drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x1F000000), Color(0x5C000000), Color(0x85000000), Color(0x5C000000), Color(0x1F000000), Color.Transparent), -e, size.height + e), Offset(-w, -e), Size(size.width + 2 * w, size.height + 2 * e)) }.padding(horizontal = 6.dp)) else Spacer(Modifier.size(1.dp))
            }
            AnimatedVisibility(ui.canTurn && !ui.bare, enter = fadeIn(tween(2200)), exit = fadeOut(tween(120))) {
                var down by remember { mutableStateOf(false) }; val swell by animateFloatAsState(if (down) 1.05f else 1f, Motion.snappy(), label = "press")
                DisposableEffect(Unit) { onDispose { if (down) host.turnBack(false) } }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Turn back", style = scheme.titleLarge, color = if (down) Color.Black else Color.White, textAlign = TextAlign.Center,
                        modifier = Modifier.graphicsLayer { scaleX = swell; scaleY = swell }.widthIn(min = 230.dp).clip(pill).background(if (down) Color(0xE6FFFFFF) else Color(0x26FFFFFF)).border(1.dp, Color(0x40FFFFFF), pill)
                            .semantics { contentDescription = "Turn back"; role = Role.Button; onClick { down = !down; host.turnBack(down); true } }
                            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); down = true; host.turnBack(true); try { do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed }) } finally { down = false; host.turnBack(false) } } }
                            .padding(horizontal = 34.dp, vertical = 20.dp),
                    )
                    Text(ui.needs, style = scheme.titleMedium.copy(fontFeatureSettings = "tnum"), color = if (ui.trapped) Color.White else Color(0xB3FFFFFF), textAlign = TextAlign.Center)
                }
            }
            AnimatedVisibility(ui.over && !ui.bare, enter = fadeIn(tween(2600)), exit = fadeOut(tween(300))) { Action(Glyph.HOME, "Go home", true) { host.tick(1f); host.leave() } }
        }
    }
}

/** The Solar System, and how far our farthest machine has got, drawn beside the hole at the right size. */
@Composable
private fun Beside(ui: UiState) = Canvas(Modifier.fillMaxSize()) {
    val r = ui.holeR * size.height; val m = r / 5.1f; val a = ui.scale
    val c = Offset(ui.holeX * size.width + r * 1.18f, ui.holeY * size.height + r * 1.10f)
    val sun = (30.07 / Descent.AU).toFloat() * m; val far = (170.0 / Descent.AU).toFloat() * m
    val q = maxOf(far * 1.5f, 20.dp.toPx()); val t = 1.2.dp.toPx(); val dim = Color.White.copy(alpha = 0.55f * a)
    for (k in 0 until 4) { val d = when (k) { 0 -> Offset(1f, 0f); 1 -> Offset(-1f, 0f); 2 -> Offset(0f, 1f); else -> Offset(0f, -1f) }; drawLine(dim, c + d * q, c + d * (q + 9.dp.toPx()), t) }
    drawCircle(Ember.copy(alpha = a), maxOf(sun, 0.75f), c)
    if (ui.ring > 0.01f) drawCircle(Color.White.copy(alpha = 0.9f * a * ui.ring), far, c, style = Stroke(t))
}

// ---------------------------------------------------------------------------------------- the ride

/** One of the three under your thumb: a round button with its name below it. [hold] is told when a finger goes down and up. */
@Composable
private fun Under(g: Glyph, label: String, big: Boolean, hot: Float = 0f, hold: ((Boolean) -> Unit)? = null, onClick: () -> Unit = {}) {
    val i = remember { MutableInteractionSource() }
    var down by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val size = if (big) 92.dp else 62.dp
    val swell by animateFloatAsState(if (down) 1.10f else 1f, Motion.snappy(), label = "press")
    val act by rememberUpdatedState(hold)
    DisposableEffect(Unit) { onDispose { if (down) act?.invoke(false) } }
    Column(Modifier.width(if (tight()) 98.dp else 112.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            (if (hold == null) Modifier.springPress(i, 0.88f) else Modifier.graphicsLayer { scaleX = swell; scaleY = swell }).size(size)
                .drawBehind { if (hot > 0.01f) drawCircle(Brush.radialGradient(listOf(Ember.copy(alpha = 0.75f * hot), Color.Transparent), radius = this.size.width * (0.55f + 0.45f * hot)), radius = this.size.width * (0.55f + 0.45f * hot)) }
                .clip(CircleShape).background(if (big) scheme.primary else Deep).border(1.dp, Color(0x33FFFFFF), CircleShape)
                .then(
                    if (hold == null) Modifier.clickable(i, null, onClick = onClick).semantics { contentDescription = label }
                    else Modifier.semantics { contentDescription = label; role = Role.Button; onClick { down = !down; hold(down); true } }.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown().consume(); down = true; act?.invoke(true)
                            try { do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed }) } finally { down = false; act?.invoke(false) }
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(g, if (big) scheme.onPrimary else Color.White, if (big) 38.dp else 26.dp) }
        Text(label, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x73000000)).padding(horizontal = 9.dp, vertical = 2.dp))
    }
}

@Composable
private fun RideBar(host: Host, wake: () -> Unit) {
    val ui = host.ui
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedVisibility(ui.arrived, enter = fadeIn(Motion.smooth()) + expandVertically(Motion.smooth()), exit = fadeOut(Motion.snappy()) + shrinkVertically(Motion.smooth())) {
            Action(Glyph.AGAIN, "Fall into this one", true) { wake(); host.tick(1f); host.fallAgain() }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Under(Glyph.AROUND, if (tight()) "Turn" else "Look back", false) { wake(); host.tick(0.7f); host.turnRound() }
            Under(Glyph.BURN, "Burn", true, ui.heat, hold = { host.burn(it); wake() })
            Under(Glyph.HOME, if (tight()) "Home" else "Pull me out", false) { host.tick(0.8f); host.leave() }
        }
    }
}

@Composable
private fun HoverBar(host: Host, wake: () -> Unit) {
    val ui = host.ui
    Row(verticalAlignment = Alignment.Bottom) {
        Under(Glyph.RISE, if (tight()) "Slower" else "Slow down", false, hold = { host.rise(it); wake() })
        Under(Glyph.SINK, "Sink", true, ui.heat, hold = { host.sink(it); wake() })
        Under(Glyph.HOME, "Come up", false) { host.tick(0.8f); host.leave() }
    }
}

@Composable
private fun CrashBar(host: Host) = Action(Glyph.CLOSE, "Stop", false) { host.tick(0.8f); host.leave() }

@Composable
private fun DoorBar(host: Host, wake: () -> Unit) {
    val ui = host.ui
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!ui.away) Action(Glyph.CLOSE, "Close it", false) { host.tick(0.8f); host.leave() }
        Action(Glyph.DOOR, if (ui.away) "Go home" else "Step through", !ui.gliding) { wake(); host.tick(1f); host.stepThrough() }
    }
}

/** The way through the hole, drawn as a thread: in past two horizons to the ring, then up into a new universe or on through. */
@Composable
private fun Route(ui: UiState) {
    val at by animateFloatAsState(ui.along, tween(180), label = "along")
    Canvas(Modifier.padding(horizontal = 26.dp).fillMaxWidth().widthIn(max = 420.dp).height(46.dp).semantics { contentDescription = "Your way through the hole" }) {
        val w = size.width; val h = size.height; val y = h * 0.5f; val up = h * 0.14f; val low = h * 0.86f
        fun p(x: Float, yy: Float) = Offset(x * w, yy)
        // one path to the ring, two after it
        val home = p(0.02f, y); val hor = p(0.27f, y); val inn = p(0.50f, y); val ring = p(0.64f, y)
        val u1 = p(0.74f, up); val u2 = p(0.85f, up); val u3 = p(0.98f, up); val d1 = p(0.76f, low); val d2 = p(0.98f, low)
        fun mix(a: Offset, b: Offset, k: Float) = Offset(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k)
        fun spot(v: Float) = when { v < 1f -> mix(home, hor, v); v < 2f -> mix(hor, inn, v - 1); v < 2.5f -> mix(inn, ring, (v - 2) * 2); v < 3f -> mix(ring, u1, (v - 2.5f) * 2); v < 4f -> mix(u1, u2, v - 3); v < 5f -> mix(u2, u3, v - 4); v < 5.3f -> mix(ring, d1, (v - 5) / 0.3f); else -> mix(d1, d2, ((v - 5.3f) / 0.7f).coerceIn(0f, 1f)) }
        val dim = Color(0x59FFFFFF); val t = 2.dp.toPx()
        for ((a, b) in listOf(home to hor, hor to inn, inn to ring, ring to u1, u1 to u2, u2 to u3, ring to d1, d1 to d2)) drawLine(dim, a, b, t, StrokeCap.Round)
        val lit = Ember
        val stops = if (at >= 5f) listOf(0f, 1f, 2f, 2.5f) + (if (at > 5.3f) listOf(5.3f) else emptyList()) else listOf(0f, 1f, 2f, 2.5f, 3f, 4f).filter { it < at }
        val pts = stops.map { if (it == 5.3f) d1 else spot(it) } + spot(at)
        for (k in 1 until pts.size) drawLine(lit, pts[k - 1], pts[k], t * 1.3f, StrokeCap.Round)
        for (o in listOf(hor, inn, u1, u2)) { drawCircle(Color.Black, 5.dp.toPx(), o); drawCircle(Color(0xB3FFFFFF), 4.5.dp.toPx(), o, style = Stroke(1.6.dp.toPx())) }
        drawOval(Color.Black, Offset(ring.x - 9.dp.toPx(), ring.y - 5.dp.toPx()), Size(18.dp.toPx(), 10.dp.toPx())); drawOval(Color.White, Offset(ring.x - 8.dp.toPx(), ring.y - 4.dp.toPx()), Size(16.dp.toPx(), 8.dp.toPx()), style = Stroke(1.8.dp.toPx()))
        val me = spot(at); drawCircle(Brush.radialGradient(listOf(Ember, Color.Transparent), me, 13.dp.toPx()), 13.dp.toPx(), me); drawCircle(Color.White, 4.dp.toPx(), me)
    }
}

/** Your clock and home's, side by side. */
@Composable
private fun Clocks(ui: UiState) = Column(
    Modifier.padding(horizontal = 14.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xB30B0D12)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(26.dp)).padding(horizontal = 20.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column { Text("You", style = MaterialTheme.typography.titleSmall, color = Color(0xCCFFFFFF)); Text(ui.myClock, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = Color.White, maxLines = 1) }
        Box(Modifier.width(1.dp).height(40.dp).background(Color(0x33FFFFFF)))
        Column(Modifier.widthIn(min = 150.dp)) { Text("Everyone else", style = MaterialTheme.typography.titleSmall, color = Color(0xCCFFFFFF)); Text(ui.homeClock, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = Ember, maxLines = 1) }
    }
    if (ui.rate.isNotEmpty()) Text(ui.rate, style = MaterialTheme.typography.bodyMedium, color = Color(0xE6FFFFFF), textAlign = TextAlign.Center)
}

@Composable
private fun Caption(ui: UiState) {
    AnimatedContent(ui.caption, Modifier.padding(start = 12.dp, end = 12.dp).widthIn(max = 460.dp), transitionSpec = { fadeIn(tween(700, 250)) togetherWith fadeOut(tween(450)) }, label = "caption") { c ->
        if (c != 0) Text(
            stringResource(c), textAlign = TextAlign.Center, color = Color.White, style = MaterialTheme.typography.titleMedium, lineHeight = 26.sp,
            modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0x99000000)).padding(horizontal = 20.dp, vertical = 14.dp),
        ) else Spacer(Modifier.size(1.dp))
    }
}

@Composable
private fun Status(host: Host) {
    val ui = host.ui
    val text = when {
        ui.saved != null -> "Saved to your gallery, without the buttons"
        ui.busy && !(ui.crashing && ui.place == Place.ROOM) -> null
        ui.place == Place.ROOM && !ui.cameraAllowed -> if (ui.cameraBlocked) "The camera is switched off for Infall. You can allow it under Permissions." else "Your room needs the camera. Nothing it sees leaves the phone."
        ui.place == Place.ROOM && ui.roomNote != null -> ui.roomNote
        ui.hint != null -> ui.hint
        else -> null
    }
    AnimatedContent(text, transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(300)) }, label = "status") { t ->
        if (t != null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp, start = 20.dp, end = 20.dp)) {
            Text(t, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xA6000000)).padding(horizontal = 18.dp, vertical = 10.dp))
            if (ui.saved != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(Glyph.PLAY, "Watch", true) { host.watch(false) }
                Action(Glyph.SHARE, "Share", false) { host.watch(true) }
            }
            else if (ui.place == Place.ROOM && !ui.cameraAllowed) Action(Glyph.ROOM, if (ui.cameraBlocked) "Open settings" else "Allow the camera", true) { host.askCamera() }
        } else Spacer(Modifier.size(1.dp))
    }
}

// ---------------------------------------------------------------------------------------- feeding

@Composable
private fun Tray(host: Host, drawn: State<Map<Morsel, ImageBitmap>>, wake: () -> Unit) {
    val pics by drawn
    Column(Modifier.clip(RoundedCornerShape(28.dp)).background(Deep).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(28.dp)).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Flick something up at it, or tap to drop it in", style = MaterialTheme.typography.bodyMedium, color = Color(0xCCFFFFFF), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 16.dp))
        if (host.ui.ledger.isNotEmpty()) Text(host.ui.ledger, style = MaterialTheme.typography.bodyMedium, color = Ember, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(Morsel.entries.toList()) { m ->
                var root by remember { mutableStateOf(Offset.Zero) }
                Column(
                    Modifier.widthIn(min = 92.dp).clip(RoundedCornerShape(20.dp)).onGloballyPositioned { root = it.positionInRoot() }.semantics(mergeDescendants = true) { contentDescription = m.title; onClick { host.throwIn(m, 0.5f, 0.3f, null, null); wake(); true } }
                        .pointerInput(m) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                val sw = host.ui.viewW.toFloat().coerceAtLeast(1f); val sh = host.ui.viewH.toFloat().coerceAtLeast(1f)
                                val v = VelocityTracker(); v.addPosition(down.uptimeMillis, root + down.position)
                                val slop = awaitVerticalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
                                if (slop != null) {
                                    host.tick(0.7f); host.ui.ghost = GhostState(pics[m], root + slop.position)
                                    var at = root + slop.position
                                    val ok = drag(slop.id) { c -> at = root + c.position; v.addPosition(c.uptimeMillis, at); host.ui.ghost = GhostState(pics[m], at); c.consume() }
                                    host.ui.ghost = null
                                    if (ok || at.y < root.y - 40) { val vel = v.calculateVelocity(); host.throwIn(m, (at.x / sw).coerceIn(0f, 1f), 1 - (at.y / sh).coerceIn(0f, 1f), vel.x / sh, -vel.y / sh); wake() }
                                } else if (currentEvent.changes.all { !it.pressed } && currentEvent.changes.none { it.isConsumed }) {
                                    // it leaves from just above the tray, where you can watch it go
                                    host.throwIn(m, ((root.x + size.width / 2) / sw).coerceIn(0.05f, 0.95f), (1 - root.y / sh + 0.05f).coerceIn(0.16f, 0.6f), null, null); wake()
                                }
                            }
                        }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val p = pics[m]
                    if (p != null) Image(p, null, Modifier.size(72.dp)) else Spacer(Modifier.size(72.dp))
                    Text(m.title, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                }
            }
        }
    }
}

class GhostState(val pic: androidx.compose.ui.graphics.ImageBitmap?, val at: Offset)

@Composable
private fun Ghost(g: GhostState) { val d = LocalDensity.current; val half = with(d) { 48.dp.toPx() }; g.pic?.let { Image(it, null, Modifier.offset { IntOffset((g.at.x - half).roundToInt(), (g.at.y - half * 1.8f).roundToInt()) }.size(96.dp)) } }

// ---------------------------------------------------------------------------------------- shaping

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tune(host: Host) {
    val ui = host.ui; val c = ui.controls
    val scroll = rememberScrollState()
    ui.revision      // the values below live in plain fields; this redraws them after a change
    fun touch() { ui.revision++; host.save() }
    Column(
        Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(32.dp)).background(Deep).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(32.dp))
            .heightIn(max = 430.dp).verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Shape the hole", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)); RoundButton(Glyph.CLOSE, "Close", false) { ui.tune = false } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            Chip("Ember") { host.tick(); c.spin = 0.90; c.temp = 5200.0; c.disc = 16.0; c.gas = 1.0; touch() }
            Chip("Quasar") { host.tick(); c.spin = 0.98; c.temp = 24000.0; c.disc = 20.0; c.gas = 1.0; touch() }
            Chip("Bare") { host.tick(); c.gas = 0.0; touch() }
            Chip("Still") { host.tick(); c.spin = 0.0; c.temp = 4300.0; c.disc = 18.0; c.gas = 0.9; touch() }
        }
        Dial(host, "Spin", "${(c.spin * 100).roundToInt()}% of the limit", if (c.spin < 0.05) "Not spinning. The shadow is a perfect circle and the gas has to keep its distance" else "It drags space around with it, so the gas orbits closer and one side of the shadow goes flat", (c.spin / 0.995).toFloat()) { c.spin = it * 0.995 }
        Dial(host, "Heat of the disc", "${(c.temp / 100).roundToInt() * 100} K", when { c.temp < 4500 -> "Ember red"; c.temp < 7500 -> "Like the surface of the Sun"; c.temp < 14000 -> "White-hot"; else -> "Blue, like a feeding quasar" }, (kotlin.math.ln(c.temp / 2600.0) / kotlin.math.ln(30000 / 2600.0)).toFloat()) { c.temp = 2600.0 * Math.pow(30000 / 2600.0, it.toDouble()) }
        Dial(host, "Size of the disc", "${"%.1f".format(c.disc / 5.2)}× the shadow", "How far out the glowing gas reaches", ((c.disc - 8) / 28).toFloat()) { c.disc = 8.0 + it * 28 }
        Dial(host, "Gas", "${(c.gas * 100).roundToInt()}%", if (c.gas < 0.02) "Nothing glows. Only bent starlight gives it away" else "How thick the glowing gas is", (c.gas / 2).toFloat()) { c.gas = it * 2.0 }
        Dial(host, "Pace of time", "${"%.1f".format(c.pace / 14)}×", "How fast everything orbits", ((c.pace - 2) / 38).toFloat()) { c.pace = 2.0 + it * 38 }
        if (ui.place == Place.ROOM) {
            Dial(host, "Size in the room", "${"%.0f".format(c.massScale * 21)} cm across", "The dark part. Pinch does the same", ((c.massScale - 0.35) / 2.65).toFloat()) { c.massScale = 0.35 + it * 2.65 }
            Text("True sizes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Earth") { host.trueSize(1) }; Chip("Neptune") { host.trueSize(2) }; Chip("As it was") { host.trueSize(0) } }
            Text("What each would be if you squeezed it until light couldn\u2019t leave", style = MaterialTheme.typography.bodyMedium, color = Color(0xB3FFFFFF))
            Dial(host, "Room light", "${(c.dim * 100).roundToInt()}%", "Darker rooms show its glow on the walls", ((c.dim - 0.1) / 0.9).toFloat()) { c.dim = 0.1 + it * 0.9 }
        }
        Toggle("Sound", "Made live from what's happening", c.sound) { host.tick(); c.sound = it; touch() }
        Toggle("Vibration", null, c.haptics) { c.haptics = it; host.tick(); touch() }
        if (ui.hdrPossible) Toggle("Brighter than white", "Lets the disc use the screen's full brightness", ui.hdr) { host.tick(); host.setHdr(it); touch() }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { host.tick(); host.wallpaper() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Use it as your wallpaper", style = MaterialTheme.typography.titleSmall); Text("It comes a little closer every day", style = MaterialTheme.typography.bodyMedium, color = Color(0xB3FFFFFF)) }
            GlyphIcon(Glyph.WINDOW, Color(0xCCFFFFFF), 24.dp)
        }
        Toggle("Show performance", "How fast it runs, and the old way against the new", ui.panel) { host.tick(); ui.panel = it; touch() }
        Text("Picture detail", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Auto" to null, "Cooler" to 0.40f, "Sharp" to 0.74f, "Full" to 1f).forEach { (n, v) -> Chip(n, ui.detail == v) { host.tick(); ui.detail = v; touch() } } }
        Text(
            "Light paths: Kerr's equations, solved for every pixel.\n${Edition.SKY}\nInside: the paths you fall along are real solutions, both horizons, the ring and the way out included. Most physicists expect a real hole to be wrecked in there, so nobody could make the trip. What the other universes look like is made up.\nBend time: the clocks are exact. The picture of the sky is magnified and dimmed so you can look at it.\nCollide: the spiral and the ringing follow Einstein's equations. The light is bent by both holes, close to right until the last turn. The ripples are drawn many billions of times too strong.\nThe real one: the picture, the speeds and the time left are what Einstein's equations give for forty billion Suns. The engine and the voices are made up, and the film runs faster than life until the last ten seconds. The low note is B flat, the note of the sound waves round the black hole in the Perseus galaxies, raised many octaves.\nDon't look away: made up from start to end.\nDoorway: a wormhole from Einstein's equations, with its light paths worked out exactly. Holding one open would take a kind of matter nobody has ever found. The places behind it are made up.",
            style = MaterialTheme.typography.bodySmall, color = Color(0x99FFFFFF), modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
        )
        val small = MaterialTheme.typography.bodySmall; val faint = Color(0x99FFFFFF); val under = TextLinkStyles(SpanStyle(color = Color(0xCCFFFFFF), textDecoration = TextDecoration.Underline))
        Text(buildAnnotatedString {
            append("Privacy: ${Edition.PRIVACY}\nThis application runs on ")
            withLink(LinkAnnotation.Url("https://play.google.com/store/apps/details?id=com.google.ar.core", under)) { append("Google Play Services for AR") }
            append(" (ARCore), which is provided by Google and governed by the "); withLink(LinkAnnotation.Url("https://policies.google.com/privacy", under)) { append("Google Privacy Policy") }
            append(".\nBuilt with Kotlin, Jetpack Compose and AndroidX, under the Apache License 2.0.")
        }, style = small, color = faint, modifier = Modifier.padding(bottom = 10.dp))
    }
}

@Composable
private fun Dial(host: Host, name: String, value: String, note: String, at: Float, set: (Float) -> Unit) {
    var x by remember(name) { mutableFloatStateOf(at.coerceIn(0f, 1f)) }
    var step by remember(name) { mutableStateOf((at * 24).roundToInt()) }
    LaunchedEffect(at) { x = at.coerceIn(0f, 1f) }
    Column(Modifier.padding(top = 6.dp)) {
        Row { Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f)); Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
        Slider(x, { x = it; set(it); host.ui.revision++; val s = (it * 24).roundToInt(); if (s != step) { step = s; host.tick(0.25f) } }, onValueChangeFinished = { host.save() }, modifier = Modifier.semantics { contentDescription = name })
        Text(note, style = MaterialTheme.typography.bodyMedium, color = Color(0xB3FFFFFF))
    }
}

@Composable
private fun Toggle(name: String, note: String?, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { set(!on) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleSmall); if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = Color(0xB3FFFFFF)) }
    Switch(on, set)
}

@Composable
private fun Chip(label: String, on: Boolean = false, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    Text(label, maxLines = 1, softWrap = false, color = if (on) MaterialTheme.colorScheme.onPrimary else Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.springPress(i, 0.92f).clip(RoundedCornerShape(18.dp)).background(if (on) MaterialTheme.colorScheme.primary else Color(0xFF232833)).clickable(i, null, onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp))
}

// ---------------------------------------------------------------------------------------- reading

/** How fast it runs, in words you can compare: now, and the old way against the new one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Performance(host: Host) {
    val ui = host.ui; val num = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
    Column(
        Modifier.padding(horizontal = 14.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xD90B0D12)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 12.dp).semantics { contentDescription = "Performance" },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${ui.fps} fps", style = num, color = Color.White, maxLines = 1)
            Text(ui.frameMs, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = Ember, maxLines = 1)
        }
        Text(ui.rays, style = MaterialTheme.typography.bodyMedium, color = Color(0xE6FFFFFF))
        for (l in ui.laps) Column(Modifier.padding(top = 4.dp)) {
            Text(l.where, style = MaterialTheme.typography.titleSmall, color = Color(0xCCFFFFFF))
            Text("Bending light: ${ms(l.lightOld)} before, ${ms(l.lightNew)} now", style = MaterialTheme.typography.bodyMedium, color = Color.White)
            Text("Whole frame: ${ms(l.frameOld)} before, ${ms(l.frameNew)} now", style = MaterialTheme.typography.bodyMedium, color = Color.White)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            if (!ui.doorway) {
                Chip(if (ui.racing) "Timing" else "Time old and new", ui.racing) { host.race() }
                Chip("Old way", ui.oldWay) { host.oldWay(!ui.oldWay) }
            }
        }
        if (!ui.busy) Text(ui.numbers, style = MaterialTheme.typography.bodySmall, color = Color(0x99FFFFFF), modifier = Modifier.padding(top = 2.dp))
    }
}
private fun ms(x: Double) = if (x < 9.95) "%.1f ms".format(x) else "%.0f ms".format(x)

private class Mark(val along: Float, val across: Float, val title: String, val text: String)
private val marks = listOf(
    Mark(0.0f, 0.0f, "The shadow", "Light that goes in here never comes out."),
    Mark(1.55f, 0.35f, "The far side of the disc", "It's behind the hole. Bent light lifts it into view."),
    Mark(0.35f, -1.75f, "The bright side", "This gas is racing towards you, so its light piles up."),
    Mark(-0.75f, 0.78f, "The photon ring", "Light that circled the hole before it left."),
    Mark(-2.3f, -0.5f, "The sky, twice", "Every star behind it shows up on both sides."),
)

@Composable
private fun BoxScope.Labels(host: Host) {
    val ui = host.ui
    if (ui.holeR <= 0f) return
    val h = ui.viewH.toFloat(); val w = ui.viewW.toFloat(); val r = (ui.holeR * h).coerceIn(w * 0.05f, w * 0.42f)
    val cx = ui.holeX * w; val cy = ui.holeY * h
    val ax = ui.axisX; val ay = -ui.axisY      // the spin axis on screen, y down
    val wide = w > h
    val spots = marks.map { m -> Offset((cx + r * (m.along * ax - m.across * ay)).coerceIn(w * 0.05f, w * 0.95f), cy + r * (m.along * ay + m.across * ax)) }
    // Each label gets a box clear of the hole: above and below it on a tall screen, left and right on a wide one.
    val order = marks.indices.sortedBy { if (wide) spots[it].x else spots[it].y }
    val boxW = if (wide) w * 0.25f else w * 0.54f
    fun corner(k: Int) = if (wide) Offset(if (k < 3) w * 0.04f else w * 0.71f, h * (if (k < 3) 0.22f + 0.24f * k else 0.32f + 0.28f * (k - 3)))
        else Offset(if (k % 2 == 0) w * 0.04f else w * 0.42f, h * floatArrayOf(0.115f, 0.215f, 0.67f, 0.775f, 0.88f)[k])
    val rows = if (wide) { val (l, rr) = order.take(3) to order.drop(3); l.sortedBy { spots[it].y } + rr.sortedBy { spots[it].y } } else order
    Canvas(Modifier.fillMaxSize()) {
        rows.forEachIndexed { k, i ->
            val p = spots[i]; val c = corner(k); val from = Offset(c.x + boxW * (if (wide) 0.5f else if (k % 2 == 0) 0.6f else 0.4f), c.y + 30.dp.toPx())
            drawLine(Color(0xAAFFFFFF), from, p, 1.4.dp.toPx())
            drawCircle(Color.White, 4.dp.toPx(), p); drawCircle(Color(0x55FFFFFF), 9.dp.toPx(), p)
        }
    }
    val density = LocalDensity.current
    rows.forEachIndexed { k, i ->
        val m = marks[i]; val c = corner(k)
        Column(
            Modifier.offset { IntOffset(c.x.roundToInt(), c.y.roundToInt()) }.width(with(density) { boxW.toDp() })
                .clip(RoundedCornerShape(18.dp)).background(Color(0xE60B0D12)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 9.dp),
        ) { Text(m.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); Text(m.text, style = MaterialTheme.typography.bodyMedium, color = Color.White) }
    }
}

@Composable
private fun BoxScope.Problem(text: String) = Column(
    Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(28.dp)).background(Brush.verticalGradient(listOf(Color(0xFF1A1D26), Color(0xFF0B0D12)))).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text("The picture stopped", style = MaterialTheme.typography.titleLarge, color = Color.White)
    Text("Infall needs the graphics chip and couldn't use it the way it wanted. The line below says why.", color = Color(0xCCFFFFFF), style = MaterialTheme.typography.bodyMedium)
    Text(text.take(700), color = Ember, style = MaterialTheme.typography.bodySmall)
}
