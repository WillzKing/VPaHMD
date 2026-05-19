package com.example.visprog

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.visprog.config.ServerConfig
import org.zeromq.SocketType
import org.zeromq.ZContext
import org.zeromq.ZMQ
import kotlin.concurrent.thread

class SocketsActivity : AppCompatActivity() {

    private val logTag = "ZMQ_SOCKETS"
    private var context: ZContext? = null
    private val contextLock = Any()

    private lateinit var statusTextView: TextView
    private lateinit var startButton: Button
    private lateinit var messageEditText: EditText
    private val uiHandler = Handler(Looper.getMainLooper())
    private var currentThread: Thread? = null
    private var internalServerThread: Thread? = null
    private var internalClientThread: Thread? = null
    private var isDestroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sockets)
        isDestroyed = false

        synchronized(contextLock) {
            if (context == null) {
                context = ZContext()
            }
        }

        statusTextView = findViewById(R.id.tvSockets)
        startButton = findViewById(R.id.buttonStartSocket)
        messageEditText = findViewById(R.id.editTextSocketMessage)

        messageEditText.setText(ServerConfig.serverIp)

        startButton.setOnClickListener {
            if (isDestroyed) return@setOnClickListener

            val ipAddress = messageEditText.text.toString()
            if (ipAddress.isNotBlank()) {
                startAndroidClient(ipAddress)
                it.isEnabled = false
            } else {
                startInternalTest()
                it.isEnabled = false
                statusTextView.text = "Running internal client-server test..."
            }
        }
    }

    private fun startAndroidClient(serverIp: String) {
        currentThread = thread {
            try {
                if (isDestroyed) return@thread

                synchronized(contextLock) {
                    if (context == null) context = ZContext()
                }

                val clientSocket = synchronized(contextLock) { context?.createSocket(SocketType.PUSH) }
                if (clientSocket == null) {
                    if (!isDestroyed) {
                        uiHandler.post {
                            statusTextView.text = "Error: ZMQ context is null"
                            startButton.isEnabled = true
                        }
                    }
                    return@thread
                }

                clientSocket.setReceiveTimeOut(5000)
                val serverAddress = if (serverIp.isNotEmpty()) "tcp://$serverIp:5558" else ServerConfig.getServerAddress()
                if (serverIp.isNotEmpty()) {
                    ServerConfig.setServer(serverIp)
                }
                if (!isDestroyed) {
                    uiHandler.post { statusTextView.text = "Connecting to $serverAddress" }
                }
                clientSocket.connect(serverAddress)

                val message = "Hello from Android!"
                clientSocket.send(message.toByteArray(ZMQ.CHARSET), 0)
                Log.d(logTag, "[CLIENT] Sent: $message")
                if (!isDestroyed) {
                    uiHandler.post {
                        statusTextView.append("\nMessage sent successfully")
                        startButton.isEnabled = true
                    }
                }
                clientSocket.close()
            } catch (e: Exception) {
                Log.e(logTag, "[CLIENT] Error: ${e.message}", e)
                if (!isDestroyed) {
                    uiHandler.post {
                        statusTextView.append("\nError: ${e.message}")
                        startButton.isEnabled = true
                    }
                }
            }
        }
    }

    private fun startInternalTest() {
        internalServerThread = thread { startInternalServer() }
        internalClientThread = thread {
            Thread.sleep(500)
            startInternalClient()
        }
    }

    private fun startInternalServer() {
        try {
            if (isDestroyed) return

            synchronized(contextLock) {
                if (context == null) context = ZContext()
            }
            val serverSocket = synchronized(contextLock) { context?.createSocket(SocketType.REP) } ?: return
            serverSocket.setReceiveTimeOut(500)
            serverSocket.bind("tcp://*:2222")

            while (!Thread.currentThread().isInterrupted && !isDestroyed && context != null) {
                try {
                    val requestBytes = serverSocket.recv(0)
                    if (requestBytes != null) {
                        val request = String(requestBytes, ZMQ.CHARSET)
                        Log.d(logTag, "[INTERNAL SERVER] Received: $request")
                        if (!isDestroyed) {
                            uiHandler.post { statusTextView.text = "Internal Server Received: $request" }
                        }

                        Thread.sleep(1000)

                        val response = "Hello from internal Android Server!"
                        serverSocket.send(response.toByteArray(ZMQ.CHARSET), 0)
                    }
                } catch (e: InterruptedException) {
                    break
                }
            }
            serverSocket.close()
        } catch (e: Exception) {
            Log.e(logTag, "[INTERNAL SERVER] Error: ${e.message}", e)
        }
    }

    private fun startInternalClient() {
        try {
            if (isDestroyed) return

            synchronized(contextLock) {
                if (context == null) context = ZContext()
            }
            val clientSocket = synchronized(contextLock) { context?.createSocket(SocketType.REQ) } ?: return
            clientSocket.setReceiveTimeOut(2000)
            clientSocket.connect("tcp://localhost:2222")
            val request = "Hello from internal Android client!"

            for (i in 1..3) {
                if (Thread.currentThread().isInterrupted || isDestroyed) break

                clientSocket.send(request.toByteArray(ZMQ.CHARSET), 0)
                Log.d(logTag, "[INTERNAL CLIENT] Sent: $request")

                val reply = clientSocket.recv(0)
                if (reply != null) {
                    val replyText = String(reply, ZMQ.CHARSET)
                    Log.d(logTag, "[INTERNAL CLIENT] Received: $replyText")
                    if (!isDestroyed) {
                        uiHandler.post { statusTextView.append("\nInternal client got reply.") }
                    }
                }
                Thread.sleep(500)
            }
            clientSocket.close()
            if (!isDestroyed) {
                uiHandler.post { startButton.isEnabled = true }
            }
        } catch (e: Exception) {
            Log.e(logTag, "[INTERNAL CLIENT] Error: ${e.message}", e)
            if (!isDestroyed) {
                uiHandler.post { startButton.isEnabled = true }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isDestroyed = true
        Log.d(logTag, "onDestroy called, cleaning up resources")

        currentThread?.interrupt()
        internalServerThread?.interrupt()
        internalClientThread?.interrupt()

        try {
            currentThread?.join(500)
            internalServerThread?.join(500)
            internalClientThread?.join(500)
        } catch (e: InterruptedException) {
            Log.e(logTag, "Interrupted while waiting for threads: ${e.message}")
        }

        synchronized(contextLock) {
            try {
                context?.destroy()
                context = null
            } catch (e: Exception) {
                Log.e(logTag, "Error destroying context: ${e.message}")
            }
        }
        Log.d(logTag, "Cleanup complete")
    }
}
