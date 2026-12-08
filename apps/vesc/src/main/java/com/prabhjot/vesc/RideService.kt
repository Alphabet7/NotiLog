package com.prabhjot.vesc

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.prabhjot.core.live.LiveUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

data class RideLive(
    val riding: Boolean = false,
    val connected: Boolean = false,
    val values: VescValues? = null,
    val speedKmh: Float = 0f,
    val distanceKm: Float = 0f,
    val startedAt: Long = 0,
    val whUsed: Float = 0f,
    val maxSpeedKmh: Float = 0f,
    val maxPowerW: Float = 0f,
    val batteryPercent: Int = -1,
    val cells: Int = 0,
    val cellsGuessed: Boolean = false,
    val gpsOk: Boolean = false,
)

/**
 * One ride = one run of this service. It polls the VESC 10x/second over BLE, tracks speed and
 * distance with GPS (motor RPM can't give road speed on a mid-drive: it depends on the gear),
 * and keeps an Android 16 Live Update in the status bar: speed as the chip, battery as the bar.
 */
@SuppressLint("MissingPermission")
class RideService : Service() {

    companion object {
        private const val CH_LIVE = "ride"
        private const val CH_DONE = "ride_done"
        private const val ID_LIVE = 1
        private const val ID_DONE = 2

        private val _live = MutableStateFlow(RideLive())
        val live: StateFlow<RideLive> = _live.asStateFlow()

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, RideService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, RideService::class.java))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ble: VescBle? = null
    private var lastLocation: Location? = null
    private var whAtStart = Float.NaN
    private var startVoltage = 0f
    private var maxTempMotor = 0f
    private var maxTempFet = 0f
    private var lastFault = 0

    private val locationListener = LocationListener { loc -> onLocation(loc) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LiveUpdates.ensureChannel(this, CH_LIVE, "Live ride", NotificationManager.IMPORTANCE_DEFAULT)
        LiveUpdates.ensureChannel(this, CH_DONE, "Ride summary & warnings", NotificationManager.IMPORTANCE_HIGH, silent = false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (_live.value.riding) return START_STICKY
        val address = VescPrefs.address(this)
        if (address == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Location type only if GPS permission was granted; Android throws otherwise.
        val hasGps = ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        startForeground(
            ID_LIVE,
            notification(_live.value.copy(riding = true)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                (if (hasGps) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0),
        )
        _live.value = RideLive(riding = true, startedAt = System.currentTimeMillis())
        whAtStart = Float.NaN

        ble = VescBle(this, onValues = ::onValues, onState = { c -> _live.value = _live.value.copy(connected = c) })
            .also { it.connect(address) }

        try {
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
        } catch (_: Exception) {
            // No location permission: ride still logs controller data, just no speed/distance.
        }

        scope.launch {
            while (isActive) {
                ble?.requestValues()
                delay(100)
            }
        }
        scope.launch {
            while (isActive) {
                delay(2000)
                getSystemService(NotificationManager::class.java).notify(ID_LIVE, notification(_live.value))
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        val l = _live.value
        if (l.riding) saveRide(l)
        scope.cancel()
        ble?.close()
        try {
            getSystemService(LocationManager::class.java).removeUpdates(locationListener)
        } catch (_: Exception) {
        }
        _live.value = RideLive()
        super.onDestroy()
    }

    @Synchronized
    private fun onValues(v: VescValues) {
        val l = _live.value
        if (whAtStart.isNaN()) {
            whAtStart = v.wattHours - v.wattHoursCharged
            startVoltage = v.voltage
        }
        maxTempMotor = max(maxTempMotor, v.tempMotor)
        maxTempFet = max(maxTempFet, v.tempFet)
        val set = VescPrefs.cells(this)
        val cells = if (set > 0) set else VescProtocol.guessCells(v.voltage)
        _live.value = l.copy(
            connected = true,
            values = v,
            whUsed = (v.wattHours - v.wattHoursCharged) - whAtStart,
            maxPowerW = max(l.maxPowerW, v.powerW),
            batteryPercent = VescProtocol.batteryPercent(v.voltage, cells),
            cells = cells,
            cellsGuessed = set <= 0,
        )
        if (v.fault != 0 && v.fault != lastFault) {
            getSystemService(NotificationManager::class.java).notify(
                ID_DONE,
                LiveUpdates.alert(this, CH_DONE, R.drawable.ic_stat, "Controller fault", VescProtocol.faultName(v.fault) ?: "", openApp()),
            )
        }
        lastFault = v.fault
    }

    @Synchronized
    private fun onLocation(loc: Location) {
        val l = _live.value
        val speed = if (loc.hasSpeed()) loc.speed * 3.6f else 0f
        var dist = l.distanceKm
        val prev = lastLocation
        if (loc.accuracy <= 25f) {
            if (prev != null && speed > 2f) dist += prev.distanceTo(loc) / 1000f
            lastLocation = loc
        }
        _live.value = l.copy(
            speedKmh = speed,
            distanceKm = dist,
            maxSpeedKmh = max(l.maxSpeedKmh, speed),
            gpsOk = loc.accuracy <= 25f,
        )
    }

    private fun notification(l: RideLive): android.app.Notification {
        val speed = l.speedKmh.roundToInt()
        val parts = buildList {
            if (!l.connected) add("Connecting to controller…")
            else {
                if (l.batteryPercent >= 0) add("Battery ${l.batteryPercent}%")
                l.values?.let { add("${it.powerW.roundToInt()} W") }
            }
            add("%.1f km".format(l.distanceKm))
            if (l.distanceKm > 0.1f) add("${(l.whUsed / l.distanceKm).roundToInt()} Wh/km")
        }
        return LiveUpdates.progress(
            context = this,
            channelId = CH_LIVE,
            smallIcon = R.drawable.ic_stat,
            title = "Riding · $speed km/h",
            text = parts.joinToString(" · "),
            chip = "${speed}km/h",
            progress = l.batteryPercent.takeIf { it >= 0 },
            color = 0xFFFF8F00.toInt(),
            contentIntent = openApp(),
        )
    }

    private fun saveRide(l: RideLive) {
        val end = System.currentTimeMillis()
        if (end - l.startedAt < 60_000 && l.distanceKm < 0.1f) return // ignore accidental starts
        val ride = Ride(
            start = l.startedAt, end = end, distanceKm = l.distanceKm, maxSpeedKmh = l.maxSpeedKmh,
            whUsed = l.whUsed, maxPowerW = l.maxPowerW, maxTempMotor = maxTempMotor, maxTempFet = maxTempFet,
            startVoltage = startVoltage, endVoltage = l.values?.voltage ?: 0f,
        )
        RideStore.get(this).save(ride)
        getSystemService(NotificationManager::class.java).notify(
            ID_DONE,
            LiveUpdates.alert(
                this, CH_DONE, R.drawable.ic_stat, "Ride saved",
                "%.1f km in %d min · %.0f Wh · top %.0f km/h".format(ride.distanceKm, ride.minutes, ride.whUsed, ride.maxSpeedKmh),
                openApp(),
            ),
        )
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
