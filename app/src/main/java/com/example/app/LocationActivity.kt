package com.example.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.util.Log

class LocationActivity : AppCompatActivity(), LocationListener {

    private lateinit var locationManager: LocationManager
    private lateinit var tvLatitude: TextView
    private lateinit var tvLongitude: TextView
    private lateinit var tvAltitude: TextView
    private lateinit var tvTime: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnGetLocation: Button

    private var currentLocation: Location? = null
    private var isLocationRequested = false

    companion object {
        private const val PERMISSION_REQUEST_CODE = 100
        private const val LOCATION_UPDATE_INTERVAL = 5000L // 5 секунд
        private const val LOCATION_UPDATE_DISTANCE = 10f // 10 метров
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_location)

        tvLatitude = findViewById(R.id.tv_latitude)
        tvLongitude = findViewById(R.id.tv_longitude)
        tvAltitude = findViewById(R.id.tv_altitude)
        tvTime = findViewById(R.id.tv_time)
        tvStatus = findViewById(R.id.tv_status)
        btnGetLocation = findViewById(R.id.btn_get_location)

        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        findViewById<Button>(R.id.btn_back_location).setOnClickListener {
            finish()
        }

        btnGetLocation.setOnClickListener {
            isLocationRequested = true
            getLocation()
        }
    }

    @SuppressLint("MissingPermission")
    private fun getLocation() {
        if (checkPermissions()) {
            if (isLocationEnabled()) {
                tvStatus.text = "Статус: Получение данных..."

                try {
                    locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        LOCATION_UPDATE_INTERVAL,
                        LOCATION_UPDATE_DISTANCE,
                        this
                    )

                    locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        LOCATION_UPDATE_INTERVAL,
                        LOCATION_UPDATE_DISTANCE,
                        this
                    )

                    val gpsLocation = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    val networkLocation = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)

                    val location = gpsLocation ?: networkLocation
                    if (location != null) {
                        onLocationChanged(location)
                    }

                } catch (e: SecurityException) {
                    e.printStackTrace()
                    tvStatus.text = "Статус: Ошибка безопасности"
                    Toast.makeText(this, "Ошибка доступа к местоположению", Toast.LENGTH_SHORT).show()
                }
            } else {
                tvStatus.text = "Статус: GPS отключен"
                Toast.makeText(this, "Включите GPS в настройках", Toast.LENGTH_LONG).show()
            }
        } else {
            tvStatus.text = "Статус: Нет разрешений"
            requestPermissions()
        }
    }

    override fun onLocationChanged(location: Location) {
        currentLocation = location
        updateLocationUI(location)
        saveLocationToJson(location)

        if (isLocationRequested) {
            tvStatus.text = "Статус: Данные получены и сохранены"
            Toast.makeText(this, "Местоположение обновлено", Toast.LENGTH_SHORT).show()
            isLocationRequested = false
        }
    }

    private fun updateLocationUI(location: Location) {
        val currentTime = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date())

        tvLatitude.text = String.format("%.6f", location.latitude)
        tvLongitude.text = String.format("%.6f", location.longitude)

        if (location.hasAltitude()) {
            tvAltitude.text = String.format("%.2f м", location.altitude)
        } else {
            tvAltitude.text = "Не доступно"
        }

        tvTime.text = currentTime
    }

    private fun saveLocationToJson(location: Location) {
        try {
            val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
            val currentTime = dateFormat.format(Date())

            val locationData = JSONObject().apply {
                put("latitude", location.latitude)
                put("longitude", location.longitude)
                put("altitude", if (location.hasAltitude()) location.altitude else "null")
                put("accuracy", location.accuracy)
                put("provider", location.provider)
                put("timestamp", currentTime)
                put("unix_timestamp", System.currentTimeMillis())
            }

            val fileNameFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val fileName = "location_data_${fileNameFormat.format(Date())}.json"

            val file = File(getExternalFilesDir(null), fileName)

            val locationsArray = JSONArray()
            val existingData = JSONObject()

            if (file.exists()) {
                try {
                    val content = file.readText()
                    if (content.isNotEmpty()) {
                        val existingJson = JSONObject(content)
                        if (existingJson.has("locations")) {
                            val existingArray = existingJson.getJSONArray("locations")
                            for (i in 0 until existingArray.length()) {
                                locationsArray.put(existingArray.get(i))
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e("LocationActivity", "Ошибка чтения файла: ${e.message}")
                }
            }

            locationsArray.put(locationData)
            existingData.put("locations", locationsArray)

            val fileWriter = FileWriter(file)
            fileWriter.write(existingData.toString(2))
            fileWriter.close()

            Log.d("LocationActivity", "Данные сохранены в: ${file.absolutePath}")

        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Ошибка при сохранении данных: ${e.message}", Toast.LENGTH_SHORT).show()
            Log.e("LocationActivity", "Ошибка сохранения: ${e.message}", e)
        }
    }

    private fun checkPermissions(): Boolean {
        val fineLocationGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseLocationGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return fineLocationGranted && coarseLocationGranted
    }

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            PERMISSION_REQUEST_CODE
        )
    }

    private fun isLocationEnabled(): Boolean {
        return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Разрешения предоставлены", Toast.LENGTH_SHORT).show()
                getLocation()
            } else {
                Toast.makeText(this, "Разрешения отклонены", Toast.LENGTH_SHORT).show()
                tvStatus.text = "Статус: Разрешения отклонены"
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun onResume() {
        super.onResume()
        if (checkPermissions() && isLocationEnabled()) {
            if (isLocationRequested || currentLocation != null) {
                try {
                    locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        LOCATION_UPDATE_INTERVAL,
                        LOCATION_UPDATE_DISTANCE,
                        this
                    )
                } catch (e: SecurityException) {
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            locationManager.removeUpdates(this)
        } catch (e: Exception) {
        }
    }
}
