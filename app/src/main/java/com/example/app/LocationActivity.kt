package com.example.app

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LocationActivity : AppCompatActivity(), LocationListener {

    private lateinit var locationManager: LocationManager
    private lateinit var tvLatitude: TextView
    private lateinit var tvLongitude: TextView
    private lateinit var tvAltitude: TextView
    private lateinit var tvTime: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnGetLocation: Button
    private lateinit var btnSaveToFile: Button

    private var currentLocation: Location? = null

    companion object {
        private const val PERMISSION_REQUEST_CODE = 100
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
        btnSaveToFile = findViewById(R.id.btn_save_to_file)

        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        findViewById<Button>(R.id.btn_back_location).setOnClickListener {
            finish()
        }

        btnGetLocation.setOnClickListener {
            getLocation()
        }

        btnSaveToFile.setOnClickListener {
            Toast.makeText(this, "Функция записи в файл будет добавлена", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("MissingPermission")
    private fun getLocation() {
        if (checkPermissions()) {
            if (isLocationEnabled()) {
                tvStatus.text = "Статус: Получение данных..."

                var location: Location? = null

                try {
                    location = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)

                    if (location == null) {
                        location = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                    }

                } catch (e: SecurityException) {
                    e.printStackTrace()
                }

                if (location != null) {
                    currentLocation = location
                    updateLocationUI(location)
                    tvStatus.text = "Статус: Данные получены"
                    Toast.makeText(this, "Местоположение получено", Toast.LENGTH_SHORT).show()
                } else {
                    tvStatus.text = "Статус: Нет данных о местоположении"
                    Toast.makeText(this, "Нет данных о местоположении", Toast.LENGTH_SHORT).show()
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

    override fun onLocationChanged(location: Location) {

    }

    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {

    }

    override fun onProviderEnabled(provider: String) {
        Toast.makeText(this, "Провайдер $provider включен", Toast.LENGTH_SHORT).show()
    }

    override fun onProviderDisabled(provider: String) {
        Toast.makeText(this, "Провайдер $provider отключен", Toast.LENGTH_SHORT).show()
    }
}