package com.example.dewpointmonitor

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DewPointCheckWorker.scheduleEvery3Hours(this)

        setContent {
            MaterialTheme {
                DewPointMonitorScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DewPointMonitorScreen() {
    val context = LocalContext.current
    val dao = remember { AppDatabase.getDatabase(context).dewPointDao() }
    val readings by dao.observeRecentReadings().collectAsState(initial = emptyList())
    val prefs = remember { context.getSharedPreferences("dew_prefs", Context.MODE_PRIVATE) }

    var threshold by remember { mutableStateOf(prefs.getFloat("alarm_threshold", 16.0f)) }
    var latText by remember { mutableStateOf(prefs.getFloat("lat", 45.4642f).toString()) }
    var lonText by remember { mutableStateOf(prefs.getFloat("lon", 9.1900f).toString()) }
    var localSites by remember { mutableStateOf(WeatherMultiSourceRepository.loadSavedLocalSites(context)) }
    var showAddSiteDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (readings.isEmpty()) {
            DewPointCheckWorker.runImmediateCheck(context)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Monitor Punto di Rugiada") },
                actions = {
                    TextButton(onClick = { DewPointCheckWorker.runImmediateCheck(context) }) {
                        Text("Aggiorna")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Soglia Allarme: %.1f °C".format(threshold),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Slider(
                            value = threshold,
                            onValueChange = {
                                threshold = it
                                prefs.edit().putFloat("alarm_threshold", it).apply()
                            },
                            valueRange = -5f..30f
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = latText,
                                onValueChange = {
                                    latText = it
                                    it.toFloatOrNull()?.let { v -> prefs.edit().putFloat("lat", v).apply() }
                                },
                                label = { Text("Latitudine") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = lonText,
                                onValueChange = {
                                    lonText = it
                                    it.toFloatOrNull()?.let { v -> prefs.edit().putFloat("lon", v).apply() }
                                },
                                label = { Text("Longitudine") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Siti HTML locali attivi: ${localSites.size}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            OutlinedButton(onClick = { showAddSiteDialog = true }) {
                                Text("+ Aggiungi Sito")
                            }
                        }
                        if (localSites.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            localSites.forEach { site ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("• ${site.name}", style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = {
                                        val updated = localSites - site
                                        localSites = updated
                                        WeatherMultiSourceRepository.saveLocalSites(context, updated)
                                    }) {
                                        Text("Rimuovi", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text("Storico Rilevazioni (ogni 3h) e Trend", style = MaterialTheme.typography.titleMedium)
            }

            items(readings) { item ->
                ReadingRow(item, threshold)
            }
        }
    }

    if (showAddSiteDialog) {
        AddLocalSiteDialog(
            onDismiss = { showAddSiteDialog = false },
            onSave = { newSite ->
                val updated = localSites + newSite
                localSites = updated
                WeatherMultiSourceRepository.saveLocalSites(context, updated)
                showAddSiteDialog = false
            }
        )
    }
}

@Composable
fun AddLocalSiteDialog(onDismiss: () -> Unit, onSave: (LocalSiteConfig) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var dewSelector by remember { mutableStateOf("") }
    var tempSelector by remember { mutableStateOf("") }
    var humSelector by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aggiungi Sito Meteo Locale") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome stazione (es. ARPA)") })
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("URL pagina meteo") })
                OutlinedTextField(value = dewSelector, onValueChange = { dewSelector = it }, label = { Text("Selettore CSS Rugiada (opz.)") })
                OutlinedTextField(value = tempSelector, onValueChange = { tempSelector = it }, label = { Text("Selettore CSS Temp (se manca Td)") })
                OutlinedTextField(value = humSelector, onValueChange = { humSelector = it }, label = { Text("Selettore CSS Umidità %") })
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank() && url.isNotBlank()) {
                        onSave(
                            LocalSiteConfig(
                                name = name.trim(),
                                url = url.trim(),
                                dewPointCssSelector = dewSelector.ifBlank { null },
                                tempCssSelector = tempSelector.ifBlank { null },
                                humidityCssSelector = humSelector.ifBlank { null }
                            )
                        )
                    }
                }
            ) { Text("Salva") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        }
    )
}

@Composable
fun ReadingRow(reading: DewPointReading, threshold: Float) {
    val isAlarm = reading.averageDewPoint >= threshold
    val dateFormat = remember { SimpleDateFormat("dd/MM HH:mm", Locale.ITALY) }

    val (trendLabel, trendColor) = when (reading.trend) {
        Trend.IN_AUMENTO -> "↗ +%.1f°C".format(reading.deltaFromPrevious) to Color(0xFFD32F2F)
        Trend.IN_CALO -> "↘ %.1f°C".format(reading.deltaFromPrevious) to Color(0xFF388E3C)
        Trend.STABILE -> "→ Stabile" to Color.Gray
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isAlarm) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Punto di rugiada: %.1f°C".format(reading.averageDewPoint),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = reading.sourcesDetail,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Rilevato il ${dateFormat.format(Date(reading.timestamp))}",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Text(
                text = trendLabel,
                color = trendColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
