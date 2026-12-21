package com.juord.recy

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AppBackground = Color(0xFF101114)
private val Panel = Color(0xFF1B1D22)
private val Accent = Color(0xFFFF4545)
private val Muted = Color(0xFF9A9DA6)

data class RecordingItem(val uri: android.net.Uri, val name: String, val duration: Long, val size: Long)

class MainActivity : ComponentActivity() {
    private var recording by mutableStateOf(false)
    private var paused by mutableStateOf(false)
    private var recordings by mutableStateOf<List<RecordingItem>>(emptyList())

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val service = Intent(this, RecordingService::class.java).apply {
                action = RecordingService.ACTION_START
                putExtra(RecordingService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(RecordingService.EXTRA_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
            recording = true
            paused = false
        }
    }

    private val audioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> requestScreenCapture() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RecyApp(
                recording = recording,
                paused = paused,
                recordings = recordings,
                onStart = { audioPermission.launch(Manifest.permission.RECORD_AUDIO) },
                onPause = { sendRecorderAction(RecordingService.ACTION_PAUSE); paused = true },
                onResume = { sendRecorderAction(RecordingService.ACTION_RESUME); paused = false },
                onStop = { sendRecorderAction(RecordingService.ACTION_STOP); recording = false; paused = false },
                onOpenRecording = { openRecording(it) }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        loadRecordings()
    }

    private fun loadRecordings() {
        val result = mutableListOf<RecordingItem>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE
        )
        val selection = if (Build.VERSION.SDK_INT >= 29) "${MediaStore.Video.Media.RELATIVE_PATH} = ?" else null
        val selectionArgs = if (Build.VERSION.SDK_INT >= 29) arrayOf("Movies/Recy/") else null
        try {
            contentResolver.query(
                collection, projection, selection, selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    result += RecordingItem(
                        ContentUris.withAppendedId(collection, id),
                        cursor.getString(nameColumn) ?: "Recording",
                        cursor.getLong(durationColumn),
                        cursor.getLong(sizeColumn)
                    )
                }
            }
        } catch (_: Exception) { }
        recordings = result
    }

    private fun openRecording(uri: android.net.Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivity(intent) } catch (_: Exception) { }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun sendRecorderAction(action: String) {
        startService(Intent(this, RecordingService::class.java).setAction(action))
    }
}

@Composable
private fun RecyApp(
    recording: Boolean,
    paused: Boolean,
    recordings: List<RecordingItem>,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onOpenRecording: (android.net.Uri) -> Unit
) {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = AppBackground) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("RECY", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        Text("Screen Recorder", color = Muted, fontSize = 13.sp)
                    }
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                }
                Column(
                    modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Screen recording", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("Capture your screen and save it as MP4.", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(20.dp))
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier.size(82.dp).background(Accent, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White, modifier = Modifier.size(42.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        when { !recording -> "Ready to record"; paused -> "Recording paused"; else -> "Recording in progress" },
                        color = Color.White, fontWeight = FontWeight.Medium
                    )
                    Text("Microphone audio • MP4 • 30 FPS target", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(14.dp))
                    if (!recording) {
                        Button(onClick = onStart, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                            Text("Start recording")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = if (paused) onResume else onPause) {
                                Text(if (paused) "Resume" else "Pause")
                            }
                            Button(onClick = onStop, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                                Text("Stop")
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = Accent)
                    Text("  Recordings", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text("${recordings.size} videos", color = Muted, fontSize = 12.sp)
                }
                if (recordings.isEmpty()) {
                    Text("Your saved videos will appear here.", color = Muted, fontSize = 13.sp)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recordings, key = { it.uri.toString() }) { item ->
                            Column(
                                modifier = Modifier.fillMaxWidth()
                                    .background(Panel, RoundedCornerShape(14.dp))
                                    .clickable { onOpenRecording(item.uri) }
                                    .padding(14.dp)
                            ) {
                                Text(item.name, color = Color.White, fontWeight = FontWeight.Medium)
                                Text("${formatDuration(item.duration)}  •  ${formatSize(item.size)}", color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("RECY  •  Version 0.3.0", color = Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

private fun formatDuration(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun formatSize(bytes: Long): String {
    return if (bytes >= 1024L * 1024L) "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else "%.0f KB".format(bytes / 1024.0)
}
