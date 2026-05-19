package com.example.visprog.config

object ServerConfig {
    var serverIp: String = "192.168.0.11"
    var serverPort: Int = 5558

    fun getServerAddress(): String {
        return "tcp://$serverIp:$serverPort"
    }

    fun setServer(ip: String, port: Int = 5558) {
        serverIp = ip
        serverPort = port
    }
}

