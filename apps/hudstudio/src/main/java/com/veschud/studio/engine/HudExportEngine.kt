package com.veschud.studio.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.veschud.studio.model.ExportFormat
import com.veschud.studio.model.ExportHistoryStatus
import com.veschud.studio.model.ExportedFileItem
import com.veschud.studio.model.HudFrameData
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.QuickPreviewResult
import com.veschud.studio.model.TelemetrySummaryStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.IntBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ExportProgressState(
    val isExporting: Boolean = false,
    val progressPct: Int = 0,
    val framesDone: Int = 0,
    val totalFrames: Int = 0,
    val currentFps: Double = 0.0,
    val averageFps: Double = 0.0,
    val elapsedSec: Double = 0.0,
    val etaSec: Double = 0.0,
    val currentFrameTimeMs: Double = 0.0,
    val avgFrameTimeMs: Double = 0.0,
    val efficiencyPct: Double = 0.0,
    val activeEncoderName: String = "",
    val activeCodecMime: String = "",
    val activePipelineMode: String = "",
    val outputDimensions: String = "",
    val workerThreads: Int = 1,
    val statusMessage: String = "Ready to export",
    val lastExportedFile: ExportedFileItem? = null,
    val isError: Boolean = false
)

private data class ResolvedVideoEncoderConfig(
    val codecName: String,
    val mime: String,
    val width: Int,
    val height: Int,
    val isHardwareAccelerated: Boolean,
    val fellBackFromHevc: Boolean
)

private class YuvFramePlanes(
    val yPlane: ByteArray,
    val uPlane: ByteArray,
    val vPlane: ByteArray
)

