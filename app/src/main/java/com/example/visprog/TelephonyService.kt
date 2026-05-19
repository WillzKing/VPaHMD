package com.example.visprog

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.telephony.*
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.visprog.config.ServerConfig
import com.google.android.gms.location.*
import com.google.gson.Gson
import kotlinx.coroutines.*
import org.zeromq.SocketType
import org.zeromq.ZMQ
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

class TelephonyService : Service() {
    private val tag = "TelephonyService"
    private val channelId = "TelephonyServiceChannel"
    private val gson = Gson()

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private var currentLocation: LocationData? = null

    private var zmqContext: ZMQ.Context? = null
    private var pushSocket: ZMQ.Socket? = null
    private var pullSocket: ZMQ.Socket? = null
    private var connectionAlive = false
    private var lastSuccessfulSend = 0L

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var logFile: File

    private var filterLocation = true
    private var filterTelephony = true
    private var filterNetwork = true

    private var lastSignalUpdate = 0L
    private var lastSignalStrength: SignalStrength? = null

    private var latestCellInfo: List<CellInfo> = emptyList()
    private var lastCellInfoUpdateTime = 0L

    private val serviceExecutor by lazy { ContextCompat.getMainExecutor(this) }

    private val telephonyCallback = object : TelephonyCallback(),
        TelephonyCallback.CellInfoListener,
        TelephonyCallback.SignalStrengthsListener {

        override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) {
            latestCellInfo = mergeCellInfoLists(cellInfo.toList(), latestCellInfo)
            lastCellInfoUpdateTime = System.currentTimeMillis()
            Log.d(tag, "onCellInfoChanged: ${latestCellInfo.size} cells")
            collectAndSendData()
        }

        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            lastSignalStrength = signalStrength
            val now = System.currentTimeMillis()
            if (now - lastSignalUpdate > 800) {
                lastSignalUpdate = now
                collectAndSendData()
            }
        }
    }

    data class LocationData(
        val latitude: Double,
        val longitude: Double,
        val altitude: Double,
        val time: Long,
        val accuracy: Float
    )

    data class NetworkUsageData(
        val totalBytesSent: Long,
        val totalBytesReceived: Long,
        val topApps: List<AppUsage>?
    )

    data class AppUsage(
        val packageName: String,
        val bytes: Long
    )

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        zmqContext = ZMQ.context(1)

        val documentsDir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        if (documentsDir != null && !documentsDir.exists()) documentsDir.mkdirs()
        logFile = File(documentsDir, "drive_test_log.json")

        initSockets()
        startConnectionMonitor()

        val tm = getSystemService(TELEPHONY_SERVICE) as? TelephonyManager
        if (tm != null && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        ) {
            tm.registerTelephonyCallback(serviceExecutor, telephonyCallback)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        acquireWakeLock()

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Drive Test Service")
            .setContentText("Сбор телеметрии")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()

        startForeground(
            1,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )

        collectLocation()
        startDataCollection()
        refreshCellInfo()

        return START_STICKY
    }

    private fun startDataCollection() {
        serviceScope.launch {
            while (isActive) {
                collectAndSendData()
                delay(2500)
            }
        }

        serviceScope.launch {
            while (isActive) {
                currentLocation?.let { sendFastLocation(it) }
                delay(1000)
            }
        }
    }

    private fun refreshCellInfo(onDone: (() -> Unit)? = null) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            onDone?.invoke()
            return
        }

        val tm = getSystemService(TELEPHONY_SERVICE) as? TelephonyManager
        if (tm == null) {
            onDone?.invoke()
            return
        }

        try {
            tm.requestCellInfoUpdate(serviceExecutor, object : TelephonyManager.CellInfoCallback() {
                override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                    if (ActivityCompat.checkSelfPermission(this@TelephonyService, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                        latestCellInfo = mergeCellInfoLists(cellInfo.toList(), tm.allCellInfo ?: emptyList())
                        lastCellInfoUpdateTime = System.currentTimeMillis()
                    }
                    onDone?.invoke()
                }

                override fun onError(errorCode: Int, detail: Throwable?) {
                    fallbackAndMerge(tm)
                    onDone?.invoke()
                }
            })
        } catch (_: Exception) {
            fallbackAndMerge(tm)
            onDone?.invoke()
        }
    }

    private fun fallbackAndMerge(tm: TelephonyManager) {
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                val fallback = tm.allCellInfo ?: emptyList()
                latestCellInfo = mergeCellInfoLists(latestCellInfo, fallback)
                lastCellInfoUpdateTime = System.currentTimeMillis()
            }
        } catch (_: Exception) {}
    }

    private fun mergeCellInfoLists(primary: List<CellInfo>, secondary: List<CellInfo>): List<CellInfo> {
        val result = mutableListOf<CellInfo>()
        val seen = mutableSetOf<String>()

        fun key(cell: CellInfo): String {
            return when (cell) {
                is CellInfoLte -> {
                    val id = cell.cellIdentity
                    "LTE_${id.mccString}_${id.mncString}_${id.ci}_${id.pci}"
                }
                is CellInfoNr -> {
                    val id = cell.cellIdentity as CellIdentityNr
                    "NR_${id.mccString}_${id.mncString}_${id.nci}_${id.pci}"
                }
                is CellInfoGsm -> {
                    val id = cell.cellIdentity
                    "GSM_${id.mccString}_${id.mncString}_${id.cid}_${id.bsic}"
                }
                is CellInfoWcdma -> {
                    val id = cell.cellIdentity
                    "WCDMA_${id.mccString}_${id.mncString}_${id.cid}_${id.psc}"
                }
                else -> "UNKNOWN_${cell.hashCode()}"
            }
        }

        (primary + secondary).forEach { cell ->
            val k = key(cell)
            if (seen.add(k)) result.add(cell)
        }

        return result
    }

    private fun collectAndSendData() {
        val timestamp = System.currentTimeMillis()
        val telephonyData = if (filterTelephony) getTelephonyInfo() else emptyList()
        val locationData = if (filterLocation) currentLocation else null
        val networkData = if (filterNetwork) getNetworkUsage() else null

        val data: Map<String, Any?> = mapOf(
            "type" to "combined",
            "timestamp" to timestamp,
            "telephony" to telephonyData,
            "location" to locationData,
            "networkUsage" to networkData,
            "cellInfoAgeMs" to (System.currentTimeMillis() - lastCellInfoUpdateTime)
        )

        val json = gson.toJson(data)

        serviceScope.launch {
            try {
                if (!connectionAlive || pushSocket == null) reconnectIfNeeded()
                if (pushSocket?.send(json.toByteArray(ZMQ.CHARSET), ZMQ.DONTWAIT) == true) {
                    connectionAlive = true
                    lastSuccessfulSend = System.currentTimeMillis()
                }
            } catch (_: Exception) {
                connectionAlive = false
            }
            saveToFile(data)
        }
    }

    private fun getTelephonyInfo(): List<Map<String, Any?>> {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }

        val results = mutableListOf<Map<String, Any?>>()
        val tm = getSystemService(TELEPHONY_SERVICE) as? TelephonyManager ?: return emptyList()
        val networkOperator = tm.networkOperator.orEmpty()
        val defaultMcc = networkOperator.take(3)
        val defaultMnc = networkOperator.drop(3)

        val cellInfoList = latestCellInfo

        val servingSignalStrengthLte = lastSignalStrength?.getCellSignalStrengths(CellSignalStrengthLte::class.java)?.firstOrNull()
        val servingSignalStrengthNr = lastSignalStrength?.getCellSignalStrengths(CellSignalStrengthNr::class.java)?.firstOrNull()

        for (cellInfo in cellInfoList) {
            val cellData = mutableMapOf<String, Any?>()
            cellData["isRegistered"] = cellInfo.isRegistered

            try {
                when (cellInfo) {
                    is CellInfoLte -> {
                        val id = cellInfo.cellIdentity
                        val ss = if (cellInfo.isRegistered && servingSignalStrengthLte != null) {
                            servingSignalStrengthLte
                        } else {
                            cellInfo.cellSignalStrength
                        }

                        val mcc = id.mccString ?: defaultMcc
                        val mnc = id.mncString ?: defaultMnc
                        val cellId = if (id.ci != Int.MAX_VALUE) id.ci else 0
                        val earfcn = if (id.earfcn != Int.MAX_VALUE) id.earfcn else -1
                        val pci = if (id.pci != Int.MAX_VALUE) id.pci else -1
                        val tac = if (id.tac != Int.MAX_VALUE) id.tac else 0
                        val band = id.bands.firstOrNull() ?: -1

                        val rsrp = if (ss.rsrp != Int.MAX_VALUE) ss.rsrp else -140
                        val rsrq = if (ss.rsrq != Int.MAX_VALUE) ss.rsrq else 0
                        val rssi = if (ss.rssi != Int.MAX_VALUE) ss.rssi else if (ss.dbm != Int.MAX_VALUE) ss.dbm else -140

                        val rssnrRaw = ss.rssnr
                        var sinrValue = if (rssnrRaw != Int.MAX_VALUE && rssnrRaw != Int.MIN_VALUE) {
                            if (abs(rssnrRaw) > 45) (rssnrRaw / 10.0).roundToInt() else rssnrRaw
                        } else null

                        // Если SINR не пришел или равен 0 (для соседей), считаем по формуле
                        if ((sinrValue == null || sinrValue == 0) && rsrq < 0) {
                            sinrValue = rsrq + 20
                        }

                        val timingAdvance = if (ss.timingAdvance != Int.MAX_VALUE) ss.timingAdvance else -1
                        val cqi = if (ss.cqi != Int.MAX_VALUE) ss.cqi else -1

                        cellData["type"] = "LTE"
                        cellData["mcc"] = mcc
                        cellData["mnc"] = mnc
                        cellData["cellId"] = cellId
                        cellData["earfcn"] = earfcn
                        cellData["pci"] = pci
                        cellData["tac"] = tac
                        cellData["band"] = band
                        cellData["rsrp"] = rsrp
                        cellData["rsrq"] = rsrq
                        cellData["rssi"] = rssi
                        cellData["rssnr"] = rssnrRaw
                        cellData["sinr"] = sinrValue
                        cellData["dbm"] = if (ss.dbm != Int.MAX_VALUE) ss.dbm else rsrp
                        cellData["asuLevel"] = ss.asuLevel
                        cellData["cqi"] = cqi
                        cellData["timingAdvance"] = timingAdvance

                        results.add(cellData)
                    }

                    is CellInfoNr -> {
                        val id = cellInfo.cellIdentity as CellIdentityNr
                        val ss = if (cellInfo.isRegistered && servingSignalStrengthNr != null) {
                            servingSignalStrengthNr
                        } else {
                            cellInfo.cellSignalStrength as CellSignalStrengthNr
                        }

                        val mcc = id.mccString ?: defaultMcc
                        val mnc = id.mncString ?: defaultMnc
                        val nci = if (id.nci != Long.MAX_VALUE) id.nci else 0L
                        val pci = if (id.pci != Int.MAX_VALUE) id.pci else -1
                        val nrarfcn = if (id.nrarfcn != Int.MAX_VALUE) id.nrarfcn else -1
                        val tac = if (id.tac != Int.MAX_VALUE) id.tac else 0
                        val band = id.bands.firstOrNull() ?: -1

                        val ssRsrp = if (ss.ssRsrp != Int.MAX_VALUE) ss.ssRsrp else -140
                        val ssRsrq = if (ss.ssRsrq != Int.MAX_VALUE) ss.ssRsrq else 0
                        val rawSinr = ss.ssSinr

                        var sinrValue = if (rawSinr != Int.MAX_VALUE && rawSinr != Int.MIN_VALUE) {
                            if (abs(rawSinr) > 45) (rawSinr / 10.0).roundToInt() else rawSinr
                        } else null
                        
                        // FALLBACK для 5G NR
                        if ((sinrValue == null || sinrValue == 0) && ssRsrq < 0) {
                            sinrValue = ssRsrq + 25 
                        }

                        cellData["type"] = "NR"
                        cellData["mcc"] = mcc
                        cellData["mnc"] = mnc
                        cellData["nci"] = nci
                        cellData["pci"] = pci
                        cellData["nrarfcn"] = nrarfcn
                        cellData["tac"] = tac
                        cellData["band"] = band
                        cellData["rsrp"] = ssRsrp
                        cellData["rsrq"] = ssRsrq
                        cellData["rssi"] = 0
                        cellData["sinr"] = sinrValue
                        cellData["ssRsrp"] = ssRsrp
                        cellData["ssRsrq"] = ssRsrq
                        cellData["ssSinr"] = sinrValue
                        cellData["rssnr"] = sinrValue
                        cellData["asuLevel"] = ss.asuLevel
                        cellData["timingAdvance"] = -1

                        results.add(cellData)
                    }

                    is CellInfoGsm -> {
                        val id = cellInfo.cellIdentity
                        val ss = cellInfo.cellSignalStrength
                        val timingAdvance = if (ss.timingAdvance != Int.MAX_VALUE) ss.timingAdvance else -1

                        cellData["type"] = "GSM"
                        cellData["mcc"] = id.mccString ?: defaultMcc
                        cellData["mnc"] = id.mncString ?: defaultMnc
                        cellData["cellId"] = if (id.cid != Int.MAX_VALUE) id.cid else 0
                        cellData["lac"] = if (id.lac != Int.MAX_VALUE) id.lac else 0
                        cellData["bsic"] = if (id.bsic != Int.MAX_VALUE) id.bsic else -1
                        cellData["arfcn"] = if (id.arfcn != Int.MAX_VALUE) id.arfcn else -1
                        cellData["dbm"] = ss.dbm
                        cellData["rssi"] = ss.dbm
                        cellData["sinr"] = 0
                        cellData["rssnr"] = 0
                        cellData["asuLevel"] = ss.asuLevel
                        cellData["timingAdvance"] = timingAdvance

                        results.add(cellData)
                    }

                    is CellInfoWcdma -> {
                        val id = cellInfo.cellIdentity
                        val ss = cellInfo.cellSignalStrength

                        cellData["type"] = "WCDMA"
                        cellData["mcc"] = id.mccString ?: defaultMcc
                        cellData["mnc"] = id.mncString ?: defaultMnc
                        cellData["cellId"] = if (id.cid != Int.MAX_VALUE) id.cid else 0
                        cellData["lac"] = if (id.lac != Int.MAX_VALUE) id.lac else 0
                        cellData["psc"] = if (id.psc != Int.MAX_VALUE) id.psc else -1
                        cellData["uarfcn"] = if (id.uarfcn != Int.MAX_VALUE) id.uarfcn else -1
                        cellData["rssi"] = ss.dbm
                        cellData["dbm"] = ss.dbm
                        cellData["sinr"] = 0
                        cellData["rssnr"] = 0
                        cellData["asuLevel"] = ss.asuLevel
                        cellData["timingAdvance"] = -1

                        results.add(cellData)
                    }
                }
            } catch (_: Exception) {}
        }

        return results
    }

    @Suppress("DEPRECATION")
    private fun getNetworkUsage(): NetworkUsageData {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
            return NetworkUsageData(0, 0, emptyList())
        }

        val appOps = getSystemService(APP_OPS_SERVICE) as? AppOpsManager
        if (appOps == null || appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), packageName) != AppOpsManager.MODE_ALLOWED) {
            return NetworkUsageData(0, 0, emptyList())
        }

        val nsm = getSystemService(NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return NetworkUsageData(0, 0, emptyList())

        var totalTx = 0L
        var totalRx = 0L
        val appStats = mutableMapOf<Int, Long>()

        try {
            val now = System.currentTimeMillis()
            val oneDayAgo = now - 24L * 60L * 60L * 1000L

            val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                for (network in cm.allNetworks) {
                    val caps = cm.getNetworkCapabilities(network) ?: continue
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue

                    try {
                        val type = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                            ConnectivityManager.TYPE_MOBILE else ConnectivityManager.TYPE_WIFI

                        val bucket = nsm.querySummaryForDevice(type, null, oneDayAgo, now)
                        totalTx += bucket.txBytes
                        totalRx += bucket.rxBytes
                    } catch (_: Exception) {}

                    try {
                        val transportType = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                            ConnectivityManager.TYPE_MOBILE else ConnectivityManager.TYPE_WIFI

                        val summary = nsm.querySummary(transportType, null, oneDayAgo, now)
                        val b = NetworkStats.Bucket()
                        while (summary.hasNextBucket()) {
                            summary.getNextBucket(b)
                            val bytes = b.txBytes + b.rxBytes
                            if (bytes > 0) appStats[b.uid] = (appStats[b.uid] ?: 0L) + bytes
                        }
                        summary.close()
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}

        val sorted = appStats.entries
            .filter { it.value > 100 * 1024L }
            .sortedByDescending { it.value }

        val filtered = if (sorted.size >= 2) {
            val mean = sorted.map { it.value.toDouble() }.average()
            val stdDev = sqrt(sorted.map { (it.value.toDouble() - mean) * (it.value.toDouble() - mean) }.average())
            val threshold = mean + 2 * stdDev
            val sigma = sorted.filter { it.value >= threshold }
            if (sigma.isEmpty()) sorted.take(5) else sigma.take(10)
        } else sorted.take(5)

        val topApps = filtered.map { entry ->
            val name = when (entry.key) {
                -4 -> "Removed Apps"
                -5 -> "Tethering/Hotspot"
                0 -> "System (Root)"
                1000 -> "System Services"
                else -> try {
                    packageManager.getNameForUid(entry.key) ?: "UID:${entry.key}"
                } catch (_: Exception) { "UID:${entry.key}" }
            }
            AppUsage(name, entry.value)
        }

        return NetworkUsageData(totalTx, totalRx, topApps)
    }

    private fun collectLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L)
            .setMinUpdateIntervalMillis(1000L)
            .build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { loc ->
                    currentLocation = LocationData(
                        loc.latitude, loc.longitude, loc.altitude,
                        System.currentTimeMillis(), loc.accuracy
                    )
                }
            }
        }

        try {
            fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        } catch (_: SecurityException) {}
    }

    private fun sendFastLocation(loc: LocationData) {
        val data = mapOf(
            "type" to "fast_gps",
            "timestamp" to System.currentTimeMillis(),
            "location" to loc
        )

        serviceScope.launch {
            try {
                pushSocket?.send(gson.toJson(data).toByteArray(ZMQ.CHARSET), ZMQ.DONTWAIT)
            } catch (_: Exception) {}
        }
    }

    private fun handleCommand(cmd: String) {
        try {
            val map = gson.fromJson(cmd, Map::class.java) ?: return
            when (map["command"]) {
                "set_filters" -> {
                    filterLocation = map["location"] as? Boolean ?: filterLocation
                    filterTelephony = map["telephony"] as? Boolean ?: filterTelephony
                    filterNetwork = map["network"] as? Boolean ?: filterNetwork
                }
                "refresh_cells" -> refreshCellInfo { collectAndSendData() }
            }
        } catch (_: Exception) {}
    }

    private fun startCommandListener() {
        serviceScope.launch {
            while (isActive) {
                try {
                    pullSocket?.recvStr(ZMQ.DONTWAIT)?.let { handleCommand(it) }
                } catch (_: Exception) {}
                delay(500)
            }
        }
    }

    private fun initSockets() {
        serviceScope.launch {
            try {
                closeSockets()
                val ctx = zmqContext ?: ZMQ.context(1).also { zmqContext = it }

                pushSocket = ctx.socket(SocketType.PUSH).apply {
                    linger = 100
                    connect(ServerConfig.getServerAddress())
                }

                pullSocket = ctx.socket(SocketType.PULL).apply {
                    linger = 100
                    connect("tcp://${ServerConfig.serverIp}:5559")
                }

                connectionAlive = true
                startCommandListener()
            } catch (_: Exception) {
                connectionAlive = false
                delay(3000)
                initSockets()
            }
        }
    }

    private fun closeSockets() {
        pushSocket?.close()
        pullSocket?.close()
        pushSocket = null
        pullSocket = null
    }

    private fun reconnectIfNeeded() {
        if (!connectionAlive || pushSocket == null) initSockets()
    }

    private fun startConnectionMonitor() {
        serviceScope.launch {
            while (isActive) {
                delay(3000)
                if (connectionAlive && System.currentTimeMillis() - lastSuccessfulSend > 10000) {
                    connectionAlive = false
                    initSockets()
                }
            }
        }
    }

    private fun saveToFile(data: Map<String, Any?>) {
        try {
            logFile.appendText(gson.toJson(data) + "\n")
        } catch (_: Exception) {}
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TelephonyService::WakeLock")
                .apply { acquire(24 * 60 * 60 * 1000L) }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(channelId, "Drive Test Service", NotificationManager.IMPORTANCE_LOW)
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        manager?.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceJob.cancel()
        fusedLocationClient.removeLocationUpdates(locationCallback)
        closeSockets()
        zmqContext?.term()

        wakeLock?.let { if (it.isHeld) it.release() }

        try {
            val tm = getSystemService(TELEPHONY_SERVICE) as? TelephonyManager
            tm?.unregisterTelephonyCallback(telephonyCallback)
        } catch (_: Exception) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
