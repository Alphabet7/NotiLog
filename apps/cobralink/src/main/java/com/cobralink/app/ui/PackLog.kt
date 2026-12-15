package com.cobralink.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.ui.theme.CobraColors
import com.prabhjot.core.ui.keepVisibleWhenFocused
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Battery pack log: what every basher with a shelf of LiPos keeps on paper.
 * Cycle count per pack, what charge state each one was left in, and a nudge when a pack has sat
 * full (or empty) long enough to start hurting it.
 */
@Serializable
data class BatteryPack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val cells: Int,
    val capacityMah: Int,
    val cycles: Int = 0,
    val state: String = STATE_STORAGE,          // charged | storage | empty
    val stateSinceMs: Long = System.currentTimeMillis(),
    val lastRunMs: Long? = null,
    val notes: String = "",
) {
    companion object {
        const val STATE_CHARGED = "charged"
        const val STATE_STORAGE = "storage"
        const val STATE_EMPTY = "empty"
    }
}

object PackStore {
    private const val PREFS = "pack_log"
    private const val KEY = "packs_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    /** Bumped on every save so other screens (the Connect card) refresh their summary. */
    val version = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun load(context: Context): List<BatteryPack> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        json.decodeFromString<List<BatteryPack>>(raw)
    }.getOrDefault(emptyList())

    fun save(context: Context, packs: List<BatteryPack>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, json.encodeToString(packs)).apply()
        version.value++
    }

    /** What, if anything, the pack needs from you now. Null = nothing. */
    fun attention(pack: BatteryPack, now: Long = System.currentTimeMillis()): String? {
        val days = TimeUnit.MILLISECONDS.toDays(now - pack.stateSinceMs)
        return when {
            pack.state == BatteryPack.STATE_CHARGED && days >= 2 -> "Full for $days days: discharge to storage (3.85 V/cell)"
            pack.state == BatteryPack.STATE_EMPTY && days >= 1 -> "Empty for ${days}d: charge to storage soon"
            else -> null
        }
    }
}

private fun ago(ms: Long?, now: Long = System.currentTimeMillis()): String {
    if (ms == null) return "never"
    val mins = TimeUnit.MILLISECONDS.toMinutes(now - ms)
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "${mins}m ago"
        mins < 60 * 24 -> "${mins / 60}h ago"
        else -> "${mins / (60 * 24)}d ago"
    }
}

@Composable
fun PackLogPanel() {
    val context = LocalContext.current
    val view = LocalView.current
    var packs by remember { mutableStateOf(PackStore.load(context)) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun update(newList: List<BatteryPack>) {
        packs = newList
        PackStore.save(context, newList)
    }
    fun edit(id: String, change: (BatteryPack) -> BatteryPack) = update(packs.map { if (it.id == id) change(it) else it })

    // Back undoes the most recent thing first: close the add form, then collapse a pack.
    BackHandler(enabled = expandedId != null) { expandedId = null }
    BackHandler(enabled = adding) { adding = false }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
        val needsCare = packs.count { PackStore.attention(it) != null }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (packs.isEmpty()) "No packs yet" else "${packs.size} pack${if (packs.size == 1) "" else "s"} · ${packs.sumOf { it.cycles }} runs logged",
                    color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp
                )
                Text(
                    if (needsCare > 0) "$needsCare need attention" else "Tap Ran it after each run to count cycles",
                    color = if (needsCare > 0) CobraColors.Amber else CobraColors.TextMuted, fontSize = 12.sp
                )
            }
            if (!adding) {
                TextButton(onClick = { CobraHaptics.tick(view); adding = true; expandedId = null }) {
                    Icon(Icons.Default.Add, null, tint = CobraColors.CobraGreen, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add pack", color = CobraColors.CobraGreen, fontWeight = FontWeight.Bold)
                }
            }
        }

        AnimatedVisibility(adding, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            AddPackForm(
                onAdd = { p -> CobraHaptics.tick(view); update(packs + p); adding = false },
                onCancel = { adding = false }
            )
        }

        if (packs.isEmpty() && !adding) {
            PitPanel {
                Text(
                    "Add each LiPo once (name, cells, mAh). Then log runs with one tap and see which packs have sat full or flat too long.",
                    color = CobraColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp
                )
            }
        }

        packs.forEachIndexed { index, pack ->
            key(pack.id) {
                PackRow(
                    pack = pack,
                    shape = groupRowShape(index, packs.size),
                    expanded = expandedId == pack.id,
                    onToggle = { CobraHaptics.tick(view); expandedId = if (expandedId == pack.id) null else pack.id },
                    onRan = {
                        CobraHaptics.switchToggle(view, true)
                        val now = System.currentTimeMillis()
                        edit(pack.id) { it.copy(cycles = it.cycles + 1, lastRunMs = now, state = BatteryPack.STATE_EMPTY, stateSinceMs = now) }
                    },
                    onState = { s ->
                        CobraHaptics.tick(view)
                        edit(pack.id) { if (it.state == s) it else it.copy(state = s, stateSinceMs = System.currentTimeMillis()) }
                    },
                    onCycles = { delta -> CobraHaptics.tick(view); edit(pack.id) { it.copy(cycles = (it.cycles + delta).coerceAtLeast(0)) } },
                    onNotes = { n -> edit(pack.id) { it.copy(notes = n) } },
                    onDelete = { CobraHaptics.boundaryStop(view); expandedId = null; update(packs.filterNot { it.id == pack.id }) },
                )
            }
        }
    }
}

