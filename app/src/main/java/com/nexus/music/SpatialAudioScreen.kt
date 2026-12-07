package com.nexus.music

import android.media.AudioManager
import android.media.audiofx.Virtualizer
import android.os.Build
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
fun SpatialAudioScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("nexus_music_spatial_audio", android.content.Context.MODE_PRIVATE)
    }
    val sessionId = PlaybackAudioSession.sessionId.intValue
    val virtualizer = remember(sessionId) {
        if (sessionId > 0) runCatching { Virtualizer(0, sessionId) }.getOrNull() else null
    }
    val supported = virtualizer?.strengthSupported == true
    var enabled by rememberSaveable { mutableStateOf(preferences.getBoolean("enabled", false)) }
    var strength by rememberSaveable { mutableFloatStateOf(preferences.getInt("strength", 350).toFloat()) }
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    val platformSpatializerAvailable = remember {
        Build.VERSION.SDK_INT >= 32 && runCatching {
            audioManager.spatializer.isAvailable
        }.getOrDefault(false)
    }
    LaunchedEffect(enabled, strength, virtualizer) {
        preferences.edit().putBoolean("enabled", enabled).putInt("strength", strength.toInt()).apply()
        virtualizer?.let { effect ->
            runCatching {
                effect.enabled = enabled && supported
                if (supported) effect.setStrength(strength.toInt().coerceIn(0, 1000).toShort())
            }
        }
    }
    DisposableEffect(virtualizer) {
        onDispose { runCatching { virtualizer?.release() } }
    }
    Column(modifier.fillMaxSize().background(Color(0xFF0B0D12)).padding(18.dp)) {
        Text("ÁUDIO ESPACIAL", color = Color(0xFF9298A5), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text("Espacialização", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Amplia a sensação estéreo usando o efeito Virtualizer disponibilizado pelo Android para a sessão de reprodução.", color = Color(0xFF9298A5), fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        Column(Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(14.dp)).padding(14.dp)) {
            Text("Virtualizador do Android", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    sessionId <= 0 -> "Inicie uma música para conectar o efeito."
                    virtualizer == null -> "Este aparelho não disponibilizou o efeito Virtualizer."
                    !supported -> "O aparelho não permite ajustar a intensidade."
                    else -> "Efeito conectado à sessão de áudio atual."
                },
                color = Color(0xFF9298A5), fontSize = 11.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Ativar espacialização", color = Color.White, fontSize = 13.sp)
                Switch(checked = enabled && supported, onCheckedChange = { enabled = it }, enabled = supported)
            }
            Text("Intensidade · ${strength.toInt()} / 1000", color = Color.White, fontSize = 12.sp)
            Slider(
                value = strength,
                onValueChange = { strength = it },
                valueRange = 0f..1000f,
                enabled = supported && enabled,
                colors = SliderDefaults.colors(thumbColor = Color(0xFFB6F36B), activeTrackColor = Color(0xFFB6F36B))
            )
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(14.dp)).padding(14.dp)) {
            Text("Áudio espacial do aparelho", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(
                if (platformSpatializerAvailable) "O Android informa que há suporte a espacialização nesta saída. A ativação e os formatos compatíveis são controlados pelo sistema e pelo dispositivo conectado."
                else "O Android não informou suporte à API de espacialização nesta versão ou saída.",
                color = Color(0xFF9298A5), fontSize = 11.sp
            )
        }
        Spacer(Modifier.height(12.dp))
        Text("Importante: este recurso usa o efeito de áudio do sistema. Ele não é Dolby Atmos e não adiciona codecs ou licenças Dolby.", color = Color(0xFF9298A5), fontSize = 11.sp)
    }
}
