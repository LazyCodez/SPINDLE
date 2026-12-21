package com.lazycodez.spindle

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF090B10)
private val Panel = Color(0xFF141A23)
private val Accent = Color(0xFFB8F36B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SpindleApp() }
    }
}

@Composable
private fun SpindleApp() {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Shared account integration is not connected yet.") }
    MaterialTheme(colorScheme = darkColorScheme(background = Background, surface = Panel, primary = Accent, onPrimary = Color(0xFF10150B))) {
        Surface(Modifier.fillMaxSize(), color = Background) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Accent, shape = RoundedCornerShape(11.dp)) {
                        Icon(Icons.Default.MusicNote, null, tint = Color(0xFF10150B), modifier = Modifier.padding(9.dp).size(22.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("SPINDLE", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(30.dp))
                Text("Your sound,\nyour rules.", fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold)
                Text("Your personal music collection, together in one place.", color = Color(0xFF9AA5B4))
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = { message = "Android sign-in and cloud playback are the next integration steps." }, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
                Text(message, color = Color(0xFF9AA5B4), fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MusicNote, null, tint = Accent, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Nothing playing", fontWeight = FontWeight.SemiBold)
                            Text("Your music will live here", color = Color(0xFF9AA5B4), fontSize = 12.sp)
                        }
                        Text("▶", color = Accent, fontSize = 20.sp)
                    }
                }
            }
        }
    }
}
