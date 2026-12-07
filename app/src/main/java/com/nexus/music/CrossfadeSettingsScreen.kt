package com.nexus.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CrossfadeSettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("nexus_music_crossfade", android.content.Context.MODE_PRIVATE)
    }
    var enabled by rememberSaveable { mutableStateOf(preferences.getBoolean("enabled", false)) }
    var duration by rememberSaveable { mutableFloatStateOf(preferences.getInt("duration_seconds", 5).toFloat()) }
    LaunchedEffect(enabled, duration) {
        preferences.edit()
            .putBoolean("enabled", enabled)
            .putInt("duration_seconds", duration.toInt().coerceIn(2, 12))
            .apply()
    }
    Column(modifier.fillMaxSize().background(Color(0xFF0B0D12)).padding(18.dp)) {
        Text("TRANSIÇÃO DE FAIXAS", color = Color(0xFF9298A5), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text("Crossfade", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Sobrepõe o final da música atual ao início da próxima, reduzindo uma faixa enquanto aumenta a outra.", color = Color(0xFF9298A5), fontSize = 12.sp)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(14.dp)).padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Ativar crossfade real", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Usa dois players simultaneamente durante a transição.", color = Color(0xFF9298A5), fontSize = 11.sp)
                }
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }
            Spacer(Modifier.height(12.dp))
            Text("Duração · ${duration.toInt()} segundos", color = Color.White, fontSize = 13.sp)
            Slider(
                value = duration,
                onValueChange = { duration = it },
                valueRange = 2f..12f,
                steps = 9,
                enabled = enabled,
                colors = SliderDefaults.colors(thumbColor = Color(0xFFB6F36B), activeTrackColor = Color(0xFFB6F36B))
            )
        }
        Spacer(Modifier.height(12.dp))
        Text("A transição automática é ignorada quando não existe próxima faixa, em repetição de uma música ou quando a próxima faixa não fica pronta a tempo. A reprodução normal continua como alternativa.", color = Color(0xFF9298A5), fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        Text("O crossfade usa dois decodificadores durante alguns segundos e pode consumir mais bateria e memória.", color = Color(0xFF9298A5), fontSize = 11.sp)
    }
}
