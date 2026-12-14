package com.veschud.studio.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Immutable
data class SystemPerformanceSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    // 1. CPU Metrics
    val appCpuUsagePct: Double = 0.0,
    val peakRenderCpuPct: Double = 0.0,
    val deviceCpuUsageText: String = "N/A (Android Restricted)",
    val coreCount: Int = Runtime.getRuntime().availableProcessors(),
    val coreFrequenciesSummary: String = "N/A",
    val appCpuTimeSec: Double = 0.0,
    val renderWorkloadLabel: String = "Idle • Standby",
    // 2. GPU Metrics
    val gpuHardwareLabel: String = Build.HARDWARE ?: "Mobile SoC GPU",
    val gpuPipelineMode: String = "Hardware Canvas (Compose HWUI)",
    val gpuUtilizationText: String = "N/A (OS Restricted)",
    val graphicsMemoryMb: Double = 0.0,
    val dedicatedVramText: String = "N/A (Unified SoC RAM)",
    val gpuBottleneckStatus: String = "Nominal • No Bottleneck",
    // 3. Memory Metrics
    val appPssMb: Double = 0.0,
    val peakAppPssMb: Double = 0.0,
    val jvmHeapUsedMb: Double = 0.0,
    val jvmHeapMaxMb: Double = 0.0,
    val nativeHeapMb: Double = 0.0,
    val systemAvailRamGb: Double = 0.0,
    val systemTotalRamGb: Double = 0.0,
    val systemRamUsedPct: Int = 0,
    val memoryAllocationTrend: String = "0.0 MB/s (Pooled)",
    // 4. Power & Thermal Metrics
    val batteryVoltageV: Double = 0.0,
    val batteryCurrentMa: Double? = null,
    val devicePowerWattsText: String = "N/A",
    val batteryTempC: Double = 0.0,
    val thermalStatusLabel: String = "Nominal (None)",
    val isThermalThrottling: Boolean = false
)

class PerformanceMonitor(context: Context) {
    private val context: Context = context.applicationContext

    private var lastSampleElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    private var lastProcessCpuTimeMs: Long = Process.getElapsedCpuTime()
    private var lastCombinedHeapMb: Double = 0.0

    private var prevDeviceTotalJiffies: Long = 0L
    private var prevDeviceIdleJiffies: Long = 0L

    private var peakAppPssMb: Double = 0.0
    private var peakRenderCpuPct: Double = 0.0

    fun resetRenderPeaks() {
        peakRenderCpuPct = 0.0
    }

    fun sampleNow(exportState: ExportProgressState): SystemPerformanceSnapshot {
        val nowWallMs = SystemClock.elapsedRealtime()
        val nowProcCpuMs = Process.getElapsedCpuTime()
        val cores = max(1, Runtime.getRuntime().availableProcessors())

        val wallDeltaMs = max(1L, nowWallMs - lastSampleElapsedRealtimeMs)
        val cpuDeltaMs = max(0L, nowProcCpuMs - lastProcessCpuTimeMs)

        // Real App Process CPU % normalized across available CPU cores (0..100%)
        val appCpuPct = ((cpuDeltaMs.toDouble() / (wallDeltaMs.toDouble() * cores.toDouble())) * 100.0)
            .coerceIn(0.0, 100.0)

        if (exportState.isExporting && appCpuPct > peakRenderCpuPct) {
            peakRenderCpuPct = appCpuPct
        }

        lastSampleElapsedRealtimeMs = nowWallMs
        lastProcessCpuTimeMs = nowProcCpuMs

        val deviceCpuStr = readDeviceWideCpuPct()
        val freqSummary = readCoreFrequenciesSummary(cores)

        // Memory Info (App PSS, Graphics GL/EGL RAM, Native Heap, JVM Heap, System RAM)
        val runtime = Runtime.getRuntime()
        val jvmUsedMb = (runtime.totalMemory() - runtime.freeMemory()).toDouble() / (1024.0 * 1024.0)
        val jvmMaxMb = runtime.maxMemory().toDouble() / (1024.0 * 1024.0)
        val nativeMb = Debug.getNativeHeapAllocatedSize().toDouble() / (1024.0 * 1024.0)

        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        val totalPssMb = memInfo.totalPss.toDouble() / 1024.0
        val graphicsKb = try {
            memInfo.getMemoryStat("summary.graphics")?.toDoubleOrNull() ?: 0.0
        } catch (_: Exception) {
            0.0
        }
        val graphicsMb = graphicsKb / 1024.0

        if (totalPssMb > peakAppPssMb) {
            peakAppPssMb = totalPssMb
        }

        val combinedHeapMb = jvmUsedMb + nativeMb
        val deltaHeapRateMbPerSec = if (lastCombinedHeapMb > 0.0) {
            ((combinedHeapMb - lastCombinedHeapMb) * 1000.0) / wallDeltaMs.toDouble()
        } else {
            0.0
        }
        lastCombinedHeapMb = combinedHeapMb

        val allocTrend = when {
            exportState.isExporting && abs(deltaHeapRateMbPerSec) < 1.2 ->
                "Stable • Zero-Copy Ring Pool"
            deltaHeapRateMbPerSec >= 0.0 ->
                String.format(Locale.US, "+%.1f MB/s", deltaHeapRateMbPerSec)
            else ->
                String.format(Locale.US, "%.1f MB/s (GC Reclaim)", deltaHeapRateMbPerSec)
        }

        val actMgr = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val sysMem = ActivityManager.MemoryInfo()
        actMgr?.getMemoryInfo(sysMem)
        val availGb = sysMem.availMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
        val totalGb = max(0.1, sysMem.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0))
        val usedRamPct = (((totalGb - availGb) / totalGb) * 100.0).roundToInt().coerceIn(0, 100)

