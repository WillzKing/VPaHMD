package com.example.visprog.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.example.visprog.R
import com.example.visprog.config.ServerConfig
import com.example.visprog.data.LocationData
import com.google.android.gms.location.*
import com.google.gson.Gson
import kotlinx.coroutines.*
import org.zeromq.SocketType
import org.zeromq.ZMQ

class LocationService : Service() {
    private val TAG = "LocationService"
    private val CHANNEL_ID = "LocationServiceChannel"
    private val gson = Gson()
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var zmqContext: ZMQ.Context? = null
    private var pushSocket: ZMQ.Socket? = null
    private var pullSocket: ZMQ.Socket? = null
    private var isServiceRunning = false
    private var filterLocation = true
    private var lastConnectedIp = ""

    companion object {
        const val ACTION_LOCATION_UPDATE = "com.example.visprog.services.LOCATION_UPDATE"
        var isRunning = false
        var lastLocationData: LocationData? = null
    }

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        createNotificationChannel()
        zmqContext = ZMQ.context(1)
        initSockets()
    }

    private fun initSockets() {
        if (ServerConfig.serverIp == lastConnectedIp && pushSocket != null) return
        
        serviceScope.launch {
            try {
                pushSocket?.close()
                pullSocket?.close()
                val ctx = zmqContext ?: ZMQ.context(1).also { zmqContext = it }
                
                pushSocket = ctx.socket(SocketType.PUSH)
                pushSocket?.linger = 3000
                pushSocket?.connect("tcp://${ServerConfig.serverIp}:5558")

                pullSocket = ctx.socket(SocketType.PULL)
                pullSocket?.linger = 0
                pullSocket?.connect("tcp://${ServerConfig.serverIp}:5559")
                
                lastConnectedIp = ServerConfig.serverIp
                startCommandListener()
            } catch (e: Exception) {
                Log.e(TAG, "Socket error: ${e.message}")
            }
        }
    }

    private fun startCommandListener() {
        serviceScope.launch {
            while (isActive) {
                try {
                    val socket = pullSocket ?: break
                    val msg = socket.recvStr(ZMQ.DONTWAIT)
                    if (msg != null) {
                        handleCommand(msg)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Command error: ${e.message}")
                }
                delay(500)
            }
        }
    }

    private fun handleCommand(cmd: String) {
        try {
            val commandMap = gson.fromJson(cmd, Map::class.java)
            val type = commandMap["type"] as? String
            val command = commandMap["command"] as? String
            
            if (type == "control" && command == "set_filters") {
                filterLocation = (commandMap["location"] as? Boolean) ?: filterLocation
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error: ${e.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isServiceRunning) {
            initSockets()
            broadcastUpdate(lastLocationData)
            return START_STICKY
        }
        isServiceRunning = true
        isRunning = true

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Location Tracking")
            .setContentText("Running in background...")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(2, notification)
        }

        setupLocationUpdates()
        return START_STICKY
    }

    private fun setupLocationUpdates() {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000).build()
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                val location = locationResult.lastLocation ?: return
                val data = LocationData(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    altitude = location.altitude,
                    time = System.currentTimeMillis(),
                    accuracy = location.accuracy
                )
                lastLocationData = data
                sendDataToServer(data)
                broadcastUpdate(data)
            }
        }

        if (ActivityCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
        }
    }

    private fun sendDataToServer(data: LocationData) {
        if (!filterLocation) return
        serviceScope.launch {
            try {
                val json = gson.toJson(mapOf("location" to data))
                pushSocket?.send(json.toByteArray(ZMQ.CHARSET), 0)
            } catch (e: Exception) {
                initSockets()
            }
        }
    }

    private fun broadcastUpdate(data: LocationData?) {
        data ?: return
        val intent = Intent(ACTION_LOCATION_UPDATE).apply {
            putExtra("latitude", data.latitude)
            putExtra("longitude", data.longitude)
            putExtra("altitude", data.altitude)
        }
        sendBroadcast(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        isRunning = false
        if (::locationCallback.isInitialized) {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        }
        serviceScope.cancel()
        pushSocket?.close()
        pullSocket?.close()
        zmqContext?.term()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Location Updates", NotificationManager.IMPORTANCE_LOW))
        }
    }
}