@Composable
private fun PackRow(
    pack: BatteryPack,
    shape: androidx.compose.ui.graphics.Shape,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRan: () -> Unit,
    onState: (String) -> Unit,
    onCycles: (Int) -> Unit,
    onNotes: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val attention = PackStore.attention(pack)
    val stateColor = when (pack.state) {
        BatteryPack.STATE_CHARGED -> CobraColors.StatusGood
        BatteryPack.STATE_EMPTY -> CobraColors.Danger
        else -> CobraColors.InfoBlue
    }
    PitPanel(shape = shape, edge = if (attention != null) CobraColors.Amber else null, padding = 14.dp) {
        Column(Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).springClickable(pressedScale = 0.98f, onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.BatteryChargingFull, null, tint = stateColor, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(pack.name, color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                    Text(
                        "${pack.cells}S · ${pack.capacityMah} mAh · ${pack.cycles} cycle${if (pack.cycles == 1) "" else "s"} · last run ${ago(pack.lastRunMs)}",
                        color = CobraColors.TextMuted, fontSize = 12.sp, maxLines = 1
                    )
                }
                Box(
                    Modifier.clip(CircleShape).background(CobraColors.CobraGreen)
                        .springClickable(pressedScale = 0.9f, onClick = onRan)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) { Text("Ran it", color = CobraColors.OnPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            }
            if (attention != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = CobraColors.Amber, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(attention, color = CobraColors.Amber, fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(BatteryPack.STATE_CHARGED to "Charged", BatteryPack.STATE_STORAGE to "Storage", BatteryPack.STATE_EMPTY to "Empty").forEach { (s, label) ->
                    val sel = pack.state == s
                    Box(
                        Modifier.clip(CircleShape)
                            .background(if (sel) stateColor.copy(alpha = 0.18f) else CobraColors.SurfaceVariant)
                            .springClickable(pressedScale = 0.92f) { onState(s) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) { Text(label, color = if (sel) stateColor else CobraColors.TextSecondary, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium) }
                }
                Spacer(Modifier.weight(1f))
                if (pack.state != BatteryPack.STATE_STORAGE || attention != null) {
                    Text(ago(pack.stateSinceMs), color = CobraColors.TextMuted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
            AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Cycles", color = CobraColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        StepButton("−") { onCycles(-1) }
                        Text("${pack.cycles}", color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 12.dp))
                        StepButton("+") { onCycles(1) }
                    }
                    PackField(value = pack.notes, onChange = onNotes, placeholder = "Notes: puffing, IR, which car…", imeAction = ImeAction.Done)
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Default.DeleteOutline, null, tint = CobraColors.Danger, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete pack", color = CobraColors.Danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(CobraColors.SurfaceVariant).springClickable(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
}

@Composable
private fun PackField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
) {
    val focus = LocalFocusManager.current
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CobraColors.Background).padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        if (value.isEmpty()) Text(placeholder, color = CobraColors.TextMuted, fontSize = 14.sp, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = { onChange(if (number) it.filter(Char::isDigit).take(6) else it.take(200)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = imeAction),
            keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }, onDone = { focus.clearFocus() }),
            textStyle = TextStyle(color = CobraColors.TextPrimary, fontSize = 14.sp),
            cursorBrush = SolidColor(CobraColors.CobraGreen),
            modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused()
        )
    }
}

@Composable
private fun AddPackForm(onAdd: (BatteryPack) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var cells by remember { mutableStateOf("") }
    var mah by remember { mutableStateOf("") }
    val cellsN = cells.toIntOrNull()?.takeIf { it in 1..16 }
    val mahN = mah.toIntOrNull()?.takeIf { it in 100..60000 }
    val ok = name.isNotBlank() && cellsN != null && mahN != null
    PitPanel(edge = CobraColors.CobraGreen) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("New pack", color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            PackField(name, { name = it }, "Name, e.g. Spektrum 4S #2")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PackField(cells, { cells = it }, "Cells (S)", Modifier.weight(1f), number = true)
                PackField(mah, { mah = it }, "mAh", Modifier.weight(1f), number = true, imeAction = ImeAction.Done)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel", color = CobraColors.TextSecondary) }
                TextButton(
                    enabled = ok,
                    onClick = { onAdd(BatteryPack(name = name.trim(), cells = cellsN!!, capacityMah = mahN!!)) }
                ) { Text("Add", color = if (ok) CobraColors.CobraGreen else CobraColors.TextMuted, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