private class ParallelRenderWorkerSlot(
    context: Context,
    val encW: Int,
    val encH: Int,
    basePlateRgba: IntArray,
    baseY: ByteArray,
    baseU: ByteArray,
    baseV: ByteArray
) {
    val renderer = HudCanvasRenderer(context)
    val bitmap: Bitmap = Bitmap.createBitmap(encW, encH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val curRgbaPixels = IntArray(encW * encH)
    val curRgbaBuffer: IntBuffer = IntBuffer.wrap(curRgbaPixels)
    val prevRgbaPixels = IntArray(encW * encH)
    val yPlane = ByteArray(encW * encH)
    val uPlane = ByteArray((encW / 2) * (encH / 2))
    val vPlane = ByteArray((encW / 2) * (encH / 2))

    init {
        System.arraycopy(basePlateRgba, 0, prevRgbaPixels, 0, basePlateRgba.size)
        System.arraycopy(baseY, 0, yPlane, 0, baseY.size)
        System.arraycopy(baseU, 0, uPlane, 0, baseU.size)
        System.arraycopy(baseV, 0, vPlane, 0, baseV.size)
    }
}

private class EncodedBatchPacket(
    val count: Int,
    val frameOffsets: IntArray,
    val frames: Array<YuvFramePlanes>
)

object HudExportEngine {

    fun getExportsDir(context: Context): File {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "VescHudExports")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun listExportedFiles(context: Context): List<ExportedFileItem> {
        val dir = getExportsDir(context)
        val files = dir.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && !it.name.endsWith(".tmp") && it.length() > 0L }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val ext = file.extension.lowercase(Locale.US)
                val mime = when (ext) {
                    "mp4" -> "video/mp4"
                    "png" -> "image/png"
                    "jpg", "jpeg" -> "image/jpeg"
                    "webp" -> "image/webp"
                    "svg" -> "image/svg+xml"
                    "pdf" -> "application/pdf"
                    else -> "application/octet-stream"
                }
                val fmtLabel = when {
                    file.name.contains("_hevc_", ignoreCase = true) -> "MP4 (HEVC)"
                    ext == "mp4" -> "MP4 (H.264)"
                    else -> ext.uppercase(Locale.US)
                }
                val codecLabel = when {
                    file.name.contains("_hevc_", ignoreCase = true) -> "H.265 HEVC"
                    ext == "mp4" -> "H.264 AVC"
                    ext == "png" -> "PNG RGBA"
                    ext == "webp" -> "WebP"
                    else -> ext.uppercase(Locale.US)
                }
                val dimMatch = Regex("_(\\d+x\\d+)_").find(file.name)
                val dims = dimMatch?.groupValues?.getOrNull(1) ?: "Custom"
                val fpsMatch = Regex("_(\\d+)fps_").find(file.name)
                val parsedFps = fpsMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: if (ext == "mp4") 60 else 0
                ExportedFileItem(
                    id = "${file.name}_${file.lastModified()}",
                    path = file.absolutePath,
                    name = file.name,
                    formatLabel = fmtLabel,
                    codecLabel = codecLabel,
                    dimensions = dims,
                    fps = parsedFps,
                    durationSec = 0.0,
                    sizeBytes = file.length(),
                    timestampMs = file.lastModified(),
                    mimeType = mime,
                    status = ExportHistoryStatus.VERIFIED,
                    isFileMissing = false
                )
            }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    suspend fun executeExport(
        context: Context,
        frames: List<HudFrameData>,
        currentFrameIndex: Int,
        inTime: Double,
        outTime: Double,
        quick2SecSample: Boolean,
        config: HudStudioConfig,
        stats: TelemetrySummaryStats,
        onProgress: (ExportProgressState) -> Unit,
        /** Render the alpha matte (white = HUD, black = transparent) instead of the colour overlay. */
        matte: Boolean = false
    ): ExportedFileItem = withContext(Dispatchers.Default) {
        val fmt = ExportFormat.fromId(config.exportFormatId)
        val outDims = HudCanvasRenderer.getEffectiveExportDimensions(config)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safePrefix = config.fileNamingPrefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "VESC_HUD" }

        if (!fmt.isVideo) {
            return@withContext exportSingleSnapshot(
                context = context,
                fmt = fmt,
                frame = frames.getOrElse(currentFrameIndex.coerceIn(0, max(0, frames.lastIndex))) { HudFrameData() },
                outDims = outDims,
                safePrefix = safePrefix,
                stamp = stamp,
                config = config,
                stats = stats,
                onProgress = onProgress
            )
        } else {
            return@withContext exportMp4VideoClip(
                context = context,
                fmt = fmt,
                frames = frames,
                inTime = inTime,
                outTime = outTime,
                quick2SecSample = quick2SecSample,
                outDims = outDims,
                safePrefix = safePrefix,
                stamp = stamp,
                config = config,
                stats = stats,
                onProgress = onProgress,
                matte = matte
            )
        }
    }

    private suspend fun exportSingleSnapshot(
        context: Context,
        fmt: ExportFormat,
        frame: HudFrameData,
        outDims: IntSize2D,
        safePrefix: String,
        stamp: String,
        config: HudStudioConfig,
        stats: TelemetrySummaryStats,
        onProgress: (ExportProgressState) -> Unit
    ): ExportedFileItem {
        val startNs = SystemClock.elapsedRealtimeNanos()
        val dimTag = "${outDims.width}x${outDims.height}"
        val desiredName = "${safePrefix}_${config.currentLayout}_${dimTag}_${stamp}.${fmt.ext}"
        val outDir = getExportsDir(context)
        val finalFile = ProjectStorageEngine.resolveUniqueExportFile(outDir, desiredName)
        val tempFile = File(outDir, "${finalFile.name}.tmp")

        onProgress(
            ExportProgressState(
                isExporting = true,
                progressPct = 20,
                framesDone = 0,
                totalFrames = 1,
                activePipelineMode = "Vector Snapshot Rasterizer",
                outputDimensions = dimTag,
                statusMessage = "Rendering ${fmt.label} at ${outDims.width}×${outDims.height}..."
            )
        )

        try {
            coroutineContext.ensureActive()
            val renderer = HudCanvasRenderer(context)

            if (fmt == ExportFormat.SVG_VECTOR) {
                val svgXml = renderer.generateSvgSnapshot(frame, config, stats)
                FileOutputStream(tempFile).use { fos ->
                    fos.write(svgXml.toByteArray(Charsets.UTF_8))
                    fos.flush()
                }
            } else if (fmt == ExportFormat.PDF_SHEET) {
                val bmp = Bitmap.createBitmap(outDims.width, outDims.height, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bmp)
                    val bgCol = resolveExportBackgroundArgb(config, false)
                    canvas.drawColor(bgCol)
                    renderFrameOntoCanvas(canvas, outDims.width, outDims.height, renderer, frame, config, stats, drawStaticPlate = true)
                    val pdfDoc = android.graphics.pdf.PdfDocument()
                    try {
                        val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(outDims.width, outDims.height, 1).create()
                        val page = pdfDoc.startPage(pageInfo)
                        page.canvas.drawBitmap(bmp, 0f, 0f, null)
                        pdfDoc.finishPage(page)
                        FileOutputStream(tempFile).use { fos ->
                            pdfDoc.writeTo(fos)
                            fos.flush()
                        }
                    } finally {
                        pdfDoc.close()
                    }
                } finally {
                    bmp.recycle()
                }
            } else {
                val bmp = Bitmap.createBitmap(outDims.width, outDims.height, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bmp)
                    if (!fmt.supportsTrueAlpha || config.exportBgMode != "none") {
                        val bgCol = resolveExportBackgroundArgb(config, fmt.supportsTrueAlpha)
                        if (Color.alpha(bgCol) > 0) {
                            canvas.drawColor(bgCol)
                        }
                    } else {
                        bmp.eraseColor(Color.TRANSPARENT)
                    }

                    renderFrameOntoCanvas(canvas, outDims.width, outDims.height, renderer, frame, config, stats, drawStaticPlate = true)
                    coroutineContext.ensureActive()

                    onProgress(
                        ExportProgressState(
                            isExporting = true,
                            progressPct = 75,
                            framesDone = 1,
                            totalFrames = 1,
                            activePipelineMode = "Vector Snapshot Encoder",
                            outputDimensions = dimTag,
                            statusMessage = "Encoding ${fmt.label} (${config.exportQualityPct}% quality)..."
                        )
                    )

                    FileOutputStream(tempFile).use { fos ->
                        val compressFormat = when (fmt) {
                            ExportFormat.PNG_ALPHA -> Bitmap.CompressFormat.PNG
                            ExportFormat.JPEG_FAST -> Bitmap.CompressFormat.JPEG
                            ExportFormat.WEBP_ALPHA -> {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    if (config.exportLossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
                                } else {
                                    @Suppress("DEPRECATION")
                                    Bitmap.CompressFormat.WEBP
                                }
                            }
                            else -> Bitmap.CompressFormat.PNG
                        }
                        val q = if (fmt == ExportFormat.PNG_ALPHA || config.exportLossless) 100 else config.exportQualityPct.coerceIn(10, 100)
                        bmp.compress(compressFormat, q, fos)
                        fos.flush()
                    }
                } finally {
                    bmp.recycle()
                }
            }

            if (!tempFile.exists() || tempFile.length() <= 0L) {
                throw IllegalStateException("Rendered output file was empty or incomplete.")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            val mediaUri = publishToSystemMediaStore(context, finalFile, fmt.mimeType)

            val elapsedSec = max(0.001, (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000_000.0)
            val fps = 1.0 / elapsedSec

            val item = ExportedFileItem(
                id = "${finalFile.name}_${finalFile.lastModified()}",
                path = finalFile.absolutePath,
                name = finalFile.name,
                formatLabel = fmt.shortBadge,
                codecLabel = fmt.shortBadge,
                dimensions = dimTag,
                fps = 0,
                durationSec = 0.0,
                sizeBytes = finalFile.length(),
                timestampMs = finalFile.lastModified(),
                mimeType = fmt.mimeType,
                status = ExportHistoryStatus.VERIFIED,
                isFileMissing = false,
                mediaStoreUri = mediaUri
            )

            onProgress(
                ExportProgressState(
                    isExporting = false,
                    progressPct = 100,
                    framesDone = 1,
                    totalFrames = 1,
                    currentFps = fps,
                    averageFps = fps,
                    elapsedSec = elapsedSec,
                    etaSec = 0.0,
                    currentFrameTimeMs = elapsedSec * 1000.0,
                    avgFrameTimeMs = elapsedSec * 1000.0,
                    activePipelineMode = "Vector Snapshot Complete",
                    outputDimensions = dimTag,
                    statusMessage = "Saved ${finalFile.name} (${formatBytes(finalFile.length())})",
                    lastExportedFile = item
                )
            )
            return item
        } catch (ce: CancellationException) {
            if (tempFile.exists()) tempFile.delete()
            throw ce
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            throw e
        }
    }

    private suspend fun exportMp4VideoClip(
        context: Context,
        fmt: ExportFormat,
        frames: List<HudFrameData>,
        inTime: Double,
        outTime: Double,
        quick2SecSample: Boolean,
        outDims: IntSize2D,
        safePrefix: String,
        stamp: String,
        config: HudStudioConfig,
        stats: TelemetrySummaryStats,
        onProgress: (ExportProgressState) -> Unit,
        matte: Boolean = false
    ): ExportedFileItem {
        val fps = config.targetFps.coerceIn(30, 120)

        val clipStartSec: Double
        val clipEndSec: Double
        if (quick2SecSample) {
            val peakT = stats.syncPeakTimeSec
            clipStartSec = max(0.0, peakT - 1.0)
            clipEndSec = min(stats.logDuration, clipStartSec + 2.0)
        } else {
            clipStartSec = max(0.0, min(inTime, outTime))
            clipEndSec = max(clipStartSec + 0.2, max(inTime, outTime))
        }

        val startIdx = frames.indexOfFirst { it.t >= clipStartSec - 1e-4 }.let { if (it < 0) 0 else it }
        val endIdx = frames.indexOfLast { it.t <= clipEndSec + 1e-4 }.let { if (it < startIdx) frames.lastIndex else it }
        val totalFrames = max(1, endIdx - startIdx + 1)

        val preferHevc = (fmt == ExportFormat.MP4_HEVC)
        val resolvedEncoder = resolveSupportedVideoEncoder(
            preferHevc = preferHevc,
            targetW = outDims.width,
            targetH = outDims.height
        )
        val encW = resolvedEncoder.width
        val encH = resolvedEncoder.height
        val actualMime = resolvedEncoder.mime
        val isActuallyHevc = actualMime.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)

        val codecTag = if (isActuallyHevc) "hevc" else "h264"
        val dimTag = "${encW}x${encH}"
        val desiredName = "${safePrefix}_${config.currentLayout}_${codecTag}_${dimTag}_${fps}fps_${stamp}${if (matte) "_MATTE" else ""}.mp4"
        val outDir = getExportsDir(context)
        val finalFile = ProjectStorageEngine.resolveUniqueExportFile(outDir, desiredName)
        val tempFile = File(outDir, "${finalFile.name}.tmp")

        val workerCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        val pipelineDescription = buildString {
            append(if (resolvedEncoder.isHardwareAccelerated) "HW " else "SW ")
            append(if (isActuallyHevc) "HEVC" else "H.264")
            append(" (${resolvedEncoder.codecName}) • ${workerCount}x Async Deduplicated Pipeline")
        }

        onProgress(
            ExportProgressState(
                isExporting = true,
                progressPct = 1,
                framesDone = 0,
                totalFrames = totalFrames,
                activeEncoderName = resolvedEncoder.codecName,
                activeCodecMime = actualMime,
                activePipelineMode = pipelineDescription,
                outputDimensions = dimTag,
                workerThreads = workerCount,
                statusMessage = "Initializing $pipelineDescription at ${encW}×${encH} @ ${fps}fps..."
            )
        )

        var activeCodec: MediaCodec? = null
        var activeMuxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        val workerSlots = ArrayList<ParallelRenderWorkerSlot>(workerCount)

        try {
            val bitrateBps = (config.videoBitrateMbps.coerceIn(4, 60)) * 1_000_000
            val format = MediaFormat.createVideoFormat(actualMime, encW, encH).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                )
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_OPERATING_RATE, fps * 4)
                setInteger(MediaFormat.KEY_COMPLEXITY, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }

            val codec = try {
                MediaCodec.createByCodecName(resolvedEncoder.codecName).also { c ->
                    c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    c.start()
                }
            } catch (_: Exception) {
                MediaCodec.createEncoderByType(actualMime).also { c ->
                    c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    c.start()
                }
            }
            activeCodec = codec

            val muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            activeMuxer = muxer
            val bufferInfo = MediaCodec.BufferInfo()

            val startNs = SystemClock.elapsedRealtimeNanos()
            var lastUiReportNs = startNs
            var lastReportedFrames = 0
            var smoothedInstantFps = 0.0
            var lastMuxedPtsUs = -1L

            // 1. Pre-render the Static HUD Base Plate ONCE into native RGBA IntBuffer + YUV420 Base Planes
            // Matte pass: draw on a transparent plate so each pixel's alpha (coverage) can become its brightness.
            val bgCol = if (matte) Color.TRANSPARENT else resolveExportBackgroundArgb(config, supportsAlpha = false)
            val staticPlateRgba = IntArray(encW * encH)
            val staticPlateBuffer = IntBuffer.wrap(staticPlateRgba)
            val baseY = ByteArray(encW * encH)
            val baseU = ByteArray((encW / 2) * (encH / 2))
            val baseV = ByteArray((encW / 2) * (encH / 2))

            run {
                val baseBitmap = Bitmap.createBitmap(encW, encH, Bitmap.Config.ARGB_8888)
                try {
                    val baseCanvas = Canvas(baseBitmap)
                    baseCanvas.drawColor(bgCol)
                    val baseRenderer = HudCanvasRenderer(context)
                    renderStaticBasePlateOntoCanvas(baseCanvas, encW, encH, baseRenderer, config)
                    staticPlateBuffer.rewind()
                    baseBitmap.copyPixelsToBuffer(staticPlateBuffer)
                } finally {
                    baseBitmap.recycle()
                }
                // Keep the plate's real alpha (frames are drawn on top of it); only the base planes use the matte.
                val plateForYuv = if (matte) staticPlateRgba.copyOf().also { alphaToGreyInPlace(it) } else staticPlateRgba
                encodeFullRgbaToYuvPlanes(plateForYuv, baseY, baseU, baseV, encW, encH)
            }

            // 2. Pre-compute visual signatures for all frames so consecutive frames with identical visual state
            //    share one rendered YUV frame and skip redundant MediaCodec motion-estimation work!
            val signatures = Array(totalFrames) { idx ->
                computeFrameVisualSignature(frames[startIdx + idx], config)
            }

            for (w in 0 until workerCount) {
                workerSlots.add(ParallelRenderWorkerSlot(context, encW, encH, staticPlateRgba, baseY, baseU, baseV))
            }

            val batchCapacity = workerCount * 3
            val readyPackets = Channel<EncodedBatchPacket>(3)
            val signatureCache = ConcurrentHashMap<String, YuvFramePlanes>(32)

            // 3. Asynchronous Producer: Renders ONLY unique visual frames in parallel across CPU cores!
            try {
            coroutineScope {
                val producerJob = launch(Dispatchers.Default) {
                    var offset = 0
                    while (offset < totalFrames) {
                        ensureActive()
                        if (signatureCache.size > 24) {
                            signatureCache.clear()
                        }

                        val chunkLen = min(batchCapacity, totalFrames - offset)
                        val uniqueInChunk = LinkedHashMap<String, Int>()
                        for (k in 0 until chunkLen) {
                            val sig = signatures[offset + k]
                            if (!signatureCache.containsKey(sig) && !uniqueInChunk.containsKey(sig)) {
                                uniqueInChunk[sig] = offset + k
                                if (uniqueInChunk.size >= workerCount) {
                                    // Cap unique renders per wave to workerCount so all workers finish together
                                }
                            }
                        }

                        // Render up to workerCount unique signatures in parallel
                        val uniqueEntries = uniqueInChunk.entries.toList()
                        var uIdx = 0
                        while (uIdx < uniqueEntries.size) {
                            val waveSize = min(workerCount, uniqueEntries.size - uIdx)
                            val jobs = (0 until waveSize).map { w ->
                                val entry = uniqueEntries[uIdx + w]
                                async(Dispatchers.Default) {
                                    val slot = workerSlots[w]
                                    val fd = frames[startIdx + entry.value]
                                    val srcBuf = IntBuffer.wrap(staticPlateRgba)
                                    slot.bitmap.copyPixelsFromBuffer(srcBuf)

                                    renderFrameOntoCanvas(
                                        canvas = slot.canvas,
                                        w = encW,
                                        h = encH,
                                        renderer = slot.renderer,
                                        fd = fd,
                                        config = config,
                                        stats = stats,
                                        drawStaticPlate = false
                                    )

                                    slot.curRgbaBuffer.rewind()
                                    slot.bitmap.copyPixelsToBuffer(slot.curRgbaBuffer)
                                    if (matte) alphaToGreyInPlace(slot.curRgbaPixels)

                                    encodeTemporalDiffRgbaToYuvPlanes(
                                        curRgba = slot.curRgbaPixels,
                                        prevRgba = slot.prevRgbaPixels,
                                        outY = slot.yPlane,
                                        outU = slot.uPlane,
                                        outV = slot.vPlane,
                                        width = encW,
                                        height = encH
                                    )

                                    val cached = YuvFramePlanes(
                                        yPlane = slot.yPlane.copyOf(),
                                        uPlane = slot.uPlane.copyOf(),
                                        vPlane = slot.vPlane.copyOf()
                                    )
                                    signatureCache[entry.key] = cached
                                }
                            }
                            jobs.awaitAll()
                            uIdx += waveSize
                        }

                        val frameOffsets = IntArray(chunkLen) { k -> offset + k }
                        val resolvedFrames = Array(chunkLen) { k ->
                            signatureCache[signatures[offset + k]]!!
                        }
                        readyPackets.send(EncodedBatchPacket(chunkLen, frameOffsets, resolvedFrames))
                        offset += chunkLen
                    }
                    readyPackets.close()
                }

                // 4. Consumer: feeds MediaCodec EVERY frame at an exact constant frame rate.
                //    (Dropping repeated frames made variable-frame-rate files, which drift against footage in
                //    DaVinci Resolve / Premiere. Rendering is still deduplicated above, and an unchanged frame
                //    costs the hardware encoder almost nothing, so constant frame rate is nearly free.)
                for (packet in readyPackets) {
                    ensureActive()
                    for (k in 0 until packet.count) {
                        ensureActive()
                        val frameOffset = packet.frameOffsets[k]

                        val yuv = packet.frames[k]
                        val ptsUs = (frameOffset.toLong() * 1_000_000L) / fps.toLong()

                        var queuedInput = false
                        var waitSpinCount = 0
                        while (!queuedInput) {
                            ensureActive()
                            val drainRes = drainEncoderOutputNonBlocking(
                                codec = codec,
                                muxer = muxer,
                                bufferInfo = bufferInfo,
                                muxerStarted = muxerStarted,
                                trackIndex = trackIndex,
                                lastMuxedPtsUs = lastMuxedPtsUs
                            )
                            muxerStarted = drainRes.muxerStarted
                            trackIndex = drainRes.trackIndex
                            lastMuxedPtsUs = drainRes.lastMuxedPtsUs

                            val inBufIdx = codec.dequeueInputBuffer(5_000L)
                            if (inBufIdx >= 0) {
                                val bytesWritten = writeYuvPlanesToCodecInput(
                                    codec = codec,
                                    inBufIdx = inBufIdx,
                                    yPlane = yuv.yPlane,
                                    uPlane = yuv.uPlane,
                                    vPlane = yuv.vPlane,
                                    width = encW,
                                    height = encH
                                )
                                codec.queueInputBuffer(inBufIdx, 0, bytesWritten, ptsUs, 0)
                                queuedInput = true
                            } else {
                                waitSpinCount++
                                if (waitSpinCount > 400) {
                                    throw IllegalStateException("MediaCodec input timed out at frame $frameOffset")
                                }
                            }
                        }

                        val drainAfter = drainEncoderOutputNonBlocking(
                            codec = codec,
                            muxer = muxer,
                            bufferInfo = bufferInfo,
                            muxerStarted = muxerStarted,
                            trackIndex = trackIndex,
                            lastMuxedPtsUs = lastMuxedPtsUs
                        )
                        muxerStarted = drainAfter.muxerStarted
                        trackIndex = drainAfter.trackIndex
                        lastMuxedPtsUs = drainAfter.lastMuxedPtsUs
                    }

                    val doneCount = packet.frameOffsets[packet.count - 1] + 1
                    val nowNs = SystemClock.elapsedRealtimeNanos()
                    if (doneCount == totalFrames || (nowNs - lastUiReportNs) >= 90_000_000L) {
                        val elapsedSec = max(0.001, (nowNs - startNs) / 1_000_000_000.0)
                        val windowSec = max(0.001, (nowNs - lastUiReportNs) / 1_000_000_000.0)
                        val windowFrames = max(1, doneCount - lastReportedFrames)
                        val instantFps = windowFrames.toDouble() / windowSec
                        smoothedInstantFps = if (smoothedInstantFps <= 0.1) {
                            instantFps
                        } else {
                            smoothedInstantFps * 0.60 + instantFps * 0.40
                        }
                        val avgFps = doneCount.toDouble() / elapsedSec
                        val framesRemaining = max(0, totalFrames - doneCount)
                        val etaSec = if (avgFps > 0.1) framesRemaining.toDouble() / avgFps else 0.0
                        val curFrameMs = if (smoothedInstantFps > 0.1) 1000.0 / smoothedInstantFps else 0.0
                        val avgFrameMs = if (avgFps > 0.1) 1000.0 / avgFps else 0.0
                        val effPct = (avgFps / fps.toDouble()) * 100.0
                        val pct = ((doneCount.toDouble() / totalFrames.toDouble()) * 96.0).roundToInt().coerceIn(2, 97)

                        lastUiReportNs = nowNs
                        lastReportedFrames = doneCount

                        onProgress(
                            ExportProgressState(
                                isExporting = true,
                                progressPct = pct,
                                framesDone = doneCount,
                                totalFrames = totalFrames,
                                currentFps = smoothedInstantFps,
                                averageFps = avgFps,
                                elapsedSec = elapsedSec,
                                etaSec = etaSec,
                                currentFrameTimeMs = curFrameMs,
                                avgFrameTimeMs = avgFrameMs,
                                efficiencyPct = effPct,
                                activeEncoderName = resolvedEncoder.codecName,
                                activeCodecMime = actualMime,
                                activePipelineMode = pipelineDescription,
                                outputDimensions = dimTag,
                                workerThreads = workerCount,
                                statusMessage = String.format(
                                    Locale.US,
                                    "Encoding %s (%d×%d): %d/%d frames (%.1f fps • ETA %.1fs)",
                                    codecTag.uppercase(Locale.US),
                                    encW,
                                    encH,
                                    doneCount,
                                    totalFrames,
                                    smoothedInstantFps,
                                    etaSec
                                )
                            )
                        )
                    }
                }
                producerJob.join()
            }
            } finally {
                signatureCache.clear()
                readyPackets.close()
            }

            // 5. Signal End-Of-Stream and drain remaining encoded frames
            var eosSignaled = false
            var eosWait = 0
            while (!eosSignaled && eosWait < 300) {
                val drainRes = drainEncoderOutputNonBlocking(
                    codec = codec,
                    muxer = muxer,
                    bufferInfo = bufferInfo,
                    muxerStarted = muxerStarted,
                    trackIndex = trackIndex,
                    lastMuxedPtsUs = lastMuxedPtsUs
                )
                muxerStarted = drainRes.muxerStarted
                trackIndex = drainRes.trackIndex
                lastMuxedPtsUs = drainRes.lastMuxedPtsUs

                val inIdx = codec.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val eosPtsUs = (totalFrames.toLong() * 1_000_000L) / fps.toLong()
                    codec.queueInputBuffer(inIdx, 0, 0, eosPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosSignaled = true
                } else {
                    eosWait++
                }
            }

            var eosReached = false
            var drainGuard = 0
            while (!eosReached && drainGuard < 600) {
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> drainGuard++
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted && outBuf != null) {
                            if (bufferInfo.presentationTimeUs <= lastMuxedPtsUs) {
                                bufferInfo.presentationTimeUs = lastMuxedPtsUs + max(1L, 1_000_000L / (fps * 2L))
                            }
                            lastMuxedPtsUs = bufferInfo.presentationTimeUs
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            eosReached = true
                        }
                    }
                }
            }

            codec.stop()
            codec.release()
            activeCodec = null

            if (muxerStarted) {
                muxer.stop()
            }
            muxer.release()
            activeMuxer = null

            if (!validateMp4FileIntegrity(tempFile)) {
                throw IllegalStateException("Finalized MP4 failed stream validation. Incomplete output cleaned up safely.")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            val mediaUri = publishToSystemMediaStore(context, finalFile, "video/mp4")

            val totalElapsedSec = max(0.001, (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000_000.0)
            val finalAvgFps = totalFrames.toDouble() / totalElapsedSec
            val finalAvgFrameMs = 1000.0 / max(0.1, finalAvgFps)
            val finalEffPct = (finalAvgFps / fps.toDouble()) * 100.0
            val exportedDurSec = totalFrames.toDouble() / fps.toDouble()

            val item = ExportedFileItem(
                id = "${finalFile.name}_${finalFile.lastModified()}",
                path = finalFile.absolutePath,
                name = finalFile.name,
                formatLabel = if (isActuallyHevc) "MP4 (HEVC)" else "MP4 (H.264)",
                codecLabel = if (isActuallyHevc) "H.265 HEVC" else "H.264 AVC",
                dimensions = dimTag,
                fps = fps,
                durationSec = exportedDurSec,
                sizeBytes = finalFile.length(),
                timestampMs = finalFile.lastModified(),
                mimeType = "video/mp4",
                status = ExportHistoryStatus.VERIFIED,
                isFileMissing = false,
                mediaStoreUri = mediaUri
            )

            val doneMsg = buildString {
                append(
                    String.format(
                        Locale.US,
                        "Exported %s (%s) • %d frames in %.2fs (%.1f fps)",
                        finalFile.name,
                        formatBytes(finalFile.length()),
                        totalFrames,
                        totalElapsedSec,
                        finalAvgFps
                    )
                )
                if (resolvedEncoder.fellBackFromHevc) {
                    append(" [HEVC encoder unavailable on this virtual device; used H.264]")
                }
            }

            onProgress(
                ExportProgressState(
                    isExporting = false,
                    progressPct = 100,
                    framesDone = totalFrames,
                    totalFrames = totalFrames,
                    currentFps = finalAvgFps,
                    averageFps = finalAvgFps,
                    elapsedSec = totalElapsedSec,
                    etaSec = 0.0,
                    currentFrameTimeMs = finalAvgFrameMs,
                    avgFrameTimeMs = finalAvgFrameMs,
                    efficiencyPct = finalEffPct,
                    activeEncoderName = resolvedEncoder.codecName,
                    activeCodecMime = actualMime,
                    activePipelineMode = pipelineDescription,
                    outputDimensions = dimTag,
                    workerThreads = workerCount,
                    statusMessage = doneMsg,
                    lastExportedFile = item
                )
            )
            return item
        } catch (ce: CancellationException) {
            try { activeCodec?.stop() } catch (_: Exception) {}
            try { activeCodec?.release() } catch (_: Exception) {}
            try { if (muxerStarted) activeMuxer?.stop() } catch (_: Exception) {}
            try { activeMuxer?.release() } catch (_: Exception) {}
            if (tempFile.exists()) tempFile.delete()
            throw ce
        } catch (e: Exception) {
            try { activeCodec?.stop() } catch (_: Exception) {}
            try { activeCodec?.release() } catch (_: Exception) {}
            try { if (muxerStarted) activeMuxer?.stop() } catch (_: Exception) {}
            try { activeMuxer?.release() } catch (_: Exception) {}
            if (tempFile.exists()) tempFile.delete()
            throw e
        } finally {
            workerSlots.forEach { slot ->
                try {
                    if (!slot.bitmap.isRecycled) slot.bitmap.recycle()
                } catch (_: Exception) {
                }
            }
        }
    }

    private data class DrainResult(
        val muxerStarted: Boolean,
        val trackIndex: Int,
        val lastMuxedPtsUs: Long
    )

    private fun drainEncoderOutputNonBlocking(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        muxerStarted: Boolean,
        trackIndex: Int,
        lastMuxedPtsUs: Long
    ): DrainResult {
        var started = muxerStarted
        var track = trackIndex
        var lastPts = lastMuxedPtsUs
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!started) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        started = true
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size > 0 && started && outBuf != null) {
                        if (bufferInfo.presentationTimeUs <= lastPts) {
                            bufferInfo.presentationTimeUs = lastPts + 100L
                        }
                        lastPts = bufferInfo.presentationTimeUs
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(track, outBuf, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }
        }
        return DrainResult(started, track, lastPts)
    }

    private fun resolveSupportedVideoEncoder(
        preferHevc: Boolean,
        targetW: Int,
        targetH: Int
    ): ResolvedVideoEncoderConfig {
        val allInfos = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { it.isEncoder }
        val desiredMimes = if (preferHevc) {
            listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)
        } else {
            listOf(MediaFormat.MIMETYPE_VIDEO_AVC)
        }

        val aspect = targetW.toDouble() / max(1, targetH).toDouble()

        for (mime in desiredMimes) {
            val matchingEncoders = allInfos
                .filter { info -> info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
                .sortedBy { info -> if (isHardwareCodec(info)) 0 else 1 }

            for (info in matchingEncoders) {
                try {
                    val caps = info.getCapabilitiesForType(mime)?.videoCapabilities ?: continue
                    val wRange = caps.supportedWidths
                    val hRange = caps.supportedHeights
                    val wAlign = max(16, caps.widthAlignment)
                    val hAlign = max(16, caps.heightAlignment)

                    val maxAllowedW = min(targetW.coerceAtLeast(320), wRange.upper)
                    val maxAllowedH = min(targetH.coerceAtLeast(160), hRange.upper)

                    var fitW = maxAllowedW.toDouble()
                    var fitH = fitW / aspect
                    if (fitH > maxAllowedH.toDouble()) {
                        fitH = maxAllowedH.toDouble()
                        fitW = fitH * aspect
                    }

                    val ctuAlignW = max(64, wAlign)
                    var candW = (((fitW.roundToInt()) / ctuAlignW) * ctuAlignW).coerceIn(wRange.lower, wRange.upper)
                    var candH = (((candW / aspect).roundToInt() / hAlign) * hAlign).coerceIn(hRange.lower, hRange.upper)

                    var stepTries = 0
                    while (!caps.isSizeSupported(candW, candH) && candW >= wRange.lower + ctuAlignW && stepTries < 40) {
                        candW -= ctuAlignW
                        candH = (((candW / aspect).roundToInt() / hAlign) * hAlign).coerceIn(hRange.lower, hRange.upper)
                        stepTries++
                    }

                    if (!caps.isSizeSupported(candW, candH)) {
                        candW = (((fitW.roundToInt()) / wAlign) * wAlign).coerceIn(wRange.lower, wRange.upper)
                        candH = (((candW / aspect).roundToInt() / hAlign) * hAlign).coerceIn(hRange.lower, hRange.upper)
                    }

                    if (caps.isSizeSupported(candW, candH)) {
                        return ResolvedVideoEncoderConfig(
                            codecName = info.name,
                            mime = mime,
                            width = candW,
                            height = candH,
                            isHardwareAccelerated = isHardwareCodec(info),
                            fellBackFromHevc = preferHevc && !mime.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                        )
                    }
                } catch (_: Exception) {
                }
            }
        }

        val safeW = ((targetW.coerceIn(320, 1920) + 32) / 64) * 64
        val safeH = ((targetH.coerceIn(160, 1088) + 8) / 16) * 16
        return ResolvedVideoEncoderConfig(
            codecName = "OMX.google.h264.encoder",
            mime = MediaFormat.MIMETYPE_VIDEO_AVC,
            width = safeW,
            height = safeH,
            isHardwareAccelerated = false,
            fellBackFromHevc = preferHevc
        )
    }

    private fun isHardwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated && !info.isSoftwareOnly
        }
        val n = info.name.lowercase(Locale.US)
        return !n.startsWith("omx.google.") && !n.startsWith("c2.android.") && !n.contains(".sw.")
    }

    private fun resolveExportBackgroundArgb(config: HudStudioConfig, supportsAlpha: Boolean): Int {
        return when (config.exportBgMode) {
            "green" -> Color.rgb(0, 255, 0)
            else -> if (supportsAlpha) Color.TRANSPARENT else Color.rgb(0, 0, 0)
        }
    }

    private fun renderStaticBasePlateOntoCanvas(
        canvas: Canvas,
        w: Int,
        h: Int,
        renderer: HudCanvasRenderer,
        config: HudStudioConfig
    ) {
        val logical = HudCanvasRenderer.getLogicalPanelSize(config)
        canvas.save()
        canvas.scale(w.toFloat() / logical.width.toFloat(), h.toFloat() / logical.height.toFloat())
        renderer.renderStaticBasePlateOnly(canvas, logical, config)
        canvas.restore()
    }

    private fun renderFrameOntoCanvas(
        canvas: Canvas,
        w: Int,
        h: Int,
        renderer: HudCanvasRenderer,
        fd: HudFrameData,
        config: HudStudioConfig,
        stats: TelemetrySummaryStats,
        drawStaticPlate: Boolean,
        forceHighQuality: Boolean = false
    ) {
        val logical = HudCanvasRenderer.getLogicalPanelSize(config)
        canvas.save()
        canvas.scale(w.toFloat() / logical.width.toFloat(), h.toFloat() / logical.height.toFloat())
        renderer.renderHudPanelCore(
            canvas = canvas,
            panelSize = logical,
            fd = fd,
            config = config,
            stats = stats,
            drawStaticPlate = drawStaticPlate,
            forceHighQuality = forceHighQuality
        )
        canvas.restore()
    }

    private fun computeFrameVisualSignature(
        fd: HudFrameData,
        config: HudStudioConfig
    ): String {
        val spd = if (config.animateNumbers) fd.calmSpeedKmh else fd.speedKmh
        val pow = if (config.animateNumbers) fd.calmWatts else fd.watts
        val bat = if (config.animateNumbers) fd.calmCurrentIn else fd.currentIn
        val pha = if (config.animateNumbers) fd.calmCurrentMotor else fd.currentMotor
        val volt = if (config.animateNumbers) fd.calmInputVoltage else fd.inputVoltage
        val sag = if (config.animateNumbers) fd.calmVoltageSag else fd.voltageSag
        val mos = if (config.animateNumbers) fd.calmTempMosfet else fd.tempMosfet
        val mot = if (config.animateNumbers) fd.calmTempMotor else fd.tempMotor
        val duty = if (config.animateNumbers) fd.calmDutyPct else fd.dutyPct
        val barSpd = (fd.speedKmh * 1.6).roundToInt()
        val barPow = (fd.watts * 0.04).roundToInt()
        val barBat = (fd.currentIn * 1.0).roundToInt()
        val barPha = (fd.currentMotor * 0.6).roundToInt()
        return "${spd.roundToInt()}_${(pow / 100.0).roundToInt()}_${bat.roundToInt()}_${pha.roundToInt()}_${(volt * 10.0).roundToInt()}_${(sag * 10.0).roundToInt()}_${mos.roundToInt()}_${mot.roundToInt()}_${duty.roundToInt()}_${barSpd}_${barPow}_${barBat}_${barPha}"
    }

    /**
     * Replaces every RGBA pixel with an opaque grey whose level is the pixel's alpha, so the encoder
     * writes a luma matte: 255 (white) where the HUD fully covers, 0 (black) where it is transparent,
     * and the anti-aliased edge values in between. Only alpha is read, so whatever colour the plate
     * had underneath doesn't matter.
     */
    private fun alphaToGreyInPlace(rgba: IntArray) {
        for (i in rgba.indices) {
            val a = (rgba[i] ushr 24) and 0xFF
            rgba[i] = (0xFF shl 24) or (a shl 16) or (a shl 8) or a
        }
    }

    private fun encodeFullRgbaToYuvPlanes(
        rgba: IntArray,
        outY: ByteArray,
        outU: ByteArray,
        outV: ByteArray,
        width: Int,
        height: Int
    ) {
        val halfW = width shr 1
        var j = 0
        while (j < height) {
            val row0 = j * width
            val row1 = row0 + width
            val uvRow = (j shr 1) * halfW
            var i = 0
            var uvIdx = uvRow
            while (i < width) {
                val p00 = rgba[row0 + i]
                val p01 = rgba[row0 + i + 1]
                val p10 = rgba[row1 + i]
                val p11 = rgba[row1 + i + 1]

                val r00 = p00 and 0xFF
                val g00 = (p00 shr 8) and 0xFF
                val b00 = (p00 shr 16) and 0xFF

                val r01 = p01 and 0xFF
                val g01 = (p01 shr 8) and 0xFF
                val b01 = (p01 shr 16) and 0xFF

                val r10 = p10 and 0xFF
                val g10 = (p10 shr 8) and 0xFF
                val b10 = (p10 shr 16) and 0xFF

                val r11 = p11 and 0xFF
                val g11 = (p11 shr 8) and 0xFF
                val b11 = (p11 shr 16) and 0xFF

                outY[row0 + i] = (((47 * r00 + 157 * g00 + 16 * b00 + 128) shr 8) + 16).coerceIn(16, 235).toByte()
                outY[row0 + i + 1] = (((47 * r01 + 157 * g01 + 16 * b01 + 128) shr 8) + 16).coerceIn(16, 235).toByte()
                outY[row1 + i] = (((47 * r10 + 157 * g10 + 16 * b10 + 128) shr 8) + 16).coerceIn(16, 235).toByte()
                outY[row1 + i + 1] = (((47 * r11 + 157 * g11 + 16 * b11 + 128) shr 8) + 16).coerceIn(16, 235).toByte()

                val avgR = (r00 + r01 + r10 + r11 + 2) shr 2
                val avgG = (g00 + g01 + g10 + g11 + 2) shr 2
                val avgB = (b00 + b01 + b10 + b11 + 2) shr 2

                outU[uvIdx] = (((-26 * avgR - 87 * avgG + 112 * avgB + 128) shr 8) + 128).coerceIn(16, 240).toByte()
                outV[uvIdx] = (((112 * avgR - 102 * avgG - 10 * avgB + 128) shr 8) + 128).coerceIn(16, 240).toByte()

                uvIdx++
                i += 2
            }
            j += 2
        }
    }

    private fun encodeTemporalDiffRgbaToYuvPlanes(
        curRgba: IntArray,
        prevRgba: IntArray,
        outY: ByteArray,
        outU: ByteArray,
        outV: ByteArray,
        width: Int,
        height: Int
    ) {
        val halfW = width shr 1
        var j = 0
        while (j < height) {
            val row0 = j * width
            val row1 = row0 + width
            val uvRow = (j shr 1) * halfW
            var i = 0
            var uvIdx = uvRow
            while (i < width) {
                val idx00 = row0 + i
                val idx01 = idx00 + 1
                val idx10 = row1 + i
                val idx11 = idx10 + 1

                val p00 = curRgba[idx00]
                val p01 = curRgba[idx01]
                val p10 = curRgba[idx10]
                val p11 = curRgba[idx11]

                if (p00 != prevRgba[idx00] || p01 != prevRgba[idx01] || p10 != prevRgba[idx10] || p11 != prevRgba[idx11]) {
                    prevRgba[idx00] = p00
                    prevRgba[idx01] = p01
                    prevRgba[idx10] = p10
                    prevRgba[idx11] = p11

                    val r00 = p00 and 0xFF
                    val g00 = (p00 shr 8) and 0xFF
                    val b00 = (p00 shr 16) and 0xFF

                    val r01 = p01 and 0xFF
                    val g01 = (p01 shr 8) and 0xFF
                    val b01 = (p01 shr 16) and 0xFF

                    val r10 = p10 and 0xFF
                    val g10 = (p10 shr 8) and 0xFF
                    val b10 = (p10 shr 16) and 0xFF

                    val r11 = p11 and 0xFF
                    val g11 = (p11 shr 8) and 0xFF
                    val b11 = (p11 shr 16) and 0xFF

                    outY[idx00] = (((47 * r00 + 157 * g00 + 16 * b00 + 128) shr 8) + 16).coerceIn(16, 235).toByte()
                    outY[idx01] = (((47 * r01 + 157 * g01 + 16 * b01 + 128) shr 8) + 16).coerceIn(16, 235).toByte()
                    outY[idx10] = (((47 * r10 + 157 * g10 + 16 * b10 + 128) shr 8) + 16).coerceIn(16, 235).toByte()
                    outY[idx11] = (((47 * r11 + 157 * g11 + 16 * b11 + 128) shr 8) + 16).coerceIn(16, 235).toByte()

                    val avgR = (r00 + r01 + r10 + r11 + 2) shr 2
                    val avgG = (g00 + g01 + g10 + g11 + 2) shr 2
                    val avgB = (b00 + b01 + b10 + b11 + 2) shr 2

                    outU[uvIdx] = (((-26 * avgR - 87 * avgG + 112 * avgB + 128) shr 8) + 128).coerceIn(16, 240).toByte()
                    outV[uvIdx] = (((112 * avgR - 102 * avgG - 10 * avgB + 128) shr 8) + 128).coerceIn(16, 240).toByte()
                }
                uvIdx++
                i += 2
            }
            j += 2
        }
    }

    private fun writeYuvPlanesToCodecInput(
        codec: MediaCodec,
        inBufIdx: Int,
        yPlane: ByteArray,
        uPlane: ByteArray,
        vPlane: ByteArray,
        width: Int,
        height: Int
    ): Int {
        val inputImage = try {
            codec.getInputImage(inBufIdx)
        } catch (_: Exception) {
            null
        }

        if (inputImage != null) {
            try {
                val planes = inputImage.planes
                val halfW = width shr 1
                val halfH = height shr 1

                val yImgPlane = planes[0]
                val yBuf = yImgPlane.buffer
                val yRowStride = yImgPlane.rowStride
                val yPixelStride = yImgPlane.pixelStride
                yBuf.clear()

                if (yRowStride == width && yPixelStride == 1 && yBuf.remaining() >= yPlane.size) {
                    yBuf.put(yPlane, 0, yPlane.size)
                } else {
                    for (r in 0 until height) {
                        val dstPos = r * yRowStride
                        if (dstPos >= yBuf.limit()) break
                        yBuf.position(dstPos)
                        val copyLen = min(width, yBuf.remaining())
                        yBuf.put(yPlane, r * width, copyLen)
                    }
                }

                val uImgPlane = planes[1]
                val vImgPlane = planes[2]
                val uBuf = uImgPlane.buffer
                val vBuf = vImgPlane.buffer
                val uRowStride = uImgPlane.rowStride
                val vRowStride = vImgPlane.rowStride
                val uvPixelStride = uImgPlane.pixelStride

                uBuf.clear()
                vBuf.clear()

                if (uvPixelStride == 1) {
                    if (uRowStride == halfW && uBuf.remaining() >= uPlane.size) {
                        uBuf.put(uPlane, 0, uPlane.size)
                    } else {
                        for (r in 0 until halfH) {
                            val dstPos = r * uRowStride
                            if (dstPos >= uBuf.limit()) break
                            uBuf.position(dstPos)
                            val copyLen = min(halfW, uBuf.remaining())
                            uBuf.put(uPlane, r * halfW, copyLen)
                        }
                    }

                    if (vRowStride == halfW && vBuf.remaining() >= vPlane.size) {
                        vBuf.put(vPlane, 0, vPlane.size)
                    } else {
                        for (r in 0 until halfH) {
                            val dstPos = r * vRowStride
                            if (dstPos >= vBuf.limit()) break
                            vBuf.position(dstPos)
                            val copyLen = min(halfW, vBuf.remaining())
                            vBuf.put(vPlane, r * halfW, copyLen)
                        }
                    }
                } else {
                    val rowBytes = ByteArray(halfW * 2)
                    for (r in 0 until halfH) {
                        val srcRowOffset = r * halfW
                        var c = 0
                        while (c < halfW) {
                            rowBytes[c * 2] = uPlane[srcRowOffset + c]
                            rowBytes[c * 2 + 1] = vPlane[srcRowOffset + c]
                            c++
                        }
                        val dstPos = r * uRowStride
                        if (dstPos >= uBuf.limit()) break
                        uBuf.position(dstPos)
                        val copyLen = min(rowBytes.size, uBuf.remaining())
                        uBuf.put(rowBytes, 0, copyLen)

                        if (vBuf.remaining() > 0 && dstPos + (halfW - 1) * 2 < vBuf.limit()) {
                            vBuf.position(dstPos + (halfW - 1) * 2)
                            vBuf.put(vPlane[srcRowOffset + halfW - 1])
                        }
                    }
                }
            } finally {
                inputImage.close()
            }

            val rawBuf = codec.getInputBuffer(inBufIdx)
            return rawBuf?.capacity() ?: (width * height * 3 / 2)
        }

        val inBuf = codec.getInputBuffer(inBufIdx) ?: return 0
        inBuf.clear()
        val inFmt = try { codec.inputFormat } catch (_: Exception) { null }
        val stride = inFmt?.let { if (it.containsKey(MediaFormat.KEY_STRIDE)) it.getInteger(MediaFormat.KEY_STRIDE) else width }
            ?.let { if (it >= width) it else width } ?: width
        val sliceHeight = inFmt?.let { if (it.containsKey(MediaFormat.KEY_SLICE_HEIGHT)) it.getInteger(MediaFormat.KEY_SLICE_HEIGHT) else height }
            ?.let { if (it >= height) it else height } ?: height

        val halfW = width shr 1
        val halfH = height shr 1

        for (r in 0 until height) {
            val pos = r * stride
            if (pos + width > inBuf.capacity()) break
            inBuf.position(pos)
            inBuf.put(yPlane, r * width, width)
        }
        if (sliceHeight > height) {
            val padRow = ByteArray(stride) { 16.toByte() }
            for (r in height until sliceHeight) {
                val pos = r * stride
                if (pos + stride > inBuf.capacity()) break
                inBuf.position(pos)
                inBuf.put(padRow)
            }
        }

        val uvBaseOffset = stride * sliceHeight
        val uvRowBytes = ByteArray(width)
        for (r in 0 until halfH) {
            val srcRow = r * halfW
            for (c in 0 until halfW) {
                uvRowBytes[c * 2] = uPlane[srcRow + c]
                uvRowBytes[c * 2 + 1] = vPlane[srcRow + c]
            }
            val pos = uvBaseOffset + r * stride
            if (pos + width > inBuf.capacity()) break
            inBuf.position(pos)
            inBuf.put(uvRowBytes)
        }

        val totalBytes = min(inBuf.capacity(), uvBaseOffset + halfH * stride)
        inBuf.position(0)
        inBuf.limit(totalBytes)
        return totalBytes
    }

    private fun publishToSystemMediaStore(context: Context, file: File, mimeType: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val resolver = context.contentResolver
            val isVideo = mimeType.startsWith("video/")
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    if (isVideo) "${Environment.DIRECTORY_MOVIES}/VESC_HUD_Studio"
                    else "${Environment.DIRECTORY_PICTURES}/VESC_HUD_Studio"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(uri)?.use { outStream ->
                file.inputStream().use { inStream ->
                    inStream.copyTo(outStream)
                }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri.toString()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves an Intent that opens [item] directly in the device's Gallery (Samsung Gallery,
     * Google Photos, or default media viewer), preferring its published MediaStore URI when intact
     * and falling back cleanly to FileProvider if needed.
     */
    fun buildOpenInGalleryIntent(context: Context, item: ExportedFileItem): Intent? {
        val resolver = context.contentResolver
        var targetUri: Uri? = item.mediaStoreUri
            ?.takeIf { it.isNotBlank() }
            ?.let { Uri.parse(it) }
            ?.takeIf { candidate ->
                runCatching {
                    resolver.openAssetFileDescriptor(candidate, "r")?.use { true } ?: false
                }.getOrDefault(false)
            }

        if (targetUri == null) {
            val file = File(item.path)
            if (!file.exists()) return null
            targetUri = runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            }.getOrNull() ?: return null
        }

        val mime = item.mimeType.ifBlank {
            if (item.name.endsWith(".png", ignoreCase = true)) "image/png" else "video/mp4"
        }
        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(targetUri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        // Prefer first-party Gallery apps (Tab S9 Ultra Samsung Gallery, Pixel Google Photos)
        val pm = context.packageManager
        val preferredGalleryPackages = listOf(
            "com.sec.android.gallery3d",
            "com.google.android.apps.photos"
        )
        for (pkg in preferredGalleryPackages) {
            val probe = Intent(baseIntent).setPackage(pkg)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(probe, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
            }
            if (resolved != null) {
                return probe
            }
        }
        return baseIntent
    }

    private fun validateMp4FileIntegrity(file: File): Boolean {
        if (!file.exists() || file.length() < 512L) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var hasVideoTrack = false
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/", ignoreCase = true)) {
                    hasVideoTrack = true
                    break
                }
            }
            hasVideoTrack
        } catch (_: Exception) {
            false
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Generates a fast single-frame or 1.5s scaled motion preview inside cacheDir so the user can inspect
     * layout, colors, margins, transparency / green screen, and numerals before running a full-res export.
     */
    suspend fun generateQuickPreview(
        context: Context,
        frames: List<HudFrameData>,
        currentFrameIndex: Int,
        config: HudStudioConfig,
        stats: TelemetrySummaryStats,
        asMotionVideo: Boolean
    ): QuickPreviewResult = withContext(Dispatchers.Default) {
        val startMs = SystemClock.elapsedRealtime()
        val cacheDir = context.cacheDir
        val outDims = HudCanvasRenderer.getEffectiveExportDimensions(config)
        val fmt = ExportFormat.fromId(config.exportFormatId)
        val safeIdx = currentFrameIndex.coerceIn(0, max(0, frames.lastIndex))
        val frame = frames.getOrElse(safeIdx) { HudFrameData() }

        if (!asMotionVideo) {
            val previewFile = File(cacheDir, "vesc_quick_preview_frame.png")
            val logical = HudCanvasRenderer.getLogicalPanelSize(config)
            val hdScale = min(4.0, 2176.0 / max(1, max(logical.width, logical.height)).toDouble()).coerceAtLeast(2.0)
            val targetMaxW = max(outDims.width, (logical.width * hdScale).roundToInt()).coerceAtMost(2560)
            val targetMaxH = max(outDims.height, (logical.height * hdScale).roundToInt()).coerceAtMost(2560)
            val downScale = min(1.0, min(2560.0 / max(1, targetMaxW), 2560.0 / max(1, targetMaxH)))
            val prevW = max(320, ((targetMaxW * downScale).roundToInt() / 2) * 2)
            val prevH = max(120, ((targetMaxH * downScale).roundToInt() / 2) * 2)

            val bmp = Bitmap.createBitmap(prevW, prevH, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bmp)
                val showAlpha = fmt.supportsTrueAlpha && config.exportBgMode == "none"
                if (showAlpha) {
                    bmp.eraseColor(Color.TRANSPARENT)
                } else {
                    canvas.drawColor(resolveExportBackgroundArgb(config, supportsAlpha = false))
                }
                renderFrameOntoCanvas(
                    canvas = canvas,
                    w = prevW,
                    h = prevH,
                    renderer = HudCanvasRenderer(context),
                    fd = frame,
                    config = config,
                    stats = stats,
                    drawStaticPlate = true,
                    forceHighQuality = true
                )
                FileOutputStream(previewFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                    fos.flush()
                }
            } finally {
                bmp.recycle()
            }

            return@withContext QuickPreviewResult(
                isVideoPreview = false,
                filePath = previewFile.absolutePath,
                width = prevW,
                height = prevH,
                renderTimeMs = max(1L, SystemClock.elapsedRealtime() - startMs),
                timestampSec = frame.t,
                isGreenScreen = config.exportBgMode == "green",
                hasTrueAlpha = fmt.supportsTrueAlpha && config.exportBgMode == "none",
                resolutionNote = "HD Preview ${prevW}×${prevH} (Final export ${outDims.width}×${outDims.height})"
            )
        } else {
            // Crisp 1.5s @ 60fps Full-HD preview MP4 centered around current frame or peak (independent of export quality)
            val previewFile = File(cacheDir, "vesc_quick_preview_motion.mp4")
            val previewTemp = File(cacheDir, "vesc_quick_preview_motion.mp4.tmp")
            val logical = HudCanvasRenderer.getLogicalPanelSize(config)
            val hdScale = min(4.0, 2176.0 / max(1, max(logical.width, logical.height)).toDouble()).coerceAtLeast(2.0)
            val rawW = max(320, max(outDims.width, (logical.width * hdScale).roundToInt())).coerceAtMost(2176)
            val rawH = max(128, max(outDims.height, (logical.height * hdScale).roundToInt())).coerceAtMost(2176)

            val previewConfig = config.copy(
                targetFps = 60,
                exportFormatId = ExportFormat.MP4_H264.id,
                videoBitrateMbps = 24,
                exportQualityPct = 100,
                antiAliasingLevel = 2
            )
            val resolved = resolveSupportedVideoEncoder(preferHevc = false, targetW = rawW, targetH = rawH)
            val encW = resolved.width
            val encH = resolved.height

            val centerT = frame.t
            val clipStartSec = max(0.0, centerT - 0.75)
            val clipEndSec = min(stats.logDuration, clipStartSec + 1.5)
            val previewFps = 60
            val sourceStep = max(1, (config.targetFps / previewFps).coerceAtLeast(1))
            val sIdx = frames.indexOfFirst { it.t >= clipStartSec - 1e-4 }.let { if (it < 0) 0 else it }
            val eIdx = frames.indexOfLast { it.t <= clipEndSec + 1e-4 }.let { if (it < sIdx) frames.lastIndex else it }

            val subFrames = ArrayList<HudFrameData>()
            var idx = sIdx
            while (idx <= eIdx) {
                subFrames.add(frames[idx])
                idx += sourceStep
            }
            if (subFrames.isEmpty()) subFrames.add(frame)

            var activeCodec: MediaCodec? = null
            var activeMuxer: MediaMuxer? = null
            var muxerStarted = false
            var trackIndex = -1
            val bmp = Bitmap.createBitmap(encW, encH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val rgba = IntArray(encW * encH)
            val rgbaBuf = IntBuffer.wrap(rgba)
            val yPlane = ByteArray(encW * encH)
            val uPlane = ByteArray((encW / 2) * (encH / 2))
            val vPlane = ByteArray((encW / 2) * (encH / 2))

            try {
                val format = MediaFormat.createVideoFormat(resolved.mime, encW, encH).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    setInteger(MediaFormat.KEY_BIT_RATE, 24_000_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, previewFps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                    }
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                }

                val codec = MediaCodec.createByCodecName(resolved.codecName).also {
                    it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    it.start()
                }
                activeCodec = codec
                val muxer = MediaMuxer(previewTemp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                activeMuxer = muxer
                val bufferInfo = MediaCodec.BufferInfo()
                var lastPts = -1L

                val renderer = HudCanvasRenderer(context)
                val bgCol = resolveExportBackgroundArgb(previewConfig, supportsAlpha = false)

                for (k in subFrames.indices) {
                    coroutineContext.ensureActive()
                    canvas.drawColor(bgCol)
                    renderFrameOntoCanvas(canvas, encW, encH, renderer, subFrames[k], previewConfig, stats, drawStaticPlate = true, forceHighQuality = true)
                    rgbaBuf.rewind()
                    bmp.copyPixelsToBuffer(rgbaBuf)
                    encodeFullRgbaToYuvPlanes(rgba, yPlane, uPlane, vPlane, encW, encH)

                    val ptsUs = (k.toLong() * 1_000_000L) / previewFps.toLong()
                    var queued = false
                    var spins = 0
                    while (!queued && spins < 300) {
                        val dr = drainEncoderOutputNonBlocking(codec, muxer, bufferInfo, muxerStarted, trackIndex, lastPts)
                        muxerStarted = dr.muxerStarted; trackIndex = dr.trackIndex; lastPts = dr.lastMuxedPtsUs
                        val inIdx = codec.dequeueInputBuffer(5_000L)
                        if (inIdx >= 0) {
                            val bytes = writeYuvPlanesToCodecInput(codec, inIdx, yPlane, uPlane, vPlane, encW, encH)
                            codec.queueInputBuffer(inIdx, 0, bytes, ptsUs, 0)
                            queued = true
                        } else spins++
                    }
                }

                val eosIdx = codec.dequeueInputBuffer(10_000L)
                if (eosIdx >= 0) {
                    codec.queueInputBuffer(eosIdx, 0, 0, (subFrames.size * 1_000_000L) / 30L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                var eosDone = false
                var guard = 0
                while (!eosDone && guard < 400) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> guard++
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val buf = codec.getOutputBuffer(outIdx)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) bufferInfo.size = 0
                            if (bufferInfo.size > 0 && muxerStarted && buf != null) {
                                if (bufferInfo.presentationTimeUs <= lastPts) bufferInfo.presentationTimeUs = lastPts + 100L
                                lastPts = bufferInfo.presentationTimeUs
                                buf.position(bufferInfo.offset)
                                buf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, buf, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) eosDone = true
                        }
                    }
                }

                codec.stop(); codec.release(); activeCodec = null
                if (muxerStarted) muxer.stop()
                muxer.release(); activeMuxer = null

                if (previewFile.exists()) previewFile.delete()
                if (!previewTemp.renameTo(previewFile)) {
                    previewTemp.copyTo(previewFile, overwrite = true)
                    previewTemp.delete()
                }
            } finally {
                try { activeCodec?.stop() } catch (_: Exception) {}
                try { activeCodec?.release() } catch (_: Exception) {}
                try { if (muxerStarted) activeMuxer?.stop() } catch (_: Exception) {}
                try { activeMuxer?.release() } catch (_: Exception) {}
                if (previewTemp.exists()) previewTemp.delete()
                if (!bmp.isRecycled) bmp.recycle()
            }

            return@withContext QuickPreviewResult(
                isVideoPreview = true,
                filePath = previewFile.absolutePath,
                width = encW,
                height = encH,
                renderTimeMs = max(1L, SystemClock.elapsedRealtime() - startMs),
                timestampSec = clipStartSec,
                isGreenScreen = config.exportBgMode == "green",
                hasTrueAlpha = false,
                resolutionNote = "Fast 1.5s preview (${encW}×${encH} @ 30fps) • Final render will export full ${outDims.width}×${outDims.height} @ ${config.targetFps}fps"
            )
        }
    }
}
