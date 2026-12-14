package com.cobralink.app.protocol

import com.cobralink.app.ble.BleTraceLog
import com.cobralink.app.ble.CastleBleClient
import com.cobralink.app.ble.CastleOpcodes
import com.cobralink.app.ble.CastlePackets
import com.cobralink.app.ble.CastleUuids
import com.cobralink.app.ble.LinkState
import com.cobralink.app.ble.LockState
import kotlinx.coroutines.delay
import kotlin.math.ceil

data class LinkStatus(
    val linkState: LinkState,
    val lockState: LockState,
    val rawBytes: ByteArray
)

data class SessionHeaderInfo(
    val index: Int,
    val head: Int,
    val byteLength: Int,
    val extraByte11: Int,
    val extraByte12: Int
)

/**
 * Castle B-Link / Cobra 5HV BLE protocol implementation.
 * Phase 2/3 supports read-only telemetry/logs plus safe, read-back-verified Program EEPROM writes
 * (ERASE_PROGRAM_VALS 0x0A -> SET_PROGRAM_VALS 0x0B -> read-back verify) and 1536B Throttle/Brake/Reverse
 * Curve reads & writes (REQ_THROTTLE_VALS 0x0E / ERASE_THROTTLE_VALS 0x0C / SET_THROTTLE_VALS 0x0D).
 * Firmware flashing and PSOC log-erase commands remain excluded.
 */
