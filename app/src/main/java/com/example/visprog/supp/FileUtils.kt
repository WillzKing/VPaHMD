package com.example.visprog

import android.util.Log
import com.google.gson.Gson
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.*

object FileUtils {
    private const val TAG = "FileUtils"
    private val gson = Gson()
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    
    data class CombinedData(
        val telephony: List<Map<String, Any>>? = null,
        val location: LocationData? = null,
        val networkUsage: NetworkUsageData? = null,
        val timestamp: Long = System.currentTimeMillis()
    )
    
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
        val topApps: List<AppUsage>? = null
    )
    
    data class AppUsage(val packageName: String, val bytes: Long)

    fun saveCombinedDataToFile(file: File, data: CombinedData) {
        try {
            // Создаём директорию если не существует
            file.parentFile?.mkdirs()
            
            // Преобразуем в JSON
            val json = gson.toJson(data)
            
            // Пишем в файл (append mode)
            FileWriter(file, true).use { writer ->
                writer.write(json)
                writer.write("\n")
                writer.flush()
            }
            
            Log.d(TAG, "Data saved to ${file.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Error saving data: ${e.message}")
        }
    }

    fun getLogFileSize(file: File): Long {
        return if (file.exists()) file.length() else 0
    }

    fun getLineCount(file: File): Int {
        return if (file.exists()) {
            file.readLines().size
        } else 0
    }

    fun clearLogFile(file: File): Boolean {
        return try {
            if (file.exists()) {
                file.writeText("")
                Log.d(TAG, "Log file cleared")
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error clearing log: ${e.message}")
            false
        }
    }

    fun getFormattedTimestamp(timestamp: Long): String {
        return try {
            dateFormat.format(Date(timestamp))
        } catch (e: Exception) {
            timestamp.toString()
        }
    }
}