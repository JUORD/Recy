package com.juord.recy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.content.pm.ServiceInfo
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecordingService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var outputUri: Uri? = null
    private var outputDescriptor: ParcelFileDescriptor? = null
    private var isPaused = false
    private var recorderStarted = false
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_START -> {
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIFICATION_ID, notification("Preparing screen recording"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                } else {
                    startForeground(NOTIFICATION_ID, notification("Preparing screen recording"))
                }
                val code = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA)
                }
                if (data == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startCapture(code, data, intent)
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent, config: Intent) {
        try {
            stopping = false
            recorderStarted = false
            val targetHeight = config.getIntExtra(EXTRA_HEIGHT, 480).coerceIn(360, 1080)
            val frameRate = config.getIntExtra(EXTRA_FPS, 30).coerceIn(15, 60)
            val bitRate = config.getIntExtra(EXTRA_BITRATE, 4_000_000).coerceIn(1_000_000, 12_000_000)
            val recordAudio = config.getBooleanExtra(EXTRA_AUDIO, true)
            val audioBitRate = config.getIntExtra(EXTRA_AUDIO_BITRATE, 64_000).coerceIn(64_000, 192_000)
            val audioSampleRate = config.getIntExtra(EXTRA_AUDIO_SAMPLE_RATE, 22_050).coerceIn(22_050, 48_000)

            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val shortSide = minOf(metrics.widthPixels, metrics.heightPixels)
            val scale = minOf(1f, targetHeight.toFloat() / shortSide.toFloat())
            var width = (metrics.widthPixels * scale).toInt() and 1.inv()
            var height = (metrics.heightPixels * scale).toInt() and 1.inv()
            width = width.coerceAtLeast(2)
            height = height.coerceAtLeast(2)

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "RECY_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Recy")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            outputUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create output video")
            outputDescriptor = contentResolver.openFileDescriptor(outputUri!!, "w")
                ?: error("Could not open output video")

            recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder?.apply {
                if (recordAudio) setAudioSource(MediaRecorder.AudioSource.MIC)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(outputDescriptor!!.fileDescriptor)
                setVideoSize(width, height)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoEncodingBitRate(bitRate)
                setVideoFrameRate(frameRate)
                if (recordAudio) {
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioEncodingBitRate(audioBitRate)
                    setAudioSamplingRate(audioSampleRate)
                }
                prepare()
            }
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopRecording()
                }
            }, null)
            virtualDisplay = projection?.createVirtualDisplay(
                "RecyScreenCapture", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder?.surface, null, null
            )
            recorder?.start()
            recorderStarted = true
            updateNotification("Recording • ${height}p • ${frameRate} FPS")
        } catch (_: Exception) {
            stopRecording()
        }
    }

    private fun pauseRecording() {
        if (Build.VERSION.SDK_INT >= 24 && !isPaused && recorderStarted) {
            try {
                recorder?.pause()
                isPaused = true
                updateNotification("Recording paused")
            } catch (_: Exception) { }
        }
    }

    private fun resumeRecording() {
        if (Build.VERSION.SDK_INT >= 24 && isPaused && recorderStarted) {
            try {
                recorder?.resume()
                isPaused = false
                updateNotification("Recording resumed")
            } catch (_: Exception) { }
        }
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        val wasStarted = recorderStarted
        try { if (wasStarted) recorder?.stop() } catch (_: Exception) { }
        try { virtualDisplay?.release() } catch (_: Exception) { }
        try { recorder?.reset(); recorder?.release() } catch (_: Exception) { }
        recorder = null
        virtualDisplay = null
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        try { outputDescriptor?.close() } catch (_: Exception) { }
        outputDescriptor = null
        val savedUri = outputUri
        if (savedUri != null) {
            try {
                if (wasStarted) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val publish = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                        contentResolver.update(savedUri, publish, null, null)
                    }
                } else {
                    contentResolver.delete(savedUri, null, null)
                }
            } catch (_: Exception) { }
        }
        outputUri = null
        recorderStarted = false
        isPaused = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(message: String): Notification {
        val channelId = "recy_recording"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Screen recording", NotificationManager.IMPORTANCE_LOW)
            )
        }
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
                .setContentTitle("Recy").setContentText(message)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setOngoing(true).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Recy").setContentText(message)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setOngoing(true).build()
        }
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        if (!stopping && (recorder != null || projection != null)) stopRecording()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.juord.recy.START"
        const val ACTION_STOP = "com.juord.recy.STOP"
        const val ACTION_PAUSE = "com.juord.recy.PAUSE"
        const val ACTION_RESUME = "com.juord.recy.RESUME"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "result_data"
        const val EXTRA_HEIGHT = "record_height"
        const val EXTRA_FPS = "record_fps"
        const val EXTRA_BITRATE = "record_bitrate"
        const val EXTRA_AUDIO = "record_audio"
        const val EXTRA_AUDIO_BITRATE = "record_audio_bitrate"
        const val EXTRA_AUDIO_SAMPLE_RATE = "record_audio_sample_rate"
        private const val NOTIFICATION_ID = 41
    }
}