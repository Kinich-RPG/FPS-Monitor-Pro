package com.kinich.windowscursor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
            var service by remember { mutableStateOf(ShizukuManager.isRunning()) }
            var granted by remember { mutableStateOf(ShizukuManager.hasPermission()) }
            var speed by remember { mutableFloatStateOf(0f) }
            var status by remember { mutableStateOf("Checking Shizuku…") }

            MaterialTheme(colorScheme = darkColorScheme(
                primary = Blue, background = Navy, surface = Panel
            )) {
                Column(
                    Modifier.fillMaxSize().background(Navy).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Text("Windows Cursor Studio", fontSize = 25.sp)
                    Text("Windows 11 White Theme", color = Color.LightGray)
                    Surface(color = Panel, shape = RoundedCornerShape(18.dp)) {
                        Column(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("➤", fontSize = 82.sp, color = Color.White)
                            Text("White pointer preview", color = Color.LightGray)
                        }
                    }
                    Text("Shizuku: ${if (service) "Running" else "Not running"}")
                    Text("Permission: ${if (granted) "Granted" else "Not granted"}")
                    Button(onClick = {
                        service = ShizukuManager.isRunning()
                        if (service) ShizukuManager.requestPermission()
                        status = if (service) "Permission request sent. Reopen/check this screen after granting."
                            else "Start Shizuku first, then retry."
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect / Request Shizuku")
                    }
                    Text(status, color = Color.LightGray)
                    Text("Native pointer speed: ${speed.toInt()}")
                    Slider(value = speed, onValueChange = { speed = it }, valueRange = -7f..7f, steps = 13)
                    Button(onClick = {
                        try {
                            service = ShizukuManager.isRunning()
                            granted = ShizukuManager.hasPermission()
                            check(granted) { "Grant Shizuku permission first." }
                            PointerSettings.writeSpeed(speed.toInt())
                            status = "Pointer speed updated."
                        } catch (e: Exception) { status = e.message ?: "Could not apply setting." }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Apply pointer speed") }
                    OutlinedButton(onClick = {
                        try {
                            check(ShizukuManager.hasPermission()) { "Grant Shizuku permission first." }
                            PointerSettings.restoreDefaultSpeed()
                            speed = 0f
                            status = "Default pointer speed restored."
                        } catch (e: Exception) { status = e.message ?: "Restore failed." }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Restore default speed") }
                    Text(
                        "Note: this starter changes pointer speed only. It does not replace Android's native pointer artwork. ZUI framework support must be researched before enabling a system-wide white cursor.",
                        color = Color(0xFFFBBF24), fontSize = 12.sp
                    )
                }
            }
        }
    }
}
