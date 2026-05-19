package com.example.visprog.network

import android.util.Log
import com.example.visprog.data.LocationData
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.zeromq.SocketType
import org.zeromq.ZMQ

class ZeroMQClient(private val address: String = "192.168.0.11", private val port: Int = 5556) {

    private var context: ZMQ.Context? = null
    private var socket: ZMQ.Socket? = null
    private val TAG = "ZeroMQClient"
    private val scope = CoroutineScope(Dispatchers.IO)

    fun start() {
        scope.launch {
            try {
                context = ZMQ.context(1)
                socket = context?.socket(SocketType.REQ)
                socket?.setTCPKeepAlive(0)
                socket?.receiveTimeOut = 3000

                val connectionString = "tcp://$address:$port"
                Log.d(TAG, "Connecting to $connectionString")
                socket?.connect(connectionString)
            } catch (e: Exception) {
                Log.e(TAG, "Start error", e)
            }
        }
    }

    fun sendLocationData(locationData: LocationData) {
        scope.launch {
            if (socket == null) return@launch

            try {
                val json = Gson().toJson(locationData)
                Log.d(TAG, "Sending: $json")
                socket?.send(json.toByteArray(ZMQ.CHARSET))
                val reply = socket?.recv(0)
                Log.d(TAG, "Reply: ${String(reply ?: byteArrayOf())}")
            } catch (e: Exception) {
                Log.e(TAG, "Send error", e)
                reconnect()
            }
        }
    }

    private fun reconnect() {
        stop()
        start()
    }

    fun stop() {
        try {
            socket?.close()
            context?.term()
        } catch (e: Exception) {
            Log.e(TAG, "Stop error", e)
        }
        socket = null
        context = null
    }
}
