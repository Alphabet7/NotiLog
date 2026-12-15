package com.veschud.studio

import com.veschud.studio.engine.HudCanvasRenderer
import com.veschud.studio.engine.ProjectStorageEngine
import com.veschud.studio.engine.TelemetryEngine
import com.veschud.studio.model.AppThemeMode
import com.veschud.studio.model.ExportPreset
import com.veschud.studio.model.ExportedFileItem
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.MetricProvenance
import com.veschud.studio.model.ReferenceVideoInfo
import com.veschud.studio.model.SavedProjectState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TelemetryEngineTest {

    @Test
    fun testDesktopParityOn72vPullCsv() {
        val csvFile = File("src/main/assets/vesc_72v_pull_test.csv")
        assertTrue("Bundled 72V pull CSV asset must exist", csvFile.exists())
        val lines = csvFile.readLines()

        val parsed = TelemetryEngine.parseVescCsvLines(lines, "vesc_72v_pull_test.csv")
        assertEquals(887, parsed.rawSamples.size)
        assertEquals(";", parsed.delimiter)

        val config = HudStudioConfig()
        assertEquals("Dark mode must be default on first install", AppThemeMode.DARK, config.appThemeMode)

        val result = TelemetryEngine.rebuildInterpolatedTimeline(parsed, config, 0.0, parsed.logDuration)
        assertEquals(1801, result.frames.size)
        assertEquals(120.0, result.stats.statMaxBatAmps, 0.5)
        assertEquals(219.9, result.stats.statMaxMotAmps, 0.5)
        val syncFrame = result.frames[result.stats.syncPeakFrameIndex]
        assertEquals(201.8, syncFrame.currentMotor, 0.5)

        // Verify Apple Telemetry Pacing holds steady across 9-frame beat at 60fps
        val f224 = result.frames[224]
        assertEquals(20.0, f224.calmSpeedKmh, 1.0)
        assertEquals(59.0, f224.calmCurrentIn, 1.0)
    }

    @Test
    fun testCommaDelimitedAndRegenParsing() {
        val commaCsv = listOf(
            "ms_today,input_voltage,current_motor,current_in,erpm,duty_cycle,temp_fet,temp_motor,speed_meters_per_sec",
            "0,81.4,45.0,18.0,12000,0.42,36.2,48.5,14.5",
            "500,82.9,-118.4,-48.5,10500,0.68,39.4,52.1,12.2",
            "1000,83.2,-82.0,-32.0,8800,0.55,39.0,51.8,9.8"
        )
        val parsed = TelemetryEngine.parseVescCsvLines(commaCsv, "comma_regen_test.csv")
        assertEquals(3, parsed.rawSamples.size)
        assertEquals(",", parsed.delimiter)

        val res = TelemetryEngine.rebuildInterpolatedTimeline(parsed, HudStudioConfig(), 0.0, parsed.logDuration)
        val regenFrame = res.frames[30]
        assertTrue("Regen current should be negative", regenFrame.currentIn < -40.0)
        assertEquals(44.4, regenFrame.speedKmh, 1.0)
    }

    @Test
    fun testConfigJsonPersistenceRoundTrip() {
        val customPreset = ExportPreset(
            id = "custom_1",
            name = "My 4K Overlay",
            description = "Test",
            exportScope = "panel_only",
            panelResMode = "1080p",
            formatId = "png_alpha",
            exportBgMode = "transparent",
            fullCanvasW = 3840,
            fullCanvasH = 2160,
            qualityPct = 98,
            lossless = true,
            antiAliasingLevel = 2,
            sharpnessPct = 40,
            videoBitrateMbps = 36,
            isBuiltIn = false
        )
        val original = HudStudioConfig(
            currentLayout = "side_pillar",
            panelOpacityPct = 28,
            seriesCells = 24,
            appThemeMode = AppThemeMode.LIGHT,
            useDynamicColor = true,
            customPresets = listOf(customPreset)
        )
        val json = original.toJson()
        val restored = HudStudioConfig.fromJson(json)
        assertEquals("side_pillar", restored.currentLayout)
        assertEquals(28, restored.panelOpacityPct)
        assertEquals(24, restored.seriesCells)
        assertEquals(AppThemeMode.LIGHT, restored.appThemeMode)
        assertTrue(restored.useDynamicColor)
        assertEquals(1, restored.customPresets.size)
        assertEquals("My 4K Overlay", restored.customPresets.first().name)
        assertEquals("none", restored.customPresets.first().exportBgMode)

        // Verify v2 defaults: Zoomed HUD Panel, No Fake Backdrop, Only None or Green Screen
        val defaults = HudStudioConfig()
        assertTrue(defaults.previewPanelOnly)
        assertEquals("none", defaults.previewBackdrop)
        assertEquals("none", defaults.exportBgMode)
        assertEquals("W", defaults.powerUnit)
        assertEquals(0, defaults.fontStyleIndex)

        // Verify v1/v2 -> v5 config migration strips fake road/pov backgrounds and switches default power unit to Watts
        val legacyV1Json = """
            {
              "configVersion": 2,
              "powerUnit": "kW",
              "fontStyleIndex": 1,
              "previewBackdrop": "simulated_pov",
              "exportBgMode": "pov",
              "previewPanelOnly": false
            }
        """.trimIndent()
        val migrated = HudStudioConfig.fromJson(legacyV1Json)
        assertEquals(5, migrated.configVersion)
        assertEquals("W", migrated.powerUnit)
        assertEquals(1, migrated.fontStyleIndex)
        assertEquals("none", migrated.previewBackdrop)
        assertEquals("none", migrated.exportBgMode)
        assertTrue(migrated.previewPanelOnly)

        // Verify explicit v3 user choice of kW is preserved across reloads & v4->v5 font migration restores original DIN Bold default
        val v3KwJson = """{"configVersion": 3, "powerUnit": "kW"}"""
        val v3Kw = HudStudioConfig.fromJson(v3KwJson)
        assertEquals(5, v3Kw.configVersion)
        assertEquals("kW", v3Kw.powerUnit)
        val v4ToV5 = HudStudioConfig.fromJson("""{"configVersion": 4, "fontStyleIndex": 0}""")
        assertEquals(0, v4ToV5.fontStyleIndex)
        val v4Swiss = HudStudioConfig.fromJson("""{"configVersion": 4, "fontStyleIndex": 2}""")
        assertEquals(1, v4Swiss.fontStyleIndex)

        // Verify Green Screen survives migration intact
        val legacyGreenJson = """
            {
              "previewBackdrop": "green",
              "exportBgMode": "green",
              "previewPanelOnly": false
            }
        """.trimIndent()
        val migratedGreen = HudStudioConfig.fromJson(legacyGreenJson)
        assertEquals("green", migratedGreen.previewBackdrop)
        assertEquals("green", migratedGreen.exportBgMode)
        assertTrue(migratedGreen.previewPanelOnly)

        // Verify logical & 64-byte CTU / 16-byte macroblock aligned 1080p export dimensions
        val logical = HudCanvasRenderer.getLogicalPanelSize(defaults)
        assertEquals(544, logical.width)
        assertEquals(272, logical.height)
        val exp1080 = HudCanvasRenderer.getPanelOnlyExportSize(logical, defaults)
        assertEquals(2176, exp1080.width)
        assertEquals(1088, exp1080.height)
        assertEquals(0, exp1080.width % 64)
        assertEquals(0, exp1080.height % 16)
    }

    @Test
    fun testSyncOffsetOutOfRangeAndHonestAnalysisProvenance() {
        // 3-second synthetic CSV missing MOSFET/Motor temps intentionally
        val csvLines = listOf(
            "t_ms,voltage,current_in,current_motor,speed_kmh,erpm,duty",
            "0,75.0,10.0,20.0,12.0,3000,0.20",
            "1000,74.0,50.0,90.0,35.0,8500,0.55",
            "2000,72.5,95.0,160.0,62.0,15000,0.88",
            "3000,74.8,5.0,10.0,30.0,7000,0.40"
        )
        val parsed = TelemetryEngine.parseVescCsvLines(csvLines, "no_temp_test.csv")
        assertTrue(parsed.channelAvailability.hasTime)
        assertTrue(parsed.channelAvailability.hasSpeed)
        assertFalse(parsed.channelAvailability.hasTempMosfet)
        assertFalse(parsed.channelAvailability.hasTempMotor)

        val config = HudStudioConfig(targetFps = 10, seriesCells = 20, emaSmoothing = 0.0)
        // Offset telemetry +2.0s into a 6.0s video timeline -> t < 2.0s and t > 5.0s must be out of range!
        val result = TelemetryEngine.rebuildInterpolatedTimeline(
            parsedLog = parsed,
            config = config,
            inTime = 0.0,
            outTime = 6.0,
            telemetryOffsetSec = 2.0,
            timelineDurationOverrideSec = 6.0
        )

        val frameAt0s = result.frames.first()
        val frameAt4s = result.frames[40] // t = 4.0s -> log time = 2.0s -> peak 95A / 62 km/h!
        val frameAt6s = result.frames.last()

        assertTrue("Frame at t=0s before shifted CSV start must flag telemetryOutOfRange", frameAt0s.telemetryOutOfRange)
        assertEquals(0.0, frameAt0s.speedKmh, 0.001)
        assertFalse("Frame at t=4s maps to log t=2s inside CSV", frameAt4s.telemetryOutOfRange)
        assertEquals(62.0, frameAt4s.speedKmh, 2.0)
        assertTrue("Frame at t=6s beyond shifted CSV end must flag telemetryOutOfRange", frameAt6s.telemetryOutOfRange)

        val report = TelemetryEngine.computeAnalysisReport(parsed, result.frames, config)
        val speedEntry = report.metrics.first { it.key == "max_speed" }
        val powerEntry = report.metrics.first { it.key == "peak_power" }
        val mosEntry = report.metrics.first { it.key == "max_mos" }

        assertEquals(MetricProvenance.MEASURED, speedEntry.provenance)
        assertEquals(MetricProvenance.CALCULATED, powerEntry.provenance)
        assertEquals(MetricProvenance.UNAVAILABLE, mosEntry.provenance)
        assertEquals("N/A", mosEntry.formattedValue)
    }

    @Test
    fun testSavedProjectStateRoundTripAndUniqueFilenameCollision() {
        val orig = SavedProjectState(
            projectId = "ride_alpha",
            csvSourceType = "saf_uri",
            csvUriString = "content://com.android.externalstorage.documents/document/primary%3Aride.csv",
            csvDisplayName = "canyon_ride.csv",
            hasCachedCsvCopy = true,
            videoInfo = ReferenceVideoInfo(
                uriString = "content://media/external/video/123",
                displayName = "POV_Ride.mp4",
                durationSec = 124.5,
                width = 3840,
                height = 2160,
                fps = 60
            ),
            telemetrySyncOffsetSec = -1.75,
            inTime = 12.25,
            outTime = 48.50,
            currentFrameIndex = 740,
            config = HudStudioConfig(seriesCells = 24, speedUnit = "mph")
        )
        val restored = SavedProjectState.fromJson(orig.toJson())
        assertNotNull(restored)
        assertEquals("canyon_ride.csv", restored!!.csvDisplayName)
        assertEquals(-1.75, restored.telemetrySyncOffsetSec, 0.0001)
        assertEquals(12.25, restored.inTime, 0.0001)
        assertEquals(48.50, restored.outTime, 0.0001)
        assertEquals(24, restored.config.seriesCells)
        assertEquals("mph", restored.config.speedUnit)
        assertEquals("POV_Ride.mp4", restored.videoInfo?.displayName)

        val tempDir = Files.createTempDirectory("vesc_unique_test").toFile()
        try {
            val first = ProjectStorageEngine.resolveUniqueExportFile(tempDir, "hud_clip.mp4")
            assertEquals("hud_clip.mp4", first.name)
            first.writeText("dummy")
            val second = ProjectStorageEngine.resolveUniqueExportFile(tempDir, "hud_clip.mp4")
            assertEquals("hud_clip_01.mp4", second.name)
            second.writeText("dummy")
            val third = ProjectStorageEngine.resolveUniqueExportFile(tempDir, "hud_clip.mp4")
            assertEquals("hud_clip_02.mp4", third.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testPlaybackResumesFromSeekedFrameInsteadOfResettingToStart() {
        // Seeked to frame 600 (10.0s in 60fps 30s clip): hitting Play must continue forward from 600, NOT reset to 0.
        val (acc1, idx1) = TelemetryEngine.stepPlaybackCursor(
            currentFrameIndex = 600,
            lastFrameIndex = 1800,
            targetFps = 60,
            playbackRate = 1.0,
            inTimeSec = 0.0,
            outTimeSec = 30.0,
            dtSeconds = 0.05,
            carryCursor = -1.0
        )
        assertEquals(603, idx1)
        assertTrue("Accumulator must continue near 603", acc1 >= 603.0 && acc1 < 604.0)

        // Scrubbed beyond outTime (frame 1500 = 25s when Out = 15s = 900): clicking Play plays forward from 1500!
        val (_, idxPastTrim) = TelemetryEngine.stepPlaybackCursor(
            currentFrameIndex = 1500,
            lastFrameIndex = 1800,
            targetFps = 60,
            playbackRate = 1.0,
            inTimeSec = 0.0,
            outTimeSec = 15.0,
            dtSeconds = 0.1,
            carryCursor = -1.0
        )
        assertEquals(1506, idxPastTrim)

        // Pressing Play right at the exact trim end wraps smoothly back to In point
        val (_, idxWrapped) = TelemetryEngine.stepPlaybackCursor(
            currentFrameIndex = 900,
            lastFrameIndex = 1800,
            targetFps = 60,
            playbackRate = 1.0,
            inTimeSec = 5.0,
            outTimeSec = 15.0,
            dtSeconds = 0.05,
            carryCursor = -1.0
        )
        assertEquals(303, idxWrapped)
    }

    @Test
    fun testExportedFileItemJsonPreservesMediaStoreUri() {
        val withUri = ExportedFileItem(
            id = "exp_1",
            path = "/storage/emulated/0/Android/data/com.veschud.studio/files/exports/clip.mp4",
            name = "clip.mp4",
            formatLabel = "MP4",
            codecLabel = "MP4 (H.264)",
            dimensions = "1088x544",
            fps = 60,
            durationSec = 2.0,
            sizeBytes = 1_234_567L,
            timestampMs = 1_700_000_000_000L,
            mimeType = "video/mp4",
            mediaStoreUri = "content://media/external/video/media/9042"
        )
        val restoredWithUri = ExportedFileItem.fromJson(withUri.toJson())
        assertEquals("exp_1", restoredWithUri.id)
        assertEquals("content://media/external/video/media/9042", restoredWithUri.mediaStoreUri)
        assertEquals("clip.mp4", restoredWithUri.name)

        val withoutUri = withUri.copy(id = "exp_2", mediaStoreUri = null)
        val jsonWithout = withoutUri.toJson()
        assertFalse(jsonWithout.has("mediaStoreUri"))
        val restoredWithoutUri = ExportedFileItem.fromJson(jsonWithout)
        assertNull(restoredWithoutUri.mediaStoreUri)
    }

    @Test
    fun testTripDistanceAndEnergyMatchAverages() {
        val csvFile = File("src/main/assets/vesc_72v_pull_test.csv")
        val parsed = TelemetryEngine.parseVescCsvLines(csvFile.readLines(), "vesc_72v_pull_test.csv")
        val cfg = HudStudioConfig()
        val res = TelemetryEngine.rebuildInterpolatedTimeline(parsed, cfg, 0.0, parsed.logDuration)
        val report = TelemetryEngine.computeAnalysisReport(parsed, res.frames, cfg)
        val frames = res.frames.filter { !it.telemetryOutOfRange }
        val span = frames.last().t - frames.first().t
        val expectedKm = frames.map { it.speedKmh }.average() * span / 3600.0
        val dist = report.metrics.first { it.key == "trip_distance" }
        val km = dist.formattedValue.substringBefore(' ').toDouble()
        assertEquals("distance ≈ average speed × time", expectedKm, km, expectedKm * 0.05 + 0.01)
        assertTrue(dist.formattedValue.endsWith(" km"))
        val eff = report.metrics.first { it.key == "efficiency" }
        assertTrue("efficiency in Wh/km: ${eff.formattedValue}", eff.formattedValue.endsWith(" Wh/km"))
        val mph = TelemetryEngine.computeAnalysisReport(parsed, res.frames, cfg.copy(speedUnit = "mph"))
        assertTrue(mph.metrics.first { it.key == "trip_distance" }.formattedValue.endsWith(" mi"))
    }

    @Test
    fun testAnalysisReportFormatsPowerInWattsByDefault() {
        val csvFile = File("src/main/assets/vesc_72v_pull_test.csv")
        val parsed = TelemetryEngine.parseVescCsvLines(csvFile.readLines(), "vesc_72v_pull_test.csv")
        val cfg = HudStudioConfig()
        val res = TelemetryEngine.rebuildInterpolatedTimeline(parsed, cfg, 0.0, parsed.logDuration)
        val report = TelemetryEngine.computeAnalysisReport(parsed, res.frames, cfg)
        val powerMetric = report.metrics.firstOrNull { it.key == "peak_power" }
        assertNotNull(powerMetric)
        assertTrue("Peak power should default to Watts (W): ${powerMetric?.formattedValue}", powerMetric!!.formattedValue.endsWith(" W"))
    }

    @Test
    fun testSecurityOtaHostPinningAndExportPathConfinement() {
        // OTA URL pinning: allow only exact HTTPS OTA host
        assertTrue(com.veschud.studio.update.AppUpdater.isTrustedUrl("https://github.com/Alphabet7/NotiLog/releases/download/hudstudio-v1.5/hudstudio-1.5.apk"))
        assertTrue(com.veschud.studio.update.AppUpdater.isTrustedUrl("https://release-assets.githubusercontent.com/x"))
        assertFalse(com.veschud.studio.update.AppUpdater.isTrustedUrl("http://github.com/a.apk"))
        assertFalse(com.veschud.studio.update.AppUpdater.isTrustedUrl("https://evil.com/a.apk"))
        assertFalse(com.veschud.studio.update.AppUpdater.isTrustedUrl("https://github.com.evil.com/a.apk"))
        assertFalse(com.veschud.studio.update.AppUpdater.isTrustedUrl("https://github.com@evil.com/a.apk"))

        // Export path confinement: sanitize traversal attempts into target dir
        val tmpDir = Files.createTempDirectory("vesc_sec_test").toFile()
        try {
            val f = ProjectStorageEngine.resolveUniqueExportFile(tmpDir, "../../etc/passwd.mp4")
            assertTrue(f.canonicalPath.startsWith(tmpDir.canonicalPath + File.separator))
            assertEquals("passwd.mp4", f.name)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun testUpdateNotificationDeduplication() {
        // First time seeing v2.5.6 -> should post
        assertTrue(com.veschud.studio.update.UpdateNotificationManager.shouldPostForVersion(0, 256, force = false))
        // Already notified for v2.5.6 -> skip duplicate alert
        assertFalse(com.veschud.studio.update.UpdateNotificationManager.shouldPostForVersion(256, 256, force = false))
        // Older or invalid versionCode -> skip
        assertFalse(com.veschud.studio.update.UpdateNotificationManager.shouldPostForVersion(256, 255, force = false))
        assertFalse(com.veschud.studio.update.UpdateNotificationManager.shouldPostForVersion(0, 0, force = false))
        // Next version pushed (v2.5.7) -> post again
        assertTrue(com.veschud.studio.update.UpdateNotificationManager.shouldPostForVersion(256, 257, force = false))
        // Explicit force notify overrides deduplication for valid versionCode
        assertTrue(com.veschud.studio.update.UpdateNotificationManager.shouldPostForVersion(256, 256, force = true))
    }

    @Test
    fun testScrollMotionBlurVelocityCurveAndConfigPersistence() {
        // Below deadzone -> 0 blur (razor sharp while reading)
        assertEquals(0f, com.veschud.studio.ui.components.ScrollMotionBlurMath.computeBlurDp(0f), 0.0001f)
        assertEquals(0f, com.veschud.studio.ui.components.ScrollMotionBlurMath.computeBlurDp(350f), 0.0001f)
        assertEquals(0f, com.veschud.studio.ui.components.ScrollMotionBlurMath.computeBlurDp(-420f), 0.0001f)

        // Moderate vs fast fling -> monotonically increases and respects tasteful cap
        val mid = com.veschud.studio.ui.components.ScrollMotionBlurMath.computeBlurDp(1400f)
        val fast = com.veschud.studio.ui.components.ScrollMotionBlurMath.computeBlurDp(3200f)
        val extreme = com.veschud.studio.ui.components.ScrollMotionBlurMath.computeBlurDp(9000f)
        assertTrue("Moderate fling should produce subtle blur: $mid", mid > 1.0f && mid < fast)
        assertTrue("Fast fling should scale smoothly below cap: $fast", fast > mid && fast <= 6.5f)
        assertEquals(6.5f, extreme, 0.001f)

        // Default OFF + 100% intensity + Simple UI mode default + JSON persistence round-trip
        val defaultCfg = HudStudioConfig()
        assertFalse(defaultCfg.advancedMode)
        assertFalse(defaultCfg.enableScrollMotionBlur)
        assertEquals(100, defaultCfg.scrollMotionBlurPct)
        val enabledRestored = HudStudioConfig.fromJson(
            defaultCfg.copy(advancedMode = true, enableScrollMotionBlur = true, scrollMotionBlurPct = 175).toJson()
        )
        assertTrue(enabledRestored.advancedMode)
        assertTrue(enabledRestored.enableScrollMotionBlur)
        assertEquals(175, enabledRestored.scrollMotionBlurPct)
    }

    @Test
    fun testPanelSwipeHapticResolverMatchesCobraLink() {
        assertEquals(
            com.veschud.studio.ui.PageGlideDirection.FORWARD,
            com.veschud.studio.ui.PanelSwipeHapticResolver.resolveGlide(
                previousPage = 0,
                currentPage = 1,
                lastTappedTab = -1
            )
        )
        assertEquals(
            com.veschud.studio.ui.PageGlideDirection.BACKWARD,
            com.veschud.studio.ui.PanelSwipeHapticResolver.resolveGlide(
                previousPage = 2,
                currentPage = 1,
                lastTappedTab = -1
            )
        )
        assertEquals(
            com.veschud.studio.ui.PageGlideDirection.NONE,
            com.veschud.studio.ui.PanelSwipeHapticResolver.resolveGlide(
                previousPage = 0,
                currentPage = 2,
                lastTappedTab = 2
            )
        )
        assertEquals(
            com.veschud.studio.ui.PageGlideDirection.NONE,
            com.veschud.studio.ui.PanelSwipeHapticResolver.resolveGlide(
                previousPage = 1,
                currentPage = 1,
                lastTappedTab = -1
            )
        )
    }

    @Test
    fun testBlankCellsHoldRealReadingsInsteadOfInventedDefaults() {
        val csv = listOf(
            "ms_today;input_voltage;current_in;temp_mosfet",
            "0;80.0;10.0;41.0",
            "100;;12.0;",
            "200;79.5;;42.0"
        )
        val parsed = TelemetryEngine.parseVescCsvLines(csv, "gaps.csv")
        assertEquals(80.0, parsed.rawSamples[1].inputVoltage, 1e-9) // held, not 72 V
        assertEquals(41.0, parsed.rawSamples[1].tempMosfet, 1e-9)   // held, not 35 °C
        assertEquals(12.0, parsed.rawSamples[2].currentIn, 1e-9)
        assertFalse("No motor temp column -> reported unavailable", parsed.channelAvailability.hasTempMotor)
        assertFalse("No motor current column -> not faked from battery current", parsed.channelAvailability.hasCurrentMotor)
    }

    @Test
    fun testGpsSpeedPreferredAndMidnightUnwrapped() {
        val csv = listOf(
            "ms_today;input_voltage;speed_meters_per_sec;gnss_gVel",
            "86399000;80.0;30.0;10.0",
            "86399500;80.0;30.0;10.5",
            "500;80.0;30.0;11.0"
        )
        val parsed = TelemetryEngine.parseVescCsvLines(csv, "midnight.csv")
        assertEquals(36.0, parsed.rawSamples[0].speedKmh, 1e-6) // GPS 10 m/s, not motor 30 m/s
        assertTrue("Timeline must stay increasing across midnight", parsed.rawSamples[2].t > parsed.rawSamples[1].t)
        assertEquals(1.5, parsed.logDuration, 0.01)
    }

    @Test
    fun testUpdaterPicksNewestReleaseForThisAppOnly() {
        val json = """[
          {"tag_name":"hudstudio-v1.40","draft":false,"prerelease":false,"assets":[{"name":"hudstudio-1.40.apk","browser_download_url":"https://github.com/a/b/releases/download/x/hudstudio-1.40.apk","size":10,"digest":"sha256:AB"}]},
          {"tag_name":"cobralink-v1.99","draft":false,"assets":[{"name":"cobralink-1.99.apk","browser_download_url":"https://github.com/x.apk","size":1}]},
          {"tag_name":"hudstudio-v1.41","draft":false,"assets":[{"name":"hudstudio-1.41.apk","browser_download_url":"https://github.com/a/b/releases/download/y/hudstudio-1.41.apk","size":11}]}
        ]"""
        val best = com.veschud.studio.update.AppUpdater.parseNewest(json, "hudstudio")
        assertNotNull(best)
        assertEquals(141, best!!.versionCode)
        assertEquals("1.41", best.versionName)
    }
}
