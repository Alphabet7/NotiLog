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
    com.prabhjot.core.ui.ScrollToTopOnBack(listState, enabled = pageActive)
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
            // Header Row with fixed top Apply Settings button (lights up green when staged!)
            val hasSettingEdits = pendingChanges.isNotEmpty()
            val canApplySettings = hasSettingEdits && !isBusy && !isPreviewMode && connState == BleConnectionState.READY && writeBlocked == null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = matched?.controller?.name?.let { "$it" } ?: "Settings",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = CobraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            hasSettingEdits && isPreviewMode -> "${pendingChanges.size} edited (preview)"
                            hasSettingEdits -> "${pendingChanges.size} unsaved change${if (pendingChanges.size == 1) "" else "s"}"
                            isPreviewMode -> "Factory Preview"
                            fwId != null -> "FW $fwId"
                            else -> "Not connected"
                        },
                        fontSize = 12.sp,
                        color = if (hasSettingEdits) CobraColors.CobraGreen else CobraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (hasSettingEdits) {
                        IconButton(
                            onClick = {
                                CobraHaptics.reject(view)
                                viewModel.discardDraftChanges()
                            },
                            enabled = !isBusy,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.RestartAlt,
                                contentDescription = "Discard changes",
                                tint = CobraColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    if (rawBytes != null) {
                        Button(
                            onClick = {
                                CobraHaptics.confirm(view)
                                showWriteConfirmDialog = true
                            },
                            enabled = canApplySettings,
                            modifier = Modifier.heightIn(min = 36.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CobraColors.CobraGreen,
                                contentColor = CobraColors.OnPrimary,
                                disabledContainerColor = if (hasSettingEdits) CobraColors.SurfaceHighlight else CobraColors.SurfaceVariant,
                                disabledContentColor = if (hasSettingEdits) CobraColors.TextSecondary else CobraColors.TextMuted
                            )
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (hasSettingEdits) "Apply (${pendingChanges.size})" else "Apply",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        IconButton(
                            onClick = {
                                CobraHaptics.click(view)
                                showProfilesSheet = true
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Bookmarks,
                                contentDescription = "Tuning Profiles",
                                tint = if (savedProfiles.isNotEmpty()) CobraColors.InfoBlue else CobraColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                CobraHaptics.tick(view)
                                showRawHex = !showRawHex
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Code,
                                contentDescription = "Toggle Raw Hex",
                                tint = if (showRawHex) CobraColors.CobraGreen else CobraColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            CobraHaptics.click(view)
                            viewModel.refreshSettings()
                        },
                        enabled = connState == BleConnectionState.READY && !isBusy,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Refresh Settings",
                            tint = if (connState == BleConnectionState.READY) CobraColors.CobraGreen else CobraColors.TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            if (isBusy && busyMsg != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.CobraGreenDark.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = CobraColors.CobraGreen
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(busyMsg!!, color = CobraColors.CobraGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(6.dp))
            EscSafetyPanel(viewModel, showBlocked = groups.isNotEmpty() && !isPreviewMode)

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
                        Text("Load Cobra 5HV Default Preview", color = CobraColors.CobraGreen)
                    }
                }
            } else {

            Spacer(Modifier.height(8.dp))

            // Comfortable Search Bar (min 46dp height, never clips)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .background(CobraColors.Surface, RoundedCornerShape(10.dp))
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    tint = CobraColors.TextMuted,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search BEC, Cutoff, Current Limit, Brake…",
                            color = CobraColors.TextMuted,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = CobraColors.TextPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(CobraColors.CobraGreen),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = CobraColors.TextMuted, modifier = Modifier.size(17.dp))
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Category & Modified Filter Pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsPill(
                    label = "Mod ($totalModifiedCount)",
                    selected = modifiedOnly,
                    accent = CobraColors.Amber,
                    onClick = { modifiedOnly = !modifiedOnly }
                )
                for (cat in categories) {
                    SettingsPill(
                        label = cat,
                        selected = selectedCategory == cat,
                        accent = CobraColors.CobraGreen,
                        onClick = { selectedCategory = cat }
                    )
                }
                SettingsPill(
                    label = "Reset Defaults",
                    selected = false,
                    accent = CobraColors.TextSecondary,
                    onClick = { viewModel.stageFactoryDefaults() }
                )
            }

            // Optional Raw EEPROM Hex Panel
            if (showRawHex && rawBytes != null) {
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.SurfaceDeep, RoundedCornerShape(10.dp))
                        .border(1.dp, CobraColors.Border, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "EEPROM (${rawBytes!!.size}B · MA=0${if (pendingChanges.isNotEmpty()) " · STAGED" else ""})",
                        fontSize = 10.sp,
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
                        fontSize = 11.sp,
                        color = CobraColors.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                for (group in filteredGroups) {
                    item(key = "hdr_${group.name}") {
                        Text(
                            text = group.name.uppercase(),
                            color = CobraColors.CobraGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }
                    items(group.settings, key = { "${group.name}_${it.id}_${it.address}" }) { setting ->
                        Box(modifier = Modifier.animateItem()) {
                            SettingCard(
                                setting = setting,
                                enabled = !isBusy,
                                onEdit = {
                                    CobraHaptics.click(view)
                                    editingSetting = setting
                                }
                            )
                        }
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
                        text = "Saved Tuning Profiles",
                        color = CobraColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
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
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                // 1-Tap Quick Tunes (stages diffs safely for review before Apply)
                Text(
                    text = "QUICK TUNES (1-TAP STAGE)",
                    color = CobraColors.CobraGreen,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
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
                                .clip(RoundedCornerShape(10.dp))
                                .background(CobraColors.SurfaceVariant)
                                .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                .clickable(enabled = rawBytes != null) {
                                    CobraHaptics.confirm(view)
                                    viewModel.applyQuickTunePreset(qt)
                                    showProfilesSheet = false
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(qt.label, color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            Spacer(Modifier.height(2.dp))
                            Text(qt.subtitle, color = CobraColors.TextSecondary, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2)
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
                        placeholder = { Text("Profile name (e.g. 8S Speed Run)", fontSize = 12.sp) },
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
                                    .background(CobraColors.SurfaceVariant, RoundedCornerShape(10.dp))
                                    .border(1.dp, CobraColors.Border, RoundedCornerShape(10.dp))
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
                                            fontSize = 11.sp
                                        )
                                    }
                                    Text(
                                        text = "${prof.controllerName}${if (prof.firmwareId.isNotBlank()) " · ${prof.firmwareId}" else ""}",
                                        color = CobraColors.TextMuted,
                                        fontSize = 10.sp,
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
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else CobraColors.Surface)
            .border(1.dp, if (selected) accent.copy(alpha = 0.75f) else CobraColors.Border, RoundedCornerShape(9.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else CobraColors.TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun SettingCard(
    setting: DecodedSetting,
    enabled: Boolean,
    onEdit: () -> Unit
) {
    var expandedReadOnly by remember(setting.id) { mutableStateOf(false) }

    val borderColor = when {
        setting.isStagedEdit -> CobraColors.CobraGreen
        setting.isModifiedFromDefault -> CobraColors.Amber.copy(alpha = 0.55f)
        else -> CobraColors.Border
    }

    val valueColor = when {
        setting.isStagedEdit -> CobraColors.InfoBlue
        setting.isModifiedFromDefault -> CobraColors.Amber
        else -> CobraColors.CobraGreen
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (setting.isStagedEdit) CobraColors.CobraGreenDark.copy(alpha = 0.25f) else CobraColors.Surface)
            .border(width = if (setting.isStagedEdit) 1.5.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) {
                if (setting.isEditable) onEdit() else expandedReadOnly = !expandedReadOnly
            }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Left: Title + inline status badge
            Column(modifier = Modifier.weight(1.1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = setting.title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = CobraColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (setting.isStagedEdit) {
                        Text(
                            text = "EDIT",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = CobraColors.OnPrimary,
                            modifier = Modifier
                                .background(CobraColors.CobraGreen, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    } else if (setting.isModifiedFromDefault) {
                        Text(
                            text = "MOD",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = CobraColors.Amber,
                            modifier = Modifier
                                .background(CobraColors.AmberDark, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    } else if (!setting.isEditable) {
                        Text(
                            text = "CAL",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = CobraColors.TextMuted,
                            modifier = Modifier
                                .background(CobraColors.SurfaceVariant, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                if (setting.isStagedEdit && setting.baselineDisplayValue != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Was: ${setting.baselineDisplayValue}",
                        fontSize = 12.sp,
                        color = CobraColors.TextMuted,
                        textDecoration = TextDecoration.LineThrough,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Right: Color-coded value + chevron/lock
            Row(
                modifier = Modifier.weight(0.9f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)
            ) {
                Text(
                    text = setting.displayValue,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = valueColor,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (setting.isEditable) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Edit",
                        tint = if (setting.isStagedEdit) CobraColors.CobraGreen else CobraColors.TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (expandedReadOnly) Icons.Default.ExpandLess else Icons.Default.Lock,
                        contentDescription = "Read-only",
                        tint = CobraColors.TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (!setting.isEditable && expandedReadOnly) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Transmitter endpoints are calibrated via your radio trigger and kept read-only (EEPROM addr ${setting.address}: ${setting.rawHex}).",
                fontSize = 12.sp,
                color = CobraColors.TextSecondary,
                lineHeight = 16.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
            fontSize = 17.sp,
            color = CobraColors.TextPrimary
        )
        Text(
            text = buildString {
                append(setting.categoryName)
                setting.defaultValue?.let { append(" · Default: $it") }
            },
            fontSize = 11.sp,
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
                                    RoundedCornerShape(10.dp)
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
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = CobraColors.Amber,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                if (opt.isDefault) {
                                    Text(
                                        text = "DEFAULT",
                                        fontSize = 9.sp,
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
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = CobraColors.CobraGreen
                    )
                    Text(
                        text = "raw=$candidate (0x%02X)".format(candidate),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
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
                Text("Presets", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CobraColors.TextMuted)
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
                                    fontSize = 11.sp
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
                                    RoundedCornerShape(10.dp)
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
                                text = "Enable Sensor Lost Warning",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (warningAllowed) CobraColors.TextPrimary else CobraColors.TextMuted
                            )
                            Text(
                                text = "Alerts if motor hall sensor wire disconnects",
                                fontSize = 11.sp,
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
                            Text("Disable All", fontSize = 12.sp, color = CobraColors.TextSecondary)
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
            Text("Stage Change", fontWeight = FontWeight.Bold)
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
                text = "Write ${diffs.size} Change${if (diffs.size == 1) "" else "s"} to $controllerName?",
                color = CobraColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (d in diffs) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CobraColors.SurfaceVariant, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = d.title,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = CobraColors.TextPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${d.oldDisplay}  →  ${d.newDisplay}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = CobraColors.CobraGreen
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "CobraLink will auto-backup your current 40B EEPROM to Downloads/CobraLink/, erase & write the settings block, and verify every byte by read-back.",
                    fontSize = 11.sp,
                    color = CobraColors.TextSecondary,
                    lineHeight = 15.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmWrite,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CobraColors.CobraGreen,
                    contentColor = CobraColors.OnPrimary
                )
            ) {
                Text("Write to ESC", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = CobraColors.TextSecondary)
            }
        }
    )
}

/**
 * Identifies the recommended safe/performance option for a Castle ESC setting so users can spot
 * the best starting value with a gold star badge (`★ REC`) alongside Castle's `DEFAULT` tag.
 */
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
