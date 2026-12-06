package com.kinich.windowscursor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Navy = Color(0xFF111827)
private val Panel = Color(0xFF1F2937)
private val Blue = Color(0xFF3B82F6)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var running by remember { mutableStateOf(ShizukuManager.isRunning()) }
            var granted by remember { mutableStateOf(ShizukuManager.hasPermission()) }
            var connected by remember { mutableStateOf(false) }
            var speed by remember { mutableFloatStateOf(0f) }
            var status by remember { mutableStateOf("Check Shizuku, then connect.") }
            var cursorApiStatus by remember { mutableStateOf("Connect Shizuku to check native cursor support.") }

            MaterialTheme(colorScheme = darkColorScheme(
                primary = Blue, background = Navy, surface = Panel
            )) {
                Column(
                    Modifier.fillMaxSize().background(Navy)
                        .verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Text("Windows Cursor Studio", fontSize = 25.sp, color = Color.White)
                    Text("Windows 11 White Theme", color = Color.LightGray)
                    Surface(color = Panel, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("➤", fontSize = 82.sp, color = Color.White)
                            Text("White pointer preview", color = Color.LightGray)
                        }
                    }
                    Text("Shizuku: " + if (running) "Running" else "Not running", color = Color.White)
                    Text("Permission: " + if (granted) "Granted" else "Not granted", color = Color.White)
                    Text("User service: " + if (connected) "Connected" else "Not connected", color = Color.White)
                    Button(onClick = {
                        running = ShizukuManager.isRunning()
                        granted = ShizukuManager.hasPermission()
                        when {
                            !running -> status = "Start Shizuku first, then retry."
                            !granted -> {
                                ShizukuManager.requestPermission()
                                status = "Grant Shizuku permission, then tap Connect again."
                            }
                            else -> {
                                status = "Connecting to Shizuku…"
                                ShizukuManager.bindUserService(this@MainActivity) { ok ->
                                    runOnUiThread {
                                        connected = ok
                                        if (ok) {
                                            try {
                                                speed = PointerSettings.readSpeed().toFloat()
                                                cursorApiStatus = PointerSettings.getCursorApiStatus()
                                                status = "Shizuku user service connected."
                                            } catch (e: Exception) {
                                                status = e.message ?: "Could not read pointer speed."
                                            }
                                        } else status = "Could not connect to Shizuku service."
                                    }
                                }
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect / Request Shizuku")
                    }
                    Text(status, color = Color.LightGray)
                    Text("Native cursor API: $cursorApiStatus", color = Color(0xFF93C5FD), fontSize = 12.sp)
                    Button(onClick = {
                        try {
                            check(connected) { "Connect to Shizuku first." }
                            status = PointerSettings.applyWindowsCursor()
                        } catch (e: Exception) {
                            status = "Could not apply native cursor: ${e.message ?: e.javaClass.simpleName}"
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Apply Windows 11 White Cursor")
                    }
                    OutlinedButton(onClick = {
                        try {
                            check(connected) { "Connect to Shizuku first." }
                            status = PointerSettings.restoreSystemCursor()
                        } catch (e: Exception) {
                            status = "Could not restore cursor: ${e.message ?: e.javaClass.simpleName}"
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Restore Android Default Cursor")
                    }
                    Text("Native pointer speed: ${speed.toInt()}", color = Color.White)
                    Slider(value = speed, onValueChange = { speed = it },
                        valueRange = -7f..7f, steps = 13)
                    Button(onClick = {
                        try {
                            check(connected) { "Connect to Shizuku first." }
                            PointerSettings.writeSpeed(speed.toInt())
                            status = "Pointer speed updated."
                        } catch (e: Exception) {
                            status = e.message ?: "Could not apply setting."
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Apply pointer speed")
                    }
                    OutlinedButton(onClick = {
                        try {
                            check(connected) { "Connect to Shizuku first." }
                            PointerSettings.restoreDefaultSpeed()
                            speed = 0f
                            status = "Default pointer speed restored."
                        } catch (e: Exception) {
                            status = e.message ?: "Restore failed."
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Restore default speed")
                    }
                    Text(
                        "Experimental: this uses Android's hidden InputManager cursor API through Shizuku. Lenovo ZUI or Android may block it. If blocked, the app will show the error and the system cursor will remain unchanged.",
                        color = Color(0xFFFBBF24), fontSize = 12.sp
                    )
                }
            }
        }
    }
}