        // GPU Utilization & Pipeline Diagnostics
        val gpuLoadStr = readGpuUtilizationIfExposed()
        val pipelineLabel = when {
            exportState.isExporting && exportState.activePipelineMode.isNotBlank() ->
                exportState.activePipelineMode
            else -> "Idle • Hardware Accelerated UI"
        }
        val bottleneckLabel = when {
            !exportState.isExporting -> "Nominal • Standby"
            exportState.currentFps >= 45.0 -> "Optimal • Hardware Pipelined"
            appCpuPct > 75.0 -> "CPU Rasterization Bound"
            else -> "MediaCodec Encoder Pacing"
        }

        val socLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL.isNotBlank() && Build.SOC_MODEL != Build.UNKNOWN) {
            "${Build.SOC_MODEL} (${Build.HARDWARE})"
        } else {
            Build.HARDWARE ?: "Mobile SoC"
        }

        // Power & Thermal Sensors
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltageV = if (voltageMv > 100) voltageMv / 1000.0 else 0.0
        val tempTenthsC = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenthsC / 10.0

        val batMgr = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val rawCurrent = batMgr?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa: Double? = if (rawCurrent != null && rawCurrent != Int.MIN_VALUE && rawCurrent != 0) {
            val absVal = abs(rawCurrent).toDouble()
            // Pixel devices report microamps (µA); some Samsung tablets report milliamps (mA)
            if (absVal > 20_000.0) absVal / 1000.0 else absVal
        } else {
            null
        }

        val powerWattsStr = if (voltageV > 1.0 && currentMa != null && currentMa > 5.0) {
            val watts = (voltageV * currentMa) / 1000.0
            String.format(Locale.US, "%.2f W (Est. Device Total)", watts)
        } else {
            "N/A (External Power / Sensor Idle)"
        }

        val (thermalStr, throttling) = readThermalState(tempC)

        val workloadStr = if (exportState.isExporting) {
            "Rendering • ${exportState.workerThreads.coerceAtLeast(1)} Parallel Workers (${exportState.activeEncoderName.ifBlank { "MediaCodec" }})"
        } else {
            "Idle • Live Preview Only"
        }

        return SystemPerformanceSnapshot(
            timestampMs = System.currentTimeMillis(),
            appCpuUsagePct = appCpuPct,
            peakRenderCpuPct = max(peakRenderCpuPct, appCpuPct),
            deviceCpuUsageText = deviceCpuStr,
            coreCount = cores,
            coreFrequenciesSummary = freqSummary,
            appCpuTimeSec = nowProcCpuMs / 1000.0,
            renderWorkloadLabel = workloadStr,
            gpuHardwareLabel = socLabel,
            gpuPipelineMode = pipelineLabel,
            gpuUtilizationText = gpuLoadStr,
            graphicsMemoryMb = graphicsMb,
            dedicatedVramText = "N/A (Shared SoC Memory)",
            gpuBottleneckStatus = bottleneckLabel,
            appPssMb = totalPssMb,
            peakAppPssMb = peakAppPssMb,
            jvmHeapUsedMb = jvmUsedMb,
            jvmHeapMaxMb = jvmMaxMb,
            nativeHeapMb = nativeMb,
            systemAvailRamGb = availGb,
            systemTotalRamGb = totalGb,
            systemRamUsedPct = usedRamPct,
            memoryAllocationTrend = allocTrend,
            batteryVoltageV = voltageV,
            batteryCurrentMa = currentMa,
            devicePowerWattsText = powerWattsStr,
            batteryTempC = tempC,
            thermalStatusLabel = thermalStr,
            isThermalThrottling = throttling
        )
    }

    private fun readDeviceWideCpuPct(): String {
        return try {
            val f = File("/proc/stat")
            if (!f.canRead()) return "N/A (Android SELinux Restricted)"
            RandomAccessFile(f, "r").use { raf ->
                val line = raf.readLine() ?: return "N/A"
                if (!line.startsWith("cpu ")) return "N/A"
                val toks = line.substring(4).trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
                if (toks.size < 4) return "N/A"
                val idle = toks[3] + (toks.getOrElse(4) { 0L })
                val total = toks.sum()
                val diffTotal = total - prevDeviceTotalJiffies
                val diffIdle = idle - prevDeviceIdleJiffies
                prevDeviceTotalJiffies = total
                prevDeviceIdleJiffies = idle
                if (diffTotal <= 0L) return "Sampling..."
                val pct = (((diffTotal - diffIdle).toDouble() / diffTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
                String.format(Locale.US, "%.1f%% (Device Total)", pct)
            }
        } catch (_: Exception) {
            "N/A (Android SELinux Restricted)"
        }
    }

    private fun readCoreFrequenciesSummary(coreCount: Int): String {
        return try {
            val curMhzList = mutableListOf<Int>()
            for (i in 0 until coreCount.coerceAtMost(12)) {
                val freqFile = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
                if (freqFile.canRead()) {
                    val khz = freqFile.readText().trim().toLongOrNull()
                    if (khz != null && khz > 0L) {
                        curMhzList.add((khz / 1000L).toInt())
                    }
                }
            }
            if (curMhzList.isEmpty()) {
                "$coreCount Cores • OS Managed DVFS"
            } else {
                val minGhz = curMhzList.minOrNull()!! / 1000.0
                val maxGhz = curMhzList.maxOrNull()!! / 1000.0
                val avgGhz = (curMhzList.average()) / 1000.0
                if (abs(maxGhz - minGhz) < 0.08) {
                    String.format(Locale.US, "%d Cores @ %.2f GHz", coreCount, avgGhz)
                } else {
                    String.format(Locale.US, "%d Cores • %.2f–%.2f GHz (Avg %.2f GHz)", coreCount, minGhz, maxGhz, avgGhz)
                }
            }
        } catch (_: Exception) {
            "$coreCount Cores • OS Managed DVFS"
        }
    }

    private fun readGpuUtilizationIfExposed(): String {
        val candidatePaths = listOf(
            "/sys/class/kgsl/kgsl-3d0/gpubusy",
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/devices/platform/mali.0/utilization"
        )
        for (path in candidatePaths) {
            try {
                val file = File(path)
                if (file.canRead()) {
                    val raw = file.readText().trim()
                    if (raw.contains(" ")) {
                        val parts = raw.split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
                        if (parts.size == 2 && parts[1] > 0L) {
                            val pct = (parts[0].toDouble() * 100.0) / parts[1].toDouble()
                            return String.format(Locale.US, "%.1f%% (SoC GPU)", pct.coerceIn(0.0, 100.0))
                        }
                    } else {
                        val pct = raw.replace("%", "").trim().toDoubleOrNull()
                        if (pct != null) {
                            return String.format(Locale.US, "%.1f%% (SoC GPU)", pct.coerceIn(0.0, 100.0))
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return "N/A (OS Restricted on Non-Root)"
    }

    private fun readThermalState(batteryTempC: Double): Pair<String, Boolean> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (pm != null) {
                    return when (pm.currentThermalStatus) {
                        PowerManager.THERMAL_STATUS_NONE -> "Nominal (No Throttling)" to false
                        PowerManager.THERMAL_STATUS_LIGHT -> "Light Warmup (Unthrottled)" to false
                        PowerManager.THERMAL_STATUS_MODERATE -> "Moderate Thermal Load" to false
                        PowerManager.THERMAL_STATUS_SEVERE -> "Severe • Thermal Throttling Active" to true
                        PowerManager.THERMAL_STATUS_CRITICAL -> "Critical • Heavy Thermal Throttling" to true
                        PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency Thermal Limit" to true
                        PowerManager.THERMAL_STATUS_SHUTDOWN -> "Thermal Shutdown Warning" to true
                        else -> "Nominal" to false
                    }
                }
            } catch (_: Exception) {
            }
        }
        return if (batteryTempC >= 43.0) {
            "Elevated Temp (${String.format(Locale.US, "%.1f°C", batteryTempC)})" to true
        } else {
            "Nominal (No Throttling)" to false
        }
    }
}
