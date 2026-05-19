package com.example.visprog.data

data class LocationData(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
    val time: Long,
    val accuracy: Float = 0.0f
)
