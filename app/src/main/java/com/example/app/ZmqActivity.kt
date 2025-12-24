package com.example.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import android.widget.Button
import android.widget.TextView
import android.widget.EditText
import android.widget.Toast
import kotlinx.coroutines.*
import org.zeromq.ZMQ

class ZmqActivity : AppCompatActivity() {

    private lateinit var btnStartLocalServer: Button
    private lateinit var btnStartLocalClient: Button
    private lateinit var btnSendLocal: Button
    private lateinit var btnConnectToPc: Button
    private lateinit var btnSendToPc: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvMessages: TextView
    private lateinit var etPcIp: EditText

    private var localContext: ZMQ.Context? = null
    private var localSocket: ZMQ.Socket? = null
    private var pcSocket: ZMQ.Socket? = null
    private var pcContext: ZMQ.Context? = null
    private var isLocalServerRunning = false
    private var serverJob: Job? = null
    private var messageCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_zmq)

        btnStartLocalServer = findViewById(R.id.btnStartLocalServer)
        btnStartLocalClient = findViewById(R.id.btnStartLocalClient)
        btnSendLocal = findViewById(R.id.btnSendLocal)
        btnConnectToPc = findViewById(R.id.btnConnectToPc)
        btnSendToPc = findViewById(R.id.btnSendToPc)
        tvStatus = findViewById(R.id.tvStatus)
        tvMessages = findViewById(R.id.tvMessages)
        etPcIp = findViewById(R.id.etPcIp)

        etPcIp.setText("10.0.2.2")

        btnStartLocalServer.setOnClickListener {
            startLocalServer()
        }

        btnStartLocalServer.setOnClickListener {
            startLocalServer()
        }

        btnStartLocalClient.setOnClickListener {
            startLocalClient()
        }

        btnSendLocal.setOnClickListener {
            sendLocalMessage()
        }

        btnConnectToPc.setOnClickListener {
            connectToPcServer()
        }

        btnSendToPc.setOnClickListener {
            sendToPcServer()
        }
    }

    private fun startLocalServer() {
        if (isLocalServerRunning) {
            stopLocalServer()
            return
        }

        localContext = ZMQ.context(1)
        localSocket = localContext?.socket(ZMQ.REP)

        serverJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                localSocket?.bind("tcp://*:5557")
                isLocalServerRunning = true

                withContext(Dispatchers.Main) {
                    btnStartLocalServer.text = "Остановить сервер"
                    tvStatus.text = "Локальный сервер запущен на порту 5557"
                    addMessage("Сервер: готов к приему сообщений")
                }

                while (isActive && isLocalServerRunning) {
                    val message = localSocket?.recvStr()
                    message?.let {
                        messageCount++
                        withContext(Dispatchers.Main) {
                            addMessage("Сервер получил: $it (всего: $messageCount)")
                        }

                        delay(100)
                        localSocket?.send("Ответ от локального сервера #$messageCount")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvStatus.text = "Ошибка сервера: ${e.message}"
                }
            }
        }
    }

    private fun stopLocalServer() {
        isLocalServerRunning = false
        serverJob?.cancel()
        localSocket?.close()
        localContext?.term()
        localSocket = null
        localContext = null

        btnStartLocalServer.text = "Запустить локальный сервер"
        tvStatus.text = "Локальный сервер остановлен"
        addMessage("Сервер: остановлен")
    }

    private fun startLocalClient() {
        if (localSocket != null && !isLocalServerRunning) {
            localSocket?.close()
            localContext?.term()
        }

        localContext = ZMQ.context(1)
        localSocket = localContext?.socket(ZMQ.REQ)

        try {
            localSocket?.connect("tcp://127.0.0.1:5557")
            tvStatus.text = "Локальный клиент подключен к 127.0.0.1:5557"
            addMessage("Клиент: подключен к локальному серверу")
        } catch (e: Exception) {
            tvStatus.text = "Ошибка: ${e.message}"
            addMessage("Клиент: ошибка подключения")
        }
    }

    private fun sendLocalMessage() {
        if (localSocket == null) {
            Toast.makeText(this, "Сначала запустите клиент", Toast.LENGTH_SHORT).show()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                localSocket?.send("Привет от локального клиента!")
                val response = localSocket?.recvStr()

                withContext(Dispatchers.Main) {
                    response?.let {
                        addMessage("Клиент получил: $it")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    addMessage("Клиент: ошибка отправки")
                }
            }
        }
    }

    private fun connectToPcServer() {
        val pcIp = etPcIp.text.toString().trim()
        if (pcIp.isEmpty()) {
            Toast.makeText(this, "Введите IP компьютера", Toast.LENGTH_SHORT).show()
            return
        }

        pcContext = ZMQ.context(1)
        pcSocket = pcContext?.socket(ZMQ.REQ)

        try {
            pcSocket?.connect("tcp://$pcIp:5556")
            tvStatus.text = "Подключено к ПК серверу: $pcIp:5556"
            addMessage("Подключение к ПК: установлено")
        } catch (e: Exception) {
            tvStatus.text = "Ошибка подключения к ПК"
            addMessage("ПК: ошибка подключения")
        }
    }

    private fun sendToPcServer() {
        if (pcSocket == null) {
            Toast.makeText(this, "Сначала подключитесь к ПК", Toast.LENGTH_SHORT).show()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                pcSocket?.send("Hello from Android!")
                val response = pcSocket?.recvStr()

                withContext(Dispatchers.Main) {
                    response?.let {
                        addMessage("ПК ответил: $it")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    addMessage("ПК: ошибка отправки")
                }
            }
        }
    }

    private fun addMessage(text: String) {
        val current = tvMessages.text.toString()
        tvMessages.text = "$current\n$text"
    }

    override fun onDestroy() {
        super.onDestroy()
        stopLocalServer()
        pcSocket?.close()
        pcContext?.term()
    }
}