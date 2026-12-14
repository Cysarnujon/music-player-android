package com.nexus.music

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private val BackupBackground = Color(0xFF0B0D12)
private val BackupSurface = Color(0xFF171A22)
private val BackupAccent = Color(0xFFB6F36B)
private val BackupMuted = Color(0xFF9298A5)

object NexusBackup {
    // Downloads offline (ids + cache/DB do Media3, URIs com token) e servidor
    // remoto (blob único criptografado com credenciais) ficam fora de propósito:
    // não são portáveis nem seguros para texto puro.
    private val preferenceFiles = listOf(
        "nexus_music_library",
        "nexus_music_equalizer",
        "nexus_music_extras",
        "nexus_music_crossfade",
        "nexus_music_spatial_audio"
    )

    fun export(context: Context): String {
        val root = JSONObject()
        root.put("format", "nexus-music-backup")
        root.put("version", 1)
        root.put("createdAt", System.currentTimeMillis())
        val allPreferences = JSONObject()
        preferenceFiles.forEach { fileName ->
            val prefs = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
            val values = JSONObject()
            prefs.all.forEach { (key, value) ->
                when (value) {
                    is Set<*> -> values.put(key, JSONArray(value.filterIsInstance<String>()))
                    is String, is Boolean, is Int, is Long, is Float, is Double -> values.put(key, value)
                }
            }
            allPreferences.put(fileName, values)
        }
        root.put("preferences", allPreferences)
        return root.toString(2)
    }

    fun restore(context: Context, backup: String): Boolean {
        return runCatching {
            val root = JSONObject(backup)
            require(root.optString("format") == "nexus-music-backup")
            require(root.optInt("version") == 1)
            val allPreferences = root.getJSONObject("preferences")
            preferenceFiles.forEach { fileName ->
                val values = allPreferences.optJSONObject(fileName) ?: return@forEach
                // Sem clear(): chaves presentes no backup substituem as atuais;
                // campos ausentes (backups antigos) preservam os valores atuais.
                val editor = context.getSharedPreferences(fileName, Context.MODE_PRIVATE).edit()
                values.keys().forEach { key ->
                    when (val value = values.get(key)) {
                        is JSONArray -> editor.putStringSet(
                            key,
                            (0 until value.length()).map { value.optString(it) }.toSet()
                        )
                        is String -> editor.putString(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Double -> editor.putFloat(key, value.toFloat())
                        else -> Unit
                    }
                }
                editor.apply()
            }
            true
        }.getOrDefault(false)
    }
}

@Composable
fun BackupScreen(
    modifier: Modifier = Modifier,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var showRestoreConfirm by remember { mutableStateOf(false) }
    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = { Text("Restaurar cópia de segurança?") },
            text = {
                Text("Apenas os itens presentes neste backup substituem os atuais (playlists, favoritos, histórico e configurações). Itens ausentes — por exemplo, em backups antigos — são mantidos como estão. Arquivos de áudio não são apagados. Deseja continuar?")
            },
            confirmButton = {
                TextButton(onClick = {
                    showRestoreConfirm = false
                    onImport()
                }) { Text("Substituir e restaurar") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }) { Text("Cancelar") }
            }
        )
    }
    Column(modifier.fillMaxSize().background(BackupBackground).padding(20.dp)) {
        Text("PROTEÇÃO DOS DADOS", color = BackupMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text("Backup e restauração", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Salve playlists, favoritos, histórico, letras armazenadas e configurações de equalizador, crossfade e áudio espacial. Downloads offline e servidor/credenciais não entram no backup. As músicas permanecem nos locais originais do aparelho.",
            color = BackupMuted, fontSize = 12.sp
        )
        Spacer(Modifier.height(18.dp))
        Card(colors = CardDefaults.cardColors(containerColor = BackupSurface), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Icon(Icons.Rounded.Backup, contentDescription = null, tint = BackupAccent)
                Spacer(Modifier.height(8.dp))
                Text("Criar cópia de segurança", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Exporta os dados do Nexus Music para um arquivo JSON escolhido por você.", color = BackupMuted, fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                Button(onClick = onExport) { Text("Exportar backup") }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = BackupSurface), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Icon(Icons.Rounded.Restore, contentDescription = null, tint = BackupAccent)
                Spacer(Modifier.height(8.dp))
                Text("Restaurar cópia", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Importa as preferências de um backup Nexus Music. Não apaga nem move arquivos de áudio.", color = BackupMuted, fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { showRestoreConfirm = true }) { Text("Selecionar backup") }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Guarde o arquivo exportado em um local seguro. O backup JSON não é criptografado.", color = BackupMuted, fontSize = 11.sp)
    }
}
