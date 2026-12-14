package com.cobralink.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.ui.theme.CobraColors

/**
 * Safety strip shown above the Settings and Curves editors:
 *  - why writing is blocked (unknown / non-exact firmware match),
 *  - a Restore button when a write failed and the automatic restore did not verify,
 *  - "Load backup" to stage a CobraLink .bin backup as reviewable, unsaved edits.
 */
@Composable
fun EscSafetyPanel(viewModel: CobraLinkViewModel, showBlocked: Boolean, modifier: Modifier = Modifier) {
    val blocked by viewModel.writeBlockedReason.collectAsState()
    val pending by viewModel.pendingRestore.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val connState by viewModel.connectionState.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.stageBackupFile(uri)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        pending?.let { p ->
            Notice(
                icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = CobraColors.Danger) },
                color = CobraColors.Danger,
                title = "ESC ${if (p.isCurves) "curves" else "settings"} need restoring",
                body = "The last write failed and the automatic restore did not verify. Keep the ESC powered and connected, then restore." +
                    (p.backupPath?.let { "\nBackup file: $it" } ?: "")
            ) {
                Button(
                    onClick = { viewModel.retryPendingRestore() },
                    enabled = !isBusy && connState == BleConnectionState.READY,
                    colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Danger, contentColor = Color.White)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restore now", fontWeight = FontWeight.Bold)
                }
            }
        }
        if (showBlocked && blocked != null && connState == BleConnectionState.READY) {
            Notice(
                icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = CobraColors.Amber) },
                color = CobraColors.Amber,
                title = "Read-only for this ESC",
                body = blocked!!
            )
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) },
                enabled = !isBusy
            ) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Load backup (.bin)")
            }
        }
    }
}

@Composable
private fun Notice(
    icon: @Composable () -> Unit,
    color: Color,
    title: String,
    body: String,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = CobraColors.TextPrimary)
        if (action != null) {
            Spacer(Modifier.height(8.dp))
            action()
        }
    }
}
