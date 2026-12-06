package com.nexus.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF0B0D12)
private val SurfaceDark = Color(0xFF171A22)
private val Accent = Color(0xFFB6F36B)
private val Muted = Color(0xFF9298A5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusMusicApp() }
    }
}

@Composable
private fun NexusMusicApp() {
    var selectedTab by remember { mutableStateOf("Início") }
    MaterialTheme(colorScheme = darkColorScheme(
        background = Background, surface = SurfaceDark, primary = Accent,
        onPrimary = Color(0xFF10130B), onBackground = Color.White,
        onSurface = Color.White
    )) {
        Scaffold(containerColor = Background, bottomBar = {
            NavigationBar(containerColor = Color(0xFF11141B), contentColor = Muted) {
                listOf("Início", "Biblioteca", "Playlists", "Editor").forEach { tab ->
                    val icon = when (tab) {
                        "Início" -> Icons.Rounded.Home
                        "Biblioteca" -> Icons.Rounded.LibraryMusic
                        "Playlists" -> Icons.Rounded.QueueMusic
                        else -> Icons.Rounded.Edit
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, contentDescription = tab) },
                        label = { Text(tab, fontSize = 10.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Accent, selectedTextColor = Accent,
                            indicatorColor = Color(0xFF293322), unselectedIconColor = Muted,
                            unselectedTextColor = Muted
                        )
                    )
                }
            }
        }) { padding ->
            when (selectedTab) {
                "Início" -> HomeScreen(Modifier.padding(padding))
                "Biblioteca" -> EmptySection("Sua biblioteca", "Suas músicas locais aparecerão aqui.")
                "Playlists" -> EmptySection("Playlists", "Organize suas músicas do seu jeito.")
                else -> EmptySection("Editor de metadados", "Edite título, artista, álbum, gênero, ano e capas.")
            }
        }
    }
}

@Composable
private fun HomeScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize().background(Background),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 28.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("NEXUS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("MUSIC", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(SurfaceDark), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Headphones, null, tint = Accent)
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(SurfaceDark).padding(15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, null, tint = Muted)
                Spacer(Modifier.width(10.dp))
                Text("Buscar músicas, artistas e álbuns", color = Muted, fontSize = 13.sp)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("SEU SOM, DO SEU JEITO", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickCard("Músicas", Icons.Rounded.MusicNote, Modifier.weight(1f))
                    QuickCard("Álbuns", Icons.Rounded.Album, Modifier.weight(1f))
                    QuickCard("Artistas", Icons.Rounded.Person, Modifier.weight(1f))
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("TOCADO RECENTEMENTE", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SurfaceDark).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF293322)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = Accent, modifier = Modifier.size(30.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 13.dp)) {
                        Text("Nada tocando ainda", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Escolha uma música da biblioteca", color = Muted, fontSize = 12.sp)
                    }
                    Icon(Icons.Rounded.PlayCircle, null, tint = Accent, modifier = Modifier.size(32.dp))
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Nexus Music", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Sua música, em um só lugar.", color = Muted, fontSize = 12.sp)
                }
                Text("v1.0.0", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun QuickCard(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(SurfaceDark).clickable { }.padding(vertical = 17.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(23.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun EmptySection(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxSize().background(Background).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.LibraryMusic, null, tint = Accent, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(18.dp))
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}
