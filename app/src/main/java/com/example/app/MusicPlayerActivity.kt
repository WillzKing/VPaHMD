package com.example.app

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.TimeUnit
import android.util.Log


class MusicPlayerActivity : AppCompatActivity() {

    private lateinit var mediaPlayer: MediaPlayer
    private lateinit var seekBar: SeekBar
    private lateinit var volumeSeekBar: SeekBar
    private lateinit var tvCurrentTrack: TextView
    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var listViewTracks: ListView
    private lateinit var btnPlayPause: Button
    private lateinit var btnPrev: Button
    private lateinit var btnNext: Button
    private lateinit var btnRewind: Button
    private lateinit var btnForward: Button
    private lateinit var btnRefresh: Button

    private var currentTrackIndex = 0
    private var trackList = mutableListOf<String>()
    private var handler = Handler(Looper.getMainLooper())
    private var isPlaying = false
    private var wasPlayingBeforeSeek = false
    private var currentPosition = 0

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            scanMusicFiles()
        } else {
            Toast.makeText(this, "Разрешение необходимо для работы плеера", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_music_player)

        initViews()

        mediaPlayer = MediaPlayer()

        findViewById<Button>(R.id.btn_back).setOnClickListener {
            finish()
        }

        btnRefresh.setOnClickListener {
            scanMusicFiles()
        }

        requestPermissions()

        setupControlButtons()
        setupSeekBar()
        setupVolumeControl()
    }

    override fun onResume() {
        super.onResume()
        if (hasPermissions()) {
            scanMusicFiles()
        }
    }

    private fun initViews() {
        seekBar = findViewById(R.id.seek_bar)
        volumeSeekBar = findViewById(R.id.volume_seek_bar)
        tvCurrentTrack = findViewById(R.id.tv_current_track)
        tvCurrentTime = findViewById(R.id.tv_current_time)
        tvTotalTime = findViewById(R.id.tv_total_time)
        listViewTracks = findViewById(R.id.list_view_tracks)
        btnPlayPause = findViewById(R.id.btn_play_pause)
        btnPrev = findViewById(R.id.btn_prev)
        btnNext = findViewById(R.id.btn_next)
        btnRewind = findViewById(R.id.btn_rewind)
        btnForward = findViewById(R.id.btn_forward)
        btnRefresh = findViewById(R.id.btn_refresh)
    }

    private fun hasPermissions(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissions() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (!hasPermissions()) {
            requestPermissionLauncher.launch(permission)
        } else {
            scanMusicFiles()
        }
    }

    private fun scanMusicFiles() {
        Toast.makeText(this, "Сканирование музыки...", Toast.LENGTH_SHORT).show()

        trackList.clear()

        val scanPaths = listOf(
            Environment.getExternalStorageDirectory().path + "/Music",
            Environment.getExternalStorageDirectory().path + "/Download",
            Environment.getExternalStorageDirectory().path + "/Downloads",
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).path
        )

        var totalFilesFound = 0

        for (musicPath in scanPaths) {
            val directory = File(musicPath)

            if (directory.exists() && directory.isDirectory) {
                val files = getAllMusicFiles(directory)
                trackList.addAll(files)
                totalFilesFound += files.size
            }
        }

        if (trackList.isEmpty()) {
            val rootPath = Environment.getExternalStorageDirectory().path
            val rootDir = File(rootPath)
            if (rootDir.exists() && rootDir.isDirectory) {
                Toast.makeText(this, "Поиск во всей памяти...", Toast.LENGTH_SHORT).show()
                val recursiveFiles = findMusicFilesRecursive(rootDir)
                trackList.addAll(recursiveFiles)
                totalFilesFound = trackList.size
            }
        }

        if (trackList.isNotEmpty()) {
            updateTrackList()
            if (trackList.isNotEmpty()) {
                val fileName = File(trackList[0]).name
                val nameWithoutExtension = fileName.substringBeforeLast(".")
                tvCurrentTrack.text = nameWithoutExtension
                tvCurrentTime.text = "0:00"
                tvTotalTime.text = "0:00"
                seekBar.progress = 0
            }
            Toast.makeText(this, "Найдено треков: $totalFilesFound", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Музыкальные файлы не найдены", Toast.LENGTH_LONG).show()
            updateTrackList()
        }
    }

    private fun getAllMusicFiles(directory: File): List<String> {
        val musicFiles = mutableListOf<String>()

        try {
            val files = directory.listFiles()
            if (files != null) {
                for (file in files) {
                    if (!file.isDirectory && isMusicFile(file)) {
                        musicFiles.add(file.absolutePath)
                    } else if (file.isDirectory) {
                        musicFiles.addAll(getAllMusicFiles(file))
                    }
                }
            }
        } catch (e: SecurityException) {
        }

        return musicFiles
    }

    private fun findMusicFilesRecursive(directory: File): List<String> {
        val musicFiles = mutableListOf<String>()

        try {
            val files = directory.listFiles()
            if (files != null) {
                for (file in files) {
                    if (!file.isDirectory && isMusicFile(file)) {
                        musicFiles.add(file.absolutePath)
                    } else if (file.isDirectory) {
                        // Пропускаем системные папки
                        if (!file.name.startsWith(".") &&
                            file.name != "Android" &&
                            file.name != "Lost.dir") {
                            musicFiles.addAll(findMusicFilesRecursive(file))
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
        }

        return musicFiles
    }

    private fun isMusicFile(file: File): Boolean {
        val name = file.name.lowercase()
        return name.endsWith(".mp3") ||
                name.endsWith(".wav") ||
                name.endsWith(".ogg") ||
                name.endsWith(".flac") ||
                name.endsWith(".m4a") ||
                name.endsWith(".aac")
    }

    private fun updateTrackList() {
        val trackNames = if (trackList.isNotEmpty()) {
            trackList.mapIndexed { index, path ->
                val fileName = File(path).name
                val nameWithoutExtension = fileName.substringBeforeLast(".")
                "${index + 1}. $nameWithoutExtension"
            }
        } else {
            listOf("Треки не найдены")
        }

        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_list_item_1,
            trackNames
        ) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val view = super.getView(position, convertView, parent)

                val textView = view.findViewById<TextView>(android.R.id.text1)

                textView.setTextColor(android.graphics.Color.WHITE)

                textView.textSize = 16f

                textView.setPadding(16, 16, 16, 16)

                view.setBackgroundColor(android.graphics.Color.parseColor("#1e1e1e"))

                return view
            }
        }

        listViewTracks.adapter = adapter

        listViewTracks.setOnItemClickListener { _, _, position, _ ->
            if (trackList.isNotEmpty() && position < trackList.size) {
                currentPosition = 0
                playTrack(position)
            }
        }
    }

    private fun playTrack(index: Int) {
        if (index >= 0 && index < trackList.size) {
            currentTrackIndex = index

            try {
                mediaPlayer.reset()
                mediaPlayer.setDataSource(trackList[index])
                mediaPlayer.prepare()

                val fileName = File(trackList[index]).name
                val nameWithoutExtension = fileName.substringBeforeLast(".")
                tvCurrentTrack.text = nameWithoutExtension

                seekBar.max = mediaPlayer.duration
                tvTotalTime.text = formatTime(mediaPlayer.duration)

                if (currentPosition > 0 && currentTrackIndex == index) {
                    mediaPlayer.seekTo(currentPosition)
                } else {
                    currentPosition = 0
                }

                mediaPlayer.start()
                isPlaying = true
                btnPlayPause.text = "⏸"

                updateSeekBar()

            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun setupControlButtons() {
        btnPlayPause.setOnClickListener {
            if (trackList.isEmpty()) {
                Toast.makeText(this, "Нет треков", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (isPlaying) {
                mediaPlayer.pause()
                btnPlayPause.text = "▶"
                isPlaying = false
                currentPosition = mediaPlayer.currentPosition
            } else {
                if (mediaPlayer.isPlaying) {
                    mediaPlayer.start()
                } else {
                    playTrack(currentTrackIndex)
                }
                btnPlayPause.text = "⏸"
                isPlaying = true
            }
        }

        btnRewind.setOnClickListener {
            if (mediaPlayer.isPlaying || mediaPlayer.duration > 0) {
                val newPosition = mediaPlayer.currentPosition - 10000
                if (newPosition < 0) {
                    mediaPlayer.seekTo(0)
                } else {
                    mediaPlayer.seekTo(newPosition)
                }
                seekBar.progress = mediaPlayer.currentPosition
                tvCurrentTime.text = formatTime(mediaPlayer.currentPosition)
                currentPosition = mediaPlayer.currentPosition
            }
        }

        btnPrev.setOnClickListener {
            if (trackList.isNotEmpty()) {
                currentTrackIndex = if (currentTrackIndex > 0) currentTrackIndex - 1 else trackList.size - 1
                currentPosition = 0
                playTrack(currentTrackIndex)
            }
        }

        btnNext.setOnClickListener {
            if (trackList.isNotEmpty()) {
                currentTrackIndex = if (currentTrackIndex < trackList.size - 1) currentTrackIndex + 1 else 0
                currentPosition = 0
                playTrack(currentTrackIndex)
            }
        }

        btnForward.setOnClickListener {
            if (mediaPlayer.isPlaying || mediaPlayer.duration > 0) {
                val newPosition = mediaPlayer.currentPosition + 10000
                if (newPosition > mediaPlayer.duration) {
                    mediaPlayer.seekTo(mediaPlayer.duration)
                } else {
                    mediaPlayer.seekTo(newPosition)
                }
                seekBar.progress = mediaPlayer.currentPosition
                tvCurrentTime.text = formatTime(mediaPlayer.currentPosition)
                currentPosition = mediaPlayer.currentPosition
            }
        }
    }

    private fun setupSeekBar() {
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tvCurrentTime.text = formatTime(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                wasPlayingBeforeSeek = mediaPlayer.isPlaying
                if (wasPlayingBeforeSeek) {
                    mediaPlayer.pause()
                }
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                if (seekBar != null) {
                    mediaPlayer.seekTo(seekBar.progress)
                    currentPosition = seekBar.progress

                    if (wasPlayingBeforeSeek) {
                        mediaPlayer.start()
                    }
                }
            }
        })
    }

    private fun updateSeekBar() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (mediaPlayer.isPlaying) {
                    val currentPos = mediaPlayer.currentPosition
                    seekBar.progress = currentPos
                    tvCurrentTime.text = formatTime(currentPos)
                    currentPosition = currentPos
                    handler.postDelayed(this, 1000)
                }
            }
        }, 1000)
    }

    private fun setupVolumeControl() {
        val audioManager = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val maxVolume = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val currentVolume = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        volumeSeekBar.max = maxVolume
        volumeSeekBar.progress = currentVolume

        volumeSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, progress, 0)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun formatTime(milliseconds: Int): String {
        val minutes = TimeUnit.MILLISECONDS.toMinutes(milliseconds.toLong())
        val seconds = TimeUnit.MILLISECONDS.toSeconds(milliseconds.toLong()) -
                TimeUnit.MINUTES.toSeconds(minutes)
        return String.format("%d:%02d", minutes, seconds)
    }

    override fun onPause() {
        super.onPause()
        if (mediaPlayer.isPlaying) {
            mediaPlayer.pause()
            isPlaying = false
            btnPlayPause.text = "▶"
            currentPosition = mediaPlayer.currentPosition
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mediaPlayer.release()
        handler.removeCallbacksAndMessages(null)
    }
}