class CastleProtocol(
    private val ble: CastleBleClient,
    private val trace: BleTraceLog
) {
    suspend fun readLinkState(): LinkStatus {
        val req = CastlePackets.buildControl(CastleOpcodes.CTRL_REQ_LINK_STATE)
        val resp = ble.transact(
            CastleUuids.CHAR_CONTROL,
            req,
            label = CastleOpcodes.labelControl(CastleOpcodes.CTRL_REQ_LINK_STATE),
            settleDelayMs = 25L
        )
        val link = if (resp.size > 1) LinkState.fromByte(resp[1].toInt()) else LinkState.ERROR
        val lock = if (resp.size > 2) LockState.fromByte(resp[2].toInt()) else LockState.UNKNOWN
        trace.info("LINK_STATE", "Link=${link.label}, Lock=${lock.label}")
        return LinkStatus(link, lock, resp)
    }

    /**
     * Mirrors Castle Link 2's BLELink::resetLink() to transition the ESC out of normal RC receiver
     * passthrough mode (RX_Norm = 0x80 / RX_LinkLive = 0x81) into Castle Link programming mode
     * (Established = 0x01), which is required before reading EEPROM settings or data logs.
     */
    suspend fun ensureCastleLinkEstablished(
        initialState: LinkState,
        onStateUpdate: (LinkState, LockState) -> Unit = { _, _ -> }
    ): LinkStatus {
        var current = if (initialState == LinkState.ESTABLISHED) {
            trace.info("LINK_RESET", "ESC link is already Established (0x01)")
            return LinkStatus(LinkState.ESTABLISHED, LockState.OPEN, ByteArray(0))
        } else if (initialState.isRxPassthrough) {
            LinkStatus(initialState, LockState.OPEN, ByteArray(0))
        } else {
            val polled = readLinkState()
            onStateUpdate(polled.linkState, polled.lockState)
            if (polled.linkState == LinkState.ESTABLISHED) {
                trace.info("LINK_RESET", "ESC link is already Established (0x01)")
                return polled
            }
            polled
        }

        // Phase 1: If in RX_Norm (0x80) or RX_LinkLive (0x81), send HotResetLink (0xF7 0x40) IMMEDIATELY
        // before any CLSC traffic can drop CLBLE2 into Connecting (0x00)
        if (current.linkState.isRxPassthrough || initialState.isRxPassthrough) {
            trace.info("LINK_RESET", "ESC is in ${current.linkState.label} — sending SET_LINK_STATE(HotResetLink=0x40)…")
            val hotResetReq = CastlePackets.buildSetLinkState(LinkState.HOT_RESET_LINK)
            val hotResetResp = ble.transact(
                CastleUuids.CHAR_CONTROL,
                hotResetReq,
                label = "SET_LINK_STATE(HotReset=0x40)",
                settleDelayMs = 40L,
                timeoutMs = 3000L,
                retries = 1
            )
            if (hotResetResp.size > 2) {
                val l = LinkState.fromByte(hotResetResp[1].toInt())
                val k = LockState.fromByte(hotResetResp[2].toInt())
                trace.info("LINK_RESET", "HotReset ack: Link=${l.label}, Lock=${k.label}")
                onStateUpdate(l, k)
                if (l == LinkState.ESTABLISHED) {
                    return LinkStatus(l, k, hotResetResp)
                }
            }

            // Poll CTRL_REQ_LINK_STATE 3 quick times (~0.5s) in case the ESC hot-resets on its own;
            // on Cobra 5HV already in RX Mode (0x80), arm power-cycle auto-reconnect immediately instead of blocking 3+ seconds!
            for (attempt in 1..3) {
                delay(120L)
                current = readLinkState()
                onStateUpdate(current.linkState, current.lockState)
                if (current.linkState == LinkState.ESTABLISHED) {
                    trace.info("LINK_RESET", "HotResetLink succeeded! ESC entered Established (0x01) on poll #$attempt")
                    return current
                }
            }
            trace.info("LINK_RESET", "ESC stayed in ${current.linkState.label} after quick HotReset check — arming instant power-cycle auto-reconnect")
            return current
        }

        // Phase 2: If link started in Connecting (0x00) rather than RX Mode, try one quick Connecting reset
        trace.info("LINK_RESET", "Trying SET_LINK_STATE(Connecting=0x00) check…")
        val connReq = CastlePackets.buildSetLinkState(LinkState.CONNECTING)
        val connResp = ble.transact(
            CastleUuids.CHAR_CONTROL,
            connReq,
            label = "SET_LINK_STATE(Connecting=0x00)",
            settleDelayMs = 25L,
            timeoutMs = 3000L,
            retries = 1
        )
        if (connResp.size > 2) {
            val l = LinkState.fromByte(connResp[1].toInt())
            val k = LockState.fromByte(connResp[2].toInt())
            onStateUpdate(l, k)
            if (l == LinkState.ESTABLISHED) {
                trace.info("LINK_RESET", "ESC entered Established (0x01) immediately after Connecting reset")
                return LinkStatus(l, k, connResp)
            }
        }

        delay(120L)
        current = readLinkState()
        onStateUpdate(current.linkState, current.lockState)
        if (current.linkState == LinkState.ESTABLISHED) {
            trace.info("LINK_RESET", "ESC entered Established (0x01) on Connecting poll")
            return current
        }

        trace.info("LINK_RESET", "ESC remained in ${current.linkState.label} — power-cycle ESC while connected (auto-reconnect armed)")
        return current
    }

    suspend fun queryBlinkVersion(): String {
        val req = CastlePackets.buildClassic(CastleOpcodes.LINK_REQ_VERSION, address = 0)
        val resp = ble.transact(
            CastleUuids.CHAR_CLASSIC,
            req,
            label = CastleOpcodes.labelClassic(CastleOpcodes.LINK_REQ_VERSION),
            settleDelayMs = 35L,
            retries = 1
        )
        val body = CastlePackets.getClassicBody(resp)
        val versionStr = buildString {
            for (b in body) {
                val c = b.toInt() and 0xFF
                if (c in 0x20..0x7E) append(c.toChar())
            }
        }.trim()
        trace.info("BLINK_FW", "B-Link version: '$versionStr' (checksumOk=${CastlePackets.verifyClassicChecksum(resp)})")
        return versionStr
    }

    suspend fun unlockWithPin(pin: String): LinkStatus {
        val before = readLinkState()
        if (before.lockState == LockState.OPEN) {
            trace.info("AUTH", "B-Link is already unlocked")
            return before
        }

        // Step 1: Request challenge (with ControlPacket wire XOR mask)
        val challengeReq = com.cobralink.app.ble.PasscodeCrypto.buildChallengeRequest()
        val challengeResp = ble.transact(
            CastleUuids.CHAR_CONTROL,
            challengeReq,
            label = CastleOpcodes.labelControl(CastleOpcodes.CTRL_REQ_PASSCODE_CHALLENGE),
            settleDelayMs = 30L
        )

        // Step 2: Compute & send passcode answer (with ControlPacket wire XOR mask)
        val answerPkt = com.cobralink.app.ble.PasscodeCrypto.buildPasscodeAnswer(challengeResp, pin)
        val answerResp = ble.transact(
            CastleUuids.CHAR_CONTROL,
            answerPkt,
            label = CastleOpcodes.labelControl(CastleOpcodes.CTRL_PASSCODE_ANSWER),
            settleDelayMs = 60L
        )

        // Passcode_Answer response is itself a Req_Link_State packet with updated lock byte
        if (answerResp.size > 2 && (answerResp[0].toInt() and 0xFF) == CastleOpcodes.CTRL_REQ_LINK_STATE) {
            val immediateLock = LockState.fromByte(answerResp[2].toInt())
            val immediateLink = LinkState.fromByte(answerResp[1].toInt())
            if (immediateLock == LockState.OPEN) {
                trace.info("AUTH", "B-Link unlocked immediately! (Link=${immediateLink.label})")
                return LinkStatus(immediateLink, immediateLock, answerResp)
            }
        }

        delay(80L)
        val after = readLinkState()
        if (after.lockState == LockState.OPEN) {
            trace.info("AUTH", "B-Link unlocked successfully with PIN")
        } else {
            trace.error("AUTH", "B-Link remained ${after.lockState.label} — verify 4-digit PIN")
        }
        return after
    }

    suspend fun queryFirmwareVersion(): String {
        val req = CastlePackets.buildClassic(CastleOpcodes.REQ_BOOTLOADER_VER, address = 0)
        val resp = ble.transact(
            CastleUuids.CHAR_CLASSIC,
            req,
            label = CastleOpcodes.labelClassic(CastleOpcodes.REQ_BOOTLOADER_VER),
            settleDelayMs = 35L
        )
        val body = CastlePackets.getClassicBody(resp)
        val versionStr = buildString {
            for (b in body) {
                val c = b.toInt() and 0xFF
                if (c in 0x20..0x7E) append(c.toChar())
            }
        }.trim()
        trace.info("ESC_FW", "Firmware/Bootloader ID: '$versionStr' (checksumOk=${CastlePackets.verifyClassicChecksum(resp)})")
        return versionStr
    }

    /**
     * Reads ESC EEPROM settings memory (40 bytes for Cobra 5HV) via 8-byte ClassicPacket
     * (REQ_PROGRAM_VALS = 0x06 on CLSC, open-drain 0xFF body fill).
     * Requires LinkState == ESTABLISHED (0x01); does NOT blindly probe CHAR_LARGE on uniform 0xFF
     * responses so Android's ATT layer never gets wedged by a hanging LARG read.
     */
    suspend fun readSettingsMemory(memSize: Int = 40): ByteArray {
        val result = ByteArray(memSize)
        val numBlocks = (memSize + 7) / 8
        for (block in 0 until numBlocks) {
            val req = CastlePackets.buildClassic(CastleOpcodes.REQ_PROGRAM_VALS, address = block)
            val resp = ble.transact(
                CastleUuids.CHAR_CLASSIC,
                req,
                label = "REQ_PROGRAM_VALS(C@$block)",
                settleDelayMs = 15L
            )
            val body = CastlePackets.getClassicBody(resp)
            val dstOffset = block * 8
            val copyLen = minOf(body.size, memSize - dstOffset)
            if (copyLen > 0) System.arraycopy(body, 0, result, dstOffset, copyLen)
        }
        val allZero = result.all { it.toInt() == 0 }
        val allFf = result.all { (it.toInt() and 0xFF) == 0xFF }
        trace.info(
            "SETTINGS",
            "Read ${result.size}B EEPROM via Classic ($numBlocks blocks, allZero=$allZero, allFF=$allFf): ${CastlePackets.toHex(result, 48)}"
        )
        if (allFf) {
            trace.warn("SETTINGS", "EEPROM returned all 0xFF — ESC may not be in Established (0x01) Castle Link mode yet")
        }
        return result
    }

    /**
     * Safely writes ESC Program Settings EEPROM using the exact Castle Link 2 sequence
     * verified against `UserController::sendProfileToLink` / `SettingsProfile::getSettingsPackets`:
     *   1. Verify LinkState == ESTABLISHED (0x01) & LockState == OPEN (0x01).
     *   2. Send ClassicPacket ERASE_PROGRAM_VALS (0x0A, addr=0, open-drain 0xFF body)
     *      with exact 1500ms postSendDelay between BLE write and BLE read; expect ACK (0x81).
     *   3. Send SET_PROGRAM_VALS (0x0B):
     *      - Prefer single LargeClassicPacket on CHAR_LARGE (exact Castle Link 2 `getSettingsPackets` format:
     *        `02 00 00 <len> 0B FF FF FF <payload>`), falling back to sequential 8B Classic blocks if needed.
     *   4. Wait for Cobra 5HV PSOC flash-page commit (hardware trace showed 250ms is too early and reads
     *      the pre-commit page while the new value commits ~1–2s later!), polling read-back up to 3 times
     *      until 100% byte-for-byte verified!
     */
    suspend fun writeSettingsMemoryAndVerify(
        newEeprom: ByteArray,
        onProgress: (String) -> Unit = {}
    ): ByteArray {
        require(newEeprom.size >= 8 && newEeprom.size % 8 == 0) {
            "EEPROM payload must be a positive multiple of 8 bytes (got ${newEeprom.size})"
        }
        require(!newEeprom.all { (it.toInt() and 0xFF) == 0xFF }) {
            "Refusing to write all-0xFF blank EEPROM buffer"
        }

        // 1. Confirm live Castle Link mode before erasing!
        onProgress("Verifying Castle Link connection…")
        val linkStatus = readLinkState()
        if (linkStatus.lockState != LockState.OPEN) {
            error("B-Link is locked (${linkStatus.lockState.label}) — unlock before writing settings")
        }
        if (linkStatus.linkState != LinkState.ESTABLISHED) {
            error("ESC is in ${linkStatus.linkState.label} — must be Established (0x01) before writing settings")
        }

        val numBlocks = newEeprom.size / 8
        trace.info(
            "SETTINGS_WRITE",
            "Starting verified EEPROM write (${newEeprom.size}B / $numBlocks blocks): ${CastlePackets.toHex(newEeprom, 48)}"
        )

        // 2. Erase Program EEPROM with exact Castle Link 2 1500ms postSendDelay
        onProgress("Erasing ESC settings EEPROM (1.5s)…")
        val eraseReq = CastlePackets.buildClassic(CastleOpcodes.ERASE_PROGRAM_VALS, address = 0)
        val eraseResp = ble.transact(
            CastleUuids.CHAR_CLASSIC,
            eraseReq,
            label = "ERASE_PROGRAM_VALS",
            settleDelayMs = 1500L,
            timeoutMs = 5000L,
            retries = 2
        )
        val eraseCsumOk = CastlePackets.verifyClassicChecksum(eraseResp)
        val eraseAck = eraseResp.size > 1 && (eraseResp[1].toInt() and 0xFF) == CastleOpcodes.CLASSIC_ACK
        trace.info(
            "SETTINGS_WRITE",
            "ERASE_PROGRAM_VALS reply (ack=$eraseAck, checksumOk=$eraseCsumOk): ${CastlePackets.toHex(eraseResp, 13)}"
        )

        // 3. Write settings payload: prefer Castle Link 2's exact LargeClassicPacket on CHAR_LARGE
        // (atomic 40B transfer on CLBLE2), with seamless fallback to 8B Classic blocks.
        var wroteViaLarge = false
        if (newEeprom.size <= 128 &&
            ble.hasCharacteristic(CastleUuids.CHAR_LARGE) &&
            ble.negotiatedMtu.value >= 140
        ) {
            onProgress("Writing ${newEeprom.size}B settings packet (Large)…")
            try {
                val largeReq = CastlePackets.buildLargeClassic(
                    opcode = CastleOpcodes.SET_PROGRAM_VALS,
                    address = 0,
                    numBytes = newEeprom.size,
                    payload = newEeprom
                )
                val largeResp = ble.transact(
                    CastleUuids.CHAR_LARGE,
                    largeReq,
                    label = "SET_PROGRAM_VALS(LARG ${newEeprom.size}B)",
                    settleDelayMs = 120L,
                    timeoutMs = 5000L,
                    retries = 1
                )
                val respOp = if (largeResp.size > 4) largeResp[4].toInt() and 0xFF else -1
                trace.info(
                    "SETTINGS_WRITE",
                    "Large SET_PROGRAM_VALS reply (${largeResp.size}B, op=0x%02X): ${CastlePackets.toHex(largeResp, 16)}".format(respOp)
                )
                wroteViaLarge = true
            } catch (e: Exception) {
                trace.warn("SETTINGS_WRITE", "Large SET_PROGRAM_VALS failed (${e.message}) — falling back to Classic 8B blocks")
            }
        }

        if (!wroteViaLarge) {
            for (block in 0 until numBlocks) {
                onProgress("Writing settings block ${block + 1}/$numBlocks…")
                val slice = newEeprom.copyOfRange(block * 8, (block + 1) * 8)
                val writeReq = CastlePackets.buildClassic(
                    opcode = CastleOpcodes.SET_PROGRAM_VALS,
                    address = block,
                    body = slice
                )
                val writeResp = ble.transact(
                    CastleUuids.CHAR_CLASSIC,
                    writeReq,
                    label = "SET_PROGRAM_VALS(C@$block)",
                    settleDelayMs = 65L,
                    timeoutMs = 3500L,
                    retries = 2
                )
                val ack = writeResp.size > 1 && (writeResp[1].toInt() and 0xFF) == CastleOpcodes.CLASSIC_ACK
                trace.info(
                    "SETTINGS_WRITE",
                    "Block $block/$numBlocks written (ack=$ack, checksumOk=${CastlePackets.verifyClassicChecksum(writeResp)})"
                )
            }
        }

        // 4. Wait for Cobra 5HV PSOC flash-page commit, then verify byte-for-byte!
        // Real hardware trace (v0.2.0) proved reading back at 250ms can catch the pre-commit page
        // while the new page finishes committing ~0.7–1.5s later. Poll up to 3 times safely.
        val verifyDelaysMs = longArrayOf(750L, 1200L, 1500L)
        var lastRead = ByteArray(0)
        for ((idx, waitMs) in verifyDelaysMs.withIndex()) {
            onProgress(
                if (idx == 0) "Waiting for ESC flash commit & verifying…"
                else "Re-checking ESC flash commit (${idx + 1}/${verifyDelaysMs.size})…"
            )
            delay(waitMs)
            lastRead = readSettingsMemory(newEeprom.size)
            if (lastRead.contentEquals(newEeprom)) {
                trace.info(
                    "SETTINGS_WRITE",
                    "Verified 100% byte-for-byte match across all ${newEeprom.size}B on check #${idx + 1} (via ${if (wroteViaLarge) "LARG" else "CLSC"})!"
                )
                return lastRead
            }
            trace.warn("SETTINGS_WRITE", "Verify check #${idx + 1}/${verifyDelaysMs.size} still sees pre-commit bytes — waiting for flash commit…")
        }

        val mismatches = buildList {
            for (i in newEeprom.indices) {
                val exp = newEeprom[i].toInt() and 0xFF
                val got = if (i < lastRead.size) lastRead[i].toInt() and 0xFF else -1
                if (exp != got) add("@$i:exp=%02X/got=%02X".format(exp, got))
            }
        }
        val msg = "EEPROM read-back mismatch after 3 checks on ${mismatches.size} byte(s): ${mismatches.take(8).joinToString(", ")}"
        trace.error("SETTINGS_WRITE", msg)
        error(msg)
    }

    /**
     * Reads ESC Throttle/Brake/Reverse Curve EEPROM memory (1536 bytes for Cobra 5HV:
     * Forward 0..511, Brake 512..1023, Reverse 1024..1535) using Castle Link 2's exact
     * REQ_THROTTLE_VALS (0x0E) LargeClassicPacket sequence (12 × 128B at addresses 0, 16, ..., 176),
     * with seamless Classic 8B fallback if CHAR_LARGE is unavailable.
     */
    suspend fun readThrottleCurvesMemory(
        memSize: Int = 1536,
        preferLargePackets: Boolean = true,
        onProgress: (readBytes: Int, totalBytes: Int) -> Unit = { _, _ -> }
    ): ByteArray {
        val result = ByteArray(memSize)
        var readSoFar = 0
        var useLarge = preferLargePackets &&
            ble.hasCharacteristic(CastleUuids.CHAR_LARGE) &&
            ble.negotiatedMtu.value >= 140

        if (useLarge) {
            var offset = 0
            while (offset < memSize) {
                val chunkLen = minOf(128, memSize - offset)
                val blockAddr = offset / 8 // 1 address unit = 8 bytes (0, 16, 32, ..., 176)
                try {
                    val req = CastlePackets.buildLargeClassic(
                        opcode = CastleOpcodes.REQ_THROTTLE_VALS,
                        address = blockAddr,
                        numBytes = chunkLen
                    )
                    val resp = ble.transact(
                        CastleUuids.CHAR_LARGE,
                        req,
                        label = "REQ_THROTTLE_VALS(L@$blockAddr)",
                        settleDelayMs = 10L,
                        timeoutMs = 5000L,
                        retries = 1
                    )
                    val payload = CastlePackets.getLargeBody(resp, chunkLen)
                    if (payload.size < chunkLen) error("Short Large throttle payload (${payload.size}B < ${chunkLen}B)")
                    System.arraycopy(payload, 0, result, offset, chunkLen)
                    offset += chunkLen
                    readSoFar = offset
                    onProgress(readSoFar, memSize)
                } catch (e: Exception) {
                    trace.warn("CURVES", "Large REQ_THROTTLE_VALS failed at @$blockAddr (${e.message}); falling back to Classic 8B")
                    useLarge = false
                    break
                }
            }
        }

        if (!useLarge && readSoFar < memSize) {
            var blockAddr = readSoFar / 8
            while (readSoFar < memSize) {
                val req = CastlePackets.buildClassic(CastleOpcodes.REQ_THROTTLE_VALS, address = blockAddr)
                val resp = ble.transact(
                    CastleUuids.CHAR_CLASSIC,
                    req,
                    label = "REQ_THROTTLE_VALS(C@$blockAddr)",
                    settleDelayMs = 25L
                )
                val body = CastlePackets.getClassicBody(resp)
                val expectedLen = minOf(8, memSize - readSoFar)
                if (body.size < expectedLen) {
                    error("Short Classic curve packet at @$blockAddr (${body.size}B < ${expectedLen}B)")
                }
                System.arraycopy(body, 0, result, readSoFar, expectedLen)
                readSoFar += expectedLen
                blockAddr++
                onProgress(readSoFar, memSize)
            }
        }

        val allZero = result.all { it.toInt() == 0 }
        val allFf = result.all { (it.toInt() and 0xFF) == 0xFF }
        trace.info(
            "CURVES",
            "Read ${result.size}B throttle/brake/reverse curves (via ${if (useLarge) "LARG" else "CLSC"}, allZero=$allZero, allFF=$allFf): head=${CastlePackets.toHex(result, 16)}"
        )
        return result
    }

    /**
     * Safely writes 1536B Throttle/Brake/Reverse Curve EEPROM memory using Castle Link 2's exact
     * sequence (`ERASE_THROTTLE_VALS` 0x0C with 1500ms settle -> `SET_THROTTLE_VALS` 0x0D over
     * CHAR_LARGE in 128B blocks with Classic 8B fallback -> PSOC flash-commit read-back verify).
     */
    suspend fun writeThrottleCurvesAndVerify(
        newCurves: ByteArray,
        onProgress: (String) -> Unit = {},
        onFraction: (Float) -> Unit = {}
    ): ByteArray {
        require(newCurves.size >= 512 && newCurves.size % 8 == 0) {
            "Curve payload must be a positive multiple of 8 bytes (got ${newCurves.size})"
        }
        require(!newCurves.all { (it.toInt() and 0xFF) == 0xFF }) {
            "Refusing to write all-0xFF blank curve buffer"
        }

        onFraction(0.02f)
        onProgress("Verifying Castle Link connection…")
        val linkStatus = readLinkState()
        if (linkStatus.lockState != LockState.OPEN) {
            error("B-Link is locked (${linkStatus.lockState.label}) — unlock before writing curves")
        }
        if (linkStatus.linkState != LinkState.ESTABLISHED) {
            error("ESC is in ${linkStatus.linkState.label} — must be Established (0x01) before writing curves")
        }

        trace.info("CURVES_WRITE", "Starting verified ${newCurves.size}B curve EEPROM write (head=${CastlePackets.toHex(newCurves, 16)})")

        // 1. Erase Throttle Curve EEPROM (1500ms PSOC flash erase settle)
        onFraction(0.06f)
        onProgress("Erasing ESC curve EEPROM (1.5s)…")
        val eraseReq = CastlePackets.buildClassic(CastleOpcodes.ERASE_THROTTLE_VALS, address = 0)
        val eraseResp = ble.transact(
            CastleUuids.CHAR_CLASSIC,
            eraseReq,
            label = "ERASE_THROTTLE_VALS",
            settleDelayMs = 1500L,
            timeoutMs = 5000L,
            retries = 2
        )
        val eraseAck = eraseResp.size > 1 && (eraseResp[1].toInt() and 0xFF) == CastleOpcodes.CLASSIC_ACK
        trace.info(
            "CURVES_WRITE",
            "ERASE_THROTTLE_VALS reply (ack=$eraseAck, checksumOk=${CastlePackets.verifyClassicChecksum(eraseResp)}): ${CastlePackets.toHex(eraseResp, 13)}"
        )
        onFraction(0.14f)

        // 2. Write all 1536 bytes via LargeClassicPacket (12 × 128B) with Classic 8B fallback
        // Castle Link 2 uses 0ms postSendDelay because CLBLE2 holds the ATT read reply until the
        // 1-wire write completes; a 15ms safety margin + CONNECTION_PRIORITY_HIGH maximizes speed safely.
        var wroteBytes = 0
        var useLarge = ble.hasCharacteristic(CastleUuids.CHAR_LARGE) && ble.negotiatedMtu.value >= 140
        if (useLarge) {
            val totalChunks = ceil(newCurves.size / 128.0).toInt()
            var chunkIdx = 0
            while (wroteBytes < newCurves.size) {
                val chunkLen = minOf(128, newCurves.size - wroteBytes)
                val blockAddr = wroteBytes / 8
                val slice = newCurves.copyOfRange(wroteBytes, wroteBytes + chunkLen)
                onProgress("Writing curves ${chunkIdx + 1}/$totalChunks (${wroteBytes + chunkLen}/${newCurves.size} B)…")
                try {
                    val largeReq = CastlePackets.buildLargeClassic(
                        opcode = CastleOpcodes.SET_THROTTLE_VALS,
                        address = blockAddr,
                        numBytes = chunkLen,
                        payload = slice
                    )
                    ble.transact(
                        CastleUuids.CHAR_LARGE,
                        largeReq,
                        label = "SET_THROTTLE_VALS(L@$blockAddr)",
                        settleDelayMs = 15L,
                        timeoutMs = 5000L,
                        retries = 1
                    )
                    wroteBytes += chunkLen
                    chunkIdx++
                    onFraction(0.14f + 0.52f * (wroteBytes.toFloat() / newCurves.size.toFloat()))
                } catch (e: Exception) {
                    trace.warn("CURVES_WRITE", "Large SET_THROTTLE_VALS failed at @$blockAddr (${e.message}); falling back to Classic 8B")
                    useLarge = false
                    break
                }
            }
        }

        if (!useLarge && wroteBytes < newCurves.size) {
            val totalBlocks = newCurves.size / 8
            var block = wroteBytes / 8
            while (block < totalBlocks) {
                if (block % 8 == 0) {
                    onProgress("Writing curves block ${block + 1}/$totalBlocks…")
                }
                val slice = newCurves.copyOfRange(block * 8, (block + 1) * 8)
                val req = CastlePackets.buildClassic(
                    opcode = CastleOpcodes.SET_THROTTLE_VALS,
                    address = block,
                    body = slice
                )
                ble.transact(
                    CastleUuids.CHAR_CLASSIC,
                    req,
                    label = "SET_THROTTLE_VALS(C@$block)",
                    settleDelayMs = 25L,
                    timeoutMs = 3500L,
                    retries = 2
                )
                block++
                wroteBytes = block * 8
                onFraction(0.14f + 0.52f * (wroteBytes.toFloat() / newCurves.size.toFloat()))
            }
        }

        // 3. Wait for Cobra 5HV PSOC flash commit & verify 100% byte-for-byte across all 1536 bytes!
        val verifyDelaysMs = longArrayOf(650L, 1100L, 1500L)
        var lastRead = ByteArray(0)
        for ((idx, waitMs) in verifyDelaysMs.withIndex()) {
            onProgress(
                if (idx == 0) "Verifying 1536B curve flash commit…"
                else "Re-verifying curves (${idx + 1}/${verifyDelaysMs.size})…"
            )
            onFraction(0.68f)
            delay(waitMs)
            lastRead = readThrottleCurvesMemory(
                memSize = newCurves.size,
                preferLargePackets = true
            ) { readDone, readTot ->
                if (readTot > 0) {
                    onFraction(0.70f + 0.30f * (readDone.toFloat() / readTot.toFloat()))
                }
            }
            if (lastRead.contentEquals(newCurves)) {
                onFraction(1.0f)
                trace.info(
                    "CURVES_WRITE",
                    "Verified 100% byte-for-byte match across all ${newCurves.size}B on check #${idx + 1} (via ${if (useLarge) "LARG" else "CLSC"})!"
                )
                return lastRead
            }
            trace.warn("CURVES_WRITE", "Verify check #${idx + 1}/${verifyDelaysMs.size} saw pre-commit bytes — waiting for flash commit…")
        }

        var mismatchCount = 0
        var firstMismatch = ""
        for (i in newCurves.indices) {
            val exp = newCurves[i].toInt() and 0xFF
            val got = if (i < lastRead.size) lastRead[i].toInt() and 0xFF else -1
            if (exp != got) {
                if (firstMismatch.isEmpty()) firstMismatch = "@$i:exp=%02X/got=%02X".format(exp, got)
                mismatchCount++
            }
        }
        val msg = "Curve EEPROM read-back mismatch on $mismatchCount/${newCurves.size} byte(s) (first $firstMismatch)"
        trace.error("CURVES_WRITE", msg)
        error(msg)
    }

    suspend fun queryLoggerCalibration(): Int {
        val req = CastlePackets.buildClassic(CastleOpcodes.REQ_LOGGER_CURRENT_CAL, address = 0)
        val resp = ble.transact(
            CastleUuids.CHAR_CLASSIC,
            req,
            label = CastleOpcodes.labelClassic(CastleOpcodes.REQ_LOGGER_CURRENT_CAL),
            settleDelayMs = 35L
        )
        if (resp.size < 6) return 0
        val addrHigh = resp[3].toInt() and 0xFF
        val addrLow = resp[4].toInt() and 0xFF
        val body0 = resp[5].toInt() and 0xFF
        val cal = (body0 shl 16) or (addrHigh shl 8) or addrLow
        trace.info("DATALOG", "Current calibration raw=0x%06X ($cal)".format(cal))
        return cal
    }

    /**
     * Queries total session headers stored on the Cobra 5HV / PSOC logger.
     * Official Castle Link 2 (queryDataLogLengthPSOC) computes: numSessions = getBodyInt(4) / 8.
     */
    suspend fun querySessionHeaders(): List<SessionHeaderInfo> {
        val lenReq = CastlePackets.buildClassic(CastleOpcodes.REQ_LOGGER_DATA_LENGTH, address = 0)
        val lenResp = ble.transact(
            CastleUuids.CHAR_CLASSIC,
            lenReq,
            label = CastleOpcodes.labelClassic(CastleOpcodes.REQ_LOGGER_DATA_LENGTH),
            settleDelayMs = 35L
        )
        val rawLength = CastlePackets.getBodyIntBE(lenResp, bodyOffset = 4)
        val numSessions = if (rawLength <= 0 || rawLength > 4096 || rawLength == 0x00FFFFFF) {
            0
        } else {
            (rawLength / 8).coerceIn(0, 64)
        }
        trace.info(
            "DATALOG",
            "Logger table rawLength=$rawLength (0x%08X) -> $numSessions session slot(s)".format(rawLength)
        )

        if (numSessions <= 0) return emptyList()

        val sessions = mutableListOf<SessionHeaderInfo>()
        // Castle Link 2 queries session indices starting at 1; check 1..numSessions and keep non-empty valid ones
        for (idx in 1..numSessions) {
            val req = CastlePackets.buildClassicWithBodyShort(
                opcode = CastleOpcodes.GET_SESSION_DATA,
                value = idx,
                address = 0,
                offset = 0
            )
            val resp = ble.transact(
                CastleUuids.CHAR_CLASSIC,
                req,
                label = "GET_SESSION_DATA(#$idx)",
                settleDelayMs = 35L
            )
            val head = CastlePackets.getBodyShortBE(resp, bodyOffset = 0)
            val tail = CastlePackets.getBodyIntBE(resp, bodyOffset = 2)
            val b11 = if (resp.size > 11) resp[11].toInt() and 0xFF else 0
            val b12 = if (resp.size > 12) resp[12].toInt() and 0xFF else 0

            trace.info("DATALOG", "Session #$idx: head=0x%04X, length=${tail}B (b11=0x%02X, b12=0x%02X)".format(head, b11, b12))
            if (head != 0xFFFF && tail in 16..2_097_152 && tail != 0x00FFFFFF) {
                sessions.add(SessionHeaderInfo(idx, head, tail, b11, b12))
            }
        }
        return sessions
    }

    /**
     * Downloads raw PSOC datalog session bytes using the exact Castle Link 2 sequence:
     * 1. Startup commands: SET_MAX_PACKET_SIZE(13), SET_BAUD_RATE(2), SET_SESSION(head)
     * 2. First 32 bytes: 4x Classic REQ_LOGGER_DATA (0x23) addr 0..3
     * 3. Remaining bytes: LargeClassicPacket (0x31) addr 4..N (with Classic 0x23 fallback)
     */
    suspend fun downloadSessionRaw(
        session: SessionHeaderInfo,
        preferLargePackets: Boolean = true,
        onProgress: (downloadedBytes: Int, totalBytes: Int) -> Unit
    ): ByteArray {
        val totalBytes = session.byteLength
        require(totalBytes > 0) { "Session #${session.index} is empty" }

        trace.info("DATALOG", "Starting download of Session #${session.index} (${totalBytes}B, head=0x%04X, mode=${if (preferLargePackets) "Fast-128B" else "Safe-8B"})".format(session.head))

        // 1. PSOC startup commands
        ble.transact(
            CastleUuids.CHAR_CLASSIC,
            CastlePackets.buildClassicWithBodyInt(CastleOpcodes.CL703_SET_MAX_PACKET_SIZE, 13),
            label = "SET_MAX_PKT_SIZE(13)",
            settleDelayMs = 30L
        )
        ble.transact(
            CastleUuids.CHAR_CLASSIC,
            CastlePackets.buildClassicWithBodyInt(CastleOpcodes.CL702_SET_BAUD_RATE, 2),
            label = "SET_BAUD_RATE(2)",
            settleDelayMs = 30L
        )
        ble.transact(
            CastleUuids.CHAR_CLASSIC,
            CastlePackets.buildClassicWithBodyShort(CastleOpcodes.SET_SESSION, session.head),
            label = "SET_SESSION(0x%04X)".format(session.head),
            settleDelayMs = 40L
        )

        val out = ByteArray(totalBytes)
        var written = 0

        // 2. First 32 bytes via 4x Classic REQ_LOGGER_DATA (0x23)
        for (addr in 0 until 4) {
            if (written >= totalBytes) break
            val req = CastlePackets.buildClassic(CastleOpcodes.REQ_LOGGER_DATA, address = addr)
            val resp = ble.transact(
                CastleUuids.CHAR_CLASSIC,
                req,
                label = "REQ_LOGGER_DATA(C@$addr)",
                settleDelayMs = 25L
            )
            val body = CastlePackets.getClassicBody(resp)
            val copyLen = minOf(body.size, totalBytes - written)
            System.arraycopy(body, 0, out, written, copyLen)
            written += copyLen
            onProgress(written, totalBytes)
        }

        if (written >= totalBytes) return out

        // 3. Remaining bytes via 128B Large packets (opcode 0x31, LE address starting at 4) if enabled
        var useLarge = preferLargePackets && ble.hasCharacteristic(CastleUuids.CHAR_LARGE) && ble.negotiatedMtu.value >= 140
        if (useLarge) {
            val remaining = totalBytes - 32
            val numLarge = ceil(remaining / 128.0).toInt()
            var k = 0
            while (k < numLarge) {
                val addr = k + 4
                try {
                    val req = CastlePackets.buildLargeClassic(
                        opcode = CastleOpcodes.REQ_LARGE_LOGGER_DATA,
                        address = addr,
                        numBytes = 128
                    )
                    val resp = ble.transact(
                        CastleUuids.CHAR_LARGE,
                        req,
                        label = "REQ_LARGE_LOGGER(#$addr)",
                        settleDelayMs = 10L,
                        timeoutMs = 5000L,
                        retries = 1
                    )
                    val payload = CastlePackets.getLargeBody(resp, 128)
                    if (payload.isEmpty()) error("Empty Large logger payload")
                    val dst = 32 + k * 128
                    val copyLen = minOf(payload.size, totalBytes - dst)
                    if (copyLen > 0) {
                        System.arraycopy(payload, 0, out, dst, copyLen)
                        written = maxOf(written, dst + copyLen)
                    }
                    onProgress(written, totalBytes)
                    k++
                } catch (e: Exception) {
                    trace.warn("DATALOG", "Large chunk #$addr failed (${e.message}); switching to Classic 8B fallback")
                    useLarge = false
                    break
                }
            }
        }

        // Classic 8-byte fallback from wherever `written` stopped
        if (!useLarge && written < totalBytes) {
            var blockAddr = written / 8
            while (written < totalBytes) {
                val req = CastlePackets.buildClassic(CastleOpcodes.REQ_LOGGER_DATA, address = blockAddr)
                val resp = ble.transact(
                    CastleUuids.CHAR_CLASSIC,
                    req,
                    label = "REQ_LOGGER_DATA(C@$blockAddr)",
                    settleDelayMs = 20L
                )
                val body = CastlePackets.getClassicBody(resp)
                val copyLen = minOf(body.size, totalBytes - written)
                System.arraycopy(body, 0, out, written, copyLen)
                written += copyLen
                blockAddr++
                onProgress(written, totalBytes)
            }
        }

        trace.info("DATALOG", "Download complete: ${written}B / ${totalBytes}B")
        return out
    }
}
