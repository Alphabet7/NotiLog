@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.core.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.ShapeBadge
import com.prabhjot.core.ui.springPress
import kotlinx.coroutines.launch

/**
 * Drop-in update banner for any app: checks GitHub every time the app comes to the foreground
 * and slides in only when a newer build exists. [slug] is the app's folder name under apps/.
 */
@Composable
fun UpdateBanner(slug: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val updater = remember(slug) { Updater(context, slug) }
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(updater) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { updater.check() }
    }

    val visible = state !is UpdateState.Idle && state !is UpdateState.UpToDate
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.smooth()) + expandVertically(Motion.smooth()),
        exit = fadeOut(Motion.snappy()) + shrinkVertically(Motion.smooth()),
        modifier = modifier,
    ) {
        val scheme = MaterialTheme.colorScheme
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier
                    .animateContentSize(Motion.smooth())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (state) {
                    is UpdateState.Downloading, UpdateState.Installing ->
                        LoadingIndicator(Modifier.size(40.dp))
                    else -> ShapeBadge(
                        icon = Icons.Filled.Refresh,
                        spinning = false,
                        container = scheme.tertiary,
                        content = scheme.onTertiary,
                        size = 40.dp,
                        shape = MaterialShapes.Cookie7Sided.toShape(),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (val s = state) {
                        is UpdateState.Available -> {
                            Text("Update available", style = MaterialTheme.typography.titleSmall)
                            Text("Version ${s.version}", style = MaterialTheme.typography.bodySmall)
                        }
                        is UpdateState.Downloading -> {
                            Text("Downloading ${s.version}…", style = MaterialTheme.typography.titleSmall)
                            LinearWavyProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                        }
                        UpdateState.Installing -> {
                            Text("Installing…", style = MaterialTheme.typography.titleSmall)
                            Text("Tap Update if Android asks. The app restarts on the new version.", style = MaterialTheme.typography.bodySmall)
                        }
                        UpdateState.NeedsPermission -> {
                            Text("Allow installs", style = MaterialTheme.typography.titleSmall)
                            Text("Turn on \"Allow from this source\", then come back and tap Update.", style = MaterialTheme.typography.bodySmall)
                        }
                        is UpdateState.Failed -> {
                            Text("Update failed", style = MaterialTheme.typography.titleSmall)
                            Text(s.message, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                        else -> Unit
                    }
                }
                when (state) {
                    is UpdateState.Available, UpdateState.NeedsPermission -> {
                        val interaction = remember { MutableInteractionSource() }
                        Button(
                            onClick = { scope.launch { updater.downloadAndInstall() } },
                            interactionSource = interaction,
                            modifier = Modifier.springPress(interaction, pressedScale = 0.92f),
                        ) { Text("Update") }
                    }
                    is UpdateState.Failed -> TextButton(onClick = { scope.launch { updater.check(force = true) } }) { Text("Retry") }
                    else -> Unit
                }
            }
        }
    }
}
