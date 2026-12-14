package com.veschud.studio.ui.components

import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.veschud.studio.model.QuickPreviewResult
import com.veschud.studio.ui.theme.LocalStudioColors
import java.io.File
import java.util.Locale

@Composable
fun QuickPreviewDialog(
    result: QuickPreviewResult,
    supportsMotionPreview: Boolean = true,
    onDismiss: () -> Unit,
    onSwitchPreviewMode: (asMotionVideo: Boolean) -> Unit = {},
    onStartFullRender: () -> Unit
) {
    val colors = LocalStudioColors.current
    var previewBgIdx by remember(result.isGreenScreen) {
        mutableStateOf(if (result.isGreenScreen) 1 else 0)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, colors.borderStrong),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (result.isVideoPreview) "Fast Motion Preview (1.5s)" else "Instant Frame Preview",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.textMain
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%dx%d • Rendered in %d ms @ %.2fs",
                                result.width,
                                result.height,
                                result.renderTimeMs,
                                result.timestampSec
                            ),
                            fontSize = 12.sp,
                            fontFamily = com.veschud.studio.ui.theme.StudioFonts.Mono,
                            color = colors.accentPrimary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textMuted)
                    }
                }

                // Backdrop / Motion preview mode strip
                if (supportsMotionPreview || (!result.isVideoPreview && !result.isGreenScreen)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!result.isVideoPreview && !result.isGreenScreen) {
                            Box(modifier = Modifier.weight(1f)) {
                                StudioSegmentedControl(
                                    options = listOf("Alpha Grid", "Green Test", "Dark Matte"),
                                    selectedIndex = previewBgIdx,
                                    onSelectIndex = { previewBgIdx = it }
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (supportsMotionPreview) {
                            OutlinedButton(
                                onClick = { onSwitchPreviewMode(!result.isVideoPreview) },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = if (result.isVideoPreview) "PNG Frame" else "1.5s Motion",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                val ratio = if (result.width > 0 && result.height > 0) {
                    (result.width.toFloat() / result.height.toFloat()).coerceIn(0.6f, 2.5f)
                } else {
                    2f
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            when (previewBgIdx) {
                                1 -> Color(0xFF00FF00)
                                2 -> Color(0xFF0B0B10)
                                else -> colors.bgDeep
                            }
                        )
                ) {
                    if (previewBgIdx == 0 && !result.isVideoPreview && !result.isGreenScreen) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val tile = 14.dp.toPx()
                            val cols = (size.width / tile).toInt() + 1
                            val rows = (size.height / tile).toInt() + 1
                            for (r in 0 until rows) {
                                for (c in 0 until cols) {
                                    drawRect(
                                        color = if ((r + c) % 2 == 0) Color(0xFF1A1727) else Color(0xFF252136),
                                        topLeft = Offset(c * tile, r * tile),
                                        size = Size(tile, tile)
                                    )
                                }
                            }
                        }
                    }

                    if (result.isVideoPreview) {
                        LoopingFileVideoPreview(
                            filePath = result.filePath,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        val decodedBitmap = remember(result.filePath) {
                            runCatching {
                                val f = File(result.filePath)
                                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                            }.getOrNull()
                        }
                        val imageBitmap = remember(decodedBitmap) { decodedBitmap?.asImageBitmap() }
                        DisposableEffect(decodedBitmap) {
                            onDispose {
                                runCatching {
                                    if (decodedBitmap != null && !decodedBitmap.isRecycled) {
                                        decodedBitmap.recycle()
                                    }
                                }
                            }
                        }
                        if (imageBitmap != null) {
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = "HUD Frame Preview",
                                contentScale = ContentScale.Fit,
                                filterQuality = FilterQuality.High,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(6.dp)
                            )
                        } else {
                            Text(
                                text = "Preview image unavailable",
                                fontSize = 12.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                }

                if (result.resolutionNote.isNotBlank()) {
                    Text(
                        text = result.resolutionNote,
                        fontSize = 12.sp,
                        color = colors.textMuted,
                        lineHeight = 16.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.4f)
                    ) {
                        Text("Close", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onStartFullRender()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPrimary,
                            contentColor = colors.accentOnPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.6f)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Start Full Render",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoopingFileVideoPreview(
    filePath: String,
    modifier: Modifier = Modifier
) {
    var mediaPlayer by remember(filePath) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(filePath) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var boundSurface: Surface? = null

                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        runCatching {
                            mediaPlayer?.setSurface(null)
                            mediaPlayer?.release()
                        }
                        mediaPlayer = null
                        boundSurface?.release()
                        val s = Surface(surface)
                        boundSurface = s
                        var mp: MediaPlayer? = null
                        val started = runCatching {
                            mp = MediaPlayer().also { player ->
                                player.setDataSource(filePath)
                                player.setSurface(s)
                                player.isLooping = true
                                player.setVolume(0f, 0f)
                                player.setOnPreparedListener { readyMp ->
                                    val vw = readyMp.videoWidth
                                    val vh = readyMp.videoHeight
                                    if (vw > 0 && vh > 0 && width > 0 && height > 0) {
                                        val aspectV = vw.toFloat() / vh.toFloat()
                                        val aspectView = width.toFloat() / height.toFloat()
                                        val sx: Float
                                        val sy: Float
                                        if (aspectV > aspectView) {
                                            sx = 1f
                                            sy = (width / aspectV) / height.toFloat()
                                        } else {
                                            sx = (height * aspectV) / width.toFloat()
                                            sy = 1f
                                        }
                                        val m = Matrix()
                                        m.setScale(sx, sy, width * 0.5f, height * 0.5f)
                                        setTransform(m)
                                    }
                                    readyMp.start()
                                }
                                player.prepareAsync()
                            }
                            mediaPlayer = mp
                        }
                        if (started.isFailure) {
                            runCatching { mp?.release() }
                            boundSurface?.release()
                            boundSurface = null
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        runCatching {
                            mediaPlayer?.setSurface(null)
                            mediaPlayer?.release()
                        }
                        mediaPlayer = null
                        boundSurface?.release()
                        boundSurface = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        }
    )
}
