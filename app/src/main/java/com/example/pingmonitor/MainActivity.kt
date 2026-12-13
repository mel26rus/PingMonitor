package com.example.pingmonitor

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.WindowManager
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.TimeUnit

data class HostStatus(
    val host: String,
    val pingMs: String = "...",
    val isAlive: Boolean? = null
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                PingScreen()
            }
        }
    }
}

fun hasStorageAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        true
    }
}

@Composable
fun PingScreen() {
    val context = LocalContext.current
    var hasAccess by remember { mutableStateOf(hasStorageAccess()) }
    var hosts by remember { mutableStateOf(loadOrCreateConfig()) }
    var statuses by remember { mutableStateOf(hosts.map { HostStatus(it) }) }
    var reloadTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(hosts, reloadTrigger) {
        statuses = hosts.map { HostStatus(it) }
        while (isActive) {
            val updated = coroutineScope {
                hosts.map { host ->
                    async(Dispatchers.IO) {
                        pingHost(host)
                    }
                }.awaitAll()
            }
            statuses = updated
            delay(1000L)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF121212)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Ping Monitor",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Text(
                text = "Config: Documents/PingMonitor/hosts.txt",
                fontSize = 12.sp,
                color = Color.Gray,
                fontFamily = FontFamily.Monospace
            )

            if (!hasAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Button(
                    onClick = {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant All Files Access")
                }
            }

            statuses.forEach { item ->
                HostCard(item)
            }

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = {
                    hasAccess = hasStorageAccess()
                    hosts = loadOrCreateConfig()
                    reloadTrigger++
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Reload hosts.txt")
            }
        }
    }
}

@Composable
fun HostCard(status: HostStatus) {
    val indicatorColor = when (status.isAlive) {
        true -> Color(0xFF4CAF50)
        false -> Color(0xFFF44336)
        null -> Color.Gray
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF1E1E1E), RoundedCornerShape(12.dp))
            .padding(20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = status.host,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            fontFamily = FontFamily.Monospace
        )

        Text(
            text = status.pingMs,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = indicatorColor,
            fontFamily = FontFamily.Monospace
        )
    }
}

fun loadOrCreateConfig(): List<String> {
    return try {
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val appDir = File(docsDir, "PingMonitor")
        if (!appDir.exists()) appDir.mkdirs()

        val configFile = File(appDir, "hosts.txt")
        if (!configFile.exists()) {
            configFile.writeText("1.1.1.1\n8.8.8.8\nya.ru\n")
        }

        val lines = configFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .take(3)

        if (lines.isEmpty()) listOf("1.1.1.1", "8.8.8.8", "ya.ru") else lines
    } catch (e: Exception) {
        listOf("1.1.1.1", "8.8.8.8", "Config read error")
    }
}

fun pingHost(host: String): HostStatus {
    return try {
        val process = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "1", host)
            .redirectErrorStream(true)
            .start()

        val finished = process.waitFor(1500, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            return HostStatus(host, "Timeout", false)
        }

        val output = process.inputStream.bufferedReader().readText()
        if (process.exitValue() == 0) {
            val regex = Regex("""time=([0-9.]+)\s*ms""")
            val match = regex.find(output)
            val ms = match?.groupValues?.get(1)?.let { "$it ms" } ?: "OK"
            HostStatus(host, ms, true)
        } else {
            HostStatus(host, "Unreachable", false)
        }
    } catch (e: Exception) {
        HostStatus(host, "Error", false)
    }
}
