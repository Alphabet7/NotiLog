package com.cobralink.app.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.ble.CastlePackets
import com.cobralink.app.decoder.CobraSettingsDecoder
import com.cobralink.app.decoder.DecodedSetting
import com.cobralink.app.decoder.QuickTunePreset
import com.cobralink.app.decoder.SettingDiff
import com.cobralink.app.decoder.SettingEditKind
import com.cobralink.app.ui.theme.CobraColors
import kotlin.math.roundToInt
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.widthIn

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: CobraLinkViewModel) {
    val groups by viewModel.decodedSettings.collectAsState()
    val rawBytes by viewModel.rawSettingsBytes.collectAsState()
    val pendingChanges by viewModel.pendingChanges.collectAsState()
    val isPreviewMode by viewModel.isSettingsPreviewMode.collectAsState()
    val matched by viewModel.matchedController.collectAsState()
    val fwId by viewModel.firmwareId.collectAsState()
    val connState by viewModel.connectionState.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val busyMsg by viewModel.busyMessage.collectAsState()
    val savedProfiles by viewModel.savedProfiles.collectAsState()
    val curvesLoaded = viewModel.draftCurveBytes.collectAsState().value != null
    val writeBlocked by viewModel.writeBlockedReason.collectAsState()
    val listState = rememberLazyListState()
    val view = LocalView.current
    val totalModifiedCount = remember(groups) {
        groups.sumOf { g -> g.settings.count { it.isModifiedFromDefault || it.isStagedEdit } }
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var modifiedOnly by remember { mutableStateOf(false) }
    var showRawHex by remember { mutableStateOf(false) }
    var editingSetting by remember { mutableStateOf<DecodedSetting?>(null) }
    var showWriteConfirmDialog by remember { mutableStateOf(false) }
    var showProfilesSheet by remember { mutableStateOf(false) }

    val categories = remember(groups) { listOf("All") + groups.map { it.name } }

    val filteredGroups = remember(groups, searchQuery, selectedCategory, modifiedOnly) {
        groups
            .filter { selectedCategory == "All" || it.name == selectedCategory }
            .mapNotNull { g ->
                val items = g.settings.filter { s ->
                    val matchesSearch = searchQuery.isBlank() ||
                        s.title.contains(searchQuery, ignoreCase = true) ||
                        s.displayValue.contains(searchQuery, ignoreCase = true)
                    val matchesMod = !modifiedOnly || s.isModifiedFromDefault || s.isStagedEdit
                    matchesSearch && matchesMod
                }
                if (items.isNotEmpty()) g.copy(settings = items) else null
            }
    }

    // Back: undo the most recent thing first (handlers declared later win).
    val pageActive = LocalPageBackEnabled.current
    BackHandler(enabled = pageActive && showRawHex) { showRawHex = false }
    BackHandler(enabled = pageActive && (modifiedOnly || selectedCategory != "All")) {
        modifiedOnly = false
        selectedCategory = "All"
    }
    BackHandler(enabled = pageActive && searchQuery.isNotEmpty()) { searchQuery = "" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CobraColors.Background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            val hasSettingEdits = pendingChanges.isNotEmpty()
            val canApplySettings = hasSettingEdits && !isBusy && !isPreviewMode && connState == BleConnectionState.READY && writeBlocked == null

            // Header: which ESC this is, then quiet icon actions.
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = matched?.controller?.name ?: "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        color = CobraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            isPreviewMode -> "Factory defaults preview, not read from an ESC"
                            fwId != null -> "Firmware ${matched?.firmware?.version ?: "?"} · read from your ESC"
                            else -> "Not connected"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CobraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (rawBytes != null) {
                    IconButton(onClick = { CobraHaptics.click(view); showProfilesSheet = true }) {
                        Icon(
                            Icons.Default.Bookmarks,
                            contentDescription = "Tuning profiles",
                            tint = if (savedProfiles.isNotEmpty()) CobraColors.Primary else CobraColors.TextSecondary
                        )
                    }
                    IconButton(onClick = { CobraHaptics.tick(view); showRawHex = !showRawHex }) {
                        Icon(
                            Icons.Default.Code,
                            contentDescription = if (showRawHex) "Hide raw memory" else "Show raw memory",
                            tint = if (showRawHex) CobraColors.Primary else CobraColors.TextSecondary
                        )
                    }
                }
                IconButton(
                    onClick = { CobraHaptics.click(view); viewModel.refreshSettings() },
                    enabled = connState == BleConnectionState.READY && !isBusy
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Read settings again", tint = CobraColors.TextSecondary)
                }
            }

            if (isBusy && busyMsg != null) {
                Spacer(Modifier.height(10.dp))
                PitPanel(edge = CobraColors.Primary, padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CobraColors.Primary)
                        Spacer(Modifier.width(12.dp))
                        Text(busyMsg!!, style = MaterialTheme.typography.bodyMedium, color = CobraColors.TextPrimary)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            EscSafetyPanel(viewModel, showBlocked = groups.isNotEmpty() && !isPreviewMode, showLoad = rawBytes != null && !isPreviewMode)

            if (groups.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("No ESC settings loaded yet", color = CobraColors.TextSecondary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Connect to your Cobra 5HV on the Connect tab, or preview defaults below.",
                        color = CobraColors.TextMuted,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(onClick = { viewModel.loadDemoCobra5HvSettings() }) {
                        Text("Load Cobra 5HV default preview", color = CobraColors.CobraGreen)
                    }
                }
            } else {

            Spacer(Modifier.height(8.dp))

            // Search
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(Pit.ControlShape)
                    .background(CobraColors.SurfaceVariant)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = CobraColors.TextMuted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Find a setting — cutoff, brake, timing…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = CobraColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = CobraColors.TextPrimary),
                        cursorBrush = SolidColor(CobraColors.Primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search", tint = CobraColors.TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Filters: category, edited-only, and the defaults shortcut at the end
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (cat in categories) {
                    SettingsPill(
                        label = cat,
                        selected = selectedCategory == cat,
                        accent = CobraColors.Primary,
                        onClick = { selectedCategory = cat }
                    )
                }
                SettingsPill(
                    label = "Changed from default ($totalModifiedCount)",
                    selected = modifiedOnly,
                    accent = CobraColors.Primary,
                    onClick = { modifiedOnly = !modifiedOnly }
                )
                SettingsPill(
                    label = "Stage factory defaults",
                    selected = false,
                    accent = CobraColors.Amber,
                    onClick = { viewModel.stageFactoryDefaults() }
                )
            }

            // Optional Raw EEPROM Hex Panel
            if (showRawHex && rawBytes != null) {
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.SurfaceDeep, RoundedCornerShape(14.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "EEPROM (${rawBytes!!.size}B · MA=0${if (pendingChanges.isNotEmpty()) " · STAGED" else ""})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = CobraColors.CobraGreen
                    )
                    Spacer(Modifier.height(4.dp))
                    val dump = buildString {
                        val b = rawBytes!!
                        var off = 0
                        while (off < b.size) {
                            append("%02X: ".format(off))
                            append(CastlePackets.toHex(b.copyOfRange(off, minOf(off + 8, b.size)), 8))
                            if (off + 8 < b.size) append('\n')
                            off += 8
                        }
                    }
                    Text(
                        text = dump,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = CobraColors.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                for (group in filteredGroups) {
                    item(key = "hdr_${group.name}") {
                        PitSectionTitle(group.name, modifier = Modifier.padding(top = 10.dp))
                    }
                    itemsIndexed(group.settings, key = { _, it -> "${group.name}_${it.id}_${it.address}" }) { idx, setting ->
                        Box(modifier = Modifier.animateItem()) {
                            SettingCard(
                                setting = setting,
                                enabled = !isBusy,
                                shape = groupRowShape(idx, group.settings.size),
                                onEdit = {
                                    CobraHaptics.click(view)
                                    editingSetting = setting
                                }
                            )
                        }
                    }
                }
            }

            // The write bar: only exists while there is something to write.
            AnimatedVisibility(
                visible = hasSettingEdits,
                enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(Pit.PanelShape)
                        .background(CobraColors.Surface)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${pendingChanges.size} change${if (pendingChanges.size == 1) "" else "s"} staged",
                            style = MaterialTheme.typography.titleMedium,
                            color = CobraColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { CobraHaptics.reject(view); viewModel.discardDraftChanges() }, enabled = !isBusy) {
                            Text("Discard", color = CobraColors.TextSecondary)
                        }
                        TextButton(onClick = { showWriteConfirmDialog = true }) {
                            Text("Review", color = CobraColors.Primary)
                        }
                    }
                    if (isPreviewMode) {
                        Text(
                            "This is a preview. Connect to your ESC to write these values.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CobraColors.TextSecondary
                        )
                    } else {
                        HoldToWriteButton(
                            label = "Hold to write to ${matched?.controller?.name ?: "ESC"}",
                            enabled = canApplySettings,
                            onConfirmed = { viewModel.commitStagedSettingsToEsc() }
                        )
                    }
                }
            }
            } // End of else (groups.isNotEmpty())
            // End of Settings content
        }
    }

    // Setting Editor Modal Bottom Sheet
    val activeEdit = editingSetting
    if (activeEdit != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { editingSetting = null },
            sheetState = sheetState,
            containerColor = CobraColors.Surface
        ) {
            SettingEditorSheetContent(
                setting = activeEdit,
                onApply = { newRaw ->
                    viewModel.stageSettingChange(activeEdit, newRaw)
                    editingSetting = null
                },
                onDismiss = { editingSetting = null }
            )
        }
    }

    // Pre-Write Diff Confirmation Dialog
    if (showWriteConfirmDialog && pendingChanges.isNotEmpty()) {
        WriteConfirmDialog(
            controllerName = matched?.controller?.name ?: "Cobra 5HV",
            diffs = pendingChanges,
            onDismiss = { showWriteConfirmDialog = false },
            onConfirmWrite = {
                showWriteConfirmDialog = false
                viewModel.commitStagedSettingsToEsc()
            }
        )
    }

    // Saved Tuning Profiles Bottom Sheet
    if (showProfilesSheet) {
        val context = LocalContext.current
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var newProfileName by remember { mutableStateOf("") }
        val importLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                try {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    if (!text.isNullOrBlank()) {
                        viewModel.importProfileFromJson(text)
                    } else {
                        viewModel.postBanner("Selected file was empty")
                    }
                } catch (e: Exception) {
                    viewModel.postBanner("Could not read file: ${e.message}")
                }
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showProfilesSheet = false },
            sheetState = sheetState,
            containerColor = CobraColors.Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Saved tuning profiles",
                        color = CobraColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp, fontFamily = com.cobralink.app.ui.theme.CobraFonts.Condensed
                    )
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, tint = CobraColors.InfoBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Import .json", color = CobraColors.InfoBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    text = if (curvesLoaded) {
                        "Saving includes both 40B Settings AND your 1536B Curves. Loading preserves your radio Tx calibration."
                    } else {
                        "Saving 40B Settings (open the Curves tab first if you want to bundle curves too). Loading always preserves radio Tx calibration."
                    },
                    color = if (curvesLoaded) CobraColors.CobraGreen else CobraColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 15.sp
                )
                // 1-Tap Quick Tunes (stages diffs safely for review before Apply)
                Text(
                    text = "QUICK TUNES (1-TAP STAGE)",
                    color = CobraColors.CobraGreen,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (qt in QuickTunePreset.entries) {
                        Column(
                            modifier = Modifier
                                .width(156.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(CobraColors.SurfaceVariant)
                                .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                                .clickable(enabled = rawBytes != null) {
                                    CobraHaptics.confirm(view)
                                    viewModel.applyQuickTunePreset(qt)
                                    showProfilesSheet = false
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(qt.label, color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            Spacer(Modifier.height(2.dp))
                            Text(qt.subtitle, color = CobraColors.TextSecondary, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2)
                        }
                    }
                }

                HorizontalDivider(color = CobraColors.Border)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        placeholder = { Text("Profile name (e.g. 8S speed run)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CobraColors.CobraGreen,
                            unfocusedBorderColor = CobraColors.Border,
                            focusedTextColor = CobraColors.TextPrimary,
                            unfocusedTextColor = CobraColors.TextPrimary
                        )
                    )
                    Button(
                        onClick = {
                            viewModel.saveCurrentAsProfile(newProfileName)
                            newProfileName = ""
                        },
                        enabled = rawBytes != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CobraColors.CobraGreen,
                            contentColor = CobraColors.OnPrimary
                        )
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                }

                HorizontalDivider(color = CobraColors.Border)

                if (savedProfiles.isEmpty()) {
                    Text(
                        text = "No profiles saved yet — name your current setup above and tap Save.",
                        color = CobraColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (prof in savedProfiles) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(CobraColors.SurfaceVariant, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = prof.name,
                                        color = CobraColors.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    if (prof.summary.isNotBlank()) {
                                        Text(
                                            text = prof.summary,
                                            color = CobraColors.CobraGreen,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Text(
                                        text = "${prof.controllerName}${if (prof.firmwareId.isNotBlank()) " · ${prof.firmwareId}" else ""}",
                                        color = CobraColors.TextMuted,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        CobraHaptics.confirm(view)
                                        viewModel.stageProfileToEditor(prof)
                                        showProfilesSheet = false
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("Load", color = CobraColors.CobraGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                IconButton(
                                    onClick = {
                                        CobraHaptics.click(view)
                                        runCatching {
                                            val file = viewModel.exportProfileToCacheFile(prof)
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/json"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                putExtra(Intent.EXTRA_SUBJECT, "CobraLink Tune: ${prof.name}")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Share Tune Profile"))
                                        }.onFailure {
                                            viewModel.postBanner("Share failed: ${it.message}")
                                        }
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Share,
                                        contentDescription = "Share profile",
                                        tint = CobraColors.InfoBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        CobraHaptics.reject(view)
                                        viewModel.deleteProfile(prof)
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Delete profile",
                                        tint = CobraColors.Danger,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(if (selected) accent.copy(alpha = 0.18f) else CobraColors.Surface)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) accent else CobraColors.TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun SettingCard(
    setting: DecodedSetting,
    enabled: Boolean,
    shape: androidx.compose.ui.graphics.Shape = Pit.PanelShape,
    onEdit: () -> Unit
) {
    var expandedReadOnly by remember(setting.id) { mutableStateOf(false) }
    val staged = setting.isStagedEdit
    val valueColor = when {
        staged -> CobraColors.Amber
        else -> CobraColors.TextPrimary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CobraColors.Surface)
            .then(
                if (staged) Modifier.drawBehind { drawRect(CobraColors.Amber, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) }
                else Modifier
            )
            .clickable(enabled = enabled) {
                if (setting.isEditable) onEdit() else expandedReadOnly = !expandedReadOnly
            }
            .heightIn(min = 64.dp)
            .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (setting.isModifiedFromDefault && !staged) {
                        // Changed from the factory default: a small magenta dot, not a badge.
                        Box(Modifier.size(7.dp).clip(CircleShape).background(CobraColors.Primary))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = setting.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = CobraColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (staged && setting.baselineDisplayValue != null) {
                    Text(
                        text = "On ESC now: ${setting.baselineDisplayValue}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CobraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = setting.displayValue,
                style = MaterialTheme.typography.titleMedium,
                color = valueColor,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp)
            )
            Icon(
                imageVector = when {
                    setting.isEditable -> Icons.Default.ChevronRight
                    expandedReadOnly -> Icons.Default.ExpandLess
                    else -> Icons.Default.Lock
                },
                contentDescription = if (setting.isEditable) "Edit ${setting.title}" else "Read-only",
                tint = CobraColors.TextMuted,
                modifier = Modifier.size(if (setting.isEditable) 22.dp else 16.dp)
            )
        }

        if (!setting.isEditable && expandedReadOnly) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Set by calibrating with your radio, so CobraLink doesn't change it (memory address ${setting.address}: ${setting.rawHex}).",
                style = MaterialTheme.typography.bodySmall,
                color = CobraColors.TextSecondary
            )
        }
    }
}

@Composable
private fun SettingEditorSheetContent(
    setting: DecodedSetting,
    onApply: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
    ) {
        Text(
            text = setting.title,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp, fontFamily = com.cobralink.app.ui.theme.CobraFonts.Condensed,
            color = CobraColors.TextPrimary
        )
        Text(
            text = buildString {
                append(setting.categoryName)
                setting.defaultValue?.let { append(" · Default: $it") }
            },
            fontSize = 12.sp,
            color = CobraColors.TextSecondary
        )
        if (setting.helpText.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = setting.helpText,
                fontSize = 12.sp,
                color = CobraColors.TextSecondary,
                lineHeight = 16.sp
            )
        }
        val proTip = remember(setting.title) { tuningProTipForSetting(setting.title) }
        if (proTip != null) {
            Spacer(Modifier.height(8.dp))
            SettingProTipBox(tip = proTip)
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = CobraColors.Border)
        Spacer(Modifier.height(10.dp))

        when (setting.editKind) {
            SettingEditKind.OPTION_LIST -> {
                val optView = LocalView.current
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (opt in setting.options) {
                        val selected = opt.value == setting.rawInt
                        val recommended = isRecommendedSettingOption(setting.title, opt.label, opt.isDefault)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selected) CobraColors.CobraGreenDark.copy(alpha = 0.45f) else Color.Transparent,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    CobraHaptics.confirm(optView)
                                    onApply(opt.value)
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    CobraHaptics.confirm(optView)
                                    onApply(opt.value)
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = CobraColors.CobraGreen,
                                    unselectedColor = CobraColors.TextMuted
                                )
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = opt.label,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) CobraColors.CobraGreen else CobraColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (recommended) {
                                    Row(
                                        modifier = Modifier
                                            .background(CobraColors.AmberDark.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                                            .border(0.75.dp, CobraColors.Amber.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = "Recommended",
                                            tint = CobraColors.Amber,
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Text(
                                            text = "REC",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = CobraColors.Amber,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                if (opt.isDefault) {
                                    Text(
                                        text = "Default",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = CobraColors.TextMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .background(CobraColors.SurfaceVariant, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SettingEditKind.NUMERIC_PRESET_SLIDER -> {
                val sorted = remember(setting.options) { setting.options.sortedBy { it.value } }
                val minVal = sorted.first().value
                val maxVal = sorted.last().value
                var candidate by remember(setting.id, setting.rawInt) {
                    mutableIntStateOf(setting.rawInt.coerceIn(minVal, maxVal))
                }
                val previewText = remember(candidate, setting) {
                    CobraSettingsDecoder.formatCandidateValue(setting, candidate)
                }

                // Live value display
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = previewText,
                        fontSize = 22.sp, fontFamily = com.cobralink.app.ui.theme.CobraFonts.Condensed,
                        fontWeight = FontWeight.ExtraBold,
                        color = CobraColors.CobraGreen
                    )
                    Text(
                        text = "raw=$candidate (0x%02X)".format(candidate),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = CobraColors.TextMuted
                    )
                }

                Spacer(Modifier.height(6.dp))

                val sliderView = LocalView.current
                Slider(
                    value = candidate.toFloat(),
                    onValueChange = { raw ->
                        val next = raw.roundToInt().coerceIn(minVal, maxVal)
                        if (next != candidate) {
                            val frac = if (maxVal > minVal) {
                                (next - minVal).toFloat() / (maxVal - minVal).toFloat()
                            } else 0.5f
                            CobraHaptics.sliderDetent(sliderView, frac)
                            candidate = next
                        }
                    },
                    valueRange = minVal.toFloat()..maxVal.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = CobraColors.CobraGreen,
                        activeTrackColor = CobraColors.CobraGreen,
                        inactiveTrackColor = CobraColors.SurfaceVariant
                    )
                )

                Spacer(Modifier.height(4.dp))
                Text("Presets", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CobraColors.TextMuted)
                Spacer(Modifier.height(6.dp))

                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (opt in sorted) {
                        val isSel = candidate == opt.value
                        val isRec = isRecommendedSettingOption(setting.title, opt.label, opt.isDefault)
                        FilterChip(
                            selected = isSel,
                            onClick = { candidate = opt.value },
                            leadingIcon = if (isRec) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = "Recommended",
                                        tint = CobraColors.Amber,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            } else null,
                            label = {
                                Text(
                                    text = opt.label,
                                    fontSize = 12.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CobraColors.CobraGreenDark,
                                selectedLabelColor = CobraColors.CobraGreen
                            )
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                SheetActionButtons(
                    onCancel = onDismiss,
                    onApply = { onApply(candidate) }
                )
            }

            SettingEditKind.MOTOR_TYPE_533 -> {
                val sliderView = LocalView.current
                val baseModes = remember(setting.options) {
                    setting.options.filter { it.value in 0..127 }
                }
                var selectedBase by remember(setting.id, setting.rawInt) {
                    mutableIntStateOf(setting.rawInt and 0x7F)
                }
                var sensorLostWarning by remember(setting.id, setting.rawInt) {
                    mutableStateOf((setting.rawInt and 0x80) != 0)
                }
                val warningAllowed = selectedBase != 2 // Brushed Reversing has no hall sensors

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (opt in baseModes) {
                        val sel = selectedBase == opt.value
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (sel) CobraColors.CobraGreenDark.copy(alpha = 0.45f) else Color.Transparent,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    selectedBase = opt.value
                                    if (opt.value == 2) sensorLostWarning = false
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = sel,
                                onClick = {
                                    selectedBase = opt.value
                                    if (opt.value == 2) sensorLostWarning = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = CobraColors.CobraGreen)
                            )
                            Text(
                                text = opt.label,
                                fontSize = 14.sp,
                                color = if (sel) CobraColors.CobraGreen else CobraColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = CobraColors.Border)
                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable sensor lost warning",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (warningAllowed) CobraColors.TextPrimary else CobraColors.TextMuted
                            )
                            Text(
                                text = "Alerts if motor hall sensor wire disconnects",
                                fontSize = 12.sp,
                                color = CobraColors.TextMuted
                            )
                        }
                        Switch(
                            checked = sensorLostWarning && warningAllowed,
                            onCheckedChange = {
                                CobraHaptics.switchToggle(sliderView, it)
                                sensorLostWarning = it
                            },
                            enabled = warningAllowed,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = CobraColors.OnPrimary,
                                checkedTrackColor = CobraColors.CobraGreen
                            )
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                SheetActionButtons(
                    onCancel = onDismiss,
                    onApply = {
                        val combined = (selectedBase and 0x7F) or (if (sensorLostWarning && warningAllowed) 0x80 else 0)
                        onApply(combined)
                    }
                )
            }

            SettingEditKind.BITMASK_105, SettingEditKind.DATA_LOG_MASK_534 -> {
                val maskOpts = remember(setting.options) {
                    setting.options.filter { it.value in 1..0xFFFF }
                }
                val knownMask = remember(maskOpts) {
                    maskOpts.fold(0) { acc, o -> acc or o.value }
                }
                var mask by remember(setting.id, setting.rawInt) {
                    mutableIntStateOf(setting.rawInt)
                }

                if (setting.editKind == SettingEditKind.DATA_LOG_MASK_534) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { mask = (mask and knownMask.inv()) or knownMask },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Enable All (${maskOpts.size})", fontSize = 12.sp, color = CobraColors.CobraGreen)
                        }
                        OutlinedButton(
                            onClick = { mask = mask and knownMask.inv() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Disable all", fontSize = 12.sp, color = CobraColors.TextSecondary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                val bitmaskView = LocalView.current
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    for (opt in maskOpts) {
                        val checked = (mask and opt.value) == opt.value
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    CobraHaptics.switchToggle(bitmaskView, !checked)
                                    mask = if (checked) mask and opt.value.inv() else mask or opt.value
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    CobraHaptics.switchToggle(bitmaskView, isChecked)
                                    mask = if (isChecked) mask or opt.value else mask and opt.value.inv()
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = CobraColors.CobraGreen,
                                    checkmarkColor = CobraColors.OnPrimary,
                                    uncheckedColor = CobraColors.TextMuted
                                )
                            )
                            Text(
                                text = opt.label,
                                fontSize = 14.sp,
                                color = if (checked) CobraColors.TextPrimary else CobraColors.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                SheetActionButtons(
                    onCancel = onDismiss,
                    onApply = { onApply(mask) }
                )
            }

            SettingEditKind.READ_ONLY_CALIBRATION -> {
                Text("This calibration value is read-only.", color = CobraColors.TextSecondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SheetActionButtons(
    onCancel: () -> Unit,
    onApply: () -> Unit
) {
    val view = LocalView.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = {
                CobraHaptics.click(view)
                onCancel()
            },
            modifier = Modifier.weight(1f)
        ) {
            Text("Cancel", color = CobraColors.TextSecondary)
        }
        Button(
            onClick = {
                CobraHaptics.confirm(view)
                onApply()
            },
            modifier = Modifier.weight(1.2f),
            colors = ButtonDefaults.buttonColors(
                containerColor = CobraColors.CobraGreen,
                contentColor = CobraColors.OnPrimary
            )
        ) {
            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("Stage change", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WriteConfirmDialog(
    controllerName: String,
    diffs: List<SettingDiff>,
    onDismiss: () -> Unit,
    onConfirmWrite: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CobraColors.Surface,
        title = {
            Text(
                text = "${diffs.size} change${if (diffs.size == 1) "" else "s"} for your $controllerName",
                style = MaterialTheme.typography.headlineSmall,
                color = CobraColors.TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                diffs.forEachIndexed { i, d ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(groupRowShape(i, diffs.size))
                            .background(CobraColors.SurfaceVariant)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(d.title, style = MaterialTheme.typography.bodyMedium, color = CobraColors.TextPrimary, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(d.oldDisplay, style = MaterialTheme.typography.labelMedium, color = CobraColors.TextMuted, textDecoration = TextDecoration.LineThrough)
                            Text(d.newDisplay, style = MaterialTheme.typography.titleSmall, color = CobraColors.Amber)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Before writing, CobraLink saves what's on the ESC to Downloads/CobraLink. After writing it reads every byte back; if anything doesn't match, it puts your old settings back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CobraColors.TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                HoldToWriteButton(label = "Hold to write", enabled = true, onConfirmed = onConfirmWrite)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = CobraColors.TextSecondary)
            }
        }
    )
}

private fun isRecommendedSettingOption(
    settingTitle: String,
    optionLabel: String,
    isDefault: Boolean
): Boolean {
    val title = settingTitle.lowercase()
    val label = optionLabel.lowercase()
    return when {
        title.contains("auto-lipo") && title.contains("volts") -> label.contains("3.4")
        title.contains("cutoff voltage") -> label.contains("auto-lipo")
        title.contains("start power") && !title.contains("ramp") && !title.contains("hold") -> label == "low"
        title.contains("motor type") -> label.contains("smartsense")
        title.contains("punch control") -> label.contains("30%")
        title.contains("brake amount") -> label.contains("50%")
        title.contains("drag brake") -> label.contains("disabled")
        title.contains("reverse percentage") -> label.contains("50%")
        else -> isDefault
    }
}
